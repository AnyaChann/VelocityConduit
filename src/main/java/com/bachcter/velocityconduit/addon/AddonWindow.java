package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.ActionBuilder;
import com.bachcter.velocityconduit.api.ActionRunner;
import com.bachcter.velocityconduit.api.ConditionBuilder;
import com.bachcter.velocityconduit.api.ConditionCheck;
import com.bachcter.velocityconduit.api.ConditionValue;
import com.bachcter.velocityconduit.api.ConduitEvent;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.EventBuilder;
import com.bachcter.velocityconduit.api.PlaceholderBuilder;
import com.bachcter.velocityconduit.api.PlaceholderResolver;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * M32a/M32c: the registration window. Open from VelocityConduit's {@code PostOrder.FIRST} start-up handler until its
 * {@code PostOrder.LAST} one closes it, before the registries are built. Hands each plugin one {@link ConduitRegistrar},
 * whose builders check a declaration at once (so the plugin's developer sees a mistake when writing it) and keep it in
 * the plugin's {@link AddonIntegration}. Thread-safe.
 */
final class AddonWindow {
   /** How a plugin's name, and an event value's name, may be written (before the namespace is put in front). */
   private static final Pattern NAME = Pattern.compile("[a-z0-9_]+");
   /** The longest full name: {@code <namespace>_<name>}. */
   static final int MAX_FULL_NAME = 64;
   /** Namespaces that belong to built-in integrations. */
   private static final Set<String> RESERVED = Set.of("proxy", "veloauth");

   /** Hands a fired plugin event to the trigger runtime (the API service does it). */
   @FunctionalInterface
   interface Firing {
      boolean fire(AddonIntegration addon, AddonIntegration.EventDecl event, Player player, Map<String, String> values);
   }

   private final Function<Object, Optional<String>> pluginIdOf;
   private final String selfId;
   private final Map<String, Registrar> registrars = new LinkedHashMap<>();
   private final LongSupplier nanos;
   private volatile Function<String, ApiService.PluginInfo> describe = id -> new ApiService.PluginInfo(id, "");
   private volatile Firing firing = (addon, event, player, values) -> false;
   private boolean open = true;

   /**
    * @param pluginIdOf the Velocity plugin id of a plugin's main instance, or empty when Velocity does not know it
    * @param selfId     VelocityConduit's own id, which cannot register into itself
    */
   AddonWindow(Function<Object, Optional<String>> pluginIdOf, String selfId, LongSupplier nanos) {
      this.pluginIdOf = Objects.requireNonNull(pluginIdOf, "pluginIdOf");
      this.selfId = Objects.requireNonNull(selfId, "selfId");
      this.nanos = Objects.requireNonNull(nanos, "nanos");
   }

   void describeWith(Function<String, ApiService.PluginInfo> describe) {
      this.describe = Objects.requireNonNull(describe, "describe");
   }

   void fireWith(Firing firing) {
      this.firing = Objects.requireNonNull(firing, "firing");
   }

   synchronized ConduitRegistrar registrar(Object plugin) {
      Objects.requireNonNull(plugin, "plugin");
      this.requireOpen();
      String id = this.idOf(plugin);
      Registrar registrar = this.registrars.get(id);
      if (registrar == null) {
         ApiService.PluginInfo info = this.describe.apply(id);
         registrar = new Registrar(new AddonIntegration(id, namespaceOf(id), info == null ? id : info.name(), info == null ? "" : info.version(), this.nanos));
         this.registrars.put(id, registrar);
      }

      return registrar;
   }

   private void requireOpen() {
      if (!this.open) {
         throw new IllegalStateException(
            "VelocityConduit's registration window has closed: call registrar() during ProxyInitializeEvent, from a handler at any"
               + " order but PostOrder.LAST, or from your plugin's constructor"
         );
      }
   }

   /**
    * The Velocity id of a plugin's main instance.
    *
    * @throws IllegalArgumentException when Velocity does not know it as a plugin, it is VelocityConduit itself, or its
    *                                  namespace belongs to a built-in integration
    */
   String idOf(Object plugin) {
      Objects.requireNonNull(plugin, "plugin");
      Optional<String> found = this.pluginIdOf.apply(plugin);
      if (found.isEmpty()) {
         throw new IllegalArgumentException("not a plugin instance Velocity knows: pass your plugin's main instance (this), not "
            + plugin.getClass().getName());
      }

      String id = found.get();
      if (id.equals(this.selfId)) {
         throw new IllegalArgumentException("VelocityConduit does not use its own API");
      }

      if (RESERVED.contains(namespaceOf(id))) {
         throw new IllegalArgumentException("the namespace '" + namespaceOf(id) + "' belongs to one of VelocityConduit's own integrations");
      }

      return id;
   }

   synchronized void close() {
      this.open = false;
   }

   synchronized boolean isOpen() {
      return this.open;
   }

   /** The ids of the plugins that asked for a registrar, in the order they first asked. */
   synchronized List<String> plugins() {
      return List.copyOf(this.registrars.keySet());
   }

   /** M32c: the plugins that asked for a registrar, as integrations, in the order they first asked. */
   synchronized List<AddonIntegration> addons() {
      List<AddonIntegration> addons = new ArrayList<>();
      this.registrars.values().forEach(registrar -> addons.add(registrar.addon));
      return List.copyOf(addons);
   }

   /** A plugin id as a name prefix: Velocity ids are {@code [a-z][a-z0-9-_]*}, and a {@code -} cannot be part of a name. */
   static String namespaceOf(String pluginId) {
      return pluginId.replace('-', '_');
   }

   // ---------------------------------------------------------------- one plugin's handle and its builders

   final class Registrar implements ConduitRegistrar {
      private final AddonIntegration addon;

      private Registrar(AddonIntegration addon) {
         this.addon = addon;
      }

      @Override
      public String pluginId() {
         return this.addon.pluginId();
      }

      @Override
      public String namespace() {
         return this.addon.id();
      }

      @Override
      public boolean isOpen() {
         return AddonWindow.this.isOpen();
      }

      @Override
      public EventBuilder event(String name) {
         return new Events(this.fullName(name));
      }

      @Override
      public PlaceholderBuilder placeholder(String name, PlaceholderResolver resolver) {
         return new Placeholders(this.fullName(name), Objects.requireNonNull(resolver, "resolver"));
      }

      @Override
      public ConditionBuilder condition(String name, ConditionValue kind, ConditionCheck check) {
         return new Conditions(this.fullName(name), Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(check, "check"));
      }

      @Override
      public ActionBuilder action(String name, ActionRunner runner) {
         return new Actions(this.fullName(name), Objects.requireNonNull(runner, "runner"));
      }

      /** {@code <namespace>_<name>}, checked. */
      private String fullName(String name) {
         Objects.requireNonNull(name, "name");
         if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("'" + name + "' is not a name: lower case letters, digits and _");
         }

         String full = this.addon.id() + "_" + name;
         if (full.length() > MAX_FULL_NAME) {
            throw new IllegalArgumentException("'" + full + "' is longer than " + MAX_FULL_NAME + " characters");
         }

         return full;
      }

      /** Checks the window, the limit and the text, then reserves the names; throws without reserving anything. */
      private void claim(List<String> fullNames, Class<?> kind, int max, String what, String... required) {
         synchronized (AddonWindow.this) {
            AddonWindow.this.requireOpen();
            for (String text : required) {
               if (text == null || text.isBlank()) {
                  throw new IllegalArgumentException(what + " needs its text and an example (shown(...) and example(...))");
               }
            }

            if (this.addon.count(kind) >= max) {
               throw new IllegalArgumentException("a plugin declares at most " + max + " " + what + "s");
            }

            for (int index = 0; index < fullNames.size(); index++) {
               String full = fullNames.get(index);
               if (fullNames.subList(0, index).contains(full) || !this.addon.reserve(full)) {
                  for (String done : fullNames.subList(0, index)) {
                     // only names this call reserved are given back
                     this.addon.release(done);
                  }

                  throw new IllegalArgumentException("'" + full + "' is already used by this plugin");
               }
            }
         }
      }

      @Override
      public String toString() {
         return "ConduitRegistrar[" + this.addon.pluginId() + "]";
      }

      private final class Events implements EventBuilder {
         private final String id;
         private final Map<String, String> values = new LinkedHashMap<>();
         private boolean proxy;
         private String label;
         private String description;
         private String example;

         private Events(String id) {
            this.id = id;
         }

         @Override
         public EventBuilder forProxy() {
            this.proxy = true;
            return this;
         }

         @Override
         public EventBuilder shown(String label, String description) {
            this.label = label;
            this.description = description;
            return this;
         }

         @Override
         public EventBuilder values(String... names) {
            for (String name : names) {
               Objects.requireNonNull(name, "value name");
               if (!NAME.matcher(name).matches()) {
                  throw new IllegalArgumentException("'" + name + "' is not a value name: lower case letters, digits and _");
               }

               String full = Registrar.this.addon.id() + "_" + name;
               if (full.length() > MAX_FULL_NAME) {
                  throw new IllegalArgumentException("'" + full + "' is longer than " + MAX_FULL_NAME + " characters");
               }

               this.values.put(name, full);
            }

            if (this.values.size() > MAX_VALUES_PER_EVENT) {
               throw new IllegalArgumentException("an event fills at most " + MAX_VALUES_PER_EVENT + " values");
            }

            return this;
         }

         @Override
         public EventBuilder example(String yaml) {
            this.example = yaml;
            return this;
         }

         @Override
         public ConduitEvent register() {
            List<String> names = new ArrayList<>();
            names.add(this.id);
            names.addAll(this.values.values());
            Registrar.this.claim(names, AddonIntegration.EventDecl.class, MAX_EVENTS, "event", this.label, this.description, this.example);
            TriggerType tag;
            try {
               tag = TriggerType.bindPluginEvent(this.id);
            } catch (IllegalStateException full) {
               names.forEach(Registrar.this.addon::release);
               throw full;
            }

            AddonIntegration.EventDecl decl = new AddonIntegration.EventDecl(this.id, this.proxy, this.label.strip(), this.description.strip(),
               java.util.Collections.unmodifiableMap(new LinkedHashMap<>(this.values)), this.example, tag);
            Registrar.this.addon.add(decl);
            return new Event(Registrar.this.addon, decl);
         }
      }

      private final class Placeholders implements PlaceholderBuilder {
         private final String id;
         private final PlaceholderResolver resolver;
         private boolean argument;
         private boolean withoutPlayer;
         private String description;
         private String example;

         private Placeholders(String id, PlaceholderResolver resolver) {
            this.id = id;
            this.resolver = resolver;
         }

         @Override
         public PlaceholderBuilder withArgument() {
            this.argument = true;
            return this;
         }

         @Override
         public PlaceholderBuilder withoutPlayer() {
            this.withoutPlayer = true;
            return this;
         }

         @Override
         public PlaceholderBuilder shown(String description) {
            this.description = description;
            return this;
         }

         @Override
         public PlaceholderBuilder example(String yaml) {
            this.example = yaml;
            return this;
         }

         @Override
         public void register() {
            Registrar.this.claim(List.of(this.id), AddonIntegration.PlaceholderDecl.class, MAX_PLACEHOLDERS, "placeholder", this.description, this.example);
            Registrar.this.addon.add(new AddonIntegration.PlaceholderDecl(this.id, this.resolver, this.argument, this.withoutPlayer,
               this.description.strip(), this.example));
         }
      }

      /** M32d: one action; its field keys may not be {@code type} or {@code delay}, which an action entry reads itself. */
      private final class Actions implements ActionBuilder {
         private final String id;
         private final ActionRunner runner;
         private final List<AddonIntegration.FieldDecl> fields = new ArrayList<>();
         private boolean withoutPlayer;
         private String label;
         private String description;
         private String example;

         private Actions(String id, ActionRunner runner) {
            this.id = id;
            this.runner = runner;
         }

         @Override
         public ActionBuilder field(String key, String help) {
            return this.add(key, help, true);
         }

         @Override
         public ActionBuilder optionalField(String key, String help) {
            return this.add(key, help, false);
         }

         private ActionBuilder add(String key, String help, boolean required) {
            Objects.requireNonNull(key, "key");
            if (!NAME.matcher(key).matches() || key.equals("type") || key.equals("delay")) {
               throw new IllegalArgumentException("'" + key + "' is not a field name: lower case letters, digits and _, not type or delay");
            }

            if (this.fields.stream().anyMatch(field -> field.key().equals(key))) {
               throw new IllegalArgumentException("the field '" + key + "' is declared twice");
            }

            if (this.fields.size() >= MAX_FIELDS_PER_ACTION) {
               throw new IllegalArgumentException("an action has at most " + MAX_FIELDS_PER_ACTION + " fields");
            }

            this.fields.add(new AddonIntegration.FieldDecl(key, help == null ? "" : help.strip(), required));
            return this;
         }

         @Override
         public ActionBuilder withoutPlayer() {
            this.withoutPlayer = true;
            return this;
         }

         @Override
         public ActionBuilder shown(String label, String description) {
            this.label = label;
            this.description = description;
            return this;
         }

         @Override
         public ActionBuilder example(String yaml) {
            this.example = yaml;
            return this;
         }

         @Override
         public void register() {
            Registrar.this.claim(List.of(this.id), AddonIntegration.ActionDecl.class, MAX_ACTIONS, "action", this.label, this.description, this.example);
            Registrar.this.addon.add(new AddonIntegration.ActionDecl(this.id, this.runner, List.copyOf(this.fields), this.withoutPlayer,
               this.label.strip(), this.description.strip(), this.example));
         }
      }

      private final class Conditions implements ConditionBuilder {
         private final String id;
         private final ConditionValue kind;
         private final ConditionCheck check;
         private String label;
         private String negatedLabel;
         private String help;
         private String example;

         private Conditions(String id, ConditionValue kind, ConditionCheck check) {
            this.id = id;
            this.kind = kind;
            this.check = check;
         }

         @Override
         public ConditionBuilder labels(String label, String negatedLabel) {
            this.label = label;
            this.negatedLabel = negatedLabel;
            return this;
         }

         @Override
         public ConditionBuilder shown(String help) {
            this.help = help;
            return this;
         }

         @Override
         public ConditionBuilder example(String yaml) {
            this.example = yaml;
            return this;
         }

         @Override
         public void register() {
            Registrar.this.claim(List.of(this.id), AddonIntegration.ConditionDecl.class, MAX_CONDITIONS, "condition",
               this.label, this.negatedLabel, this.help, this.example);
            Registrar.this.addon.add(new AddonIntegration.ConditionDecl(this.id, this.kind, this.check, this.label.strip(), this.negatedLabel.strip(),
               this.help.strip(), this.example));
         }
      }
   }

   // ---------------------------------------------------------------- a declared event, for the plugin to fire

   private final class Event implements ConduitEvent {
      private final AddonIntegration addon;
      private final AddonIntegration.EventDecl decl;

      private Event(AddonIntegration addon, AddonIntegration.EventDecl decl) {
         this.addon = addon;
         this.decl = decl;
      }

      @Override
      public String id() {
         return this.decl.id();
      }

      @Override
      public boolean forProxy() {
         return this.decl.proxy();
      }

      @Override
      public List<String> placeholders() {
         return List.copyOf(this.decl.values().values());
      }

      @Override
      public boolean fire(Player player, Map<String, String> values) {
         if (this.decl.proxy()) {
            throw new IllegalArgumentException(this.decl.id() + " runs for the proxy: fire it with fire(values)");
         }

         Objects.requireNonNull(player, "player");
         return AddonWindow.this.firing.fire(this.addon, this.decl, player, this.filled(values));
      }

      @Override
      public boolean fire(Map<String, String> values) {
         if (!this.decl.proxy()) {
            throw new IllegalArgumentException(this.decl.id() + " runs for a player: fire it with fire(player, values)");
         }

         return AddonWindow.this.firing.fire(this.addon, this.decl, null, this.filled(values));
      }

      /** Every declared value by its full name; one left out is empty. */
      private Map<String, String> filled(Map<String, String> values) {
         Map<String, String> filled = new LinkedHashMap<>();
         this.decl.values().values().forEach(full -> filled.put(full, ""));
         if (values != null) {
            for (Map.Entry<String, String> entry : values.entrySet()) {
               String full = this.decl.values().get(entry.getKey());
               if (full == null) {
                  throw new IllegalArgumentException("'" + entry.getKey() + "' is not a value of " + this.decl.id() + " (it has " + this.decl.values().keySet() + ")");
               }

               String value = entry.getValue() == null ? "" : entry.getValue();
               if (value.length() > com.bachcter.velocityconduit.registry.PlaceholderRegistry.MAX_VALUE_LENGTH) {
                  throw new IllegalArgumentException("the value of '" + entry.getKey() + "' is longer than "
                     + com.bachcter.velocityconduit.registry.PlaceholderRegistry.MAX_VALUE_LENGTH + " characters");
               }

               filled.put(full, value);
            }
         }

         return Map.copyOf(filled);
      }

      @Override
      public String toString() {
         return "ConduitEvent[" + this.decl.id() + "]";
      }
   }
}
