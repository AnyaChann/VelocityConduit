package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.plugin.PluginContainer;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/**
 * M33: a built-in integration with another plugin that publishes an API jar. The subclass never names that plugin's
 * types: it hands them to a hook class of its own, created in {@link #connect} only once the plugin is installed, so a
 * proxy without the plugin never loads them. A missing or changed API ({@link LinkageError}) makes the integration
 * INCOMPATIBLE at discovery, or counts as an error later, and is never thrown to the caller.
 *
 * <p>Its vocabulary is declared whatever the state ({@link #contribute}, {@link #placeholders}), as for VeloAuth: a
 * definition that uses it loads, warns while the plugin is not active, and works once it is. Every call into the
 * plugin goes through {@link #guarded}: only while the manager reports the integration ACTIVE, with any exception
 * counted against it (the failure threshold) and a safe answer instead.
 */
public abstract class PluginApiIntegration implements Integration {
   private final String id;
   private final String displayName;
   private final List<String> pluginIds;
   private volatile BooleanSupplier active = () -> false;
   private volatile BiConsumer<String, Throwable> errors = (message, error) -> {
   };

   /** @param pluginIds the plugins that can serve it, in order of preference: the first one installed and usable is used */
   protected PluginApiIntegration(String id, String displayName, String... pluginIds) {
      this.id = id;
      this.displayName = displayName;
      this.pluginIds = List.of(pluginIds);
   }

   @Override
   public final String id() {
      return this.id;
   }

   @Override
   public final String displayName() {
      return this.displayName;
   }

   @Override
   public Kind kind() {
      return Kind.PLUGIN;
   }

   /** The plugin ids Velocity knows the plugins by, in order of preference. */
   public final List<String> pluginIds() {
      return this.pluginIds;
   }

   /**
    * The first of its plugins that is installed and usable: ACTIVE with its version (and {@link #how} as the reason),
    * else the last problem found (INCOMPATIBLE), else ABSENT.
    */
   @Override
   public final Discovery discover(Context context) {
      Discovery found = Discovery.absent(Text.of("log.integration.plugin.notInstalled"));
      for (String pluginId : this.pluginIds) {
         Optional<PluginContainer> container = context.proxy().getPluginManager().getPlugin(pluginId);
         if (container.isEmpty()) {
            continue;
         }

         String version = container.get().getDescription().getVersion().orElse("");
         try {
            Text problem = this.connect(context, container.get());
            if (problem == null) {
               return new Discovery(IntegrationState.ACTIVE, version, this.how());
            }

            found = Discovery.incompatible(version, problem);
         } catch (LinkageError | ReflectiveOperationException | RuntimeException e) {
            found = Discovery.incompatible(version, Text.of("log.integration.plugin.apiMissing", "error", String.valueOf(e)));
         }
      }

      return found;
   }

   /** For {@code integrations check}: whether one of its plugins is installed, and in which version, without binding anything. */
   @Override
   public final Discovery probe(Context context) {
      for (String pluginId : this.pluginIds) {
         Optional<PluginContainer> container = context.proxy().getPluginManager().getPlugin(pluginId);
         if (container.isPresent()) {
            return Discovery.active(container.get().getDescription().getVersion().orElse(""));
         }
      }

      return Discovery.absent(Text.of("log.integration.plugin.notInstalled"));
   }

   /**
    * Binds the plugin's API (create the hook here). Returns null when it is usable, or why it is not.
    *
    * @throws LinkageError when the API is missing or not the one compiled against; any exception thrown here is
    *                      turned into INCOMPATIBLE by {@link #discover}
    */
   protected abstract Text connect(Context context, PluginContainer container) throws ReflectiveOperationException;

   /** Shown with an active integration (start-up line, {@code integrations info}): how it is followed, or empty. */
   protected Text how() {
      return null;
   }

   /** One condition it declares, with the words the editors show for it and for its negation. */
   public record LabelledLeaf(com.bachcter.velocityconduit.triggers.ConditionRegistry.Leaf leaf, String label, String negatedLabel) {
   }

   /** The trigger events it declares (marked as needing it). */
   public List<com.bachcter.velocityconduit.triggers.TriggerEventRegistry.Event> events() {
      return List.of();
   }

   /** The conditions it declares (marked as needing it); their checks go through {@link #guarded}. */
   public List<LabelledLeaf> conditions() {
      return List.of();
   }

   /** Production: what it declares, added after the core vocabulary. */
   @Override
   public final void contribute(com.bachcter.velocityconduit.registry.RegistrySet.Builder builder) {
      this.events().forEach(builder::event);
      this.conditions().forEach(declared -> builder.condition(declared.leaf(), declared.label(), declared.negatedLabel()));
   }

