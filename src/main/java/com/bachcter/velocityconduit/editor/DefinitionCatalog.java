package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.configs.ConfigManager;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A read-only index of every command and trigger definition the loader read, built from the live {@link
 * ConfigManager.Source}s. The browser, search and the pre-save name-conflict check all read this; none of them
 * re-validates, and none of them is authoritative — the parser remains the only authority (M8b spec §4, §6).
 */
public final class DefinitionCatalog {
   private final Map<DraftTarget.Kind, List<DefinitionEntry>> byKind;
   private final EditorSourceRegistry sources;

   public DefinitionCatalog(List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources) {
      this(commandSources, triggerSources, null);
   }

   public DefinitionCatalog(List<ConfigManager.Source> commandSources, List<ConfigManager.Source> triggerSources, EditorSourceRegistry sources) {
      this.sources = sources;
      Map<DraftTarget.Kind, List<DefinitionEntry>> catalog = new LinkedHashMap<>();
      catalog.put(DraftTarget.Kind.COMMAND, build(DraftTarget.Kind.COMMAND, commandSources));
      catalog.put(DraftTarget.Kind.TRIGGER, build(DraftTarget.Kind.TRIGGER, triggerSources));
      this.byKind = catalog;
   }

   private List<DefinitionEntry> build(DraftTarget.Kind kind, List<ConfigManager.Source> sources) {
      List<DefinitionEntry> entries = new ArrayList<>();
      if (sources == null) {
         return List.of();
      }

      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();
         if (root == null) {
            continue;
         }

         for (String key : root.getRoutesAsStrings(false)) {
            if (!root.isSection(key)) {
               continue;
            }

            Section section = root.getSection(key);
            String fileName = source.file().substring(source.file().lastIndexOf('/') + 1);
            TargetPolicy.Source provenance = this.sources == null ? TargetPolicy.classify(source.file()) : this.sources.classify(kind, fileName);
            boolean managed = provenance == TargetPolicy.Source.MANAGED;
            boolean enabled = isEnabled(section);
            String type = kind == DraftTarget.Kind.COMMAND ? commandType(section) : triggerEvents(section);
            String summary = kind == DraftTarget.Kind.COMMAND ? commandSummary(section) : triggerSummary(section);
            entries.add(new DefinitionEntry(kind, key, source.file(), managed, enabled, type, summary, provenance));
         }
      }

      // Preserve source-file order and each YAML section's insertion order; this catalog mirrors the files, not an A–Z index.
      return List.copyOf(entries);
   }

   /** Context-free compatibility helper; without registry evidence, a filename never proves editor ownership. */
   static boolean isManaged(String file) {
      if (file == null) {
         return false;
      }

      return TargetPolicy.classify(file) == TargetPolicy.Source.MANAGED;
   }

   static boolean isEnabled(Section section) {
      Object raw = section.get("enabled");
      if (raw instanceof Boolean flag) {
         return flag;
      }

      if (raw instanceof String text) {
         String normalised = text.trim().toLowerCase(Locale.ROOT);
         if (normalised.equals("false") || normalised.equals("no") || normalised.equals("off")) {
            return false;
         }
      }

      return true;
   }

   static String commandType(Section section) {
      String type = com.bachcter.velocityconduit.types.CommandFactory.typeOf(section);
      return type.isEmpty() ? "?" : type;
   }

   static String commandSummary(Section section) {
      Object command = section.get("command");
      if (command != null) {
         return String.valueOf(command);
      }

      Object actions = section.get("actions");
      if (actions instanceof List<?> list) {
         return Messages.server("preview.count.actions", "count", list.size());
      }

      return "";
   }

   static String triggerEvents(Section section) {
      Object on = section.get("on");
      if (on == null) {
         return "?";
      }

      if (on instanceof List<?> list) {
         List<String> names = new ArrayList<>();
         for (Object item : list) {
            names.add(String.valueOf(item).trim().toLowerCase(Locale.ROOT));
         }

         return String.join(", ", names);
      }

      return String.valueOf(on).trim().toLowerCase(Locale.ROOT);
   }

   static String triggerSummary(Section section) {
      Object actions = section.get("actions");
      if (actions instanceof List<?> list) {
         return Messages.server("preview.count.actions", "count", list.size());
      }

      return "";
   }

   public List<DefinitionEntry> all(DraftTarget.Kind kind) {
      return this.byKind.getOrDefault(kind, List.of());
   }

   /** The commands of default-commands.yaml that are switched on: having them says nothing about what a server does with the plugin. */
   private static final java.util.Set<String> EXAMPLES = java.util.Set.of("showcase", "train", "liftoff", "fortune", "network", "chest", "note", "online", "menu", "handbook", "feedback", "panel");

   /** Whether there is nothing here but what a new server has; see {@link EditorBrowser#fresh}. */
   boolean fresh() {
      return this.byKind.values().stream().flatMap(List::stream).allMatch(entry -> entry.source() == TargetPolicy.Source.DEFAULT
         && (!entry.enabled() || entry.kind() == DraftTarget.Kind.COMMAND && EXAMPLES.contains(entry.name().toLowerCase(Locale.ROOT))));
   }

   /** Every definition of the kind whose name, type, summary or file contains the query (blank matches everything). */
   public List<DefinitionEntry> search(DraftTarget.Kind kind, String query) {
      return this.search(kind, query, List.of());
   }

   /**
    * The same search, which also finds every definition of the given types or events. The web editor shows types in words
    * of the reader's language, which this catalog does not know, so it sends the ids behind the words that match.
    */
   public List<DefinitionEntry> search(DraftTarget.Kind kind, String query, Collection<String> types) {
      List<DefinitionEntry> matches = new ArrayList<>();
      for (DefinitionEntry entry : this.all(kind)) {
         if (entry.matches(query) || entry.hasType(types)) {
            matches.add(entry);
         }
      }

      return List.copyOf(matches);
   }

   public Optional<DefinitionEntry> find(DraftTarget.Kind kind, String name) {
      if (name == null) {
         return Optional.empty();
      }

      for (DefinitionEntry entry : this.all(kind)) {
         if (entry.name().equalsIgnoreCase(name)) {
            return Optional.of(entry);
         }
      }

      return Optional.empty();
   }

   /** Whether any definition of the kind already uses this name (case-insensitively). */
   public boolean nameTaken(DraftTarget.Kind kind, String name) {
      return this.find(kind, name).isPresent();
   }

   /** The files that define a name, so a conflict message can point at the other file. */
   public List<String> filesDefining(DraftTarget.Kind kind, String name) {
      List<String> files = new ArrayList<>();
      if (name == null) {
         return files;
      }

      for (DefinitionEntry entry : this.all(kind)) {
         if (entry.name().equalsIgnoreCase(name)) {
            files.add(entry.file());
         }
      }

      return files;
   }
}
