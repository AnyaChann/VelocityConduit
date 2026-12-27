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
         return this.text == null;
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
      return known(source == null ? "" : source).read().detection();
   }

   /** What a text is, and the component that shows it; null when it cannot be shown (see {@link Detection#text()}). */
   private record Read(Detection detection, Component component) {
   }

   /**
    * A text that was read: it is the same for every player, unless another plugin has a tag in it.
    *
    * @param tags the names of the tags in it, for the plugins that bring some
    */
   private record Known(Read read, boolean spreads, java.util.Set<String> tags, int weight) {
   }

   /**
    * The texts read last. The same few are read again for every player and every time they are sent, and an animation
    * repeats its frames all day; reading takes far longer than sending. Bounded by what they hold, about 10 MB.
    */
   private static final int MOST_KNOWN = 60_000;
   private static final java.util.LinkedHashMap<String, Known> KNOWN = new java.util.LinkedHashMap<>(256, 0.75F, true);
   private static int knownWeight;

   private static Known known(String source) {
      synchronized (KNOWN) {
         Known known = KNOWN.get(source);
         if (known != null) {
            return known;
         }
      }

      Read read = read(source, null, null, Map.of());
      java.util.Set<String> tags = new java.util.HashSet<>();
      java.util.regex.Matcher tag = TAG_NAME.matcher(source);
      while (tag.find()) {
         tags.add(tag.group(1));
      }

      int weight = 1 + source.length() / 50 + (read.component() == null ? 0 : SafeText.size(read.component()).nodes());
      Known known = new Known(read, spreadsLetters(source), java.util.Set.copyOf(tags), weight);
      if (weight <= MOST_KNOWN / 4) {
         synchronized (KNOWN) {
            Known before = KNOWN.put(source, known);
            knownWeight += weight - (before == null ? 0 : before.weight());
            java.util.Iterator<Known> oldest = KNOWN.values().iterator();
            while (knownWeight > MOST_KNOWN && oldest.hasNext()) {
               knownWeight -= oldest.next().weight();
               oldest.remove();
            }
         }
      }

      return known;
   }

   /**
    * Reads one text. {@code extra} are the tags of another plugin, resolved for {@code receiver}, or null; {@code values}
    * see {@link #deserialize(String, Pointered, Map)}.
    */
   private static Read read(String input, Pointered receiver, TagResolver extra, Map<String, String> values) {
      ProtectedText source = protectEscapes(input);
      String text = source.value();
      boolean legacy = LEGACY_CODE.matcher(VALUE_TAG.matcher(text).replaceAll("")).find();
      // another plugin's tag makes a text MiniMessage only when it has no legacy codes: a legacy text that happens to
      // hold <something> stays what it was
      boolean mini = MINI_MESSAGE_TAG.matcher(text).find() || MINI_HEX_COLOR.matcher(text).find() || extra != null && !legacy;
      Component component = null;
      try {
         if (mini) {
            component = miniMessage(text, receiver, extra, null);
         }
      } catch (StackOverflowError e) {
         return new Read(new Detection(Format.MINIMESSAGE, com.bachcter.velocityconduit.i18n.Text.of("diag.messageFormat.tooDeep")), null);
      } catch (RuntimeException ignored) {
         // Invalid tags remain literal text. A separate valid legacy code may still select Legacy.
      }

      if (component != null && legacy) {
         return new Read(new Detection(Format.MIXED, com.bachcter.velocityconduit.i18n.Text.of("diag.messageFormat.mixed")), null);
      }

      Format format = component != null ? Format.MINIMESSAGE : legacy ? Format.LEGACY : Format.RAW;
      if (format == Format.MINIMESSAGE) {
         Spread spread = spreadsLetters(text) ? spread(source, values) : null;
         if (spread != null) {
            component = miniMessage(spread.text(), receiver, extra, spread.tags());
         }
      } else if (format == Format.LEGACY) {
         boolean section = SECTION_LEGACY_CODE.matcher(text).find();
         if (section && AMPERSAND_LEGACY_CODE.matcher(text).find()) {
            // Both marker spellings are the same Legacy format, not a format conflict.
            text = text.replaceAll("(?i)§(?=[0-9a-fk-or])", "&");
            section = false;
         }

         component = (section ? LegacyComponentSerializer.legacySection() : LegacyComponentSerializer.legacyAmpersand()).deserialize(text);
      } else {
         component = Component.text(text);
      }

      return new Read(new Detection(format, null), SafeText.flat(unprotect(component, source)));
   }

   /** More tags than this may be nested deeper than a usual thread's stack can hold. */
   private static final int MANY_TAGS = 200;
   private static final long LARGE_STACK = 128L << 20;

   /**
    * The MiniMessage parser calls itself once for every tag inside another, and a picture drawn letter by letter opens
    * thousands without closing one: a text with many tags is read on a thread of its own, which has the stack for it.
    */
   private static Component miniMessage(String text, Pointered receiver, TagResolver extra, TagResolver more) {
      TagResolver tags = extra == null && more == null ? null : TagResolver.resolver(java.util.stream.Stream.of(extra, more).filter(java.util.Objects::nonNull).toList());
      java.util.concurrent.Callable<Component> work = () -> SafeText.flat(tags == null ? MiniMessage.miniMessage().deserialize(text)
         : extra == null ? MiniMessage.miniMessage().deserialize(text, tags) : MiniMessage.miniMessage().deserialize(text, receiver, tags));
      try {
         if (text.chars().filter(c -> c == '<').limit(MANY_TAGS + 1L).count() <= MANY_TAGS) {
            return work.call();
         }

         java.util.concurrent.FutureTask<Component> task = new java.util.concurrent.FutureTask<>(work);
         Thread thread = new Thread(null, task, "VelocityConduit long text", LARGE_STACK);
         thread.setDaemon(true);
         thread.start();
         return task.get();
      } catch (java.util.concurrent.ExecutionException e) {
         if (e.getCause() instanceof StackOverflowError deep) {
            throw deep;
         }

         throw e.getCause() instanceof RuntimeException failed ? failed : new IllegalStateException(e.getCause());
      } catch (InterruptedException e) {
         Thread.currentThread().interrupt();
         throw new IllegalStateException(e);
      } catch (RuntimeException e) {
         throw e;
      } catch (Exception e) {
         throw new IllegalStateException(e);
      }
   }

   /** Converts a template to a Component; mixed syntax is rejected with an actionable diagnostic. */
   public static Component deserialize(String source) {
      return deserialize(source, null, Map.of());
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
      String input = source == null ? "" : source;
      Known known = known(input);
      Read read = known.read();
      TagResolver extra = receiver == null || known.tags().isEmpty() ? null : extraTags.get();
      if (extra != null && read.detection().valid()) {
         try {
            // read for this player where the other plugin has a tag in it
            read = known.tags().stream().anyMatch(extra::has) ? read(input, receiver, extra, values) : read;
         } catch (RuntimeException e) {
            // the other plugin's tag failed: the text as if it were not there, never a failed message
            read = known.read();
         }
      }

      if (read == known.read() && known.spreads() && read.detection().valid() && values.keySet().stream().anyMatch(input::contains)) {
         read = read(input, null, null, values);
      }

      if (!read.detection().valid()) {
         throw new com.bachcter.velocityconduit.i18n.Text.Refusal(read.detection().text());
      }

      return read.component();
   }

   /** Whether the text is the same for everyone: no placeholder is in it, and no tag of another plugin. */
   public static boolean sameForAll(String source) {
      if (source.indexOf('%') >= 0) {
         return false;
      }

      TagResolver extra = extraTags.get();
      return extra == null || known(source).tags().stream().noneMatch(extra::has);
   }

   /** The text with the tokens in it filled: each value goes in as literal text and is not searched for tokens again. */
   public static Component filled(Component text, Map<String, String> values) {
      if (values.isEmpty()) {
         return text;
      }

      Pattern tokens = Pattern.compile(anyOf(values.keySet()));
      return text.replaceText(TextReplacementConfig.builder().match(tokens)
         .replacement((found, builder) -> Component.text(values.get(found.group()))).build());
   }

   /** One of these, as a pattern; a longer one before a shorter one it starts with. */
   private static String anyOf(java.util.Collection<String> tokens) {
      return tokens.stream().filter(token -> !token.isEmpty()).sorted((a, b) -> b.length() - a.length()).map(Pattern::quote)
         .collect(java.util.stream.Collectors.joining("|"));
   }

   private record Spread(String text, TagResolver tags) {
   }

   /**
    * M40c: the values and the escaped signs as tags that put a literal text in, so that a gradient runs over them. Where a
    * value stands inside another tag without quotes, or in an address, it stays a token. Null when there is none to put in.
    */
   private static Spread spread(ProtectedText source, Map<String, String> values) {
      Map<String, String> all = new java.util.LinkedHashMap<>(values);
      source.escapes().forEach(escape -> all.put(escape.token(), escape.literal()));
      String tokens = anyOf(all.keySet());
      if (tokens.isEmpty()) {
         return null;
      }

      // a quoted value of a tag is read as a text of its own (hover), so only what stands bare in a tag is left alone
      java.util.regex.Matcher parts = Pattern.compile(VALUE_TAG.pattern() + "|(?<quoted><hover(?::(?:'(?:[^'\\\\]++|\\\\.)*+'|\"(?:[^\"\\\\]++|\\\\.)*+\"|[a-z_]++))++>)|<[/a-z#!][^<>]*+>|(?<token>" + tokens + ")").matcher(source.value());
      java.util.regex.Matcher inside = Pattern.compile(tokens).matcher("");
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
      if (source.indexOf('\\') < 0) {
         return new ProtectedText(source, List.of());
      }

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
