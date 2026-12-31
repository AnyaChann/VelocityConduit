package com.bachcter.velocityconduit.commands;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.FlowMap;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Routes carved out of the main chat dispatch for the M14 visualised flow. */
final class FlowRoutes {
   private final EditorCommand owner;

   FlowRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   /**
    * {@code editor flow <kind> <name>}: the stages of one saved definition and the triggers it is chained to. Read-only:
    * it opens no draft and runs nothing. A player gets arrows and clickable names; the console gets plain ASCII.
    */
   int flowMap(CommandSource source, DraftTarget.Kind kind, String name) {
      EditorBrowser.View view = this.owner.browser.flowMap(this.owner.actor(source), kind, name);
      if (!(view instanceof EditorBrowser.FlowMapView map)) {
         return this.owner.failure(source, view);
      }

      FlowMap.Flow flow = map.flow();
      boolean console = source instanceof ConsoleCommandSource;
      if (!flow.readable()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.flowmap.unreadable"));
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.editor.flowmap.title", "name", flow.name()), NamedTextColor.GOLD))
            .append(Component.text(" " + EditorCommand.kindWord(source, kind), NamedTextColor.GRAY))
            .append(Component.text(" " + (flow.enabled() ? EditorCommand.tr(source, "chat.button.stateOn") : EditorCommand.tr(source, "chat.button.stateOff")), flow.enabled() ? NamedTextColor.GREEN : NamedTextColor.RED))
      );

      String down = console ? "    |" : "    ▼";
      boolean first = true;
      if (!flow.startedBy().isEmpty()) {
         source.sendMessage(this.flowHeader(source, console ? "<-" : "←", "chat.editor.flowmap.from", "chat.editor.flowmap.fromHover", NamedTextColor.AQUA));
         for (FlowMap.Link link : flow.startedBy()) {
            source.sendMessage(this.flowLink(source, link, false));
         }

         source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
      }

      List<FlowMap.Stage> stages = flow.stages();
      for (int i = 0; i < stages.size(); i++) {
         FlowMap.Stage stage = stages.get(i);
         if (!first && stage.kind() == FlowMap.StageKind.PLAYER) {
            source.sendMessage(Component.empty()); // M43c: another way to type the command, not what comes next
         } else if (!first) {
            source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
         }

         first = false;
         this.flowStage(source, stage, console);
      }

      if (!flow.starts().isEmpty()) {
         source.sendMessage(Component.text(down, NamedTextColor.DARK_GRAY));
         source.sendMessage(this.flowHeader(source, console ? "->" : "→", "chat.editor.flowmap.next", "chat.editor.flowmap.nextHover", NamedTextColor.AQUA));
         for (FlowMap.Link link : flow.starts()) {
            source.sendMessage(this.flowLink(source, link, true));
         }
      }

      Component buttons = Component.text("  ");
      if (map.canEdit()) {
         String edit = kind == DraftTarget.Kind.COMMAND ? EditorCommand.ROOT + " form command " + flow.name() : EditorCommand.ROOT + " trigger " + flow.name();
         buttons = buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.edit") + "]", edit, EditorCommand.tr(source, "chat.editor.row.editHover"))).append(Component.text(" "));
      }

