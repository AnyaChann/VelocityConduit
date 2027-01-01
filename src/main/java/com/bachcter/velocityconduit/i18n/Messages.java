package com.bachcter.velocityconduit.i18n;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * The one way the plugin's own chat and console text is looked up: a message key plus named parameters, resolved in the
 * language of the person who will read it. Code never holds the display text, so a language added as a file in
 * {@code lang/} reaches every chat and console message without code changes.
 *
 * <p>Language choice: a player sees their Minecraft client language when {@code language.follow-client} is on and that
 * language is available, otherwise {@code language.default}; the console (and any other non-player source) always
 * sees {@code language.default}. Anything not translated falls back to English. Parameters are inserted as plain text.
 */
public final class Messages {
   /** {@code language.default} and {@code language.follow-client} from config.yaml. */
   public record Settings(String defaultLanguage, boolean followClient) {
      public static final Settings DEFAULTS = new Settings(LanguageCatalog.DEFAULT_LANGUAGE, true);
   }

   private static volatile Supplier<LanguageCatalog> catalog = LanguageCatalog::bundled;
   private static volatile Supplier<Settings> settings = () -> Settings.DEFAULTS;

   private Messages() {
   }

   /** Called once by the plugin; regression harnesses keep the bundled catalog and English defaults. */
   public static void install(Supplier<LanguageCatalog> catalogSource, Supplier<Settings> settingsSource) {
      catalog = catalogSource == null ? LanguageCatalog::bundled : catalogSource;
      settings = settingsSource == null ? () -> Settings.DEFAULTS : settingsSource;
   }

   /**
    * Applies {@code language.default} from {@code <dataDirectory>/config.yaml} before the real configuration is loaded, so
    * the first startup lines (banner, "Configuration:", file names) already appear in the server's language. Never
    * throws; anything unreadable leaves English. {@link #install} replaces this once the configuration is loaded.
    */
   public static void preload(java.nio.file.Path dataDirectory) {
      try {
         java.nio.file.Path config = dataDirectory == null ? null : dataDirectory.resolve("config.yaml");
         if (config == null || !java.nio.file.Files.isRegularFile(config) || java.nio.file.Files.size(config) > 1024 * 1024) {
            return;
         }

         dev.dejvokep.boostedyaml.YamlDocument document = com.bachcter.velocityconduit.editor.DraftDocuments.load(java.nio.file.Files.readAllBytes(config));
         LanguageCatalog languages = LanguageCatalog.load(dataDirectory.resolve(LanguageCatalog.FOLDER), new com.bachcter.velocityconduit.util.Problems());
         Object raw = document.get("language.default");
         String code = raw == null ? LanguageCatalog.DEFAULT_LANGUAGE : String.valueOf(raw).trim().toLowerCase(Locale.ROOT).replace('_', '-');
         Settings loaded = new Settings(languages.language(code).isPresent() ? code : LanguageCatalog.DEFAULT_LANGUAGE, true);
         install(() -> languages, () -> loaded);
      } catch (Exception | LinkageError ignored) {
         // English stays.
      }
   }

   /** The language code {@code source} reads. */
   public static String language(CommandSource source) {
      LanguageCatalog languages = catalog.get();
      Settings current = settings.get();
      String fallback = languages.resolve(current.defaultLanguage());
      if (current.followClient() && source instanceof Player player) {
         Locale locale = player.getEffectiveLocale();
         if (locale != null) {
            String requested = locale.toLanguageTag();
            String resolved = languages.resolve(requested);
            // resolve() answers English for an unknown language; then the server default is the better guess.
            boolean english = requested.toLowerCase(Locale.ROOT).startsWith(LanguageCatalog.DEFAULT_LANGUAGE);
            return resolved.equals(LanguageCatalog.DEFAULT_LANGUAGE) && !english ? fallback : resolved;
         }
      }

      return fallback;
   }

   /** The message {@code key} for {@code source}, with {@code params} given as name, value, name, value... */
   public static String tr(CommandSource source, String key, Object... params) {
      return format(language(source), key, params);
   }

