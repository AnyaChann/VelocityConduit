package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.actions.ActionParser.ActionLocation;
import com.bachcter.velocityconduit.animation.Animation.Audience;
import com.bachcter.velocityconduit.animation.Animation.Busy;
import com.bachcter.velocityconduit.animation.LineSettings;
import com.bachcter.velocityconduit.animation.LineSettings.Drawn;
import com.bachcter.velocityconduit.animation.LineSettings.Look;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.animation.LineSettings.Progress;
import com.bachcter.velocityconduit.animation.LineSettings.Way;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

/** Reads one {@code animation} entry of an action list. Every problem goes into the {@link Problems}, as for the other actions. */
final class AnimationParser {
   /** How long a hand-drawn frame is seen when nothing is said. */
   private static final long FRAME = 150L;
   private static final long TICK = 50L;
   /** {@code 300ms | text}: a frame that is seen longer or shorter than the others. */
   private static final Pattern TIMED = Pattern.compile("(\\d+(?:\\.\\d+)?(?:ms|s)) \\| ?(.*)");
   private static final Pattern HEX = Pattern.compile("#[0-9a-fA-F]{6}");
   /** Light that goes on and off more than three times a second can harm people. */
   private static final long FASTEST_FLASH = 334L;

   private final Map<String, Object> fields;
   private final ActionLocation at;
   private final Problems problems;
   private final List<String> idle = new ArrayList<>();

   private AnimationParser(Map<String, Object> fields, ActionLocation at, Problems problems) {
      this.fields = fields;
      this.at = at;
      this.problems = problems;
   }

   static Action parse(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      return new AnimationParser(fields, at, problems).read(parameters, proxyWide);
   }

   private Action read(List<CommandParameter> parameters, boolean proxyWide) {
      int errors = this.problems.errors();
      String text = ActionParser.optionalLines(this.fields, "text", this.at, this.problems);
      String drawn = ActionParser.optionalLines(this.fields, "frames", this.at, this.problems);
      if (this.problems.errors() == errors && text == null && drawn == null) {
         this.problems.error(this.at.where(), Text.of("diag.animation.needsText"), this.at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "text"));
      }

      Place show = this.one("show", Place.values(), Place.ACTIONBAR);
      Way comes = this.one("in", Way.values(), Way.TYPEWRITER);
      Look does = this.one("while", Look.values(), Look.NONE);
      Way goes = this.one("out", Way.values(), Way.FADE);
      Recipients meant = this.fields.get("to") == null ? proxyWide ? Recipients.EVERYONE : Recipients.SELF : Recipients.read(this.fields.get("to"), "to", parameters, proxyWide, this.at, this.problems);
      Audience to = meant == null ? Audience.PLAYER : switch (meant.who()) {
         case PLAYER -> Audience.PLAYER;
         case EVERYONE -> Audience.EVERYONE;
         case SERVER -> meant.what().isEmpty() ? Audience.SERVER : Audience.CHOSEN;
         default -> Audience.CHOSEN;
      };
      Busy busy = this.one("if-busy", Busy.values(), Busy.REPLACE);
      long cycle = this.time("cycle", 0L, false);
      long stay = this.time("stay", 3_000L, true);
      long speed = this.time("speed", FRAME, false);
      String cursor = this.plain("cursor");
      String end = this.plain("end");
      String from = this.word("from", List.of("right", "left"));
      String track = this.word("track", List.of("none", "dots"));
      LineSettings line = new LineSettings(show, text == null ? "" : text, frames(drawn, speed), comes, this.time("in-time", 0L, false), this.sound("in-sound"), "left".equals(from), cursor, "dots".equals(track), does, cycle,
         this.colours(), stay, end, this.sound("count-sound"), goes, this.time("out-time", 0L, false), !Boolean.FALSE.equals(this.yes("still")), this.times(),
         ActionParser.enumValue(this.fields, "color", BossBar.Color.values(), BossBar.Color.YELLOW, this.at, this.problems),
         ActionParser.enumValue(this.fields, "overlay", BossBar.Overlay.values(), BossBar.Overlay.PROGRESS, this.at, this.problems), this.progress(), this.time("after", 0L, true));
      Boolean waits = this.yes("wait");
      String permission = ActionParser.optionalText(this.fields, "view_permission", this.at, this.problems);
      for (String key : new String[]{"text", "end", "frames"}) {
         String shown = key.equals("text") ? text : key.equals("frames") ? drawn : end;
         if (shown != null && !shown.isEmpty()) {
            if (proxyWide) {
               CommandValidator.rejectPlayerPlaceholders(shown, key, this.at.where(), this.problems);
            }
            CommandValidator.warnUnknownPlaceholders(shown, parameters, key, this.at.where(), this.problems);
         }
      }
      if (this.problems.errors() > errors) {
         return null;
      }

