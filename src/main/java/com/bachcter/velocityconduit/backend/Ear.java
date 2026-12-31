package com.bachcter.velocityconduit.backend;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

/** M43d: hears what a command on the server says to the one who runs it. What goes wrong is said in red. */
@FunctionalInterface
interface Ear {
   void hear(boolean red, String text);

   /** The game's own commands that show who speaks. */
   Set<String> SPEAKS = Set.of("say", "me", "tell", "msg", "w", "teammsg", "tm");

   /**
    * Runs a line for the console, listened to; false when there is no such command. A plugin gets the console itself with an
    * ear on it, so that it finds a console, by name and by kind (and gets it from here: today's Paper would hand it the bare
    * one). The game's own commands answer only to a sender of Paper's making. That one has a name of its own
    * ("[FeedbackForwardingSender] Hello"), so those that show the name get the console, unheard, and so do all of them on
    * a server that cannot make one.
    */
   static boolean run(String line, Ear ear) {
      String text = line.trim().replaceFirst("^/", "");
      String[] words = text.split("\\s+");
      Command found = command(words[0]);
      if (found != null && !found.getClass().getSimpleName().contains("Vanilla")) {
         found.execute(heard(Bukkit.getConsoleSender(), ear), words[0], Arrays.copyOfRange(words, 1, words.length));
         return true;
      }

      return Bukkit.dispatchCommand(speaks(line) ? Bukkit.getConsoleSender() : made(ear), text);
   }

   private static CommandSender made(Ear ear) {
      try {
         return Paper.sender(ear);
      } catch (NoSuchMethodError | NoClassDefFoundError old) {
         return Bukkit.getConsoleSender();
      }
   }

   private static CommandSender heard(CommandSender console, Ear ear) {
      return (CommandSender)Proxy.newProxyInstance(Ear.class.getClassLoader(), new Class<?>[]{ConsoleCommandSender.class}, (self, method, args) -> {
         if (method.getName().equals("equals")) {
            return args[0] == self || console.equals(args[0]);
         }

         if (args != null && method.getName().startsWith("send") && method.getName().endsWith("Message")) {
            for (Object arg : args) {
               hear(method.getName(), arg, ear);
            }
         }

         try {
            return method.invoke(console, args);
         } catch (InvocationTargetException e) {
            throw e.getCause();
         }
      });
   }

   static boolean speaks(String line) {
      String last = line.trim().replaceFirst("^/", "").toLowerCase(Locale.ROOT).replaceFirst("^(minecraft:)?execute\\s.*\\srun\\s+", "");
      return SPEAKS.contains(first(last).replaceFirst("^minecraft:", ""));
   }

   private static String first(String line) {
      return line.trim().replaceFirst("^/", "").split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
   }

   /** One of the game's own command tree (also what a plugin put there) is wrapped in a class with "Vanilla" in its name. */
   private static Command command(String name) {
      try {
         return ((CommandMap)Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer())).getCommand(name.toLowerCase(Locale.ROOT));
      } catch (ReflectiveOperationException | RuntimeException e) {
         return null;
      }
   }

   private static void hear(String method, Object said, Ear ear) {
      if (said instanceof String text) {
         if (method.equals("sendRichMessage")) {
            Paper.hear(MiniMessage.miniMessage().deserialize(text), ear);
         } else {
            ear.hear(text.startsWith("\u00a7c"), text.replaceAll("\u00a7.", ""));
         }
      } else if (said instanceof String[] texts) {
         for (String text : texts) {
            hear(method, text, ear);
         }
      } else if (said != null && !(said instanceof java.util.UUID)) {
         try {
            Paper.hear(said, ear);
         } catch (NoClassDefFoundError spigot) {
            // it has none of Paper's texts
         }
      }
   }

   /** What only Paper and its forks have; Spigot never loads it. */
   final class Paper {
      private Paper() {
      }

      static CommandSender sender(Ear ear) {
         return Bukkit.createCommandSender(text -> hear(text, ear));
      }

      static void hear(Object said, Ear ear) {
         if (said instanceof ComponentLike like && !(said instanceof Audience)) {
            Component text = like.asComponent();
            ear.hear(isRed(text), PlainTextComponentSerializer.plainText().serialize(text));
         }
      }

      /** From its first letter on, wherever that colour stands. */
      private static boolean isRed(Component text) {
         return NamedTextColor.RED.equals(text.color()) || text.color() == null && text instanceof TextComponent plain && plain.content().isEmpty()
            && !text.children().isEmpty() && isRed(text.children().get(0));
      }
   }
}
