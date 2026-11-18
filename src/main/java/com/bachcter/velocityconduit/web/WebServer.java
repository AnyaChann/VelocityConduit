package com.bachcter.velocityconduit.web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.editor.BackupService;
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
import com.bachcter.velocityconduit.editor.ExportService;
import com.bachcter.velocityconduit.editor.ImportService;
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
import java.util.Objects;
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
   private static final int MAX_DRAIN_BYTES = 1024 * 1024;

   private final EditorBrowser browser;
   private final WebSessions sessions;
   private final WebActors actors;
   private final java.util.function.Supplier<WebConfig> configSource;
   private final Consumer<String> info;
   private final Consumer<String> warn;
   private final LongSupplier clock;
   private final RateLimiter redeemLimiter;
   /** M15d.6: a second, stricter limit on short-code attempts per client, on top of the global burn after five wrong ones. */
   private final RateLimiter shortCodeLimiter;
   /** Slows repeated apply-code minting (an authentication-adjacent endpoint) per remote host. */
   private final RateLimiter applyLimiter;
   private final RateLimiter exportLimiter;
   private final RateLimiter importLimiter;
   /** One-time apply codes (M10d). Minting writes nothing; the code is spent only by the command apply path. */
   private final ApplyCodes applyCodes = new ApplyCodes(System::currentTimeMillis);
   private final SecureRandom deleteCodeRandom = new SecureRandom();
   private final Map<String, PendingFileDelete> pendingFileDeletes = new HashMap<>();
   /** M12c: the backup browser and restore confirmation handoff; see the nested {@code BackupRestoreRoutes}. */
   private final BackupRestoreRoutes backupRoutes = new BackupRestoreRoutes();
   /** M15b: the import flow; see the nested {@code ImportRoutes}. */
   private final ImportRoutes importRoutes = new ImportRoutes();
   /** M15a: the read-only export flow; see the nested {@code ExportRoutes}. */
   private final ExportRoutes exportRoutes = new ExportRoutes();
   /** Identifies this proxy run, so an apply/delete code minted before a reload cannot be redeemed after it. */
   private final String instanceId = java.util.UUID.randomUUID().toString();
   private static final char[] DELETE_CODE_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();
   private static final long DELETE_CODE_TTL_MILLIS = 300_000L;
   /** How long a browser-started restore waits for its console/chat confirmation. */
   private static final long RESTORE_CODE_TTL_MILLIS = 300_000L;
   /** How long a confirmed restore outcome stays readable by the browser. */
   private static final long RESTORE_OUTCOME_TTL_MILLIS = 600_000L;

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

   /**
    * M12c: a browser-initiated restore waiting for its one-time console/chat confirmation. It binds the reviewed
    * selection (backup id, snapshot and target fingerprints) to the browser session, actor and proxy run, so the
    * confirm step re-checks the whole context instead of trusting a browser-supplied flag.
    */
   private record PendingRestore(
      String code, String instanceId, String sessionId, UUID actorId, String backupId, DraftTarget.Kind kind,
      String targetName, String targetPath, String snapshotFingerprint, String targetFingerprint, long snapshotTimestamp,
      long expiresAt
   ) {
   }

   /** The authoritative outcome of a confirmed restore, kept briefly so the browser can refresh from the result. */
   private record RestoreOutcome(
      boolean restored, String targetPath, com.bachcter.velocityconduit.i18n.Text text, String recoveryBackup, long snapshotTimestamp, long at
   ) {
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

   public boolean running() {
      return this.running;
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
   private synchronized void touchActivity() {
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
      if (this.running) {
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
      this.info.accept(Messages.server("log.web.listening", "bind", config.bind(), "port", this.port(), "baseUrl", config.baseUrl(), "idleTimeoutMillis", config.idleTimeoutMillis()));
      return true;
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
      if (this.running && (!java.util.Objects.equals(this.listeningBind, config.bind())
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
      boolean wildcard = bind.equals("0.0.0.0") || bind.equals("::") || bind.equals("[::]");
      String bindClass = config.loopbackBind() ? "loopback" : (wildcard ? "wildcard" : "address");
      out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.endpoint",
         "url", config.baseUrl(), "bind", bind, "class", bindClass, "port", config.port())));

      boolean publicSet = config.publicBaseUrl() != null && !config.publicBaseUrl().isBlank();
      if (this.running) {
         out.add(new Check(CheckLevel.OK, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.running",
            "port", this.port(), "minutes", Math.max(0L, (this.idleMillisRemaining() + 59_999L) / 60_000L))));
      } else {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.notRunning")));
      }

      if (config.containerBind()) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.containerBind", "port", config.port())));
      }
      if (config.loopbackBind() && !publicSet) {
         out.add(new Check(CheckLevel.INFO, com.bachcter.velocityconduit.i18n.Text.of("diag.web.check.loopbackOnly")));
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

      if (this.running) {
         out.add(this.selfCheck(config, wildcard));
      }
      return out;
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
      this.send(exchange, 200, body, null);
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
            exchange, method, actor, kind, decodePathSegment(rest.substring(0, slash)), rest.substring(slash + 1)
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

   /** Routes carved out of the main HTTP dispatch for the M15b import flow. */
   private final class ImportRoutes {
      private record PendingImport(String code, String instanceId, String sessionId, UUID actorId, String planId, String hash, long expiresAt) {
      }

      private record ImportOutcome(boolean applied, com.bachcter.velocityconduit.i18n.Text text, List<String> created, List<String> replaced, long at) {
      }

      private final Object importLock = new Object();
      private final Map<String, PendingImport> pendingImports = new HashMap<>();
      private final Map<String, ImportOutcome> importOutcomes = new HashMap<>();

      private void handleImport(HttpExchange exchange, String method, String path, WebSessions.Session session, EditorActor actor) throws IOException {
         ImportService service = WebServer.this.browser.imports();
         if (path.equals("/api/import/plan")) {
            if (method.equals("GET")) {
               Map<String, Object> out = new LinkedHashMap<>();
               Optional<ImportService.Plan> plan = service.current(actor);
               out.put("plan", plan.map(WebViews::importPlan).orElse(null));
               WebServer.this.send(exchange, 200, out, null);
               return;
            }
            WebServer.this.requireMethod(exchange, method, "POST");
            if (!WebServer.this.importLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
               WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
               return;
            }
            Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            DraftTarget.Kind forced = query.get("kind") == null || query.get("kind").isBlank() ? null : EditorBrowser.parseKind(query.get("kind"));
            if (query.get("kind") != null && !query.get("kind").isBlank() && forced == null) {
               throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownKind", "kind", query.get("kind")));
            }
            byte[] body = this.readBytes(exchange, ImportService_MAX_BODY);
            String label = query.get("name") == null ? "upload" : query.get("name").replaceAll("[^A-Za-z0-9._ -]", "_");
            if (label.length() > 100) label = label.substring(0, 100);
            ImportService.Plan plan = service.create(actor, body, label, forced);
            WebServer.this.send(exchange, 200, WebViews.importPlan(plan), null);
            return;
         }

         if (path.equals("/api/import/resolve")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            Map<String, Object> body = WebServer.this.objectBody(exchange);
            Map<Integer, ImportService.Choice> choices = new LinkedHashMap<>();
            if (body.get("items") instanceof List<?> list) {
               for (Object entry : list) {
                  if (!(entry instanceof Map<?, ?> row) || !(row.get("id") instanceof Number id)) continue;
                  String action = row.get("action") == null ? "" : String.valueOf(row.get("action")).trim().toUpperCase(Locale.ROOT);
                  ImportService.Action parsed;
                  try {
                     parsed = ImportService.Action.valueOf(action);
                  } catch (IllegalArgumentException e) {
                     throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.import.badChoice", "item", id.intValue()));
                  }
                  choices.put(id.intValue(), new ImportService.Choice(parsed, row.get("name") == null ? null : String.valueOf(row.get("name"))));
               }
            }
            WebServer.this.send(exchange, 200, WebViews.importPlan(service.resolve(actor, string(body.get("planId")), choices)), null);
            return;
         }

         if (path.equals("/api/import/diff")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            int item = parseInt(query.get("item"), -1);
            Optional<List<ImportService.DiffLine>> diff = service.diff(actor, query.get("planId"), item);
            Map<String, Object> out = new LinkedHashMap<>();
            List<Map<String, Object>> lines = new ArrayList<>();
            for (ImportService.DiffLine line : diff.orElse(List.of())) {
               Map<String, Object> row = new LinkedHashMap<>();
               row.put("op", String.valueOf(line.op()));
               row.put("text", line.text());
               lines.add(row);
            }
            out.put("available", diff.isPresent());
            out.put("lines", lines);
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/import/cancel")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            WebServer.this.objectBody(exchange);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("cancelled", service.cancel(actor));
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/import/review")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            Map<String, Object> body = WebServer.this.objectBody(exchange);
            ImportService.TicketResult result = service.review(actor, string(body.get("planId")));
            if (result instanceof ImportService.Refused refused) {
               WebServer.this.error(exchange, refused.status(), refused.text());
               return;
            }
            ImportService.Issued issued = (ImportService.Issued) result;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("token", issued.ticket().token());
            out.put("privileged", issued.plan().privileged());
            out.put("expiresInMs", Math.max(0L, issued.ticket().expiresAt() - WebServer.this.clock.getAsLong()));
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/import/apply")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            Map<String, Object> body = WebServer.this.objectBody(exchange);
            String planId = string(body.get("planId"));
            Optional<ImportService.Plan> current = service.current(actor);
            if (current.isPresent() && current.get().id().equals(planId) && current.get().privileged()) {
               // Privileged plans are never applied from the browser: the review token stays unspent and the page offers a code.
               Map<String, Object> out = WebViews.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.import.needsConsole"));
               out.put("code", "NEEDS_CONSOLE");
               WebServer.this.send(exchange, 409, out, null);
               return;
            }
            ImportService.TicketResult advanced = service.advance(actor, planId, string(body.get("token")));
            if (advanced instanceof ImportService.Refused refused) {
               WebServer.this.error(exchange, refused.status(), refused.text());
               return;
            }
            ImportService.ApplyResult result = service.apply(actor, planId, ((ImportService.Issued) advanced).ticket().token(), true);
            WebServer.this.touchActivity();
            if (!result.applied()) {
               WebServer.this.error(exchange, result.status(), result.text());
               return;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("applied", true);
            out.put("message", result.text().english());
            out.put("text", result.text().toJson());
            out.put("created", result.created());
            out.put("replaced", result.replaced());
            out.put("backups", result.backups());
            out.put("warning", result.warning() == null ? null : result.warning().english());
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         if (path.equals("/api/import/apply-code")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            if (!WebServer.this.applyLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
               WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
               return;
            }
            Map<String, Object> body = WebServer.this.objectBody(exchange);
            String planId = string(body.get("planId"));
            Optional<ImportService.Plan> current = service.current(actor);
            if (current.isEmpty() || !current.get().id().equals(planId)) {
               WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.import.noPlan"));
               return;
            }
            ImportService.Plan plan = current.get();
            if (!plan.canReview()) {
               WebServer.this.error(exchange, 409, plan.block() != null ? plan.block() : com.bachcter.velocityconduit.i18n.Text.of("diag.import.notReady"));
               return;
            }
            if (!plan.privileged()) {
               WebServer.this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.import.notReady"));
               return;
            }
            if (!EditorPermission.canUsePrivileged(actor)) {
               WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED));
               return;
            }
            String code = this.mintImportCode(session, actor, plan);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", code);
            out.put("command", "/velocityconduit weditor import " + code + " confirm");
            out.put("expiresAt", WebServer.this.clock.getAsLong() + RESTORE_CODE_TTL_MILLIS);
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         if (path.startsWith("/api/import/apply-code/")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            String code = decodePathSegment(path.substring("/api/import/apply-code/".length()));
            ImportOutcome outcome;
            boolean waiting;
            synchronized (this.importLock) {
               long now = WebServer.this.clock.getAsLong();
               this.pendingImports.values().removeIf(entry -> entry.expiresAt() <= now);
               outcome = this.importOutcomes.get(code);
               if (outcome != null && outcome.at() + RESTORE_OUTCOME_TTL_MILLIS <= now) {
                  this.importOutcomes.remove(code);
                  outcome = null;
               }
               waiting = this.pendingImports.containsKey(code);
            }
            Map<String, Object> out = new LinkedHashMap<>();
            if (outcome != null) {
               out.put("status", "confirmed");
               out.put("applied", outcome.applied());
               out.put("message", outcome.text().english());
               out.put("text", outcome.text().toJson());
               out.put("created", outcome.created());
               out.put("replaced", outcome.replaced());
            } else {
               out.put("status", waiting ? "waiting" : "expired");
            }
            WebServer.this.send(exchange, 200, out, null);
            return;
         }

         WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
      }

      private String mintImportCode(WebSessions.Session session, EditorActor actor, ImportService.Plan plan) {
         synchronized (this.importLock) {
            long now = WebServer.this.clock.getAsLong();
            this.pendingImports.values().removeIf(entry -> entry.expiresAt() <= now);
            this.importOutcomes.values().removeIf(entry -> entry.at() + RESTORE_OUTCOME_TTL_MILLIS <= now);
            String code;
            do {
               StringBuilder value = new StringBuilder(32);
               for (int i = 0; i < 32; i++) value.append(DELETE_CODE_ALPHABET[WebServer.this.deleteCodeRandom.nextInt(DELETE_CODE_ALPHABET.length)]);
               code = value.toString();
            } while (this.pendingImports.containsKey(code) || this.importOutcomes.containsKey(code));
            this.pendingImports.put(code, new PendingImport(code, WebServer.this.instanceId, session.id(), actor.id(), plan.id(), plan.hash(), now + RESTORE_CODE_TTL_MILLIS));
            return code;
         }
      }

      /**
       * Confirms a browser-started import of a privileged plan from the proxy console (or the admin who started it): the
       * plan must still be exactly the one the browser showed, the initiating admin must still hold the permissions, and the
       * write goes through the same two-stage service as every other import. The browser never applies it itself.
       */
      ImportConfirmResult confirmImport(EditorActor actor, String code) {
         com.bachcter.velocityconduit.i18n.Text invalid = com.bachcter.velocityconduit.i18n.Text.of("diag.web.importCodeInvalid");
         if (actor == null) return new ImportConfirmResult(false, invalid, List.of(), List.of());
         PendingImport pending;
         synchronized (this.importLock) {
            pending = this.pendingImports.get(code);
            if (pending == null || pending.expiresAt() <= WebServer.this.clock.getAsLong()) {
               this.pendingImports.remove(code);
               return new ImportConfirmResult(false, invalid, List.of(), List.of());
            }
            boolean console = WebActors.CONSOLE_ID.equals(actor.id());
            if (!console && !actor.id().equals(pending.actorId())) {
               return new ImportConfirmResult(false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importCodeOtherAdmin"), List.of(), List.of());
            }
            if (!EditorPermission.canUsePrivileged(actor)) {
               return new ImportConfirmResult(false, com.bachcter.velocityconduit.i18n.Text.of("diag.import.privilegedBlocked", "permission", EditorPermission.PRIVILEGED), List.of(), List.of());
            }
            this.pendingImports.remove(code);
         }

         if (!WebServer.this.instanceId.equals(pending.instanceId()) || WebServer.this.sessions.find(pending.sessionId()).isEmpty()) {
            return this.recordImportOutcome(pending, false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importSessionGone"), List.of(), List.of());
         }

         EditorActor initiating = WebServer.this.actors.resolve(pending.actorId());
         if (initiating == null || !EditorPermission.canEdit(initiating) || !EditorPermission.canUsePrivileged(initiating)) {
            return this.recordImportOutcome(pending, false, com.bachcter.velocityconduit.i18n.Text.of("diag.web.importInitiatorLostPermission"), List.of(), List.of());
         }

         ImportService.ApplyResult result = WebServer.this.browser.imports().applyReviewed(initiating, pending.planId(), pending.hash());
         WebServer.this.touchActivity();
         return this.recordImportOutcome(pending, result.applied(), result.text(), result.created(), result.replaced());
      }

      private ImportConfirmResult recordImportOutcome(PendingImport pending, boolean applied, com.bachcter.velocityconduit.i18n.Text text, List<String> created, List<String> replaced) {
         synchronized (this.importLock) {
            this.importOutcomes.put(pending.code(), new ImportOutcome(applied, text, created, replaced, WebServer.this.clock.getAsLong()));
         }
         return new ImportConfirmResult(applied, text, created, replaced);
      }

      private static final int ImportService_MAX_BODY = com.bachcter.velocityconduit.editor.ImportArchive.MAX_ZIP_BYTES;

      /** A raw request body up to {@code limit} bytes (the import route's own limit; the global JSON limit stays 64 KiB). */
      private byte[] readBytes(HttpExchange exchange, int limit) throws IOException {
         String length = firstHeader(exchange.getRequestHeaders(), "Content-Length");
         if (length != null) {
            try {
               if (Long.parseLong(length.trim()) > limit) {
                  // Drain past this route's own limit (2 MiB for imports), not only the JSON routes' bound: a body just
                  // over the limit must be read to the end, or the client is reset mid-upload and never sees the 413.
                  discardBody(exchange.getRequestBody(), (long) limit + MAX_DRAIN_BYTES);
                  throw new BodyTooLargeException();
               }
            } catch (NumberFormatException ignored) {
            }
         }

         try (InputStream in = exchange.getRequestBody(); ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(chunk)) != -1) {
               total += read;
               if (total > limit) {
                  discardBody(in, (long) limit + MAX_DRAIN_BYTES);
                  throw new BodyTooLargeException();
               }
               buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
         }
      }


      private void clear() {
         synchronized (this.importLock) {
            this.pendingImports.clear();
            this.importOutcomes.clear();
         }
      }
   }


   // ---- M15a: read-only export ------------------------------------------------------------------------

   /** Routes carved out of the main HTTP dispatch for the M15a read-only export. */
   private final class ExportRoutes {
      /**
       * Builds an export of the STORED files (never the actor's draft) and returns it as an attachment, or as a JSON summary
       * for the plan route. Nothing is written on the server; every parameter is validated and none is used as a path.
       */
      private void handleExport(HttpExchange exchange, EditorActor actor, boolean plan) throws IOException {
         if (!EditorPermission.canBrowse(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionUse"));
            return;
         }

         if (!WebServer.this.exportLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
            WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }

         Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
         ExportService.Scope scope = ExportService.Scope.parse(query.get("scope"));
         if (scope == null) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownScope", "scope", String.valueOf(query.get("scope"))));
         }

         String kindText = query.get("kind");
         DraftTarget.Kind kind = EditorBrowser.parseKind(kindText);
         if (kind == null && scope != ExportService.Scope.CHAIN && scope != ExportService.Scope.ALL) {
            throw new com.bachcter.velocityconduit.i18n.Text.Refusal(com.bachcter.velocityconduit.i18n.Text.of("diag.export.unknownKind", "kind", String.valueOf(kindText)));
         }

         ExportService.Request request;
         switch (scope) {
            case FILE -> request = ExportService.Request.file(kind, query.get("file"));
            case DEFINITION -> request = ExportService.Request.definition(kind, query.get("name"));
            case CHAIN -> {
               Set<String> include = null;
               String list = query.get("include");
               if (list != null && !list.isBlank()) {
                  include = new LinkedHashSet<>();
                  for (String item : list.split(",")) {
                     if (!item.isBlank() && include.size() < 100) include.add(item.trim());
                  }
               }
               request = ExportService.Request.chain(query.get("name"), ExportService.Direction.parse(query.get("direction")), include);
            }
            default -> {
               String which = kindText == null ? "both" : kindText.trim().toLowerCase(Locale.ROOT);
               boolean commands = which.equals("both") || which.equals("commands") || which.equals("command");
               boolean triggers = which.equals("both") || which.equals("triggers") || which.equals("trigger");
               request = ExportService.Request.all(commands, triggers);
            }
         }

         ExportService.Export export = WebServer.this.browser.exports().export(request);
         ExportService.Summary summary = export.summary();
         if (plan) {
            WebServer.this.send(exchange, 200, this.exportPlan(summary, actor, request), null);
            return;
         }

         Headers headers = exchange.getResponseHeaders();
         headers.set("Content-Type", summary.contentType());
         headers.set("Content-Disposition", "attachment; filename=\"" + summary.filename().replaceAll("[^A-Za-z0-9._-]", "_") + "\"");
         headers.set("Cache-Control", "no-store, max-age=0");
         headers.set("Pragma", "no-cache");
         exchange.sendResponseHeaders(200, export.bytes().length);
         try (OutputStream out = exchange.getResponseBody()) {
            out.write(export.bytes());
         }
      }

      private Map<String, Object> exportPlan(ExportService.Summary summary, EditorActor actor, ExportService.Request request) {
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("scope", summary.scope().name().toLowerCase(Locale.ROOT));
         out.put("filename", summary.filename());
         out.put("contentType", summary.contentType());
         out.put("size", summary.size());
         out.put("definitions", summary.definitions());
         out.put("privileged", summary.privileged());
         out.put("commentsKept", summary.commentsKept());
         List<Map<String, Object>> members = new ArrayList<>();
         boolean draftOpen = false;
         var draft = WebServer.this.browser.currentDraft(actor).orElse(null);
         for (ExportService.Member member : summary.members()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", member.kind() == DraftTarget.Kind.COMMAND ? "command" : "trigger");
            row.put("name", member.name());
            row.put("file", member.file());
            row.put("enabled", member.enabled());
            row.put("privileged", member.privileged());
            members.add(row);
            if (draft != null && draft.kind() == member.kind() && draft.name().equalsIgnoreCase(member.name())) draftOpen = true;
         }
         if (draft != null && request.scope() == ExportService.Scope.FILE && request.file() != null && draft.file() != null && draft.file().endsWith("/" + request.file())) {
            draftOpen = true;
         }
         out.put("members", members);
         out.put("dangling", summary.dangling());
         List<Map<String, Object>> notes = new ArrayList<>();
         for (com.bachcter.velocityconduit.i18n.Text note : summary.notes()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("message", note.english());
            row.put("text", note.toJson());
            notes.add(row);
         }
         out.put("notes", notes);
         out.put("draftOpen", draftOpen);
         return out;
      }
   }

   private void handleSessionView(HttpExchange exchange, WebSessions.Session session, EditorActor actor) throws IOException {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("actor", this.actor(actor));
      out.put("permissions", this.permissions(actor));
      out.put("draft", this.browser.currentDraft(actor).map(WebViews::draft).orElse(null));
      // M10 add: the static event vocabulary, so the Add Trigger form offers exactly what the parser accepts.
      out.put("triggerEvents", this.browser.triggerSchema().eventIds());
      out.put("csrfToken", session.csrfToken());
      out.put("timing", this.timing(session, actor));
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

   /** Routes carved out of the main HTTP dispatch for the M12c backup browser and the restore confirmation handoff. */
   private final class BackupRestoreRoutes {
      /** M12c: browser-started restores awaiting console/chat confirmation, and their authoritative outcomes. */
      private final Map<String, PendingRestore> pendingRestores = new HashMap<>();
      private final Map<String, RestoreOutcome> restoreOutcomes = new HashMap<>();
      private final Object restoreLock = new Object();

      private void clear() {
         synchronized (this.restoreLock) {
            this.pendingRestores.clear();
            this.restoreOutcomes.clear();
         }
      }

      private BackupService backupService() {
         return WebServer.this.browser.service().backups();
      }

      /** Routes the M12c backup API; every route re-resolves the actor and the backup service never trusts a client path. */
      private void handleBackups(
         HttpExchange exchange, String method, String path, WebSessions.Session session, EditorActor actor
      ) throws IOException {
         if (path.equals("/api/backups")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            this.handleBackupGroups(exchange, actor);
            return;
         }

         if (path.equals("/api/backups/history")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            this.handleBackupHistory(exchange, actor);
            return;
         }

         if (path.equals("/api/backups/delete")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            this.handleBackupDelete(exchange, actor);
            return;
         }

         if (path.equals("/api/backups/protect")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            this.handleBackupProtection(exchange, actor);
            return;
         }

         if (path.equals("/api/backups/restore")) {
            WebServer.this.requireMethod(exchange, method, "POST");
            this.handleBackupRestoreStart(exchange, session, actor);
            return;
         }

         if (path.startsWith("/api/backups/restore/")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            this.handleBackupRestoreStatus(exchange, actor, decodePathSegment(path.substring("/api/backups/restore/".length())));
            return;
         }

         if (path.startsWith("/api/backups/preview/")) {
            WebServer.this.requireMethod(exchange, method, "GET");
            this.handleBackupPreview(exchange, actor, decodePathSegment(path.substring("/api/backups/preview/".length())));
            return;
         }

         String rest = path.substring("/api/backups/".length());
         int slash = rest.indexOf('/');
         if (slash < 0 || rest.indexOf('/', slash + 1) >= 0) {
            WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownRoute"));
            return;
         }

         WebServer.this.requireMethod(exchange, method, "GET");
         this.handleBackupList(exchange, actor, kindFromDirectory(rest.substring(0, slash)), decodePathSegment(rest.substring(slash + 1)));
      }

      /** Deletes one selected retained snapshot. The service resolves the opaque ID and never accepts a client path. */
      private void handleBackupDelete(HttpExchange exchange, EditorActor actor) throws IOException {
         if (!EditorPermission.canEdit(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionDelete", "edit", EditorPermission.EDIT));
            return;
         }
         if (!WebServer.this.applyLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
            WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }

         Map<String, Object> body = WebServer.this.objectBody(exchange);
         String id = string(body.get("id"));
         if (id == null || id.isBlank()) {
            WebServer.this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdRequired"));
            return;
         }
         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }
         try {
            Optional<BackupService.Backup> deleted = service.delete(actor, id);
            if (deleted.isEmpty()) {
               WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
               return;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("deleted", true);
            out.put("targetPath", deleted.get().targetPath());
            out.put("timestamp", deleted.get().timestamp() == null ? null : deleted.get().timestamp().toEpochMilli());
            WebServer.this.send(exchange, 200, out, null);
         } catch (EditorService.EditorPermissionException e) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of(e));
         } catch (IllegalStateException e) {
            WebServer.this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of(e));
         } catch (IOException e) {
            WebServer.this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldDeleted"));
         }
      }

      /** Protect or unprotect a retained snapshot from automatic pruning. */
      private void handleBackupProtection(HttpExchange exchange, EditorActor actor) throws IOException {
         if (!EditorPermission.canEdit(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionProtect", "edit", EditorPermission.EDIT));
            return;
         }
         if (!WebServer.this.applyLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
            WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }

         Map<String, Object> body = WebServer.this.objectBody(exchange);
         String id = string(body.get("id"));
         if (id == null || id.isBlank() || !(body.get("protected") instanceof Boolean protect)) {
            WebServer.this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdProtectedBooleanRequired"));
            return;
         }
         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }
         try {
            Optional<BackupService.Backup> updated = service.setProtected(actor, id, protect);
            if (updated.isEmpty()) {
               WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
               return;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("protected", updated.get().protectedSnapshot());
            out.put("targetPath", updated.get().targetPath());
            out.put("timestamp", updated.get().timestamp() == null ? null : updated.get().timestamp().toEpochMilli());
            WebServer.this.send(exchange, 200, out, null);
         } catch (EditorService.EditorPermissionException e) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of(e));
         } catch (IOException e) {
            WebServer.this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupProtectionCouldChanged"));
         }
      }

      /** One page of backed-up sources for the global recovery view. Requires the browse permission (enforced by the service). */
      private void handleBackupGroups(HttpExchange exchange, EditorActor actor) throws IOException {
         Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
         DraftTarget.Kind kind = kindFromDirectory(query.get("kind"));
         if (kind == null) {
            kind = DraftTarget.Kind.COMMAND;
         }

         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }

         int page = parseInt(query.get("page"), 1);
         int pageSize = parseInt(query.get("pageSize"), DEFAULT_PAGE_SIZE);
         WebServer.this.send(exchange, 200, WebViews.backupGroups(kind.directory(), service.groups(actor, kind, page, pageSize)), null);
      }

      /** One page of retained snapshots across all targets of a kind, newest first. */
      private void handleBackupHistory(HttpExchange exchange, EditorActor actor) throws IOException {
         Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
         DraftTarget.Kind kind = kindFromDirectory(query.get("kind"));
         if (kind == null) {
            kind = DraftTarget.Kind.COMMAND;
         }

         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }

         int page = parseInt(query.get("page"), 1);
         int pageSize = parseInt(query.get("pageSize"), DEFAULT_PAGE_SIZE);
         WebServer.this.send(exchange, 200, WebViews.backupHistory(kind.directory(), service.history(actor, kind, page, pageSize)), null);
      }

      /** The retained snapshots of one source, newest first. */
      private void handleBackupList(HttpExchange exchange, EditorActor actor, DraftTarget.Kind kind, String targetName) throws IOException {
         if (kind == null || targetName.isEmpty() || targetName.contains("/")) {
            WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownBackupSource"));
            return;
         }

         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }

         Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
         int page = parseInt(query.get("page"), 1);
         int pageSize = parseInt(query.get("pageSize"), DEFAULT_PAGE_SIZE);
         WebServer.this.send(exchange, 200, WebViews.backupPage(kind.directory(), targetName, service.backups(actor, kind, targetName, page, pageSize)), null);
      }

      /** The read-only preview (operation, fingerprints and bounded diff) of one snapshot. Selecting never writes. */
      private void handleBackupPreview(HttpExchange exchange, EditorActor actor, String id) throws IOException {
         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }

         Optional<BackupService.Preview> preview;
         try {
            preview = service.preview(actor, id);
         } catch (IOException e) {
            WebServer.this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldRead"));
            return;
         }

         if (preview.isEmpty()) {
            WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
            return;
         }

         WebServer.this.send(exchange, 200, WebViews.backupPreview(preview.get()), null);
      }

      /**
       * Starts a restore: previews the selected snapshot and mints a one-time code for the console/chat confirmation gate.
       * Nothing is written here and the browser never supplies a target path or a {@code confirmed} flag.
       */
      private void handleBackupRestoreStart(HttpExchange exchange, WebSessions.Session session, EditorActor actor) throws IOException {
         if (!EditorPermission.canEdit(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionRestore", "edit", EditorPermission.EDIT));
            return;
         }

         if (!WebServer.this.applyLimiter.allow(WebServer.this.rateLimitKey(exchange))) {
            WebServer.this.error(exchange, 429, com.bachcter.velocityconduit.i18n.Text.of("diag.web.tooManyAttempts"));
            return;
         }

         Map<String, Object> body = WebServer.this.objectBody(exchange);
         String id = string(body.get("id"));
         if (id == null || id.isBlank()) {
            WebServer.this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupIdRequired"));
            return;
         }

         BackupService service = this.backupService();
         if (service == null) {
            WebServer.this.error(exchange, 503, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupRecoveryUnavailable"));
            return;
         }

         Optional<BackupService.Preview> preview;
         try {
            preview = service.preview(actor, id);
         } catch (IOException e) {
            WebServer.this.error(exchange, 500, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCouldRead"));
            return;
         }

         if (preview.isEmpty()) {
            WebServer.this.error(exchange, 404, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupNoLongerExistsRefresh"));
            return;
         }

         BackupService.Preview reviewed = preview.get();
         if (!reviewed.backup().restorable()) {
            WebServer.this.error(exchange, 409, com.bachcter.velocityconduit.i18n.Text.of("diag.web.backupCannotRestored", "unavailableReason", reviewed.backup().unavailableText()));
            return;
         }

         if (reviewed.privileged() && !EditorPermission.canUsePrivileged(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.snapshotContainsPrivilegedConsoleAction", "privileged", EditorPermission.PRIVILEGED));
            return;
         }

         String code = this.mintRestoreCode(session, actor, reviewed);
         Map<String, Object> out = new LinkedHashMap<>();
         out.put("confirmationRequired", true);
         out.put("code", code);
         out.put("command", "/velocityconduit weditor restore " + code + " confirm");
         out.put("kind", reviewed.backup().kind().directory());
         out.put("targetName", reviewed.backup().targetName());
         out.put("targetPath", reviewed.backup().targetPath());
         out.put("operation", reviewed.operation() == null ? null : reviewed.operation().name().toLowerCase(Locale.ROOT));
         out.put("snapshotTimestamp", reviewed.backup().timestamp() == null ? null : reviewed.backup().timestamp().toEpochMilli());
         out.put("snapshotFingerprint", reviewed.snapshotFingerprint());
         out.put("targetFingerprint", reviewed.targetFingerprint());
         out.put("privileged", reviewed.privileged());
         out.put("expiresAt", WebServer.this.clock.getAsLong() + RESTORE_CODE_TTL_MILLIS);
         com.bachcter.velocityconduit.i18n.Text restoreMessage = com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreConfirm", "path", reviewed.backup().targetPath());
         out.put("message", restoreMessage.english());
         out.put("text", restoreMessage.toJson());
         WebServer.this.send(exchange, 409, out, null);
      }

      /** Reports whether a browser-started restore is still waiting for confirmation or has an authoritative outcome. */
      private void handleBackupRestoreStatus(HttpExchange exchange, EditorActor actor, String code) throws IOException {
         if (!EditorPermission.canBrowse(actor)) {
            WebServer.this.error(exchange, 403, com.bachcter.velocityconduit.i18n.Text.of("diag.web.youDoHavePermissionBrowse", "browse", EditorPermission.BROWSE));
            return;
         }

         RestoreOutcome outcome;
         boolean waiting;
         synchronized (this.restoreLock) {
            long now = WebServer.this.clock.getAsLong();
            this.pendingRestores.values().removeIf(entry -> entry.expiresAt() <= now);
            outcome = this.restoreOutcomes.get(code);
            if (outcome != null && outcome.at() + RESTORE_OUTCOME_TTL_MILLIS <= now) {
               this.restoreOutcomes.remove(code);
               outcome = null;
            }

            waiting = this.pendingRestores.containsKey(code);
         }

         Map<String, Object> out = new LinkedHashMap<>();
         if (outcome != null) {
            out.put("status", "confirmed");
            out.put("restored", outcome.restored());
            out.put("targetPath", outcome.targetPath());
            out.put("message", outcome.text() == null ? null : outcome.text().english());
            out.put("text", outcome.text() == null ? null : outcome.text().toJson());
            out.put("recoveryBackup", outcome.recoveryBackup());
            out.put("snapshotTimestamp", outcome.snapshotTimestamp());
         } else if (waiting) {
            out.put("status", "pending");
         } else {
            out.put("status", "unknown");
         }

         WebServer.this.send(exchange, 200, out, null);
      }

      private String mintRestoreCode(WebSessions.Session session, EditorActor actor, BackupService.Preview preview) {
         synchronized (this.restoreLock) {
            long now = WebServer.this.clock.getAsLong();
            this.pendingRestores.values().removeIf(entry -> entry.expiresAt() <= now);
            this.restoreOutcomes.values().removeIf(entry -> entry.at() + RESTORE_OUTCOME_TTL_MILLIS <= now);
            String code;
            do {
               StringBuilder value = new StringBuilder(32);
               for (int i = 0; i < 32; i++) value.append(DELETE_CODE_ALPHABET[WebServer.this.deleteCodeRandom.nextInt(DELETE_CODE_ALPHABET.length)]);
               code = value.toString();
            } while (this.pendingRestores.containsKey(code) || this.restoreOutcomes.containsKey(code));

            this.pendingRestores.put(code, new PendingRestore(
               code, WebServer.this.instanceId, session.id(), actor.id(), preview.backup().id(), preview.backup().kind(),
               preview.backup().targetName(), preview.backup().targetPath(), preview.snapshotFingerprint(),
               preview.targetFingerprint(), preview.backup().timestamp() == null ? 0L : preview.backup().timestamp().toEpochMilli(),
               now + RESTORE_CODE_TTL_MILLIS
            ));
            return code;
         }
      }

      /**
       * Confirms a browser-started restore from the proxy console (or from the admin who started it) and performs it
       * through the shared {@link BackupService}: re-check permission and the reviewed fingerprints, then restore via the
       * safe writer with recovery backup and rollback. The browser never supplies a {@code confirmed} flag.
       */
      BackupRestoreResult confirmBackupRestore(EditorActor actor, String code) {
         if (actor == null) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreConfirmedByProxyConsole"), null);
         }

         PendingRestore pending;
         synchronized (this.restoreLock) {
            pending = this.pendingRestores.get(code);
            if (pending == null) {
               return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeInvalidExpiredAlready"), null);
            }

            if (pending.expiresAt() <= WebServer.this.clock.getAsLong()) {
               this.pendingRestores.remove(code);
               return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeInvalidExpiredAlready"), null);
            }

            // Check who may consume the one-time code before removing it. A foreign admin must not be able to
            // invalidate the initiating admin's pending restore merely by submitting a copied/leaked code.
            boolean console = WebActors.CONSOLE_ID.equals(actor.id());
            if (!console && !actor.id().equals(pending.actorId())) {
               return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.restoreCodeBelongsAnotherAdmin"), null);
            }

            // Claim the code atomically only after actor and expiry checks, so concurrent replay is still single-use.
            this.pendingRestores.remove(code);
         }

         if (!WebServer.this.instanceId.equals(pending.instanceId()) || WebServer.this.sessions.find(pending.sessionId()).isEmpty()) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.browserSessionProxyRunIssued"), null);
         }

         EditorActor initiating = WebServer.this.actors.resolve(pending.actorId());
         if (initiating == null || !EditorPermission.canEdit(initiating)) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.initiatingOperatorNoLongerHas"), null);
         }

         BackupService service = this.backupService();
         if (service == null) {
            return new BackupRestoreResult(false, null, com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.backupRecoveryUnavailable"), null);
         }

         BackupService.TicketResult started = service.beginRestore(initiating, pending.backupId());
         if (started instanceof BackupService.Refused refused) {
            return this.recordRestoreOutcome(pending, false, null, refused.text(), null);
         }

         BackupService.Issued issued = (BackupService.Issued) started;
         BackupService.Preview current = issued.preview();
         if (current == null
            || !Objects.equals(current.snapshotFingerprint(), pending.snapshotFingerprint())
            || !Objects.equals(current.targetFingerprint(), pending.targetFingerprint())) {
            service.cancel(initiating, issued.ticket().token());
            return this.recordRestoreOutcome(pending, false, pending.targetPath(),
               com.bachcter.velocityconduit.i18n.Text.of("diag.webServer.backupTargetChangedSinceWas"), null);
         }

         BackupService.TicketResult advanced = service.advance(initiating, issued.ticket().token());
         if (advanced instanceof BackupService.Refused refused) {
            return this.recordRestoreOutcome(pending, false, pending.targetPath(), refused.text(), null);
         }

         BackupService.RestoreResult result = service.restore(initiating, ((BackupService.Issued) advanced).ticket().token());
         return this.recordRestoreOutcome(
            pending, result.restored(), result.targetPath() == null ? pending.targetPath() : result.targetPath(),
            result.text(), result.recoveryBackup()
         );
      }

      private BackupRestoreResult recordRestoreOutcome(PendingRestore pending, boolean restored, String targetPath, com.bachcter.velocityconduit.i18n.Text message, String recoveryBackup) {
         synchronized (this.restoreLock) {
            this.restoreOutcomes.put(pending.code(), new RestoreOutcome(
               restored, targetPath, message, recoveryBackup, pending.snapshotTimestamp(), WebServer.this.clock.getAsLong()
            ));
         }

         return new BackupRestoreResult(restored, targetPath, message, recoveryBackup);
      }

      private static DraftTarget.Kind kindFromDirectory(String value) {
         if (value == null) {
            return null;
         }

         if (DraftTarget.Kind.COMMAND.directory().equalsIgnoreCase(value)) {
            return DraftTarget.Kind.COMMAND;
         }

         return DraftTarget.Kind.TRIGGER.directory().equalsIgnoreCase(value) ? DraftTarget.Kind.TRIGGER : null;
      }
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

   private static EditorBrowser.ActionList actionListOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.ActionList list ? list : null;
   }

   private static EditorBrowser.CommandForm commandFormOrNull(EditorBrowser.View view) {
      return view instanceof EditorBrowser.CommandForm form ? form : null;
   }

   /**
    * M10c definition sub-routes: {@code /actions}, {@code /form} and {@code /field} edit a detached draft.
    * The {@code /enabled} sub-route is the narrow hot-toggle exception: it writes only the enabled flag through the
    * shared backup, validation, atomic-write and reload/rollback path, without creating a draft.
    */
   private void handleDefinitionAction(
      HttpExchange exchange, String method, EditorActor actor, DraftTarget.Kind kind, String name, String action
   ) throws IOException {
      if (action.equals("enabled")) {
         this.requireMethod(exchange, method, "POST");
         Map<String, Object> body = objectBody(exchange);
         Object rawEnabled = body.get("enabled");
         if (!(rawEnabled instanceof Boolean enabled)) {
            this.error(exchange, 400, com.bachcter.velocityconduit.i18n.Text.of("diag.web.enabledBoolean"));
            return;
         }

         EditorService.ImmediateToggleResult toggle = this.browser.setEnabledImmediately(actor, kind, name, enabled);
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
               case "/app.js" -> WEB_ROOT + "/app.js";
               case "/style.css" -> WEB_ROOT + "/style.css";
               default -> localizedResource(path);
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

      return false;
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
      if (this.config().allowLanHttp() && "0.0.0.0".equals(bind)) {
         for (String address : this.localIpv4Addresses()) {
            origins.add("http://" + address + ":" + this.port());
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

      return false;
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
      if (this.config().allowLanHttp() && "0.0.0.0".equals(bind)) {
         addLocalIpv4Hosts(hosts, port);
      }

      return hosts;
   }

   private void addLocalIpv4Hosts(Set<String> hosts, int port) {
      for (String address : this.localIpv4Addresses()) {
         addHost(hosts, address, port);
      }
   }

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
               if (address instanceof Inet4Address && !address.isAnyLocalAddress()) {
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

   private void requireMethod(HttpExchange exchange, String method, String expected) throws IOException {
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
   }

   private void send(HttpExchange exchange, int status, Object body, String setCookie) throws IOException {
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
   private void error(HttpExchange exchange, int status, com.bachcter.velocityconduit.i18n.Text text) throws IOException {
      this.send(exchange, status, WebViews.failure(text), null);
   }

   private Map<String, Object> objectBody(HttpExchange exchange) throws IOException {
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

   private static String string(Object value) {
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
   private void discardBody(InputStream in) {
      this.discardBody(in, MAX_DRAIN_BYTES);
   }

   /** As {@link #discardBody(InputStream)}, up to {@code max} bytes (a route with a larger body limit drains past it). */
   private void discardBody(InputStream in, long max) {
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
   private String rateLimitKey(HttpExchange exchange) {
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

   private static String firstHeader(Headers headers, String name) {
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

   private static int parseInt(String value, int fallback) {
      if (value == null) {
         return fallback;
      }

      try {
         return Integer.parseInt(value.trim());
      } catch (NumberFormatException e) {
         return fallback;
      }
   }

   private static Map<String, String> parseQuery(String raw) {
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

   private static String decodePathSegment(String value) {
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

   private static final int DEFAULT_PAGE_SIZE = 20;

   private static final class BodyTooLargeException extends IOException {
   }

   private static final class MethodNotAllowedException extends RuntimeException {
   }
}
