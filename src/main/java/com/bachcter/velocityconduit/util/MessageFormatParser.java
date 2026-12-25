package com.bachcter.velocityconduit.util;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import net.kyori.adventure.pointer.Pointered;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Per-template message-format detection shared by runtime actions and Weditor diagnostics.
 *
 * <p>Recognized MiniMessage syntax wins only when a known standard tag is present and the MiniMessage parser
 * accepts the complete template. Otherwise valid legacy ampersand/section-sign codes select Legacy; plain text
 * stays literal. Mixed valid MiniMessage and Legacy syntax is deliberately rejected instead of guessing.
 *
 * <p>Prefix a formatting marker with a backslash to display it literally: `\\&a`, `\\§a`, or `\\<gold>`.
 * Escaped markers are protected before parsing, so neither a template nor a placeholder can activate markup by accident.
 */
public final class MessageFormatParser {
   public enum Format {
      LEGACY,
      RAW,
      MINIMESSAGE,
      MIXED
   }

   public record Detection(Format format, com.bachcter.velocityconduit.i18n.Text text) {
      /** The problem in English; null when the format is valid. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }

      public boolean valid() {
         return this.format != Format.MIXED;
      }
   }

   private static final Pattern LEGACY_CODE =
      Pattern.compile("(?i)(?<!\\\\)[&§][0-9a-fk-or]");
   private static final Pattern MINI_MESSAGE_TAG = Pattern.compile(
      "(?i)(?<!\\\\)<\\s*/?\\s*(?:!(?:bold|b|italic|i|em|underlined|u|strikethrough|st|obfuscated|obf)|"
         + "color|colour|c|gradient|transition|rainbow|shadow|bold|b|italic|i|em|underlined|underline|u|"
         + "strikethrough|st|obfuscated|obf|reset|newline|br|font|keybind|lang|translate|tr|insertion|"
         + "click|hover|selector|score|nbt|red|dark_red|gold|yellow|green|dark_green|blue|dark_blue|"
         + "aqua|dark_aqua|light_purple|dark_purple|white|gray|grey|dark_gray|dark_grey|black"
         + ")(?=\\s|:|=|>)[^>]*>"
   );
   private static final Pattern MINI_HEX_COLOR = Pattern.compile("(?i)(?<!\\\\)<#[0-9a-f]{6}>");
   /**
    * M40c: a tag whose value is not text but an address, a command or something to put in the chat. {@code &b} in
    * {@code <click:open_url:'https://example.com/?a=1&b=2'>} is part of the address, not a colour.
    */
   private static final Pattern VALUE_TAG = Pattern.compile("(?i)(?<!\\\\)<(?:click|insertion):(?:[^<>'\"]++|'(?:[^'\\\\]++|\\\\.)*+'|\"(?:[^\"\\\\]++|\\\\.)*+\"|['\"])*+>");

   /** M40c: the tags that give every letter a component of its own, so that a placeholder's name is no longer found in it. */
   private static final Pattern SPREADING_TAG = Pattern.compile("(?i)(?<!\\\\)<(?:gradient|rainbow|transition)(?=[:>])");

   private static final Pattern AMPERSAND_LEGACY_CODE = Pattern.compile("(?i)&[0-9a-fk-or]");
   private static final Pattern SECTION_LEGACY_CODE = Pattern.compile("(?i)§[0-9a-fk-or]");

   /** A tag name as MiniMessage reads one: {@code <name>} or {@code <name:argument>}. */
   private static final Pattern TAG_NAME = Pattern.compile("(?<!\\\\)<([a-z0-9_-]+)(?=[:>])");

   /**
    * M33d: tags another plugin resolves for the player who receives the text (MiniPlaceholders), or null. Set by that
    * integration while it is active; read for every message that has a player.
    */
   private static volatile java.util.function.Supplier<TagResolver> extraTags = () -> null;

   private MessageFormatParser() {
   }

   /** M33d: where the other plugin's tags come from; null puts back none. */
   public static void extraTags(java.util.function.Supplier<TagResolver> supplier) {
      extraTags = supplier == null ? () -> null : supplier;
   }

   /** Detects one template without rendering or executing anything. */
   public static Detection detect(String source) {
      return detect(source, null);
   }

