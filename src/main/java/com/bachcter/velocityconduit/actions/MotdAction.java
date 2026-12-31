package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.server.ServerPing;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * M43e: what the network's line in the server list says. It is not run like others: the event {@code server_list} asks it
 * for its {@link Answer}, once a second at most however many games ask. What it does not say stays as the proxy has it.
 */
public final class MotdAction implements OutcomeAction {
   /** As the number of players: the client shows {@code ???} instead. */
   static final String HIDDEN = "hidden";
   static final Pattern COUNT = Pattern.compile("\\+?\\d{1,9}");
   /** More the game does not show. */
   public static final int LINES = 2;

   private final String text;
   private final String players;
   private final String max;
   private final List<String> hover;
   private final String version;
   private final List<CommandParameter> parameters;

   /**
    * Each may be null: then the proxy's own stays.
    *
    * @param players a number, {@code +5} for so many more than there are, or {@code hidden}
    * @param max     a number, or {@code +1} for so many more than {@code players} says
    * @param hover   the lines that are shown over the number
    * @param version stands where the number would
    */
   public MotdAction(String text, String players, String max, List<String> hover, String version, List<CommandParameter> parameters) {
      this.text = text;
      this.players = players;
      this.max = max;
      this.hover = hover == null ? null : List.copyOf(hover);
      this.version = version;
      this.parameters = List.copyOf(parameters);
   }

   /**
    * What to say, ready to be sent; null for what the proxy says itself.
    *
    * @param hides whether the number of players is not shown at all
    */
   public record Answer(Component text, Integer players, Integer max, boolean hides, List<String> hover, String version) {
      /** The proxy's answer with this one's words. */
      public ServerPing over(ServerPing own) {
         ServerPing.Builder answer = own.asBuilder();
         if (this.text != null) {
            answer.description(this.text);
         }

         if (this.players != null) {
            answer.onlinePlayers(this.players);
         }

         if (this.max != null) {
            answer.maximumPlayers(this.max);
         }

         if (this.hover != null) {
            answer.clearSamplePlayers();
            answer.samplePlayers(this.hover.stream().map(line -> new ServerPing.SamplePlayer(line, NOBODY)).toArray(ServerPing.SamplePlayer[]::new));
         }

         if (this.version != null) {
            answer.version(new ServerPing.Version(NO_VERSION, this.version));
         }

         return this.hides ? answer.nullPlayers().build() : answer.build();
      }
   }

   private static final UUID NOBODY = new UUID(0L, 0L);
   /** No game has it, so every game shows the version's name where the number of players would be. */
   private static final int NO_VERSION = -1;

   /** @param online how many players the proxy would say there are */
   public Answer answer(ExecutionContext context, int online) {
      String shown = this.players == null ? null : context.fill(this.players, this.parameters).trim();
      boolean hides = HIDDEN.equalsIgnoreCase(shown);
      Integer count = hides ? null : count(shown, online);
      Integer most = this.max == null ? null : count(context.fill(this.max, this.parameters).trim(), count == null ? online : count);
      return new Answer(
         this.text == null ? null : context.format(this.text, this.parameters), count, most, hides,
         this.hover == null ? null : this.hover.stream().map(line -> legacy(context.format(line, this.parameters))).toList(),
         this.version == null ? null : legacy(context.format(this.version, this.parameters))
      );
   }

   /** The list over the number and the version are plain texts of the game: they know its sixteen colours only. */
   private static String legacy(Component text) {
      return LegacyComponentSerializer.legacySection().serialize(text);
   }

   /** A number, or one that begins with + and is added; null when it is none. */
   private static Integer count(String text, int to) {
      BigDecimal number = text == null ? null : PlayerVars.number(text.startsWith("+") ? text.substring(1) : text, false);
      if (number == null) {
         return null;
      }

      long sum = number.longValue() + (text.startsWith("+") ? to : 0L);
      return (int)Math.max(0L, Math.min(Integer.MAX_VALUE, sum));
   }

   /** Every text in it, as written. */
   public List<String> texts() {
      return java.util.stream.Stream.concat(Arrays.asList(this.text, this.players, this.max, this.version).stream(), this.hover == null ? java.util.stream.Stream.of() : this.hover.stream())
         .filter(java.util.Objects::nonNull).toList();
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.motd.onlyInList")));
   }
}
