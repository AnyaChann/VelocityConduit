package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.SafeText;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.kyori.adventure.text.Component;

/**
 * M43f: what stays on players' screens and follows its values: sidebars and open menus. One clock, which runs only while there
 * is any, asks each of them when it is due; a text is only written again when a value in it has changed, and only that one.
 */
public final class LiveScreens {
   private static final long TICK = 50L;
   /** How long one look at all of them may take; the rest gets its turn in the next tick. */
   private static final long SHARE = 20_000_000L;
   private static volatile LiveScreens all;

   /** Calls something every 50 milliseconds, and returns how to end that. */
   @FunctionalInterface
   public interface Ticker {
      Runnable start(Runnable tick);
   }

   /** Something that is shown to one player. */
   abstract static class Shown {
      final Player player;
      private volatile long due;
      /** Whether it is written anew: then it is read at the next look, also when its values never are. */
      private volatile boolean anew;

      Shown(Player player) {
         this.player = player;
      }

      /** How often its values are read again, in milliseconds; 0 for never. */
      abstract long every();

      /** Reads its values again and shows what has changed. */
      abstract void refresh();

      /** Whether it is on the screen no more. */
      abstract boolean isOver();
   }

   private final LongSupplier clock;
   private final Ticker ticker;
   private final Consumer<Throwable> onError;
   private final Map<Player, Bar> bars = new ConcurrentHashMap<>();
   private final Map<Player, Shown> menus = new ConcurrentHashMap<>();
   private final AtomicBoolean ticking = new AtomicBoolean();
   private Runnable stopTicker;
   private int next;

   /** @param clock milliseconds that only go forward */
   public LiveScreens(LongSupplier clock, Ticker ticker, Consumer<Throwable> onError) {
      this.clock = clock;
      this.ticker = ticker;
      this.onError = onError;
   }

   /** The one of this proxy. */
   public static LiveScreens all() {
      LiveScreens one = all;
      if (one == null) {
         synchronized (LiveScreens.class) {
            one = all;
            if (one == null) {
               one = new LiveScreens(() -> System.nanoTime() / 1_000_000L,
                  tick -> VelocityConduit.instance.getProxy().getScheduler().buildTask(VelocityConduit.instance, tick).delay(TICK, TimeUnit.MILLISECONDS).repeat(TICK, TimeUnit.MILLISECONDS).schedule()::cancel,
                  error -> VelocityConduit.instance.getLogger().warn(Messages.server("log.screens.failed"), error));
               all = one;
            }
         }
      }
      return one;
   }

   /** For checks: another clock and another ticker; null for the usual ones. */
   public static void use(LiveScreens screens) {
      all = screens;
   }

   /** Why nothing can be shown to that player, or null. */
   static Text trouble(Player player) {
      Screens.Trouble trouble = Screens.all().trouble(player);
      return trouble == null ? null : trouble == Screens.Trouble.VELOCITY ? Text.of("runtime.screens.velocity", "missing", Screens.missing())
         : Text.of("runtime.screens.version", "version", player.getProtocolVersion().getMostRecentSupportedVersion());
   }

   // ---- texts that follow their values

   /** Texts whose components are only made again when a value in them has changed. */
   static final class Live {
      private final List<String> templates;
      private final String together;
      private final List<CommandParameter> parameters;
      private final Component[] made;
      private Map<String, String> values;

      Live(List<String> templates, List<CommandParameter> parameters) {
         this.templates = templates;
         this.together = String.join("\n", templates);
         this.parameters = parameters;
         this.made = new Component[templates.size()];
      }

      /** @return whether anything has changed */
      boolean read(ExecutionContext context) {
         Map<String, String> now = context.valuesIn(this.together, this.parameters);
         if (now.equals(this.values)) {
            return false;
         }

         for (int index = 0; index < this.made.length; index++) {
            String template = this.templates.get(index);
            Map<String, String> own = new LinkedHashMap<>();
            boolean changed = this.values == null;
            for (Map.Entry<String, String> value : now.entrySet()) {
               if (template.contains(value.getKey())) {
                  own.put(value.getKey(), value.getValue());
                  changed = changed || !Objects.equals(this.values.get(value.getKey()), value.getValue());
               }
            }
            if (changed) {
               this.made[index] = SafeText.fit(context.format(template, own), context.receiver());
            }
         }
         this.values = now;
         return true;
      }

      Component text(int index) {
         return this.made[index];
      }

      List<Component> texts(int from, int to) {
         return List.of(this.made).subList(from, to);
      }
   }

   // ---- sidebars

   private final class Bar extends Shown {
      private volatile SidebarAction action;
      private final ExecutionContext context;
      private final boolean preview;
      private final long began = LiveScreens.this.clock.getAsLong();
      private volatile long until;
      private Live live;

      Bar(SidebarAction action, ExecutionContext context, boolean preview) {
         super(context.receiver());
         this.action = action;
         this.context = context;
         this.preview = preview;
         this.until = this.end(action);
      }

