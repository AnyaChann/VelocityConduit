package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.ItemLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.util.GameProfile;
import java.util.ArrayList;
import java.util.List;

/** M43f: {@code menu}: a chest with items to click. What an item does runs when it is clicked, as a run of its own. */
public final class MenuAction implements FlowAction, VisibleAction {
   public static final String CLICK = "click";
   /** What the actions of an item can read besides everything else: how it was clicked. */
   public static final List<CommandParameter> VALUES = List.of(new CommandParameter(CLICK, "word"));

   /**
    * One item.
    *
    * @param slots   where it lies, counted from 0
    * @param fills   whether it only lies where nothing else does
    * @param names   what it is; the first one the player's game knows
    * @param amount  a number, or a text that becomes one
    * @param name    null for the game's own
    * @param head    whose head: a player's name, or a skin; null for a plain one
    * @param check   what has to hold for it to be there, or null
    * @param click   the only way of clicking it that does something, or null
    * @param close   whether the menu closes then
    * @param actions what happens, or null
    */
   public record Item(
      List<Integer> slots, boolean fills, List<String> names, String amount, String name, List<String> lines, boolean glint, String head, int model, ActionCheck check, MenuLook.Click click,
      boolean close, ActionSequence actions
   ) {
      public Item {
         slots = List.copyOf(slots);
         names = List.copyOf(names);
         lines = List.copyOf(lines);
      }

      boolean answers(MenuLook.Click how) {
         return this.click == null || this.click == how;
      }
   }

   private final String title;
   private final int rows;
   private final List<Item> items;
   private final long refresh;
   private final boolean givesWay;
   private final boolean waits;
   private final ActionSequence onClose;
   private final List<CommandParameter> parameters;

   /**
    * @param refresh  how often its values are read again in milliseconds, or 0
    * @param givesWay whether a menu of the server behind stays, and this one is not opened
    * @param waits    whether the next action waits until the menu is closed
    * @param onClose  what happens when the player closes it without a click, or null
    */
   public MenuAction(
      String title, int rows, List<Item> items, long refresh, boolean givesWay, boolean waits, ActionSequence onClose, List<CommandParameter> parameters
   ) {
      this.title = title;
      this.rows = rows;
      this.items = List.copyOf(items);
      this.refresh = refresh;
      this.givesWay = givesWay;
      this.waits = waits;
      this.onClose = onClose;
      this.parameters = List.copyOf(parameters);
   }

   String title() {
      return this.title;
   }

   int rows() {
      return this.rows;
   }

   public List<Item> items() {
      return this.items;
   }

   long refresh() {
      return this.refresh;
   }

   ActionSequence onClose() {
      return this.onClose;
   }

   List<CommandParameter> parameters() {
      return this.parameters;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      throw new IllegalStateException("menu needs the run it belongs to");
   }

   @Override
   public Flow begin(ExecutionContext context, ListRun run) {
      Player player = context.player();
      Text trouble = LiveScreens.trouble(player);
      if (trouble != null) {
         throw new Failed(trouble);
      }

      if (this.givesWay && Screens.all().hasServerMenu(player)) {
         return () -> Turn.OVER;
      }

      OpenMenu menu = new OpenMenu(this, context, run);
      menu.open();
      return () -> this.waits && !menu.over().isDone() ? Turn.askAgainAfter(menu.over()) : Turn.OVER;
   }

   /** The viewer sees it, and a click does nothing but close it where it would. */
   @Override
   public Runnable show(ExecutionContext context) {
      if (LiveScreens.trouble(context.player()) != null) {
         return null;
      }

      OpenMenu menu = new OpenMenu(this, context, null);
      menu.open();
      return menu::close;
   }

   /** Whose head it is: of somebody who is here, of a name, or a skin. @param viewer who looks at it, or null */
   public static ItemLook.Head head(String whose, Player viewer) {
      if (whose.isEmpty()) {
         return null;
      }

      Player owner = viewer != null && whose.equalsIgnoreCase(viewer.getUsername()) ? viewer : com.bachcter.velocityconduit.VelocityConduit.instance == null ? null
         : com.bachcter.velocityconduit.VelocityConduit.instance.getProxy().getPlayer(whose).orElse(null);
      if (owner != null) {
         GameProfile.Property skin = owner.getGameProfile().getProperties().stream().filter(one -> one.getName().equals("textures")).findFirst().orElse(null);
         return new ItemLook.Head(owner.getUsername(), owner.getUniqueId(), skin == null ? null : skin.getValue(), skin == null ? null : skin.getSignature());
      }

      return whose.matches("\\w{1,16}") ? new ItemLook.Head(whose, null, null, null) : ItemLook.Head.skin(whose);
   }

   /** M44c: the same, for somebody who goes on with something else once it is closed. @return false when it cannot be shown */
   public boolean show(ExecutionContext context, Runnable closed) {
      if (LiveScreens.trouble(context.player()) != null) {
         return false;
      }

      OpenMenu menu = new OpenMenu(this, context, null);
      menu.open();
      menu.over().thenRun(closed);
      return true;
   }

   @Override
   public void run(ExecutionContext context) {
      FlowAction.super.run(context);
   }

   @Override
   public boolean staysUntilTakenAway() {
      return true;
   }

   @Override
   public boolean runsWhenPressed() {
      return true;
   }

   @Override
   public List<ActionSequence> lists() {
      return this.parts().stream().map(Part::list).toList();
   }

   @Override
   public List<Part> parts() {
      List<Part> parts = new ArrayList<>();
      for (int index = 0; index < this.items.size(); index++) {
         if (this.items.get(index).actions() != null) {
            parts.add(new Part("items", index + 1, this.items.get(index).check(), this.items.get(index).actions()));
         }
      }
      if (this.onClose != null) {
         parts.add(new Part("on_close", 0, null, this.onClose));
      }
      return parts;
   }
}
