package com.bachcter.velocityconduit.game;

import com.bachcter.velocityconduit.game.GameTable.Packet;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

/**
 * M43f: a dialog: texts, fields and buttons. The game itself puts the texts at the top, the fields below and the buttons at the
 * end. Games before 1.21.6 have no dialogs: they get the texts and buttons as chat lines.
 *
 * @param esc whether the player can leave it without pressing a button
 */
public record DialogLook(Component title, List<Part> parts, boolean esc) {
   /** What the names of our answers begin with. */
   static final String SPACE = "velocityconduit:";
   private static final Duration CHAT_LASTS = Duration.ofMinutes(10);

   public DialogLook {
      parts = List.copyOf(parts);
   }

   /** One piece of it. */
   public sealed interface Part {
   }

   /** @param wide how many dots of the screen it takes before it breaks; 0 for what the game does by itself */
   public record Text(Component text, int wide) implements Part {
      public Text(Component text) {
         this(text, 0);
      }
   }

   public record Button(Component label, Component tip) implements Part {
   }

   /** A piece whose value comes back under its name. */
   public sealed interface Input extends Part {
      String name();

      /** The value it has when nobody touches it. */
      String start();

      /** What the player's game sent, made to fit: a game can send anything. */
      String fit(String sent);
   }

   /**
    * @param most  how many letters
    * @param lines how many lines there are to write in
    * @param tall  how many of them are in sight at once
    * @param wide  how many dots of the screen it takes; 0 for what the game does by itself
    */
   public record Field(String name, Component label, String start, int most, int lines, int tall, int wide) implements Input {
      public Field(String name, Component label, String start, int most, int lines) {
         this(name, label, start, most, lines, lines, 0);
      }

      @Override
      public String fit(String sent) {
         return sent.length() > this.most ? sent.substring(0, this.most) : sent;
      }
   }

   public record Switch(String name, Component label, boolean on) implements Input {
      @Override
      public String start() {
         return String.valueOf(this.on);
      }

      @Override
      public String fit(String sent) {
         return String.valueOf(sent.equals("1") || sent.equals("true"));
      }
   }

   public record Range(String name, Component label, double low, double high, double step, double begin) implements Input {
      @Override
      public String start() {
         return plain(this.begin);
      }

      @Override
      public String fit(String sent) {
         try {
            double number = Double.parseDouble(sent);
            return number >= this.low && number <= this.high ? plain(number) : this.start();
         } catch (NumberFormatException e) {
            return this.start();
         }
      }

      private static String plain(double number) {
         return new java.math.BigDecimal(String.valueOf((float)number)).stripTrailingZeros().toPlainString();
      }
   }

   /** @param options each with its value and what is shown for it */
   public record Choice(String name, Component label, Map<String, Component> options, String start) implements Input {
      public Choice {
         options = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(options));
      }