      private long end(SidebarAction action) {
         return action.shownMillis() > 0L ? this.began + action.shownMillis() : Long.MAX_VALUE;
      }

      @Override
      long every() {
         return this.action.refresh();
      }

      @Override
      boolean isOver() {
         return LiveScreens.this.bars.get(this.player) != this || !this.player.isActive();
      }

      @Override
      synchronized void refresh() {
         if (this.live == null) {
            this.live = this.action.texts();
         }
         if (this.live.read(this.context) && LiveScreens.this.bars.get(this.player) == this) {
            Screens.all().sidebar(this.player, this.live.text(0), this.live.texts(1, this.live.made.length));
         }
      }

      /** The same sidebar as it is written now. */
      synchronized void becomes(SidebarAction now) {
         this.action = now;
         this.until = this.end(now);
         this.live = null;
         super.anew = true;
      }
   }

   /** @return takes it away again, unless another one has taken its place */
   Runnable sidebar(SidebarAction action, ExecutionContext context, boolean preview) {
      Bar bar = new Bar(action, context, preview);
      this.bars.put(bar.player, bar);
      bar.refresh();
      this.follow(bar);
      return () -> this.takeAway(bar);
   }

   private void takeAway(Bar bar) {
      if (this.bars.remove(bar.player, bar)) {
         Screens.all().clearSidebar(bar.player);
      }
   }

   public void clearSidebar(Player player) {
      Bar bar = this.bars.get(player);
      if (bar != null) {
         this.takeAway(bar);
      }
   }

   /**
    * The files were read again. A sidebar that is still written at its place goes on as it is written there now; one that is
    * not goes away, and so does a menu of a definition that has changed: what it would do may not be wanted any more.
    */
   public void reloaded(Collection<ActionSequence> lists) {
      if (this.bars.isEmpty() && this.menus.isEmpty()) {
         return;
      }

      Map<String, SidebarAction> written = new ConcurrentHashMap<>();
      for (ActionSequence list : lists) {
         for (ActionSequence.Step step : list.everyStep()) {
            if (step.action() instanceof SidebarAction sidebar) {
               written.put(sidebar.where(), sidebar);
            }
         }
      }

      for (Bar bar : this.bars.values()) {
         if (!bar.preview && !bar.context.isInForce()) {
            SidebarAction now = written.get(bar.action.where());
            if (now == null) {
               this.takeAway(bar);
            } else {
               bar.becomes(now);
               this.follow(bar);
            }
         }
      }
      for (Shown menu : this.menus.values()) {
         if (menu instanceof OpenMenu open && !open.isInForce()) {
            open.close();
         }
      }
   }

   // ---- menus

   void opened(OpenMenu menu) {
      this.menus.put(menu.player, menu);
      this.follow(menu);
   }

   void closed(OpenMenu menu) {
      this.menus.remove(menu.player, menu);
   }

   // ---- the clock

   private void follow(Shown shown) {
      shown.due = this.clock.getAsLong() + shown.every();
      synchronized (this) {
         if (this.stopTicker == null) {
            this.stopTicker = this.ticker.start(this::tick);
         }
      }
   }

   public void tick() {
      if (!this.ticking.compareAndSet(false, true)) {
         return; // other plugins' placeholders can be slow: then the last look is still at it
      }

      try {
         List<Shown> shown = new ArrayList<>(this.bars.values());
         shown.addAll(this.menus.values());
         if (shown.isEmpty()) {
            this.rest();
            return;
         }

         long now = this.clock.getAsLong(), began = System.nanoTime();
         int from = this.next >= shown.size() ? 0 : this.next;
         this.next = 0;
         for (int count = 0; count < shown.size(); count++) {
            int at = (from + count) % shown.size();
            if (System.nanoTime() - began > SHARE) {
               this.next = at;
               return;
            }
            this.look(shown.get(at), now);
         }
      } finally {
         this.ticking.set(false);
      }
   }

   private void look(Shown shown, long now) {
      try {
         if (shown.isOver()) {
            this.bars.remove(shown.player, shown);
            this.menus.remove(shown.player, shown);
         } else if (shown instanceof Bar bar && now >= bar.until) {
            this.takeAway(bar);
         } else if (shown.anew || shown.every() > 0L && now >= shown.due) {
            shown.anew = false;
            shown.due = now + shown.every();
            shown.refresh();
         }
      } catch (RuntimeException e) {
         shown.due = now + 60_000L; // the next look at it can wait: it would most likely say the same again
         this.onError.accept(e);
      }
   }

   private synchronized void rest() {
      if (this.stopTicker != null && this.bars.isEmpty() && this.menus.isEmpty()) {
         this.stopTicker.run();
         this.stopTicker = null;
      }
   }

   public void left(Player player) {
      this.bars.remove(player);
      this.menus.remove(player);
   }

   /** The plugin ends: {@link Screens#stop} clears the screens. */
   public synchronized void stop() {
      this.bars.clear();
      this.menus.clear();
      if (this.stopTicker != null) {
         this.stopTicker.run();
         this.stopTicker = null;
      }
   }
}
