package com.bachcter.velocityconduit.registry;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.bachcter.velocityconduit.VelocityConduit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The {@code %name%} placeholders a message can use, as an immutable registry like the others (M13F Gate A): built once
 * (built-ins plus what integrations declare), then only read.
 *
 * <p>A value is always plain text. It is resolved only for the names a text actually contains, is cut to
 * {@link #MAX_VALUE_LENGTH}, and a resolver that throws gives an empty value, so a faulty provider cannot break a
 * message. Callers insert values as literal text, never as formatting.
 */
public final class PlaceholderRegistry {
   public static final int MAX_VALUE_LENGTH = 1_000;
   /** {@code MAX_TOKENS} bounds how many distinct tokens one text can make the registry resolve. */
   public static final int MAX_TOKENS = 1_000;
   public static final int MAX_ARGUMENT_LENGTH = 64;
   private static final Pattern TOKEN = Pattern.compile("%([A-Za-z0-9_]+)(?::([A-Za-z0-9_.-]{1," + MAX_ARGUMENT_LENGTH + "}))?%");
   private static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,64}");
   private static final PlaceholderRegistry BUILT_IN = builtInBuilder().build();

   /** Whether a placeholder needs a player or only the proxy. */
   public enum Scope { PLAYER, PROXY }

   /** Produces a value; {@code player} is null for a PROXY placeholder used with no player. */
   @FunctionalInterface
   public interface Resolver {
      String resolve(Player player) throws Exception;
   }

   /** Produces a value for a placeholder written {@code %name:argument%}; the argument is 1-64 of A-Z a-z 0-9 _ . - */
   @FunctionalInterface
   public interface ArgResolver {
      String resolve(Player player, String argument) throws Exception;
   }

   /** One {@code %name%} or {@code %name:argument%} found in a text. */
   public record Reference(String name, String argument) {
   }

   /**
    * @param requires      the id of the integration the value comes from, or empty for a built-in; the value is empty text
    *                      while that integration is not active
    * @param parameterised true when it is written {@code %name:argument%}; a plain {@code %name%} (or an argument on a
    *                      plain placeholder) is then left as written
    * @param label         M40c: what it is, in a few words, translated as {@code registry.placeholder.<name>.label}
    * @param sample        M40c: what the value can look like (not translated)
    */
   public record Entry(String name, Scope scope, String description, String requires, ArgResolver resolver, boolean parameterised, String example,
                       boolean outside, String label, String sample) {
      public Entry(String name, Scope scope, String description, String requires, ArgResolver resolver, boolean parameterised) {
         this(name, scope, description, requires, resolver, parameterised, "", false, "", "");
      }

      public Entry(String name, Scope scope, String description, String requires, ArgResolver resolver, boolean parameterised, String example) {
         this(name, scope, description, requires, resolver, parameterised, example, false, "", "");
      }

      public Entry {
         if (name == null || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("placeholder name must be 1-64 of a-z, 0-9 and _: " + name);
         }

         if (scope == null || resolver == null) {
            throw new IllegalArgumentException("placeholder '" + name + "' needs a scope and a resolver");
         }

         description = description == null ? "" : description;
         requires = requires == null ? "" : requires.trim().toLowerCase(java.util.Locale.ROOT);
         example = example == null ? "" : example.strip();
         label = label == null ? "" : label.strip();
         sample = sample == null ? "" : sample.strip();
      }

      public Entry(String name, Scope scope, String description, Resolver resolver) {
         this(name, scope, description, "", (player, argument) -> resolver.resolve(player), false);
      }

      /** A placeholder written {@code %name:argument%}. */
      public static Entry parameterised(String name, Scope scope, String description, ArgResolver resolver) {
         return new Entry(name, scope, description, "", resolver, true);
      }

      public Entry requiring(String integrationId) {
         return new Entry(this.name, this.scope, this.description, integrationId, this.resolver, this.parameterised, this.example, this.outside, this.label, this.sample);
      }

      /** The same placeholder with its resolver wrapped (the manager uses it to guard and gate an integration's value). */
      public Entry around(java.util.function.UnaryOperator<ArgResolver> wrapper) {
         return new Entry(this.name, this.scope, this.description, this.requires, wrapper.apply(this.resolver), this.parameterised, this.example, this.outside, this.label, this.sample);
      }

      /** M17c: a copy with its documented example (a message line that uses it, not translated). */
      public Entry withExample(String yaml) {
         return new Entry(this.name, this.scope, this.description, this.requires, this.resolver, this.parameterised, yaml, this.outside, this.label, this.sample);
      }

      /**
       * M40c: a copy with what the message tools' Insert list shows for it: a few words and what the value can look like.
       * Without them the list shows the description.
       */
      public Entry called(String words, String looksLike) {
         return new Entry(this.name, this.scope, this.description, this.requires, this.resolver, this.parameterised, this.example, this.outside, words, looksLike);
      }

      /**
       * M32c: a copy whose value comes from outside VelocityConduit (another plugin's placeholder), so anything may be
       * in it: a console command refuses it when it holds whitespace, as it does a value the player's client sends.
       */
      public Entry fromOutside() {
         return new Entry(this.name, this.scope, this.description, this.requires, this.resolver, this.parameterised, this.example, true, this.label, this.sample);
      }

      /** The value as safe plain text: never null, never longer than the limit, empty when the resolver fails. */
      public String value(Player player) {
         return this.value(player, null);
      }

      public String value(Player player, String argument) {
         try {
            String value = this.resolver.resolve(player, argument);
            if (value == null) {
               return "";
            }

            return cut(value);
         } catch (Exception | LinkageError e) {
            return "";
         }
      }
   }

   /** The text as far as {@link #MAX_VALUE_LENGTH}, for every value that comes from outside. A pair that makes one sign is not torn apart. */
   public static String cut(String text) {
      if (text.length() <= MAX_VALUE_LENGTH) {
         return text;
      }

      return text.substring(0, Character.isHighSurrogate(text.charAt(MAX_VALUE_LENGTH - 1)) ? MAX_VALUE_LENGTH - 1 : MAX_VALUE_LENGTH);
   }

   private final Map<String, Entry> entries;

   private PlaceholderRegistry(Map<String, Entry> entries) {
      this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
   }

   public static Builder builder() {
      return new Builder();
   }

   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   /** The shared instance holding only the built-ins; used when no plugin instance has built a set yet (tests, tools). */
   public static PlaceholderRegistry builtIn() {
      return BUILT_IN;
   }

   public Entry find(String name) {
      return this.entries.get(name);
   }

   public boolean isKnown(String name) {
      return this.entries.containsKey(name);
   }

   public Set<String> names() {
      return this.entries.keySet();
   }

   public Collection<Entry> all() {
      return this.entries.values();
   }

   /** True when {@code name} is known and needs a player (so a trigger without a player cannot fill it). */
   public boolean needsPlayer(String name) {
      Entry entry = this.entries.get(name);
      return entry != null && entry.scope() == Scope.PLAYER;
   }

   /**
    * The {@code %name%} tokens of {@code text} that can be filled in this context, with their values. With no player
    * only PROXY placeholders qualify. Only names the text contains are resolved.
    */
   public Map<String, String> valuesIn(String text, Player player) {
      Map<String, String> values = new LinkedHashMap<>();
      if (text == null || text.indexOf('%') < 0) {
         return values;
      }

      Matcher matcher = TOKEN.matcher(text);
      while (matcher.find() && values.size() < MAX_TOKENS) {
         String token = matcher.group();
         String argument = matcher.group(2);
         Entry entry = this.entries.get(matcher.group(1));
         if (entry != null && entry.parameterised() == (argument != null) && (player != null || entry.scope() == Scope.PROXY) && !values.containsKey(token)) {
            values.put(token, entry.value(player, argument));
         }
      }

      return values;
   }

   /**
    * M27c: placeholders whose value the player's client sends, or the player wrote earlier (a variable): anything may
    * be in them. A console command refuses one that holds whitespace.
    */
   public static final java.util.Set<String> CLIENT_SUPPLIED = java.util.Set.of(
      "var", "global", "player_locale", "proxy_client_brand", "proxy_virtual_host", "proxy_mods");

   public static boolean clientSupplied(String name) {
      return name != null && CLIENT_SUPPLIED.contains(name);
   }

   /**
    * Whether a placeholder's value may hold anything: one the client sends or the player wrote ({@link #clientSupplied}),
    * or (M32c) one another plugin supplies ({@link Entry#fromOutside}). A console command refuses such a value when it
    * holds whitespace.
    */
   public boolean outsideText(String name) {
      if (clientSupplied(name)) {
         return true;
      }

      Entry entry = name == null ? null : this.entries.get(name);
      return entry != null && entry.outside();
   }

   /** M27b: the pattern of a {@code %name%} or {@code %name:argument%} token. */
   public static Pattern tokenPattern() {
      return TOKEN;
   }

   /** Every {@code %name%} and {@code %name:argument%} in a text, in order, whether or not the name is known. */
   public static List<Reference> references(String text) {
      List<Reference> found = new ArrayList<>();
      if (text != null) {
         Matcher matcher = TOKEN.matcher(text);
         while (matcher.find()) {
            found.add(new Reference(matcher.group(1), matcher.group(2)));
         }
      }

      return found;
   }

   /** Replaces every fillable token in one pass, so a value is never searched again for tokens. */
   public String replace(String text, Player player) {
      Map<String, String> values = this.valuesIn(text, player);
      if (values.isEmpty()) {
         return text;
      }

      Matcher matcher = TOKEN.matcher(text);
      StringBuilder out = new StringBuilder();
      while (matcher.find()) {
         String value = values.get(matcher.group());
         matcher.appendReplacement(out, Matcher.quoteReplacement(value == null ? matcher.group() : value));
      }

      matcher.appendTail(out);
      return out.toString();
   }

   /** Collects registrations; {@link #build()} rejects a duplicate name. */
   public static final class Builder {
      private final List<Entry> collected = new ArrayList<>();

      public Builder add(Entry entry) {
         this.collected.add(entry);
         return this;
      }

      public Builder addBuiltIns() {
         this.add(new Entry("player_name", Scope.PLAYER, "the player's name", Player::getUsername).withExample("message: \"Hello, %player_name%!\"").called("The player's name", "Alex"));
         this.add(new Entry("player_id", Scope.PLAYER, "the player's UUID", player -> player.getUniqueId().toString()).withExample("message: \"Your id is %player_id%\"").called("The player's UUID", "5ac1a2b3-…"));
         this.add(new Entry("player_ping", Scope.PLAYER, "the player's ping in milliseconds", player -> String.valueOf(player.getPing())).withExample("message: \"Your ping is %player_ping%ms\"").called("Their ping", "34"));
         this.add(new Entry("proxy_total_players", Scope.PROXY, "players online on the whole proxy",
            player -> String.valueOf(VelocityConduit.instance.getProxy().getPlayerCount())).withExample("message: \"%proxy_total_players% players online\"").called("Players on the network", "128"));
         this.add(new Entry("server_name", Scope.PLAYER, "the server the player is on",
            player -> player.getCurrentServer().isPresent() ? ((ServerConnection)player.getCurrentServer().get()).getServerInfo().getName() : "Unknown").withExample("message: \"You are on %server_name%\"").called("Their server", "lobby"));
         this.add(new Entry("server_online_players", Scope.PLAYER, "players online on the player's server",
            player -> player.getCurrentServer().isPresent()
               ? String.valueOf(((ServerConnection)player.getCurrentServer().get()).getServer().getPlayersConnected().size()) : "0").withExample("message: \"%server_online_players% players on this server\"").called("Players on their server", "42"));
         // M17F: a player's variable; empty when it is not set.
         this.add(Entry.parameterised("var", Scope.PLAYER, "a variable of the player, written %var:visits%",
            (player, name) -> {
               String value = com.bachcter.velocityconduit.state.PlayerVars.get(player.getUniqueId(), name);
               return value == null ? "" : value;
            }).withExample("message: \"You have been here %var:visits% times\"").called("One of their variables", "3"));
         // M43d: a variable of the whole network
         this.add(Entry.parameterised("global", Scope.PROXY, "a variable of the network, set by set_global, written %global:record%",
            (player, name) -> {
               String value = com.bachcter.velocityconduit.state.Globals.all().get(name);
               return value == null ? "" : value;
            }).withExample("message: \"The record is %global:record%\"").called("One of the network's variables", "42"));
         // M17F: the proxy's clock, a random number and the client's language.
         this.add(new Entry("time", Scope.PROXY, "the proxy's time of day, 21:05",
            player -> Clocks.format("time")).withExample("message: \"It is %time% on the server\"").called("The time", "21:05"));
         this.add(new Entry("date", Scope.PROXY, "the proxy's date, 2026-11-10",
            player -> Clocks.format("date")).withExample("message: \"Today is %date%\"").called("The date", "2026-12-25"));
         this.add(Entry.parameterised("datetime", Scope.PROXY, "the proxy's date or time in a style: time, seconds, 12h, date, dmy, mdy or full",
            (player, style) -> Clocks.format(style)).withExample("message: \"Server time: %datetime:12h%\"").called("The date or time, in a style", "9:05 PM"));
         this.add(Entry.parameterised("random", Scope.PROXY, "a whole number between two numbers, both included, written %random:1-100%",
            (player, range) -> Clocks.random(range)).withExample("message: \"You rolled %random:1-6%\"").called("A random number", "42"));
         this.add(new Entry("player_locale", Scope.PLAYER, "the language the player's client uses, vi_vn",
            player -> player.getEffectiveLocale() == null ? "" : player.getEffectiveLocale().toString().toLowerCase(java.util.Locale.ROOT))
            .withExample("message: \"Your client language: %player_locale%\"").called("Their language", "en_us"));
         // M17F.2: how often the player ran a trigger, and how long the proxy has run.
         this.add(Entry.parameterised("run_count", Scope.PLAYER, "how often the player ran a trigger with max_times or cooldown, written %run_count:daily-reward%",
            (player, trigger) -> {
               com.bachcter.velocityconduit.state.StateStore store = com.bachcter.velocityconduit.state.PlayerVars.store();
               return store == null ? "0" : String.valueOf(store.runCount(player.getUniqueId(), trigger.toLowerCase(java.util.Locale.ROOT)));
            }).withExample("message: \"Daily rewards claimed: %run_count:daily-reward%\"").called("How often they ran a trigger", "3"));
         // M43e: how long the player has been here
         this.add(new Entry("online_for", Scope.PLAYER, "how long the player's visit has lasted, 1h 5m",
            player -> length(com.bachcter.velocityconduit.state.Visits.lasted(player.getUniqueId())))
            .withExample("message: \"You have been online for %online_for%\"").called("How long they have been online", "1h 5m"));
         this.add(new Entry("playtime", Scope.PLAYER, "how long all visits of the player have lasted together, 3d 4h",
            player -> length(com.bachcter.velocityconduit.state.Visits.playtime(player.getUniqueId())))
            .withExample("message: \"You have played for %playtime%\"").called("How long they have played in all", "3d 4h"));
         this.add(new Entry("proxy_uptime", Scope.PROXY, "how long the proxy has run, 3h 12m",
            player -> Clocks.uptime()).withExample("message: \"The network has been up for %proxy_uptime%\"").called("How long the network has been up", "3h 12m"));
         return this;
      }

      private static String length(long millis) {
         return millis < 0L ? "" : Clocks.span(millis);
      }

      public PlaceholderRegistry build() {
         Map<String, Entry> map = new LinkedHashMap<>();
         for (Entry entry : this.collected) {
            if (map.putIfAbsent(entry.name(), entry) != null) {
               throw new IllegalStateException("duplicate placeholder '" + entry.name() + "'");
            }
         }

         return new PlaceholderRegistry(map);
      }
   }
}
