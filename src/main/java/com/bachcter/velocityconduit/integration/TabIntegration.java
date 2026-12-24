package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M38c: TAB. This plugin's placeholders inside TAB's texts, as {@code %velocityconduit_var:coins%} (the name they have for
 * MiniPlaceholders, which TAB can already read; this is for a proxy without it). The prefix keeps them apart from TAB's
 * own names. Adds no vocabulary of its own. Read by reflection (as checked in 6.3.0).
 */
public final class TabIntegration extends PluginApiIntegration {
   public static final String ID = "tab";
   static final Pattern TOKEN = Pattern.compile("%velocityconduit_([A-Za-z0-9_]+)(?::([^%]*))?%");
   /** How often TAB asks again, in milliseconds. */
   private static final int REFRESH = 1000;

   private volatile Bound bound;
   private volatile Object handler;

   private record Bound(Object api, ClassLoader loader, Method manager, Method register, Method bus, Method listen, Method unlisten,
                        Class<?> handler, Class<?> loaded, Method player) {
   }

   public TabIntegration() {
      super(ID, "TAB", ID);
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      Class<?> type = Class.forName("me.neznamy.tab.api.TabAPI", true, loader);
      Object api;
      try {
         api = type.getMethod("getInstance").invoke(null);
      } catch (InvocationTargetException e) {
         if (e.getCause() instanceof IllegalStateException) {
            return Messages.server("log.integration.plugin.apiNotReady");
         }
         throw e;
      }

      Class<?> bus = Class.forName("me.neznamy.tab.api.event.EventBus", false, loader);
      Class<?> handler = Class.forName("me.neznamy.tab.api.event.EventHandler", false, loader);
      this.bound = new Bound(api, loader, type.getMethod("getPlaceholderManager"),
         Class.forName("me.neznamy.tab.api.placeholder.PlaceholderManager", false, loader).getMethod("registerPlayerPlaceholder", Pattern.class, int.class, Function.class),
         type.getMethod("getEventBus"), bus.getMethod("register", Class.class, handler), bus.getMethod("unregister", handler), handler,
         Class.forName("me.neznamy.tab.api.event.plugin.TabLoadEvent", false, loader),
         Class.forName("me.neznamy.tab.api.TabPlayer", false, loader).getMethod("getPlayer"));
      return null;
   }

   @Override
   protected String how() {
      return Messages.server("log.integration.tab.names", "example", "%velocityconduit_player_name%");
   }

   @Override
   protected void listen(Context context, Services services) throws ReflectiveOperationException {
      Bound found = this.bound;
      if (found == null) {
         return;
      }

      this.offer(found);
      // "/tab reload" forgets every placeholder and then says it has loaded
      Object heard = Proxy.newProxyInstance(found.loader(), new Class<?>[] {found.handler()}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "equals":
               return proxy == args[0];
            case "hashCode":
               return System.identityHashCode(proxy);
            case "toString":
               return "VelocityConduit TAB listener";
            default:
               break;
         }

         try {
            this.offer(found);
         } catch (InvocationTargetException e) {
            this.failed(e.getCause() == null ? e : e.getCause());
         } catch (Exception | LinkageError e) {
            this.failed(e);
         }

         return null;
      });
      Object bus = found.bus().invoke(found.api());
      if (bus != null) {
         found.listen().invoke(bus, found.loaded(), heard);
         this.handler = heard;
      }
   }

   private void offer(Bound found) throws ReflectiveOperationException {
      Function<Matcher, Function<Object, String>> ours = token -> {
         String name = token.group(1);
         String argument = token.group(2);
         return viewer -> this.value(found, name, argument, viewer);
      };
      found.register().invoke(found.manager().invoke(found.api()), TOKEN, REFRESH, ours);
   }

   private String value(Bound found, String name, String argument, Object viewer) {
      return this.guarded(() -> {
         PlaceholderRegistry.Entry entry = Usefuls.placeholders().find(name);
         if (entry == null || entry.parameterised() != (argument != null) || !(found.player().invoke(viewer) instanceof Player player)) {
            return "";
         }

         return text(argument == null ? entry.value(player) : entry.value(player, argument));
      }, "");
   }

   /**
    * A value as plain text. TAB reads colour codes, tags and other {@code %placeholders%} in what it is given, and a value
    * may be something a player typed.
    */
   static String text(String value) {
      if (value == null || value.isEmpty()) {
         return "";
      }

      String now = value;
      String before;
      // taking one tag away can leave another ("<<red>red>")
      do {
         before = now;
         now = plain(before);
      } while (!now.equals(before));
      return now.indexOf('%') == now.lastIndexOf('%') ? now : now.replace("%", "");
   }

   @Override
   public void stop() {
      Bound found = this.bound;
      Object heard = this.handler;
      if (found != null && heard != null) {
         try {
            found.unlisten().invoke(found.bus().invoke(found.api()), heard);
         } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // the proxy is stopping, and TAB with it
         }
      }
   }
}
