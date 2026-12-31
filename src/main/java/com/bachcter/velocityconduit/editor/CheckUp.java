package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.DidYouMean;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * M38d: the check-up. It lists what is switched on but cannot work as written, or deserves a second look: a server the
 * proxy does not know, an event or placeholder of a plugin that is not there, a chain whose next trigger is off, two
 * triggers that both greet a new player, a file that could not be read, and every warning loading gave. It is asked for
 * and never runs by itself, as servers can be registered later. Read-only: it parses what is loaded once more and changes
 * nothing.
 *
 * <p>M40a: it also names the triggers whose runs failed lately, with the reason, until they are changed.
 */
public final class CheckUp {
   /** FAULT: it cannot work as written. HINT: it works, but perhaps not as meant. */
   public enum Level {
      FAULT,
      HINT
   }

   /**
    * One thing found.
    *
    * @param kind the kind of definition, null when it is about no definition
    * @param name the definition, or an empty text
    * @param file the file it is in, such as {@code triggers/default.yaml}
    * @param at   when it happened (epoch milliseconds), also in the text as {@code time}; 0 for something that is so now
    */
   public record Finding(Level level, DraftTarget.Kind kind, String name, String file, Text text, long at) {
      public Finding(Level level, DraftTarget.Kind kind, String name, String file, Text text) {
         this(level, kind, name, file, text, 0L);
      }
   }

   /** What was found, faults first, and how many definitions that are switched on were looked at. */
   public record Result(List<Finding> findings, int commands, int triggers) {
      public long count(Level level) {
         return this.findings.stream().filter(finding -> finding.level() == level).count();
      }
   }

   /** The warnings of loading that mean "this part never runs"; the others are hints. */
   private static final List<String> FAULT_TEXTS = List.of(
      "diag.triggerFactory.callsTriggerWhichChainStops", "diag.triggerFactory.onlyListensChainButNo",
      "diag.triggerManager.needsIntegration.", "diag.integrationDependencies.condition.");
   /** Conditions whose value names servers. */
   private static final Set<String> SERVER_CONDITIONS = Set.of("server", "server_up", "server_online");
   /** Action types a player notices. */
   private static final Set<String> GREETINGS = Set.of("message", "title", "actionbar", "bossbar", "broadcast", "animation");

   private final Collection<String> servers;
   private final RegistrySet registries;
   private final Set<Finding> found = new LinkedHashSet<>();

   private CheckUp(Collection<String> servers, RegistrySet registries) {
      this.servers = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
      this.servers.addAll(servers);
      this.registries = registries;
   }

   /**
    * @param servers the names of the servers the proxy knows now
    * @param runs    what the triggers have done since the start ({@link RunHistory#tallies})
    * @param now     the time (epoch milliseconds)
    */
   public static Result run(DraftValidator.Context context, Collection<String> servers, List<RunHistory.Tally> runs, long now) {
      CheckUp check = new CheckUp(servers, context.registries());
      DraftValidator.Parsed parsed = DraftValidator.parseLoaded(context);
      check.runs(parsed.triggers().all(), runs, now); // first: this did go wrong, the rest might
      context.unread().forEach(check::loading);
      for (Problems.Entry entry : parsed.problems().entries()) {
         check.loading(entry);
      }

      check.servers(DraftTarget.Kind.COMMAND, context.commandSources());
      check.servers(DraftTarget.Kind.TRIGGER, context.triggerSources());
      check.greetings(parsed.triggers().all(), context.triggerSources());

      List<Finding> sorted = new ArrayList<>(check.found);
      sorted.sort(java.util.Comparator.comparing(Finding::level)); // stable: within a level in the order of the files
      return new Result(List.copyOf(sorted), parsed.commands().size(), parsed.triggers().all().size());
   }

