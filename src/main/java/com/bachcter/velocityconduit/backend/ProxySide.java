package com.bachcter.velocityconduit.backend;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.state.Notes;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.PingOptions;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** M43d: what {@link ServerLines} needs of the proxy: a ping with an address of our choice, and the secret shared with a server. */
public final class ProxySide {
   private static final String BEGINNING = "server-key/";
   private static final Pattern SECRET_FILE = Pattern.compile("(?m)^\\s*forwarding-secret-file\\s*=\\s*[\"']([^\"']+)[\"']");
   private static final Pattern MODE = Pattern.compile("(?m)^\\s*player-info-forwarding-mode\\s*=\\s*[\"']([^\"']+)[\"']");
   private static final int ANSWER_SECONDS = 5;

   private ProxySide() {
   }

   /** Whether this Velocity can write an address of our choice into a ping (3.4.0 and newer). */
   public static boolean isPossible() {
      try {
         PingOptions.Builder.class.getMethod("virtualHost", String.class);
         return true;
      } catch (NoSuchMethodException | NoClassDefFoundError old) {
         return false;
      }
   }

   public static ServerLines open(ProxyServer proxy, Notes notes, Path folder, ActionSequence.Scheduler scheduler) {
      return new ServerLines((server, address) -> ask(proxy, server, address), server -> secret(notes, folder, server), scheduler, System::currentTimeMillis);
   }

   private static CompletionStage<String> ask(ProxyServer proxy, String server, String address) {
      RegisteredServer there = proxy.getServer(server).orElse(null);
      if (there == null) {
         return CompletableFuture.failedFuture(new java.net.ConnectException("no server named " + server));
      }

      return there.ping(PingOptions.builder().version(ProtocolVersion.MAXIMUM_VERSION).timeout(Duration.ofSeconds(ANSWER_SECONDS)).virtualHost(address).build())
         .orTimeout(ANSWER_SECONDS + 1L, TimeUnit.SECONDS)
         .thenApply(ping -> ping.getDescriptionComponent() == null ? "" : PlainTextComponentSerializer.plainText().serialize(ping.getDescriptionComponent()));
   }

   /** From now on this secret counts for a server, in place of the one of modern forwarding; null: that one again. */
   public static void pair(Notes notes, String server, String secret) throws IOException {
      notes.write(BEGINNING + server.toLowerCase(Locale.ROOT), secret);
      ServerLines lines = ServerLines.all();
      if (lines != null) {
         lines.forget(server);
      }
   }

   private static String secret(Notes notes, Path folder, String server) {
      try {
         String own = notes.read(BEGINNING + server.toLowerCase(Locale.ROOT));
         if (own != null) {
            return own;
         }
      } catch (IOException e) {
         // the one of modern forwarding may do
      }

      return forwardingSecret(folder);
   }

   /** The secret of modern forwarding as Velocity reads it, or null when the proxy forwards in another way. */
   static String forwardingSecret(Path folder) {
      try {
         Path settings = folder.resolve("velocity.toml");
         String text = Files.isRegularFile(settings) ? Files.readString(settings, StandardCharsets.UTF_8) : "";
         Matcher mode = MODE.matcher(text);
         if (mode.find() && !mode.group(1).equalsIgnoreCase("modern")) {
            return null;
         }

         String given = System.getenv("VELOCITY_FORWARDING_SECRET");
         if (given != null && !given.isEmpty()) {
            return given;
         }

         Matcher file = SECRET_FILE.matcher(text);
         Path secret = folder.resolve(file.find() ? file.group(1) : "forwarding.secret");
         return Files.isRegularFile(secret) ? String.join("", Files.readAllLines(secret, StandardCharsets.UTF_8)) : null;
      } catch (IOException | RuntimeException e) {
         return null;
      }
   }
}
