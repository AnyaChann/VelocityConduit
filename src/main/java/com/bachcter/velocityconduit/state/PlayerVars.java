package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.i18n.Text;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * M17F: per-player variables, kept beside the other per-player facts (see {@link StateStore}).
 *
 * <p>A variable is a short text under a short name, set by the {@code set_var} action, read by the {@code var}
 * condition and the {@code %var:<name>%} placeholder. Values are plain text and never parsed as formatting when they
 * are shown. The rules here are pure (no store, no clock), so they are the same for every store and easy to check.
 */
public final class PlayerVars {
   /** Variable names: lower case letters, digits and '_', 1 to 32 characters. */
   public static final Pattern NAME = Pattern.compile("[a-z0-9_]{1,32}");
   /** The longest value kept, in characters. */
   public static final int MAX_VALUE = 1_000;
   /** How many variables one player may have in the shared pool (every variable no plugin claims). */
   public static final int MAX_PER_PLAYER = 200;
   /** M32b: how many variables one player may have in one plugin's pool, on top of the shared ones. */
   public static final int MAX_PER_PLUGIN = 200;
   /** The most variables read back for one player: far more than all pools together, a guard against a file made by hand. */
   static final int MAX_KEPT = 10_000;
   /**
    * M32b: the namespaces plugins claimed through the API this run. A variable whose name starts with one of them and an
    * underscore belongs to that plugin's pool (the longest when two match); every other one to the shared pool.
    */
   private static final java.util.Set<String> NAMESPACES = java.util.concurrent.ConcurrentHashMap.newKeySet();

   /** What {@code set_var} does with the value. */
   public enum Op {
      /** Stores the value as it is. */
      SET,
      /** Adds a whole number to the current value (a missing variable counts as 0). */
      ADD,
      /** Removes the variable. */
      REMOVE;

      /** The operation named in YAML, or null when the text names none. */
      public static Op parse(String text) {
         if (text == null) {
            return null;
         }

         return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "set" -> SET;
            case "add" -> ADD;
            case "remove", "unset", "delete" -> REMOVE;
            default -> null;
         };
      }
   }

   /**
    * The result of one change.
    *
    * @param ok     whether the change was made
    * @param value  the value now stored (null when removed or refused)
    * @param vars   the player's variables after the change (unchanged when refused)
    * @param reason why it was refused, or null
    */
   public record Change(boolean ok, String value, Map<String, String> vars, Text reason) {
      static Change refused(Map<String, String> vars, Text reason) {
         return new Change(false, null, vars, reason);
      }
   }

   private static volatile StateStore installed;

   private PlayerVars() {
   }

   /** The store the actions, conditions and placeholders use; set by the plugin when it starts (and by checks). */
   public static void install(StateStore store) {
      installed = store;
   }

   /** The installed store, or null before the plugin has started. */
   public static StateStore store() {
      return installed;
   }

   /** A player's variable from the installed store, or null when unknown. */
   public static String get(UUID player, String name) {
      StateStore store = installed;
      return store == null || player == null || name == null ? null : store.var(player, name);
   }

   public static boolean validName(String name) {
      return name != null && NAME.matcher(name).matches();
   }

   /** M32b: a plugin's namespace (its id, {@code -} turned into {@code _}) gets a pool of its own from now on. */
   public static void claimNamespace(String namespace) {
      if (namespace != null && !namespace.isEmpty()) {
         NAMESPACES.add(namespace);
      }
   }

   /** M32b: the namespace whose pool a variable belongs to, or null for the shared pool. */
   public static String poolOf(String name) {
      String owner = null;
      for (String namespace : NAMESPACES) {
         if (name.startsWith(namespace + "_") && (owner == null || namespace.length() > owner.length())) {
            owner = namespace;
         }
      }

      return owner;
   }

   /** Applies one change to a copy of {@code current}. Never throws; a refused change leaves {@code current} as it was. */
   public static Change apply(Map<String, String> current, String name, Op op, String value) {
      Map<String, String> vars = current == null ? Map.of() : current;
      if (!validName(name)) {
         return Change.refused(vars, Text.of("diag.playerVars.badName", "name", String.valueOf(name)));
      }

      if (op == Op.REMOVE) {
         if (!vars.containsKey(name)) {
            return new Change(true, null, vars, null);
         }

         Map<String, String> next = new HashMap<>(vars);
         next.remove(name);
         return new Change(true, null, Map.copyOf(next), null);
      }

      String stored;
      if (op == Op.ADD) {
         BigDecimal base = number(vars.get(name), true);
         BigDecimal amount = number(value == null || value.isBlank() ? "1" : value, false);
         if (base == null) {
            return Change.refused(vars, Text.of("diag.playerVars.notANumber", "name", name, "value", vars.get(name)));
         }

         if (amount == null) {
            return Change.refused(vars, Text.of("diag.playerVars.addNotANumber", "name", name, "value", String.valueOf(value)));
         }

         stored = base.add(amount).stripTrailingZeros().toPlainString();
      } else {
         stored = value == null ? "" : value;
      }

      if (stored.length() > MAX_VALUE) {
         return Change.refused(vars, Text.of("diag.playerVars.tooLong", "name", name, "max", MAX_VALUE));
      }

      if (!vars.containsKey(name)) {
         // M32b: a new variable needs room in its pool; with no plugin namespace every variable is in the shared one
         String pool = poolOf(name);
         int max = pool == null ? MAX_PER_PLAYER : MAX_PER_PLUGIN;
         long used = NAMESPACES.isEmpty() ? vars.size() : vars.keySet().stream().filter(key -> java.util.Objects.equals(poolOf(key), pool)).count();
         if (used >= max) {
            return Change.refused(vars, Text.of("diag.playerVars.tooMany", "name", name, "max", max));
         }
      }

      Map<String, String> next = new HashMap<>(vars);
      next.put(name, stored);
      return new Change(true, stored, Map.copyOf(next), null);
   }

   /** A number in the text, or null; with {@code missingIsZero} a missing value counts as 0. */
   public static BigDecimal number(String text, boolean missingIsZero) {
      if (text == null) {
         return missingIsZero ? BigDecimal.ZERO : null;
      }

      String trimmed = text.trim();
      if (!trimmed.matches("[-+]?\\d{1,18}(\\.\\d{1,9})?")) {
         return null;
      }

      return new BigDecimal(trimmed);
   }
}