   /** The triggers whose runs failed, the latest failure first. */
   private void runs(List<Trigger> loaded, List<RunHistory.Tally> runs, long now) {
      Map<String, Trigger> byName = new java.util.HashMap<>();
      loaded.forEach(trigger -> byName.put(trigger.stateKey(), trigger));
      runs.stream().filter(run -> run.needsLook(now)).sorted(java.util.Comparator.comparingLong(RunHistory.Tally::lastFailed).reversed()).forEach(run -> {
         Trigger trigger = byName.get(run.trigger().toLowerCase(Locale.ROOT));
         if (trigger != null) {
            this.found.add(new Finding(Level.FAULT, DraftTarget.Kind.TRIGGER, trigger.name(), trigger.file(), Text.of("diag.checkUp.runsFailed",
               "failed", run.failed(), "runs", run.runs(), "time", time(run.lastFailed(), now), "why", run.why() == null ? Text.raw("") : run.why()), run.lastFailed()));
         }
      });
   }

   /** The time by the proxy's clock, with the date when that was another day. */
   private static String time(long millis, long now) {
      ZonedDateTime at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
      boolean today = at.toLocalDate().equals(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate());
      return DateTimeFormatter.ofPattern(today ? "HH:mm" : "MM-dd HH:mm").format(at);
   }

   /** What loading said: {@code file > name[ > part]}. */
   private void loading(Problems.Entry entry) {
      String[] where = entry.where() == null ? new String[0] : entry.where().split(" > ");
      String file = where.length == 0 ? "" : where[0];
      DraftTarget.Kind kind = file.startsWith("commands/") ? DraftTarget.Kind.COMMAND : file.startsWith("triggers/") ? DraftTarget.Kind.TRIGGER : null;
      String key = entry.text() == null || entry.text().key() == null ? "" : entry.text().key();
      boolean fault = entry.level() == Problems.Level.ERROR || FAULT_TEXTS.stream().anyMatch(key::startsWith);
      this.found.add(new Finding(fault ? Level.FAULT : Level.HINT, kind, where.length < 2 ? "" : where[1], file, entry.text() == null ? Text.raw(entry.message()) : entry.text()));
   }

   // ---- servers ----------------------------------------------------------------------------------------------

