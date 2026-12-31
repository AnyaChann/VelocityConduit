import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.RunValues;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.editor.PresetTexts;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M40c: text without codes. What Weditor's text tools write is read here by the server's own parser, letter by letter: only
 * the chosen words change, in the way that was asked, and a text whose & codes became tags looks as it did. Also: an address
 * with & in a link, placeholders inside a gradient, which fields and which questions of a preset get the tools, and that
 * everything the Insert list offers has a name and an example.
 */
public final class M40TextCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("the cases of the text tools, read by the server", M40TextCheck::cases);
      section("what the page knows", M40TextCheck::known);
      section("an address in a link", M40TextCheck::links);
      section("placeholders where letters have colours of their own", M40TextCheck::spread);
      section("which fields hold a text for players", M40TextCheck::fields);
      section("which questions of a preset do", M40TextCheck::presets);
      section("what can be inserted", M40TextCheck::values);
      System.out.println("M40TextCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   /** One letter as a player sees it. */
   private record Letter(String sign, String colour, Map<String, Boolean> styles, String click, String hover) {
   }

   private static List<Letter> letters(String template) {
      List<Letter> out = new ArrayList<>();
      walk(MessageFormatParser.deserialize(template), Style.empty(), out);
      return out;
   }

   private static void walk(Component component, Style above, List<Letter> out) {
      Style style = component.style().merge(above, Style.Merge.Strategy.IF_ABSENT_ON_TARGET);
      if (component instanceof TextComponent text) {
         Map<String, Boolean> styles = new TreeMap<>();
         for (TextDecoration decoration : TextDecoration.values()) styles.put(decoration.toString(), style.decoration(decoration) == TextDecoration.State.TRUE);
         HoverEvent<?> hover = style.hoverEvent();
         text.content().codePoints().forEach(sign -> out.add(new Letter(Character.toString(sign), style.color() == null ? null : style.color().toString(), styles,
            style.clickEvent() == null ? null : style.clickEvent().action() + " " + clicked(style), hover == null ? null : String.valueOf(hover.value()))));
      }
      component.children().forEach(child -> walk(child, style, out));
   }

   private static String clicked(Style style) {
      return JsonParser.parseString(net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(Component.text("x", Style.style().clickEvent(style.clickEvent()).build())))
         .getAsJsonObject().entrySet().stream().filter(entry -> entry.getKey().startsWith("click")).map(entry -> entry.getValue().getAsJsonObject())
         .flatMap(event -> event.entrySet().stream()).filter(entry -> !entry.getKey().equals("action")).map(entry -> entry.getValue().getAsString()).findFirst().orElse("");
   }

   private static void cases() throws Exception {
      String other = System.getenv("VC_TEXT_FIXTURE");
      JsonObject all = JsonParser.parseString(Files.readString(Path.of(other == null || other.isBlank() ? "tools/check/fixtures/text-tools.json" : other))).getAsJsonObject();
      List<String> wrong = new ArrayList<>();
      int codes = 0;
      for (JsonElement element : all.getAsJsonArray("codes")) {
         String text = element.getAsJsonObject().get("text").getAsString(), out = element.getAsJsonObject().get("out").getAsString();
         codes++;
         if (!MessageFormatParser.detect(out).valid()) wrong.add(text + " -> " + out + ": not valid");
         // a text with both was refused before, and &#rrggbb was no colour: there is no look to compare
         if (!MessageFormatParser.detect(text).valid() || text.matches("(?s).*&(#|x&).*")) continue;
         if (!letters(text).equals(letters(out))) wrong.add(text + " -> " + out + ": looks different");
      }
      check(codes >= 25 && wrong.isEmpty(), codes + " texts with & codes look the same with tags" + first(wrong));

      wrong.clear();
      int changes = 0;
      for (JsonElement element : all.getAsJsonArray("changes")) {
         changes++;
         String problem = changed(element.getAsJsonObject());
         if (problem != null) wrong.add(problem + "  " + element);
      }
      check(changes >= 150 && wrong.isEmpty(), changes + " changes do what was asked to the chosen words and nothing to the others" + (wrong.isEmpty() ? "" : " " + wrong.size()) + first(wrong));
   }

   /** The page offers and names what the server knows. */
   private static void known() throws Exception {
      String page = Files.readString(Path.of("src/main/resources/web/js/text-tools.js")), reader = Files.readString(Path.of("src/main/resources/web/js/text-format.js"));
      check(quoted(page, "var TEXT_COLOURS = \\[(.*?)\\];").equals(new TreeSet<>(net.kyori.adventure.text.format.NamedTextColor.NAMES.keys())), "the colours to choose from are the game's sixteen");
      List<String> wrong = new ArrayList<>();
      for (String style : List.of("bold", "b", "italic", "i", "em", "underlined", "u", "strikethrough", "st", "obfuscated", "obf")) {
         if (!reader.contains(" " + style + ": \"")) wrong.add(style + " is unknown to the page");
         if (!plain(MessageFormatParser.deserialize("<" + style + ">a</" + style + ">")).equals("a")) wrong.add(style);
         if (!plain(MessageFormatParser.deserialize("<!" + style + ">a</!" + style + ">")).equals("a")) wrong.add("!" + style);
      }
      check(wrong.isEmpty(), "every style is read, on or off, also when it is the only tag of a text " + wrong);
      check(MessageFormatParser.detect("1 <!2 and <!x>").format() == MessageFormatParser.Format.RAW, "what only looks like one stays text");
   }

   private static Set<String> quoted(String source, String where) {
      java.util.regex.Matcher list = java.util.regex.Pattern.compile(where, java.util.regex.Pattern.DOTALL).matcher(source);
      Set<String> found = new TreeSet<>();
      if (list.find()) java.util.regex.Pattern.compile("\"([a-z_]+)\"").matcher(list.group(1)).results().forEach(one -> found.add(one.group(1)));
      return found;
   }

   private static String first(List<String> wrong) {
      return wrong.isEmpty() ? "" : "  " + wrong.get(0);
   }

   /** What is wrong with one case, or null. */
   private static String changed(JsonObject one) {
      String op = one.get("op").getAsString(), value = one.get("value").isJsonNull() ? null : one.get("value").getAsString();
      String text = one.get("text").getAsString(), out = one.get("out").getAsString();
      List<Letter> before = letters(text), after = letters(out);
      if (!before.stream().map(Letter::sign).toList().equals(after.stream().map(Letter::sign).toList())) return "other letters";
      int from = one.get("from").getAsInt(), to = one.get("to").getAsInt();
      boolean link = op.contains("_"), hover = op.equals("show_text"), blended = text.contains("<gradient");
      for (int i = 0; i < before.size(); i++) {
         Letter was = before.get(i), is = after.get(i);
         boolean chosen = i >= from && i < to && !was.sign().isBlank();
         boolean near = i >= from && i < to;
         for (String style : was.styles().keySet()) {
            boolean mine = style.equals(op);
            if (mine && chosen && is.styles().get(style) != one.get("on").getAsBoolean()) return "letter " + i + " is not as asked";
            if (!(mine && near) && !was.styles().get(style).equals(is.styles().get(style))) return "letter " + i + " changed its " + style;
         }
         if (op.equals("colour") && chosen) {
            if (value == null ? is.colour() != null && !is.colour().equals("white") : !value.startsWith("gradient") && !value.equalsIgnoreCase(is.colour())) return "letter " + i + " is " + is.colour();
         } else if (!(op.equals("colour") && near) && !(blended ? (was.colour() == null) == (is.colour() == null) : java.util.Objects.equals(was.colour(), is.colour()))) return "letter " + i + " changed its colour";
         if (link && chosen) {
            String has = hover ? is.hover() : is.click();
            if (value.isEmpty() ? has != null : has == null || !hover && !has.equals(op + " " + value)) return "letter " + i + " has " + has;
         }
         // a link is changed as a whole, so what is outside the chosen words may lose or get it
         if (!(link && hover) && !java.util.Objects.equals(was.hover(), is.hover())) return "letter " + i + " changed its hover text";
         if (!(link && !hover) && !java.util.Objects.equals(was.click(), is.click())) return "letter " + i + " changed its link";
      }
      return null;
   }

   private static void links() {
      String address = "https://example.com/?a=1&b=2&lang=vi";
      for (String text : List.of("<click:open_url:'" + address + "'>Shop</click>", "<click:open_url:\"" + address + "\">Shop</click>", "<click:open_url:" + address + ">Shop</click>",
         "<click:open_url:'" + address.replace("&", "\\&") + "'>Shop</click>")) {
         MessageFormatParser.Detection found = MessageFormatParser.detect(text);
         check(found.format() == MessageFormatParser.Format.MINIMESSAGE && letters(text).get(0).click().equals("open_url " + address), "the address stays whole: " + text + "  " + found.format());
      }
      check(!MessageFormatParser.detect("<click:open_url:'" + address + "'>&aShop</click>").valid(), "a code beside a tag is still refused");
      check(!MessageFormatParser.detect("<hover:show_text:'&aHi'>Shop</hover>").valid(), "a code in a hover text too: it would be shown as it is written");
      check(letters("&a<click&b x").size() == "<click x".length(), "a text that only looks like a link keeps its codes");
      long began = System.nanoTime();
      MessageFormatParser.detect("<click:'".repeat(1000) + "<insertion:a".repeat(1000));
      check(System.nanoTime() - began < 10_000_000_000L, "20 KB made to be slow are read without a pause");
   }

   private static void spread() {
      ExecutionContext context = ExecutionContext.forProxy(Map.of("name", "A<red>&cb", "empty", "")::get);
      List<CommandParameter> parameters = List.of(new CommandParameter("name", "string"), new CommandParameter("empty", "string"));
      for (String tag : List.of("gradient:#ff0000:#0000ff", "rainbow", "transition:red:blue:0.5")) {
         String close = "</" + tag.split(":")[0] + ">";
         check(plain(context.format("<" + tag + ">Hi %name%!" + close + " %name%", parameters)).equals("Hi A<red>&cb! A<red>&cb"), "a value is filled in inside <" + tag + ">, as literal text");
      }
      List<Letter> coloured = new ArrayList<>();
      walk(context.format("<gradient:#ff0000:#0000ff>%name%</gradient>", parameters), Style.empty(), coloured);
      check(coloured.size() == 9 && coloured.stream().map(Letter::colour).distinct().count() == 9, "the gradient runs over the letters of the value");
      check(plain(context.format("<gradient:red:blue>a%empty%b \\& \\<c</gradient> \\& d", parameters)).equals("ab & <c & d"), "an empty value and the escaped signs too");
      List<Letter> linked = new ArrayList<>();
      walk(context.format("<gradient:red:blue><click:run_command:'/x %name%'><hover:show_text:'<green>%name%'>go</hover></click></gradient>", parameters), Style.empty(), linked);
      check(linked.size() == 2 && linked.get(0).click().equals("run_command /x %name%") && linked.get(0).hover().contains("A<red>&cb"), "a hover text is filled in; a command stays as it is written  " + linked);
      check(plain(context.format("<gradient:red:blue>%nobody%</gradient>", parameters)).equals("%nobody%"), "what is no placeholder stays as it is written");
      check(plain(context.format("<gold>%name%", parameters)).equals("A<red>&cb") && plain(context.format("&6%name%", parameters)).equals("A<red>&cb"), "other texts are filled in as before");
   }

   private static String plain(Component component) {
      return PlainTextComponentSerializer.plainText().serialize(component);
   }

   private static void fields() {
      RegistrySet set = RegistrySet.builtIns().build();
      Set<String> found = new TreeSet<>();
      for (String type : set.commands().ids()) {
         for (FieldSpec field : CommandSchema.form(set.commands(), type).fields()) if (field.formatted()) found.add(type + "." + field.key());
      }
      Set<String> texts = new TreeSet<>(Set.of("broadcast.message", "message_self.message", "message_other_player.message", "message_other_player.sent", "server.message", "list.line", "list.header", "list.empty",
         "find.message", "find.offline", "reply.message", "reply.sent", "reply.nobody", "toggle.message_on", "toggle.message_off", "block.message"));
      set.commands().ids().forEach(type -> texts.addAll(List.of(type + ".refused", type + ".missing"))); // M43c: any command says these
      check(found.equals(texts), "the messages of commands, and nothing else of theirs " + found);
      List<String> apart = new ArrayList<>();
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) {
         for (String type : set.actions().types(scope)) {
            List<String> shown = ActionSchema.fieldsOf(set.actions(), type).stream().filter(FieldSpec::formatted).map(FieldSpec::key).toList();
            if (!shown.equals(set.actions().formattedKeys(type))) apart.add(type);
         }
      }
      check(apart.isEmpty(), "every action's texts are the ones its parser reads as such " + apart);
      check(ActionSchema.fieldsOf(set.actions(), "title").stream().filter(FieldSpec::formatted).count() == 2, "a title has two of them");
      check(FieldSpec.optional("a", "b").playerText().of(com.bachcter.velocityconduit.editor.schema.FieldKind.MULTILINE_TEXT).formatted(), "a field stays one when its kind is set afterwards");
   }

   private static void presets() throws Exception {
      RegistrySet set = RegistrySet.builtIns().build();
      Map<String, Set<String>> found = new TreeMap<>();
      try (Stream<Path> files = Files.list(Path.of("src/main/resources/presets"))) {
         for (Path file : files.filter(path -> !path.endsWith("index.yml")).sorted().toList()) {
            PresetFile preset = PresetFile.read(Files.readAllBytes(file), file.getFileName().toString());
            for (PresetFile.Input input : preset.inputs()) {
               if (input.type() != PresetFile.InputType.TEXT) continue;
               boolean text = PresetTexts.of(preset, set).containsKey(input.id());
               found.computeIfAbsent(text ? "text" : "plain", key -> new TreeSet<>()).add(file.getFileName().toString().replace(".yml", "") + "." + input.id());
            }
         }
      }
      System.out.println("  -- texts " + found.get("text") + "\n  -- others " + found.get("plain"));
      check(found.get("text").contains("link.label") && !found.get("text").contains("link.url"), "the words of a link are a text, its address is not");
      check(found.get("plain").stream().allMatch(id -> id.matches(".*\\.(url|kit|command|sound|name|reward|prize|item|words|days)")), "no other text question is left out " + found.get("plain"));

      PresetFile made = PresetFile.read("""
         preset:
           format: 1
           name: Test
           inputs:
             both: {type: text, label: A}
             cmd: {type: text, label: B}
             hover: {type: text, label: C}
             kick: {type: text, label: D}
             fail: {type: text, label: E}
             all: {type: text, label: F}
             typed: {type: text, label: G}
             lines: {type: text, label: H}
             odd: {type: text, label: I}
         triggers:
           one:
             on: kicked
             actions:
               - {type: message, message: "${both} ${kick} ${cmd}"}
               - {type: console_command, command: "say ${cmd}"}
             on_failure:
               - {type: message, message: "${fail} a > b ${both} ${all}"}
           two:
             on: schedule
             every: 5m
             actions:
               - {type: broadcast, message: "<hover:show_text:'${hover}'>${all}</hover> 1 < 2 ${odd}"}
         commands:
           three:
             type: message_self
             command: "/three [who:player]"
             message: ["${lines}", "${typed}"]
             subcommands:
               four: {type: message_self, command: "/four [what:string]", message: "${lines}"}
         """.getBytes(StandardCharsets.UTF_8), "test");
      Map<String, PresetTexts.Place> places = PresetTexts.of(made, set);
      check(places.keySet().equals(Set.of("both", "kick", "fail", "all", "typed", "lines", "odd")), "one use in a command or inside a tag is enough to make it no text " + places.keySet());
      check(places.get("kick").values().containsAll(List.of("kicked_from", "kick_reason")) && !places.get("kick").values().contains("failure_reason"), "it can use what its event brings");
      check(places.get("fail").values().contains("failure_reason") && !places.get("both").values().contains("failure_reason"), "and what a failure brings, where every use has it");
      check(!places.get("all").player() && places.get("kick").player(), "nothing about a player where one of its uses has none");
      check(places.get("typed").values().equals(List.of("who")) && places.get("lines").values().isEmpty(), "what someone types after the command, of the command it is in");
   }

   private static void values() {
      Map<String, String> without = new LinkedHashMap<>();
      for (PlaceholderRegistry.Entry entry : RegistrySet.builtIns().build().placeholders().all()) {
         if (entry.label().isBlank() || entry.sample().isBlank()) without.put(entry.name(), "no label or sample");
         else if (entry.label().length() > 40) without.put(entry.name(), "a long label");
         if (entry.parameterised() && !entry.example().matches("(?s).*%" + entry.name() + ":[^%]+%.*")) without.put(entry.name(), "no example with an argument");
      }
      for (RunValues.Value value : RunValues.ALL) if (value.label().isBlank() || value.sample().isBlank() || value.label().length() > 40) without.put(value.name(), "no short label or no sample");
      check(without.isEmpty(), "every placeholder and value has a short name and an example of what it can be " + without);
      PlaceholderRegistry.Entry entry = PlaceholderRegistry.builtIn().find("player_name");
      check(entry.requiring("x").withExample("y").fromOutside().around(resolver -> resolver).label().equals(entry.label()), "a copy keeps them");
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String title, Body body) {
      System.out.println("-- " + title);
      try {
         body.run();
      } catch (Throwable e) {
         failed++;
         System.out.println("  FAIL  " + title + " threw " + e);
         e.printStackTrace(System.out);
      }
   }

   private static void check(boolean ok, String what) {
      if (ok) passed++; else failed++;
      System.out.println((ok ? "  ok    " : "  FAIL  ") + what);
   }
}
