package com.bachcter.velocityconduit.web;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * M26: the plugin's end of a relay channel (docs/M26_RELAY_MODE_SCOPE.md). It connects out to the relay, opens each
 * sealed request, runs it through the web server's own handlers (as a {@link TunnelExchange}) and seals the answer.
 * Nothing listens on the proxy.
 *
 * <p>Frames from the relay are {@code [type:1][client:16][payload]} (1 data, 2 client joined, 3 client left); frames to
 * it are {@code [client:16][payload]}. A payload is a {@link RelayCrypto} frame of one JSON message.
 */
public final class RelayTunnel {
   static final byte DATA = 1;
   static final byte JOINED = 2;
   static final byte LEFT = 3;
   static final int CLIENT_BYTES = 16;
   /** A response body larger than this goes in several frames, well under the relay platform's 1 MiB frame limit. */
   static final int PART_BYTES = 256 * 1024;
   /** The largest frame accepted from the relay. */
   static final int MAX_FRAME_BYTES = 1024 * 1024;
   /** How many page loads (conn ids) the replay guard remembers per channel. */
   static final int MAX_CONNECTIONS = 64;
   private static final long[] RECONNECT_DELAYS_MILLIS = {1_000L, 2_000L, 5_000L, 10_000L, 30_000L};
   private static final List<String> RESPONSE_HEADERS = List.of(
      "Content-Type", "Set-Cookie", "Cache-Control", "ETag", "Content-Disposition", "Last-Modified", "Content-Language");

