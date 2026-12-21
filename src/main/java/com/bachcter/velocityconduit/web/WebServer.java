package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The M10b web session and visual browser. Normal definition edits stay in the detached-draft/apply flow;
 * the narrow enabled-toggle route applies the enabled flag immediately through the shared safe writer. Allow-listed
 * YAML file creation, rename and deletion are delegated to {@link DefinitionFileManager} and
 * {@link ManagedFileWriter}, with permission checks, backups and reload rollback.
 *
 * <p>Security (M10a design D4/D5, scope §7):
 * <ul>
 *   <li>sessions are server-side and opaque; every API call re-resolves the actor and re-checks permissions;</li>
 *   <li>the browser is off by default, binds loopback, and is refused (not silently localhosted) when a remote bind
 *       lacks an https public base URL;</li>
 *   <li>state-changing requests require a same-origin {@code Origin} and a double-submit CSRF header;</li>
 *   <li>pairing redemption is rate-limited and returns generic failures;</li>
 *   <li>tokens, cookies and secrets are never logged.</li>
 * </ul>
 */
public final class WebServer {
   private static final String API_PREFIX = "/api";
   private static final String WEB_ROOT = "/web";
   private static final int MAX_BODY_BYTES = 64 * 1024;
   /** Bound on how much of an oversized request body is consumed before the 413 (see {@link #discardBody}). */
   static final int MAX_DRAIN_BYTES = 1024 * 1024;

   final EditorBrowser browser;
   final WebSessions sessions;
   final WebActors actors;
   private final java.util.function.Supplier<WebConfig> configSource;
   private final Consumer<String> info;
   private final Consumer<String> warn;
   final LongSupplier clock;
   private final RateLimiter redeemLimiter;
   /** M15d.6: a second, stricter limit on short-code attempts per client, on top of the global burn after five wrong ones. */
   private final RateLimiter shortCodeLimiter;
   /** Slows repeated apply-code minting (an authentication-adjacent endpoint) per remote host. */
   final RateLimiter applyLimiter;
   final RateLimiter exportLimiter;
   final RateLimiter importLimiter;
   /** One-time apply codes (M10d). Minting writes nothing; the code is spent only by the command apply path. */
   private final ApplyCodes applyCodes = new ApplyCodes(System::currentTimeMillis);
   final SecureRandom deleteCodeRandom = new SecureRandom();
   private final Map<String, PendingFileDelete> pendingFileDeletes = new HashMap<>();
   /** M12c: the backup browser and restore confirmation handoff; see {@code BackupRestoreRoutes}. */
   private final BackupRestoreRoutes backupRoutes = new BackupRestoreRoutes(this);
   /** M15b: the import flow; see {@code ImportRoutes}. */
   private final ImportRoutes importRoutes = new ImportRoutes(this);
   /** M15a: the read-only export flow; see {@code ExportRoutes}. */
   private final ExportRoutes exportRoutes = new ExportRoutes(this);
   /** Identifies this proxy run, so an apply/delete code minted before a reload cannot be redeemed after it. */
   final String instanceId = java.util.UUID.randomUUID().toString();
   static final char[] DELETE_CODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
   private static final long DELETE_CODE_TTL_MILLIS = 300_000L;
   /** How long a browser-started restore waits for its console/chat confirmation. */
   static final long RESTORE_CODE_TTL_MILLIS = 300_000L;
   /** How long a confirmed restore outcome stays readable by the browser. */
   static final long RESTORE_OUTCOME_TTL_MILLIS = 600_000L;

   private record PendingFileDelete(
      String code, String instanceId, String sessionId, UUID actorId, DraftTarget.Kind kind,
      String name, String fingerprint, long expiresAt
   ) {
   }

   public record FileDeleteResult(boolean deleted, String path, String backup, com.bachcter.velocityconduit.i18n.Text text) {
      /** The result in English. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }
   }

   /** The result of a console/chat restore confirmation. */
   public record BackupRestoreResult(boolean restored, String targetPath, com.bachcter.velocityconduit.i18n.Text text, String recoveryBackup) {
      /** The result in English. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }
   }

   private HttpServer server;
   private ExecutorService executor;
   /** M26: the relay channel, when Weditor was opened with {@code weditor relay}; null otherwise. */
   private volatile RelayTunnel relay;
   private ScheduledExecutorService idleWatchdog;
   /** Bind and configured port used for this listener; distinguishes current config from a live socket after reload. */
   private String listeningBind;
   private int listeningConfiguredPort = -1;
   private volatile boolean running;
   private volatile long lastActivityMillis;
   /** When "+" pushed the listener's idle shutdown to (0 = never); only ever raises the deadline. */
   private volatile long idleExtendedUntil;
   private volatile LiveFacts live = LiveFacts.NONE;

   private volatile java.util.function.Supplier<LanguageCatalog> languages = LanguageCatalog::bundled;

   public WebServer(
      EditorBrowser browser, WebSessions sessions, WebActors actors, java.util.function.Supplier<WebConfig> config,
      Consumer<String> info, Consumer<String> warn
   ) {
      this(browser, sessions, actors, config, info, warn, System::currentTimeMillis);
   }

   /** Clock injection keeps the inactivity lifecycle deterministic in regression checks. */
   public WebServer(
      EditorBrowser browser, WebSessions sessions, WebActors actors, java.util.function.Supplier<WebConfig> config,
      Consumer<String> info, Consumer<String> warn, LongSupplier clock
   ) {
      this.browser = browser;
      this.sessions = sessions;
      this.actors = actors;
      this.configSource = config;
      this.info = info;
      this.warn = warn;
      this.clock = clock;
      this.redeemLimiter = new RateLimiter(10, 60_000L, clock);
      this.shortCodeLimiter = new RateLimiter(5, 60_000L, clock);
      this.applyLimiter = new RateLimiter(30, 60_000L, clock);
      this.exportLimiter = new RateLimiter(20, 60_000L, clock);
      this.importLimiter = new RateLimiter(10, 60_000L, clock);
   }

   /** M20b: the trigger run history, and the triggers that are loaded right now; null until the plugin wires them. */
   private volatile com.bachcter.velocityconduit.triggers.RunHistory runHistory;
   private volatile java.util.function.Supplier<List<com.bachcter.velocityconduit.triggers.Trigger>> loadedTriggers = List::of;
   /** M22: the page script files, /js/core.js … : a lower-case name, nothing else. */
   static final java.util.regex.Pattern SCRIPT_PATH = java.util.regex.Pattern.compile("/js/[a-z][a-z0-9-]{0,40}\\.js");
   /** M20b: how many entries one trigger's history answer holds at most. */
   static final int HISTORY_LIMIT = 50;

   /** M20b: where GET /api/history reads from. */
   public void setRunHistory(com.bachcter.velocityconduit.triggers.RunHistory history,
                             java.util.function.Supplier<List<com.bachcter.velocityconduit.triggers.Trigger>> triggers) {
      this.runHistory = history;
      this.loadedTriggers = triggers == null ? List::of : triggers;
   }

   /** M30: who a name means, and their trigger counters (Recent runs: one player's runs, clearing a player's counters). */
   private volatile PlayerState playerState = PlayerState.NONE;

   public void setPlayerState(PlayerState state) {
      this.playerState = state == null ? PlayerState.NONE : state;
   }

   /** The proxy the plugin runs on, for the About tab (GET /api/about); empty until the plugin wires it. */
   private volatile String proxyName = "";
   private volatile String proxyVersion = "";

   public void setProxyVersion(String name, String version) {
      this.proxyName = name == null ? "" : name;
      this.proxyVersion = version == null ? "" : version;
   }

   /** Facts about the running proxy for suggestions and condition tests; {@link LiveFacts#NONE} when unknown. */
   public void setLiveFacts(LiveFacts facts) {
      this.live = facts == null ? LiveFacts.NONE : facts;
   }

   /** The interface languages served to the page; defaults to the bundled ones (regression harnesses). */
   public void setLanguages(java.util.function.Supplier<LanguageCatalog> languages) {
      this.languages = languages == null ? LanguageCatalog::bundled : languages;
   }

   /** The effective config, so the command can print bind/URL/status without duplicating parsing. */
   public WebConfig config() {
      return this.configSource.get();
   }

   /** Whether Weditor is open: through the local listener, a relay channel, or both. */
   public boolean running() {
      return this.running;
   }

   /** Whether the local HTTP listener is open (M26: Weditor can be open through a relay alone). */
   public boolean listening() {
      return this.server != null;
   }

   public int port() {
      return this.server == null ? -1 : this.server.getAddress().getPort();
   }

   public int sessionCount() {
      return this.sessions.sessionCount();
   }

   /** Milliseconds remaining until automatic shutdown, or -1 while the listener is stopped. */
   public long idleMillisRemaining() {
      if (!this.running) {
         return -1L;
      }

      long now = this.clock.getAsLong();
      long base = this.config().idleTimeoutMillis() - (now - this.lastActivityMillis);
      return Math.max(0L, Math.max(base, this.idleExtendedUntil - now));
   }

   /** Adds the same time "+" adds to a session to the listener's idle deadline, within the same bound. Returns the ms actually added. */
   private synchronized long extendIdle() {
      if (!this.running) {
         return 0L;
      }

      long now = this.clock.getAsLong();
      long current = now + this.idleMillisRemaining();
      long target = Math.min(current + WebSessions.EXTEND_MILLIS, now + WebSessions.MAX_AHEAD_MILLIS);
      if (target <= current) {
         return 0L;
      }

      this.idleExtendedUntil = target;
      return target - current;
   }

   /** Refresh the idle deadline after a validated browser action. */
   synchronized void touchActivity() {
      if (this.running) {
         this.lastActivityMillis = this.clock.getAsLong();
      }
   }

   /**
    * Stops the listener when the configured inactivity window has elapsed. Returns true only when this call stopped it.
    * Called by the daemon watchdog and directly by regression checks with a controlled clock.
    */
   public synchronized boolean stopIfIdle() {
      if (!this.running) {
         return false;
      }

      if (this.idleMillisRemaining() > 0L) {
         return false;
      }

      this.info.accept(Messages.server("log.web.idleTimeout"));
      this.stop();
      return true;
   }

   /**
    * M10g: opening the listener is an edit-capable action. Browsing alone must not expose the port; the console
    * always qualifies because its actor has every permission node. WebCommand checks this before {@link #start()}.
    */
   public boolean canOpenListener(EditorActor actor) {
      return EditorPermission.canEdit(actor);
   }

   /**
    * Starts the listener unless the feature is off or misconfigured. Returns whether it is now serving. A refusal is
    * logged and never throws: a bad web setting must not stop the proxy from starting.
    */
   public synchronized boolean start() {
      if (this.server != null) {
         return true;
      }

      this.lastStartFailure = null;
      WebConfig config = this.config();
      if (!config.enabled()) {
         this.info.accept(Messages.server("log.web.disabled"));
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.disabled");
         return false;
      }

      com.bachcter.velocityconduit.i18n.Text refusal = config.refusal();
      if (refusal != null) {
         this.warn.accept(Messages.server("log.web.notStarted", "refusal", Messages.server(refusal)));
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.refused", "reason", refusal);
         return false;
      }

      try {
         this.server = HttpServer.create(new InetSocketAddress(config.bind(), config.port()), 0);
      } catch (Exception e) {
         this.warn.accept(Messages.server("log.web.bindFailed", "bind", config.bind(), "port", config.port(), "message", e.getMessage()));
         this.lastStartFailure = bindFailure(e, config);
         this.server = null;
         return false;
      }

      this.executor = Executors.newFixedThreadPool(4, runnable -> {
         Thread thread = new Thread(runnable, "velocityconduit-web");
         thread.setDaemon(true);
         return thread;
      });
      this.server.setExecutor(this.executor);
      this.server.createContext(API_PREFIX, this::handleApi);
      this.server.createContext("/", this::handleStatic);
      this.server.start();
      this.listeningBind = config.bind();
      this.listeningConfiguredPort = config.port();
      this.beginOpenPeriod(config);
      this.info.accept(Messages.server("log.web.listening", "bind", config.bind(), "port", this.port(), "baseUrl", config.baseUrl(), "idleTimeoutMillis", config.idleTimeoutMillis()));
      if (config.cleartextRemote()) {
         this.warn.accept(Messages.server("log.web.cleartext", "url", config.baseUrl()));
      }
      return true;
   }

   /**
    * Marks Weditor open and starts the idle watchdog, unless it already is (M26: the listener and a relay channel share
    * one open period, one idle timeout and one set of credentials).
    */
   private void beginOpenPeriod(WebConfig config) {
      if (this.running) {
         return;
      }
      this.lastActivityMillis = this.clock.getAsLong();
      this.idleExtendedUntil = 0L;
      this.running = true;
      long watchdogPeriod = Math.min(5_000L, Math.max(100L, config.idleTimeoutMillis() / 10L));
      this.idleWatchdog = Executors.newSingleThreadScheduledExecutor(runnable -> {
         Thread thread = new Thread(runnable, "velocityconduit-web-idle-watchdog");
         thread.setDaemon(true);
         return thread;
      });
      this.idleWatchdog.scheduleWithFixedDelay(this::stopIfIdle, watchdogPeriod, watchdogPeriod, TimeUnit.MILLISECONDS);
   }

   /**
    * Stops the listener, drops the executor and revokes every live credential (sessions, pairing tokens and apply
    * codes), so {@code /velocityconduit weditor stop} really means off: a cookie or apply code issued before the switch is
    * refused afterwards, even once the listener is started again. Safe to call when not running.
    */
   public synchronized void stop() {
      this.running = false;
      if (this.idleWatchdog != null) {
         this.idleWatchdog.shutdownNow();
         this.idleWatchdog = null;
      }

      if (this.server != null) {
         this.server.stop(0);
         this.server = null;
      }

      RelayTunnel channel = this.relay;
      this.relay = null;
      if (channel != null) {
         channel.close();
      }

      if (this.executor != null) {
         this.executor.shutdownNow();
         this.executor = null;
      }

      this.listeningBind = null;
      this.listeningConfiguredPort = -1;
      this.sessions.clear();
      this.applyCodes.clear();
      this.importRoutes.clear();
      synchronized (this.pendingFileDeletes) { this.pendingFileDeletes.clear(); }
      this.backupRoutes.clear();
   }

   /**
    * Reconciles an active listener with a freshly reloaded {@code editor.web} config. Disabling the feature stops the
    * listener and revokes every credential. An enabled but idle listener stays stopped: proxy startup and config reload
    * must not expose the endpoint; an authorized {@code /velocityconduit weditor start} command starts it on demand. A bind/port
    * change restarts only a listener that was already active and revokes its old sessions/codes.
    */
   public synchronized void reconcile() {
      WebConfig config = this.config();
      if (!config.enabled()) {
         this.stop();
         return;
      }

      // Config reloads may stop an active listener or restart it when its endpoint changes, but must never
      // activate an idle listener. Only /velocityconduit weditor start opts in to opening the port.
      // M26: a relay channel that was turned off or moved to another relay is closed; the listener, if any, stays.
      RelayTunnel channel = this.relay;
      if (channel != null && (!config.relayConfigured() || !channel.relayUrl().equals(config.relayUrl()))) {
         this.relay = null;
         channel.close();
         this.info.accept(Messages.server("log.web.relayClosed"));
         if (this.server == null) {
            this.stop();
            return;
         }
      }

      if (this.server != null && (!java.util.Objects.equals(this.listeningBind, config.bind())
         || this.listeningConfiguredPort != config.port())) {
         this.info.accept(Messages.server("log.web.restarting"));
         this.stop();
         this.start();
      }
   }

   private volatile com.bachcter.velocityconduit.i18n.Text lastStartFailure;

   /** Why the last {@link #start()} did not open the listener, or null when it did (M15d.3). Names the setting to change. */
   public com.bachcter.velocityconduit.i18n.Text lastStartFailure() {
      return this.lastStartFailure;
   }