   /** As {@link #detect(String)}, also counting a tag the given resolver knows as MiniMessage. */
   private static Detection detect(String source, TagResolver extra) {
      String input = source == null ? "" : source;
      ProtectedText protectedText = protectEscapes(input);
      boolean legacyCandidate = LEGACY_CODE.matcher(VALUE_TAG.matcher(protectedText.value()).replaceAll("")).find();
      // another plugin's tag makes a text MiniMessage only when it has no legacy codes: a legacy text that happens to
      // hold <something> stays what it was
      boolean miniCandidate = MINI_MESSAGE_TAG.matcher(protectedText.value()).find()
         || MINI_HEX_COLOR.matcher(protectedText.value()).find()
         || extra != null && !legacyCandidate && knowsATag(protectedText.value(), extra);

      boolean validMini = false;
      if (miniCandidate) {
         try {
            if (extra == null) {
               MiniMessage.miniMessage().deserialize(protectedText.value());
            } else {
               MiniMessage.miniMessage().deserialize(protectedText.value(), extra);
            }
            validMini = true;
         } catch (RuntimeException ignored) {
            // Invalid tags remain literal text. A separate valid legacy code may still select Legacy.
         }
      }

      if (validMini && legacyCandidate) {
         return new Detection(Format.MIXED,
            com.bachcter.velocityconduit.i18n.Text.of("diag.messageFormat.mixed"));
      }
      if (validMini) return new Detection(Format.MINIMESSAGE, null);
      if (legacyCandidate) return new Detection(Format.LEGACY, null);
      return new Detection(Format.RAW, null);
   }

   private static boolean knowsATag(String text, TagResolver extra) {
      java.util.regex.Matcher tag = TAG_NAME.matcher(text);
      while (tag.find()) {
         try {
            if (extra.has(tag.group(1))) {
               return true;
            }
         } catch (RuntimeException e) {
            return false;
         }
      }

      return false;
   }

   /** Converts a template to a Component; mixed syntax is rejected with an actionable diagnostic. */
   public static Component deserialize(String source) {
      return deserialize(source, null, null, Map.of());
   }

   /** M40c: whether the text has a gradient or the like, whose placeholders need {@link #deserialize(String, Pointered, Map)}. */
   public static boolean spreadsLetters(String source) {
      return source != null && SPREADING_TAG.matcher(source).find();
   }

   /**
    * As {@link #deserialize(String)}, for a text the given player receives: M33d, another plugin's tags (MiniPlaceholders)
    * are resolved too, for that player, in a MiniMessage text (a text whose only tags are theirs counts as one).
    * Placeholder values are still inserted afterwards, as literal text, so a value can never become a tag.
    */
   public static Component deserialize(String source, Pointered receiver) {
      return deserialize(source, receiver, Map.of());
   }

   /**
    * As {@link #deserialize(String, Pointered)}. {@code values} (the token as it is written, such as {@code
    * %player_name%}, and what stands for it) are used where the letters of a text get colours of their own: there a value
    * has to be in the text before it is coloured. It goes in as literal text here too. Everywhere else the tokens stay,
    * for the caller to fill in.
    */
   public static Component deserialize(String source, Pointered receiver, Map<String, String> values) {
      TagResolver extra = receiver == null ? null : extraTags.get();
      if (extra == null) {
         return deserialize(source, null, null, values);
      }

      try {
         return deserialize(source, receiver, extra, values);
      } catch (com.bachcter.velocityconduit.i18n.Text.Refusal refusal) {
         throw refusal;
      } catch (RuntimeException e) {
         // the other plugin's tag failed: the text as if it were not there, never a failed message
         return deserialize(source, null, null, values);
      }
   }

   private static Component deserialize(String source, Pointered receiver, TagResolver extra, Map<String, String> values) {
      String input = source == null ? "" : source;
      ProtectedText protectedText = protectEscapes(input);
      Detection detection = detect(input, extra);
      if (detection.format() == Format.MIXED) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(detection.text());
      }

