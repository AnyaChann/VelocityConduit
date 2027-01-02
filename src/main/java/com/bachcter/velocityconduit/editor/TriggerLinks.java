package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * M44d: every trigger and what it starts, in one answer: Weditor draws from it who starts whom, also in a network with a
 * thousand triggers. Commands are in it too when they start a trigger. Read from what is loaded; nothing is opened or run.
 */
public final class TriggerLinks {
   /** The lists of a definition that hold actions; the first is the definition's own. */
   private static final List<String> LISTS = List.of("actions", "on_failure", "on_error");

   private TriggerLinks() {
   }

   /**
    * @param draft what the reader has changed in a definition and not saved yet, by its kind and name
    * @return {@code {"triggers":[{name,file,enabled,events,out}],"commands":[…]}}, where {@code out} has the links
    *    {@code {name, relation, action, slot}}: {@code relation} is then, run_trigger or run_random, {@code action} the
    *    number of the action it is in (absent for then), {@code slot} its list when that is not the definition's own
    */
   public static Map<String, Object> of(List<ConfigManager.Source> commands, List<ConfigManager.Source> triggers, Drafts draft) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("triggers", definitions(DraftTarget.Kind.TRIGGER, triggers, draft));
      out.put("commands", definitions(DraftTarget.Kind.COMMAND, commands, draft));
      return out;
   }

   @FunctionalInterface
   public interface Drafts {
      Optional<Section> section(DraftTarget.Kind kind, String name);
   }

   private static List<Map<String, Object>> definitions(DraftTarget.Kind kind, List<ConfigManager.Source> sources, Drafts drafts) {
      List<Map<String, Object>> found = new ArrayList<>();
      for (ConfigManager.Source source : sources == null ? List.<ConfigManager.Source>of() : sources) {
         Section root = source.definitions();
         for (String name : root == null ? List.<String>of() : root.getRoutesAsStrings(false)) {
            if (!root.isSection(name)) {
               continue;
            }

            Section section = drafts.section(kind, name).orElse(root.getSection(name));
            List<Map<String, Object>> links = new ArrayList<>();
            links(section, kind == DraftTarget.Kind.TRIGGER, links);
            if (kind == DraftTarget.Kind.COMMAND) {
               CommandParts.all(section).stream().map(part -> CommandParts.section(section, part)).filter(java.util.Objects::nonNull).forEach(part -> links(part, false, links));
               if (links.isEmpty()) {
                  continue;
               }
            }

            Map<String, Object> one = new LinkedHashMap<>();
            one.put("name", name);
            one.put("file", source.file());
            one.put("enabled", DefinitionCatalog.isEnabled(section));
            if (kind == DraftTarget.Kind.TRIGGER) {
               one.put("events", FlowMap.listOf(section.get("on")).stream().map(event -> event.toLowerCase(Locale.ROOT)).toList());
            }

            one.put("out", links);
            found.add(one);
         }
      }

      return found;
   }

   private static void links(Section section, boolean trigger, List<Map<String, Object>> links) {
      for (String list : LISTS) {
         ActionLists.everyEntry(section.get(list), (number, entry) -> {
            String type = ActionSchema.normalise(String.valueOf(entry.get("type")).trim());
            Object targets = type.equals("run_trigger") ? entry.get("trigger") : type.equals("run_random") ? entry.get("triggers") : null;
            FlowMap.listOf(targets).forEach(target -> links.add(link(target, type, number, list.equals(LISTS.get(0)) ? null : list)));
         });
      }

      if (trigger) {
         FlowMap.listOf(section.get("then")).forEach(target -> links.add(link(target, "then", null, null)));
      }
   }

   private static Map<String, Object> link(String name, String relation, Integer action, String slot) {
      Map<String, Object> link = new LinkedHashMap<>();
      link.put("name", name);
      link.put("relation", relation);
      if (action != null) {
         link.put("action", action);
      }

      if (slot != null) {
         link.put("slot", slot);
      }

      return link;
   }
}