      source.sendMessage(buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.back") + "]", EditorCommand.ROOT + " show " + EditorCommand.singular(kind) + " " + flow.name(), EditorCommand.tr(source, "chat.editor.backHover"))));
      return 1;
   }

   private Component flowHeader(CommandSource source, String glyph, String labelKey, String hoverKey, NamedTextColor colour) {
      Component line = Component.text("  " + glyph + " " + EditorCommand.tr(source, labelKey), colour);
      return source instanceof ConsoleCommandSource ? line : line.hoverEvent(HoverEvent.showText(Component.text(EditorCommand.tr(source, hoverKey), NamedTextColor.GRAY)));
   }

   private void flowStage(CommandSource source, FlowMap.Stage stage, boolean console) {
      String glyph = console ? ">" : "▶";
      String label;
      String hover;
      switch (stage.kind()) {
         case PLAYER -> { label = "chat.editor.flowmap.stage.player"; hover = "chat.editor.flowmap.hover.player"; }
         case WHEN -> { label = "chat.editor.flowmap.stage.when"; hover = "chat.editor.flowmap.hover.when"; }
         case CHECK -> { glyph = console ? "?" : "◆"; label = "chat.editor.flowmap.stage.check"; hover = "chat.editor.flowmap.hover.check"; }
         case RUN -> { glyph = console ? "#" : "■"; label = "chat.editor.flowmap.stage.run"; hover = "chat.editor.flowmap.hover.run"; }
         case FAILURE -> { glyph = "!"; label = "chat.editor.flowmap.stage.failure"; hover = "chat.editor.flowmap.hover.failure"; }
         default -> { glyph = "!"; label = "chat.editor.flowmap.stage.error"; hover = "chat.editor.flowmap.hover.error"; }
      }

      boolean problem = stage.kind() == FlowMap.StageKind.FAILURE || stage.kind() == FlowMap.StageKind.ERROR;
      Component head = this.flowHeader(source, glyph, label, hover, problem ? NamedTextColor.YELLOW : NamedTextColor.AQUA);
      List<String> items = stage.items();
      if (items.isEmpty()) {
         String emptyKey = switch (stage.kind()) {
            case CHECK -> "chat.editor.flowmap.always";
            case WHEN, PLAYER -> "chat.editor.flowmap.noEvent";
            default -> "chat.editor.flowmap.noAction";
         };
         boolean fine = stage.kind() == FlowMap.StageKind.CHECK;
         source.sendMessage(head.append(Component.text("  " + EditorCommand.tr(source, emptyKey), fine ? NamedTextColor.GRAY : NamedTextColor.YELLOW)));
         return;
      }

      // What fits on one line stays beside its label (events and checks read as one phrase); otherwise the items are
      // listed underneath so the chat line does not wrap.
      boolean phrase = stage.kind() == FlowMap.StageKind.WHEN || stage.kind() == FlowMap.StageKind.CHECK;
      String joined = String.join(phrase ? " · " : "; ", items);
      if (stage.more() == 0 && (items.size() == 1 || phrase && joined.length() <= EditorCommand.FLOW_TEXT_WIDTH)) {
         source.sendMessage(head.append(Component.text("  " + EditorCommand.flowCut(console ? joined.replace(" · ", ", ") : joined, console), NamedTextColor.WHITE)));
         return;
      }

      source.sendMessage(head);
      for (String item : items) {
         source.sendMessage(Component.text("      " + EditorCommand.flowCut(item, console), NamedTextColor.WHITE));
      }

      if (stage.more() > 0) {
         source.sendMessage(Component.text("      " + EditorCommand.tr(source, "chat.editor.flowmap.more", "count", stage.more()), NamedTextColor.DARK_GRAY));
      }
   }

   /** One chained trigger: its name opens that trigger's own flow; a link that would not carry a run says why. */
   private Component flowLink(CommandSource source, FlowMap.Link link, boolean outgoing) {
      String command = EditorCommand.ROOT + " flow trigger " + link.name();
      Component name = Component.text(link.name(), NamedTextColor.GOLD);
      if (!(source instanceof ConsoleCommandSource)) {
         name = name.decoration(TextDecoration.UNDERLINED, true).clickEvent(ClickEvent.runCommand(command)).hoverEvent(HoverEvent.showText(Component.text(EditorCommand.tr(source, "chat.editor.flowmap.openHover", "name", link.name()), NamedTextColor.GRAY)));
      }

      String relation = "then".equals(link.relation())
         ? EditorCommand.tr(source, "chat.editor.flowmap.relation.then")
         : EditorCommand.tr(source, "chat.editor.flowmap.relation.action", "index", link.actionIndex());
      Component line = Component.text("      ").append(name).append(Component.text(" (" + relation + ")", NamedTextColor.GRAY));
      if (outgoing && link.block() != FlowMap.Block.NONE) {
         line = line.append(Component.text("  ! " + EditorCommand.tr(source, switch (link.block()) {
            case MISSING -> "chat.editor.flowmap.block.missing";
            case DISABLED -> "chat.editor.flowmap.block.disabled";
            default -> "chat.editor.flowmap.block.not_chain";
         }), NamedTextColor.YELLOW));
      }

      if (source instanceof ConsoleCommandSource) {
         line = line.append(Component.text("  " + EditorCommand.consoleCommand(command), NamedTextColor.DARK_GRAY));
      }

      return line;
   }
}
