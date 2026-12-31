package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;

/**
 * M43f: {@code dialog}: a window with texts, fields and buttons. What a button does runs when it is pressed, as a run of its own
 * that knows what is in the fields. A game without dialogs (before 1.21.6) gets the texts and buttons as chat lines.
 */
public final class DialogAction implements FlowAction, VisibleAction {
   /**
    * One piece as it is written.
    *
    * @param kind    text, field, switch, range, choice or button
    * @param name    what its value is called; null for a text and a button
    * @param label   what is written on or beside it
    * @param tip     what a button says when the mouse is over it, or null
    * @param start   what it holds at first; may have placeholders in a field
    * @param options of a choice: each value with what is shown for it
    * @param numbers of a range: low, high, step; of a field: how many letters and how many lines
    * @param actions of a button, or null
    */
   public record Piece(String kind, String name, String label, String tip, String start, Map<String, String> options, List<Double> numbers, ActionSequence actions) {
      public Piece {
         options = options == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(options));
         numbers = numbers == null ? List.of() : List.copyOf(numbers);
      }

      boolean isButton() {
         return this.kind.equals("button");
      }
   }

   private final String title;
   private final List<Piece> pieces;
   private final boolean esc;
   private final List<CommandParameter> parameters;

   /** @param esc whether the player can leave it without pressing a button */
   public DialogAction(String title, List<Piece> pieces, boolean esc, List<CommandParameter> parameters) {
      this.title = title;
      this.pieces = List.copyOf(pieces);
      this.esc = esc;
      this.parameters = List.copyOf(parameters);
   }

   public List<Piece> pieces() {
      return this.pieces;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      throw new IllegalStateException("dialog needs the run it belongs to");
   }

   @Override
   public Flow begin(ExecutionContext context, ListRun run) {
      List<Piece> buttons = this.pieces.stream().filter(Piece::isButton).toList();
      this.show(context, (button, values) -> {
         ActionSequence list = button < buttons.size() ? buttons.get(button).actions() : null;
         if (list != null && context.isInForce()) {
            // on the connection's own thread: it only hands on. The chain that opened the dialog is long over by now
            ActionSequence.proxyScheduler().schedule(0L, () -> run.child(list, context.withChain(null).withValues(values), null).go());
         }
      });
      return () -> Turn.OVER;
   }

   /** The viewer sees it, and its buttons do nothing. */
   @Override
   public Runnable show(ExecutionContext context) {
      this.show(context, (button, values) -> { });
      Player player = context.player();
      return Screens.all().hasDialogs(player) ? () -> Screens.all().closeEverything(player) : null;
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

   private void show(ExecutionContext context, DialogLook.Ears ears) {
      Player player = context.player();
      DialogLook look = this.look(context);
      if (!Screens.all().hasDialogs(player) || !Screens.all().dialog(player, look, ears)) {
         look.chat(ears).forEach(player::sendMessage);
      }
   }

   private DialogLook look(ExecutionContext context) {
      List<DialogLook.Part> parts = new ArrayList<>();
      for (Piece piece : this.pieces) {
         Component label = context.shown(piece.label(), this.parameters);
         parts.add(switch (piece.kind()) {
            case "text" -> new DialogLook.Text(label);
            case "button" -> new DialogLook.Button(label, piece.tip() == null ? null : context.shown(piece.tip(), this.parameters));
            case "field" -> {
               int most = piece.numbers().get(0).intValue();
               String start = piece.start() == null ? "" : context.fill(piece.start(), this.parameters);
               yield new DialogLook.Field(piece.name(), label, start.length() > most ? start.substring(0, most) : start, most, piece.numbers().get(1).intValue());
            }
            case "switch" -> new DialogLook.Switch(piece.name(), label, "true".equals(piece.start()));
            case "range" -> new DialogLook.Range(piece.name(), label, piece.numbers().get(0), piece.numbers().get(1), piece.numbers().get(2), Double.parseDouble(piece.start()));
            default -> {
               Map<String, Component> options = new LinkedHashMap<>();
               piece.options().forEach((id, shown) -> options.put(id, context.shown(shown, this.parameters)));
               yield new DialogLook.Choice(piece.name(), label, options, piece.start());
            }
         });
      }
      return new DialogLook(context.shown(this.title, this.parameters), parts, this.esc);
   }

   @Override
   public List<ActionSequence> lists() {
      return this.parts().stream().map(Part::list).toList();
   }

   @Override
   public List<Part> parts() {
      List<Part> parts = new ArrayList<>();
      for (int index = 0; index < this.pieces.size(); index++) {
         if (this.pieces.get(index).actions() != null) {
            parts.add(new Part("parts", index + 1, null, this.pieces.get(index).actions()));
         }
      }
      return parts;
   }
}
