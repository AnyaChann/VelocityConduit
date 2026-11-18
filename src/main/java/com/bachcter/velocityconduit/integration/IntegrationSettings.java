package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

/**
 * The {@code integrations:} section of config.yaml.
 *
 * @param off              ids switched off ({@code off}); everything else is {@code auto}
 * @param callTimeoutMillis how long a bounded call into another plugin may take (100 ms - 10 s)
 * @param failureThreshold errors within one minute after which an integration is switched off until
 *                         {@code integrations check}; 0 never switches it off (0 - 1000)
 */
/** @param onlineModeAuth M17i: an online-mode player counts as logged in (online_mode_auth_success, method premium) when they join */
public record IntegrationSettings(Set<String> off, long callTimeoutMillis, int failureThreshold, long serverStatusMillis, boolean onlineModeAuth) {
   public IntegrationSettings(Set<String> off, long callTimeoutMillis, int failureThreshold, long serverStatusMillis) {
      this(off, callTimeoutMillis, failureThreshold, serverStatusMillis, false);
   }

   /** M17F: how often the proxy integration pings the backend servers; 0 = off (the default). */
   public static final long MIN_SERVER_STATUS_MILLIS = 5_000L;
   public static final long MAX_SERVER_STATUS_MILLIS = 600_000L;

   public IntegrationSettings(Set<String> off, long callTimeoutMillis, int failureThreshold) {
      this(off, callTimeoutMillis, failureThreshold, 0L);
   }

   public static final long DEFAULT_CALL_TIMEOUT_MILLIS = 1000L;
   public static final long MIN_CALL_TIMEOUT_MILLIS = 100L;
   public static final long MAX_CALL_TIMEOUT_MILLIS = 10_000L;
   public static final int DEFAULT_FAILURE_THRESHOLD = 20;
   public static final int MAX_FAILURE_THRESHOLD = 1000;
   public static final IntegrationSettings DEFAULTS = new IntegrationSettings(Set.of(), DEFAULT_CALL_TIMEOUT_MILLIS, DEFAULT_FAILURE_THRESHOLD);
   private static final String FILE = "config.yaml";

   public IntegrationSettings {
      off = Set.copyOf(off);
   }

   public static IntegrationSettings disabling(Set<String> ids) {
      return new IntegrationSettings(ids, DEFAULT_CALL_TIMEOUT_MILLIS, DEFAULT_FAILURE_THRESHOLD);
   }

   public boolean isOff(String id) {
      return this.off.contains(id);
   }

   /**
    * Reads {@code integrations:}. A missing section or key keeps the default (today's behaviour); a wrong value falls
    * back to its default with a warning, because a typo here must never switch an integration on or off by accident.
    *
    * @param known the ids that may be configured (the proxy integration is not one of them)
    */
   public static IntegrationSettings parse(Section config, Problems problems, Set<String> known) {
      if (!config.contains("integrations")) {
         return DEFAULTS;
      }

      if (!config.isSection("integrations")) {
         problems.warn(FILE, Text.of("diag.integrations.notSection"));
         return DEFAULTS;
      }

      Section section = config.getSection("integrations");
      Set<String> off = new HashSet<>();
      long timeout = DEFAULT_CALL_TIMEOUT_MILLIS;
      int threshold = DEFAULT_FAILURE_THRESHOLD;
      long serverStatus = 0L;
      boolean onlineModeAuth = false;
      for (String key : section.getRoutesAsStrings(false)) {
         Object raw = section.get(key);
         switch (key) {
            case "call-timeout" -> {
               Duration parsed = raw == null || raw instanceof Boolean ? null : DurationParser.parse(String.valueOf(raw));
               if (parsed == null || parsed.toMillis() < MIN_CALL_TIMEOUT_MILLIS || parsed.toMillis() > MAX_CALL_TIMEOUT_MILLIS) {
                  problems.warn(FILE, Text.of("diag.integrations.invalidCallTimeout", "raw", raw, "default", "1s"));
               } else {
                  timeout = parsed.toMillis();
               }
            }
            case "server-status" -> {
               Boolean switched = raw instanceof Boolean value ? value : raw instanceof String text && text.trim().equalsIgnoreCase("off") ? Boolean.FALSE : null;
               Duration parsed = switched != null ? null : raw == null ? null : DurationParser.parse(String.valueOf(raw));
               if (Boolean.FALSE.equals(switched)) {
                  serverStatus = 0L;
               } else if (parsed == null || parsed.toMillis() < MIN_SERVER_STATUS_MILLIS || parsed.toMillis() > MAX_SERVER_STATUS_MILLIS) {
                  problems.warn(FILE, Text.of("diag.integrations.invalidServerStatus", "raw", raw));
               } else {
                  serverStatus = parsed.toMillis();
               }
            }
            case "online-mode-auth" -> {
               if (raw instanceof Boolean value) {
                  onlineModeAuth = value;
               } else {
                  problems.warn(FILE, Text.of("diag.integrations.invalidOnlineModeAuth", "raw", raw));
               }
            }
            case "failure-threshold" -> {
               Integer value = wholeNumber(raw);
               if (value == null || value < 0 || value > MAX_FAILURE_THRESHOLD) {
                  problems.warn(FILE, Text.of("diag.integrations.invalidFailureThreshold", "raw", raw, "default", DEFAULT_FAILURE_THRESHOLD, "max", MAX_FAILURE_THRESHOLD));
               } else {
                  threshold = value;
               }
            }
            default -> {
               if (ProxyIntegration.ID.equals(key)) {
                  problems.warn(FILE, Text.of("diag.integrations.proxyAlways"));
               } else if (!known.contains(key)) {
                  problems.warn(FILE, Text.of("diag.integrations.unknownIntegration", "key", key, "known", String.join(", ", known.stream().sorted().toList())));
               } else {
                  Boolean on = mode(raw);
                  if (on == null) {
                     problems.warn(FILE, Text.of("diag.integrations.invalidMode", "key", key, "raw", raw));
                  } else if (!on) {
                     off.add(key);
                  }
               }
            }
         }
      }

      return new IntegrationSettings(off, timeout, threshold, serverStatus, onlineModeAuth);
   }

   /** auto / on / true → true; off / false → false (YAML turns a bare {@code off} into false); anything else → null. */
   private static Boolean mode(Object raw) {
      if (raw instanceof Boolean value) {
         return value;
      }

      if (raw instanceof String text) {
         switch (text.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "auto", "on", "true" -> {
               return Boolean.TRUE;
            }
            case "off", "false" -> {
               return Boolean.FALSE;
            }
            default -> {
               return null;
            }
         }
      }

      return null;
   }

   private static Integer wholeNumber(Object raw) {
      if (raw instanceof Number number) {
         double d = number.doubleValue();
         return d == Math.rint(d) && Math.abs(d) <= Integer.MAX_VALUE ? Integer.valueOf((int)d) : null;
      }

      if (raw instanceof String text) {
         try {
            return Integer.parseInt(text.trim());
         } catch (NumberFormatException e) {
            return null;
         }
      }

      return null;
   }
}
