package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * M42: how Weditor looks on this proxy, the {@code editor.look} settings of config.yaml. Nothing here can stop anything
 * from working: a value that cannot be read is reported and its default is used. The page gets it with its first bytes
 * ({@link #dress}), so it never shows other colours first; {@code web/js/look.js} makes of a colour what each theme needs.
 *
 * @param normal     the colour of the line: {@link #AUTO}, {@code #rrggbb}, or two of those with a space between
 * @param warning    the same in the last two minutes of a session
 * @param critical   the same in the last 30 seconds
 * @param growMillis how long the page takes to grow out of the name after signing in; 0 = it is there at once
 * @param animations whether anything in Weditor moves
 * @param sliding    whether what goes from one place to another slides there
 * @param gamePictures whether the items are shown with the game's own pictures, which the proxy fetches from Mojang
 */
public record WebLook(String normal, String warning, String critical, long growMillis, boolean animations, boolean sliding, boolean gamePictures) {
   public static final String AUTO = "auto";
   public static final long MAX_GROW_MILLIS = 10_000L;
   public static final WebLook DEFAULTS = new WebLook(AUTO, AUTO, AUTO, 2_500L, true, true, false);

   public static final String NORMAL = "editor.look.colors.normal";
   public static final String WARNING = "editor.look.colors.warning";
   public static final String CRITICAL = "editor.look.colors.critical";
   public static final String GROW_TIME = "editor.look.grow-time";
   public static final String ANIMATIONS = "editor.look.animations";
   public static final String SLIDING = "editor.look.sliding";
   public static final String GAME_PICTURES = "editor.look.game-pictures";

   private static final Pattern COLOUR = Pattern.compile("#(?:[0-9a-f]{3}|[0-9a-f]{6})");

   public static WebLook parse(Section config, Problems problems) {
      return new WebLook(
         colour(config, NORMAL, problems), colour(config, WARNING, problems), colour(config, CRITICAL, problems),
         growTime(config, problems), flag(config, ANIMATIONS, true, problems), flag(config, SLIDING, true, problems), flag(config, GAME_PICTURES, false, problems)
      );
   }

   /** {@code auto}, one colour or two, written as the page reads them; null when it is something else. */
   public static String colour(String text) {
      String[] parts = text == null ? new String[0] : text.trim().toLowerCase(Locale.ROOT).split("[\\s,]+");
      if (parts.length == 1 && parts[0].equals(AUTO)) {
         return AUTO;
      }
      if (parts.length < 1 || parts.length > 2) {
         return null;
      }
      for (String part : parts) {
         if (!COLOUR.matcher(part).matches()) {
            return null;
         }
      }
      return String.join(" ", parts);
   }

   /** The time the page takes to grow, in milliseconds; -1 when the text is none, or too long. A plain 0 needs no unit. */
   public static long growTime(String text) {
      Duration time = text != null && text.trim().equals("0") ? Duration.ZERO : DurationParser.parse(text);
      return time == null || time.toMillis() > MAX_GROW_MILLIS ? -1L : time.toMillis();
   }

   /** The time as one would write it: 2.5s, 800ms, 0s. */
   public String growTime() {
      return this.growMillis % 1000L == 0L ? this.growMillis / 1000L + "s"
         : this.growMillis % 100L == 0L && this.growMillis > 1000L ? this.growMillis / 1000L + "." + this.growMillis % 1000L / 100L + "s" : this.growMillis + "ms";
   }

   /** What the page is told. */
   public Map<String, Object> toMap() {
      Map<String, Object> colours = new LinkedHashMap<>();
      colours.put("normal", this.normal);
      colours.put("warning", this.warning);
      colours.put("critical", this.critical);
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("colors", colours);
      out.put("grow", this.growMillis);
      out.put("animations", this.animations);
      out.put("sliding", this.sliding);
      out.put("pictures", this.gamePictures);
      return out;
   }

   /** The page with its look written on it. On the body, whose attributes also come through the relay. */
   String dress(String page) {
      String json = Json.write(this.toMap()).replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
      return page.replace("<body>", "<body data-look=\"" + json + "\">");
   }

   private static String colour(Section config, String key, Problems problems) {
      if (!config.contains(key)) {
         return AUTO;
      }
      Object raw = config.get(key);
      if (raw == null) {
         // "normal: #2fb5ea" without quotes: for YAML the colour is a comment
         problems.warn("config.yaml", Text.of("diag.webLook.colourNeedsQuotes", "key", key));
         return AUTO;
      }
      String colour = raw instanceof Section ? null : colour(String.valueOf(raw));
      if (colour == null) {
         problems.warn("config.yaml", Text.of("diag.webLook.colour", "key", key, "raw", raw instanceof Section ? "…" : raw));
         return AUTO;
      }
      return colour;
   }

   private static long growTime(Section config, Problems problems) {
      Object raw = config.get(GROW_TIME);
      if (raw == null) {
         return DEFAULTS.growMillis;
      }
      long millis = growTime(String.valueOf(raw));
      if (millis < 0L) {
         problems.warn("config.yaml", Text.of("diag.webLook.growTime", "key", GROW_TIME, "raw", raw, "default", DEFAULTS.growTime()));
         return DEFAULTS.growMillis;
      }
      return millis;
   }

   private static boolean flag(Section config, String key, boolean otherwise, Problems problems) {
      Object raw = config.get(key);
      if (raw != null && !(raw instanceof Boolean)) {
         problems.warn("config.yaml", Text.of("diag.webLook.flag", "key", key, "raw", raw, "default", otherwise));
      }
      return raw instanceof Boolean flag ? flag : otherwise;
   }
}
