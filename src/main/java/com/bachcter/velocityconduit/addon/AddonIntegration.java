package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.ConditionCheck;
import com.bachcter.velocityconduit.api.ConditionValue;
import com.bachcter.velocityconduit.api.PlaceholderResolver;
import com.bachcter.velocityconduit.api.PlayerContext;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * M32c: one plugin that adds events, placeholders and conditions through the API, as an integration of kind ADDON. It
 * holds what the plugin declared during the registration window and contributes it to the registries like VeloAuth's
 * vocabulary (needing this integration, listed under the plugin's name). Every call into the plugin is guarded: it runs
 * only while the integration is ACTIVE, an exception or a call slower than {@link #SLOW_MILLIS} is counted against it
 * (the manager's breaker), and the caller gets a safe answer (an empty value, a condition that is not met).
 */
public final class AddonIntegration implements Integration {
   /** A call into the plugin slower than this counts as an error. */
   public static final long SLOW_MILLIS = 50L;

   /** One declared event: {@code id} is {@code <namespace>_<name>}, {@code values} the full names of its values. */
   record EventDecl(String id, boolean proxy, String label, String description, Map<String, String> values, String example, TriggerType tag) {
   }

   record PlaceholderDecl(String id, PlaceholderResolver resolver, boolean argument, boolean withoutPlayer, String description, String example) {
   }

   record ConditionDecl(String id, ConditionValue kind, ConditionCheck check, String label, String negatedLabel, String help, String example) {
   }

   private final String pluginId;
   private final String namespace;
   private final String displayName;
   private final String version;
   private final LongSupplier nanos;
   private final List<EventDecl> events = new ArrayList<>();
   private final List<PlaceholderDecl> placeholders = new ArrayList<>();
   private final List<ConditionDecl> conditions = new ArrayList<>();
   /** The full names used so far (events, their values, placeholders, conditions), so none is used twice. */
   private final Set<String> names = ConcurrentHashMap.newKeySet();
   /** Entries dropped because their example does not load. */
   private final Set<String> rejected = ConcurrentHashMap.newKeySet();
   private volatile BooleanSupplier active = () -> false;
   private volatile BiConsumer<String, Throwable> errors;

   AddonIntegration(String pluginId, String namespace, String displayName, String version, LongSupplier nanos) {
      this.pluginId = pluginId;
      this.namespace = namespace;
      this.displayName = displayName == null || displayName.isBlank() ? pluginId : displayName;
      this.version = version == null ? "" : version;
      this.nanos = nanos;
   }

   @Override
   public String id() {
      return this.namespace;
   }

   public String pluginId() {
      return this.pluginId;
   }

   @Override
   public String displayName() {
      return this.displayName;
   }

   @Override
   public Kind kind() {
      return Kind.ADDON;
   }

   /** It is installed: it called the API. */
   @Override
   public Discovery discover(Context context) {
      return Discovery.active(this.version);
   }

   @Override
   public void start(Context context, Services services, BiConsumer<String, Throwable> errors) {
      this.errors = errors;
   }

   @Override
   public void stop() {
      this.errors = null;
   }

   /** Whether calls reach the plugin: the integration manager's state, read on every call. */
   public void activeWhen(BooleanSupplier active) {
      this.active = Objects.requireNonNull(active, "active");
   }

   boolean isActive() {
      return this.active.getAsBoolean();
   }

   // ---------------------------------------------------------------- declarations (the registrar adds them)

   /** Reserves a full name for this plugin; false when it already used it. */
   boolean reserve(String fullName) {
      return this.names.add(fullName);
   }

   /** Gives back a name a refused declaration had reserved. */
   void release(String fullName) {
      this.names.remove(fullName);
   }

   synchronized int count(Class<?> kind) {
      return kind == EventDecl.class ? this.events.size() : kind == PlaceholderDecl.class ? this.placeholders.size() : this.conditions.size();
   }

   synchronized void add(EventDecl decl) {
      this.events.add(decl);
   }

   synchronized void add(PlaceholderDecl decl) {
      this.placeholders.add(decl);
   }

   synchronized void add(ConditionDecl decl) {
      this.conditions.add(decl);
   }

   synchronized List<EventDecl> events() {
      return List.copyOf(this.events);
   }

   synchronized List<PlaceholderDecl> placeholderDecls() {
      return List.copyOf(this.placeholders);
   }

   synchronized List<ConditionDecl> conditionDecls() {
      return List.copyOf(this.conditions);
   }

   /** Drops an entry whose example does not load; the next build leaves it out. */
   void reject(String id) {
      this.rejected.add(id);
   }

   boolean isRejected(String id) {
      return this.rejected.contains(id);
   }

   // ---------------------------------------------------------------- what it contributes

   @Override
   public List<PlaceholderRegistry.Entry> placeholders() {
      List<PlaceholderRegistry.Entry> entries = new ArrayList<>();
      for (PlaceholderDecl decl : this.placeholderDecls()) {
         if (this.rejected.contains(decl.id())) {
            continue;
         }

         PlaceholderRegistry.ArgResolver resolver = (player, argument) -> this.guarded("%" + decl.id() + "%",
            () -> decl.resolver().resolve(contextOf(player), decl.argument() ? argument : null), "");
         entries.add(new PlaceholderRegistry.Entry(decl.id(), decl.withoutPlayer() ? PlaceholderRegistry.Scope.PROXY : PlaceholderRegistry.Scope.PLAYER,
            decl.description(), "", resolver, decl.argument()).withExample(decl.example()));
      }

      return entries;
   }

   @Override
   public void contribute(RegistrySet.Builder builder) {
      for (EventDecl decl : this.events()) {
         if (this.rejected.contains(decl.id())) {
            continue;
         }

         TriggerEventRegistry.Event event = TriggerEventRegistry.Event.of(decl.id(), decl.tag(),
               decl.proxy() ? TriggerEventRegistry.ExecutionContext.PROXY : TriggerEventRegistry.ExecutionContext.PLAYER,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown(decl.label(), decl.description(), null)
            .from(this.displayName)
            .needing(this.namespace)
            .withExample(decl.example())
            .providing(decl.values().values().toArray(String[]::new));
         builder.event(event);
      }

      for (ConditionDecl decl : this.conditionDecls()) {
         if (this.rejected.contains(decl.id())) {
            continue;
         }

         ConditionRegistry.ValueKind kind = switch (decl.kind()) {
            case TEXT -> ConditionRegistry.ValueKind.TEXT;
            case TEXT_OR_LIST -> ConditionRegistry.ValueKind.TEXT_OR_LIST;
            case BOOLEAN -> ConditionRegistry.ValueKind.BOOLEAN;
         };
         ConditionRegistry.Leaf leaf = new ConditionRegistry.Leaf(decl.id(), ConditionRegistry.Scope.PLAYER, kind,
               decl.kind() == ConditionValue.BOOLEAN ? Boolean.TRUE : "", decl.help(), List.of())
            .checkedBy(this.handler(decl), ConditionRegistry.Fact.PLUGIN)
            .needing(this.namespace)
            .withExample(decl.example());
         builder.condition(leaf, decl.label(), decl.negatedLabel());
      }
   }

   /** The parser of one condition's YAML value, and the guarded runtime check it builds. */
   private ConditionRegistry.PlayerHandler handler(ConditionDecl decl) {
      return (value, at, problems) -> switch (decl.kind()) {
         case TEXT -> {
            if (value instanceof List<?> || value instanceof Map<?, ?>) {
               problems.error(at, Text.of("diag.addon.conditionText", "condition", decl.id()));
               yield null;
            }

            String text = value == null ? "" : String.valueOf(value);
            yield context -> this.guarded(decl.id(), () -> decl.check().test(contextOf(context), text), false);
         }
         case TEXT_OR_LIST -> {
            List<String> texts = new ArrayList<>();
            for (Object item : value instanceof List<?> list ? list : value == null ? List.of() : List.of(value)) {
               if (item instanceof List<?> || item instanceof Map<?, ?>) {
                  texts.clear();
                  break;
               }

               texts.add(String.valueOf(item));
            }

            if (texts.isEmpty()) {
               problems.error(at, Text.of("diag.addon.conditionTexts", "condition", decl.id()));
               yield null;
            }

            List<String> fixed = List.copyOf(texts);
            yield context -> this.guarded(decl.id(), () -> {
               PlayerContext who = contextOf(context);
               for (String text : fixed) {
                  if (decl.check().test(who, text)) {
                     return true;
                  }
               }

               return false;
            }, false);
         }
         case BOOLEAN -> {
            Boolean expected = value instanceof Boolean flag ? flag
               : value instanceof String text && (text.trim().equalsIgnoreCase("true") || text.trim().equalsIgnoreCase("false")) ? Boolean.valueOf(text.trim()) : null;
            if (expected == null) {
               problems.error(at, Text.of("diag.addon.conditionBoolean", "condition", decl.id(), "value", String.valueOf(value)));
               yield null;
            }

            yield context -> {
               // a call that fails or is not made says nothing, so the condition is not met either way
               Boolean holds = this.guarded(decl.id(), () -> decl.check().test(contextOf(context), ""), null);
               return holds != null && holds == expected;
            };
         }
      };
   }

   /**
    * Calls into the plugin: only while it is ACTIVE, an exception or a slow answer counted against it. Never throws.
    *
    * @param what names the call in the console line (the placeholder or condition)
    */
   <T> T guarded(String what, Callable<T> call, T fallback) {
      if (!this.active.getAsBoolean()) {
         return fallback;
      }

      long start = this.nanos.getAsLong();
      try {
         T value = call.call();
         return value == null ? fallback : value;
      } catch (Exception | LinkageError error) {
         this.report(Messages.server("log.addon.callFailed", "name", this.displayName, "what", what), error);
         return fallback;
      } finally {
         long millis = (this.nanos.getAsLong() - start) / 1_000_000L;
         if (millis > SLOW_MILLIS) {
            this.report(Messages.server("log.addon.slow", "name", this.displayName, "millis", millis, "what", what), null);
         }
      }
   }

   private void report(String message, Throwable error) {
      BiConsumer<String, Throwable> sink = this.errors;
      if (sink != null) {
         try {
            sink.accept(message, error);
         } catch (RuntimeException ignored) {
            // the error counter must never break the caller
         }
      }
   }

   // ---------------------------------------------------------------- the player a call is about

   private record Who(Optional<UUID> playerId, Optional<String> playerName, Optional<String> server) implements PlayerContext {
   }

   static PlayerContext contextOf(Player player) {
      if (player == null) {
         return new Who(Optional.empty(), Optional.empty(), Optional.empty());
      }

      return new Who(Optional.ofNullable(player.getUniqueId()), Optional.ofNullable(player.getUsername()),
         player.getCurrentServer().map(connection -> connection.getServerInfo().getName()));
   }

   static PlayerContext contextOf(ConditionContext context) {
      return new Who(Optional.ofNullable(context.playerId()), Optional.ofNullable(context.username()), Optional.ofNullable(context.server()));
   }

   @Override
   public String toString() {
      return "AddonIntegration[" + this.pluginId + "]";
   }
}
