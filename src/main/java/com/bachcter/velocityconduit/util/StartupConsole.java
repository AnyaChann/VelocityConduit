package com.bachcter.velocityconduit.util;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;

/**
 * Compact startup output for VelocityConduit.
 *
 * <p>Every line is an independent Velocity log entry. The VC mark has no enclosing frame, so messages from other
 * plugins can appear between startup lines without breaking a box or making the console hard to read. The cyan/blue
 * palette follows the plugin's showcase gradient (#55ffff to #0088ff) and the web editor accent (#6ea8fe).
 */
public final class StartupConsole {
   private static final String RESET = "\u001B[0m";
   private static final String CYAN = "\u001B[38;2;85;255;255m";
   private static final String BLUE = "\u001B[38;2;0;136;255m";
   private static final String ACCENT_BOLD = "\u001B[1;38;2;110;168;254m";

   // M34a: ASCII only. A Windows console that is not set to UTF-8 printed the block characters as "?".
   private static final String[] V_MARK = {
      "__     __",
      "\\ \\   / /",
      " \\ \\ / / ",
      "  \\ V /  ",
      "   \\_/   "
   };
   private static final String[] C_MARK = {
      "  ____ ",
      " / ___|",
      "| |    ",
      "| |___ ",
      " \\____|"
   };

   private StartupConsole() {
   }

   /**
    * Prints the colored VC mark and brand before the normal startup status. ANSI is used only when the process
    * appears to have a color-capable console; NO_COLOR and TERM=dumb are respected. Set
    * -Dvelocityconduit.startup-color=true|false to override detection.
    */
   public static void begin(String version) {
      String[] details = {
         paint("  VELOCITYCONDUIT", ACCENT_BOLD),
         "  " + paint("v" + version, BLUE),
         "  " + Messages.server("log.startup.tagline"),
         "",
         ""
      };

      for (int i = 0; i < V_MARK.length; i++) {
         log("  " + paint(V_MARK[i], CYAN) + " " + paint(C_MARK[i], BLUE) + details[i]);
      }
      log("");
   }

   private static String paint(String text, String color) {
      return useAnsiColors() ? color + text + RESET : text;
   }

   private static boolean useAnsiColors() {
      String override = System.getProperty("velocityconduit.startup-color");
      if (override != null) {
         return Boolean.parseBoolean(override);
      }
      if (System.getenv("NO_COLOR") != null || "dumb".equalsIgnoreCase(System.getenv("TERM"))) {
         return false;
      }

      String term = System.getenv("TERM");
      return System.console() != null
         || (term != null && !term.isBlank())
         || System.getenv("WT_SESSION") != null
         || System.getenv("ANSICON") != null
         || "ON".equalsIgnoreCase(System.getenv("ConEmuANSI"));
   }

   public static void section(String title) {
      log(title + ":");
   }

   public static void progress(String message) {
      log("  -> " + message);
   }

   public static void success(String message) {
      log("  [" + Messages.server("log.level.ok") + "] " + message);
   }

   public static void info(String label, String message) {
      String safeLabel = label == null || label.isBlank() ? Messages.server("log.level.info") : label.trim();
      log("  " + safeLabel + ": " + (message == null ? "" : message));
   }

   public static void warning(String label, String message) {
      issue(false, label, message);
   }

   public static void error(String message) {
      VelocityConduit.instance.getLogger().error("[VelocityConduit] " + (message == null ? "" : message));
   }

   public static void issue(boolean error, String where, String message) {
      String level = Messages.server(error ? "log.level.error" : "log.level.warn");
      String location = where == null || where.isBlank() ? Messages.server("log.startup.configuration") : where.trim();
      String detail = message == null ? "" : message.trim();
      String formatted = "[VelocityConduit] " + level + " " + location + (detail.isEmpty() ? "" : ": " + detail);
      if (error) {
         VelocityConduit.instance.getLogger().error(formatted);
      } else {
         VelocityConduit.instance.getLogger().warn(formatted);
      }
   }

   /** A sentence to the person at the console, after everything else. */
   public static void hint(String message) {
      log("  " + paint(message, ACCENT_BOLD));
   }

   public static void finish() {
      success(Messages.server("log.startup.ready"));
   }

   public static void fail() {
      VelocityConduit.instance.getLogger().error("[VelocityConduit] " + Messages.server("log.startup.failed"));
   }

   private static void log(String message) {
      VelocityConduit.instance.getLogger().info(message);
   }
}
