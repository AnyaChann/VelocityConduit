package com.bachcter.velocityconduit.util;

import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.types.CommandParameter;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;

/**
 * Null-safe readers and validators for command definitions. Nothing here throws on bad user input and nothing logs:
 * every problem is added to the {@link Problems} collector instead.
 */
public final class CommandValidator {
   private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]+");
   private static final Pattern PARAMETER_NAME = Pattern.compile("[A-Za-z0-9_]+");
   /** The name of a command another plugin may have, or a part of it. */
   private static final Pattern PATTERN = Pattern.compile("[^\\s/\\[\\]]{1,100}");
   private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]");

   private CommandValidator() {
   }

   /** Command names the plugin keeps for its own root command ({@code /velocityconduit} and its alias {@code /vc}). */
   public static final Set<String> RESERVED_COMMAND_NAMES = Set.of("velocityconduit", "vc");

   /** true when {@code name} (any letter case, with or without a leading slash) is one of {@link #RESERVED_COMMAND_NAMES}. */
   public static boolean isReservedCommandName(String name) {
      if (name == null) {
         return false;
      }

      String normalized = name.trim().toLowerCase(Locale.ROOT);
      return RESERVED_COMMAND_NAMES.contains(normalized.startsWith("/") ? normalized.substring(1) : normalized);
   }

   public static boolean isValidName(String name) {
      return name != null && NAME.matcher(name).matches();
   }

   /** true/yes/on and false/no/off (as a boolean or a string); null for anything else. */
   public static Boolean toBoolean(Object value) {
      if (value instanceof Boolean bool) {
         return bool;
      }

      if (value instanceof String text) {
         String normalised = text.trim().toLowerCase(Locale.ROOT);
         if (normalised.equals("true") || normalised.equals("yes") || normalised.equals("on")) {
            return Boolean.TRUE;
         }

         if (normalised.equals("false") || normalised.equals("no") || normalised.equals("off")) {
            return Boolean.FALSE;
         }
      }

      return null;
   }

   /** A required text field. With allowList, a YAML list is accepted and joined with new lines. */
   public static String text(Section section, String key, boolean allowList, String where, Problems problems) {
      Object raw = section.get(key);
      if (raw == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.missingRequiredField", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_MISSING, key));
         return null;
      }

      String value;
      if (raw instanceof List<?> list) {
         if (!allowList) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldTextList", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_LIST, key));
            return null;
         }

         value = list.stream().map(String::valueOf).collect(Collectors.joining("\n"));
      } else {
         if (raw instanceof Section || raw instanceof Map) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldText", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_TEXT, key));
            return null;
         }

         value = String.valueOf(raw);
      }

      if (value.isBlank()) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldEmpty", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_EMPTY, key));
         return null;
      }

      return value;
   }

   /** An optional text field: null if missing, blank or not text. */
   public static String optionalText(Section section, String key, String where, Problems problems) {
      Object raw = section.get(key);
      if (raw == null) {
         return null;
      }

      if (raw instanceof Section || raw instanceof Map || raw instanceof List) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldTextIgnored", "key", key), Diagnostic.command(Diagnostic.Codes.FIELD_NOT_TEXT, key));
         return null;
      }

      String value = String.valueOf(raw).trim();
      return value.isEmpty() ? null : value;
   }

   /** Missing (or empty) means enabled. Returns null, with an error reported, if the value is not a boolean. */
   public static Boolean enabled(Section section, String where, Problems problems) {
      Object raw = section.get("enabled");
      if (raw == null) {
         return Boolean.TRUE;
      }

      Boolean parsed = toBoolean(raw);
      if (parsed == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.fieldEnabledTrueFalseGot", "raw", raw), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, "enabled"));
      }

      return parsed;
   }

   public static List<String> aliases(Section section, String name, String where, Problems problems) {
      return aliases(section, name, where, problems, false);
   }

   /** @param patterns M43c: whether names of other plugins are meant, which may hold a ':' and a '*': {@code bukkit:*}, {@code ?} */
   public static List<String> aliases(Section section, String name, String where, Problems problems, boolean patterns) {
      Object raw = section.get("aliases");
      if (raw == null) {
         return List.of();
      }

      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      Set<String> result = new LinkedHashSet<>();

      for (Object item : items) {
         if (item == null) {
            continue;
         }

         String alias = String.valueOf(item).trim().toLowerCase(Locale.ROOT);
         if (alias.startsWith("/")) {
            alias = alias.substring(1);
         }

         if (alias.isEmpty() || alias.equalsIgnoreCase(name)) {
            continue;
         }

         if (!isValidName(alias) && !(patterns && PATTERN.matcher(alias).matches())) {
            problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.invalidAliasIgnoredUseLetters", "item", item), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_ALIAS, "aliases"));
            continue;
         }

         result.add(alias);
      }

      return List.copyOf(result);
   }

   /** M38d: how long a player waits between two runs, in milliseconds; 0 when absent. A value that cannot be read is an error. */
   public static long cooldown(Section section, String where, Problems problems) {
      return duration(section, "cooldown", where, problems);
   }

   /** M43c: {@code once} and {@code max_times}: how often one player may use a command in all; 0 for no end. */
   public static int maxTimes(Section section, String where, Problems problems) {
      Object rawOnce = section.get("once");
      Object rawMax = section.get("max_times");
      Boolean once = rawOnce == null ? Boolean.FALSE : toBoolean(rawOnce);
      if (once == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.fieldOnceTrueFalseGot", "rawOnce", rawOnce), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, "once"));
         return 0;
      }

      if (rawMax == null) {
         return once ? 1 : 0;
      }

      if (once) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.onceMaxTimesCannotCombined"), Diagnostic.command(Diagnostic.Codes.TRIGGER_ONCE_AND_MAX_TIMES, "max_times"));
         return 0;
      }

      String text = String.valueOf(rawMax).trim();
      int most = com.bachcter.velocityconduit.triggers.TriggerFactory.MAX_TIMES_LIMIT;
      if (!text.matches("\\d{1,9}") || Integer.parseInt(text) < 1 || Integer.parseInt(text) > most) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerFactory.fieldMaxTimesWholeNumber", "maxTimesLimit", most, "rawMax", rawMax), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_VALUE, "max_times"));
         return 0;
      }

      return Integer.parseInt(text);
   }

   /** A length of time such as {@code 30s}, in milliseconds; 0 when absent. One that cannot be read is an error. */
   public static long duration(Section section, String field, String where, Problems problems) {
      Object raw = section.get(field);
      if (raw == null || raw instanceof String blank && blank.isBlank()) {
         return 0L;
      }

      java.time.Duration duration = DurationParser.parse(String.valueOf(raw));
      if (duration == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of(field.equals("cooldown") ? "diag.triggerFactory.invalidCooldownWriteNumberUnit" : "diag.commandValidator.durationUnreadable", "field", field, "raw", raw, "examples", DurationParser.EXAMPLES), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_DURATION, field));
         return 0L;
      }

      if (duration.isZero() || duration.toMillis() > DurationParser.MAX_COOLDOWN_MILLIS) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of(field.equals("cooldown") ? "diag.triggerFactory.cooldownAboveAtMostD" : "diag.commandValidator.durationOutside", "field", field, "raw", raw), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_DURATION, field));
         return 0L;
      }

      return duration.toMillis();
   }

   /**
    * M43b: what a command or trigger says happens when it starts again before it is over.
    *
    * @param invalid goes with the problem, for the editors
    * @return never null; {@link OneAtATime.Mode#TOGETHER} when it says nothing, and after an error
    */
   public static OneAtATime.Mode whileRunning(Section section, String where, Problems problems, Diagnostic invalid) {
      Object raw = section.get(OneAtATime.FIELD);
      if (raw == null || raw instanceof String blank && blank.isBlank()) {
         return OneAtATime.Mode.TOGETHER;
      }

      OneAtATime.Mode mode = OneAtATime.Mode.of(String.valueOf(raw).trim());
      if (mode == null) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.whileRunning", "raw", raw,
            "hint", com.bachcter.velocityconduit.i18n.Hint.of(String.valueOf(raw), OneAtATime.Mode.ids(), "diag.hint.label.values")), invalid);
         return OneAtATime.Mode.TOGETHER;
      }

      return mode;
   }

   public static String sound(Section section, String where, Problems problems) {
      String sound = optionalText(section, "sound", where, problems);
      if (sound == null) {
         return null;
      }

      try {
         Key.key(sound.toLowerCase(Locale.ROOT));
      } catch (InvalidKeyException e) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.invalidSoundIgnored", "sound", sound), Diagnostic.command(Diagnostic.Codes.FIELD_INVALID_SOUND, "sound"));
         return null;
      }

      if (sound.indexOf('_') >= 0 && sound.indexOf('.') < 0 && sound.indexOf(':') < 0 && sound.indexOf('/') < 0) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.soundLooksLikeBukkitEnum", "sound", sound), Diagnostic.command(Diagnostic.Codes.FIELD_SUSPECT_SOUND, "sound"));
      }

      return sound;
   }

   /** The {@code command} of a definition. A subcommand that takes nothing need not say it (M43c): its name stands above it already. */
   public static String commandText(String name, Section section, String where, Problems problems) {
      return !section.contains("command") && where.contains(" > subcommand ") ? "/" + name : text(section, "command", false, where, problems);
   }

   /** M43c: the word a line begins with, in small letters and without the '/'; {@code otherwise} when it has none. */
   public static String firstWord(String command, String otherwise) {
      String word = BRACKETS.matcher(command).replaceAll(" ").trim().replaceFirst("^/+", "").split("\\s+")[0];
      return word.isEmpty() ? otherwise : word.toLowerCase(Locale.ROOT);
   }

   /**
    * Parses the 'command' text, e.g. "/alert [message:greedy_string]". Only the [name:type] parts matter; the command
    * itself is registered under its key in the config. Returns null (with errors reported) if the parameters are invalid.
    */
   public static List<CommandParameter> parseCommandLine(String name, String command, String where, Problems problems) {
      int errorsBefore = problems.errors();
      String literals = BRACKETS.matcher(command).replaceAll(" ").trim();
      if (literals.startsWith("/")) {
         literals = literals.substring(1);
      }

      String[] words = literals.isEmpty() ? new String[0] : literals.split("\\s+");
      if (isWholeLine(words, name, where)) {
         words = new String[] {name};
      }

      if (words.length == 0 || !words[0].equalsIgnoreCase(name)) {
         problems.warn(
            where,
            com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.commandTextStartsButCommand", "words", (words.length == 0 ? "" : words[0]), "name", name),
            Diagnostic.command(Diagnostic.Codes.COMMAND_NAME_MISMATCH, "command")
         );
      }

      if (words.length > 1) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.extraWordsAfterCommandName", "words", String.join(" ", Arrays.copyOfRange(words, 1, words.length))), Diagnostic.command(Diagnostic.Codes.COMMAND_EXTRA_WORDS, "command"));
      }

      return problems.errors() > errorsBefore ? null : parseArguments(command, "command", where, problems);
   }

   /** M43c: a subcommand may be written with the words before it, as a player types it: {@code /island home set}. */
   private static boolean isWholeLine(String[] words, String name, String where) {
      String[] place = where.split(" > ");
      int levels = 0;
      while (levels < place.length && place[place.length - 1 - levels].startsWith("subcommand ")) {
         levels++;
      }

      if (levels == 0 || words.length != levels + 1 || levels >= place.length) {
         return false;
      }

      for (int i = 0; i < words.length; i++) {
         String expected = place[place.length - words.length + i];
         if (!words[i].equalsIgnoreCase(i == levels ? name : i == 0 ? expected : expected.substring("subcommand ".length()))) {
            return false;
         }
      }

      return true;
   }

   /**
    * M43c: the {@code [name:type]} parts of a line.
    *
    * @param field the field they stand in
    * @return null, with errors reported, when one of them is not right
    */
   public static List<CommandParameter> parseArguments(String command, String field, String where, Problems problems) {
      int errorsBefore = problems.errors();
      long opening = command.chars().filter(character -> character == '[').count();
      long closing = command.chars().filter(character -> character == ']').count();
      if (opening != closing) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.unbalancedCommandText", "command", command), Diagnostic.command(Diagnostic.Codes.COMMAND_UNBALANCED_BRACKETS, field));
         return null;
      }

      List<CommandParameter> parameters = new ArrayList<>();
      Matcher matcher = BRACKETS.matcher(command);

      while (matcher.find()) {
         String specification = matcher.group();
         CommandParameter.Read read = specification.indexOf('[', 1) >= 0 ? new CommandParameter.Read(null, null) : CommandParameter.read(specification);
         CommandParameter parameter = read.parameter();
         if (read.wrong() != null) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.argument.wrong", "specification", specification, "reason", read.wrong()), Diagnostic.command(Diagnostic.Codes.COMMAND_INVALID_PARAMETER, field));
         } else if (parameter == null) {
            problems.error(
               where,
               com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.invalidParameterExpectedNameType", "specification", specification, "types", String.join(", ", CommandParameter.TYPES)),
               Diagnostic.command(Diagnostic.Codes.COMMAND_INVALID_PARAMETER, field)
            );
         } else if (!PARAMETER_NAME.matcher(parameter.name).matches()) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.invalidParameterNameUseLetters", "parameter", parameter.name), Diagnostic.command(Diagnostic.Codes.COMMAND_INVALID_PARAMETER_NAME, field));
         } else {
            parameters.add(parameter);
         }
      }

      Set<String> seen = new LinkedHashSet<>();

      for (int index = 0; index < parameters.size(); index++) {
         CommandParameter parameter = parameters.get(index);
         boolean last = index == parameters.size() - 1;
         if (!seen.add(parameter.name.toLowerCase(Locale.ROOT))) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.duplicateParameterName", "parameter", parameter.name), Diagnostic.command(Diagnostic.Codes.COMMAND_DUPLICATE_PARAMETER, field));
         }

         if (parameter.baseType().equalsIgnoreCase("greedy_string") && !last) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.parameterGreedyStringLastParameter", "parameter", parameter.name), Diagnostic.command(Diagnostic.Codes.COMMAND_PARAMETER_ORDER, field));
         }

         // M43c: several may be left out, the last ones; before, only the very last
         if (parameter.isOptional() && !last && !parameters.get(index + 1).isOptional()) {
            problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.optionalParameterLastParameter", "parameter", parameter.name), Diagnostic.command(Diagnostic.Codes.COMMAND_PARAMETER_ORDER, field));
         }
      }

      return problems.errors() > errorsBefore ? null : parameters;
   }

   /**
    * For a trigger that runs for the proxy and has no player: reports as an error every built-in placeholder that needs a
    * player (%player_name%, %server_name%, ...), because nothing could fill it and it would show up as written.
    */
   public static void rejectPlayerPlaceholders(String text, String field, String where, Problems problems) {
      Set<String> reported = new LinkedHashSet<>();
      for (com.bachcter.velocityconduit.registry.PlaceholderRegistry.Reference reference : com.bachcter.velocityconduit.registry.PlaceholderRegistry.references(text)) {
         String placeholder = reference.name();
         if (Usefuls.placeholders().needsPlayer(placeholder) && reported.add(placeholder)) {
            problems.error(
               where,
               com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.placeholderNeedsPlayerTriggerRuns", "placeholder", placeholder, "field", field),
               Diagnostic.field(Diagnostic.Codes.PLACEHOLDER_REQUIRES_PLAYER, field)
            );
         }
      }
   }

   /** Trigger values a player can put spaces in: what they typed after a command, a failed line built from it. */
   private static final Set<String> PLAYER_TEXT_VALUES = Set.of("command_args", "failed_command");
   /** Client-sent placeholders that may hold spaces (the locale cannot). */
   private static final Set<String> SPACED_CLIENT_PLACEHOLDERS = Set.of("var", "proxy_client_brand", "proxy_virtual_host", "proxy_mods");

   /**
    * M27c: warns about a value from a player that may hold a space in a line the proxy console runs. At run time such a
    * value is refused (the command does not run), because it would add arguments to the console's command. The one
    * place a player's free text is accepted is a greedy_string parameter (or %command_args%) at the very end.
    */
   public static void warnConsoleValues(String text, List<CommandParameter> parameters, String field, String where, Problems problems) {
      if (text == null || text.indexOf('%') < 0) {
         return;
      }
      Set<String> reported = new LinkedHashSet<>();
      String trimmed = text.stripTrailing();
      for (CommandParameter parameter : parameters) {
         if (parameter == null || parameter.name == null) {
            continue;
         }
         String token = "%" + parameter.name + "%";
         int at = trimmed.indexOf(token);
         if (at < 0) {
            continue;
         }
         String type = parameter.type == null ? "" : parameter.type.replace("?", "").trim().toLowerCase(java.util.Locale.ROOT);
         boolean ends = trimmed.endsWith(token) && trimmed.indexOf(token) == trimmed.length() - token.length();
         boolean spaced;
         if (PLAYER_TEXT_VALUES.contains(parameter.name)) {
            spaced = !(parameter.name.equals("command_args") && ends);
         } else if (com.bachcter.velocityconduit.actions.ActionSlotRegistry.isTriggerValue(parameter.name)) {
            spaced = false;
         } else {
            spaced = type.equals("string") || (type.equals("greedy_string") && !ends);
         }
         if (spaced && reported.add(parameter.name)) {
            problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.consoleValueMaySpace", "placeholder", token, "field", field),
               Diagnostic.field(Diagnostic.Codes.PLACEHOLDER_CONSOLE_SPACE, field));
         }
      }
      for (com.bachcter.velocityconduit.registry.PlaceholderRegistry.Reference reference : com.bachcter.velocityconduit.registry.PlaceholderRegistry.references(text)) {
         if (SPACED_CLIENT_PLACEHOLDERS.contains(reference.name()) && reported.add(reference.name())) {
            String token = "%" + reference.name() + (reference.argument() == null ? "" : ":" + reference.argument()) + "%";
            problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.consoleValueMaySpace", "placeholder", token, "field", field),
               Diagnostic.field(Diagnostic.Codes.PLACEHOLDER_CONSOLE_SPACE, field));
         }
      }
   }

   /** Warns about %something% in a text that is neither a parameter of the command nor a built-in placeholder. */
   public static void warnUnknownPlaceholders(String text, List<CommandParameter> parameters, String field, String where, Problems problems) {
      Set<String> known = parameters.stream().map(parameter -> parameter.name).collect(Collectors.toSet());
      Set<String> reported = new LinkedHashSet<>();
      for (com.bachcter.velocityconduit.registry.PlaceholderRegistry.Reference reference : com.bachcter.velocityconduit.registry.PlaceholderRegistry.references(text)) {
         String placeholder = reference.name();
         com.bachcter.velocityconduit.registry.PlaceholderRegistry.Entry entry = Usefuls.placeholders().find(placeholder);
         if (reference.argument() != null) {
            continue;
         }

         if (entry == null) {
            if (!known.contains(placeholder) && reported.add(placeholder)) {
               problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.unknownPlaceholderParameterBuiltPlaceholder", "placeholder", placeholder, "field", field), Diagnostic.field(Diagnostic.Codes.PLACEHOLDER_UNKNOWN, field));
            }
         } else if (entry.parameterised() && !known.contains(placeholder) && reported.add(placeholder)) {
            problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.commandValidator.placeholderNeedsArgument", "placeholder", placeholder, "field", field), Diagnostic.field(Diagnostic.Codes.PLACEHOLDER_UNKNOWN, field));
         }
      }
   }

}
