package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.ItemLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.game.Screens;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.GameProfile;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** M43f: a menu on one player's screen, from its opening to its end. */
final class OpenMenu extends LiveScreens.Shown implements MenuLook.Ears {
   /** One tick of the game: nobody clicks faster, a game that was changed for it could. */
   private static final long CLICK_MILLIS = 50L;

   /** An item that is there, with its texts. */
   private static final class Placed {
      final MenuAction.Item item;
      final LiveScreens.Live texts;
      final String rest;
      Map<String, String> restValues;
      ItemLook look;

      Placed(MenuAction.Item item, List<com.bachcter.velocityconduit.types.CommandParameter> parameters) {
         this.item = item;
         List<String> all = new ArrayList<>(item.lines());
         all.add(item.name() == null ? "" : item.name());
         this.texts = new LiveScreens.Live(all, parameters);
         this.rest = item.amount() + "\n" + item.head();
      }
   }

   private final MenuAction action;
   private final ExecutionContext context;
   /** The run that opened it; null for a preview, where nothing happens. */
   private final ListRun run;
   private final LiveScreens.Live title;
   private final CompletableFuture<Void> over = new CompletableFuture<>();
   private final Map<MenuAction.Item, Placed> placed = new java.util.IdentityHashMap<>();
   /** By slot: the items whose conditions hold; the first one is seen. */
   private volatile Map<Integer, List<MenuAction.Item>> there = Map.of();
   private volatile boolean chosen;
   private long clicked;

   OpenMenu(MenuAction action, ExecutionContext context, ListRun run) {
      super(context.player());
      this.action = action;
      this.context = context;
      this.run = run;
      this.title = new LiveScreens.Live(List.of(action.title()), action.parameters());
   }

   /** Done when it is closed. */
   CompletableFuture<Void> over() {
      return this.over;
   }

   boolean isInForce() {
      return this.context.isInForce();
   }

   void open() {
      this.place();
      if (Screens.all().menu(this.player, this.look(), this)) {
         LiveScreens.all().opened(this);
      } else {
         this.over.complete(null); // nobody will ever close it
      }
   }

   void close() {
      this.chosen = true;
      Screens.all().closeMenu(this.player, this);
   }

   /** Asks every item's conditions. That happens when the menu opens and after a click, not all the time: a chance would flicker. */
   private synchronized void place() {
      Map<Integer, List<MenuAction.Item>> there = new HashMap<>();
      for (boolean fills : new boolean[]{false, true}) {
         for (MenuAction.Item item : this.action.items()) {
            if (item.fills() == fills && (item.check() == null || item.check().holds(this.context))) {
               for (int slot : item.slots()) {
                  if (!fills || !there.containsKey(slot)) {
                     there.computeIfAbsent(slot, number -> new ArrayList<>(1)).add(item);
                  }
               }
            }
         }
      }
      this.there = there;
   }

   private synchronized MenuLook look() {
      this.title.read(this.context);
      Map<Integer, ItemLook> items = new HashMap<>();
      Map<MenuAction.Item, ItemLook> made = new java.util.IdentityHashMap<>();
      this.there.forEach((slot, list) -> items.put(slot, made.computeIfAbsent(list.get(0), this::look)));
      return new MenuLook(this.title.text(0), this.action.rows(), items);
   }

   private ItemLook look(MenuAction.Item item) {
      Placed placed = this.placed.computeIfAbsent(item, one -> new Placed(one, this.action.parameters()));
      boolean changed = placed.texts.read(this.context) | placed.look == null;
      Map<String, String> rest = this.context.valuesIn(placed.rest, this.action.parameters());
      if (changed || !rest.equals(placed.restValues)) {
         placed.restValues = rest;
         int lines = item.lines().size();
         placed.look = new ItemLook(item.names(), this.amount(item.amount()), item.name() == null ? null : placed.texts.text(lines), placed.texts.texts(0, lines), item.glint(),
            item.head() == null ? null : this.head(this.context.fill(item.head(), this.action.parameters()).trim()), item.model());
      }
      return placed.look;
   }

   private int amount(String text) {
      String number = text == null ? "1" : this.context.fill(text, this.action.parameters()).trim();
      return number.matches("\\d{1,9}") ? Integer.parseInt(number) : 1;
   }

   private ItemLook.Head head(String whose) {
      if (whose.isEmpty()) {
         return null;
      }

      Player owner = whose.equalsIgnoreCase(this.player.getUsername()) ? this.player : com.bachcter.velocityconduit.VelocityConduit.instance == null ? null
         : com.bachcter.velocityconduit.VelocityConduit.instance.getProxy().getPlayer(whose).orElse(null);
      if (owner != null) {
         GameProfile.Property skin = owner.getGameProfile().getProperties().stream().filter(one -> one.getName().equals("textures")).findFirst().orElse(null);
         return new ItemLook.Head(owner.getUsername(), owner.getUniqueId(), skin == null ? null : skin.getValue(), skin == null ? null : skin.getSignature());
      }

      return whose.matches("\\w{1,16}") ? new ItemLook.Head(whose, null, null, null) : ItemLook.Head.skin(whose);
   }

   // ---- it stays up to date

   @Override
   long every() {
      return this.action.refresh();
   }

   @Override
   void refresh() {
      Screens.all().changeMenu(this.player, this, this.look());
   }

   @Override
   boolean isOver() {
      return this.over.isDone() || !this.player.isActive();
   }

   // ---- what the player does, on their connection's own thread: it only hands on

   @Override
   public void clicked(int slot, MenuLook.Click how) {
      long now = System.nanoTime() / 1_000_000L;
      MenuAction.Item item = this.there.getOrDefault(slot, List.of()).stream().filter(one -> one.actions() != null && one.answers(how)).findFirst().orElse(null);
      if (item == null || this.chosen || now - this.clicked < CLICK_MILLIS) {
         return;
      }

      this.clicked = now;
      this.chosen = item.close();
      ActionSequence.proxyScheduler().schedule(0L, () -> this.does(item, how));
   }

   private void does(MenuAction.Item item, MenuLook.Click how) {
      if (this.run != null) {
         // it can take as long as the player likes until they click: by then the chain that opened the menu is long over
         ExecutionContext own = this.context.withChain(null).withValues(Map.of(MenuAction.CLICK, how.name().toLowerCase(java.util.Locale.ROOT)));
         this.run.child(item.actions(), own, item.close() ? null : this::again).go();
      }
      if (item.close()) {
         // now, not before: an action that opened another menu has already put it in the place of this one, and the mouse stays where it is
         Screens.all().closeMenu(this.player, this);
      }
   }

   /** What it did may have changed what is there. */
   private void again() {
      if (!this.isOver()) {
         this.place();
         this.refresh();
      }
   }

   @Override
   public void closed(boolean byHand) {
      LiveScreens.all().closed(this);
      ActionSequence.proxyScheduler().schedule(0L, () -> {
         this.over.complete(null);
         if (byHand && this.run != null && this.action.onClose() != null && this.player.isActive()) {
            this.run.child(this.action.onClose(), this.context.withChain(null), null).go();
         }
      });
   }
}
