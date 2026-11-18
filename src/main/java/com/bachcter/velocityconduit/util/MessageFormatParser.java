package com.bachcter.velocityconduit.util;

import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.minimessage.MiniMessage;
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
      "(?i)(?<!\\\\)<\\s*/?\\s*(?:"
         + "color|colour|c|gradient|transition|rainbow|shadow|bold|b|italic|i|underlined|underline|u|"
         + "strikethrough|st|obfuscated|obf|reset|newline|br|font|keybind|lang|translate|tr|insertion|"
         + "click|hover|selector|score|nbt|red|dark_red|gold|yellow|green|dark_green|blue|dark_blue|"
         + "aqua|dark_aqua|light_purple|dark_purple|white|gray|grey|dark_gray|dark_grey|black"
         + ")(?=\\s|:|=|>)[^>]*>"
   );
   private static final Pattern MINI_HEX_COLOR = Pattern.compile("(?i)(?<!\\\\)<#[0-9a-f]{6}>");
   private static final Pattern AMPERSAND_LEGACY_CODE = Pattern.compile("(?i)&[0-9a-fk-or]");
   private static final Pattern SECTION_LEGACY_CODE = Pattern.compile("(?i)§[0-9a-fk-or]");

   private MessageFormatParser() {
   }

   /** Detects one template without rendering or executing anything. */
   public static Detection detect(String source) {
      String input = source == null ? "" : source;
      ProtectedText protectedText = protectEscapes(input);
      boolean miniCandidate = MINI_MESSAGE_TAG.matcher(protectedText.value()).find()
         || MINI_HEX_COLOR.matcher(protectedText.value()).find();
      boolean legacyCandidate = LEGACY_CODE.matcher(protectedText.value()).find();

      boolean validMini = false;
      if (miniCandidate) {
         try {
            MiniMessage.miniMessage().deserialize(protectedText.value());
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

   /** Converts a template to a Component; mixed syntax is rejected with an actionable diagnostic. */
   public static Component deserialize(String source) {
      String input = source == null ? "" : source;
      ProtectedText protectedText = protectEscapes(input);
      Detection detection = detect(input);
      if (detection.format() == Format.MIXED) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(detection.text());
      }

      Component component;
      switch (detection.format()) {
         case MINIMESSAGE -> component = MiniMessage.miniMessage().deserialize(protectedText.value());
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

   private static ProtectedText protectEscapes(String text) {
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