      this.warn(line, text != null, drawn != null);
      return new AnimationAction(line, to, to == Audience.CHOSEN ? meant : null, permission, busy, !Boolean.FALSE.equals(waits), this.at.where(), parameters);
   }

   /** What is written but changes nothing, which mostly means that something else was meant. */
   private void warn(LineSettings line, boolean text, boolean drawn) {
      boolean slides = line.comes() == Way.SLIDE || line.goes() == Way.SLIDE;
      boolean counts = line.text().contains("<count>") || line.text().contains("<bar>");
      this.needs(line.show() == Place.BOSSBAR, "color", "overlay", "progress");
      this.needs(drawn, "speed", "still");
      this.needs(!drawn, "text", "in", "while", "out", "stay");
      this.needs(!drawn && line.comes() != Way.NONE, "in-time", "in-sound");
      this.needs(!drawn && line.goes() != Way.NONE, "out-time");
      this.needs(!drawn && line.does() != Look.NONE, "cycle", "colors");
      this.needs(!drawn && slides, "from", "track");
      this.needs(!drawn && (line.comes() == Way.TYPEWRITER || line.goes() == Way.TYPEWRITER), "cursor");
      this.needs(!drawn && counts, "end", "count-sound");
      if (!this.idle.isEmpty()) {
         this.problems.warn(this.at.where(), Text.of("diag.animation.noEffect", "keys", String.join(", ", this.idle)), this.at.diagnostic(Diagnostic.Codes.FIELD_UNKNOWN, this.idle.get(0)));
      }
      if (!drawn && line.does() == Look.BLINK && line.cycle() > 0L && line.cycle() < FASTEST_FLASH) {
         this.problems.warn(this.at.where(), Text.of("diag.animation.flashes", "least", FASTEST_FLASH + "ms"), this.at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "cycle"));
      }
   }

   private void needs(boolean met, String... keys) {
      if (!met) {
         for (String key : keys) {
            if (this.fields.get(key) != null && !this.idle.contains(key)) {
               this.idle.add(key);
            }
         }
      }
   }

   private static List<Drawn> frames(String drawn, long speed) {
      List<Drawn> frames = new ArrayList<>();
      if (drawn != null) {
         for (String line : drawn.split("\n", -1)) {
            Matcher timed = TIMED.matcher(line);
            Duration own = timed.matches() ? DurationParser.parse(timed.group(1)) : null;
            frames.add(own == null || own.isZero() ? new Drawn(line, speed) : new Drawn(timed.group(2), own.toMillis()));
         }
      }
      return frames;
   }

   private <E extends Enum<E>> E one(String key, E[] values, E usual) {
      return ActionParser.enumValue(this.fields, key, values, usual, this.at, this.problems);
   }

   /** @param none whether it may also be 0, which the other times may not */
   private long time(String key, long usual, boolean none) {
      Object raw = this.fields.get(key);
      if (raw == null) {
         return usual;
      }

      if (none) {
         String text = String.valueOf(raw).trim();
         Duration time = DurationParser.parse(text);
         if (text.equals("0") || time != null && time.isZero()) {
            return 0L;
         }
      }
      Duration time = ActionParser.duration(raw, key, this.at, this.problems);
      return time == null ? usual : Math.max(TICK, time.toMillis());
   }

   private String plain(String key) {
      Object raw = this.fields.get(key);
      if (raw instanceof String text) {
         return text.isBlank() ? "" : text;
      }
      String text = ActionParser.optionalText(this.fields, key, this.at, this.problems);
      return text == null ? "" : text;
   }

   private Boolean yes(String key) {
      return this.fields.get(key) == null ? null : ActionParser.bool(this.fields, key, this.at, this.problems);
   }

   private String word(String key, List<String> words) {
      String word = ActionParser.optionalText(this.fields, key, this.at, this.problems);
      if (word == null || words.contains(word.toLowerCase(Locale.ROOT))) {
         return word == null ? null : word.toLowerCase(Locale.ROOT);
      }

      this.problems.error(this.at.where(), Text.of("diag.actionParser.invalidValidValues", "key", key, "raw", word, "valid", String.join(", ", words)), this.at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
      return null;
   }

   private String sound(String key) {
      String sound = ActionParser.optionalText(this.fields, key, this.at, this.problems);
      return sound == null ? null : ActionParser.soundId(sound, key, this.at, this.problems);
   }

   /** Colours, separated by commas or spaces or as a list: #ffc83d, or a name such as gold. */
   private List<Integer> colours() {
      Object raw = this.fields.get("colors");
      List<Integer> colours = new ArrayList<>();
      if (raw == null) {
         return colours;
      }

      String text = raw instanceof List<?> list ? String.join(" ", list.stream().map(String::valueOf).toList()) : String.valueOf(raw);
      for (String one : text.trim().split("[\\s,]+")) {
         TextColor colour = one.startsWith("#") ? HEX.matcher(one).matches() ? TextColor.fromHexString(one) : null : NamedTextColor.NAMES.value(one.toLowerCase(Locale.ROOT).replace("grey", "gray"));
         if (colour == null) {
            this.problems.error(this.at.where(), Text.of("diag.animation.colour", "value", one), this.at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "colors"));
            return colours;
         }
         colours.add(colour.value());
      }
      return colours;
   }

   private int times() {
      Object raw = this.fields.get("times");
      if (raw == null) {
         return 1;
      }

      String text = String.valueOf(raw).trim();
      if (text.matches("\\d{1,6}") && Integer.parseInt(text) > 0) {
         return Integer.parseInt(text);
      }

      this.problems.error(this.at.where(), Text.of("diag.animation.times", "value", text), this.at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "times"));
      return 1;
   }

   private Progress progress() {
      Object raw = this.fields.get("progress");
      if (raw == null) {
         return Progress.USUAL;
      }

      String text = String.valueOf(raw).trim();
      if (text.equalsIgnoreCase("drain")) {
         return new Progress(Progress.Kind.DRAIN, 1.0);
      }
      if (text.equalsIgnoreCase("fill")) {
         return new Progress(Progress.Kind.FILL, 1.0);
      }
      try {
         double part = Double.parseDouble(text);
         if (part >= 0.0 && part <= 1.0) {
            return new Progress(Progress.Kind.FIXED, part);
         }
      } catch (NumberFormatException e) {
         // reported below
      }

      this.problems.error(this.at.where(), Text.of("diag.animation.progress", "value", text), this.at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "progress"));
      return Progress.USUAL;
   }
}
