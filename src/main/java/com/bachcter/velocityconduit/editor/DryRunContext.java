package com.bachcter.velocityconduit.editor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * M9-F2 S1 (contextual dry run): the <b>hypothetical</b> facts a dry run evaluates conditions against.
 *
 * <p>This is deliberately not a Velocity {@code Player}: every value is supplied by the admin in chat and is only ever
 * imagined, never read from the proxy. Each value is therefore labelled {@code HYPOTHETICAL} when it is described, and
 * a fact that was not supplied is <em>absent</em> (null) rather than a guessed default. The dry-run evaluator turns an
 * absent fact into {@link FlowPreview.Result#UNKNOWN} instead of pretending it knows the answer.
 *
 * <p>The context is immutable. Build it with {@link #builder()} (a builder that was never told about a fact leaves it
 * absent).
 *
 * @param event         the event type the admin wants to imagine (for example {@code join} or {@code veloauth_auth_success});
 *                      used only for the description, conditions never read it
 * @param playerName    the imagined player name, or null when the fact is absent
 * @param server        the imagined current server (lower case), or null when the fact is absent
 * @param permissions   the imagined permission nodes, an empty set for "known to have none", or null when the fact is
 *                      absent
 * @param authMethod    the imagined VeloAuth method (lower case), or null/blank when the fact is absent
 * @param onlinePlayers the imagined proxy player count, or null when the fact is absent
 * @param firstJoin     whether the imagined join is a first join, or null when the fact is absent
 * @param line          M31: the line the player is imagined to type for a command (for example {@code /warp lobby}),
 *                      or null when the fact is absent
 * @param supposed      M44d: single conditions whose answer is given instead of worked out, by
 *                      {@link DryRunConditions#key}: true when it is to hold
 */
public record DryRunContext(
   String event,
   String playerName,
   String server,
   Set<String> permissions,
   String authMethod,
   Integer onlinePlayers,
   Boolean firstJoin,
   String line,
   Map<String, Boolean> supposed
) {
   public DryRunContext {
      supposed = Map.copyOf(supposed);
      permissions = permissions == null ? null : Set.copyOf(permissions);
      if (server != null) {
         server = server.toLowerCase(Locale.ROOT);
      }

      authMethod = authMethod == null || authMethod.isBlank() ? null : authMethod.toLowerCase(Locale.ROOT);
      line = line == null || line.isBlank() ? null : line.trim();
   }

   /** A context with every fact absent; useful as a starting point in tests. */
   public static DryRunContext empty() {
      return builder().build();
   }

   /** M44d: what is known of somebody else: nothing but what was supposed. */
   public DryRunContext somebodyElse() {
      return empty().supposing(this.supposed);
   }

   /** M44d: the same facts, with answers of single conditions. @param answers by {@link DryRunConditions#key}; what is no yes or no is left out */
   public DryRunContext supposing(Map<?, ?> answers) {
      Map<String, Boolean> all = new java.util.HashMap<>(this.supposed);
      answers.forEach((key, holds) -> {
         if (key instanceof String text && holds instanceof Boolean answer) {
            all.put(text, answer);
         }
      });
      return new DryRunContext(this.event, this.playerName, this.server, this.permissions, this.authMethod, this.onlinePlayers, this.firstJoin, this.line, all);
   }

   public boolean hasPlayerName() {
      return this.playerName != null && !this.playerName.isBlank();
   }

   public boolean hasServer() {
      return this.server != null;
   }

   /** M31: whether a typed command line was imagined. */
   public boolean hasLine() {
      return this.line != null;
   }

   /** Whether the permission fact is known (an empty set is known to have none). */
   public boolean hasPermissions() {
      return this.permissions != null;
   }

   public boolean hasAuthMethod() {
      return this.authMethod != null;
   }

   public boolean hasOnlinePlayers() {
      return this.onlinePlayers != null;
   }

   public boolean hasFirstJoin() {
      return this.firstJoin != null;
   }

   /** Whether this context supplies the fact a condition reads. */
   public boolean knows(com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact fact) {
      return switch (fact) {
         case PLAYER_NAME -> this.hasPlayerName();
         case SERVER -> this.hasServer();
         case PERMISSIONS -> this.hasPermissions();
         case FIRST_JOIN -> this.hasFirstJoin();
         case AUTH_METHOD -> this.hasAuthMethod();
         case ONLINE_PLAYERS -> this.hasOnlinePlayers();
         // A dry run imagines no stored variables, so a var condition is reported as not decided.
         // Nor the clock of the run, a random draw, a client or past runs (M17F).
         // Nor another plugin's answer (M32c): a dry run never calls another plugin.
         case PLAYER_VARS, CLOCK, RANDOM, CLIENT_VERSION, TRIGGER_RUNS, LOCALE, CLIENT_BRAND, SERVER_PLAYERS, LAST_SEEN, VALUES, VISIT, PLAYTIME, CONNECTION, GLOBALS, OTHERS, GAME, PLUGIN, NONE -> false;
      };
   }

   /** The imagined facts as the runtime conditions read them; facts that are absent are empty. */
   public com.bachcter.velocityconduit.triggers.ConditionContext asConditionContext() {
      return new com.bachcter.velocityconduit.triggers.ConditionContext(
         this.playerName, this.server, null, Boolean.TRUE.equals(this.firstJoin), this::hasPermission,
         this.authMethod == null ? "" : this.authMethod
      );
   }

   /** M31: the permission "*" stands for every permission (a player imagined to hold them all, like an admin). */
   public static final String ALL_PERMISSIONS = "*";

   /** Whether the player was imagined to hold {@code node}; false when the permission fact is absent. */
   public boolean hasPermission(String node) {
      return this.permissions != null && node != null && (this.permissions.contains(node) || this.permissions.contains(ALL_PERMISSIONS));
   }

   /** M31: whether every permission was imagined ({@code permission all}). */
   public boolean hasAllPermissions() {
      return this.permissions != null && this.permissions.contains(ALL_PERMISSIONS);
   }

   /**
    * One line per fact for the chat renderer. Supplied values carry the {@code HYPOTHETICAL} tag; a fact that was not
    * supplied is shown as {@code (absent)} so an admin can see what the dry run had to guess about (nothing).
    */
   public List<String> describe() {
      List<String> lines = new ArrayList<>();
      lines.add(line("event", this.event));
      lines.add(line("player", this.playerName));
      lines.add(line("server", this.server));
      lines.add(line("permissions", this.permissions == null ? null : this.permissions.toString()));
      lines.add(line("auth_method", this.authMethod));
      lines.add(line("online_players", this.onlinePlayers == null ? null : this.onlinePlayers.toString()));
      lines.add(line("first_join", this.firstJoin == null ? null : this.firstJoin.toString()));
      if (this.line != null) {
         lines.add(line("line", this.line));
      }
      return List.copyOf(lines);
   }

   private static String line(String name, String value) {
      return value == null || value.isBlank() ? name + ": (absent)" : name + ": " + value + " (HYPOTHETICAL)";
   }

   public static Builder builder() {
      return new Builder();
   }

   /** A mutable builder; an unset field stays absent in the built context. */
   public static final class Builder {
      private final Set<String> permissions = new LinkedHashSet<>();
      private boolean permissionsSet;
      private String event;
      private String playerName;
      private String server;
      private String authMethod;
      private Integer onlinePlayers;
      private Boolean firstJoin;
      private String line;

      private Builder() {
      }

      public Builder event(String event) {
         this.event = event;
         return this;
      }

      public Builder playerName(String playerName) {
         this.playerName = playerName;
         return this;
      }

      public Builder server(String server) {
         this.server = server;
         return this;
      }

      /** Supplies the permission fact; an empty collection means "known to have none". */
      public Builder permissions(Set<String> permissions) {
         this.permissions.clear();
         if (permissions != null) {
            this.permissions.addAll(permissions);
         }

         this.permissionsSet = true;
         return this;
      }

      public Builder authMethod(String authMethod) {
         this.authMethod = authMethod;
         return this;
      }

      public Builder onlinePlayers(int onlinePlayers) {
         this.onlinePlayers = onlinePlayers;
         return this;
      }

      public Builder firstJoin(boolean firstJoin) {
         this.firstJoin = firstJoin;
         return this;
      }

      /** M31: the line a player types for a command. */
      public Builder line(String line) {
         this.line = line;
         return this;
      }

      public DryRunContext build() {
         return new DryRunContext(
            this.event,
            this.playerName,
            this.server,
            this.permissionsSet ? Set.copyOf(this.permissions) : null,
            this.authMethod,
            this.onlinePlayers,
            this.firstJoin,
            this.line,
            Map.of()
         );
      }
   }
}
