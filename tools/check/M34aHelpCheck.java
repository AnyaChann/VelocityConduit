import com.bachcter.velocityconduit.commands.RootHelp;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M34a: {@code /velocityconduit} help and the answers to a wrong word. A tree shaped like the real one (a few
 * subcommands, one that needs a permission, the hidden legacy {@code web}) with {@link RootHelp}'s nodes at its end.
 * Pure: no proxy.
 */
public final class M34aHelpCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      check(ok, what, "");
   }

   private static void check(boolean ok, String what, Object detail) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what + " [" + detail + "]");
      }
   }

   private static final class Sender implements CommandSource {
      final boolean admin;
      final List<Component> messages = new ArrayList<>();

      Sender(boolean admin) {
         this.admin = admin;
      }

      @Override
      public Tristate getPermissionValue(String permission) {
         return this.admin || permission.endsWith(".info") ? Tristate.TRUE : Tristate.FALSE;
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      String plain() {
         StringBuilder text = new StringBuilder();
         for (Component message : this.messages) {
            text.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         }
         return text.toString();
      }
   }

   private static CommandDispatcher<CommandSource> dispatcher() {
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      CommandNode<CommandSource>[] rootNode = new CommandNode[1];
      RootHelp help = new RootHelp(() -> rootNode[0]);
      LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .then(LiteralArgumentBuilder.<CommandSource>literal("info").requires(s -> s.hasPermission("velocityconduit.info")).executes(c -> 1))
         .then(LiteralArgumentBuilder.<CommandSource>literal("reload").requires(s -> s.hasPermission("velocityconduit.reload")).executes(c -> 1))
         .then(LiteralArgumentBuilder.<CommandSource>literal("state").requires(s -> s.hasPermission("velocityconduit.state"))
            .then(LiteralArgumentBuilder.<CommandSource>literal("reset")
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("player", StringArgumentType.word()).executes(c -> 1))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("web").requires(s -> s.hasPermission("velocityconduit.web")).executes(c -> 1))
         .then(help.help())
         .then(help.fallback());
      rootNode[0] = dispatcher.register(root);
      return dispatcher;
   }

   private static String run(CommandDispatcher<CommandSource> dispatcher, Sender sender, String line) throws Exception {
      sender.messages.clear();
      dispatcher.execute(line, sender);
      return sender.plain();
   }

   public static void main(String[] args) throws Exception {
      CommandDispatcher<CommandSource> dispatcher = dispatcher();
      Sender admin = new Sender(true);
      Sender guest = new Sender(false);

      String list = run(dispatcher, admin, "velocityconduit help");
      check(list.contains("/vc info") && list.contains("/vc state") && list.contains("/vc reload") && list.contains("/vc help"),
         "help lists the subcommands there are", list);
      check(!list.contains("/vc web"), "and not the hidden legacy spelling", list);
      check(list.indexOf("  /vc info") < list.indexOf("  /vc help") && list.indexOf("  /vc help") < list.indexOf("  /vc reload")
         && list.indexOf("  /vc reload") < list.indexOf("  /vc state"), "in the order of the guide, not the order of registration", list);
      check(list.contains("the version, the maintainer"), "each with what it is for", list);
      check(!list.contains("<") && !list.contains("{"), "no placeholder or markup is left in the text", list);

      String usage = run(dispatcher, admin, "velocityconduit help state");
      check(usage.contains("/vc state") && usage.contains("reset") && usage.contains("<player>"), "help <name> shows how that subcommand is used", usage);

      String guestList = run(dispatcher, guest, "velocityconduit help");
      check(guestList.contains("/vc info") && guestList.contains("/vc help") && !guestList.contains("/vc reload") && !guestList.contains("/vc state"),
         "a sender without permission is shown only what they may use", guestList);
      String guestDetail = run(dispatcher, guest, "velocityconduit help reload");
      check(guestDetail.contains("Unknown subcommand 'reload'") && !guestDetail.contains("reset"),
         "help for a subcommand they may not use does not describe it", guestDetail);
      String guestDirect = run(dispatcher, guest, "velocityconduit reload");
      check(guestDirect.contains("Unknown subcommand 'reload'") && !guestDirect.contains("state"),
         "and typing it names no more than the list does", guestDirect);

      String near = run(dispatcher, admin, "velocityconduit hlep");
      check(near.contains("Unknown subcommand 'hlep'") && near.contains("Did you mean 'help'?") && near.contains("info, help"),
         "a mistyped subcommand says which word was wrong, what was meant, and what works", near);
      String far = run(dispatcher, admin, "velocityconduit banana");
      check(far.contains("Unknown subcommand 'banana'") && !far.contains("Did you mean") && far.contains("info, help"),
         "a word nothing is near gets no guess, only the list", far);

      String tail = run(dispatcher, admin, "velocityconduit info extra");
      check(tail.contains("'/vc info extra' is not used like that") && tail.contains("/vc info"), "a subcommand with a tail it does not take shows how it is used", tail);
      String badState = run(dispatcher, admin, "velocityconduit state nonsense");
      check(badState.contains("is not used like that") && badState.contains("/vc state") && badState.contains("reset"), "a nested subcommand shows its own usage", badState);

      System.out.println("\nM34aHelpCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
