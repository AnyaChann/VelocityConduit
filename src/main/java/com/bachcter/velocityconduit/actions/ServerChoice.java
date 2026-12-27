package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * M40e: the backend servers a move may lead to, and the order in which they are tried. One name is the ordinary case; with
 * several, the next one is tried whenever one does not take the player.
 *
 * @param servers the names as written; each may hold placeholders
 */
public record ServerChoice(List<String> servers, Pick pick) {
   /** More than any network has lobbies, and few enough to look at one by one. */
   public static final int MAX_SERVERS = 1_000;
   public static final String PICK = "pick";

   /** Which of several servers comes first. */
   public enum Pick {
      /** As written. */
      FIRST,
      /** The one with the fewest players, counting those on their way to it. */
      FEWEST,
      RANDOM;

      public String id() {
         return this.name().toLowerCase(Locale.ROOT);
      }

      static Pick parse(String text) {
         for (Pick pick : values()) {
            if (pick.id().equals(text.trim().toLowerCase(Locale.ROOT))) {
               return pick;
            }
         }
         return null;
      }
   }

   /**
    * Players who have been sent to a server and have not arrived. When a server with 300 players stops, all of them are
    * sent on within a moment: without this every one of them would see the same lobby as the emptiest.
    */
   private static final Map<String, Integer> UNDER_WAY = new ConcurrentHashMap<>();

   public ServerChoice {
      servers = List.copyOf(servers);
      pick = pick == null ? Pick.FIRST : pick;
   }

   public static ServerChoice of(String server) {
      return new ServerChoice(List.of(server), Pick.FIRST);
   }

   /** As people read it: {@code lobby-1, lobby-2}. */
   public String text() {
      return String.join(", ", this.servers);
   }

   /**
    * Reads {@code server} (a name or a list of names) and {@code pick}. Null after reporting an error.
    *
    * @param server what {@code server} holds; not null
    */
   public static ServerChoice read(Object server, Object pick, List<CommandParameter> parameters, String where, Problems problems, Function<String, Diagnostic> at) {
      Set<String> names = new LinkedHashSet<>();
      for (Object item : server instanceof List<?> list ? list : List.of(server)) {
         String name = item instanceof String || item instanceof Number || item instanceof Boolean ? String.valueOf(item).trim() : "";
         if (name.indexOf('%') < 0 && !name.matches("[A-Za-z0-9_.\\-]{1,64}")) {
            problems.error(where, Text.of("diag.actionParser.connectBadServer", "server", String.valueOf(item)), at.apply("server"));
            return null;
         }
         if (names.stream().noneMatch(name::equalsIgnoreCase)) {
            names.add(name);
         }
         CommandValidator.warnUnknownPlaceholders(name, parameters, "server", where, problems);
      }
      if (names.isEmpty() || names.size() > MAX_SERVERS) {
         problems.error(where, Text.of("diag.actionParser.connectServerCount", "max", MAX_SERVERS), at.apply("server"));
         return null;
      }

      Pick chosen = pick == null || String.valueOf(pick).isBlank() ? Pick.FIRST : Pick.parse(String.valueOf(pick));
      if (chosen == null) {
         problems.error(where, Text.of("diag.actionParser.connectBadPick", "value", String.valueOf(pick), "valid", "first, fewest, random"), at.apply(PICK));
         return null;
      }
      return new ServerChoice(List.copyOf(names), chosen);
   }

   /** The servers in the order in which they are to be tried now. */
   public List<RegisteredServer> order(List<RegisteredServer> among) {
      List<RegisteredServer> out = new ArrayList<>(among);
      if (out.size() > 1 && this.pick == Pick.RANDOM) {
         Collections.shuffle(out, ThreadLocalRandom.current());
      } else if (out.size() > 1 && this.pick == Pick.FEWEST) {
         // counted once: the numbers move while they are compared
         Map<RegisteredServer, Integer> players = new HashMap<>();
         for (RegisteredServer server : out) {
            players.put(server, server.getPlayersConnected().size() + UNDER_WAY.getOrDefault(key(server), 0));
         }
         out.sort(Comparator.comparing(players::get));
      }
      return out;
   }

   /** Counts a player as on the way to a server until the returned task runs (again does nothing). */
   public static Runnable underWay(RegisteredServer server) {
      String key = key(server);
      AtomicBoolean over = new AtomicBoolean();
      UNDER_WAY.merge(key, 1, Integer::sum);
      return () -> {
         if (over.compareAndSet(false, true)) {
            UNDER_WAY.computeIfPresent(key, (name, count) -> count > 1 ? count - 1 : null);
         }
      };
   }

   /** For checks: how many are on their way to any server. */
   public static int underWay() {
      return UNDER_WAY.values().stream().mapToInt(Integer::intValue).sum();
   }

   public static String nameOf(RegisteredServer server) {
      return server.getServerInfo().getName();
   }

   private static String key(RegisteredServer server) {
      return nameOf(server).toLowerCase(Locale.ROOT);
   }
}
