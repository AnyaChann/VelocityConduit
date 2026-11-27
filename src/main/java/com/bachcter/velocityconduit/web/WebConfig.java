package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The {@code editor.web} settings of config.yaml (M10a design D1, D5). This record is deliberately free of any
 * Velocity type so the web layer stays a thin, testable adapter. Defaults are safe: the feature is off, bound to
 * loopback, and never invents a browser-reachable URL from an untrusted {@code Host} header.
 *
 * @param enabled      whether web editing is allowed; false is a hard off switch, true does not auto-start the listener
 * @param bind         the address the local HTTP listener binds to (loopback by default)
 * @param port         the local HTTP port (0 lets the OS choose one, used by tests)
 * @param publicBaseUrl the browser-reachable base URL, required for a non-loopback bind; never derived from a request
 * @param sessionTtlMillis how long a redeemed browser session stays valid
 * @param pairingTtlMillis how long a one-time pairing token stays redeemable
 * @param applyTtlMillis how long a one-time apply code stays usable before it must be reissued
 * @param idleTimeoutMillis how long the listener may remain without authenticated browser activity
 * @param allowLanHttp whether the listener accepts cleartext LAN HTTP access (Host/Origin from a local IPv4 address).
 *                     False by default: the cookie is not marked Secure on a plain-HTTP path, so a wildcard bind only
 *                     answers the configured public HTTPS hostname and loopback unless the operator opts in.
 * @param trustedProxies TCP peer addresses whose {@code X-Forwarded-For} header may supply the rate-limit key. Empty by
 *                       default: the header is ignored and the direct peer address is always used.
 * @param shortCode whether {@code weditor code} may mint a short single-use sign-in code (M15d.6). Off by default: a short
 *                  code carries far less entropy than a link, so the operator opts in. See M15D_SHORT_CODE_DESIGN.md.
 * @param containerBind true when {@code bind: auto} found the proxy inside a container and chose the wildcard address: a
 *                      published container port reaches the process only through a non-loopback address, and the
 *                      Host/Origin checks still answer only loopback names and the public base URL.
 * @param allowInsecureHttp whether an {@code http://} public base URL is accepted on a non-loopback bind: a hosting panel
 *                          gives an IP and a port but no way to add HTTPS. Off by default; the link, the cookie and every
 *                          request then cross the Internet unencrypted, and the console, the check and the page say so.
 * @param lanHosts      host names (no scheme, no port) a browser may use on the cleartext LAN/VPN path, such as a
 *                      Tailscale MagicDNS name or {@code mypc.local}. Only used with {@code allowLanHttp}; the first one
 *                      is the address printed when there is no public base URL.
 * @param relayEnabled  whether {@code weditor relay} may open Weditor through a relay (M26), with no listener on the proxy.
 * @param relayUrl      the relay's base URL ({@code https://host}); empty when none is configured.
 * @param mode          how {@code /velocityconduit weditor} opens Weditor: {@link #MODE_RELAY} (through the relay, no
 *                      port) or {@link #MODE_LOCAL} (the local listener). {@code weditor mode <mode>} picks one each time.
 */
public record WebConfig(
   boolean enabled,
   String bind,
   int port,
   String publicBaseUrl,
   long sessionTtlMillis,
   long pairingTtlMillis,
   long applyTtlMillis,
   long idleTimeoutMillis,
   boolean allowLanHttp,
   List<String> trustedProxies,
   boolean shortCode,
   boolean containerBind,
   boolean allowInsecureHttp,
   List<String> lanHosts,
   boolean relayEnabled,
   String relayUrl,
   String mode
) {
   /** {@code /velocityconduit weditor} opens Weditor through the relay: nothing listens on the proxy (the default). */
   public static final String MODE_RELAY = "relay";
   /** {@code /velocityconduit weditor} opens the local listener, as before the relay existed. */
   public static final String MODE_LOCAL = "local";
   public static final List<String> MODES = List.of(MODE_RELAY, MODE_LOCAL);

   /** Normalises the lists so callers never see a null. */
   public WebConfig {
      trustedProxies = trustedProxies == null ? List.of() : List.copyOf(trustedProxies);
      lanHosts = lanHosts == null ? List.of() : List.copyOf(lanHosts);
      relayUrl = relayUrl == null ? "" : relayUrl;
      mode = MODES.contains(mode) ? mode : MODE_LOCAL;
   }

   /** Source compatibility for tests/integrations that predate {@code mode}: the local listener, as they expect. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis,
      boolean allowLanHttp, List<String> trustedProxies, boolean shortCode, boolean containerBind,
      boolean allowInsecureHttp, List<String> lanHosts, boolean relayEnabled, String relayUrl
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, allowLanHttp, trustedProxies, shortCode,
         containerBind, allowInsecureHttp, lanHosts, relayEnabled, relayUrl, MODE_LOCAL);
   }

   /** Source compatibility for tests/integrations that predate the relay settings (M26): the default relay. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis,
      boolean allowLanHttp, List<String> trustedProxies, boolean shortCode, boolean containerBind,
      boolean allowInsecureHttp, List<String> lanHosts
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, allowLanHttp, trustedProxies, shortCode,
         containerBind, allowInsecureHttp, lanHosts, true, DEFAULT_RELAY_URL);
   }

   /** Source compatibility for tests/integrations that predate the panel and LAN host settings. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis,
      boolean allowLanHttp, List<String> trustedProxies, boolean shortCode, boolean containerBind
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, allowLanHttp, trustedProxies, shortCode, containerBind, false, List.of());
   }

   /** Source compatibility for tests/integrations that predate the container-aware bind. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis,
      boolean allowLanHttp, List<String> trustedProxies, boolean shortCode
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, allowLanHttp, trustedProxies, shortCode, false);
   }

   /** Source compatibility for tests/integrations that predate the short sign-in code. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis,
      boolean allowLanHttp, List<String> trustedProxies
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, allowLanHttp, trustedProxies, false, false);
   }

   /** Source compatibility for existing tests/integrations using the pre-flags configuration shape. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis, long idleTimeoutMillis
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, idleTimeoutMillis, false, List.of(), false, false);
   }

   /** Source compatibility for existing tests/integrations using the pre-timeout configuration shape. */
   public WebConfig(
      boolean enabled, String bind, int port, String publicBaseUrl,
      long sessionTtlMillis, long pairingTtlMillis, long applyTtlMillis
   ) {
      this(enabled, bind, port, publicBaseUrl, sessionTtlMillis, pairingTtlMillis, applyTtlMillis, DEFAULT_IDLE_TIMEOUT_MILLIS, false, List.of(), false, false);
   }
   public static final String DEFAULT_BIND = "127.0.0.1";
   /** {@code bind: auto}: loopback on a normal machine, the wildcard address inside a container. */
   public static final String AUTO_BIND = "auto";
   public static final String WILDCARD_BIND = "0.0.0.0";

   /**
    * Whether the proxy runs inside a container (Docker, Podman, Kubernetes, LXC). Checked from markers the runtime
    * leaves behind; {@code -Dvelocityconduit.container=true|false} overrides the detection.
    */
   public static boolean inContainer() {
      String override = System.getProperty("velocityconduit.container");
      if (override != null) {
         return Boolean.parseBoolean(override);
      }

      try {
         if (java.nio.file.Files.exists(java.nio.file.Path.of("/.dockerenv"))
            || java.nio.file.Files.exists(java.nio.file.Path.of("/run/.containerenv"))
            || System.getenv("KUBERNETES_SERVICE_HOST") != null
            || System.getenv("container") != null) {
            return true;
         }

         java.nio.file.Path cgroup = java.nio.file.Path.of("/proc/1/cgroup");
         if (java.nio.file.Files.isReadable(cgroup)) {
            String text = java.nio.file.Files.readString(cgroup).toLowerCase(Locale.ROOT);
            return text.contains("docker") || text.contains("kubepods") || text.contains("containerd") || text.contains("libpod") || text.contains("/lxc/");
         }
      } catch (Exception | Error ignored) {
         // Unreadable markers mean "not a container": the safe, loopback answer.
      }

      return false;
   }
   public static final int DEFAULT_PORT = 38123;
   public static final long DEFAULT_SESSION_TTL_MILLIS = 30L * 60 * 1000;
   public static final long DEFAULT_PAIRING_TTL_MILLIS = 5L * 60 * 1000;
   public static final long DEFAULT_APPLY_TTL_MILLIS = 5L * 60 * 1000;
   /** Absolute cap on a renewed session, measured from sign-in. */
   public static final long DEFAULT_SESSION_MAX_LIFETIME_MILLIS = 8L * 60 * 60 * 1000;
   public static final long DEFAULT_IDLE_TIMEOUT_MILLIS = 30L * 60 * 1000;
   /** M26: the project's relay (relay/ deployed on Cloudflare Workers), so {@code weditor relay} works with no setting. */
   public static final String DEFAULT_RELAY_URL = "https://relay.2c2tmc.io.vn";

   public static WebConfig defaults() {
      return new WebConfig(
         false, DEFAULT_BIND, DEFAULT_PORT, "", DEFAULT_SESSION_TTL_MILLIS, DEFAULT_PAIRING_TTL_MILLIS, DEFAULT_APPLY_TTL_MILLIS,
         DEFAULT_IDLE_TIMEOUT_MILLIS, false, List.of(), false, false, false, List.of(), true, DEFAULT_RELAY_URL, MODE_RELAY
      );
   }

   /**
    * Reads the {@code editor.web} section. Absent settings keep their defaults; a value that is present but invalid
    * falls back to its default with a warning, so a typo can never make the feature silently unreachable.
    */
   public static WebConfig parse(Section config, Problems problems) {
      WebConfig defaults = defaults();
      if (config == null || !config.contains("editor.web")) {
         return defaults;
      }

      if (!config.isSection("editor.web")) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.editorWebSectionWebEditor"));
         return defaults;
      }

      Section web = config.getSection("editor.web");
      boolean enabled = boolValue(web.get("enabled"), defaults.enabled());
      String bind = stringValue(web.get("bind"), defaults.bind());
      boolean containerBind = false;
      if (bind.equalsIgnoreCase(AUTO_BIND)) {
         containerBind = inContainer();
         bind = containerBind ? WILDCARD_BIND : DEFAULT_BIND;
      }
      int port = intValue(web.get("port"), 1, 65535, defaults.port(), "editor.web.port", problems);
      String publicBaseUrl = rootPublicBaseUrl(stringValue(web.get("public-base-url"), defaults.publicBaseUrl()), problems);
      long sessionTtl = duration(web.get("session-ttl"), defaults.sessionTtlMillis(), "editor.web.session-ttl", problems);
      long pairingTtl = duration(web.get("pairing-ttl"), defaults.pairingTtlMillis(), "editor.web.pairing-ttl", problems);
      long applyTtl = duration(web.get("apply-ttl"), defaults.applyTtlMillis(), "editor.web.apply-ttl", problems);
      long idleTimeout = duration(web.get("idle-timeout"), defaults.idleTimeoutMillis(), "editor.web.idle-timeout", problems);
      boolean allowLanHttp = boolValue(web.get("allow-lan-http"), defaults.allowLanHttp());
      List<String> trustedProxies = ipList(web.get("trusted-proxies"), defaults.trustedProxies(), "editor.web.trusted-proxies", problems);
      boolean shortCode = boolValue(web.get("short-code"), defaults.shortCode());
      boolean allowInsecureHttp = boolValue(web.get("allow-insecure-http"), defaults.allowInsecureHttp());
      List<String> lanHosts = hostList(web.get("lan-hosts"), "editor.web.lan-hosts", problems);
      boolean relayEnabled = defaults.relayEnabled();
      String relayUrl = defaults.relayUrl();
      Object relay = web.get("relay");
      if (relay instanceof Section section) {
         relayEnabled = boolValue(section.get("enabled"), relayEnabled);
         Object url = section.get("url");
         if (url != null && !String.valueOf(url).isBlank()) {
            relayUrl = relayUrl(String.valueOf(url), problems);
         }
      } else if (relay != null) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.relaySection"));
      }
      String mode = defaults.mode();
      Object rawMode = web.get("mode");
      if (rawMode != null) {
         String value = String.valueOf(rawMode).trim().toLowerCase(Locale.ROOT);
         if (MODES.contains(value)) {
            mode = value;
         } else {
            problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.mode", "value", rawMode, "modes", String.join(", ", MODES)));
         }
      }
      return new WebConfig(enabled, bind, port, publicBaseUrl, sessionTtl, pairingTtl, applyTtl, idleTimeout, allowLanHttp, trustedProxies, shortCode, containerBind,
         allowInsecureHttp, lanHosts, relayEnabled, relayUrl, mode);
   }

   /**
    * The URL printed to the operator; never built from a request header. In order: the public base URL; on the LAN/VPN
    * path the first {@code lan-hosts} name, or this machine's private address for a wildcard bind; otherwise the bind.
    */
   public String baseUrl() {
      String base = this.publicBaseUrl == null ? "" : this.publicBaseUrl.trim();
      if (!base.isEmpty()) {
         return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
      }

      if (this.lanPath()) {
         if (!this.lanHosts.isEmpty()) {
            return "http://" + this.lanHosts.get(0) + ":" + this.port;
         }

         if (this.wildcardBind()) {
            String address = preferredLanAddress(privateIpv4Addresses());
            if (address != null) {
               return "http://" + address + ":" + this.port;
            }
         }
      }

      // A wildcard address is where the listener binds, not where a browser goes: the published port is on localhost.
      String host = this.containerBind || this.wildcardBind() ? "localhost" : this.bind;
      if (host.contains(":") && !host.startsWith("[")) {
         host = "[" + host + "]";
      }
      return "http://" + host + ":" + this.port;
   }

   /** Whether the listener binds every address (0.0.0.0 or ::). */
   public boolean wildcardBind() {
      String value = this.bind == null ? "" : this.bind.trim();
      return value.equals(WILDCARD_BIND) || value.equals("::") || value.equals("[::]");
   }

   /**
    * The cleartext LAN/VPN path: {@code allow-lan-http} on a non-loopback bind outside a container. A container's own
    * addresses are not where a browser goes, so there it needs the public base URL instead.
    */
   public boolean lanPath() {
      return this.allowLanHttp && !this.loopbackBind() && !this.containerBind;
   }

   /** Whether the printed address is plain http to another machine, so the link and cookie travel unencrypted. */
   public boolean cleartextRemote() {
      String url = this.baseUrl().toLowerCase(Locale.ROOT);
      if (!url.startsWith("http://")) {
         return false;
      }

      String host;
      try {
         host = URI.create(url).getHost();
      } catch (IllegalArgumentException e) {
         return true;
      }
      if (host == null) {
         return false;
      }
      if (host.startsWith("[") && host.endsWith("]")) {
         host = host.substring(1, host.length() - 1);
      }
      // Literal names only: a DNS lookup here would block the command thread for a printed hint.
      return !(host.equals("localhost") || host.equals("::1") || host.equals("0:0:0:0:0:0:0:1") || host.matches("127(\\.\\d{1,3}){3}"));
   }

   /**
    * This machine's private IPv4 addresses (RFC 1918, the 100.64.0.0/10 range VPNs such as Tailscale use, and
    * link-local), the only ones the LAN path accepts: a public address is the Internet, which needs
    * {@code allow-insecure-http} and a public base URL instead.
    */
   public static List<String> privateIpv4Addresses() {
      List<String> addresses = new ArrayList<>();
      try {
         java.util.Enumeration<java.net.NetworkInterface> interfaces = java.net.NetworkInterface.getNetworkInterfaces();
         while (interfaces != null && interfaces.hasMoreElements()) {
            java.net.NetworkInterface network = interfaces.nextElement();
            if (!network.isUp() || network.isLoopback()) {
               continue;
            }
            java.util.Enumeration<InetAddress> entries = network.getInetAddresses();
            while (entries.hasMoreElements()) {
               InetAddress address = entries.nextElement();
               if (isPrivateIpv4(address) && !addresses.contains(address.getHostAddress())) {
                  addresses.add(address.getHostAddress());
               }
            }
         }
      } catch (java.net.SocketException | RuntimeException ignored) {
         // No interface list: the printed URL falls back to localhost and the LAN path accepts no address.
      }
      return addresses;
   }

   /** RFC 1918, 100.64.0.0/10 (carrier-grade NAT, used by Tailscale) or link-local; never loopback or a public address. */
   public static boolean isPrivateIpv4(InetAddress address) {
      if (!(address instanceof java.net.Inet4Address) || address.isLoopbackAddress() || address.isAnyLocalAddress()) {
         return false;
      }
      byte[] b = address.getAddress();
      int first = b[0] & 0xff;
      int second = b[1] & 0xff;
      return address.isSiteLocalAddress() || address.isLinkLocalAddress() || (first == 100 && second >= 64 && second <= 127);
   }

   /**
    * The address to print for a wildcard bind on the LAN path: a home or office network first (192.168, then 10, then
    * 172.16-31, where container bridges also live), then a VPN (100.64/10), then link-local. Null when there is none.
    */
   public static String preferredLanAddress(List<String> addresses) {
      String best = null;
      int bestRank = Integer.MAX_VALUE;
      for (String address : addresses) {
         int rank = address.startsWith("192.168.") ? 0
            : address.startsWith("10.") ? 1
            : address.startsWith("172.") ? 2
            : address.startsWith("100.") ? 3
            : address.startsWith("169.254.") ? 5 : 4;
         if (rank < bestRank) {
            best = address;
            bestRank = rank;
         }
      }
      return best;
   }

   /** Whether the printed URL is HTTPS, which decides the Secure cookie attribute. */
   public boolean secure() {
      return this.baseUrl().toLowerCase(Locale.ROOT).startsWith("https://");
   }

   public boolean loopbackBind() {
      try {
         return InetAddress.getByName(this.bind).isLoopbackAddress();
      } catch (Exception e) {
         // "localhost" and unresolved names: treat the common local name as loopback, everything else as remote.
         return "localhost".equalsIgnoreCase(this.bind);
      }
   }

   /**
    * A reason the listener must not start, or null when the configuration is safe. A non-loopback bind needs an address
    * a browser can use: an HTTPS public base URL; or, opted into, the LAN/VPN path ({@code allow-lan-http}) or an
    * {@code http://} public base URL ({@code allow-insecure-http}, for a hosting panel's IP and port).
    */
   public com.bachcter.velocityconduit.i18n.Text refusal() {
      if (!this.enabled || this.loopbackBind()) {
         return null;
      }

      boolean publicSet = this.publicBaseUrl != null && !this.publicBaseUrl.isBlank();
      if (!publicSet) {
         // bind: auto inside a container: the wildcard is only the container side of a published port.
         if (this.containerBind || this.allowLanHttp) {
            return null;
         }
         return com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.publicUrlRequired", "bind", this.bind);
      }

      if (!this.secure() && !this.allowInsecureHttp) {
         return com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.publicUrlHttps", "bind", this.bind);
      }

      return null;
   }

   /**
    * Only a base URL served from the site root is usable: the frontend loads root-absolute assets ({@code /app.js},
    * {@code /style.css}) and calls root-absolute {@code /api} routes, so a path prefix such as
    * {@code https://mc.example.com/editor} would 404 and break the same-origin check. Rather than half-work, a
    * non-root path (or a query/fragment) is refused with a warning and the default empty base URL is kept.
    */
   /**
    * M26: the relay's base URL, {@code https://host[:port]} with no path, query or fragment. Plain {@code http} only for a
    * loopback host (a relay running on this machine, for tests). Anything else warns and leaves no relay configured.
    */
   static String relayUrl(String value, Problems problems) {
      String trimmed = value.trim();
      while (trimmed.endsWith("/")) {
         trimmed = trimmed.substring(0, trimmed.length() - 1);
      }
      boolean valid = false;
      try {
         URI uri = URI.create(trimmed);
         String host = uri.getHost();
         String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
         boolean loopback = host != null && (host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"));
         valid = host != null
            && (scheme.equals("https") || (scheme.equals("http") && loopback))
            && (uri.getRawPath() == null || uri.getRawPath().isEmpty())
            && uri.getRawQuery() == null
            && uri.getRawFragment() == null
            && uri.getRawUserInfo() == null;
      } catch (IllegalArgumentException ignored) {
         valid = false;
      }
      if (!valid) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.relayUrl", "value", value));
         return "";
      }
      return trimmed;
   }

   /** M26: a relay can be used (on, with a URL). */
   public boolean relayConfigured() {
      return this.relayEnabled && this.relayUrl != null && !this.relayUrl.isBlank();
   }

   private static String rootPublicBaseUrl(String value, Problems problems) {
      if (value == null || value.isBlank()) {
         return "";
      }

      boolean valid = false;
      try {
         URI uri = URI.create(value.trim());
         String path = uri.getPath();
         valid = uri.getHost() != null
            && (path == null || path.isEmpty() || path.equals("/"))
            && uri.getRawQuery() == null
            && uri.getRawFragment() == null;
      } catch (IllegalArgumentException ignored) {
         valid = false;
      }

      if (!valid) {
         problems.warn(
            "config.yaml",
            com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.editorWebPublicBaseUrl", "value", value));
         return "";
      }

      return value;
   }

   private static boolean boolValue(Object raw, boolean fallback) {
      if (raw instanceof Boolean flag) {
         return flag;
      }

      if (raw == null) {
         return fallback;
      }

      String text = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
      return switch (text) {
         case "true", "yes", "on" -> true;
         case "false", "no", "off" -> false;
         default -> fallback;
      };
   }

   /**
    * Reads a list of literal IP addresses, normalising each to its canonical host address so the proxy comparison is
    * exact. A non-list value is ignored with a warning; a bad entry is dropped rather than making the whole list inert.
    */
   private static List<String> ipList(Object raw, List<String> fallback, String key, Problems problems) {
      if (raw == null) {
         return fallback;
      }

      if (!(raw instanceof List<?> list)) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.listIpAddressesIgnoring", "key", key));
         return fallback;
      }

      List<String> values = new ArrayList<>();
      for (Object item : list) {
         if (item == null) {
            continue;
         }

         String text = String.valueOf(item).trim();
         if (text.isEmpty()) {
            continue;
         }

         try {
            String normalised = InetAddress.getByName(text).getHostAddress();
            if (!values.contains(normalised)) {
               values.add(normalised);
            }
         } catch (Exception e) {
            problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.invalidEntryIgnoring", "key", key, "text", text));
         }
      }

      return List.copyOf(values);
   }

   /**
    * Reads a list of host names for the LAN path: letters, digits, dots and hyphens, no scheme or port, lower-cased. A
    * bad entry is dropped with a warning; a non-list value is ignored with a warning.
    */
   private static List<String> hostList(Object raw, String key, Problems problems) {
      if (raw == null) {
         return List.of();
      }

      if (!(raw instanceof List<?> list)) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.listHostNamesIgnoring", "key", key));
         return List.of();
      }

      List<String> values = new ArrayList<>();
      for (Object item : list) {
         String text = item == null ? "" : String.valueOf(item).trim().toLowerCase(Locale.ROOT);
         if (text.isEmpty()) {
            continue;
         }
         if (text.length() > 253 || !HOST_NAME.matcher(text).matches()) {
            problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.invalidHostNameIgnoring", "key", key, "text", item));
            continue;
         }
         if (!values.contains(text)) {
            values.add(text);
         }
      }

      return List.copyOf(values);
   }

   private static final java.util.regex.Pattern HOST_NAME =
      java.util.regex.Pattern.compile("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*");

   private static String stringValue(Object raw, String fallback) {
      if (raw == null || raw instanceof Boolean) {
         return fallback;
      }

      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? fallback : text;
   }

   private static int intValue(Object raw, int min, int max, int fallback, String key, Problems problems) {
      Integer value = null;
      if (raw instanceof Number number) {
         double d = number.doubleValue();
         value = d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE ? Integer.valueOf((int)d) : null;
      } else if (raw != null && !(raw instanceof Boolean)) {
         try {
            value = Integer.parseInt(String.valueOf(raw).trim());
         } catch (NumberFormatException e) {
            value = null;
         }
      }

      if (value == null || value < min || value > max) {
         if (raw != null) {
            problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.invalidUsingDefaultAllowed", "key", key, "raw", raw, "fallback", fallback, "min", min, "max", max));
         }

         return fallback;
      }

      return value;
   }

   private static long duration(Object raw, long fallback, String key, Problems problems) {
      if (raw == null) {
         return fallback;
      }

      Duration parsed = raw instanceof Boolean ? null : DurationParser.parse(String.valueOf(raw));
      if (parsed == null || parsed.isNegative() || parsed.isZero()) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.invalidUsingDefaultS", "key", key, "raw", raw, "fallback", fallback / 1000));
         return fallback;
      }

      long millis = parsed.toMillis();
      if (millis <= 0) {
         problems.warn("config.yaml", com.bachcter.velocityconduit.i18n.Text.of("diag.webConfig.invalidDurationAtLeastMs", "key", key, "raw", raw, "fallback", fallback / 1000));
         return fallback;
      }

      return millis;
   }
}
