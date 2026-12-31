package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.state.Globals;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.Visits;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.DidYouMean;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.HiddenPlayers;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M43e: the conditions {@code compare}, {@code online_for}, {@code playtime}, {@code ping}, {@code hostname},
 * {@code online_mode}, {@code date}, {@code global}, {@code online} and {@code online_with}.
 */
public final class MoreConditions {
   private static volatile Supplier<Collection<? extends Player>> everybody = () -> VelocityConduit.instance.getProxy().getAllPlayers();

   private MoreConditions() {
   }

   /** For checks: who is online. */
   public static void useOnline(Supplier<Collection<? extends Player>> players) {
      everybody = players;
      HOLDERS.clear();
   }

   // ---- compare ----------------------------------------------------------------------------------------------------

   private static final Pattern OPERATOR = Pattern.compile("%[^%\\s]+%|\\s*(>=|<=|!=|==|=|>|<)\\s*|\\s+(contains)\\s+", Pattern.CASE_INSENSITIVE);

   /** One side: a text with the placeholders in it. */
   private record Side(String text, List<PlaceholderRegistry.Reference> names) {
      private static Side of(String text) {
         String bare = text.trim();
         bare = bare.length() > 1 && bare.startsWith("\"") && bare.endsWith("\"") ? bare.substring(1, bare.length() - 1) : bare;
         return new Side(bare, PlaceholderRegistry.references(bare));
      }

      private boolean isFixed() {
         return this.names.isEmpty();
      }

      /** Whether all in it comes from the proxy itself. */
      private boolean isOurs() {
         PlaceholderRegistry known = Usefuls.placeholders();
         return this.names.stream().allMatch(name -> known.isKnown(name.name()) && !known.outsideText(name.name()));
      }

      private String now(Function<String, String> values, Player player) {
         if (this.isFixed()) {
            return this.text;
         }

         Map<String, String> known = Usefuls.placeholders().valuesIn(this.text, player);
         Matcher matcher = PlaceholderRegistry.tokenPattern().matcher(this.text);
         StringBuilder out = new StringBuilder();
         while (matcher.find()) {
            String value = matcher.group(2) == null && values != null ? values.apply(matcher.group(1)) : null;
            // some who are asked for a value they do not have say "" to everything
            value = value == null || value.isEmpty() ? known.getOrDefault(matcher.group(), value) : value;
            matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? matcher.group() : value));
         }

