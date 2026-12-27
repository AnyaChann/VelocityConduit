package com.bachcter.velocityconduit.util;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.VelocityConduit;
import java.util.regex.Pattern;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.Sound.Emitter;
import net.kyori.adventure.sound.Sound.Source;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

public class Usefuls {
   public static Component PREFIX = Component.text("[", NamedTextColor.GRAY)
      .append(Component.text("VelocityConduit", NamedTextColor.AQUA).append(Component.text("] ", NamedTextColor.GRAY)));

   public static void log(String message) {
      VelocityConduit.instance.getLogger().info("{}\u001b[0m", message);
   }

   /** Parses one authored message using the shared per-template Legacy / Raw / MiniMessage detector. */
   public static Component serializeColours(String message) {
      return MessageFormatParser.deserialize(message);
   }

   /** M33d: for a text the player receives: another plugin's tags (MiniPlaceholders) are resolved for them too. */
   public static Component serializeColours(String message, Player receiver) {
      return MessageFormatParser.deserialize(message, receiver);
   }

   /** M40c: as above, with the values a gradient needs beforehand ({@link MessageFormatParser#deserialize}). */
   public static Component serializeColours(String message, Player receiver, java.util.Map<String, String> values) {
      return MessageFormatParser.deserialize(message, receiver, values);
   }

   private static final Pattern URL_PATTERN = Pattern.compile("(?i)\\b((?:https?://)?(?:[a-z0-9-]+\\.)+[a-z]{2,}(?:/\\S*)?)");

   /** Sends a chat text: the addresses in it can be clicked, and one too long for the player's client comes in parts. */
   public static void chat(Player player, Component text) {
      chat(java.util.List.of(player), text);
   }

   public static void chat(Iterable<Player> players, Component text) {
      SafeText.Chat chat = new SafeText.Chat(linkifyComponent(text));
      for (Player player : players) {
         chat.forPlayer(player).forEach(player::sendMessage);
      }
   }

   public static Component linkifyComponent(Component component) {
      if (!SafeText.has(component, '.')) {
         return component;
      }

      return component.replaceText(
         (TextReplacementConfig)TextReplacementConfig.builder()
            .match(URL_PATTERN)
            .replacement(
               (match, builder) -> {
                  String rawUrl = match.group();
                  String clickUrl = !rawUrl.startsWith("http://") && !rawUrl.startsWith("https://") ? "https://" + rawUrl : rawUrl;
                  return ((TextComponent)Component.text(rawUrl).clickEvent(ClickEvent.openUrl(clickUrl)))
                     .hoverEvent(HoverEvent.showText(Component.text(com.bachcter.velocityconduit.i18n.Messages.server("chat.link.open", "url", clickUrl))));
               }
            )
            .build()
      );
   }

   /** The placeholders in force: the plugin's frozen registry once it has started, the built-ins before that (tests, tools). */
   public static com.bachcter.velocityconduit.registry.PlaceholderRegistry placeholders() {
      VelocityConduit plugin = VelocityConduit.instance;
      com.bachcter.velocityconduit.registry.RegistrySet set = plugin == null ? null : plugin.getRegistries();
      return set == null ? com.bachcter.velocityconduit.registry.PlaceholderRegistry.builtIn() : set.placeholders();
   }

   public static void playSound(Player player, String soundName) {
      playSound(player, soundName, 1.0F, 1.0F);
   }

   public static void playSound(Player player, String soundName, float volume, float pitch) {
      if (soundName != null && !soundName.isEmpty()) {
         Sound sound = Sound.sound(Key.key(soundName.toLowerCase()), Source.MASTER, volume, pitch);
         player.playSound(sound, Emitter.self());
      }
   }
}