   private static com.bachcter.velocityconduit.i18n.Text bindFailure(Exception error, WebConfig config) {
      String message = error.getMessage() == null ? "" : error.getMessage();
      String lower = message.toLowerCase(Locale.ROOT);
      if (error instanceof java.net.BindException) {
         if (lower.contains("in use")) {
            return com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.addressInUse", "bind", config.bind(), "port", config.port());
         }
         if (lower.contains("permission") || lower.contains("access")) {
            return com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.permission", "bind", config.bind(), "port", config.port());
         }
         if (lower.contains("cannot assign") || lower.contains("requested address") || lower.contains("not valid")) {
            return com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.badAddress", "bind", config.bind());
         }
      }
      if (error instanceof java.net.UnknownHostException || error instanceof IllegalArgumentException) {
         return com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.badAddress", "bind", config.bind());
      }
      return com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.other", "bind", config.bind(), "port", config.port(), "message", message.isEmpty() ? error.getClass().getSimpleName() : message);
   }

   // ---- M15d.4: connection check ------------------------------------------------------------------------

   public enum CheckLevel { OK, INFO, WARN, FAIL }

   public record Check(CheckLevel level, com.bachcter.velocityconduit.i18n.Text text) {
   }

   /**
    * A read-only checklist of the web editor's connection settings and, when the listener runs, one request to its own
    * health route. It prints no token or cookie, writes nothing, and the health route refreshes no idle clock. The caller
    * decides who may see it ({@link #canOpenListener}).
    */
   public List<Check> diagnose() {
      WebConfig config = this.config();
      List<Check> out = new ArrayList<>();
      if (!config.enabled()) {
         out.add(new Check(CheckLevel.FAIL, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.disabled")));
         return out;
      }
      out.add(new Check(CheckLevel.OK, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.enabled")));

      com.bachcter.velocityconduit.i18n.Text refusal = config.refusal();
      if (refusal != null) {
         out.add(new Check(CheckLevel.FAIL, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.refused", "reason", refusal)));
      } else {
         out.add(new Check(CheckLevel.OK, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.accepted")));
      }

      String bind = config.bind() == null ? "" : config.bind().trim();
      boolean wildcard = config.wildcardBind();
      String bindClass = config.loopbackBind() ? "loopback" : (wildcard ? "wildcard" : "address");
      out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.endpoint",
         "url", config.baseUrl(), "bind", bind, "class", bindClass, "port", config.port())));

      boolean publicSet = config.publicBaseUrl() != null && !config.publicBaseUrl().isBlank();
      if (this.server != null) {
         out.add(new Check(CheckLevel.OK, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.running",
            "port", this.port(), "minutes", Math.max(0L, (this.idleMillisRemaining() + 59_999L) / 60_000L))));
      } else {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.notRunning")));
      }

      if (config.containerBind() && !publicSet) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.containerBind", "port", config.port())));
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.panelHint", "port", config.port())));
      }
      if (config.loopbackBind() && !publicSet) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.loopbackOnly", "port", config.port())));
      }
      if (config.lanPath() && !publicSet) {
         List<String> others = new ArrayList<>();
         if (config.wildcardBind()) {
            for (String address : this.localIpv4Addresses()) {
               others.add("http://" + address + ":" + config.port());
            }
         }
         for (String name : config.lanHosts()) {
            others.add("http://" + name + ":" + config.port());
         }
         others.remove(config.baseUrl());
         if (!others.isEmpty()) {
            out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.lanAddresses", "addresses", String.join(", ", others))));
         }
      }
      if (config.cleartextRemote()) {
         out.add(new Check(CheckLevel.WARN, com.bachcter.velocityconduit.i18n.Text.of(
            publicSet ? "diag.web.check.insecureHttp" : "diag.web.check.lanCleartext", "url", config.baseUrl())));
      }
      if (!config.loopbackBind() && publicSet && !config.allowLanHttp()) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.lanHttpOff", "url", config.baseUrl())));
      }
      if (config.loopbackBind() && publicSet) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.viaProxy", "bind", bind, "port", config.port())));
      }
      if (config.secure()) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.secureCookie")));
         if (config.trustedProxies().isEmpty()) {
            out.add(new Check(CheckLevel.WARN, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.trustedProxiesEmpty")));
         }
      }

      if (this.server != null) {
         out.add(this.selfCheck(config, wildcard));
      }
      out.add(this.relayCheck(config));
      return out;
   }

   /** M26: whether Weditor can be opened without a port, and whether a relay channel is open now. */
   private Check relayCheck(WebConfig config) {
      RelayTunnel channel = this.relay;
      if (channel != null) {
         return new Check(channel.connected() ? CheckLevel.OK : CheckLevel.WARN, com.bachcter.velocityconduit.i18n.Text.of(
            channel.connected() ? "diag.web.check.relayOpen" : "diag.web.check.relayReconnecting", "url", channel.relayUrl()));
      }
      if (!config.relayEnabled()) {
         return new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.relayOff"));
      }
      if (config.relayUrl().isBlank()) {
         return new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.relayNoUrl"));
      }
      return new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.relayAvailable", "url", config.relayUrl()));
   }

   private Check selfCheck(WebConfig config, boolean wildcard) {
      String host = wildcard || config.loopbackBind() ? "127.0.0.1" : config.bind().trim();
      if (host.contains(":") && !host.startsWith("[")) {
         host = "[" + host + "]";
      }
      try {
         java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofMillis(1500)).build();
         java.net.http.HttpResponse<Void> response = client.send(
            java.net.http.HttpRequest.newBuilder(URI.create("http://" + host + ":" + this.port() + "/api/health"))
               .timeout(java.time.Duration.ofMillis(1500)).GET().build(),
            java.net.http.HttpResponse.BodyHandlers.discarding());
         if (response.statusCode() == 200) {
            return new Check(CheckLevel.OK, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.answers", "host", host, "port", this.port()));
         }
         return new Check(CheckLevel.FAIL, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.noAnswer", "host", host, "port", this.port(), "detail", "HTTP " + response.statusCode()));
      } catch (Exception e) {
         if (e instanceof InterruptedException) Thread.currentThread().interrupt();
         return new Check(CheckLevel.FAIL, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.noAnswer", "host", host, "port", this.port(),
            "detail", e.getClass().getSimpleName()));
      }
   }

   /** Mints a one-time pairing token for {@code actor} and returns the browser URL. The token is never logged. */
   public String startPairing(EditorActor actor) {
      this.touchActivity();
      String token = this.sessions.startPairing(actor.id());
      return this.config().baseUrl() + "/#pair=" + token;
   }

   /**
    * M15d.6: mints a short single-use sign-in code for {@code actor}, or null when the feature is off. The code is never
    * logged. It signs in at the same address as the link, so it is only as private as where it is shown.
    */
   public WebSessions.ShortCode startShortPairing(EditorActor actor) {
      if (!this.config().shortCode()) {
         return null;
      }

      this.touchActivity();
      return this.sessions.startShortPairing(actor.id());
   }

   // ---- M26: relay mode ----------------------------------------------------------------------------

   /** How long {@link #startRelay()} waits for the relay to accept the channel. */
   static final long RELAY_CONNECT_TIMEOUT_MILLIS = 15_000L;

   /**
    * Opens Weditor through the configured relay, with no listener on this machine (docs/M26_RELAY_MODE_SCOPE.md).
    * Returns whether a channel is open now; on false, {@link #lastStartFailure()} says why.
    */
   public synchronized boolean startRelay() {
      this.lastStartFailure = null;
      WebConfig config = this.config();
      if (!config.enabled()) {
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.disabled");
         return false;
      }
      if (!config.relayEnabled()) {
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.relayOff");
         return false;
      }
      if (config.relayUrl().isBlank()) {
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.relayNoUrl");
         return false;
      }
      RelayTunnel existing = this.relay;
      if (existing != null && existing.isOpen() && existing.relayUrl().equals(config.relayUrl())) {
         this.beginOpenPeriod(config);
         return true;
      }
      if (existing != null) {
         existing.close();
         this.relay = null;
      }

      RelayTunnel channel = new RelayTunnel(config.relayUrl(), this::dispatchTunnel, this.warn);
      boolean accepted;
      try {
         accepted = channel.open().get(RELAY_CONNECT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
      } catch (Exception e) {
         if (e instanceof InterruptedException) Thread.currentThread().interrupt();
         accepted = false;
      }
      if (!accepted) {
         channel.close();
         this.lastStartFailure = com.bachcter.velocityconduit.i18n.Text.of("diag.web.start.relayUnreachable", "url", config.relayUrl());
         return false;
      }
      return this.useRelay(channel, config);
   }

   /** For checks: a channel to this server with a known id, host token and key, not yet connected. */
   public RelayTunnel newRelayTunnel(String relayUrl, String channel, String hostToken, byte[] key) {
      return new RelayTunnel(relayUrl, channel, hostToken, key, this::dispatchTunnel, this.warn);
   }

   /** Installs an open channel (also used by checks with an in-memory relay). */
   public synchronized boolean useRelay(RelayTunnel channel, WebConfig config) {
      this.relay = channel;
      this.beginOpenPeriod(config);
      this.info.accept(Messages.server("log.web.relayOpen", "url", config.relayUrl()));
      return true;
   }

   /** Whether a relay channel is open. */
   public boolean relayOpen() {
      RelayTunnel channel = this.relay;
      return channel != null && channel.isOpen();
   }

   /** Mints a one-time pairing token for {@code actor} and returns the relay link, or null with no channel open. */
   public String startRelayPairing(EditorActor actor) {
      RelayTunnel channel = this.relay;
      if (channel == null) {
         return null;
      }
      this.touchActivity();
      return channel.link(this.sessions.startPairing(actor.id()));
   }

   /** One request from the relay, through the same handlers as the listener's. */
   TunnelExchange dispatchTunnel(TunnelExchange exchange) {
      try {
         if (exchange.getRequestURI().getPath().startsWith(API_PREFIX)) {
            this.handleApi(exchange);
         } else {
            this.handleStatic(exchange);
         }
      } catch (IOException e) {
         // In memory: nothing to fail. A handler that threw has already answered 500.
      }
      return exchange;
   }

   // ---- request handling ---------------------------------------------------------------------------

   private void handleApi(HttpExchange exchange) throws IOException {
      try {
         this.applySecurityHeaders(exchange);
         String path = exchange.getRequestURI().getPath();
         String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);

         // Host-header poisoning / DNS-rebinding guard: a request must name the address we actually serve (M10e).
         if (!this.hostAllowed(exchange)) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unexpectedHostHeader"));
            return;
         }

         if (path.equals("/api/health")) {
            this.handleHealth(exchange, method);
            return;
         }

         if (path.equals("/api/help")) {
            this.handleHelp(exchange, method);
            return;
         }

         if (path.equals("/api/session/redeem")) {
            this.handleRedeem(exchange, method);
            return;
         }

         WebSessions.Session session = this.sessionFromCookie(exchange);
         if (session == null) {
            this.error(exchange, 401, com.bachcter.velocityconduit.i18n.Text.of("diag.web.signed"));
            return;
         }

         EditorActor actor = this.actors.resolve(session.actorId());
         if (actor == null) {
            this.error(exchange, 401, com.bachcter.velocityconduit.i18n.Text.of("diag.web.signed"));
            return;
         }

         if (!this.sameOrigin(exchange)) {
            this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.crossOriginRequestRefused"));
            return;
         }

         if (isStateChanging(method) && !this.csrfOk(exchange, session)) {
            this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.missingInvalidCsrfToken"));
            return;
         }

         this.touchActivity();
         this.route(exchange, method, path, session, actor);
      } catch (EditorService.ConfigConflictException e) {
         this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (EditorService.EditorPermissionException e) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (MethodNotAllowedException e) {
         this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
      } catch (EditorBrowser.DraftSwitchRequiredException e) {
         Map<String, Object> out = WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of(e));
         out.put("code", "DRAFT_SWITCH_REQUIRED");
         Map<String, Object> current = new LinkedHashMap<>();
         current.put("kind", e.currentKind().name().toLowerCase(Locale.ROOT));
         current.put("name", e.currentName());
         Map<String, Object> requested = new LinkedHashMap<>();
         requested.put("kind", e.requestedKind().name().toLowerCase(Locale.ROOT));
         requested.put("name", e.requestedName());
         out.put("current", current);
         out.put("requested", requested);
         this.send(exchange, 409, out, null);
      } catch (EditorBrowser.EditorOperationException e) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (IllegalArgumentException e) {
         this.error(exchange, 400, e.getMessage() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.web.invalidRequestBody") : com.bachcter.velocityconduit.i18n.Text.of(e));
      } catch (BodyTooLargeException e) {
         this.error(exchange, 413, com.bachcter.velocityconduit.i18n.Text.of("diag.web.requestBodyTooLarge"));
      } catch (Exception e) {
         this.warn.accept(Messages.server("log.web.apiError", "path", exchange.getRequestURI().getPath(), "error", e.getClass().getSimpleName()));
         this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.internalError"));
      } finally {
         exchange.close();
      }
   }

   /** Registered servers and online players, for value suggestions and the condition test. Read-only. */
   private void handleLive(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      LiveFacts facts = this.live;
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("available", facts != LiveFacts.NONE);
      out.put("servers", facts.servers());
      out.put("players", facts.players());
      out.put("onlinePlayers", facts.onlinePlayers());
      this.send(exchange, 200, out, null);
   }

   /**
    * M20b: one trigger's recent run history ({@code ?trigger=<name>}), newest first, at most {@link #HISTORY_LIMIT}.
    * Read-only and from memory; browse permission, like the rest of the read-only views. Each entry's detail is sent as
    * its English text plus {@code {key, params}}, so the page shows it in the reader's language. The answer also says
    * whether the trigger is loaded and which events it listens to, so an empty history can say why.
    */
   /**
    * The About tab: the plugin's version and whether it is a pre-release (a version with a "-", as the release
    * workflow decides), the proxy and the Java runtime it runs on, the project page and the author. Read-only.
    */
   private void handleAbout(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      String version = com.bachcter.velocityconduit.VelocityConduit.VERSION;
      Map<String, Object> proxy = new LinkedHashMap<>();
      proxy.put("name", this.proxyName);
      proxy.put("version", this.proxyVersion);
      Map<String, Object> java = new LinkedHashMap<>();
      java.put("version", System.getProperty("java.version", ""));
      java.put("vendor", System.getProperty("java.vendor", ""));
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("name", "VelocityConduit");
      body.put("version", version);
      body.put("prerelease", version.contains("-"));
      body.put("url", com.bachcter.velocityconduit.VelocityConduit.URL);
      body.put("authors", List.of(com.bachcter.velocityconduit.VelocityConduit.AUTHOR));
      body.put("proxy", proxy);
      body.put("java", java);
      this.send(exchange, 200, body, null);
   }

   private void handleHistory(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
      String playerText = query.getOrDefault("player", "").trim();
      if (!playerText.isEmpty()) {
         this.handlePlayerHistory(exchange, playerText);
         return;
      }

      String name = query.getOrDefault("trigger", "").trim();
      if (name.isEmpty() || name.length() > 128) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.historyTrigger"));
         return;
      }

      com.bachcter.velocityconduit.triggers.RunHistory history = this.runHistory;
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("trigger", name);
      out.put("available", history != null);
      com.bachcter.velocityconduit.triggers.Trigger loaded = null;
      for (com.bachcter.velocityconduit.triggers.Trigger trigger : this.loadedTriggers.get()) {
         if (trigger.name().equalsIgnoreCase(name)) {
            loaded = trigger;
            break;
         }
      }

      out.put("loaded", loaded != null);
      out.put("events", loaded == null ? List.of() : loaded.on().stream().map(type -> type.id).sorted().toList());
      out.put("capacity", com.bachcter.velocityconduit.triggers.RunHistory.CAPACITY);
      List<Map<String, Object>> entries = new ArrayList<>();
      if (history != null) {
         out.put("since", history.since());
         java.util.function.Predicate<com.bachcter.velocityconduit.triggers.RunHistory.Entry> filter = com.bachcter.velocityconduit.triggers.RunHistory.forTrigger(name);
         out.put("total", history.count(filter));
         for (com.bachcter.velocityconduit.triggers.RunHistory.Entry entry : history.newest(filter, HISTORY_LIMIT)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("first", entry.first());
            row.put("last", entry.last());
            row.put("count", entry.count());
            row.put("outcome", entry.outcome().id());
            row.put("event", entry.event());
            // a name only, never the id: the page has no use for it
            row.put("player", entry.player());
            row.put("message", entry.detail() == null ? null : entry.detail().english());
            row.put("text", entry.detail() == null ? null : entry.detail().toJson());
            entries.add(row);
         }
      } else {
         out.put("since", 0L);
         out.put("total", 0);
      }

      out.put("entries", entries);
      this.send(exchange, 200, out, null);
   }