         return matcher.appendTail(out).toString().trim();
      }
   }

   private record Comparison(Side left, String operator, Side right) {
      /** What was compared when it does not hold, or null when it does. What somebody typed is not repeated: this is kept in the history. */
      private String failure(Function<String, String> values, Player player) {
         String a = this.left.now(values, player), b = this.right.now(values, player);
         return holds(a, this.operator, b) ? null : !this.left.isOurs() || !this.right.isOurs() ? Condition.UNSAID : (this.left.isFixed() ? b : this.right.isFixed() ? a : a + " " + this.operator + " " + b);
      }
   }

   /** Numbers as numbers, all else as text, whatever the case; in order only numbers. */
   static boolean holds(String a, String operator, String b) {
      if (operator.equals("contains")) {
         return a.toLowerCase(Locale.ROOT).contains(b.toLowerCase(Locale.ROOT));
      }

      BigDecimal left = PlayerVars.number(a, false), right = PlayerVars.number(b, false);
      boolean numbers = left != null && right != null;
      return switch (operator) {
         case "=", "==" -> numbers ? left.compareTo(right) == 0 : a.equalsIgnoreCase(b);
         case "!=" -> numbers ? left.compareTo(right) != 0 : !a.equalsIgnoreCase(b);
         default -> numbers && ExtraConditions.compare(left.compareTo(right), operator, 0);
      };
   }

   /**
    * {@code compare: "%proxy_total_players% >= 50"}: two values, each a text, a number or any placeholder, those of the event
    * that started the trigger too. Also {@code = != > < <=} and {@code contains}.
    */
   private static Comparison comparison(Object value, String at, boolean proxy, Problems problems) {
      String text = ExtraConditions.scalar(value);
      Matcher matcher = OPERATOR.matcher(text == null ? "" : text);
      while (matcher.find()) {
         String operator = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
         if (operator == null) {
            continue; // a placeholder; what stands in it is its own
         }

         String before = text.substring(0, matcher.start()), after = text.substring(matcher.end());
         if (before.isBlank() || after.isBlank()) {
            break;
         }

         Comparison found = new Comparison(Side.of(before), operator.toLowerCase(Locale.ROOT), Side.of(after));
         if (found.left().isFixed() && found.right().isFixed()) {
            problems.warn(at, Text.of("diag.conditions.compareFixed", "value", text));
         }

         for (Side side : List.of(found.left(), found.right())) {
            if (">=<=".contains(found.operator()) && !found.operator().equals("=") && side.isFixed() && PlayerVars.number(side.text(), false) == null) {
               problems.error(at, Text.of("diag.playerVars.compareNeedsNumber", "value", text));
               return null;
            }

            for (PlaceholderRegistry.Reference name : side.names()) {
               check(name, at, proxy, problems);
            }
         }

         return found;
      }

      problems.error(at, Text.of("diag.conditions.compareFormat", "value", String.valueOf(value)));
      return null;
   }

   /** A name that is almost one we know is a slip; another may be a value of the event or an argument of the command. */
   private static void check(PlaceholderRegistry.Reference reference, String at, boolean proxy, Problems problems) {
      PlaceholderRegistry known = Usefuls.placeholders();
      PlaceholderRegistry.Entry entry = known.find(reference.name());
      if (entry == null) {
         DidYouMean.nearest(reference.name(), known.names()).filter(near -> !near.startsWith(reference.name()) && !reference.name().startsWith(near)).ifPresent(near ->
            problems.warn(at, Text.of("diag.conditions.compareUnknown", "name", reference.name(), "near", near)));
      } else if (proxy && entry.scope() == PlaceholderRegistry.Scope.PLAYER) {
         problems.warn(at, Text.of("diag.conditions.compareNeedsPlayer", "name", reference.name()));
      }
   }

   static Condition compare(Object value, String at, Problems problems) {
      Comparison comparison = comparison(value, at, false, problems);
      return comparison == null ? null : new Condition() {
         @Override
         public boolean test(ConditionContext context) {
            return this.failure(context) == null;
         }

         @Override
         public String failure(ConditionContext context) {
            return comparison.failure(context.values(), context.player());
         }
      };
   }

   static ProxyCondition compareForProxy(Object value, String at, Problems problems) {
      Comparison comparison = comparison(value, at, true, problems);
      return comparison == null ? null : context -> comparison.failure(context.values(), null) == null;
   }

   // ---- the player's connection --------------------------------------------------------------------------------------

   private static final Pattern NUMBER = Pattern.compile("\\s*(>=|<=|>|<)\\s*(\\d{1,6})\\s*(?:ms)?\\s*", Pattern.CASE_INSENSITIVE);

   /** {@code ping: "< 150"} in milliseconds, also {@code <= > >=}. Until the game has answered for the first time it matches none. */
   static Condition ping(Object value, String at, Problems problems) {
      String text = ExtraConditions.scalar(value);
      Matcher matcher = text == null ? null : NUMBER.matcher(text);
      if (matcher == null || !matcher.matches()) {
         problems.error(at, Text.of("diag.conditions.pingFormat", "value", String.valueOf(value)));
         return null;
      }

      String operator = matcher.group(1);
      int limit = Integer.parseInt(matcher.group(2));
      return context -> {
         long ping = context.player() == null ? -1L : context.player().getPing();
         return ping >= 0L && ExtraConditions.compare(ping, operator, limit);
      };
   }

   /** {@code hostname: play.example.com} or a list; {@code *.example.com} stands for every name that ends like this. */
   private static Function<String, Boolean> hostnames(Object value, String at, Problems problems) {
      List<String> texts = ExtraConditions.texts(value, "hostname", at, problems);
      if (texts == null) {
         return null;
      }

      List<String> names = texts.stream().map(MoreConditions::host).toList();
      return typed -> {
         String host = host(typed);
         return names.stream().anyMatch(name -> name.startsWith("*.") ? host.endsWith(name.substring(1)) : host.equals(name));
      };
   }

   private static String host(String text) {
      String host = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
      return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
   }

   static Condition hostname(Object value, String at, Problems problems) {
      Function<String, Boolean> matches = hostnames(value, at, problems);
      return matches == null ? null : context -> context.player() != null
         && context.player().getVirtualHost().map(host -> matches.apply(host.getHostString())).orElse(false);
   }

   /** Only the event {@code server_list} knows an address and no player. */
   static ProxyCondition hostnameForProxy(Object value, String at, Problems problems) {
      Function<String, Boolean> matches = hostnames(value, at, problems);
      return matches == null ? null : context -> matches.apply(context.value("hostname"));
   }

   static Condition onlineMode(Object value, String at, Problems problems) {
      Boolean expected = CommandValidator.toBoolean(value);
      if (expected == null) {
         problems.error(at, Text.of("diag.conditions.needsTrueFalse", "name", "online_mode", "value", String.valueOf(value)));
         return null;
      }

      return context -> context.player() != null && context.player().isOnlineMode() == expected;
   }

   // ---- how long -----------------------------------------------------------------------------------------------------

   private static final Pattern SPAN = Pattern.compile("\\s*(>=|<=|>|<)\\s*(\\S.*?)\\s*");

   private static Condition span(Object value, String name, String at, Problems problems, ToLongFunction<ConditionContext> length) {
      String text = ExtraConditions.scalar(value);
      Matcher matcher = text == null ? null : SPAN.matcher(text);
      Duration limit = matcher != null && matcher.matches() ? DurationParser.parse(matcher.group(2)) : null;
      if (limit == null) {
         problems.error(at, Text.of("diag.conditions.spanFormat", "name", name, "value", String.valueOf(value)));
         return null;
      }

      String operator = matcher.group(1);
      long millis = limit.toMillis();
      return context -> {
         long now = length.applyAsLong(context);
         return now >= 0L && ExtraConditions.compare(now, operator, millis);
      };
   }

   /** {@code online_for: "> 10m"}: how long this visit has lasted. */
   static Condition onlineFor(Object value, String at, Problems problems) {
      return span(value, "online_for", at, problems, context -> Visits.lasted(context.playerId()));
   }

   /** {@code playtime: "> 10h"}: how long all visits together have lasted, this one too. */
   static Condition playtime(Object value, String at, Problems problems) {
      return span(value, "playtime", at, problems, context -> Visits.playtime(context.playerId()));
   }

   // ---- what goes on in their game ------------------------------------------------------------------------------------

   /** {@code afk: "> 10m"}, or {@code true} for longer than the usual time. Of whom nothing is known, nobody says that they are away. */
   static Condition afk(Object value, String at, Problems problems) {
      Boolean usual = CommandValidator.toBoolean(value);
      String usually = (Boolean.TRUE.equals(usual) ? "> " : "<= ") + DurationParser.write(Wants.AWAY_AFTER);
      return span(usual == null ? value : usually, "afk", at, problems, context -> context.player() == null ? 0L : Math.max(0L, Screens.all().idleMillis(context.player())));
   }

   /** {@code world: the_nether} or a list. Unknown until the server has said it: then none matches. */
   static Condition world(Object value, String at, Problems problems) {
      List<String> texts = ExtraConditions.texts(value, "world", at, problems);
      if (texts == null) {
         return null;
      }

      List<String> names = texts.stream().map(text -> worldName(text.trim().toLowerCase(Locale.ROOT).replace(' ', '_'))).toList();
      return context -> {
         String world = context.player() == null ? null : Screens.all().world(context.player());
         return world != null && (names.contains(world) || names.contains(world.substring(world.indexOf(':') + 1)));
      };
   }

   private static String worldName(String name) {
      return switch (name) {
         case "nether" -> "the_nether";
         case "end" -> "the_end";
         default -> name;
      };
   }

   /** {@code game_mode: creative} or a list. */
   static Condition gameMode(Object value, String at, Problems problems) {
      List<String> texts = ExtraConditions.texts(value, "game_mode", at, problems);
      if (texts == null) {
         return null;
      }

      List<String> modes = texts.stream().map(text -> text.trim().toLowerCase(Locale.ROOT)).toList();
      for (String mode : modes) {
         if (!Screens.MODES.contains(mode)) {
            problems.error(at, Text.of("diag.conditions.gameMode", "value", mode, "valid", String.join(", ", Screens.MODES)));
            return null;
         }
      }
      return context -> context.player() != null && modes.contains(String.valueOf(Screens.all().gameMode(context.player())));
   }

   private static final Pattern HEALTH = Pattern.compile("\\s*(>=|<=|>|<)\\s*(\\d{1,6}(?:\\.\\d{1,3})?)\\s*");

   /** {@code health: "< 6"}: two for each heart. */
   static Condition health(Object value, String at, Problems problems) {
      String text = ExtraConditions.scalar(value);
      Matcher matcher = text == null ? null : HEALTH.matcher(text);
      if (matcher == null || !matcher.matches()) {
         problems.error(at, Text.of("diag.conditions.healthFormat", "value", String.valueOf(value)));
         return null;
      }

      String operator = matcher.group(1);
      double limit = Double.parseDouble(matcher.group(2));
      return context -> {
         float health = context.player() == null ? -1.0F : Screens.all().health(context.player());
         return health >= 0.0F && ExtraConditions.compare(Double.compare(health, limit), operator, 0);
      };
   }

   // ---- date ---------------------------------------------------------------------------------------------------------

   /** {@code date: "12-24 - 12-26"} and what else {@link Dates} reads, one or a list; a time zone may stand at the end. */
   private static BooleanSupplier date(Object value, String at, Problems problems) {
      List<Dates> all = new ArrayList<>();
      ZoneId zone = null;
      for (Object item : value instanceof List<?> list ? list : java.util.Collections.singletonList(value)) {
         String text = ExtraConditions.scalar(item);
         int last = text == null ? -1 : text.lastIndexOf(' ');
         if (last > 0 && Character.isLetter(text.charAt(last + 1)) && !text.endsWith(" last")) {
            try {
               zone = ZoneId.of(text.substring(last + 1));
               text = text.substring(0, last).trim();
            } catch (DateTimeException e) {
               // reported below, with the rest
            }
         }

         Dates dates = text == null ? null : Dates.parse(text);
         if (dates == null) {
            problems.error(at, Text.of("diag.conditions.dateFormat", "value", String.valueOf(item)));
            return null;
         }

         all.add(dates);
      }

      if (all.isEmpty()) {
         problems.error(at, Text.of("diag.conditions.dateFormat", "value", String.valueOf(value)));
         return null;
      }

      ZoneId where = zone;
      return ExtraConditions.oncePerSecond(clock -> {
         java.time.LocalDate today = ZonedDateTime.now(where == null ? clock : clock.withZone(where)).toLocalDate();
         return all.stream().anyMatch(dates -> dates.holds(today));
      });
   }

   static Condition dateForPlayer(Object value, String at, Problems problems) {
      BooleanSupplier check = date(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   static ProxyCondition dateForProxy(Object value, String at, Problems problems) {
      BooleanSupplier check = date(value, at, problems);
      return check == null ? null : context -> check.getAsBoolean();
   }

   // ---- the network --------------------------------------------------------------------------------------------------

   private static Predicate global(Object value, String at, Problems problems) {
      ConditionParser.Variable variable = ConditionParser.variable(value, at, problems);
      return variable == null ? null : () -> variable.holds(Globals.all().get(variable.name()));
   }

   @FunctionalInterface
   private interface Predicate {
      boolean holds();
   }

   /** {@code global: "event = open"}: a variable of the network, written like {@code var}. */
   static Condition globalForPlayer(Object value, String at, Problems problems) {
      Predicate check = global(value, at, problems);
      return check == null ? null : context -> check.holds();
   }

   static ProxyCondition globalForProxy(Object value, String at, Problems problems) {
      Predicate check = global(value, at, problems);
      return check == null ? null : context -> check.holds();
   }

   /** {@code online: Alex} or a list: one of them is on the network. A player hidden by a vanish plugin is not given away. */
   private static Predicate online(Object value, String at, Problems problems) {
      List<String> names = ExtraConditions.texts(value, "online", at, problems);
      if (names == null) {
         return null;
      }

      BooleanSupplier check = ExtraConditions.oncePerSecond(clock ->
         everybody.get().stream().anyMatch(player -> names.stream().anyMatch(player.getUsername()::equalsIgnoreCase) && !HiddenPlayers.hides(player)));
      return check::getAsBoolean;
   }

   static Condition onlineForPlayer(Object value, String at, Problems problems) {
      Predicate check = online(value, at, problems);
      return check == null ? null : context -> check.holds();
   }

   static ProxyCondition onlineForProxy(Object value, String at, Problems problems) {
      Predicate check = online(value, at, problems);
      return check == null ? null : context -> check.holds();
   }

   /** By permission: whether somebody who has it is there. Asking a thousand players takes time, so once a second for all who ask. */
   private static final Map<String, BooleanSupplier> HOLDERS = new ConcurrentHashMap<>();

   /** {@code online_with: network.staff} or a list: somebody with that permission is on the network, hidden players apart. */
   private static Predicate onlineWith(Object value, String at, Problems problems) {
      List<String> nodes = ExtraConditions.texts(value, "online_with", at, problems);
      return nodes == null ? null : () -> nodes.stream().anyMatch(node -> HOLDERS.computeIfAbsent(node, one -> ExtraConditions.oncePerSecond(clock ->
         everybody.get().stream().anyMatch(player -> player.hasPermission(one) && !HiddenPlayers.hides(player)))).getAsBoolean());
   }

   static Condition onlineWithForPlayer(Object value, String at, Problems problems) {
      Predicate check = onlineWith(value, at, problems);
      return check == null ? null : context -> check.holds();
   }

   static ProxyCondition onlineWithForProxy(Object value, String at, Problems problems) {
      Predicate check = onlineWith(value, at, problems);
      return check == null ? null : context -> check.holds();
   }
}