   /** The standalone built-in event registry declares the built-in plugin integrations' events, as production adds them. */
   public static void declareEvents(com.bachcter.velocityconduit.triggers.TriggerEventRegistry.Builder builder) {
      for (Integration integration : IntegrationManager.pluginIntegrations()) {
         if (integration instanceof PluginApiIntegration plugin) {
            plugin.events().forEach(builder::add);
         }
      }
   }

   /** Likewise for the standalone built-in condition registry. */
   public static void declareConditions(com.bachcter.velocityconduit.triggers.ConditionRegistry.Builder builder) {
      for (Integration integration : IntegrationManager.pluginIntegrations()) {
         if (integration instanceof PluginApiIntegration plugin) {
            for (LabelledLeaf declared : plugin.conditions()) {
               builder.add(declared.leaf());
               builder.leafLabel(declared.leaf().id(), declared.label(), declared.negatedLabel());
            }
         }
      }
   }

   @Override
   public final void start(Context context, Services services, BiConsumer<String, Throwable> errors) throws Exception {
      this.errors = errors;
      this.listen(context, services);
   }

   /** Starts listening to the plugin's events, if it has any to offer. Only called while ACTIVE. */
   protected void listen(Context context, Services services) throws Exception {
   }

   /** Whether calls reach the plugin: the integration manager's state, read on every call. */
   public final void activeWhen(BooleanSupplier active) {
      this.active = active;
   }

   protected final boolean active() {
      return this.active.getAsBoolean();
   }

   /** Counts a problem inside a call to the plugin (the manager's failure threshold applies). */
   protected final void failed(Throwable error) {
      this.errors.accept(Messages.server("log.integration.callFailed", "name", this.displayName), error);
   }

   /** Asks the plugin while the integration is active; any failure is counted and {@code fallback} answered instead. */
   protected final <T> T guarded(Callable<T> call, T fallback) {
      if (!this.active()) {
         return fallback;
      }

      try {
         T answer = call.call();
         return answer == null ? fallback : answer;
      } catch (Exception | LinkageError e) {
         this.failed(e);
         return fallback;
      }
   }

   /** Asks something of the player a condition is about. */
   @FunctionalInterface
   protected interface PlayerTest {
      boolean test(java.util.UUID player, String value) throws Exception;
   }

   /**
    * A player condition written with one text or a list of texts: met when the test holds for any of them, never while
    * the integration is not active, and false for a player that is not known (a dry run without one).
    */
   protected final com.bachcter.velocityconduit.triggers.ConditionRegistry.PlayerHandler textOrList(String id, PlayerTest test) {
      return (value, at, problems) -> {
         List<String> texts = new java.util.ArrayList<>();
         for (Object item : value instanceof List<?> list ? list : value == null ? List.of() : List.of(value)) {
            String text = item instanceof List<?> || item instanceof java.util.Map<?, ?> ? "" : String.valueOf(item).trim();
            if (text.isEmpty()) {
               texts.clear();
               break;
            }

            texts.add(text);
         }

         if (texts.isEmpty()) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.addon.conditionTexts", "condition", id));
            return null;
         }

         List<String> fixed = List.copyOf(texts);
         return context -> context.playerId() != null && this.guarded(() -> {
            for (String text : fixed) {
               if (test.test(context.playerId(), text)) {
                  return true;
               }
            }

            return false;
         }, false);
      };
   }

   /** The value of a yes/no condition: true or false (a quoted "true" too); null after reporting the error. */
   protected static Boolean flag(String id, Object value, String at, com.bachcter.velocityconduit.util.Problems problems) {
      Boolean expected = value instanceof Boolean flag ? flag
         : value instanceof String text && (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false")) ? Boolean.valueOf(text) : null;
      if (expected == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.integrations.flagValue", "condition", id));
      }

      return expected;
   }

   /** Text another plugin formats (legacy {@code &} or {@code §} codes, MiniMessage tags), as plain text. */
   public static String plain(String text) {
      if (text == null || text.isEmpty()) {
         return "";
      }

      String withoutTags = text.indexOf('<') >= 0 ? net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().stripTags(text) : text;
      return withoutTags
         .replaceAll("(?i)[&§]#[0-9a-f]{6}", "")
         .replaceAll("(?i)[&§]x([&§][0-9a-f]){6}", "")
         .replaceAll("(?i)[&§][0-9a-fk-or]", "");
   }
}
