package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * M43c: the parts of a command that are edited, shown and tried like a command: its subcommands, at any depth, and the
 * other ways to type each of them. A part is written as the names that lead to it with a {@code /} between them, and
 * {@code #2} for the second of its {@code usages}: {@code home}, {@code home/set}, {@code #1}, {@code home#2}. Empty means
 * the command itself.
 */
public final class CommandParts {
   private static final String SUBCOMMANDS = SubcommandForms.KEY;

   private CommandParts() {
   }

   /** The names that lead to a part, without its usage. */
   static List<String> names(String part) {
      String path = path(part);
      return path.isEmpty() ? List.of() : List.of(path.split("/"));
   }

   private static String path(String part) {
      int hash = part == null ? -1 : part.indexOf('#');
      return part == null ? "" : hash < 0 ? part : part.substring(0, hash);
   }

   /** Which of the usages it is, from 1; 0 when it is none, -1 when it is unreadable. */
   public static int usage(String part) {
      int hash = part == null ? -1 : part.indexOf('#');
      if (hash < 0) {
         return 0;
      }

      String number = part.substring(hash + 1);
      return number.matches("[1-9]\\d{0,3}") ? Integer.parseInt(number) : -1;
   }

   /** The part a loaded command is, or a way to type one. */
   static String of(BaseCommand command) {
      List<String> names = new ArrayList<>();
      for (BaseCommand one = command.owner(); one.above() != null; one = one.above()) {
         names.add(0, one.name);
      }

      return String.join("/", names) + (command.number() > 0 ? "#" + command.number() : "");
   }

   /** The part as it is written, or null when the command has none like it. That of a usage is a copy. */
   public static Section section(Section command, String part) {
      Section here = command;
      for (String name : names(part)) {
         here = here == null ? null : child(here, name);
      }

      int usage = usage(part);
      return here == null || usage < 0 ? null : usage == 0 ? here : CommandFactory.usageSection(here, usage);
   }

   private static Section child(Section command, String name) {
      if (command.isSection(SUBCOMMANDS)) {
         Section children = command.getSection(SUBCOMMANDS);
         for (String key : children.getRoutesAsStrings(false)) {
            if (key.equalsIgnoreCase(name) && children.isSection(key)) {
               return children.getSection(key);
            }
         }
      }

      return null;
   }

   /** Every part of a command, as they are written: its usages, then its subcommands with theirs. */
   static List<String> all(Section command) {
      List<String> parts = new ArrayList<>();
      collect(command, "", parts);
      return parts;
   }

   private static void collect(Section here, String path, List<String> parts) {
      if (here.get(CommandFactory.USAGES) instanceof List<?> usages) {
         for (int i = 1; i <= usages.size(); i++) {
            if (usages.get(i - 1) instanceof Map<?, ?>) {
               parts.add(path + "#" + i);
            }
         }
      }

      if (here.isSection(SUBCOMMANDS)) {
         Section children = here.getSection(SUBCOMMANDS);
         for (String key : children.getRoutesAsStrings(false)) {
            if (children.isSection(key)) {
               String part = path.isEmpty() ? key : path + "/" + key;
               parts.add(part);
               collect(children.getSection(key), part, parts);
            }
         }
      }
   }

   /** The part of a loaded command, or null. */
   static BaseCommand find(BaseCommand command, String part) {
      BaseCommand here = command;
      for (String name : names(part)) {
         here = here == null ? null : here.children().stream().filter(one -> one.name.equalsIgnoreCase(name)).findFirst().orElse(null);
      }

      int usage = usage(part);
      return here == null || usage == 0 ? here : here.usages().stream().filter(one -> one.number() == usage).findFirst().orElse(null);
   }

   /** Where the command or subcommand a part belongs to stands in the document; one that is not there is refused. */
   static String route(YamlDocument document, String route, String part) {
      String here = route;
      for (String name : names(part)) {
         Section children = document.isSection(here + "." + SUBCOMMANDS) ? document.getSection(here + "." + SUBCOMMANDS) : null;
         String key = children == null ? null : children.getRoutesAsStrings(false).stream().filter(one -> one.equalsIgnoreCase(name)).findFirst().orElse(null);
         if (key == null || !children.isSection(key)) {
            throw gone(part);
         }

         here = here + "." + SUBCOMMANDS + "." + key;
      }

      return here;
   }

   private static EditorBrowser.EditorOperationException gone(String part) {
      return new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.commandParts.gone", "part", part));
   }

   /**
    * The changes to one part. A usage is an entry of a list, which has no route of its own, so it is changed on a copy and
    * the whole list is written.
    *
    * @param change what changes the thing at a route of a document
    */
   static List<EditOp> edit(YamlDocument document, String route, String part, BiFunction<YamlDocument, String, List<EditOp>> change) {
      int usage = usage(part);
      String here = route(document, route, part);
      if (usage == 0) {
         return change.apply(document, here);
      }

      List<Object> usages = usages(document, here);
      if (usage < 0 || usage > usages.size() || !(usages.get(usage - 1) instanceof Map<?, ?>)) {
         throw gone(part);
      }

      Section copy = CommandFactory.usageSection(document.getSection(here), usage);
      YamlDocument own = copy.getRoot();
      List<EditOp> changes = change.apply(own, copy.getRouteAsString());
      if (changes.isEmpty()) {
         return List.of();
      }

      changes.forEach(one -> one.apply(own));
      usages.set(usage - 1, EditOp.deepCopy(own.getSection(copy.getRouteAsString())));
      return List.of(EditOp.set(here + "." + CommandFactory.USAGES, usages));
   }

   /** A copy of the usages as they are written; empty when there are none. */
   private static List<Object> usages(YamlDocument document, String route) {
      Object raw = document.get(route + "." + CommandFactory.USAGES);
      if (raw != null && !(raw instanceof List<?>)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.usages.list"));
      }

      List<Object> usages = new ArrayList<>();
      for (Object one : raw instanceof List<?> list ? list : List.of()) {
         usages.add(EditOp.deepCopy(one));
      }

      return usages;
   }

   /** One more way to type a command or subcommand, at the end. */
   static List<EditOp> addUsage(YamlDocument document, String route, String part, String arguments) {
      String here = route(document, route, part);
      List<Object> usages = usages(document, here);
      Map<String, Object> usage = new LinkedHashMap<>();
      usage.put(CommandFactory.ARGUMENTS, arguments == null ? "" : arguments.trim());
      usage.put("actions", new ArrayList<>());
      usages.add(usage);
      return List.of(EditOp.set(here + "." + CommandFactory.USAGES, usages));
   }

   /** Takes a usage out; the last one goes with its field. */
   static List<EditOp> removeUsage(YamlDocument document, String route, String part) {
      String here = route(document, route, part);
      List<Object> usages = checked(document, here, part);
      usages.remove(usage(part) - 1);
      String field = here + "." + CommandFactory.USAGES;
      return List.of(usages.isEmpty() ? EditOp.remove(field) : EditOp.set(field, usages));
   }

   static List<EditOp> copyUsage(YamlDocument document, String route, String part) {
      String here = route(document, route, part);
      List<Object> usages = checked(document, here, part);
      usages.add(usage(part), EditOp.deepCopy(usages.get(usage(part) - 1)));
      return List.of(EditOp.set(here + "." + CommandFactory.USAGES, usages));
   }

   static List<EditOp> moveUsage(YamlDocument document, String route, String part, int delta) {
      String here = route(document, route, part);
      List<Object> usages = checked(document, here, part);
      int from = usage(part) - 1;
      int to = Math.max(0, Math.min(usages.size() - 1, from + delta));
      if (to == from) {
         return List.of();
      }

      usages.add(to, usages.remove(from));
      return List.of(EditOp.set(here + "." + CommandFactory.USAGES, usages));
   }

   private static List<Object> checked(YamlDocument document, String here, String part) {
      List<Object> usages = usages(document, here);
      if (usage(part) < 1 || usage(part) > usages.size()) {
         throw gone(part);
      }

      return usages;
   }

   /** Switches a part and everything above it on, in a copy that is only read. */
   static void enable(Section command, String part) {
      Section here = command;
      for (String name : names(part)) {
         here.set("enabled", true);
         here = child(here, name);
         if (here == null) {
            return;
         }
      }

      here.set("enabled", true);
      if (usage(part) > 0 && here.get(CommandFactory.USAGES) instanceof List<?> list && usage(part) <= list.size() && list.get(usage(part) - 1) instanceof Map<?, ?> usage) {
         List<Object> usages = new ArrayList<>(list);
         Map<Object, Object> on = new LinkedHashMap<>(usage);
         on.put("enabled", true);
         usages.set(usage(part) - 1, on);
         here.set(CommandFactory.USAGES, usages);
      }
   }
}
