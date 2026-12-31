package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.LegacyChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43d: sends a message to a plugin on a server behind. A player who is there carries it, so without one it fails. */
public final class PluginMessageAction implements OutcomeAction {
   /** What the game takes in one message from the proxy to a server. */
   static final int MOST_BYTES = 32_767;

   private final String channel;
   private final List<String> data;
   private final boolean raw;
   private final String server;
   private final List<CommandParameter> parameters;

   /**
    * @param raw    the bytes of the text as they are; otherwise each line is one text the way {@code readUTF} reads it
    * @param server null for the server the player is on
    */
   public PluginMessageAction(String channel, List<String> data, boolean raw, String server, List<CommandParameter> parameters) {
      this.channel = channel;
      this.data = List.copyOf(data);
      this.raw = raw;
      this.server = server;
      this.parameters = List.copyOf(parameters);
   }

   /** The channel as the game writes it: {@code name:path}, or an old name without a colon. Throws IllegalArgumentException. */
   public static ChannelIdentifier channel(String name) {
      return name.indexOf(':') >= 0 ? MinecraftChannelIdentifier.from(name) : new LegacyChannelIdentifier(name);
   }

   byte[] bytes(ExecutionContext context) throws IOException {
      List<String> filled = this.data.stream().map(line -> context.fill(line, this.parameters)).toList();
      if (this.raw) {
         return String.join("\n", filled).getBytes(StandardCharsets.UTF_8);
      }

      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      for (String line : filled) {
         out.writeUTF(line);
      }

      return bytes.toByteArray();
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(this.send(context));
   }

   private ActionOutcome send(ExecutionContext context) {
      byte[] bytes;
      try {
         bytes = this.bytes(context);
      } catch (IOException e) {
         return ActionOutcome.failure(Text.of("runtime.pluginMessage.tooLong", "max", MOST_BYTES));
      }

      if (bytes.length > MOST_BYTES) {
         return ActionOutcome.failure(Text.of("runtime.pluginMessage.tooLong", "max", MOST_BYTES));
      }

      try {
         ChannelIdentifier channel = channel(this.channel);
         if (this.server == null) {
            boolean sent = context.receiver() != null && context.receiver().getCurrentServer().map(one -> one.sendPluginMessage(channel, bytes)).orElse(false);
            return sent ? ActionOutcome.success() : ActionOutcome.failure(Text.of("runtime.pluginMessage.noServer"));
         }

         String name = context.fill(this.server, this.parameters).trim();
         RegisteredServer there = VelocityConduit.instance.getProxy().getServer(name).orElse(null);
         if (there == null) {
            return ActionOutcome.failure(Text.of("runtime.connect.unknownServer", "server", name));
         }

         return there.sendPluginMessage(channel, bytes) ? ActionOutcome.success() : ActionOutcome.failure(Text.of("runtime.pluginMessage.nobodyThere", "server", name));
      } catch (RuntimeException e) {
         return ActionOutcome.error(Text.of("runtime.pluginMessage.failed", "channel", this.channel), e);
      }
   }
}
