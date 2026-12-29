package com.bachcter.velocityconduit.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M42: Weditor's stylesheet. {@code web/style.css} only lists the files of {@code web/css} in their order, as
 * {@code @import} lines; the browser still gets one file, so a page asks for its style once, also through the relay.
 */
final class StyleSheet {
   private static final Pattern IMPORT = Pattern.compile("(?m)^@import \"(css/[a-z][a-z0-9-]*\\.css)\";[ \\t]*\\R?");
   private static volatile byte[] whole;

   private StyleSheet() {
   }

   /** The whole sheet, put together the first time it is asked for: the files are in the JAR and do not change. */
   static byte[] bytes() throws IOException {
      byte[] ready = whole;
      if (ready == null) {
         ready = join().getBytes(StandardCharsets.UTF_8);
         whole = ready;
      }

      return ready;
   }

   private static String join() throws IOException {
      Matcher line = IMPORT.matcher(read("style.css"));
      StringBuilder out = new StringBuilder(300_000);
      while (line.find()) {
         line.appendReplacement(out, Matcher.quoteReplacement(read(line.group(1))));
      }

      return line.appendTail(out).toString();
   }

   private static String read(String name) throws IOException {
      try (InputStream in = StyleSheet.class.getResourceAsStream("/web/" + name)) {
         if (in == null) {
            throw new IOException("the plugin's JAR has no web/" + name);
         }

         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }
}