      @Override
      public String fit(String sent) {
         return this.options.containsKey(sent) ? sent : this.start;
      }
   }

   /** Is told which button was pressed. */
   public interface Ears {
      /**
       * @param button which of the buttons, from 0
       * @param values what the fields held, by their names
       */
      void pressed(int button, Map<String, String> values);
   }

   private List<Button> buttons() {
      return this.parts.stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
   }

   /** What came back, or the starts of the fields where nothing did. */
   Map<String, String> values(Map<String, String> sent) {
      Map<String, String> values = new LinkedHashMap<>();
      for (Part part : this.parts) {
         if (part instanceof Input input) {
            String value = sent.get(input.name());
            values.put(input.name(), value == null ? input.start() : input.fit(value));
         }
      }
      return values;
   }

   // ---- in the game's own window

   /** @param token what the answers to this one are called */
   void show(Line line, String token) {
      line.send(new Out(line.table(), Packet.SHOW_DIALOG).number(0).tree(this.json(line.table().protocol(), token)));
   }

   private JsonObject json(int protocol, String token) {
      JsonObject dialog = new JsonObject();
      JsonArray body = new JsonArray(), inputs = new JsonArray(), actions = new JsonArray();
      for (Part part : this.parts) {
         if (part instanceof Text text) {
            JsonObject one = new JsonObject();
            one.addProperty("type", "minecraft:plain_message");
            one.add("contents", words(text.text(), protocol));
            if (text.wide() > 0) {
               one.addProperty("width", text.wide());
            }
            body.add(one);
         } else if (part instanceof Input input) {
            inputs.add(input(input, protocol));
         } else if (part instanceof Button button) {
            JsonObject one = new JsonObject(), action = new JsonObject();
            action.addProperty("type", "minecraft:dynamic/custom");
            action.addProperty("id", SPACE + token + "/" + actions.size());
            one.add("label", words(button.label(), protocol));
            if (button.tip() != null) {
               one.add("tooltip", words(button.tip(), protocol));
            }
            one.add("action", action);
            actions.add(one);
         }
      }

      dialog.addProperty("type", actions.isEmpty() ? "minecraft:notice" : "minecraft:multi_action");
      dialog.add("title", words(this.title, protocol));
      dialog.add("body", body);
      dialog.add("inputs", inputs);
      dialog.addProperty("can_close_with_escape", this.esc || actions.isEmpty());
      dialog.addProperty("pause", false);
      dialog.addProperty("after_action", "close");
      if (!actions.isEmpty()) {
         dialog.add("actions", actions);
         dialog.addProperty("columns", 2);
      }
      return dialog;
   }

   private static JsonObject input(Input input, int protocol) {
      JsonObject one = new JsonObject();
      one.addProperty("key", input.name());
      if (input instanceof Field field) {
         one.addProperty("type", "minecraft:text");
         one.add("label", words(field.label(), protocol));
         one.addProperty("initial", field.start());
         one.addProperty("max_length", field.most());
         if (field.wide() > 0) {
            one.addProperty("width", field.wide());
         }
         if (field.lines() > 1) {
            JsonObject lines = new JsonObject();
            lines.addProperty("max_lines", field.lines());
            lines.addProperty("height", Math.min(512, 9 * field.tall() + 11));
            one.add("multiline", lines);
         }
      } else if (input instanceof Switch toggle) {
         one.addProperty("type", "minecraft:boolean");
         one.add("label", words(toggle.label(), protocol));
         one.addProperty("initial", toggle.on());
      } else if (input instanceof Range range) {
         one.addProperty("type", "minecraft:number_range");
         one.add("label", words(range.label(), protocol));
         one.addProperty("start", range.low());
         one.addProperty("end", range.high());
         one.addProperty("step", range.step());
         one.addProperty("initial", range.begin());
      } else if (input instanceof Choice choice) {
         JsonArray options = new JsonArray();
         choice.options().forEach((id, shown) -> {
            JsonObject option = new JsonObject();
            option.addProperty("id", id);
            option.add("display", words(shown, protocol));
            option.addProperty("initial", id.equals(choice.start()));
            options.add(option);
         });
         one.addProperty("type", "minecraft:single_option");
         one.add("label", words(choice.label(), protocol));
         one.add("options", options);
      }
      return one;
   }

   private static JsonElement words(Component text, int protocol) {
      return Door.json(protocol).serializeToTree(text);
   }

   // ---- in chat

   /** The same as lines of chat. Fields cannot be filled in there: they keep what they start with. */
   public List<Component> chat(Ears ears) {
      List<Component> lines = new ArrayList<>();
      TextComponent.Builder row = Component.text();
      lines.add(this.title);
      this.parts.stream().filter(Text.class::isInstance).forEach(part -> lines.add(((Text)part).text()));
      Map<String, String> values = this.values(Map.of());
      List<Button> buttons = this.buttons();
      for (int index = 0; index < buttons.size(); index++) {
         int number = index;
         Button button = buttons.get(index);
         Component shown = Component.text("[").append(button.label()).append(Component.text("]")).clickEvent(
            ClickEvent.callback(player -> ears.pressed(number, values), ClickCallback.Options.builder().uses(1).lifetime(CHAT_LASTS).build()));
         row.append(button.tip() == null ? shown : shown.hoverEvent(HoverEvent.showText(button.tip())));
         if (index < buttons.size() - 1) {
            row.append(Component.text("  "));
         }
      }
      if (!buttons.isEmpty()) {
         lines.add(row.build());
      }
      return lines;
   }
}
