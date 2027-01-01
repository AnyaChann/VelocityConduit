package com.bachcter.velocityconduit.pictures;

import com.bachcter.velocityconduit.i18n.Text;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * Fetches the game itself from Mojang, as its launcher does: the list of versions, what belongs to one of them, and its file. Only
 * addresses of Mojang over https are opened, and a file is used only when it is the one the list speaks of (size and SHA-1).
 */
final class GameFile {
   static final String LIST = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
   private static final long LARGEST = 200L << 20;
   private static final int LARGEST_LIST = 16 << 20;

   /** One that has to be fetched: where it is, its size and its SHA-1. */
   record Found(String version, URI address, long size, String sha1) {
   }

   static final class Failure extends Exception {
      private static final long serialVersionUID = 1L;
      private final transient Text text;

      Failure(Text text, Throwable cause) {
         super(text.toString(), cause);
         this.text = text;
      }

      Text text() {
         return this.text;
      }
   }

   private final GamePictures.Line line;

   GameFile(GamePictures.Line line) {
      this.line = line;
   }

   /** The real one. A server that says nothing for half a minute is given up. */
   static InputStream open(URI address) throws IOException {
      HttpURLConnection line = (HttpURLConnection)new URL(address.toString()).openConnection();
      line.setConnectTimeout(15_000);
      line.setReadTimeout(30_000);
      line.setInstanceFollowRedirects(false);
      line.setRequestProperty("User-Agent", "VelocityConduit");
      int status = line.getResponseCode();
      if (status != 200) {
         line.disconnect();
         throw new IOException("HTTP " + status);
      }
      return line.getInputStream();
   }

   /** This version, or the newest release when the list does not have it. */
   Found find(String version) throws Failure {
      JsonObject list = this.list(address(LIST));
      try {
         JsonObject found = null, newest = null;
         String latest = list.getAsJsonObject("latest").get("release").getAsString();
         for (JsonElement one : list.getAsJsonArray("versions")) {
            String id = one.getAsJsonObject().get("id").getAsString();
            found = id.equals(version) ? one.getAsJsonObject() : found;
            newest = id.equals(latest) ? one.getAsJsonObject() : newest;
         }
         found = found == null ? newest : found;
         JsonObject client = this.list(address(found.get("url").getAsString())).getAsJsonObject("downloads").getAsJsonObject("client");
         Found out = new Found(found.get("id").getAsString(), address(client.get("url").getAsString()), client.get("size").getAsLong(), client.get("sha1").getAsString().toLowerCase(Locale.ROOT));
         if (out.size() <= 0 || out.size() > LARGEST || !out.sha1().matches("[0-9a-f]{40}")) {
            throw new Failure(Text.of("diag.pictures.unknownAnswer"), null);
         }
         return out;
      } catch (RuntimeException strange) {
         throw new Failure(Text.of("diag.pictures.unknownAnswer"), strange);
      }
   }

   /** Fetches it into this file. {@code told} hears how many bytes are there; {@code wanted} is asked whether to go on. */
   void fetch(Found found, Path into, LongConsumer told, BooleanSupplier wanted) throws Failure, InterruptedException {
      MessageDigest digest;
      try {
         digest = MessageDigest.getInstance("SHA-1");
      } catch (NoSuchAlgorithmException impossible) {
         throw new IllegalStateException(impossible);
      }
      long have = 0;
      try (InputStream in = this.line.open(found.address())) {
         try (OutputStream out = this.room(into)) {
            byte[] part = new byte[1 << 16];
            for (int many; (many = in.read(part)) >= 0; ) {
               if (!wanted.getAsBoolean()) {
                  throw new InterruptedException();
               }
               have += many;
               if (have > found.size()) {
                  break;
               }
               digest.update(part, 0, many);
               try {
                  out.write(part, 0, many);
               } catch (IOException full) {
                  throw new Failure(Text.of("diag.pictures.noRoom", "error", reason(full)), full);
               }
               told.accept(have);
            }
         }
      } catch (IOException lost) {
         throw new Failure(Text.of("diag.pictures.unreachable", "host", found.address().getHost(), "error", reason(lost)), lost);
      }
      if (have != found.size() || !HexFormat.of().formatHex(digest.digest()).equals(found.sha1())) {
         throw new Failure(Text.of("diag.pictures.otherFile"), null);
      }
   }

   private OutputStream room(Path into) throws Failure {
      try {
         Files.createDirectories(into.getParent());
         return Files.newOutputStream(into);
      } catch (IOException none) {
         throw new Failure(Text.of("diag.pictures.noRoom", "error", reason(none)), none);
      }
   }

   private JsonObject list(URI address) throws Failure {
      try (InputStream in = this.line.open(address)) {
         byte[] bytes = in.readNBytes(LARGEST_LIST);
         return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
      } catch (IOException lost) {
         throw new Failure(Text.of("diag.pictures.unreachable", "host", address.getHost(), "error", reason(lost)), lost);
      } catch (JsonParseException | IllegalStateException strange) {
         throw new Failure(Text.of("diag.pictures.unknownAnswer"), strange);
      }
   }

   private static URI address(String text) throws Failure {
      try {
         URI address = URI.create(text);
         String host = address.getHost();
         if ("https".equals(address.getScheme()) && host != null && host.toLowerCase(Locale.ROOT).endsWith(".mojang.com") && address.getUserInfo() == null && address.getPort() == -1) {
            return address;
         }
      } catch (IllegalArgumentException none) {
         // said below
      }
      throw new Failure(Text.of("diag.pictures.unknownAnswer"), null);
   }

   private static String reason(Throwable error) {
      String text = error.getMessage() == null || error.getMessage().isBlank() ? "" : error.getMessage();
      return error instanceof java.net.UnknownHostException || text.isEmpty() ? error.getClass().getSimpleName() : text.length() > 160 ? text.substring(0, 160) : text;
   }
}