   /**
    * M30: one player's runs across every trigger (GET /api/history?player=), the twin of
    * {@code /velocityconduit history player <name>}: a UUID, an online name, a name the state knows, or a name only the
    * history has seen. Each row names its trigger.
    */
   private void handlePlayerHistory(HttpExchange exchange, String playerText) throws IOException {
      if (playerText.length() > 64) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.historyPlayer"));
         return;
      }

      com.bachcter.velocityconduit.triggers.RunHistory history = this.runHistory;
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("player", playerText);
      out.put("available", history != null);
      out.put("capacity", com.bachcter.velocityconduit.triggers.RunHistory.CAPACITY);
      List<Map<String, Object>> entries = new ArrayList<>();
      if (history != null) {
         java.util.Optional<java.util.UUID> id = this.playerState.resolve(playerText);
         String lower = playerText.toLowerCase(Locale.ROOT);
         java.util.function.Predicate<com.bachcter.velocityconduit.triggers.RunHistory.Entry> filter = id.isPresent()
            ? com.bachcter.velocityconduit.triggers.RunHistory.forPlayer(id.get())
            : entry -> entry.player() != null && entry.player().toLowerCase(Locale.ROOT).equals(lower);
         out.put("since", history.since());
         out.put("total", history.count(filter));
         for (com.bachcter.velocityconduit.triggers.RunHistory.Entry entry : history.newest(filter, HISTORY_LIMIT)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("first", entry.first());
            row.put("last", entry.last());
            row.put("count", entry.count());
            row.put("outcome", entry.outcome().id());
            row.put("trigger", entry.trigger());
            row.put("event", entry.event());
            row.put("player", entry.player());
            row.put("message", entry.detail() == null ? null : entry.detail().english());
            row.put("text", entry.detail() == null ? null : entry.detail().toJson());
            entries.add(row);
         }
      } else {
         out.put("since", 0L);
         out.put("total", 0);
      }

      out.put("entries", entries);
      this.send(exchange, 200, out, null);
   }

   /**
    * M30: clears one player's counters of one trigger (POST /api/triggers/{name}/reset, {"player": name or UUID}), the
    * twin of {@code /velocityconduit state reset <player> <trigger>}: its once, max_times and cooldown. Needs the edit
    * permission, like changing the trigger itself (which could remove those limits altogether).
    */
   private void handleCounterReset(HttpExchange exchange, EditorActor actor, String name) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      Map<String, Object> body = this.objectBody(exchange);
      String player = body.get("player") == null ? "" : String.valueOf(body.get("player")).trim();
      if (player.isEmpty() || player.length() > 64) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.choosePlayer"));
         return;
      }

      java.util.Optional<java.util.UUID> id = this.playerState.resolve(player);
      if (id.isEmpty()) {
         this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.playerUnknown", "name", player));
         return;
      }

