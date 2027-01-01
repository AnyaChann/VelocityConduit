package com.bachcter.velocityconduit.commands;

import java.util.List;

/** M44b: help by what one wants to do. Every command that can be typed stands in it, with what it is for. */
final class HelpScreens {
   private record Topic(String id, String name, String about, List<String[]> lines) {
   }

   private static String[] line(String typed, String key) {
      return new String[] {typed, key};
   }

   private static final List<Topic> TOPICS = List.of(
      new Topic("create", "chat.page.help.create", "chat.page.help.createAbout", List.of(
         line("new <command|trigger> <name> [file]", "chat.usage.new"),
         line("copy <command|trigger> <source> <name>", "chat.usage.copy"),
         line("presets [use <id> [input=value ...]]", "chat.usage.presets"),
         line("presets save <id> from <command|trigger> <name>", "chat.usage.presetSave"))),
      new Topic("find", "chat.page.help.find", "chat.page.help.findAbout", List.of(
         line("find <text>", "chat.usage.find"),
         line("search <command|trigger> <text>", "chat.usage.search"),
         line("commands [page]", "chat.usage.commands"),
         line("triggers [page]", "chat.usage.triggers"),
         line("show <command|trigger> <name>", "chat.usage.show"),
         line("flow <command|trigger> <name>", "chat.usage.flow"))),
      new Topic("edit", "chat.page.help.edit", "chat.page.help.editAbout", List.of(
         line("set <command|trigger> <name> <field> <value>", "chat.usage.set"),
         line("unset <command|trigger> <name> <field>", "chat.usage.unset"),
         line("change command <name> [type] key=value ...", "chat.usage.change"),
         line("if <command|trigger> <name> <field>", "chat.usage.if"),
         line("actions <command|trigger> <name>", "chat.usage.actions"),
         line("action add <command|trigger> <name> <type> <text>", "chat.usage.actionAdd"),
         line("action edit|copy|delete|move <kind> <name> <index> ...", "chat.usage.action"),
         line("subcommands <name>", "chat.usage.subcommands"),
         line("sub add|rename|delete|move <name> <child> ...", "chat.usage.sub"),
         line("usage add|copy|delete|move <name> ...", "chat.usage.usage"),
         line("step add|edit|delete|copy|move <name> ...", "chat.usage.steps"),
         line("enable|disable <command|trigger> <name>", "chat.usage.enable"),
         line("rename <command|trigger> <from> <to>", "chat.usage.rename"),
         line("delete <command|trigger> <name>", "chat.usage.delete"))),
      new Topic("windows", "chat.page.help.windows", "chat.page.help.windowsAbout", List.of(
         line("windows on|off", "chat.usage.windows"),
         line("action chest <command|trigger> <name> <index>", "chat.usage.chest"),
         line("chest find <text>", "chat.usage.chestFind"),
         line("action part <command|trigger> <name> <index> items.<number>", "chat.usage.part"))),
      new Topic("save", "chat.page.help.save", "chat.page.help.saveAbout", List.of(
         line("review", "chat.usage.review"),
         line("undo | redo", "chat.usage.undo"),
         line("diff", "chat.usage.diff"),
         line("cancel", "chat.usage.cancel"))),
      new Topic("try", "chat.page.help.try", "chat.page.help.tryAbout", List.of(
         line("play <command|trigger> <name>", "chat.usage.play"),
         line("trigger <name> condition test [player]", "chat.usage.conditionTest"),
         line("preview", "chat.usage.preview"),
         line("dryrun [event <e>] [player <name>] [server <s>] ...", "chat.usage.dryrun"))),
      new Topic("files", "chat.page.help.files", "chat.page.help.filesAbout", List.of(
         line("files commands|triggers", "chat.usage.files"),
         line("file create|rename|delete <command|trigger> <file> ...", "chat.usage.file"),
         line("backups", "chat.usage.backups"),
         line("export definition|file|chain|all ...", "chat.usage.export"),
         line("import <file>|show|resolve|review|confirm|cancel", "chat.usage.import"))));

   private HelpScreens() {
   }

   static void help(ChatSheet sheet) {
      Topic open = TOPICS.stream().filter(one -> one.id().equals(sheet.at.extra())).findFirst().orElse(null);
      if (open == null) {
         sheet.crumbs(sheet.tr("chat.editor.menu.help"), sheet.tr("chat.page.home"), EditorCommand.ROOT);
         sheet.page.line();
         for (Topic one : TOPICS) {
            sheet.page.add((one == TOPICS.get(TOPICS.size() - 1) ? ChatPage.end() : ChatPage.node()).add(ChatPage.run(sheet.tr(one.name()), ChatPage.ACT, EditorCommand.ROOT + " help " + one.id(), sheet.tr("chat.page.helpHover")))
               .at(150, ChatPage.giving(sheet.tr(one.about()), ChatPage.DIM)));
         }
         sheet.page.foot().add(sheet.weditor());
         return;
      }

      sheet.crumbs(sheet.tr(open.name()), sheet.tr("chat.page.home"), EditorCommand.ROOT, sheet.tr("chat.editor.menu.help"), EditorCommand.ROOT + " help");
      sheet.page.line();
      for (String[] one : open.lines()) {
         String about = sheet.tr(one[1]);
         String typed = EditorCommand.ROOT + " " + one[0].replaceAll("[<\\[|].*", "").replaceAll("\\S*$", "").stripTrailing() + " ";
         String whole = one[0].matches("[a-z]+") ? EditorCommand.ROOT + " " + one[0] : typed;
         sheet.page.add(ChatPage.node(ChatPage.type(ChatPage.text(ChatPage.cut(one[0], 136), ChatPage.ACT), whole, EditorCommand.ROOT + " " + one[0] + "\n" + ChatWords.upper(about))).at(150, ChatPage.giving(about, ChatPage.DIM)));
      }
      sheet.page.close();
      sheet.page.foot().add(sheet.weditor()).right(ChatPage.text(sheet.tr("chat.page.helpHint"), ChatPage.DIM));
   }
}
