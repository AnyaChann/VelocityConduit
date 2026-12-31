package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.api.ActionContext;
import com.bachcter.velocityconduit.api.ActionResult;
import com.bachcter.velocityconduit.api.ActionRunner;
import com.bachcter.velocityconduit.api.ConditionCheck;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Diagnostic;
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

   /** M32d: one field of a plugin's action. */
   record FieldDecl(String key, String help, boolean required) {
   }

   /** M32d: one declared action. */
   record ActionDecl(String id, ActionRunner runner, List<FieldDecl> fields, boolean withoutPlayer, String label, String description, String example) {
   }

   private final String pluginId;
   private final String namespace;
   private final String displayName;
   private final String version;
   private final LongSupplier nanos;
   private final List<EventDecl> events = new ArrayList<>();
   private final List<PlaceholderDecl> placeholders = new ArrayList<>();
   private final List<ConditionDecl> conditions = new ArrayList<>();
   private final List<ActionDecl> actions = new ArrayList<>();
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
      return kind == EventDecl.class ? this.events.size() : kind == PlaceholderDecl.class ? this.placeholders.size()
         : kind == ActionDecl.class ? this.actions.size() : this.conditions.size();
   }

   synchronized void add(ActionDecl decl) {
      this.actions.add(decl);
   }

   synchronized List<ActionDecl> actionDecls() {
      return List.copyOf(this.actions);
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
            decl.description(), "", resolver, decl.argument()).withExample(decl.example()).fromOutside());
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

      this.contributeActions(builder);
   }

   // ---------------------------------------------------------------- M32d: actions

   private void contributeActions(RegistrySet.Builder builder) {
      for (ActionDecl decl : this.actionDecls()) {
         if (this.rejected.contains(decl.id())) {
            continue;
         }

         List<ActionTypeRegistry.Field> fields = new ArrayList<>();
         for (FieldDecl field : decl.fields()) {
            // all of them are templates (actionHandler), so the page offers placeholders for them
            fields.add((field.required() ? ActionTypeRegistry.Field.required(field.key(), field.help()) : ActionTypeRegistry.Field.optional(field.key(), field.help())).withPlaceholders());
         }

         java.util.Set<ActionTypeRegistry.Scope> scopes = decl.withoutPlayer()
            ? java.util.EnumSet.of(ActionTypeRegistry.Scope.COMMAND, ActionTypeRegistry.Scope.TRIGGER, ActionTypeRegistry.Scope.PROXY_TRIGGER)
            : java.util.EnumSet.of(ActionTypeRegistry.Scope.COMMAND, ActionTypeRegistry.Scope.TRIGGER);
         // the preview stays OTHER (not renderable): a preview or a dry run never calls another plugin
         builder.action(new ActionTypeRegistry.Type(decl.id(), scopes, fields, this.actionHandler(decl))
            .shown(decl.label(), decl.description())
            .withExample(decl.example())
            .needing(this.namespace));
      }
   }

   /** Reads an action entry's fields as text templates; they are filled when the action runs. */
   private ActionTypeRegistry.Handler actionHandler(ActionDecl decl) {
      return (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> {
         Map<String, String> templates = new java.util.LinkedHashMap<>();
         boolean ok = true;
         for (FieldDecl field : decl.fields()) {
            Object raw = fields.get(field.key());
            if (raw == null) {
               if (field.required()) {
                  problems.error(at.where(), Text.of("diag.actionParser.missingRequiredField", "key", field.key()), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, field.key()));
                  ok = false;
               }

               continue;
            }

            if (raw instanceof List<?> || raw instanceof Map<?, ?> || raw instanceof dev.dejvokep.boostedyaml.block.implementation.Section) {
               problems.error(at.where(), Text.of("diag.actionParser.fieldText", "key", field.key()), at.diagnostic(Diagnostic.Codes.FIELD_NOT_TEXT, field.key()));
               ok = false;
               continue;
            }

            String value = String.valueOf(raw);
            if (field.required() && value.isBlank()) {
               problems.error(at.where(), Text.of("diag.actionParser.fieldEmpty", "key", field.key()), at.diagnostic(Diagnostic.Codes.FIELD_EMPTY, field.key()));
               ok = false;
               continue;
            }

            templates.put(field.key(), value);
         }

         return ok ? new PluginAction(this, decl, java.util.Collections.unmodifiableMap(templates), List.copyOf(parameters)) : null;
      };
   }

   private record Run(Optional<Player> player, Map<String, String> fields) implements ActionContext {
      @Override
      public String field(String key) {
         return this.fields.getOrDefault(key, "");
      }
   }

   /**
    * Runs one of the plugin's actions: its fields filled as plain text, the call guarded. A plugin that is not active
    * gives a failure (on_failure reacts, the history says why); its failure carries its reason; an exception is an error.
    */
   ActionOutcome run(ActionDecl decl, ExecutionContext context, Map<String, String> templates, List<CommandParameter> parameters) {
      if (!this.active.getAsBoolean()) {
         return ActionOutcome.failure(Text.of("runtime.addon.inactive", "name", this.displayName));
      }

      Map<String, String> filled = new java.util.LinkedHashMap<>();
      templates.forEach((key, template) -> filled.put(key, context.fill(template, parameters)));
      ActionContext run = new Run(Optional.ofNullable(context.player()), java.util.Collections.unmodifiableMap(filled));
      String what = "type: " + decl.id();
      long start = this.nanos.getAsLong();
      try {
         ActionResult result = decl.runner().run(run);
         if (result == null || result.isSuccess()) {
            return ActionOutcome.success();
         }

         // the plugin's own words: shown as plain text, never as formatting
         return ActionOutcome.failure(Text.raw(result.reason().orElse("failed")));
      } catch (Exception | LinkageError error) {
         this.report(Messages.server("log.addon.callFailed", "name", this.displayName, "what", what), error);
         return ActionOutcome.error(error);
      } finally {
         long millis = (this.nanos.getAsLong() - start) / 1_000_000L;
         if (millis > SLOW_MILLIS) {
            this.report(Messages.server("log.addon.slow", "name", this.displayName, "millis", millis, "what", what), null);
         }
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