      boolean changed = this.playerState.resetTriggers(id.get(), name.toLowerCase(Locale.ROOT));
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("changed", changed);
      out.put("player", player);
      out.put("trigger", name);
      this.send(exchange, 200, out, null);
   }

   /**
    * M30: a dry run of a trigger (POST /api/triggers/{name}/dryrun), the twin of {@code /velocityconduit editor dryrun}:
    * the person's open draft of this trigger when there is one, else the trigger as saved. The facts are the dry run's
    * ({@code event}, {@code player}, {@code server}, {@code permissions}, {@code auth}, {@code online}, {@code firstJoin});
    * nothing runs, nothing is sent, nothing is opened or written. M31: a command too
    * ({@code POST /api/commands/{name}/dryrun}), traced from {@code line}, the line a player types.
    */
   private void handleDryRun(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      Map<String, Object> body = this.objectBody(exchange);
      List<String> tokens = new ArrayList<>();
      for (String[] fact : new String[][] {{"event", "event"}, {"player", "player"}, {"server", "server"}, {"auth", "auth"}, {"online", "online"}, {"firstJoin", "firstjoin"}}) {
         Object value = body.get(fact[0]);
         if (value == null) continue;
         String text = String.valueOf(value).trim();
         if (value instanceof Number number) text = String.valueOf(number.longValue());
         if (text.isEmpty() || text.length() > 128) continue;
         tokens.add(fact[1]);
         tokens.add(text);
      }
      if (body.get("permissions") instanceof List<?> permissions) {
         if (permissions.isEmpty()) {
            tokens.add("permission");
            tokens.add("none");
         }
         for (Object permission : permissions.stream().limit(32).toList()) {
            String node = permission == null ? "" : String.valueOf(permission).trim();
            if (!node.isEmpty() && node.length() <= 128) {
               tokens.add("permission");
               tokens.add(node);
            }
         }
      }

      // M31: the line a player types for a command; it comes last, as it takes the rest
      if (body.get("line") != null) {
         String line = String.valueOf(body.get("line")).trim();
         if (line.length() > 256) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.dryRunLine"));
            return;
         }
         if (!line.isEmpty()) {
            tokens.add("line");
            tokens.add(line);
         }
      }

      com.bachcter.velocityconduit.editor.DryRunInput.Result parsed = com.bachcter.velocityconduit.editor.DryRunInput.parse(tokens);
      if (!parsed.ok()) {
         this.error(exchange, 400, parsed.problemTexts().get(0));
         return;
      }

      boolean fromDraft = this.browser.currentDraft(actor)
         .map(draft -> draft.kind() == kind && draft.name().equalsIgnoreCase(name)).orElse(false);
      EditorBrowser.View view = fromDraft
         ? this.browser.dryRun(actor, parsed.context())
         : this.browser.dryRunSaved(actor, kind, name, parsed.context());
      if (!(view instanceof EditorBrowser.DryRunView rendered)) {
         this.error(exchange, 404, view instanceof EditorBrowser.Failure failure ? failure.text() : com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("name", rendered.name());
      out.put("fromDraft", fromDraft);
      out.put("match", rendered.trace().match().name());
      List<Map<String, Object>> lines = new ArrayList<>();
      for (com.bachcter.velocityconduit.editor.DryRun.Line line : rendered.trace().lines()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("depth", line.depth());
         row.put("state", line.state().name());
         row.put("message", line.message().english());
         row.put("text", line.message().toJson());
         lines.add(row);
      }
      out.put("lines", lines);
      List<Map<String, Object>> notes = new ArrayList<>();
      for (com.bachcter.velocityconduit.i18n.Text note : rendered.trace().noteTexts()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("message", note.english());
         row.put("text", note.toJson());
         notes.add(row);
      }
      out.put("notes", notes);
      this.send(exchange, 200, out, null);
   }

   /**
    * M17c: the Wiki reference (command types, action types, events, conditions, placeholders) built from the registries.
    * Read-only and from memory: no file, no definition, nothing privileged. It changes only on restart or when an
    * integration changes state, so it carries an ETag and answers 304 to a matching If-None-Match.
    */
   private void handleReference(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      byte[] bytes = Json.write(this.browser.referenceCatalog()).getBytes(StandardCharsets.UTF_8);
      String etag;
      try {
         byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
         etag = "\"ref-" + java.util.HexFormat.of().formatHex(digest, 0, 12) + "\"";
      } catch (java.security.NoSuchAlgorithmException e) {
         throw new IllegalStateException(e);
      }

      Headers headers = exchange.getResponseHeaders();
      headers.set("Content-Type", "application/json; charset=utf-8");
      headers.set("Cache-Control", "private, no-cache");
      headers.set("ETag", etag);
      if (matchesIfNoneMatch(exchange, etag)) {
         exchange.sendResponseHeaders(304, -1);
         return;
      }

      exchange.sendResponseHeaders(200, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
         out.write(bytes);
      }
   }

   /**
    * Tests a condition tree from the editor (saved or not) against an online player, or for proxy conditions against
    * the current player count, with the runtime parsers. Nothing is written and no trigger runs.
    */
   private void handleConditionTest(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canBrowse(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
         return;
      }

      Map<String, Object> body = this.objectBody(exchange);
      Object tree = body.get("value");
      LiveFacts facts = this.live;
      var registry = this.browser.registries().conditions();
      com.bachcter.velocityconduit.editor.ConditionProbe.Result result;
      Map<String, Object> out = new LinkedHashMap<>();
      if ("proxy_conditions".equals(body.get("field"))) {
         int online = facts.onlinePlayers();
         result = com.bachcter.velocityconduit.editor.ConditionProbe.proxy(registry, tree, online);
         out.put("onlinePlayers", online);
      } else {
         String name = body.get("player") == null ? "" : String.valueOf(body.get("player")).trim();
         var player = facts.player(name);
         if (player.isEmpty()) {
            this.error(exchange, 404, name.isEmpty() ? com.bachcter.velocityconduit.i18n.Text.of("diag.web.choosePlayer") : com.bachcter.velocityconduit.i18n.Text.of("diag.web.playerNotOnline", "name", name));
            return;
         }

         var online = player.get();
         String auth = body.get("authMethod") == null ? "" : String.valueOf(body.get("authMethod")).trim().toLowerCase(Locale.ROOT);
         var context = new com.bachcter.velocityconduit.triggers.ConditionContext(
            online.username(),
            online.server() == null ? null : online.server().toLowerCase(Locale.ROOT),
            null,
            Boolean.TRUE.equals(body.get("firstJoin")),
            online.permission(),
            auth,
            online.id(),
            online.protocol(),
            online.locale(),
            online.brand()
         );
         result = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, tree, context);
         out.put("player", online.username());
         out.put("server", online.server());
      }

      if (result.errorText() != null) {
         this.error(exchange, 422, result.errorText());
         return;
      }

      out.put("pass", result.pass());
      out.put("rows", result.rows());
      this.send(exchange, 200, out, null);
   }

   private void handleHealth(HttpExchange exchange, String method) throws IOException {
      if (!method.equals("GET")) {
         this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         return;
      }

      Map<String, Object> body = new LinkedHashMap<>();
      body.put("status", "ok");
      body.put("enabled", this.running);
      body.put("version", com.bachcter.velocityconduit.VelocityConduit.VERSION);
      this.send(exchange, 200, body, null);
   }

   /**
    * M10e: the small built-in quick-start and legend shown by the Help tab. Read-only, unauthenticated static content:
    * it reveals nothing about the draft, session or configuration and is the one source of truth for the UI's help.
    */
   private void handleHelp(HttpExchange exchange, String method) throws IOException {
      if (!method.equals("GET")) {
         this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         return;
      }

      this.send(exchange, 200, helpPayload(), null);
   }

   /**
    * The Wiki's step-by-step page, in English (M10e). Weditor shows the reader's language by looking each text up; the
    * public Wiki (M28) gets the same body from a fixture the checks export and keep current.
    */
   public static Map<String, Object> helpPayload() {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("quickStart", List.of(
         helpText("help.api.quick1"),
         helpText("help.api.quick2"),
         helpText("help.api.quick3"),
         helpText("help.api.quick4"),
         helpText("help.api.quick5"),
         helpText("help.api.quick6")
      ));
      body.put("sourceLegend", List.of(
         legend("managed", helpText("help.api.legend1")),
         legend("default", helpText("help.api.legend2")),
         legend("manual", helpText("help.api.legend3"))
      ));
      body.put("previewLegend", List.of(
         legend("STATIC", helpText("help.api.legend4")),
         legend("NOT_SIMULATED", helpText("help.api.legend5"))
      ));
      body.put("workflows", List.of(
         helpWorkflow(
            helpText("help.api.workflow1"),
            helpText("help.api.workflow2"),
            List.of(
               helpText("help.api.workflow3"),
               helpText("help.api.workflow4"),
               helpText("help.api.workflow5"),
               helpText("help.api.workflow6"),
               helpText("help.api.workflow7")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow8"),
            helpText("help.api.workflow9"),
            List.of(
               helpText("help.api.workflow10"),
               helpText("help.api.workflow11"),
               helpText("help.api.workflow12"),
               helpText("help.api.workflow13"),
               helpText("help.api.workflow14")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow15"),
            helpText("help.api.workflow16"),
            List.of(
               helpText("help.api.workflow17"),
               helpText("help.api.workflow18"),
               helpText("help.api.workflow19")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow20"),
            helpText("help.api.workflow21"),
            List.of(
               helpText("help.api.workflow22"),
               helpText("help.api.workflow23"),
               helpText("help.api.workflow24"),
               helpText("help.api.workflow25")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow26"),
            helpText("help.api.workflow27"),
            List.of(
               helpText("help.api.workflow28"),
               helpText("help.api.workflow29"),
               helpText("help.api.workflow30"),
               helpText("help.api.workflow31")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow32"),
            helpText("help.api.workflow33"),
            List.of(
               helpText("help.api.workflow34"),
               helpText("help.api.workflow35"),
               helpText("help.api.workflow36"),
               helpText("help.api.workflow37")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow38"),
            helpText("help.api.workflow39"),
            List.of(
               helpText("help.api.workflow40"),
               helpText("help.api.workflow41"),
               helpText("help.api.workflow42"),
               helpText("help.api.workflow43"),
               helpText("help.api.workflow44")
            )
         ),
         helpWorkflow(
            helpText("help.api.workflow45"),
            helpText("help.api.workflow46"),
            List.of(
               helpText("help.api.workflow47"),
               helpText("help.api.workflow48"),
               helpText("help.api.workflow49")
            )
         )
      ));
      body.put("troubleshooting", List.of(
         legend(helpText("help.api.issue1"), helpText("help.api.issue2")),
         legend(helpText("help.api.issue3"), helpText("help.api.issue4")),
         legend(helpText("help.api.issue5"), helpText("help.api.issue6")),
         legend(helpText("help.api.issue7"), helpText("help.api.issue8")),
         legend(helpText("help.api.issue9"), helpText("help.api.issue10")),
         legend(helpText("help.api.issue11"), helpText("help.api.issue12")),
         legend(helpText("help.api.issue13"), helpText("help.api.issue14")),
         legend(helpText("help.api.issue15"), helpText("help.api.issue16")),
         legend(helpText("help.api.issue17"), helpText("help.api.issue18"))
      ));
      body.put("safety", List.of(
         helpText("help.api.safety1"),
         helpText("help.api.safety2"),
         helpText("help.api.safety3"),
         helpText("help.api.safety4"),
         helpText("help.api.safety5"),
         helpText("help.api.safety6")
      ));
      return body;
   }

   /** Help text from the English catalog; Weditor shows the reader's language by looking the text up there. */
   private static String helpText(String key) {
      return com.bachcter.velocityconduit.i18n.Messages.format(com.bachcter.velocityconduit.i18n.LanguageCatalog.DEFAULT_LANGUAGE, key);
   }

   private static Map<String, Object> helpWorkflow(String title, String description, List<String> steps) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("title", title);
      out.put("description", description);
      out.put("steps", steps);
      return out;
   }

   private static Map<String, Object> legend(String label, String text) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("label", label);
      out.put("text", text);
      return out;
   }

   private void handleRedeem(HttpExchange exchange, String method) throws IOException {
      if (!method.equals("POST")) {
         this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         return;
      }

      if (!this.redeemLimiter.allow(this.rateLimitKey(exchange))) {
         this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      String body = this.readBody(exchange);
      String token = flatJsonString(body, "pairingToken");
      String shortCode = flatJsonString(body, "shortCode");
      Optional<WebSessions.Session> redeemed;
      if (shortCode != null && !shortCode.isBlank()) {
         // M15d.6: only when the operator opted in, with its own limit; the answer is as generic as for a link.
         if (!this.config().shortCode()) {
            this.error(exchange, 401, com.bachcter.velocityconduit.i18n.Text.of("diag.web.invalidExpiredPairingLink"));
            return;
         }

         if (!this.shortCodeLimiter.allow(this.rateLimitKey(exchange))) {
            this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }

         WebSessions.ShortRedeem attempt = this.sessions.redeemShort(shortCode);
         if (attempt.burned()) {
            this.warn.accept(Messages.server("log.web.shortCodeBurned", "attempts", WebSessions.SHORT_MAX_FAILURES));
         }

         redeemed = attempt.session();
      } else {
         redeemed = this.sessions.redeem(token);
      }

      if (redeemed.isEmpty()) {
         // Generic: never reveal whether a token existed, expired, or was already used.
         this.error(exchange, 401, com.bachcter.velocityconduit.i18n.Text.of("diag.web.invalidExpiredPairingLink"));
         return;
      }

      WebSessions.Session session = redeemed.get();
      EditorActor actor = this.actors.resolve(session.actorId());
      if (actor == null) {
         this.sessions.logout(session.id());
         this.error(exchange, 401, com.bachcter.velocityconduit.i18n.Text.of("diag.web.invalidExpiredPairingLink"));
         return;
      }

      this.touchActivity();
      Map<String, Object> response = new LinkedHashMap<>();
      response.put("actor", this.actor(actor));
      response.put("permissions", this.permissions(actor));
      response.put("csrfToken", session.csrfToken());
      this.send(exchange, 200, response, this.cookieHeader(exchange, session, WebConfig.DEFAULT_SESSION_MAX_LIFETIME_MILLIS));
   }

   private void route(HttpExchange exchange, String method, String path, WebSessions.Session session, EditorActor actor) throws IOException {
      if (path.equals("/api/session")) {
         this.requireMethod(exchange, method, "GET");
         this.handleSessionView(exchange, session, actor);
         return;
      }

      if (path.equals("/api/session/extend")) {
         this.requireMethod(exchange, method, "POST");
         this.handleExtend(exchange, session, actor);
         return;
      }

      if (path.equals("/api/session/logout")) {
         this.requireMethod(exchange, method, "POST");
         this.sessions.logout(session.id());
         this.send(exchange, 200, new LinkedHashMap<>(), this.expireCookieHeader());
         return;
      }

      if (path.equals("/api/live")) {
         this.requireMethod(exchange, method, "GET");
         this.handleLive(exchange, actor);
         return;
      }

      if (path.equals("/api/reference")) {
         this.requireMethod(exchange, method, "GET");
         this.handleReference(exchange, actor);
         return;
      }

      if (path.equals("/api/history")) {
         this.requireMethod(exchange, method, "GET");
         this.handleHistory(exchange, actor);
         return;
      }

      if (path.equals("/api/about")) {
         this.requireMethod(exchange, method, "GET");
         this.handleAbout(exchange, actor);
         return;
      }

      if (path.equals("/api/conditions/test")) {
         this.requireMethod(exchange, method, "POST");
         this.handleConditionTest(exchange, actor);
         return;
      }

      if (path.equals("/api/import/plan") || path.startsWith("/api/import/")) {
         this.importRoutes.handleImport(exchange, method, path, session, actor);
         return;
      }

      if (path.equals("/api/export") || path.equals("/api/export/plan")) {
         this.requireMethod(exchange, method, "GET");
         this.exportRoutes.handleExport(exchange, actor, path.endsWith("/plan"));
         return;
      }

      if (path.equals("/api/configs") || path.startsWith("/api/configs/")) {
         this.handleConfigs(exchange, method, path, actor);
         return;
      }

      if (path.equals("/api/backups") || path.startsWith("/api/backups/")) {
         this.backupRoutes.handleBackups(exchange, method, path, session, actor);
         return;
      }

      if (path.equals("/api/commands/files") || path.equals("/api/triggers/files")) {
         DraftTarget.Kind fileKind = path.startsWith("/api/triggers/") ? DraftTarget.Kind.TRIGGER : DraftTarget.Kind.COMMAND;
         if (method.equals("GET")) {
            this.handleFileListing(exchange, actor, fileKind);
         } else if (method.equals("POST")) {
            this.handleFileCreate(exchange, actor, fileKind);
         } else {
            this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }
         return;
      }

      if (path.startsWith("/api/commands/files/") || path.startsWith("/api/triggers/files/")) {
         boolean fileTriggerPath = path.startsWith("/api/triggers/files/");
         DraftTarget.Kind fileKind = fileTriggerPath ? DraftTarget.Kind.TRIGGER : DraftTarget.Kind.COMMAND;
         String prefix = fileTriggerPath ? "/api/triggers/files/" : "/api/commands/files/";
         String rawName = path.substring(prefix.length());
         if (rawName.isEmpty() || rawName.contains("/")) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.exactlyOneYamlFilenameRequired"));
            return;
         }
         String fileName = decodePathSegment(rawName);
         if (method.equals("GET")) {
            this.handleFileDetail(exchange, actor, fileKind, fileName);
         } else if (method.equals("PATCH")) {
            this.handleFileRename(exchange, actor, fileKind, fileName);
         } else if (method.equals("DELETE")) {
            this.handleFileDelete(exchange, actor, session, fileKind, fileName);
         } else {
            this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }
         return;
      }

      if (path.equals("/api/commands") || path.equals("/api/triggers")) {
         DraftTarget.Kind kind = path.endsWith("triggers") ? DraftTarget.Kind.TRIGGER : DraftTarget.Kind.COMMAND;
         if (method.equals("POST")) {
            this.handleCreate(exchange, actor, kind);
            return;
         }

         this.requireMethod(exchange, method, "GET");
         this.handleListing(exchange, actor, kind);
         return;
      }

      boolean triggerPath = path.startsWith("/api/triggers/");
      if (path.startsWith("/api/commands/") || triggerPath) {
         DraftTarget.Kind kind = triggerPath ? DraftTarget.Kind.TRIGGER : DraftTarget.Kind.COMMAND;
         String rest = path.substring((triggerPath ? "/api/triggers/" : "/api/commands/").length());
         int slash = rest.indexOf('/');
         if (slash < 0) {
            this.requireMethod(exchange, method, "GET");
            this.handleDetail(exchange, actor, kind, decodePathSegment(rest));
            return;
         }

         this.handleDefinitionAction(
            exchange, method, session, actor, kind, decodePathSegment(rest.substring(0, slash)), rest.substring(slash + 1)
         );
         return;
      }

      if (path.equals("/api/draft")) {
         this.requireMethod(exchange, method, "GET");
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
         this.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/draft/touch")) {
         this.requireMethod(exchange, method, "POST");
         // M15c.4: the activity heartbeat of a visible, recently used page keeps that person's own draft alive.
         java.util.OptionalLong left = this.browser.keepDraftAlive(actor);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
         if (left.isPresent()) out.put("draftRemainingMs", left.getAsLong());
         this.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/draft/pending-apply")) {
         this.requireMethod(exchange, method, "GET");
         this.handlePendingApply(exchange, actor, session);
         return;
      }

      if (path.equals("/api/draft/diff")) {
         this.requireMethod(exchange, method, "GET");
         EditorBrowser.View view = this.browser.diff(actor);
         this.send(exchange, 200, view instanceof EditorBrowser.DiffView diff ? WebViews.diff(diff) : WebViews.failure(failureOf(view)), null);
         return;
      }

      if (path.equals("/api/draft/flow")) {
         this.requireMethod(exchange, method, "GET");
         EditorBrowser.View view = this.browser.flow(actor);
         this.send(exchange, 200, view instanceof EditorBrowser.FlowView flow ? WebViews.flow(flow) : WebViews.failure(failureOf(view)), null);
         return;
      }

      if (path.equals("/api/draft/discard")) {
         this.requireMethod(exchange, method, "POST");
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("discarded", this.browser.cancel(actor));
         this.send(exchange, 200, out, null);
         return;
      }

      if (path.equals("/api/draft/review")) {
         this.requireMethod(exchange, method, "GET");
         this.handleReview(exchange, actor);
         return;
      }

      if (path.equals("/api/draft/apply")) {
         this.requireMethod(exchange, method, "POST");
         this.handleWebApply(exchange, actor, session);
         return;
      }

      if (path.equals("/api/draft/apply-code")) {
         this.requireMethod(exchange, method, "POST");
         this.handleApplyCode(exchange, actor, session);
         return;
      }

      this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
   }

   /**
    * M10d: the review step of the apply flow — the semantic diff, the exact text diff, and the draft's validation with
    * every parser message mapped to its definition where the loader provides one. Read-only: it validates the detached
    * draft and writes nothing.
    */
   private void handleReview(HttpExchange exchange, EditorActor actor) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionEdit"));
         return;
      }

      DraftSession draft = this.browser.service().sessions().find(actor.id()).orElse(null);
      if (draft == null) {
         this.send(exchange, 200, WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.noOpenDraft")), null);
         return;
      }

      DraftValidator.Result validation = this.browser.service().validate(actor, draft);
      DraftDiff.Diff diff = this.browser.diffOf(draft);
      this.send(exchange, 200, WebViews.review(draft, validation, diff), null);
   }

   /**
    * M10d: mints a one-time apply code for the actor's validated draft. It never writes a file: the returned code must
    * be run as {@code /velocityconduit weditor apply <code>} to reach the shared save path.
    */
   private void handleApplyCode(HttpExchange exchange, EditorActor actor, WebSessions.Session session) throws IOException {
      if (!this.applyLimiter.allow(this.rateLimitKey(exchange))) {
         this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      ApplyCode code = this.prepareApply(actor, session);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("code", code.code());
      out.put("target", code.target());
      out.put("revision", code.revision());
      out.put("defaultTarget", code.defaultTarget());
      out.put("needsConfirmation", code.needsConfirmation());
      out.put("expiresAt", code.expiresAt());
      this.send(exchange, 200, out, null);
   }

   /**
    * M15c.7: after a reload, tell the page whether this very browser session already holds a code waiting for the
    * console for the draft that is open now. It returns the code the session was already given (never a new one) and only
    * while the code, the draft's source and its revision still match; otherwise {@code pending} is false.
    */
   private void handlePendingApply(HttpExchange exchange, EditorActor actor, WebSessions.Session session) throws IOException {
      Map<String, Object> out = new LinkedHashMap<>();
      DraftSession draft = EditorPermission.canEdit(actor) ? this.browser.service().sessions().find(actor.id()).orElse(null) : null;
      ApplyCodes.Entry entry = draft == null ? null
         : this.applyCodes.findPending(session.id(), actor.id(), draft.target().sourceName(), draft.revision()).orElse(null);
      if (entry == null || !this.instanceId.equals(entry.instanceId())) {
         out.put("pending", false);
         this.send(exchange, 200, out, null);
         return;
      }

      out.putAll(this.confirmationRequired(new ApplyCode(
         entry.code(), entry.sourceName(), entry.revision(), entry.defaultTarget(), entry.needsConfirmation(), entry.expiresAt()
      )));
      out.put("pending", true);
      this.send(exchange, 200, out, null);
   }

   /**
    * M10 QoL: apply the reviewed server-side draft directly from the authenticated web session after an explicit
    * confirmation click. Internally this still mints and consumes the same one-time, revision-bound apply code and
    * calls {@link #apply}; the browser never supplies a target path, configuration payload, or apply code.
    *
    * <p>The browser confirmation is an intent signal, never the authority for a privileged change. When the
    * prepared apply code {@code needsConfirmation} (a privileged console action in the draft), the web endpoint refuses
    * to apply and returns {@code 409} with the one-time code; the operator runs
    * {@code /velocityconduit weditor apply <code> confirm} in the console/chat, which is the only confirm path.
    */
   private void handleWebApply(HttpExchange exchange, EditorActor actor, WebSessions.Session session) throws IOException {
      if (!this.applyLimiter.allow(this.rateLimitKey(exchange))) {
         this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      Map<String, Object> body = this.objectBody(exchange);
      if (!Boolean.TRUE.equals(body.get("confirmed"))) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.explicitConfirmationRequiredBeforeApplying"));
         return;
      }

      Object rawRevision = body.get("revision");
      if (!(rawRevision instanceof Number requestedRevision)) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.revisionFromReviewRequired"));
         return;
      }

      String expectedKind = string(body.get("kind"));
      String expectedName = string(body.get("name"));
      String expectedTarget = string(body.get("target"));
      DraftSession reviewedDraft = this.browser.service().sessions().find(actor.id()).orElse(null);
      if (reviewedDraft == null || reviewedDraft.revision() != requestedRevision.intValue()
         || !reviewedDraft.target().kind().name().equalsIgnoreCase(expectedKind)
         || !reviewedDraft.target().name().equals(expectedName)
         || !reviewedDraft.target().sourceName().equals(expectedTarget)) {
         this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.draftChangedSinceReviewReview"));
         return;
      }

      ApplyCode code = this.prepareApply(actor, session);
      DraftSession preparedDraft = this.browser.service().sessions().find(actor.id()).orElse(null);
      if (preparedDraft != reviewedDraft || code.revision() != requestedRevision.intValue()
         || !code.target().equals(expectedTarget)) {
         this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.draftChangedSinceReviewReview"));
         return;
      }

      // Privileged console/backend actions are never applied from the browser. Hand the operator the one-time code
      // for '/velocityconduit weditor apply <code> confirm' instead.
      if (code.needsConfirmation()) {
         this.send(exchange, 409, this.confirmationRequired(code), null);
         return;
      }

      ApplyResult result = this.apply(actor, code.code(), true);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("applied", result.applied());
      out.put("target", result.target());
      out.put("backup", result.backup());
      out.put("message", result.message());
      out.put("text", result.text() == null ? null : result.text().toJson());
      out.put("needsConfirmation", result.needsConfirmation());
      if (!result.applied()) {
         this.send(exchange, 409, out, null);
         return;
      }

      // The one-time apply code was consumed and the draft is closed, but keep this browser login active so the
      // operator can start another draft without returning to the console. Normal session expiry/logout still applies.
      this.send(exchange, 200, out, null);
   }

   /**
    * M10g: the {@code 409} body returned by the web apply route when a privileged change needs console confirmation. It
    * carries the freshly minted, revision-bound one-time code so the operator can run the confirm form; the browser
    * never applies it.
    */
   private Map<String, Object> confirmationRequired(ApplyCode code) {
      com.bachcter.velocityconduit.i18n.Text message = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.privilegedConfirm", "command", "/velocityconduit weditor apply " + code.code() + " confirm");
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("applied", false);
      out.put("needsConfirmation", true);
      out.put("code", code.code());
      out.put("target", code.target());
      out.put("revision", code.revision());
      out.put("expiresAt", code.expiresAt());
      out.put("message", message.english());
      out.put("text", message.toJson());
      return out;
   }

   /** A one-time apply code handed to the operator for {@code /velocityconduit weditor apply <code>}. */
   public record ApplyCode(
      String code, String target, int revision, boolean defaultTarget, boolean needsConfirmation, long expiresAt
   ) {
   }

   /** The result of running an apply code. {@code needsConfirmation} asks the operator to re-run with {@code confirm}. */
   public record ApplyResult(boolean applied, boolean needsConfirmation, String target, String backup, com.bachcter.velocityconduit.i18n.Text text) {
      /** The result in English. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }
   }

   /**
    * M10d step 4: validate the actor's detached draft and mint a one-time apply code bound to this proxy run, the
    * browser session, the actor, the resolved source, the draft revision and the base file fingerprint. Nothing is
    * written; the code only reaches the shared save path through {@link #apply}.
    */
   public ApplyCode prepareApply(EditorActor actor, WebSessions.Session session) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionEdit"));
      }

      DraftSession draft = this.browser.service().sessions().find(actor.id())
         .orElseThrow(() -> new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.noOpenDraftApplyMake")));
      DraftTarget target = draft.target();
      if (!TargetPolicy.writable(target)) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.web.livesAdministratorAuthoredFileEditor", "target", target.name(), "sourceName", target.sourceName()));
      }

      DraftValidator.Result validation = this.browser.service().validate(actor, draft);
      if (!validation.ok()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.draftHasValidationErrorsFix"));
      }

      boolean defaultTarget = TargetPolicy.classify(target) == TargetPolicy.Source.DEFAULT;
      boolean needsConfirmation = TargetPolicy.requiresConfirmation(target)
          || EditorBrowser.needsSecondConfirmation(draft, false);
      DraftSession.Confirmation confirmation = draft.newConfirmation();
      ApplyCodes.Entry entry = this.applyCodes.mint(
         this.instanceId, session.id(), actor.id(), target.sourceName(), draft.revision(), draft.baseFingerprint(),
         defaultTarget, needsConfirmation, confirmation, this.config().applyTtlMillis()
      );
      return new ApplyCode(
         entry.code(), entry.sourceName(), entry.revision(), entry.defaultTarget(), entry.needsConfirmation(), entry.expiresAt()
      );
   }

   /**
    * M10d step 5: re-check permission, instance, actor, session, target allow-list, revision and confirmation, then
    * consume the code atomically before calling the shared {@code EditorService.save} path (backup, atomic write, reload,
    * rollback). The one-time code is consumed and the saved draft is closed, but the authenticated browser session is
    * kept alive so the operator can return to the same editor tab and start another draft. Every later request still
    * re-checks the session and permissions. No web route reaches {@code save}: this is the only caller.
    */
   public ApplyResult apply(EditorActor actor, String code, boolean confirmed) {
      ApplyCodes.Entry found = this.applyCodes.peek(code).orElse(null);
      if (found == null) {
         return new ApplyResult(false, false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.applyCodeInvalidExpiredAlready"));
      }

      if (!this.instanceId.equals(found.instanceId())) {
         return new ApplyResult(false, false, found.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.applyCodeBelongsDifferentServer"));
      }

      if (actor == null || !actor.id().equals(found.actorId())) {
         return new ApplyResult(false, false, found.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.applyCodeBelongsDifferentOperator"));
      }

      if (!EditorPermission.canEdit(actor)) {
         return new ApplyResult(false, false, found.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.youNoLongerHaveEditor"));
      }

      if (found.needsConfirmation() && !confirmed) {
         return new ApplyResult(false, true, found.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.privilegedDraft"));
      }

      ApplyCodes.Entry entry = this.applyCodes.consume(code).orElse(null);
      if (entry == null) {
         return new ApplyResult(false, false, found.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.applyCodeInvalidExpiredAlready"));
      }

      if (this.sessions.find(entry.webSessionId()).isEmpty()) {
         return new ApplyResult(false, false, entry.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.browserSessionIssuedCodeHas"));
      }

      DraftSession draft = this.browser.service().sessions().find(actor.id()).orElse(null);
      if (draft == null) {
         return new ApplyResult(false, false, entry.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.draftNoLongerOpenStart"));
      }

      if (!draft.target().sourceName().equals(entry.sourceName())) {
         return new ApplyResult(false, false, entry.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.openDraftNoLongerTargets"));
      }

      if (draft.revision() != entry.revision()) {
         return new ApplyResult(false, false, entry.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.draftChangedSinceCodeWas"));
      }

      boolean confirmationRequiredNow = TargetPolicy.requiresConfirmation(draft.target())
         || EditorBrowser.needsSecondConfirmation(draft, false);
      if (confirmationRequiredNow && !entry.needsConfirmation()) {
         return new ApplyResult(false, false, entry.sourceName(), null,
            com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.sourceProvenanceConfirmationPolicyChanged"));
      }

      if (!TargetPolicy.writable(draft.target())) {
         return new ApplyResult(false, false, entry.sourceName(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.sourceWritable"));
      }

      ManagedFileWriter.Outcome outcome = this.browser.service().save(actor, draft, entry.confirmation());
      if (!outcome.saved()) {
         return new ApplyResult(false, false, entry.sourceName(), outcome.backup(), outcome.errorText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.saveFailed") : outcome.errorText());
      }

      // The one-time code has been consumed and EditorService.save closes the draft.
      // Keep the authenticated browser session active; the one-time code cannot be replayed and the session
      // remains scoped to the same actor with normal expiry/logout and per-request permission checks.
      // Treat the successful console confirmation as activity so the listener gives the operator a fresh window
      // to return to the existing browser tab.
      this.touchActivity();
      com.bachcter.velocityconduit.i18n.Text message = outcome.warningText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.applied")
         : com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.appliedWarning", "warning", outcome.warningText());
      return new ApplyResult(true, false, entry.sourceName(), outcome.backup(), message);
   }

   /**
    * The session view. It returns the session's CSRF token so a page reload (F5) can restore the double-submit token:
    * the cookie is {@code HttpOnly}, so the token is the only way the frontend can sign its POSTs, and GET is not a
    * state-changing method (the same-origin check already gates every API call that reaches here).
    */
   // ---- M15b: import --------------------------------------------------------------------------------

   /** The result of confirming an import code from the console or chat. */
   public record ImportConfirmResult(boolean applied, com.bachcter.velocityconduit.i18n.Text text, List<String> created, List<String> replaced) {
   }

   /** Confirms a browser-started import of a privileged plan; delegates to {@link ImportRoutes}. */
   public ImportConfirmResult confirmImport(EditorActor actor, String code) {
      return this.importRoutes.confirmImport(actor, code);
   }

   // ---- M15a: read-only export ------------------------------------------------------------------------

   private void handleSessionView(HttpExchange exchange, WebSessions.Session session, EditorActor actor) throws IOException {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("actor", this.actor(actor));
      out.put("permissions", this.permissions(actor));
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      // M10 add: the static event vocabulary, so the Add Trigger form offers exactly what the parser accepts.
      out.put("triggerEvents", this.browser.triggerSchema().eventIds());
      out.put("csrfToken", session.csrfToken());
      out.put("timing", this.timing(session, actor));
      // The Configs tab's sign-in section: how this page reaches the proxy. Read-only.
      Map<String, Object> connection = new LinkedHashMap<>();
      boolean relayed = exchange instanceof TunnelExchange;
      connection.put("via", relayed ? WebConfig.MODE_RELAY : WebConfig.MODE_LOCAL);
      connection.put("address", relayed ? this.config().relayUrl() : this.config().baseUrl());
      out.put("connection", connection);
      this.send(exchange, 200, out, null);
   }

   /**
    * M15d.2: relative durations (ms) so the page can show how long is left and warn before the session or the listener
    * ends. Measured after the request renewed both, each on the clock of the object that owns the deadline. Read-only.
    */
   private Map<String, Object> timing(WebSessions.Session session, EditorActor actor) {
      Map<String, Object> timing = new LinkedHashMap<>();
      timing.put("sessionTtlMs", this.sessions.sessionTtlMillis());
      timing.put("idleTimeoutMs", this.config().idleTimeoutMillis());
      timing.put("sessionRemainingMs", this.sessions.remainingMillis(session));
      timing.put("idleRemainingMs", Math.max(0L, this.idleMillisRemaining()));
      timing.put("hardRemainingMs", this.sessions.hardRemainingMillis(session));
      timing.put("signedInAgoMs", this.sessions.ageMillis(session));
      timing.put("maxLifetimeMs", this.sessions.maxLifetimeMillis());
      // M15c.4: how long the actor's draft survives without activity; absent when there is no draft.
      java.util.OptionalLong draftLeft = this.browser.draftRemainingMillis(actor);
      if (draftLeft.isPresent()) timing.put("draftRemainingMs", draftLeft.getAsLong());
      return timing;
   }

   /**
    * "+" in Weditor: adds 15 minutes to the time left on this browser session and on the listener's idle shutdown, within
    * one hour ahead and the sign-in cap. The person pressed it, so it is an authenticated, CSRF-protected POST; it changes
    * nothing else. Answers the new timing and how many milliseconds were actually added (0 at a limit).
    */
   private void handleExtend(HttpExchange exchange, WebSessions.Session session, EditorActor actor) throws IOException {
      if (!this.applyLimiter.allow(this.rateLimitKey(exchange))) {
         this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      long before = this.sessions.remainingMillis(session);
      WebSessions.Session extended = this.sessions.extend(session.id()).orElse(session);
      long added = Math.max(this.sessions.remainingMillis(extended) - before, 0L);
      this.extendIdle();
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("timing", this.timing(extended, actor));
      out.put("addedMs", added);
      out.put("csrfToken", extended.csrfToken());
      this.send(exchange, 200, out, null);
   }

   // ---- M13c/M13e: Weditor Configs draft, review and safe apply --------------------------------------------

   private void handleConfigs(HttpExchange exchange, String method, String path, EditorActor actor) throws IOException {
      try {
         if (path.equals("/api/configs")) {
            this.requireMethod(exchange, method, "GET");
            this.send(exchange, 200, this.browser.service().configSnapshot(actor), null);
            return;
         }

         if (path.equals("/api/configs/draft")) {
            this.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.objectBody(exchange);
            Object rawChanges = body.get("changes");
            if (!(rawChanges instanceof Map<?, ?> requested)) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.changesObjectApprovedConfigKeys"));
            }
            Map<String, Object> changes = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : requested.entrySet()) {
               if (!(entry.getKey() instanceof String key)) throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.configKeysStrings"));
               changes.put(key, entry.getValue());
            }
            Map<String, Object> out = this.browser.service().openConfigDraft(actor, string(body.get("fingerprint")), changes);
            this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/configs/review")) {
            this.requireMethod(exchange, method, "POST");
            this.objectBody(exchange); // POST is CSRF-protected; the review token is minted server-side.
            this.send(exchange, 200, this.browser.service().reviewConfigDraft(actor), null);
            return;
         }

         if (path.equals("/api/configs/apply")) {
            this.requireMethod(exchange, method, "POST");
            Map<String, Object> body = this.objectBody(exchange);
            Object rawRevision = body.get("revision");
            if (!(rawRevision instanceof Number revision) || revision.doubleValue() != Math.rint(revision.doubleValue())) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.revisionFromReviewRequired"));
            }
            ManagedFileWriter.Outcome outcome = this.browser.service().applyConfigDraft(
               actor, revision.intValue(), string(body.get("reviewToken")), Boolean.TRUE.equals(body.get("confirmed"))
            );
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("saved", outcome.saved());
            out.put("backup", outcome.backup());
            out.put("error", outcome.error());
            if (outcome.errorText() != null) {
               out.put("errorText", outcome.errorText().toJson());
            }
            out.put("warning", outcome.warning());
            out.put("warningText", outcome.warningText() == null ? null : outcome.warningText().toJson());
            out.put("diagnostics", outcome.problems().entries().stream().map(Object::toString).toList());
            out.put("diagnosticTexts", outcome.problems().entries().stream().map(entry -> com.bachcter.velocityconduit.i18n.Messages.text(entry).toJson()).toList());
            out.put("reloadApplied", outcome.report() != null && outcome.report().applied());
            out.put("snapshot", outcome.saved() ? this.browser.service().configSnapshot(actor) : null);
            this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/configs/discard")) {
            this.requireMethod(exchange, method, "POST");
            this.objectBody(exchange);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("discarded", this.browser.service().discardConfigDraft(actor));
            this.send(exchange, 200, out, null);
            return;
         }

         this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownConfigsRoute"));
      } catch (IOException | EditorService.ConfigConflictException | EditorService.EditorPermissionException | IllegalArgumentException e) {
         throw e;
      } catch (Exception e) {
         this.warn.accept(Messages.server("log.web.configsFailed", "error", e.getClass().getSimpleName()));
         this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.configurationOperationFailed"));
      }
   }

   // ---- M12c: backup browser and restore handoff -------------------------------------------------------

   /** Confirms a browser-started restore from the console or chat; delegates to {@link BackupRestoreRoutes}. */
   public BackupRestoreResult confirmBackupRestore(EditorActor actor, String code) {
      return this.backupRoutes.confirmBackupRestore(actor, code);
   }

   private void handleListing(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {      Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
      int page = parseInt(query.get("page"), 1);
      int pageSize = parseInt(query.get("pageSize"), DEFAULT_PAGE_SIZE);
      EditorBrowser.View view = this.browser.listing(actor, kind, query.get("query"), page, pageSize);
      if (!(view instanceof EditorBrowser.Listing listing)) {
         this.send(exchange, 200, WebViews.failure(failureOf(view)), null);
         return;
      }

      Map<String, Object> out = WebViews.listing(listing);
      try {
         out.put("files", this.fileRows(kind));
      } catch (IOException e) {
         this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.couldListYamlFiles", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
         return;
      }
      this.send(exchange, 200, out, null);
   }

   private void handleFileListing(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      this.browser.listing(actor, kind, "", 1, 1); // enforces the same browse permission as the definitions API
      try {
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("kind", kind == DraftTarget.Kind.COMMAND ? "command" : "trigger");
         out.put("files", this.fileRows(kind));
         this.send(exchange, 200, out, null);
      } catch (IOException e) {
         this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.couldListYamlFiles", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
      }
   }

   private List<Map<String, Object>> fileRows(DraftTarget.Kind kind) throws IOException {
      List<DefinitionEntry> definitions = this.browser.catalog().all(kind);
      List<Map<String, Object>> rows = new ArrayList<>();
      for (DefinitionFileManager.FileEntry file : this.browser.service().files().list(kind, definitions)) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("name", file.name());
         row.put("path", file.path());
         row.put("origin", file.origin());
         row.put("definitions", file.definitions());
         row.put("sizeBytes", file.sizeBytes());
         row.put("fingerprint", file.fingerprint());
         rows.add(row);
      }
      return rows;
   }

   private void handleFileDetail(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      this.browser.listing(actor, kind, "", 1, 1);
      for (Map<String, Object> file : this.fileRows(kind)) {
         if (name.equals(file.get("name"))) {
            this.send(exchange, 200, file, null);
            return;
         }
      }
      this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.yamlFileFound"));
   }

   private void handleFileCreate(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      DefinitionFileManager.Mutation mutation = this.browser.service().files().create(actor, kind, string(body.get("name")));
      this.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   private void handleFileRename(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String oldName) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      String sourcePath = (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + oldName;
      if (this.actorHasDraftFor(actor, sourcePath)) {
         this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.discardApplyOpenDraftFile"));
         return;
      }
      DefinitionFileManager.Mutation mutation = this.browser.service().files().rename(
         actor, kind, oldName, string(body.get("name")), string(body.get("fingerprint")),
         Boolean.TRUE.equals(body.get("confirmed"))
      );
      this.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   private void handleFileDelete(HttpExchange exchange, EditorActor actor, WebSessions.Session session, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      String sourcePath = (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + name;
      if (this.actorHasDraftFor(actor, sourcePath)) {
         this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.discardApplyOpenDraftFile2"));
         return;
      }

      String fingerprint = string(body.get("fingerprint"));
      DefinitionFileManager.FileEntry file = this.browser.service().files().list(kind, List.of()).stream()
         .filter(entry -> entry.name().equals(name)).findFirst().orElse(null);
      if (file != null && !"editor".equals(file.origin())) {
         if (!this.applyLimiter.allow(this.rateLimitKey(exchange))) {
            this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }
         if (fingerprint == null || !fingerprint.equals(file.fingerprint())) {
            this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.yamlFileChangedSinceWas"));
            return;
         }
         String code = this.mintFileDeleteCode(session, actor, kind, name, fingerprint);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("changed", false);
         out.put("confirmationRequired", true);
         out.put("needsConsoleConfirmation", true);
         out.put("code", code);
         out.put("command", "/velocityconduit weditor delete " + code + " confirm");
         out.put("path", sourcePath);
         out.put("origin", file.origin());
         com.bachcter.velocityconduit.i18n.Text deleteMessage = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.deleteConfirm", "origin", file.origin());
         out.put("message", deleteMessage.english());
         out.put("text", deleteMessage.toJson());
         this.send(exchange, 409, out, null);
         return;
      }

      DefinitionFileManager.Mutation mutation = this.browser.service().files().delete(
         actor, kind, name, fingerprint, Boolean.TRUE.equals(body.get("confirmed"))
      );
      this.send(exchange, mutation.status(), this.fileMutationBody(mutation), null);
   }

   private String mintFileDeleteCode(WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, String fingerprint) {
      synchronized (this.pendingFileDeletes) {
         long now = this.clock.getAsLong();
         this.pendingFileDeletes.values().removeIf(entry -> entry.expiresAt() <= now);
         String code;
         do {
            StringBuilder value = new StringBuilder(32);
            for (int i = 0; i < 32; i++) value.append(DELETE_CODE_ALPHABET[this.deleteCodeRandom.nextInt(DELETE_CODE_ALPHABET.length)]);
            code = value.toString();
         } while (this.pendingFileDeletes.containsKey(code));
         this.pendingFileDeletes.put(code, new PendingFileDelete(
            code, this.instanceId, session.id(), actor.id(), kind, name, fingerprint, now + DELETE_CODE_TTL_MILLIS
         ));
         return code;
      }
   }

   /** Confirms a whole-file delete only from the proxy console, consuming a one-time code bound to the file fingerprint. */
   public FileDeleteResult confirmFileDelete(EditorActor actor, String code) {
      if (actor == null || !WebActors.CONSOLE_ID.equals(actor.id()) || !EditorPermission.canEdit(actor)) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.wholeFileDeletionConfirmationRun"));
      }

      PendingFileDelete pending;
      synchronized (this.pendingFileDeletes) {
         pending = this.pendingFileDeletes.get(code);
         if (pending == null || pending.expiresAt() <= this.clock.getAsLong()) {
            this.pendingFileDeletes.remove(code);
            return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.deleteCodeInvalidExpiredAlready"));
         }
         this.pendingFileDeletes.remove(code);
      }

      if (!this.instanceId.equals(pending.instanceId()) || this.sessions.find(pending.sessionId()).isEmpty()) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.browserSessionProxyRunIssued2"));
      }
      EditorActor initiatingActor = this.actors.resolve(pending.actorId());
      if (initiatingActor == null || !EditorPermission.canEdit(initiatingActor)) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.initiatingOperatorNoLongerHas"));
      }

      try {
         DefinitionFileManager.FileEntry current = this.browser.service().files().list(pending.kind(), List.of()).stream()
            .filter(entry -> entry.name().equals(pending.name())).findFirst().orElse(null);
         if (current == null || !pending.fingerprint().equals(current.fingerprint())) {
            return new FileDeleteResult(false, current == null ? null : current.path(), null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.yamlFileChangedWasRemoved"));
         }
         DefinitionFileManager.Mutation mutation = this.browser.service().files().delete(
            actor, pending.kind(), pending.name(), pending.fingerprint(), true
         );
         return new FileDeleteResult(mutation.changed(), mutation.path(), mutation.backup(), mutation.text());
      } catch (Exception e) {
         return new FileDeleteResult(false, null, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.couldConfirmYamlDeletion", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
      }
   }

   private boolean actorHasDraftFor(EditorActor actor, String path) {
      return this.browser.currentDraft(actor).map(draft -> draft.file().equals(path)).orElse(false);
   }

   private Map<String, Object> fileMutationBody(DefinitionFileManager.Mutation mutation) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("changed", mutation.changed());
      out.put("confirmationRequired", mutation.confirmationRequired());
      out.put("defaultRecreated", mutation.defaultRecreated());
      out.put("path", mutation.path());
      out.put("origin", mutation.origin());
      out.put("backup", mutation.backup());
      out.put("message", mutation.message());
      out.put("text", mutation.text() == null ? null : mutation.text().toJson());
      return out;
   }

   /**
    * M10 add: creates a new definition in the actor's detached draft. The web layer only collects the name and, for a
    * trigger, the starting event (plus an optional scope); every field is validated by the shared core. Nothing is
    * written and no reload happens: the new definition lives in the draft until the shared apply path runs. A bad or
    * duplicate name is refused by {@link EditorBrowser#create} before any draft is opened, so an existing draft is never
    * replaced or corrupted by a failed Add.
    */
   private void handleCreate(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      String name = string(body.get("name"));
      Map<String, Object> initial = new LinkedHashMap<>();
      if (kind == DraftTarget.Kind.TRIGGER) {
         String event = string(body.get("event"));
         if (event == null || event.isBlank()) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.triggerNeedsEventStartFrom"));
            return;
         }

         String normalised = event.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
         if (this.browser.triggerSchema().event(normalised) == null) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.knownEventValid", "event", event, "eventIds", String.join(", ", this.browser.triggerSchema().eventIds())));
            return;
         }

         initial.put("on", List.of(normalised));
         String scope = string(body.get("scope"));
         if (scope != null && !scope.isBlank()) {
            initial.put("scope", scope.trim().toLowerCase(Locale.ROOT));
         }
      } else {
         String type = string(body.get("type"));
         if (type != null && !type.isBlank()) {
            initial.put("type", type.trim().toLowerCase(Locale.ROOT));
            if (this.browser.registries().commands().has(type, CommandTypeRegistry.Capability.ACTION_LIST)) {
               initial.put("actions", List.of());
            }
         }
      }

      // The web Add form may select an existing YAML source. EditorBrowser re-resolves the basename against the
      // server-owned file list and rejects stale, unknown or out-of-directory targets.
      String targetFile = string(body.get("targetFile"));
      EditorBrowser.Operation operation = this.browser.create(actor, kind, name, initial, targetFile);
      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("name", name);
      out.put("kind", kind.name().toLowerCase(Locale.ROOT));
      this.send(exchange, 200, out, null);
   }

   /**
    * M10 add: the trigger event/scope settings form. Every mutation goes through the shared trigger editor in the core
    * (via {@link EditorBrowser}), so the event vocabulary and field rules cannot drift from the parser; nothing is written.
    */
   /**
    * M13F F2 compare-and-set. A mutation body may carry the {@code revision} of the Draft the client last saw. A
    * mismatch answers {@code 409 REVISION_CONFLICT} with the current Draft summary and applies nothing; a body without
    * {@code revision} stays unconditional so existing clients keep working.
    *
    * @return {@code true} when the mutation may proceed; {@code false} after the conflict response was sent
    */
   private boolean revisionOk(
      HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, Map<String, Object> body
   ) throws IOException {
      Object raw = body.get("revision");
      Integer expected = null;
      if (raw != null) {
         if (!(raw instanceof Number number) || number.doubleValue() != Math.rint(number.doubleValue())) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.revisionWholeNumber"));
         }

         expected = number.intValue();
      }

      try {
         this.browser.requireRevision(actor, kind, name, expected);
         return true;
      } catch (EditorBrowser.RevisionConflictException e) {
         Map<String, Object> out = WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of(e));
         out.put("code", "REVISION_CONFLICT");
         out.put("expectedRevision", e.expectedRevision());
         out.put("revision", e.currentRevision());
         out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
         this.send(exchange, 409, out, null);
         return false;
      }
   }

   private void handleTriggerSettings(HttpExchange exchange, EditorActor actor, String name) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      if (!this.revisionOk(exchange, actor, DraftTarget.Kind.TRIGGER, name, body)) {
         return;
      }

      String op = string(body.get("op"));
      EditorBrowser.Operation operation = switch (op == null ? "" : op) {
         case "event" -> this.browser.setTriggerEvents(actor, name, List.of(string(body.get("event"))));
         case "events" -> this.browser.setTriggerEvents(actor, name, stringList(body.get("events")));
         case "scope" -> this.browser.setTriggerScope(actor, name, string(body.get("scope")));
         case "settings" -> this.browser.setTriggerSettings(actor, name, stringList(body.get("events")), string(body.get("scope")));
         case "field" -> this.browser.setTriggerField(
            actor, name, string(body.get("field")), body.get("value"), Boolean.TRUE.equals(body.get("clear"))
         );
         default -> null;
      };
      if (operation == null) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownTriggerSettingsOp", "op", op));
         return;
      }

      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("trigger", WebViews.triggerSettings(this.browser.draftTriggerSettings(actor, name)));
      this.send(exchange, 200, out, null);
   }

   private void handleDetail(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      EditorBrowser.View view = this.browser.detail(actor, kind, name);
      if (view instanceof EditorBrowser.Failure failure) {
         this.send(exchange, 404, WebViews.failure(failure.text()), null);
         return;
      }

      EditorBrowser.Detail detail = (EditorBrowser.Detail)view;
      EditorBrowser.ActionList actions = null;
      EditorBrowser.CommandForm form = null;
      EditorBrowser.TriggerSettings trigger = null;
      if (kind == DraftTarget.Kind.COMMAND) {
         // Derive type from the actor's current draft form, not only the live catalog entry: the type may have changed
         // in the draft. Sequence commands need both their invocation fields and the action-block editor.
         form = commandFormOrNull(this.browser.draftCommandForm(actor, kind, name));
         if (form != null && this.browser.registries().commands().has(form.type(), CommandTypeRegistry.Capability.ACTION_LIST)) {
            actions = actionListOrNull(this.browser.draftActionList(actor, kind, name));
         }
      } else {
         // M10 fix B: a trigger's action blocks are edited through the same block editor.
         actions = actionListOrNull(this.browser.draftActionList(actor, kind, name));
         // M10 add: a trigger also exposes its event/scope settings so a new trigger can be made complete and valid.
         trigger = this.browser.draftTriggerSettings(actor, name);
      }

      this.send(exchange, 200, WebViews.detail(detail, actions, form, trigger), null);
   }

   /**
    * The switch of a definition with a privileged console/backend action. Nothing is written from the browser: the one
    * change (enabled true or false) becomes this person's draft, and the answer carries the one-time apply code for
    * {@code /velocityconduit weditor apply <code> confirm}, exactly as Review & apply would. The hot path has already
    * refused when a changed draft targets the same file, so the draft holds this change only; when it does not
    * validate, it is discarded and nothing changes.
    */
   private void handleConfirmedToggle(
      HttpExchange exchange, WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, boolean enabled
   ) throws IOException {
      if (!this.applyLimiter.allow(this.rateLimitKey(exchange))) {
         this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
         return;
      }

      EditorBrowser.Operation operation = this.browser.setEnabled(actor, kind, name, enabled);
      if (!operation.validation().ok()) {
         Map<String, Object> out = this.draftValidation(actor, operation.validation());
         this.browser.cancel(actor);
         out.put("draft", null);
         com.bachcter.velocityconduit.i18n.Text failed = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.toggleNotValid");
         out.put("message", failed.english());
         out.put("text", failed.toJson());
         this.send(exchange, 422, out, null);
         return;
      }

      ApplyCode code = this.prepareApply(actor, session);
      Map<String, Object> out = this.confirmationRequired(code);
      out.put("enabled", enabled);
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      this.send(exchange, 200, out, null);
   }

   private static EditorBrowser.ActionList actionListOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.ActionList list ? list : null;
   }

   private static EditorBrowser.CommandForm commandFormOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.CommandForm form ? form : null;
   }

   /**
    * M10c definition sub-routes: {@code /actions}, {@code /form} and {@code /field} edit a detached draft.
    * The {@code /enabled} sub-route is the narrow hot-toggle exception: it writes only the enabled flag through the
    * shared backup, validation, atomic-write and reload/rollback path, without creating a draft. A definition with a
    * privileged console/backend action is the exception to the exception, in both directions: see
    * {@link #handleConfirmedToggle}.
    */
   private void handleDefinitionAction(
      HttpExchange exchange, String method, WebSessions.Session session, EditorActor actor, DraftTarget.Kind kind, String name, String action
   ) throws IOException {
      // M30: a dry run of the trigger (M31: or of the command), and clearing one player's counters of a trigger
      if (action.equals("dryrun") || action.equals("reset")) {
         if (action.equals("reset") && kind != DraftTarget.Kind.TRIGGER) {
            this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
            return;
         }

         this.requireMethod(exchange, method, "POST");
         if (action.equals("dryrun")) this.handleDryRun(exchange, actor, kind, name);
         else this.handleCounterReset(exchange, actor, name);
         return;
      }

      if (action.equals("enabled")) {
         this.requireMethod(exchange, method, "POST");
         Map<String, Object> body = objectBody(exchange);
         Object rawEnabled = body.get("enabled");
         if (!(rawEnabled instanceof Boolean enabled)) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.enabledBoolean"));
            return;
         }

         EditorService.ImmediateToggleResult toggle = this.browser.setEnabledImmediately(actor, kind, name, enabled);
         if (toggle.needsConfirmation()) {
            this.handleConfirmedToggle(exchange, session, actor, kind, name, enabled);
            return;
         }
         ManagedFileWriter.Outcome outcome = toggle.outcome();
         if (!outcome.saved()) {
            int status = outcome.problems() != null && outcome.problems().hasErrors() ? 422 : 500;
            com.bachcter.velocityconduit.i18n.Text failure = outcome.error() == null || outcome.error().isBlank()
               ? com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.toggleFailed") : outcome.errorText();
            String normalisedFailure = failure.english().toLowerCase(Locale.ROOT);
            if (normalisedFailure.contains("changed on disk") || normalisedFailure.contains("changed while")
               || normalisedFailure.contains("already in progress")) {
               status = 409;
            }
            this.error(exchange, status, failure);
            return;
         }

         Map<String, Object> out = new LinkedHashMap<>();
         out.put("enabled", toggle.enabled());
         out.put("changed", toggle.changed());
         out.put("backup", outcome.backup());
         out.put("warning", outcome.warning());
         out.put("warningText", outcome.warningText() == null ? null : outcome.warningText().toJson());
         com.bachcter.velocityconduit.i18n.Text toggled = toggle.changed()
            ? com.bachcter.velocityconduit.i18n.Text.of(enabled ? "diag.webServer.enabledNow" : "diag.webServer.disabledNow", "kind", kind.name().toLowerCase(Locale.ROOT), "name", name)
            : com.bachcter.velocityconduit.i18n.Text.of(enabled ? "diag.webServer.alreadyEnabled" : "diag.webServer.alreadyDisabled", "name", name);
         out.put("message", toggled.english());
         out.put("text", toggled.toJson());
         this.send(exchange, 200, out, null);
         return;
      }

      if (action.equals("actions")) {
         if (method.equals("GET")) {
            this.handleActionList(exchange, actor, kind, name);
         } else if (method.equals("POST")) {
            this.handleActionMutation(exchange, actor, kind, name);
         } else {
            this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }

         return;
      }

      if (action.equals("steps") || action.equals("subcommands")) {
         boolean steps = action.equals("steps");
         if (method.equals("GET")) {
            this.handleNestedList(exchange, actor, kind, name, steps);
         } else if (method.equals("POST")) {
            this.handleNestedMutation(exchange, actor, kind, name, steps);
         } else {
            this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
         }

         return;
      }

      // M34d: rename or delete one definition of a YAML file. Like every edit it stages a draft; nothing is written
      // until the draft is applied, which validates the whole result and keeps a backup.
      if (action.equals("rename") || action.equals("delete")) {
         this.requireMethod(exchange, method, "POST");
         this.handleDefinitionRemoval(exchange, actor, kind, name, action.equals("rename"));
         return;
      }

      if (action.equals("form")) {
         this.requireMethod(exchange, method, "POST");
         this.handleForm(exchange, actor, kind, name);
         return;
      }

      if (action.equals("field")) {
         this.requireMethod(exchange, method, "POST");
         this.handleField(exchange, actor, kind, name);
         return;
      }

      if (action.equals("trigger")) {
         if (kind != DraftTarget.Kind.TRIGGER) {
            this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
            return;
         }

         this.requireMethod(exchange, method, "POST");
         this.handleTriggerSettings(exchange, actor, name);
         return;
      }

      this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
   }

   /** M34d: {@code POST /api/<kind>/<name>/rename} (body {@code to}) and {@code /delete}: a draft that moves or removes the definition. */
   private void handleDefinitionRemoval(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean rename) throws IOException {
      Map<String, Object> body = this.objectBody(exchange);
      String to = rename ? string(body.get("to")) : null;
      if (rename && (to == null || to.isBlank())) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.newNameRequired"));
         return;
      }

      EditorBrowser.Operation operation = rename
         ? this.browser.rename(actor, kind, name, to.trim())
         : this.browser.delete(actor, kind, name);
      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      out.put("kind", kind.name().toLowerCase(Locale.ROOT));
      out.put("name", name);
      out.put("op", rename ? "rename" : "delete");
      if (rename) {
         out.put("to", to.trim());
      }

      this.send(exchange, 200, out, null);
   }

   private void handleActionList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      String slot = parseQuery(exchange.getRequestURI().getRawQuery()).get("slot");
      EditorBrowser.View view = this.browser.draftActionList(actor, kind, name, slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         this.send(exchange, 404, WebViews.failure(failureOf(view)), null);
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      out.put("actions", WebViews.actionList(list, this.browser.registries().actions()));
      this.send(exchange, 200, out, null);
   }

   private void handleActionMutation(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String op = string(body.get("op"));
      String slot = string(body.get("slot"));
      EditorBrowser.Operation operation = switch (op == null ? "" : op) {
         case "add" -> this.browser.addAction(actor, kind, name, slot, string(body.get("type")), fields(body.get("fields")));
         case "copy" -> this.browser.duplicateAction(actor, kind, name, slot, intField(body, "index"));
         case "remove" -> this.browser.deleteAction(actor, kind, name, slot, intField(body, "index"));
         case "move" -> this.browser.moveAction(actor, kind, name, slot, intField(body, "index"), intField(body, "delta"));
         case "edit" -> this.browser.editAction(
            actor, kind, name, slot, intField(body, "index"), string(body.get("type")), fields(body.get("fields"))
         );
         default -> null;
      };
      if (operation == null) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownActionOp", "op", op));
         return;
      }

      this.sendMutation(exchange, actor, operation.validation(), operation.session().target().kind(), operation.session().target().name(), slot);
   }

   /** M13F F4.2/F4.3: the console_command step list or the subcommand list of a command. */
   private void handleNestedList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean steps) throws IOException {
      EditorBrowser.View view = steps ? this.browser.stepList(actor, kind, name) : this.browser.subcommandList(actor, kind, name);
      if (view instanceof EditorBrowser.Failure failure) {
         this.send(exchange, 404, WebViews.failure(failure.text()), null);
         return;
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      out.put(steps ? "steps" : "subcommands", nestedView(view));
      this.send(exchange, 200, out, null);
   }

   private Map<String, Object> nestedView(EditorBrowser.View view) {
      if (view instanceof EditorBrowser.StepList list) {
         return WebViews.stepList(list);
      }

      return view instanceof EditorBrowser.SubcommandList list ? WebViews.subcommandList(list, this.browser.registries().commands()) : null;
   }

   private void handleNestedMutation(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, boolean steps) throws IOException {
      Map<String, Object> body = objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String op = string(body.get("op"));
      String op0 = op == null ? "" : op;
      EditorBrowser.Operation operation = null;
      if (steps) {
         String key = string(body.get("key"));
         operation = switch (op0) {
            case "add" -> this.browser.addStep(actor, kind, name, fields(body.get("fields")));
            case "edit" -> this.browser.editStep(actor, kind, name, key, fields(body.get("fields")));
            case "remove" -> this.browser.deleteStep(actor, kind, name, key);
            case "copy" -> this.browser.copyStep(actor, kind, name, key);
            case "move" -> this.browser.moveStep(actor, kind, name, key, intField(body, "delta"));
            default -> null;
         };
      } else {
         String child = string(body.get("child"));
         operation = switch (op0) {
            case "add" -> this.browser.addSubcommand(actor, kind, name, child, string(body.get("type")), fields(body.get("fields")));
            case "edit" -> this.browser.editSubcommand(actor, kind, name, child, string(body.get("type")), fields(body.get("fields")));
            case "remove" -> this.browser.deleteSubcommand(actor, kind, name, child);
            case "rename" -> this.browser.renameSubcommand(actor, kind, name, child, string(body.get("to")));
            case "move" -> this.browser.moveSubcommand(actor, kind, name, child, intField(body, "delta"));
            default -> null;
         };
      }

      if (operation == null) {
         this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownOp", "op", op));
         return;
      }

      Map<String, Object> out = this.draftValidation(actor, operation.validation());
      EditorBrowser.View view = steps ? this.browser.stepList(actor, kind, name) : this.browser.subcommandList(actor, kind, name);
      out.put(steps ? "steps" : "subcommands", nestedView(view));
      this.send(exchange, 200, out, null);
   }

   private void handleForm(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      EditorBrowser.Operation operation = this.browser.applyCommandForm(
         actor, kind, name, string(body.get("type")), fields(body.get("fields"))
      );
      this.sendFormResult(exchange, actor, kind, name, operation.validation());
   }

   private void handleField(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Object> body = objectBody(exchange);
      if (!this.revisionOk(exchange, actor, kind, name, body)) {
         return;
      }

      String field = string(body.get("field"));
      EditorBrowser.Operation operation = Boolean.TRUE.equals(body.get("clear"))
         ? this.browser.clearCommandField(actor, kind, name, field)
         : this.browser.setCommandField(actor, kind, name, field, body.get("value"));
      this.sendFormResult(exchange, actor, kind, name, operation.validation());
   }

   /** The refreshed draft + validation + action blocks after a block mutation. */
   private void sendMutation(
      HttpExchange exchange, EditorActor actor, DraftValidator.Result validation, DraftTarget.Kind kind, String name, String slot
   ) throws IOException {
      Map<String, Object> out = this.draftValidation(actor, validation);
      EditorBrowser.View view = this.browser.draftActionList(actor, kind, name, slot);
      out.put("actions", view instanceof EditorBrowser.ActionList list ? WebViews.actionList(list, this.browser.registries().actions()) : null);
      this.send(exchange, 200, out, null);
   }

   /**
    * M10 fix B: the refreshed draft + validation + command form after a form/field edit, so the form editor always
    * re-renders from the server's response and cannot drift from the draft.
    */
   private void sendFormResult(
      HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String name, DraftValidator.Result validation
   ) throws IOException {
      Map<String, Object> out = this.draftValidation(actor, validation);
      EditorBrowser.View view = this.browser.draftCommandForm(actor, kind, name);
      out.put("form", view instanceof EditorBrowser.CommandForm form ? WebViews.commandForm(form) : null);
      this.send(exchange, 200, out, null);
   }

   private Map<String, Object> draftValidation(EditorActor actor, DraftValidator.Result validation) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      out.put("validation", WebViews.validation(validation));
      return out;
   }

   // ---- static assets ------------------------------------------------------------------------------

   private void handleStatic(HttpExchange exchange) throws IOException {
      try {
         this.applySecurityHeaders(exchange);
         String path = exchange.getRequestURI().getPath();
         if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
            this.error(exchange, 405, com.bachcter.velocityconduit.i18n.Text.of("diag.web.methodAllowed"));
            return;
         }

         if (path.equals("/") || path.isEmpty()) {
            path = "/index.html";
         }

         // Static assets only: no traversal, no arbitrary files. A miss is a plain 404.
         if (path.contains("..") || path.contains("//") || path.indexOf('\\') >= 0) {
            this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.found"));
            return;
         }

         byte[] bytes = languagePayload(this.languages.get(), path);
         if (bytes == null) {
            String resource = switch (path) {
               case "/index.html" -> WEB_ROOT + "/index.html";
               case "/style.css" -> WEB_ROOT + "/style.css";
               // M22: the page script is split into web/js/<name>.js; only a plain lower-case file name is served
               default -> SCRIPT_PATH.matcher(path).matches() ? WEB_ROOT + path : localizedResource(path);
            };
            if (resource == null) {
               this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.found"));
               return;
            }

            try (InputStream stream = WebServer.class.getResourceAsStream(resource)) {
               if (stream == null) {
                  this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.found"));
                  return;
               }

               bytes = stream.readAllBytes();
            }
         }

         String etag = entityTag(bytes);
         Headers headers = exchange.getResponseHeaders();
         headers.set("Content-Type", contentType(path));
         // Revalidate every use so a plugin upgrade is visible immediately, while an unchanged asset can
         // be served from the browser's cache after a lightweight 304 response.
         headers.set("Cache-Control", "no-cache, must-revalidate");
         headers.set("Pragma", "no-cache");
         headers.set("Expires", "0");
         headers.set("ETag", etag);
         if (matchesIfNoneMatch(exchange, etag)) {
            exchange.sendResponseHeaders(304, -1);
            return;
         }

         exchange.sendResponseHeaders(200, bytes.length);
         try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
         }
      } finally {
         exchange.close();
      }
   }

   /**
    * M13a/M13b: bundled locale bundles and Wiki pages. Only these exact shapes resolve, so a request can never name an
    * arbitrary classpath resource: {@code /i18n/<locale>.json}, {@code /wiki/index.json} and
    * {@code /wiki/<locale>/<page>.md}. A shape that matches but is not packaged is a plain 404 from the caller.
    */
   public static String localizedResource(String path) {
      if (path == null) {
         return null;
      }

      if (path.equals("/wiki/index.json")) {
         return WEB_ROOT + "/wiki/index.json";
      }

      if (WIKI_PAGE_PATH.matcher(path).matches()) {
         return WEB_ROOT + path;
      }

      return null;
   }

   /**
    * Interface text generated from the language catalog (bundled plus the server's lang/ folder), so a language added
    * as a file appears without any code change:
    * <ul>
    *   <li>{@code /i18n/index.json} — the default language and every available language with its own name;</li>
    *   <li>{@code /i18n/<code>.json} — that language's messages as a flat key → text map (the page falls back to English);</li>
    *   <li>{@code /wiki/<code>/<page>.md} — a page the server owner placed in {@code lang/wiki/<code>/}, which wins over
    *       the bundled page.</li>
    * </ul>
    * Returns null for any other path (or an unknown language/page), so the caller serves a bundled asset or a 404.
    */
   public static byte[] languagePayload(LanguageCatalog catalog, String path) {
      if (catalog == null || path == null) {
         return null;
      }

      if (path.equals("/i18n/index.json")) {
         List<Map<String, Object>> languages = new ArrayList<>();
         for (LanguageCatalog.Language language : catalog.languages()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", language.code());
            row.put("name", language.name());
            languages.add(row);
         }

         Map<String, Object> body = new LinkedHashMap<>();
         body.put("default", LanguageCatalog.DEFAULT_LANGUAGE);
         body.put("languages", languages);
         return Json.write(body).getBytes(StandardCharsets.UTF_8);
      }

      if (LOCALE_BUNDLE_PATH.matcher(path).matches()) {
         String code = path.substring("/i18n/".length(), path.length() - ".json".length());
         return catalog.language(code).map(language -> Json.write(language.messages()).getBytes(StandardCharsets.UTF_8)).orElse(null);
      }

      if (WIKI_PAGE_PATH.matcher(path).matches()) {
         String rest = path.substring("/wiki/".length(), path.length() - ".md".length());
         int slash = rest.indexOf('/');
         return catalog.serverWikiPage(rest.substring(0, slash), rest.substring(slash + 1)).orElse(null);
      }

      return null;
   }

   private static final java.util.regex.Pattern LOCALE_BUNDLE_PATH =
      java.util.regex.Pattern.compile("/i18n/[a-z]{2,3}(?:-[a-z0-9]{2,8})?\\.json");
   private static final java.util.regex.Pattern WIKI_PAGE_PATH =
      java.util.regex.Pattern.compile("/wiki/[a-z]{2,3}(?:-[a-z0-9]{2,8})?/[a-z0-9]+(?:-[a-z0-9]+){0,7}\\.md");

   // ---- helpers ------------------------------------------------------------------------------------

   private static String entityTag(byte[] bytes) {
      try {
         return "\"" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)) + "\"";
      } catch (java.security.NoSuchAlgorithmException impossible) {
         // SHA-256 is required by every Java implementation.
         throw new IllegalStateException("SHA-256 is unavailable", impossible);
      }
   }

   /** Uses weak comparison for If-None-Match, as required for GET/HEAD cache validation. */
   private static boolean matchesIfNoneMatch(HttpExchange exchange, String currentTag) {
      List<String> values = exchange.getRequestHeaders().get("If-None-Match");
      if (values == null || values.isEmpty()) {
         return false;
      }

      for (String value : values) {
         if (value == null) {
            continue;
         }
         for (String candidate : value.split(",")) {
            String tag = candidate.trim();
            if (tag.equals("*")) {
               return true;
            }
            if (tag.startsWith("W/")) {
               tag = tag.substring(2).trim();
            }
            if (tag.equals(currentTag)) {
               return true;
            }
         }
      }
      return false;
   }

   private static com.bachcter.velocityconduit.i18n.Text failureOf(EditorBrowser.View view) {
      return view instanceof EditorBrowser.Failure failure ? failure.text() : com.bachcter.velocityconduit.i18n.Text.of("diag.web.unavailable");
   }

   private Map<String, Object> actor(EditorActor actor) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("id", actor.id().toString());
      out.put("console", actor.id().equals(WebActors.CONSOLE_ID));
      return out;
   }

   private List<String> permissions(EditorActor actor) {
      List<String> held = new ArrayList<>();
      for (String node : Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED)) {
         if (actor.hasPermission(node)) {
            held.add(node);
         }
      }

      return held;
   }

   private WebSessions.Session sessionFromCookie(HttpExchange exchange) {
      String cookie = firstHeader(exchange.getRequestHeaders(), "Cookie");
      if (cookie == null) {
         return null;
      }

      for (String part : cookie.split(";")) {
         String trimmed = part.trim();
         int equals = trimmed.indexOf('=');
         if (equals > 0 && trimmed.substring(0, equals).equals(WebSessions.COOKIE)) {
            return this.sessions.findAndRenew(trimmed.substring(equals + 1)).orElse(null);
         }
      }

      return null;
   }

   private boolean csrfOk(HttpExchange exchange, WebSessions.Session session) {
      String header = firstHeader(exchange.getRequestHeaders(), "X-CSRF-Token");
      return header != null && constantTimeEquals(header, session.csrfToken());
   }

   private boolean sameOrigin(HttpExchange exchange) {
      if (exchange instanceof TunnelExchange) {
         // M26: no other page can send on a channel; its frames are authenticated by the channel key.
         return true;
      }
      String origin = firstHeader(exchange.getRequestHeaders(), "Origin");
      if (origin == null || origin.isBlank() || origin.equals("null")) {
         return origin == null; // a browser always sends Origin on state-changing calls; allow non-browser clients only
      }

      String normalised = origin.trim();
      if (normalised.endsWith("/")) {
         normalised = normalised.substring(0, normalised.length() - 1);
      }

      for (String allowed : this.allowedOrigins()) {
         if (normalised.equalsIgnoreCase(allowed)) {
            return true;
         }
      }

      // A forwarded loopback port (ssh -L 8080:127.0.0.1:38123, docker -p 127.0.0.1:8080:38123): the page and its calls
      // share that one origin. Any other page on this machine has a different port, so it is still refused.
      String host = firstHeader(exchange.getRequestHeaders(), "Host");
      return host != null && loopbackAuthority(host) && normalised.equalsIgnoreCase("http://" + host.trim());
   }

   /**
    * Whether {@code host} is a loopback name with an explicit port ({@code localhost:8080}, {@code 127.0.0.1:8080},
    * {@code [::1]:8080}). Only a browser on this machine, or one at the end of a port forward to it, sends that; a DNS
    * rebinding page sends its own name, so accepting any port keeps that guard.
    */
   static boolean loopbackAuthority(String host) {
      String value = host.trim().toLowerCase(Locale.ROOT);
      int colon = value.lastIndexOf(':');
      if (colon <= 0 || colon == value.length() - 1 || value.endsWith("]")) {
         return false;
      }

      String name = value.substring(0, colon);
      String port = value.substring(colon + 1);
      if (!port.chars().allMatch(Character::isDigit) || port.length() > 5 || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535) {
         return false;
      }

      return name.equals("localhost") || name.equals("[::1]") || name.matches("127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
   }

   private Set<String> allowedOrigins() {
      Set<String> origins = new LinkedHashSet<>();
      origins.add(this.config().baseUrl());
      String bind = this.config().bind() == null ? "127.0.0.1" : this.config().bind().trim();
      origins.add("http://" + bind + ":" + this.port());
      origins.add("https://" + bind + ":" + this.port());

      // A browser that directly visits the server's LAN address uses that address as Origin, not the wildcard.
      // M10g: only when the operator opts into cleartext LAN HTTP; otherwise a wildcard bind accepts just the
      // configured public base URL and loopback, so a plain-HTTP local-IP origin can never be used.
      if (this.config().lanPath()) {
         if (this.config().wildcardBind()) {
            for (String address : this.localIpv4Addresses()) {
               origins.add("http://" + address + ":" + this.port());
            }
         }
         for (String name : this.config().lanHosts()) {
            origins.add("http://" + name + ":" + this.port());
         }
      }

      return origins;
   }

   /**
    * M10e host-header check: the {@code Host} header must name an address we actually serve (the configured bind, the
    * public base URL, or a loopback name) with our real port. This blocks host-header poisoning and DNS-rebinding while
    * never deriving a browser URL from the request — the printed URL always comes from config.
    */
   private boolean hostAllowed(HttpExchange exchange) {
      if (exchange instanceof TunnelExchange) {
         // M26: no socket here to rebind; see TunnelExchange.
         return true;
      }
      String host = firstHeader(exchange.getRequestHeaders(), "Host");
      if (host == null || host.isBlank()) {
         return false;
      }

      String normalised = host.trim().toLowerCase(Locale.ROOT);
      for (String allowed : this.allowedHosts()) {
         if (normalised.equals(allowed)) {
            return true;
         }
      }

      // A forwarded port on this machine names a loopback host with the forward's own port (see sameOrigin).
      return loopbackAuthority(normalised);
   }

   private Set<String> allowedHosts() {
      Set<String> hosts = new LinkedHashSet<>();
      int port = this.port();
      addAuthority(hosts, this.config().baseUrl());
      String bind = this.config().bind() == null ? "127.0.0.1" : this.config().bind().trim();
      for (String name : List.of(bind, "127.0.0.1", "localhost", "::1", "[::1]")) {
         if (name == null || name.isBlank()) {
            continue;
         }

         addHost(hosts, name, port);
      }

      // A wildcard bind listens on every local IPv4 interface, but "0.0.0.0" is not the address a LAN browser
      // places in its Host header. M10g: add those local IPs only when the operator opted into cleartext LAN HTTP;
      // otherwise a wildcard bind answers only the configured public base URL and loopback names.
      if (this.config().lanPath()) {
         if (this.config().wildcardBind()) {
            addLocalIpv4Hosts(hosts, port);
         }
         for (String name : this.config().lanHosts()) {
            addHost(hosts, name, port);
         }
      }

      return hosts;
   }

   private void addLocalIpv4Hosts(Set<String> hosts, int port) {
      for (String address : this.localIpv4Addresses()) {
         addHost(hosts, address, port);
      }
   }

   /**
    * The private IPv4 addresses of this machine (LAN, VPN, link-local) a browser may name on the LAN path. A public
    * address is the open Internet: that needs {@code allow-insecure-http} with a public base URL, not {@code allow-lan-http}.
    */
   private Set<String> localIpv4Addresses() {
      Set<String> addresses = new LinkedHashSet<>();
      try {
         Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
         if (interfaces == null) {
            return addresses;
         }

         while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            Enumeration<InetAddress> entries = network.getInetAddresses();
            while (entries.hasMoreElements()) {
               InetAddress address = entries.nextElement();
               if (address instanceof Inet4Address && WebConfig.isPrivateIpv4(address)) {
                  addresses.add(address.getHostAddress());
               }
            }
         }
      } catch (SocketException e) {
         this.warn.accept(Messages.server("log.web.addressesFailed", "message", e.getMessage()));
      }

      return addresses;
   }

   /** Adds {@code name:port}; the bare name is accepted only on a default HTTP/HTTPS port, where browsers omit it. */
   private static void addHost(Set<String> hosts, String name, int port) {
      String lower = name.toLowerCase(Locale.ROOT);
      if (port > 0) {
         hosts.add(lower + ":" + port);
      }

      if (port == 80 || port == 443) {
         hosts.add(lower);
      }
   }

   private static void addAuthority(Set<String> hosts, String url) {
      if (url == null || url.isBlank()) {
         return;
      }

      try {
         URI uri = URI.create(url.trim());
         if (uri.getHost() == null) {
            return;
         }

         int port = uri.getPort();
         if (port == 0) {
            return; // a degenerate ":0" base URL names no reachable port; the bind+real-port entries still apply
         }

         if (port < 0) {
            port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
         }

         addHost(hosts, uri.getHost(), port);
      } catch (IllegalArgumentException ignored) {
         // A malformed configured URL is handled elsewhere; it simply contributes no allowed host here.
      }
   }

   private String cookieHeader(HttpExchange exchange, WebSessions.Session session, long ttlMillis) {
      StringBuilder cookie = new StringBuilder();
      cookie.append(WebSessions.COOKIE).append('=').append(session.id());
      cookie.append("; Path=/; HttpOnly; SameSite=Strict");
      // The public hostname is HTTPS behind Caddy/Cloudflare, but direct LAN access uses HTTP to the local listener.
      // A Secure cookie would be dropped by the browser on http://192.168.x.x, making a successful redeem look broken.
      // Mark it Secure only when this request uses the configured public HTTPS authority.
      if (this.config().secure() && this.requestUsesPublicHttpsHost(exchange)) {
         cookie.append("; Secure");
      }

      long seconds = Math.max(0, ttlMillis / 1000);
      cookie.append("; Max-Age=").append(seconds);
      return cookie.toString();
   }

   private boolean requestUsesPublicHttpsHost(HttpExchange exchange) {
      if (!this.config().secure()) {
         return false;
      }

      String host = firstHeader(exchange.getRequestHeaders(), "Host");
      if (host == null || host.isBlank()) {
         return false;
      }

      Set<String> publicAuthorities = new LinkedHashSet<>();
      addAuthority(publicAuthorities, this.config().baseUrl());
      return publicAuthorities.contains(host.trim().toLowerCase(Locale.ROOT));
   }

   private String expireCookieHeader() {
      return WebSessions.COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0";
   }

   void requireMethod(HttpExchange exchange, String method, String expected) throws IOException {
      if (!method.equals(expected)) {
         throw new MethodNotAllowedException();
      }
   }

   private void applySecurityHeaders(HttpExchange exchange) {
      Headers headers = exchange.getResponseHeaders();
      headers.set("Content-Security-Policy",
         "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
      headers.set("X-Content-Type-Options", "nosniff");
      headers.set("Referrer-Policy", "no-referrer");
      headers.set("X-Frame-Options", "DENY");
      // M27d: no device or sensor access, no window of another site keeps a handle on this one, no other site embeds
      // its responses; and over the public https address, the browser never falls back to plain http.
      headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=(), usb=(), payment=(), interest-cohort=()");
      headers.set("Cross-Origin-Opener-Policy", "same-origin");
      headers.set("Cross-Origin-Resource-Policy", "same-origin");
      if (!(exchange instanceof TunnelExchange) && this.requestUsesPublicHttpsHost(exchange)) {
         headers.set("Strict-Transport-Security", "max-age=31536000");
      }
   }

   void send(HttpExchange exchange, int status, Object body, String setCookie) throws IOException {
      byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
      Headers headers = exchange.getResponseHeaders();
      headers.set("Content-Type", "application/json; charset=utf-8");
      // Definition and file listings are live filesystem views. Do not let a browser reuse an old empty catalog.
      headers.set("Cache-Control", "no-store, max-age=0");
      headers.set("Pragma", "no-cache");
      headers.set("Expires", "0");
      if (setCookie != null) {
         exchange.getResponseHeaders().add("Set-Cookie", setCookie);
      }

      exchange.sendResponseHeaders(status, bytes.length);
      try (OutputStream out = exchange.getResponseBody()) {
         out.write(bytes);
      }
   }

   /** An error the page can show in its reader's language: the English message plus the message key and parameters. */
   void error(HttpExchange exchange, int status, com.bachcter.velocityconduit.i18n.Text text) throws IOException {
      this.send(exchange, status, WebViews.failure(text), null);
   }

   Map<String, Object> objectBody(HttpExchange exchange) throws IOException {
      Object parsed = Json.read(this.readBody(exchange));
      if (!(parsed instanceof Map<?, ?> map)) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.jsonObjectBodyRequired"));
      }

      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<?, ?> entry : map.entrySet()) {
         out.put(String.valueOf(entry.getKey()), entry.getValue());
      }

      return out;
   }

   static String string(Object value) {
      return value == null ? null : String.valueOf(value);
   }

   /** A JSON array of strings as a {@code List<String>}; a non-array or non-string item is refused (never coerced). */
   private static List<String> stringList(Object raw) {
      if (!(raw instanceof List<?> list)) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.eventsJsonArrayEventIds"));
      }

      List<String> out = new ArrayList<>();
      for (Object item : list) {
         if (!(item instanceof String text) || text.isBlank()) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.eventsContainOnlyNonEmpty"));
         }

         out.add(text);
      }

      return out;
   }

   @SuppressWarnings("unchecked")
   private static Map<String, Object> fields(Object raw) {
      if (raw == null) {
         return Map.of();
      }

      if (!(raw instanceof Map<?, ?> map)) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.fieldsJsonObject"));
      }

      return (Map<String, Object>)map;
   }

   private static int intField(Map<String, Object> body, String key) {
      Object value = body.get(key);
      if (value instanceof Number number) {
         return number.intValue();
      }

      throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.number", "key", key));
   }

   private String readBody(HttpExchange exchange) throws IOException {
      String length = firstHeader(exchange.getRequestHeaders(), "Content-Length");
      if (length != null) {
         try {
            if (Long.parseLong(length.trim()) > MAX_BODY_BYTES) {
               // Refuse without buffering, but consume the announced body first: the JDK server resets the
               // connection when a handler returns with the request body still unread, and the client's upload may
               // still be in flight, so it would see "Connection reset" instead of the 413. Draining lets the client
               // finish writing and read the response. Bounded so a hostile client cannot pin the handler forever.
               discardBody(exchange.getRequestBody());
               throw new BodyTooLargeException();
            }
         } catch (NumberFormatException ignored) {
         }
      }

      try (InputStream in = exchange.getRequestBody(); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
         byte[] chunk = new byte[4096];
         int total = 0;
         int read;
         while ((read = in.read(chunk)) != -1) {
            total += read;
            if (total > MAX_BODY_BYTES) {
               discardBody(in);
               throw new BodyTooLargeException();
            }

            buffer.write(chunk, 0, read);
         }

         return buffer.toString(StandardCharsets.UTF_8);
      }
   }

   /**
    * Consumes the rest of an oversized request body (up to {@link #MAX_DRAIN_BYTES}) before the 413 is written, so a
    * client that is still uploading can complete its write and read the response rather than seeing a connection reset.
    */
   void discardBody(InputStream in) {
      this.discardBody(in, MAX_DRAIN_BYTES);
   }

   /** As {@link #discardBody(InputStream)}, up to {@code max} bytes (a route with a larger body limit drains past it). */
   void discardBody(InputStream in, long max) {
      byte[] chunk = new byte[8192];
      long drained = 0L;
      try {
         while (drained < max) {
            int read = in.read(chunk);
            if (read == -1) {
               return;
            }

            drained += read;
         }
      } catch (IOException ignored) {
         // The peer may already be gone; the caller still writes the error response.
      }
   }

   private String remoteHost(HttpExchange exchange) {
      InetSocketAddress address = exchange.getRemoteAddress();
      return address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
   }

   /**
    * M10g: the rate-limit key. By default it is the direct TCP peer, so a client cannot raise its own budget with a
    * forged {@code X-Forwarded-For}. Only when the peer is in the configured {@code editor.web.trusted-proxies} list
    * (reverse proxy) is the first {@code X-Forwarded-For} hop used, because only then can the peer be trusted to have
    * overwritten the client-supplied value.
    */
   String rateLimitKey(HttpExchange exchange) {
      if (exchange instanceof TunnelExchange tunnel) {
         return "relay:" + tunnel.client();
      }
      String peer = this.remoteHost(exchange);
      List<String> trusted = this.config().trustedProxies();
      if (trusted.isEmpty() || !trusted.contains(peer)) {
         return peer;
      }

      String forwarded = firstHeader(exchange.getRequestHeaders(), "X-Forwarded-For");
      if (forwarded == null || forwarded.isBlank()) {
         return peer;
      }

      String first = forwarded.split(",", 2)[0].trim();
      return first.isEmpty() ? peer : first;
   }

   static String firstHeader(Headers headers, String name) {
      List<String> values = headers.get(name);
      return values == null || values.isEmpty() ? null : values.get(0);
   }

   private static boolean constantTimeEquals(String a, String b) {
      if (a.length() != b.length()) {
         return false;
      }

      int result = 0;
      for (int index = 0; index < a.length(); index++) {
         result |= a.charAt(index) ^ b.charAt(index);
      }

      return result == 0;
   }

   static int parseInt(String value, int fallback) {
      if (value == null) {
         return fallback;
      }

      try {
         return Integer.parseInt(value.trim());
      } catch (NumberFormatException e) {
         return fallback;
      }
   }

   static Map<String, String> parseQuery(String raw) {
      Map<String, String> out = new LinkedHashMap<>();
      if (raw == null || raw.isEmpty()) {
         return out;
      }

      for (String pair : raw.split("&")) {
         int equals = pair.indexOf('=');
         String key = equals < 0 ? pair : pair.substring(0, equals);
         String value = equals < 0 ? "" : pair.substring(equals + 1);
         out.put(decodePathSegment(key), decodePathSegment(value));
      }

      return out;
   }

   static String decodePathSegment(String value) {
      try {
         return java.net.URLDecoder.decode(value, StandardCharsets.UTF_8);
      } catch (Exception e) {
         return value;
      }
   }

   /**
    * Extracts one flat string field (for example {@code pairingToken}) from a small {@code {"key":"value"}} body. This
    * is not a general JSON parser; it only has to read the redeem request the bundled frontend sends, so anything it
    * cannot understand yields null and a generic failure.
    */
   private static String flatJsonString(String body, String field) {
      if (body == null) {
         return null;
      }

      String needle = "\"" + field + "\"";
      int key = body.indexOf(needle);
      if (key < 0) {
         return null;
      }

      int colon = body.indexOf(':', key + needle.length());
      if (colon < 0) {
         return null;
      }

      int quote = body.indexOf('"', colon + 1);
      if (quote < 0) {
         return null;
      }

      StringBuilder value = new StringBuilder();
      for (int index = quote + 1; index < body.length(); index++) {
         char c = body.charAt(index);
         if (c == '\\' && index + 1 < body.length()) {
            value.append(body.charAt(++index));
         } else if (c == '"') {
            return value.toString();
         } else {
            value.append(c);
         }
      }

      return null;
   }

   private static String contentType(String path) {
      if (path.endsWith(".js")) {
         return "application/javascript; charset=utf-8";
      }

      if (path.endsWith(".css")) {
         return "text/css; charset=utf-8";
      }

      if (path.endsWith(".json")) {
         return "application/json; charset=utf-8";
      }

      if (path.endsWith(".md")) {
         return "text/markdown; charset=utf-8";
      }

      return "text/html; charset=utf-8";
   }

   private static boolean isStateChanging(String method) {
      return method.equals("POST") || method.equals("PUT") || method.equals("DELETE") || method.equals("PATCH");
   }

   static final int DEFAULT_PAGE_SIZE = 20;

   static final class BodyTooLargeException extends IOException {
   }

   private static final class MethodNotAllowedException extends RuntimeException {
   }
}
