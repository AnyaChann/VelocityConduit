package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * M32c: every example another plugin gives must load, as {@code M17ReferenceCheck} requires of the built-in ones: the
 * Wiki shows it to admins as something to copy. Run once the registries hold the plugin's vocabulary; an entry whose
 * example has an error is dropped (the caller builds the registries again without it).
 */
public final class AddonExamples {
   private static final String PLAYER_HEAD = "triggers:\n  example:\n    on: join\n    actions:\n      - type: message\n        message: \"hi\"\n";
   private static final String PROXY_ACTIONS = "triggers:\n  example:\n    on: interval\n    scope: proxy\n    every: 5m\n    actions:\n      - type: broadcast\n";
   private static final String PLAYER_ACTIONS = "triggers:\n  example:\n    on: join\n    actions:\n      - type: message\n";
   private static final String PLAYER_LIST = "triggers:\n  example:\n    on: join\n    actions:\n";

   private AddonExamples() {
   }

   /**
    * @param contributed whether a plugin's vocabulary is in the registries (one the trial build refused is not)
    * @param warn        told of each dropped entry, with the plugin and the reason
    * @return true when an entry was dropped
    */
   public static boolean dropInvalid(List<AddonIntegration> addons, RegistrySet registries, Predicate<AddonIntegration> contributed,
                                     BiConsumer<AddonIntegration, String> warn) {
      boolean dropped = false;
      for (AddonIntegration addon : addons) {
         if (!contributed.test(addon)) {
            continue;
         }

         for (AddonIntegration.EventDecl event : addon.events()) {
            dropped |= check(addon, event.id(), "triggers:\n" + indent(event.example(), 2), registries, warn);
         }

         for (AddonIntegration.ConditionDecl condition : addon.conditionDecls()) {
            dropped |= check(addon, condition.id(), PLAYER_HEAD + indent(condition.example(), 4), registries, warn);
         }

         for (AddonIntegration.ActionDecl action : addon.actionDecls()) {
            // one action entry in a player trigger's list: every plugin action is offered there
            dropped |= check(addon, action.id(), PLAYER_LIST + indent(action.example(), 6), registries, warn);
         }

         for (AddonIntegration.PlaceholderDecl placeholder : addon.placeholderDecls()) {
            String head = placeholder.withoutPlayer() ? PROXY_ACTIONS : PLAYER_ACTIONS;
            dropped |= check(addon, placeholder.id(), head + indent(placeholder.example(), 8), registries, warn);
         }
      }

      return dropped;
   }

   private static boolean check(AddonIntegration addon, String id, String yaml, RegistrySet registries, BiConsumer<AddonIntegration, String> warn) {
      if (addon.isRejected(id)) {
         return false;
      }

      String problem = problem(yaml, registries);
      if (problem == null) {
         return false;
      }

      addon.reject(id);
      warn.accept(addon, Messages.server("log.addon.exampleRejected", "entry", id, "problem", problem));
      return true;
   }

   /** The first error loading {@code yaml} as a trigger file, or null when it loads. */
   static String problem(String yaml, RegistrySet registries) {
      try {
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
         DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, registries);
         DraftValidator.Result result = DraftValidator.validateAll(context,
            List.of(new DraftValidator.SourceChange(DraftTarget.Kind.TRIGGER, "triggers/example.yml", document)));
         if (result.ok()) {
            return null;
         }

         for (Problems.Entry entry : result.problems().entries()) {
            if (entry.level() == Problems.Level.ERROR) {
               return entry.text() != null ? entry.text().english() : entry.message();
            }
         }

         return "it does not load";
      } catch (Exception | LinkageError e) {
         return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
      }
   }

   private static String indent(String text, int spaces) {
      String pad = " ".repeat(spaces);
      StringBuilder out = new StringBuilder();
      for (String line : text.strip().split("\n", -1)) {
         out.append(line.isBlank() ? "" : pad + line).append('\n');
      }

      return out.toString();
   }
}