   private void servers(DraftTarget.Kind kind, List<ConfigManager.Source> sources) {
      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();
         for (String name : root == null ? List.<String>of() : root.getRoutesAsStrings(false)) {
            Section definition = root.isSection(name) ? root.getSection(name) : null;
            if (definition == null || off(definition)) {
               continue;
            }

            Set<String> named = new LinkedHashSet<>();
            if (kind == DraftTarget.Kind.TRIGGER) {
               if (this.changesServer(definition.get("on"))) {
                  names(definition.get("from"), named);
                  names(definition.get("to"), named);
               }
            }
            com.bachcter.velocityconduit.integration.IntegrationDependencies.conditionsOf(definition).forEach(one -> this.conditions(one, named));
            this.actions(definition, named);
            this.placeholders(definition, named);

            Set<String> said = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (String server : named) {
               if (!this.servers.isEmpty() && !server.isEmpty() && server.indexOf('%') < 0 && !this.servers.contains(server) && said.add(server)) {
                  this.found.add(new Finding(Level.FAULT, kind, name, source.file(), this.unknown(server)));
               }
            }
         }
      }
   }

   private Text unknown(String server) {
      Optional<String> near = DidYouMean.nearest(server, this.servers);
      return near.isPresent()
         ? Text.of("diag.checkUp.unknownServerNear", "server", server, "near", near.get())
         : Text.of("diag.checkUp.unknownServer", "server", server);
   }

   private boolean changesServer(Object on) {
      Set<String> events = new LinkedHashSet<>();
      names(on, events);
      return this.registries.events().hasCapability(events, TriggerEventRegistry.Capability.SERVER_SWITCH);
   }

   private static final Set<String> GOES_OR_LISTS = Set.of("server", "list");

   /** The server of a {@code server} command, those of a {@code list} and of every {@code connect} action, at any depth. */
   private void actions(Object node, Set<String> named) {
      if (node instanceof Section section) {
         if (off(section)) {
            return; // a subcommand that is switched off
         }
         if (GOES_OR_LISTS.contains(word(section.get("type")))) {
            names(section.get("server"), named);
         }
         for (String key : section.getRoutesAsStrings(false)) {
            this.actions(section.get(key), named);
         }
      } else if (node instanceof Map<?, ?> map) {
         if ("connect".equals(word(map.get("type"))) || GOES_OR_LISTS.contains(word(map.get("type")))) { // M43c: a usage is a map
            names(map.get("server"), named);
         }
         map.values().forEach(value -> this.actions(value, named));
      } else if (node instanceof List<?> list) {
         list.forEach(value -> this.actions(value, named));
      }
   }

   private void conditions(Object node, Set<String> named) {
      if (node instanceof Section section) {
         for (String key : section.getRoutesAsStrings(false)) {
            this.condition(key, section.get(key), named);
         }
      } else if (node instanceof Map<?, ?> map) {
         map.forEach((key, value) -> this.condition(String.valueOf(key), value, named));
      } else if (node instanceof List<?> list) {
         list.forEach(value -> this.conditions(value, named));
      }
   }

   private void condition(String key, Object value, Set<String> named) {
      String id = key.toLowerCase(Locale.ROOT);
      if (!SERVER_CONDITIONS.contains(id)) {
         this.conditions(value, named);
         return;
      }

      Set<String> values = new LinkedHashSet<>();
      names(value, values);
      for (String text : values) {
         named.add(id.equals("server_online") ? text.split("[\\s=!<>]", 2)[0] : text); // "lobby >= 5"
      }
   }

   private void placeholders(Object node, Set<String> named) {
      if (node instanceof String text) {
         for (PlaceholderRegistry.Reference reference : PlaceholderRegistry.references(text)) {
            if (reference.argument() != null && reference.name().startsWith("proxy_server_")) {
               named.add(reference.argument().trim());
            }
         }
      } else if (node instanceof Section section) {
         if (!off(section)) {
            section.getRoutesAsStrings(false).forEach(key -> this.placeholders(section.get(key), named));
         }
      } else if (node instanceof Map<?, ?> map) {
         map.values().forEach(value -> this.placeholders(value, named));
      } else if (node instanceof List<?> list) {
         list.forEach(value -> this.placeholders(value, named));
      }
   }

   // ---- two welcomes -----------------------------------------------------------------------------------------

   /** Triggers that listen to first_join and each show the player something: a new player gets all of them. */
   private void greetings(List<Trigger> triggers, List<ConfigManager.Source> sources) {
      List<Trigger> greeting = triggers.stream().filter(trigger -> trigger.on().contains(TriggerType.FIRST_JOIN) && greets(trigger, sources)).toList();
      for (int i = 1; i < greeting.size(); i++) {
         Trigger trigger = greeting.get(i);
         this.found.add(new Finding(Level.HINT, DraftTarget.Kind.TRIGGER, trigger.name(), trigger.file(), Text.of("diag.checkUp.twoWelcomes", "other", greeting.get(0).name())));
      }
   }

   private static boolean greets(Trigger trigger, List<ConfigManager.Source> sources) {
      for (ConfigManager.Source source : sources) {
         if (source.file().equals(trigger.file()) && source.definitions().isSection(trigger.name())
            && source.definitions().getSection(trigger.name()).get("actions") instanceof List<?> actions) {
            boolean[] greets = {false};
            ActionLists.everyEntry(actions, (number, action) -> greets[0] |= GREETINGS.contains(word(action.get("type"))));
            return greets[0];
         }
      }

      return false;
   }

   // ---- reading ----------------------------------------------------------------------------------------------

   private static boolean off(Section section) {
      Object enabled = section.get("enabled");
      return Boolean.FALSE.equals(enabled) || enabled instanceof String text && text.trim().equalsIgnoreCase("false");
   }

   private static String word(Object value) {
      return value == null ? "" : String.valueOf(value).trim().toLowerCase(Locale.ROOT);
   }

   /** One name, or a list of them. */
   private static void names(Object value, Set<String> into) {
      if (value instanceof List<?> list) {
         list.forEach(item -> names(item, into));
      } else if (value != null && !(value instanceof Section) && !(value instanceof Map)) {
         into.add(String.valueOf(value).trim());
      }
   }
}