   /** The message {@code key} for {@code source} when a language has one, else null: for words that only some ids have. */
   public static String find(CommandSource source, String key) {
      return catalog.get().message(language(source), key).orElse(null);
   }

   /** The message {@code key} in the server's default language (logs and other text with no single reader). */
   public static String server(String key, Object... params) {
      return format(serverLanguage(), key, params);
   }

   /** The server's default language code (logs, console, text with no single reader). */
   public static String serverLanguage() {
      return catalog.get().resolve(settings.get().defaultLanguage());
   }

   /** A core message in the server's default language: a log line, a console report. */
   public static String server(Text text) {
      return text == null ? "" : text.render(serverLanguage());
   }

   /** A problem as one text, "where: message", so a list of problems can be shown in any reader's language. */
   public static Text text(com.bachcter.velocityconduit.util.Problems.Entry entry) {
      Text message = entry.text() == null ? Text.raw(entry.message()) : entry.text();
      return entry.where() == null || entry.where().isEmpty() ? message : Text.of("preview.whereMessage", "where", entry.where(), "message", message);
   }

   /**
    * Registry display text (an event label, a field's help...) received in English, shown in {@code source}'s
    * language when a language file translates it; the English text itself otherwise.
    */
   public static String text(CommandSource source, String english) {
      if (english == null || english.isBlank()) {
         return english;
      }

      LanguageCatalog languages = catalog.get();
      return languages.registryKey(english).flatMap(key -> languages.message(language(source), key)).orElse(english);
   }

   /** A core message (problem, refusal) in {@code source}'s language. */
   public static String render(CommandSource source, Text text) {
      return text == null ? "" : text.render(language(source));
   }

   /** An exception's message in {@code source}'s language: its {@link Text} when it has one, its plain message otherwise. */
   public static String render(CommandSource source, Throwable error) {
      return render(source, Text.of(error));
   }

   /** A problem as "where: message" in {@code source}'s language. */
   public static String render(CommandSource source, com.bachcter.velocityconduit.util.Problems.Entry entry) {
      String message = entry.text() == null ? entry.message() : render(source, entry.text());
      return entry.where() == null || entry.where().isEmpty() ? message : entry.where() + ": " + message;
   }

   public static String format(String language, String key, Object... params) {
      String template = catalog.get().message(language, key).orElse(key);
      if (params == null || params.length == 0 || template.indexOf('{') < 0) {
         return template;
      }

      StringBuilder out = new StringBuilder(template.length() + 32);
      int index = 0;
      while (index < template.length()) {
         char c = template.charAt(index);
         int close = c == '{' ? template.indexOf('}', index + 1) : -1;
         if (close > index + 1) {
            String name = template.substring(index + 1, close);
            int colon = name.indexOf(':');
            if (colon > 0 && name.indexOf('|') > colon && name.indexOf('{') < 0) {
               // M34a: {count:one|other} picks a word by the number in {count}; a language with one form writes a plain {count}
               Object number = lookup(params, name.substring(0, colon));
               if (number != MISSING) {
                  out.append(plural(name.substring(colon + 1), number));
                  index = close + 1;
                  continue;
               }
            }

            Object value = lookup(params, name);
            if (value != MISSING) {
               out.append(value);
               index = close + 1;
               continue;
            }
         }

         out.append(c);
         index++;
      }

      return out.toString();
   }

   private static final Object MISSING = new Object();

   /** The form of {@code forms} ("one|other", or a single form) that a count of {@code number} takes: 1 is the first. */
   static String plural(String forms, Object number) {
      int bar = forms.indexOf('|');
      if (bar < 0) {
         return forms;
      }

      boolean one = false;
      try {
         one = number instanceof Number n ? n.doubleValue() == 1 : Long.parseLong(String.valueOf(number).trim()) == 1;
      } catch (NumberFormatException ignored) {
         // not a number: the plural form
      }

      return one ? forms.substring(0, bar) : forms.substring(bar + 1);
   }

   private static Object lookup(Object[] params, String name) {
      for (int i = 0; i + 1 < params.length; i += 2) {
         if (name.equals(String.valueOf(params[i]))) {
            return params[i + 1] == null ? "" : params[i + 1];
         }
      }

      return MISSING;
   }
}