      Component component;
      switch (detection.format()) {
         case MINIMESSAGE -> {
            Spread spread = spreadsLetters(protectedText.value()) ? spread(protectedText, values) : new Spread(protectedText.value(), TagResolver.empty());
            component = extra == null
               ? MiniMessage.miniMessage().deserialize(spread.text(), spread.tags())
               : MiniMessage.miniMessage().deserialize(spread.text(), receiver, extra, spread.tags());
         }
         case LEGACY -> {
            String legacyText = protectedText.value();
            boolean hasAmpersand = AMPERSAND_LEGACY_CODE.matcher(legacyText).find();
            boolean hasSection = SECTION_LEGACY_CODE.matcher(legacyText).find();
            if (hasAmpersand && hasSection) {
               // Both marker spellings are the same Legacy format, not a format conflict.
               legacyText = legacyText.replaceAll("(?i)§(?=[0-9a-fk-or])", "&");
               component = LegacyComponentSerializer.legacyAmpersand().deserialize(legacyText);
            } else if (hasSection) {
               component = LegacyComponentSerializer.legacySection().deserialize(legacyText);
            } else {
               component = LegacyComponentSerializer.legacyAmpersand().deserialize(legacyText);
            }
         }
         case RAW -> component = Component.text(protectedText.value());
         default -> throw new IllegalStateException("unexpected detected format: " + detection.format());
      }
      return unprotect(component, protectedText);
   }

   private record Spread(String text, TagResolver tags) {
   }

   /**
    * M40c: the values and the escaped signs as tags that put a literal text in, so that a gradient runs over them. Where a
    * value stands inside another tag without quotes, or in an address, it stays a token.
    */
   private static Spread spread(ProtectedText source, Map<String, String> values) {
      Map<String, String> all = new java.util.LinkedHashMap<>(values);
      source.escapes().forEach(escape -> all.put(escape.token(), escape.literal()));
      StringBuilder tokens = new StringBuilder();
      all.keySet().stream().filter(token -> !token.isEmpty()).sorted((a, b) -> b.length() - a.length())
         .forEach(token -> tokens.append(tokens.isEmpty() ? "" : "|").append(Pattern.quote(token)));
      // a quoted value of a tag is read as a text of its own (hover), so only what stands bare in a tag is left alone
      java.util.regex.Matcher parts = Pattern.compile(VALUE_TAG.pattern() + "|(?<quoted><hover(?::(?:'(?:[^'\\\\]++|\\\\.)*+'|\"(?:[^\"\\\\]++|\\\\.)*+\"|[a-z_]++))++>)|<[/a-z#!][^<>]*+>|(?<token>" + tokens + ")").matcher(source.value());
      java.util.regex.Matcher inside = Pattern.compile(tokens.toString()).matcher("");
      TagResolver.Builder tags = TagResolver.builder();
      Map<String, String> names = new java.util.HashMap<>();
      java.util.function.Function<String, String> tag = token -> names.computeIfAbsent(token, one -> {
         String name = "vc_value_" + names.size();
         tags.resolver(TagResolver.resolver(name, Tag.selfClosingInserting(Component.text(all.get(one)))));
         return "<" + name + ">";
      });
      String text = parts.replaceAll(part -> java.util.regex.Matcher.quoteReplacement(parts.group("token") != null ? tag.apply(part.group())
         : parts.group("quoted") != null ? inside.reset(part.group()).replaceAll(one -> java.util.regex.Matcher.quoteReplacement(tag.apply(one.group()))) : part.group()));
      return new Spread(text, tags.build());
   }

   private static ProtectedText protectEscapes(String source) {
      // in the value of such a tag nothing needs an escape, and one that is there anyway must not reach the address
      String text = VALUE_TAG.matcher(source).replaceAll(tag -> java.util.regex.Matcher.quoteReplacement(
         tag.group().replace("\\&", "&").replace("\\§", "§").replace("\\<", "<")));
      String amp = token(text, "AMP");
      String section = token(text + amp, "SECTION");
      String less = token(text + amp + section, "LESS");
      String protectedValue = text
         .replace("\\&", amp)
         .replace("\\§", section)
         .replace("\\<", less);
      return new ProtectedText(protectedValue, List.of(
         new Escape(amp, "&"), new Escape(section, "§"), new Escape(less, "<")
      ));
   }

   private static String token(String source, String suffix) {
      String token;
      do {
         token = "\uE000VC_ESC_" + java.util.UUID.randomUUID() + "_" + suffix + "\uE001";
      } while (source.contains(token));
      return token;
   }

   private static Component unprotect(Component component, ProtectedText protectedText) {
      Component result = component;
      for (Escape escape : protectedText.escapes()) {
         result = result.replaceText(TextReplacementConfig.builder()
            .matchLiteral(escape.token())
            .replacement(Component.text(escape.literal()))
            .build());
      }
      return result;
   }

   private record Escape(String token, String literal) {
   }

   private record ProtectedText(String value, List<Escape> escapes) {
   }
}