   private final String relayUrl;
   private final String channel;
   private final String hostToken;
   private final byte[] key;
   private final RelayCrypto crypto;
   private final Function<TunnelExchange, TunnelExchange> dispatcher;
   private final Consumer<String> warn;
   /** Highest seq seen per conn, oldest first. */
   private final LinkedHashMap<String, Long> lastSeq = new LinkedHashMap<>();
   private ExecutorService workers;
   private ScheduledExecutorService timers;
   private volatile Consumer<byte[]> sender;
   private volatile WebSocket socket;
   private volatile boolean open;
   private volatile boolean connected;
   private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);
   private int reconnectAttempt;

   RelayTunnel(String relayUrl, Function<TunnelExchange, TunnelExchange> dispatcher, Consumer<String> warn) {
      this(relayUrl, RelayCrypto.newId(16), RelayCrypto.newId(24), RelayCrypto.newKey(), dispatcher, warn);
   }

   /** Public for checks: a channel with a known id, token and key. */
   public RelayTunnel(String relayUrl, String channel, String hostToken, byte[] key, Function<TunnelExchange, TunnelExchange> dispatcher, Consumer<String> warn) {
      this.relayUrl = relayUrl;
      this.channel = channel;
      this.hostToken = hostToken;
      this.key = key.clone();
      this.crypto = new RelayCrypto(this.key, channel);
      this.dispatcher = dispatcher;
      this.warn = warn == null ? message -> { } : warn;
   }

   /** The browser link: the relay's loader page, with the channel and key in the fragment, and the pairing token if any. */
   public String link(String pairingToken) {
      String fragment = "r=" + this.channel + "." + RelayCrypto.base64Url(this.key);
      if (pairingToken != null && !pairingToken.isBlank()) {
         fragment += "&pair=" + pairingToken;
      }
      return this.relayUrl + "/#" + fragment;
   }

   String channel() {
      return this.channel;
   }

   String relayUrl() {
      return this.relayUrl;
   }

   public boolean connected() {
      return this.connected;
   }

   public boolean isOpen() {
      return this.open;
   }

   // ---- network -----------------------------------------------------------------------------------

   /** Connects out to the relay. Completes true once the relay accepted the channel, false if it could not. */
   synchronized CompletableFuture<Boolean> open() {
      this.open = true;
      this.startExecutors();
      CompletableFuture<Boolean> first = new CompletableFuture<>();
      this.connect(first);
      return first;
   }

   /** For checks: frames go to {@code sender} instead of a socket. */
   public synchronized void openWith(Consumer<byte[]> sender) {
      this.open = true;
      this.startExecutors();
      this.sender = sender;
      this.connected = true;
   }

   private void startExecutors() {
      if (this.workers == null) {
         this.workers = Executors.newFixedThreadPool(4, runnable -> daemon(runnable, "velocityconduit-relay"));
      }
      if (this.timers == null) {
         this.timers = Executors.newSingleThreadScheduledExecutor(runnable -> daemon(runnable, "velocityconduit-relay-timer"));
         this.timers.scheduleWithFixedDelay(this::ping, 30, 30, TimeUnit.SECONDS);
      }
   }

   private static Thread daemon(Runnable runnable, String name) {
      Thread thread = new Thread(runnable, name);
      thread.setDaemon(true);
      return thread;
   }

   private void connect(CompletableFuture<Boolean> first) {
      URI uri = URI.create(socketBase(this.relayUrl) + "/host/" + this.channel + "?token=" + this.hostToken);
      HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
      client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(uri, new Listener())
         .whenComplete((socket, error) -> {
            if (error != null) {
               this.connected = false;
               if (first != null) {
                  this.warn.accept(com.bachcter.velocityconduit.i18n.Messages.server("log.web.relayConnectFailed", "url", this.relayUrl, "error", describe(error)));
                  first.complete(false);
                  return;
               }
               this.scheduleReconnect();
               return;
            }
            synchronized (this) {
               if (!this.open) {
                  socket.sendClose(WebSocket.NORMAL_CLOSURE, "closed");
                  if (first != null) {
                     first.complete(false);
                  }
                  return;
               }
               this.socket = socket;
               this.sender = this::sendOnSocket;
               this.connected = true;
               this.reconnectAttempt = 0;
            }
            if (first != null) {
               first.complete(true);
            }
         });
   }

   private static String describe(Throwable error) {
      Throwable cause = error;
      while (cause.getCause() != null && cause != cause.getCause()) {
         cause = cause.getCause();
      }
      return cause.getClass().getSimpleName() + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
   }

   static String socketBase(String relayUrl) {
      String lower = relayUrl.toLowerCase(Locale.ROOT);
      if (lower.startsWith("https://")) {
         return "wss://" + relayUrl.substring(8);
      }
      if (lower.startsWith("http://")) {
         return "ws://" + relayUrl.substring(7);
      }
      return relayUrl;
   }

   private synchronized void scheduleReconnect() {
      if (!this.open || this.timers == null) {
         return;
      }
      long delay = RECONNECT_DELAYS_MILLIS[Math.min(this.reconnectAttempt, RECONNECT_DELAYS_MILLIS.length - 1)];
      this.reconnectAttempt++;
      this.timers.schedule(() -> {
         if (this.open && !this.connected) {
            this.connect(null);
         }
      }, delay, TimeUnit.MILLISECONDS);
   }

   private void ping() {
      WebSocket current = this.socket;
      if (current != null && this.connected) {
         try {
            current.sendPing(ByteBuffer.allocate(0));
         } catch (RuntimeException ignored) {
            // A dead socket is noticed by onClose/onError.
         }
      }
   }

   private synchronized void sendOnSocket(byte[] frame) {
      WebSocket current = this.socket;
      if (current == null) {
         return;
      }
      // java.net.http.WebSocket takes one send at a time: chain each frame after the previous one.
      this.sendChain = this.sendChain
         .thenCompose(ignored -> current.sendBinary(ByteBuffer.wrap(frame), true))
         .exceptionally(error -> null);
   }

   /** Closes the channel for good: no reconnect. Safe to call twice. */
   public synchronized void close() {
      this.open = false;
      this.connected = false;
      WebSocket current = this.socket;
      this.socket = null;
      this.sender = null;
      if (current != null) {
         try {
            current.sendClose(WebSocket.NORMAL_CLOSURE, "closed");
         } catch (RuntimeException ignored) {
            // Already gone.
         }
      }
      if (this.timers != null) {
         this.timers.shutdownNow();
         this.timers = null;
      }
      if (this.workers != null) {
         this.workers.shutdownNow();
         this.workers = null;
      }
      synchronized (this.lastSeq) {
         this.lastSeq.clear();
      }
   }

   private final class Listener implements WebSocket.Listener {
      private final java.io.ByteArrayOutputStream partial = new java.io.ByteArrayOutputStream();
      private boolean tooLarge;

      @Override
      public void onOpen(WebSocket webSocket) {
         webSocket.request(1);
      }

      @Override
      public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
         if (!this.tooLarge) {
            if (this.partial.size() + data.remaining() > MAX_FRAME_BYTES) {
               this.tooLarge = true;
               this.partial.reset();
            } else {
               byte[] chunk = new byte[data.remaining()];
               data.get(chunk);
               this.partial.writeBytes(chunk);
            }
         }
         if (last) {
            byte[] frame = this.partial.toByteArray();
            boolean drop = this.tooLarge;
            this.partial.reset();
            this.tooLarge = false;
            if (!drop) {
               RelayTunnel.this.onFrame(frame);
            }
         }
         webSocket.request(1);
         return null;
      }

      @Override
      public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
         webSocket.request(1);
         return null;
      }

      @Override
      public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
         RelayTunnel.this.lost(webSocket, "close " + statusCode + (reason == null || reason.isBlank() ? "" : " " + reason));
         return null;
      }

      @Override
      public void onError(WebSocket webSocket, Throwable error) {
         RelayTunnel.this.lost(webSocket, describe(error));
      }
   }

   private void lost(WebSocket which, String why) {
      synchronized (this) {
         if (this.socket != which) {
            return;
         }
         this.socket = null;
         this.sender = null;
         this.connected = false;
      }
      if (this.open) {
         this.warn.accept(com.bachcter.velocityconduit.i18n.Messages.server("log.web.relayLost", "reason", why));
         this.scheduleReconnect();
      }
   }

   // ---- frames ------------------------------------------------------------------------------------

   /** One whole frame from the relay. Anything malformed, not sealed for this channel, or replayed is dropped. */
   public void onFrame(byte[] frame) {
      if (frame == null || frame.length < 1 + CLIENT_BYTES || frame[0] != DATA) {
         return;
      }
      byte[] client = java.util.Arrays.copyOfRange(frame, 1, 1 + CLIENT_BYTES);
      byte[] plain = this.crypto.open(frame, 1 + CLIENT_BYTES, frame.length - 1 - CLIENT_BYTES, RelayCrypto.TO_HOST);
      if (plain == null) {
         return;
      }
      Map<?, ?> request;
      try {
         Object parsed = Json.read(new String(plain, StandardCharsets.UTF_8));
         if (!(parsed instanceof Map<?, ?> map) || !"req".equals(map.get("t"))) {
            return;
         }
         request = map;
      } catch (RuntimeException malformed) {
         return;
      }
      Object id = request.get("id");
      Object conn = request.get("conn");
      Object seq = request.get("seq");
      Object method = request.get("method");
      Object path = request.get("path");
      if (!(id instanceof Number) || !(conn instanceof String connId) || connId.isEmpty() || connId.length() > 64
         || !(seq instanceof Number seqNumber) || !(method instanceof String verb) || !(path instanceof String target)
         || !target.startsWith("/") || target.startsWith("//")) {
         return;
      }
      if (!this.fresh(connId, seqNumber.longValue())) {
         return;
      }
      Map<String, String> headers = new LinkedHashMap<>();
      if (request.get("headers") instanceof Map<?, ?> given) {
         given.forEach((name, value) -> {
            if (name instanceof String header && value instanceof String text) {
               headers.put(header, text);
            }
         });
      }
      byte[] body;
      try {
         body = request.get("body") instanceof String encoded && !encoded.isEmpty() ? Base64.getDecoder().decode(encoded) : new byte[0];
      } catch (IllegalArgumentException badBody) {
         return;
      }
      long requestId = ((Number) id).longValue();
      ExecutorService pool = this.workers;
      if (pool == null) {
         return;
      }
      String clientId = HexFormat.of().formatHex(client);
      try {
         pool.execute(() -> this.answer(client, requestId, new TunnelExchange(verb.toUpperCase(Locale.ROOT), target, headers, body, clientId)));
      } catch (java.util.concurrent.RejectedExecutionException closing) {
         // Closed while the frame was in flight.
      }
   }

   /** A conn's seq must grow; the guard forgets the oldest conn beyond {@link #MAX_CONNECTIONS}. */
   private boolean fresh(String conn, long seq) {
      synchronized (this.lastSeq) {
         Long previous = this.lastSeq.get(conn);
         if (previous != null && seq <= previous) {
            return false;
         }
         this.lastSeq.remove(conn);
         this.lastSeq.put(conn, seq);
         while (this.lastSeq.size() > MAX_CONNECTIONS) {
            this.lastSeq.remove(this.lastSeq.keySet().iterator().next());
         }
         return true;
      }
   }

   private void answer(byte[] client, long requestId, TunnelExchange exchange) {
      int status;
      byte[] body;
      Map<String, Object> headers = new LinkedHashMap<>();
      try {
         TunnelExchange done = this.dispatcher.apply(exchange);
         status = done.status() < 0 ? 500 : done.status();
         body = done.responseBytes();
         for (String name : RESPONSE_HEADERS) {
            List<String> values = done.getResponseHeaders().get(name);
            if (values != null && !values.isEmpty()) {
               headers.put(name, values.size() == 1 ? values.get(0) : new ArrayList<>(values));
            }
         }
      } catch (RuntimeException error) {
         status = 500;
         body = new byte[0];
      }
      this.respond(client, requestId, status, headers, body);
   }

   public void respond(byte[] client, long requestId, int status, Map<String, Object> headers, byte[] body) {
      int parts = Math.max(1, (body.length + PART_BYTES - 1) / PART_BYTES);
      for (int part = 0; part < parts; part++) {
         int from = part * PART_BYTES;
         int to = Math.min(body.length, from + PART_BYTES);
         Map<String, Object> message = new LinkedHashMap<>();
         message.put("t", "res");
         message.put("id", requestId);
         if (part == 0) {
            message.put("status", status);
            message.put("headers", headers);
         }
         message.put("body", Base64.getEncoder().encodeToString(java.util.Arrays.copyOfRange(body, from, to)));
         message.put("part", part);
         message.put("last", part == parts - 1);
         this.sendTo(client, Json.write(message).getBytes(StandardCharsets.UTF_8));
      }
   }

   private void sendTo(byte[] client, byte[] plaintext) {
      Consumer<byte[]> out = this.sender;
      if (out == null) {
         return;
      }
      byte[] sealed = this.crypto.seal(plaintext, RelayCrypto.TO_CLIENT);
      byte[] frame = new byte[CLIENT_BYTES + sealed.length];
      System.arraycopy(client, 0, frame, 0, CLIENT_BYTES);
      System.arraycopy(sealed, 0, frame, CLIENT_BYTES, sealed.length);
      out.accept(frame);
   }
}
