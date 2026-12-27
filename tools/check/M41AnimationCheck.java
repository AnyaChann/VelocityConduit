import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.AnimationAction;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.animation.Animation;
import com.bachcter.velocityconduit.animation.AnimationPeek;
import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.animation.LetterWidths;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.ShowMe;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.Problems;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;

/**
 * M41: the {@code animation} action. The plugin's engine draws what Weditor's does, moment by moment
 * ({@code fixtures/animation.json} and every example of the creator in {@code animation-examples.json}, both written by
 * {@code animation-runtime.cjs}), and what is sent to the game puts every letter where it was meant to stand.
 */
public final class M41AnimationCheck {
   private static final long LONGEST = 40_000L;
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      section("the plugin draws what Weditor draws", M41AnimationCheck::same);
      section("how wide a letter is", M41AnimationCheck::widths);
      section("a player's game shows it, tick by tick", M41AnimationCheck::shown);
      section("who sees it", M41AnimationCheck::audience);
      section("where something is shown already", M41AnimationCheck::busy);
      section("values that change while it plays", M41AnimationCheck::living);
      section("a full network", M41AnimationCheck::many);
      section("in a list of actions", M41AnimationCheck::lists);
      section("Show me", M41AnimationCheck::seen);
      section("put into a list in one edit", M41AnimationCheck::replaced);
      section("what is written wrong", M41AnimationCheck::written);
      System.out.println("M41AnimationCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- the engine

   private static JsonArray cases(String file) throws Exception {
      return JsonParser.parseString(Files.readString(Path.of(file))).getAsJsonArray();
   }

   private static AnimationPeek peek(Animation animation, String... values) { // what stands for what, besides the two samples of the page
      return new AnimationPeek(animation, text -> {
         String said = text.replace("%player_name%", "Steve").replace("%server_name%", "lobby");
         for (int at = 0; at < values.length; at += 2) said = said.replace(values[at], values[at + 1]);
         return MessageFormatParser.deserialize(said);
      });
   }

   private static void same() throws Exception {
      String other = System.getenv("VC_ANIMATION_FIXTURE");
      if (other != null) {
         same("animations", cases(other));
         return;
      }

      same("animations", cases("tools/check/fixtures/animation.json"));
      JsonArray examples = cases("tools/check/fixtures/animation-examples.json");
      same("examples of the creator", examples);
      List<String> told = new ArrayList<>();
      for (JsonElement element : examples) {
         JsonObject one = element.getAsJsonObject();
         Problems problems = new Problems();
         read(one.getAsJsonArray("lines"), one.get("name").getAsString(), problems);
         if (problems.size() > 0) {
            told.add(one.get("name").getAsString() + ": " + problems.entries().get(0).text().key());
         }
      }
      check(examples.size() >= 158 && told.isEmpty(), "and the plugin has nothing to say about any of them", told);
   }

   private static void same(String what, JsonArray cases) throws Exception {
      int bad = 0;
      int moments = 0;
      int misplaced = 0;
      for (JsonElement element : cases) {
         JsonObject one = element.getAsJsonObject();
         String name = one.get("name").getAsString();
         Problems problems = new Problems();
         Animation animation = read(one.getAsJsonArray("lines"), name, problems);
         if (animation == null) {
            System.out.println("  cannot be read: " + name + ": " + problems.entries());
            bad++;
            continue;
         }

         AnimationPeek peek = peek(animation);
         int hash = 0x811c9dc5;
         for (long time = 0L; time <= Math.min(peek.lasts(), LONGEST); time += 50L) {
            hash = mix(hash, peek.moment(time) + "\n");
            moments++;
            List<Component> sent = peek.sent(time);
            for (int line = 0; line < sent.size(); line++) {
               if (sent.get(line) != null && !AnimationPeek.read(sent.get(line)).equals(peek.made(line, time)) && misplaced++ < 3) {
                  System.out.println("  sent otherwise than made: " + name + " at " + time + "\n" + AnimationPeek.read(sent.get(line)) + "\n--\n" + peek.made(line, time));
               }
            }
         }
         hash = mix(hash, peek.sounds());
         String number = String.format("%08x", hash);
         if (peek.lasts() != one.get("lasts").getAsLong() || !number.equals(one.get("hash").getAsString())) {
            if (bad++ < 12) {
               System.out.println("  another picture: " + name + ": lasts " + peek.lasts() + " " + number + " instead of " + one.get("lasts") + " " + one.get("hash"));
            }
            if (System.getenv("VC_ANIMATION_SHOW") != null && name.startsWith(System.getenv("VC_ANIMATION_SHOW"))) {
               StringBuilder all = new StringBuilder();
               for (long time = 0L; time <= Math.min(peek.lasts(), LONGEST); time += 50L) {
                  all.append(peek.moment(time)).append('\n');
               }
               Files.writeString(Path.of(System.getenv("VC_ANIMATION_OUT")), all.append(peek.sounds()).append('\n').toString());
            }
         }
      }
      check(bad == 0, cases.size() + " " + what + " look the same, tick by tick (" + moments + " moments)", bad + " do not");
      check(misplaced == 0, "a text that is sent puts every letter where it was meant to stand", misplaced + " do not");
   }

   private static int mix(int hash, String text) {
      int out = hash;
      for (int at = 0; at < text.length(); at++) {
         out = (out ^ text.charAt(at)) * 16777619;
      }
      return out;
   }

   /** The lines of a case as the actions of a list that play together, read by the plugin's parser. */
   private static Animation read(JsonArray lines, String name, Problems problems) {
      List<Object> entries = new ArrayList<>();
      for (int at = 0; at < lines.size(); at++) {
         Map<String, Object> entry = new LinkedHashMap<>();
         entry.put("type", "animation");
         lines.get(at).getAsJsonObject().entrySet().forEach(field -> entry.put(field.getKey(), field.getValue().getAsString()));
         if (at < lines.size() - 1) {
            entry.put("wait", "false");
         }
         entries.add(entry);
      }
      ActionSequence sequence = ActionParser.parse(name, entries, List.of(), "commands/x", problems);
      return sequence == null || problems.hasErrors() ? null : ((AnimationAction)sequence.steps().get(entries.size() - 1).action()).animation();
   }

   /** A few that anybody can count in the game, one for each kind of letter there is. */
   private static void widths() {
      Map<String, Double> known = new LinkedHashMap<>();
      known.put(" ", 4.0);
      known.put("A", 6.0);
      known.put("i", 2.0);
      known.put("l", 3.0);
      known.put("t", 4.0);
      known.put("f", 5.0);
      known.put("I", 4.0);
      known.put(".", 2.0);
      known.put("|", 2.0);
      known.put("@", 7.0);
      known.put("\u00e0", 6.0);
      known.put("\u1ea2", 6.0);
      known.put("\u0111", 7.0);
      known.put("\u2588", 9.0);
      known.put("\u4f60", 9.0);
      List<String> other = new ArrayList<>();
      known.forEach((sign, wide) -> {
         double plain = LetterWidths.of(sign.codePointAt(0), false);
         double bold = LetterWidths.of(sign.codePointAt(0), true);
         if (plain != wide || bold != wide + (sign.equals("\u4f60") ? 0.5 : 1.0)) other.add(sign + " " + plain + " " + bold);
      });
      check(other.isEmpty(), known.size() + " letters are as wide as in the game, and bold ones a pixel wider (half a one in its Unicode font)", other);
      check(LetterWidths.of(-1, false) == 9.0 && LetterWidths.of(0x10FFFF, true) == 9.5 && LetterWidths.of(0x1F680, false) >= 8.0, "and there is a width for whatever is asked", LetterWidths.of(0x1F680, false));
   }

   // ---- the player

   /** What all games have been sent, and how long the proxy has stood besides: the time that sending takes here ({@link Stage}). */
   private static long sent;
   private static long stood;

   /** Everything plays by a clock of its own here. */
   private static final class Stage {
      long clock = 1_000L;
      Runnable tick;
      final List<Game> games = new ArrayList<>();
      final List<Throwable> errors = new ArrayList<>();
      /** What the proxy does later, by its time; whether that comes before or after the animations in a tick. */
      final java.util.TreeMap<Long, List<Runnable>> later = new java.util.TreeMap<>();
      boolean laterFirst;
      final Animations animations;

      /** Sending takes no time here, so that nobody ever has to wait. */
      Stage() {
         this(0L, 1);
      }

      /** On a machine with so many cores, where sending a message takes so many nanoseconds. */
      Stage(long each, int cores) {
         this.animations = new Animations(() -> this.clock, tick -> {
            this.tick = tick;
            return () -> this.tick = null;
         }, Runnable::run, () -> this.games.stream().filter(game -> game.active).map(game -> game.player).toList(), this.errors::add, () -> sent * each + stood, cores);
      }

      Game join(String name) {
         Game game = new Game(name);
         this.games.add(game);
         return game;
      }

      /** Time goes on by a tick: first in every game, then in the proxy. */
      void tick() {
         this.clock += 50L;
         this.games.forEach(Game::tick);
         if (this.laterFirst) this.due();
         if (this.tick != null) {
            this.tick.run();
         }
         this.due();
      }

      void later(long millis, Runnable task) {
         this.later.computeIfAbsent(this.clock + millis, at -> new ArrayList<>()).add(task);
      }

      private void due() {
         while (!this.later.isEmpty() && this.later.firstKey() <= this.clock) {
            this.later.pollFirstEntry().getValue().forEach(Runnable::run);
         }
      }

      void ticks(int count) {
         for (int at = 0; at < count; at++) {
            this.tick();
         }
      }

      Animations.Run start(Animation animation, Game game) {
         return this.animations.start(animation, ExecutionContext.of(game == null ? null : game.player), List.of());
      }
   }

   /**
    * A player whose game does with what it is sent as the real one does (net.minecraft.client.gui.Gui): a title is shown for
    * the times it was told, and every new one begins them anew; an action bar stays for 60 ticks and fades in the last 20.
    */
   private static final class Game {
      final String name;
      final Player player;
      final java.util.UUID id = java.util.UUID.randomUUID();
      final List<BossBar> bars = new ArrayList<>();
      final List<String> heard = new ArrayList<>();
      final List<String> odd = new ArrayList<>();
      final java.util.Set<String> permissions = new java.util.HashSet<>();
      String server = "lobby";
      boolean active = true;
      boolean broken;
      long ping = 24L;
      Component title;
      Component subtitle;
      int titleTime;
      int in = 10;
      int stay = 70;
      int out = 20;
      Component line;
      int lineTime;
      int packets;
      /** So long the proxy stands at the next message to this one, as Java does when it cleans up. */
      long stands;
      /** The proxy tells the game whatever changes about a boss bar that it shows. */
      final BossBar.Listener follows = new BossBar.Listener() {
         @Override
         public void bossBarNameChanged(BossBar bar, Component before, Component now) {
            sent++;
         }

         @Override
         public void bossBarProgressChanged(BossBar bar, float before, float now) {
            sent++;
         }
      };

      Game(String name) {
         this.name = name;
         this.player = (Player)Proxy.newProxyInstance(M41AnimationCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
               case "getUniqueId": return this.id;
               case "getUsername", "toString": return name;
               case "isActive": return this.active;
               case "getEffectiveLocale": return Locale.ENGLISH;
               case "getPing": return this.ping;
               case "getProtocolVersion": return com.velocitypowered.api.network.ProtocolVersion.MINECRAFT_1_21;
               case "hasPermission": return this.permissions.contains(String.valueOf(args[0]));
               case "getCurrentServer": return Optional.of(connection(this.server));
               case "hashCode": return System.identityHashCode(proxy);
               case "equals": return proxy == args[0];
               case "sendActionBar", "sendTitlePart", "showTitle", "resetTitle", "clearTitle", "showBossBar", "hideBossBar", "playSound": break;
               default:
                  if (!List.of("get", "getOrDefault", "pointers", "identity", "getPermissionValue").contains(method.getName())) this.odd.add(method.getName());
                  Class<?> type = method.getReturnType();
                  return type == boolean.class ? (Object)false : type == int.class ? (Object)0 : type == long.class ? (Object)0L : type == Optional.class ? Optional.empty() : null;
            }
            if (this.broken) throw new IllegalStateException("the connection is broken");
            this.packets++;
            sent++;
            stood += this.stands;
            this.stands = 0L;
            switch (method.getName()) {
               case "sendActionBar" -> {
                  this.line = (Component)args[0];
                  this.lineTime = 60;
               }
               case "sendTitlePart" -> {
                  if (args[0] == TitlePart.TITLE) {
                     this.title = (Component)args[1];
                     this.titleTime = this.in + this.stay + this.out;
                  } else if (args[0] == TitlePart.SUBTITLE) {
                     this.subtitle = (Component)args[1];
                  } else {
                     Title.Times times = (Title.Times)args[1];
                     this.in = (int)times.fadeIn().toMillis() / 50;
                     this.stay = (int)times.stay().toMillis() / 50;
                     this.out = (int)times.fadeOut().toMillis() / 50;
                     if (this.titleTime > 0) this.titleTime = this.in + this.stay + this.out;
                  }
               }
               case "showTitle" -> {
                  Title title = (Title)args[0];
                  this.title = title.title();
                  this.subtitle = title.subtitle();
                  this.titleTime = this.in + this.stay + this.out;
               }
               case "clearTitle" -> {
                  this.title = this.subtitle = null;
                  this.titleTime = 0;
               }
               case "resetTitle" -> {
                  this.title = this.subtitle = null;
                  this.titleTime = 0;
                  this.in = 10;
                  this.stay = 70;
                  this.out = 20;
               }
               case "showBossBar" -> {
                  this.bars.add((BossBar)args[0]);
                  ((BossBar)args[0]).addListener(this.follows);
               }
               case "hideBossBar" -> {
                  this.bars.remove((BossBar)args[0]);
                  ((BossBar)args[0]).removeListener(this.follows);
               }
               default -> {
                  Sound sound = (Sound)args[0];
                  this.heard.add(sound.name().asString().replace("minecraft:", "") + " " + (sound.pitch() == 1.0F ? "1" : sound.pitch() == 2.0F ? "2" : String.valueOf(sound.pitch())));
               }
            }
            return null;
         });
      }

      void tick() {
         if (this.lineTime > 0) this.lineTime--;
         if (this.titleTime > 0 && --this.titleTime == 0) this.title = this.subtitle = null;
      }

      /** Another server: the game begins with an empty screen, only the proxy puts its boss bars there again. */
      void moves(String server) {
         this.server = server;
         this.title = this.subtitle = this.line = null;
         this.titleTime = this.lineTime = 0;
      }

      double bright(Place place) {
         if (place == Place.ACTIONBAR) return this.line == null || this.lineTime == 0 ? -1.0 : Math.min(1.0, this.lineTime / 20.0);
         if (place == Place.BOSSBAR) return this.bars.isEmpty() ? -1.0 : 1.0;
         if (this.titleTime == 0) return -1.0;
         if (this.titleTime > this.out + this.stay) return (double)(this.in + this.stay + this.out - this.titleTime) / this.in;
         return this.titleTime <= this.out ? (double)this.titleTime / this.out : 1.0;
      }

      Component text(Place place) {
         return place == Place.ACTIONBAR ? this.line : place == Place.TITLE ? this.title : place == Place.SUBTITLE ? this.subtitle : this.bars.get(0).name();
      }

      /** What is read at a place now, without its spaces; "" when nothing is. */
      String says(Place place) {
         if (this.bright(place) <= 0.0) return "";
         return PlainTextComponentSerializer.plainText().serialize(this.text(place)).replaceAll("\\s+", " ").trim();
      }

      String says() {
         return this.says(Place.TITLE) + "/" + this.says(Place.SUBTITLE) + "/" + this.says(Place.ACTIONBAR) + "/" + String.join(",", this.bars.stream().map(bar -> PlainTextComponentSerializer.plainText().serialize(bar.name()).trim()).toList());
      }

      private static Object connection(String server) {
         ServerInfo info = new ServerInfo(server, new java.net.InetSocketAddress("127.0.0.1", 25566));
         return Proxy.newProxyInstance(M41AnimationCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (proxy, method, args) -> method.getName().equals("getServerInfo") ? info : null);
      }
   }

   /** Every case and every example is played to a player; in every tick their game must show the moment that was drawn, as bright as it is meant. */
   private static void shown() throws Exception {
      int moments = 0;
      int wrong = 0;
      int left = 0;
      int sounds = 0;
      int packets = 0;
      long ticks = 0L;
      JsonArray all = cases("tools/check/fixtures/animation.json");
      all.addAll(cases("tools/check/fixtures/animation-examples.json"));
      for (JsonElement element : all) {
         JsonObject one = element.getAsJsonObject();
         String name = one.get("name").getAsString();
         Animation animation = read(one.getAsJsonArray("lines"), name, new Problems());
         AnimationPeek peek = peek(animation, "%proxy_total_players%", ""); // there is no proxy here to ask
         if (peek.lasts() > 100_000L) {
            continue;
         }

         Stage stage = new Stage();
         Game game = stage.join("Steve");
         Animations.Run run = stage.start(animation, game);
         StringBuilder heard = new StringBuilder();
         boolean told = false;
         for (long time = 0L; time < peek.lasts() + 200L; time += 50L) {
            if (time > 0L) stage.tick();
            for (String sound : time > LONGEST ? List.<String>of() : game.heard) heard.append(time).append(' ').append(sound).append('\n');
            game.heard.clear();
            for (int line = 0; line < peek.lines(); line++) {
               String problem = compare(game, peek, line, time);
               moments++;
               if (problem != null) {
                  wrong++;
                  if (!told && wrong < 40) System.out.println("  " + name + " at " + time + ": " + problem);
                  told = true;
               }
            }
         }
         if (run.millis() != peek.lasts() || stage.animations.size() != 0 || stage.tick != null || !stage.errors.isEmpty() || !game.odd.isEmpty() || game.in != 10 || !game.says().equals("///")) {
            left++;
            System.out.println("  something is left of " + name + ": " + run.millis() + " " + stage.animations.size() + " " + stage.errors + " " + game.odd + " " + game.says());
         }
         if (!heard.toString().trim().equals(once(peek.sounds()))) {
            sounds++;
            System.out.println("  other sounds: " + name + "\n" + heard + "--\n" + once(peek.sounds()));
         }
         packets += game.packets;
         ticks += peek.lasts() / 50L;
      }
      check(wrong == 0, "in every tick the game shows the moment that was drawn, and as bright (" + moments + " moments)", wrong + " do not");
      check(left == 0, "when it is over nothing is left: not on the screen, not in the proxy, not in the times of the next title", left + " leave something");
      check(sounds == 0, "every sound comes at its moment", sounds + " do not");
      check(packets < ticks * 1.6, "what does not change is not sent again: " + packets + " packets in " + ticks + " ticks", packets);
   }

   private static Map<String, Object> entry(String... fields) {
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("type", "animation");
      for (int at = 0; at < fields.length; at += 2) {
         entry.put(fields[at], fields[at + 1]);
      }
      return entry;
   }

   /** One animation of these lines, which play together; {@code name} is where it is written. */
   @SafeVarargs
   private static Animation animation(String name, Map<String, Object>... lines) {
      List<Object> entries = new ArrayList<>();
      for (int at = 0; at < lines.length; at++) {
         Map<String, Object> line = new LinkedHashMap<>(lines[at]);
         if (at < lines.length - 1) line.put("wait", "false");
         entries.add(line);
      }
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse(name, entries, List.of(), "commands/" + name, problems);
      if (sequence == null) throw new IllegalStateException(problems.entries().toString());
      return ((AnimationAction)sequence.steps().get(entries.size() - 1).action()).animation();
   }

   private static void audience() {
      Stage stage = new Stage();
      Game steve = stage.join("Steve");
      Game alex = stage.join("Alex");
      Game far = stage.join("Far");
      far.server = "arena";
      stage.start(animation("a", entry("text", "Hi %player_name%", "in", "none", "stay", "2s", "out", "none")), steve);
      check(steve.says().equals("//Hi Steve/") && alex.packets == 0 && far.packets == 0, "one that names nobody is for the player it runs for", steve.says() + alex.says());
      stage.ticks(41);
      check(steve.says().equals("///") && stage.tick == null, "and the clock stands still when it is over", steve.says());

      steve.permissions.add("vip");
      far.permissions.add("vip");
      Animation server = animation("b", entry("text", "Here", "in", "none", "stay", "10s", "out", "none", "to", "server"));
      stage.start(server, steve);
      stage.tick();
      check(steve.says().equals("//Here/") && alex.says().equals("//Here/") && far.packets == 0, "to: server is for everybody on the player's server", far.says());
      Game late = stage.join("Late");
      far.moves("lobby");
      alex.moves("arena");
      stage.ticks(20);
      check(late.says().equals("//Here/") && far.says().equals("//Here/"), "who comes there later sees it within a second", late.says() + far.says());
      check(alex.says().equals("///"), "who goes away sees it no more", alex.says());
      stage.ticks(200);
      check(stage.animations.size() == 0 && late.says().equals("///") && far.says().equals("///"), "and it ends for all of them", late.says());

      Animation vip = animation("c", entry("text", "Psst", "in", "none", "stay", "3s", "out", "none", "to", "everyone", "view_permission", "vip"));
      stage.start(vip, null);
      check(steve.says().equals("//Psst/") && far.says().equals("//Psst/") && alex.says().equals("///") && late.says().equals("///"), "view_permission leaves out those who do not have it; no player has to start it", alex.says());
      alex.permissions.add("vip");
      steve.permissions.remove("vip");
      stage.ticks(20);
      check(alex.says().equals("//Psst/") && steve.says().equals("///"), "also those who get it, or lose it, while it plays", alex.says() + steve.says());
      stage.ticks(60);
      Animations.Run none = stage.start(animation("d", entry("text", "x", "view_permission", "vip")), steve);
      check(none.millis() == 0L && stage.animations.size() == 0, "the player it runs for may be left out as well, and nothing waits for it then", none.millis());

      Stage other = new Stage();
      Game leaver = other.join("Leaver");
      Game stays = other.join("Stays");
      other.start(animation("e", entry("text", "to one", "in", "none", "stay", "10s")), leaver);
      other.start(animation("f", entry("show", "title", "text", "to all", "in", "none", "stay", "10s", "to", "everyone")), null);
      other.tick();
      leaver.active = false;
      other.animations.left(leaver.player);
      int packets = leaver.packets;
      other.ticks(40);
      check(leaver.packets == packets && other.animations.size() == 1 && stays.says().equals("to all///"), "who has left is sent nothing more, and an animation nobody sees is over", other.animations.size());

      stays.broken = true;
      Game fine = other.join("Fine");
      other.start(animation("g", entry("text", "<count>", "in", "none", "stay", "5s", "to", "everyone")), null);
      other.ticks(45);
      check(fine.says().equals("to all//3/") && other.errors.size() == 1, "a connection that fails does not keep it from the others, and is reported once", fine.says() + other.errors);
      stays.broken = false;

      Stage moving = new Stage();
      Game mover = moving.join("Mover");
      moving.start(animation("h", entry("show", "title", "text", "Title", "in", "none", "stay", "10s"), entry("show", "subtitle", "text", "under it", "in", "none", "stay", "10s"), entry("text", "line", "in", "none", "stay", "10s"), entry("show", "bossbar", "text", "bar", "in", "none", "stay", "10s", "in-sound", "ui.button.click")), mover);
      moving.ticks(10);
      check(mover.says().equals("Title/under it/line/bar"), "four places at once", mover.says());
      mover.moves("arena");
      moving.animations.arrived(mover.player);
      moving.tick();
      check(mover.says().equals("Title/under it/line/bar") && mover.bars.size() == 1, "on another server the game has cleared the screen, and everything is there again", mover.says());
      moving.animations.stop();
      check(mover.says().equals("///") && moving.tick == null && mover.in == 10, "when the proxy stops, every screen is cleared", mover.says());

      // from the lobby to the arena, which greets those who come
      Stage parting = new Stage();
      Game goes = parting.join("Goes");
      Game remains = parting.join("Remains");
      parting.start(animation("i", entry("show", "title", "text", "lobby", "in", "none", "while", "colors", "stay", "10s", "to", "server"), entry("text", "line", "in", "none", "stay", "10s", "to", "server"), entry("show", "bossbar", "text", "bar", "in", "none", "stay", "10s", "to", "server")), goes);
      parting.start(animation("j", entry("show", "bossbar", "text", "for all", "in", "none", "stay", "10s", "to", "everyone")), null);
      parting.start(animation("k", entry("text", "and then", "in", "none", "stay", "10s", "to", "server", "if-busy", "wait")), goes);
      parting.ticks(10);
      check(goes.says().equals("lobby//line/bar,for all") && remains.says().equals(goes.says()), "(two on a server, with something for that server and something for everyone)", goes.says());
      parting.animations.goes(goes.player);
      check(goes.says().equals("///for all") && remains.says().equals("lobby//line/bar,for all"), "who leaves a server is rid of what is for it before the next one says a thing; what is for everyone goes with them", goes.says() + remains.says());
      goes.moves("arena");
      goes.title = Component.text("Welcome to the arena");
      goes.subtitle = Component.empty();
      goes.titleTime = goes.stay = 1_000;
      goes.in = goes.out = 0;
      int before = goes.packets;
      parting.animations.arrived(goes.player);
      parting.ticks(300);
      check(goes.packets == before + 1 && goes.says().equals("Welcome to the arena///") && remains.packets > before, "so the greeting of that server stays, and what waited for its turn does not come either", goes.packets - before + " " + goes.says());
   }

   private static void busy() {
      Animation first = animation("first", entry("text", "first", "in", "none", "stay", "4s", "out", "none"));
      Stage stage = new Stage();
      Game steve = stage.join("Steve");
      stage.start(first, steve);
      stage.ticks(10);
      stage.start(animation("second", entry("text", "second", "in", "none", "stay", "1s", "out", "none")), steve);
      check(steve.says().equals("//second/") && stage.animations.size() == 2, "a new one takes the place at once", steve.says());
      stage.ticks(30);
      check(steve.says().equals("///") && stage.animations.size() == 0, "the one before does not come back", steve.says());

      stage.start(animation("wide", entry("show", "title", "text", "big", "in", "none", "stay", "9s"), entry("show", "bossbar", "text", "bar", "in", "none", "stay", "9s")), steve);
      stage.start(first, steve);
      stage.ticks(5);
      check(steve.says().equals("big//first/bar"), "at other places both are seen", steve.says());
      stage.start(animation("name", entry("show", "subtitle", "text", "small", "in", "none", "stay", "1s", "out", "none")), steve);
      check(steve.says().equals("/small/first/bar"), "a title and a subtitle are one place: the game shows them together", steve.says());
      stage.start(animation("bar", entry("show", "bossbar", "text", "bar 2", "in", "none", "stay", "1s", "out", "none")), steve);
      check(steve.says().equals("/small/first/bar,bar 2"), "boss bars stand under each other", steve.says());
      stage.start(animation("bar", entry("show", "bossbar", "text", "bar 3", "in", "none", "stay", "1s", "out", "none")), steve);
      check(steve.says().equals("/small/first/bar,bar 3"), "but one that runs again takes its own place", steve.says());
      stage.animations.stop();

      Animation waits = animation("waits", entry("text", "waited", "in", "none", "stay", "1s", "out", "none", "if-busy", "wait"));
      stage.start(first, steve);
      stage.ticks(20);
      Animations.Run run = stage.start(waits, steve);
      Animations.Run twice = stage.start(waits, steve);
      check(run.millis() == 4_000L && twice.millis() == 0L && steve.says().equals("//first/"), "if-busy: wait begins when the other is over; the same one does not wait twice", run.millis() + " " + twice.millis());
      stage.ticks(59);
      check(steve.says().equals("//first/"), "until then the other stays", steve.says());
      stage.ticks(1);
      check(steve.says().equals("//waited/"), "in the tick the place is free it is there", steve.says());
      stage.ticks(20);
      check(steve.says().equals("///") && stage.animations.size() == 0, "and is over in its time", steve.says());

      Animation says = animation("says", entry("text", "%player_ping% says", "in", "none", "stay", "10s", "out", "none", "if-busy", "wait"));
      int shown = 0;
      for (int at = 0; at < 12; at++) {
         steve.ping = at;
         shown += stage.start(says, steve).millis() > 0L ? 1 : 0;
      }
      check(shown == 7, "other words wait one after another, but nothing that would come more than a minute later", shown);
      stage.ticks(1);
      stage.start(animation("skips", entry("text", "never", "if-busy", "skip")), steve);
      check(steve.says().equals("//0 says/"), "if-busy: skip leaves it out", steve.says());
      stage.start(first, steve);
      stage.ticks(100);
      check(steve.says().equals("///") && stage.animations.size() == 0, "what takes the place also ends what waits for it", steve.says());

      stage.animations.plain(steve.player, Place.TITLE, 5_000L);
      Animations.Run after = stage.start(animation("after", entry("show", "title", "text", "after", "in", "none", "stay", "1s", "out", "none", "if-busy", "wait")), steve);
      check(after.millis() == 6_000L, "it also waits for a title that does not move", after.millis());
      stage.animations.stop();
      stage.start(animation("moving", entry("show", "title", "text", "moving", "in", "none", "stay", "5s")), steve);
      stage.animations.plain(steve.player, Place.SUBTITLE, 5_000L);
      check(steve.says().equals("///") && stage.animations.size() == 0 || steve.says().equals("///"), "a title that does not move takes the place of one that does", steve.says());
      stage.tick();
      check(steve.says().equals("///") && stage.animations.size() == 0, "and is not written over by it", steve.says());

      Stage all = new Stage();
      Game free = all.join("Free");
      Game taken = all.join("Taken");
      all.start(first, taken);
      Animations.Run everyone = all.start(animation("news", entry("text", "news", "in", "none", "stay", "2s", "out", "none", "to", "everyone", "if-busy", "wait")), null);
      check(everyone.millis() == 2_000L && free.says().equals("//news/") && taken.says().equals("//first/"), "for everybody: who has something else on the screen sees it later", taken.says());
      all.ticks(80);
      check(free.says().equals("///") && taken.says().equals("//news/"), "the others need not wait for them", taken.says());
      all.ticks(40);
      check(taken.says().equals("///") && all.animations.size() == 0, "and it ends for everybody", taken.says());
   }

   private static void living() {
      Stage stage = new Stage();
      Game steve = stage.join("Steve");
      Animation ping = animation("ping", entry("text", "Ping %player_ping%, you have %random:1-1000000%", "in", "typewriter", "in-time", "3s", "stay", "5s", "out", "none"));
      Animations.Run run = stage.start(ping, steve);
      steve.ping = 1_234L;
      stage.ticks(59);
      check(steve.says().startsWith("//Ping 24, you"), "a value that changes while the text comes does not make it jump", steve.says());
      stage.ticks(3);
      String there = steve.says();
      check(there.startsWith("//Ping 1234, you have "), "once it is there, it says what is true now", there);
      steve.ping = 5L;
      stage.ticks(21);
      check(steve.says().equals(there.replace("1234", "5")), "it is read again every second, and a number drawn by chance stays the same", steve.says() + " after " + there);
      stage.ticks((int)(run.millis() / 50L) - 83);
      check(steve.says().equals("///") && run.millis() == 8_000L, "another width does not change how long it takes", run.millis());

      Animation drawn = animation("drawn", entry("show", "title", "frames", "<red>%player_ping%\n<green>%player_ping%", "speed", "500ms", "times", "10"));
      stage.start(drawn, steve);
      check(steve.says().equals("5///"), "also in frames drawn by hand", steve.says());
      steve.ping = 6L;
      stage.ticks(25);
      check(steve.says().equals("6///"), "which say the new value as well", steve.says());
      stage.animations.stop();
      int before = steve.packets;
      stage.start(animation("still", entry("text", "Steve is %player_name%", "in", "none", "stay", "3s", "out", "none")), steve);
      stage.ticks(59);
      check(steve.packets - before == 2, "a text that stands still for three seconds is two packets", steve.packets - before);
   }

   /** What is seen of a text that changes in every tick for ten seconds: by whom least, by whom most, the most ticks without a moment, how many saw an old one. */
   private record Watched(int least, int most, int longest, int old) {
   }

   private static final String[] WORST = {"text", "Welcome to the tournament of today, all of you", "in", "none", "while", "colors", "stay", "10s", "out", "none", "to", "everyone"};

   private static Watched watch(Stage stage, int viewers, int slowAt) {
      for (int at = 0; at < viewers; at++) stage.join("P" + at);
      Animation worst = animation("worst", entry(WORST));
      AnimationPeek peek = peek(worst);
      stage.start(worst, null);
      int[] last = new int[viewers];
      int[] seen = new int[viewers];
      int longest = 0;
      int old = 0;
      for (int tick = 0; tick < 200; tick++) {
         if (tick == slowAt) stage.games.get(0).stands = 5_000_000_000L;
         if (tick > 0) stage.tick();
         String moment = peek.made(0, tick * 50L);
         for (int at = 0; at < viewers; at++) {
            Game game = stage.games.get(at);
            if (game.packets > seen[at]) {
               seen[at] = game.packets;
               last[at] = tick;
               if (at % 97 == 0 && !AnimationPeek.read(game.line).equals(moment)) old++;
            }
            longest = Math.max(longest, tick - last[at]);
         }
      }
      return new Watched(java.util.Arrays.stream(seen).min().orElse(0), java.util.Arrays.stream(seen).max().orElse(0), longest, old);
   }

   private static void many() {
      Stage stage = new Stage(25_000L, 8); // 1 ms for each core: 320 messages a tick
      Watched thousand = watch(stage, 1_000, -1);
      stage.tick();
      long gone = stage.games.stream().filter(game -> game.says().equals("///")).count();
      check(thousand.old == 0 && gone == 1_000L, "1,000 viewers of a text whose every letter changes: what is sent is the present moment, and it ends for all in the same tick", thousand + " " + gone);
      check(thousand.least >= 60 && thousand.most - thousand.least <= 2 && thousand.longest <= 6, "each of them sees " + thousand.least + " to " + thousand.most + " moments in ten seconds, nobody more than others, never " + (thousand.longest + 1) + " ticks without one", thousand);

      Watched large = watch(new Stage(25_000L, 8), 300, -1);
      check(large.least == 200, "300 viewers see every moment of it on the same machine", large);
      Watched few = watch(new Stage(5_000_000L, 1), 50, -1);
      check(few.least == 200, "50 viewers see every moment on any machine", few);
      Watched slow = watch(new Stage(25_000L, 8), 300, 100);
      check(slow.least >= 185 && slow.longest <= 7, "after something that stood for five seconds it goes on in half a second", slow);

      Stage bars = new Stage(25_000L, 8);
      for (int at = 0; at < 1_000; at++) bars.join("B" + at);
      List<String> line = new ArrayList<>(List.of(WORST));
      line.addAll(List.of("show", "bossbar"));
      Animation bar = animation("bar", entry(line.toArray(String[]::new)));
      bars.start(bar, null);
      Game one = bars.games.get(999);
      AnimationPeek there = peek(bar);
      int changes = 0;
      int others = 0;
      Component name = one.bars.get(0).name();
      for (int tick = 1; tick < 200; tick++) {
         bars.tick();
         if (one.bars.get(0).name() != name) {
            name = one.bars.get(0).name();
            changes++;
            if (!AnimationPeek.read(name).equals(there.made(0, tick * 50L))) others++;
         }
      }
      bars.tick();
      check(changes >= 60 && changes <= 66 && others == 0 && bars.games.stream().allMatch(game -> game.bars.isEmpty()), "a boss bar that 1,000 games show changes as often as there is time for", changes + " " + others);

      Stage own = new Stage();
      Animation hello = animation("hello", entry("text", "<gold>Welcome back, %player_name%!</gold>", "stay", "3s", "cursor", "_"));
      for (int at = 0; at < 1_000; at++) own.start(hello, own.join("Q" + at));
      long begins = System.nanoTime();
      own.ticks(60);
      double each = (System.nanoTime() - begins) / 1e6 / 60.0;
      check(own.games.stream().allMatch(game -> game.says().startsWith("//Welcome back, Q")) && own.errors.isEmpty(), "1,000 players who each have an animation of their own", own.errors);
      System.out.printf(Locale.ROOT, "        (%.2f ms for each tick here)%n", each);
      own.ticks(200);
      check(own.animations.size() == 0 && own.tick == null, "and all of them end", own.animations.size());
   }

   private static void lists() throws Exception {
      Stage stage = new Stage();
      Animations.use(stage.animations);
      Game steve = stage.join("Steve");
      List<String> did = new ArrayList<>();
      List<Object> waiting = new ArrayList<>();
      Problems problems = new Problems();
      ActionSequence parsed = ActionParser.parse("list", List.of(
         new LinkedHashMap<>(entry("show", "title", "text", "One", "in", "none", "stay", "2s", "out", "none", "wait", "false")),
         new LinkedHashMap<>(entry("show", "subtitle", "text", "two", "in", "none", "stay", "3s", "out", "none", "after", "500ms")),
         Map.of("type", "actionbar", "message", "then")), List.of(), "commands/list", problems);
      ActionSequence sequence = new ActionSequence("list", parsed.steps(), (millis, task) -> {
         waiting.add(millis);
         waiting.add(task);
      }, (message, error) -> did.add(message));
      sequence.run(ExecutionContext.of(steve.player));
      check(steve.says().equals("One///") && waiting.size() == 2 && waiting.get(0).equals(3_500L), "the list waits until both that play together are over", steve.says() + waiting);
      stage.ticks(10);
      check(steve.says().equals("One/two//"), "the second line comes after its half second", steve.says());
      ((Runnable)waiting.get(1)).run();
      check(steve.says().equals("One/two/then/") && did.isEmpty(), "then the next action runs", steve.says() + did);

      check(groups("show:title wait:false", "show:subtitle").equals("- 2"), "two that play together are one animation, started by the last", groups("show:title wait:false", "show:subtitle"));
      check(groups("show:title", "show:subtitle").equals("1 1"), "without wait: false they come after each other", groups("show:title", "show:subtitle"));
      check(groups("show:title wait:false", "show:title wait:false", "show:bossbar").equals("1 - 2"), "a place that is taken begins another one", groups("show:title wait:false", "show:title wait:false", "show:bossbar"));
      check(groups("show:title wait:false to:server", "show:subtitle").equals("1 1"), "and so does another audience", "");
      check(groups("show:title wait:false", "delay", "show:subtitle").equals("1 0 1"), "or anything between them", groups("show:title wait:false", "delay", "show:subtitle"));
      List<String> other = new ArrayList<>();
      JsonArray lists = cases("tools/check/fixtures/animation-groups.json");
      for (JsonElement element : lists) {
         JsonObject one = element.getAsJsonObject();
         String found = firsts(one.getAsJsonArray("list"), one.get("everyone").getAsBoolean());
         if (!found.equals(one.get("groups").getAsString())) {
            other.add(found + " instead of " + one);
         }
      }
      check(lists.size() >= 300 && other.isEmpty(), "what plays together is what Weditor says plays together", other.size() + " of " + lists.size() + ": " + other.stream().limit(3).toList());
      Animations.use(null);
   }

   /** For each action the first one of those it plays together with, -1 for what is no animation; as js/animation.js has it. */
   private static String firsts(JsonArray list, boolean everyone) {
      List<Object> entries = new ArrayList<>();
      for (JsonElement element : list) {
         Map<String, Object> entry = new LinkedHashMap<>();
         element.getAsJsonObject().entrySet().forEach(field -> entry.put(field.getKey(), field.getValue().getAsString()));
         if (entry.get("type").equals("delay")) entry.remove("type");
         entries.add(entry);
      }
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("g", entries, List.of(), "triggers/g", problems, true, new ArrayList<>(), everyone);
      if (sequence == null) {
         return "refused, " + problems.entries().get(0).text();
      }

      List<ActionSequence.Step> steps = sequence.steps();
      List<String> out = new ArrayList<>();
      int first = 0;
      for (int at = 0; at < steps.size(); at++) {
         if (!(steps.get(at).action() instanceof AnimationAction one)) {
            out.add("-1");
            first = at + 1;
            continue;
         }
         out.add("" + first);
         if (one.animation() != null) {
            if (one.animation().lines().size() != at - first + 1) out.add("with " + one.animation().lines().size() + " lines");
            first = at + 1;
         }
      }
      return String.join(" ", out);
   }

   /** For each action how many lines it starts: "-" for one whose line another starts. */
   private static String groups(String... lines) {
      List<Object> entries = new ArrayList<>();
      for (String line : lines) {
         if (line.equals("delay")) {
            entries.add(Map.of("delay", "1s"));
            continue;
         }
         Map<String, Object> entry = entry("text", "x");
         for (String field : line.split(" ")) entry.put(field.substring(0, field.indexOf(':')), field.substring(field.indexOf(':') + 1));
         entries.add(entry);
      }
      ActionSequence sequence = ActionParser.parse("g", entries, List.of(), "commands/g", new Problems());
      return String.join(" ", sequence.steps().stream().map(step -> step.isDelay() ? "0" : ((AnimationAction)step.action()).animation() == null ? "-" : "" + ((AnimationAction)step.action()).animation().lines().size()).toList());
   }

   @SafeVarargs
   private static ShowPlan plan(Map<String, Object>... entries) throws Exception {
      DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, REGISTRIES);
      return ShowPlan.of(context, List.of(entries), entry -> new ShowPlan.Written("", Map.of("text", String.valueOf(entry.get("text")))));
   }

   private static ShowMe showMe(Stage stage) {
      return new ShowMe(id -> stage.games.stream().filter(game -> game.id.equals(id)).map(game -> game.player).findFirst(), name -> Optional.empty(), stage::later, stage.errors::add, () -> stage.clock);
   }

   /** One player is shown it, whoever a real run shows it to: whole, and what comes after it waits. */
   private static void seen() throws Exception {
      for (boolean laterFirst : new boolean[]{false, true}) {
         Stage stage = new Stage();
         stage.laterFirst = laterFirst;
         Animations.use(stage.animations);
         Game steve = stage.join("Steve");
         Game alex = stage.join("Alex");
         ShowMe show = showMe(stage);
         Map<String, Object> then = Map.of("type", "actionbar", "message", "then");
         ShowPlan plan = plan(entry("show", "title", "text", "One", "in", "none", "stay", "2s", "out", "none", "to", "everyone", "view_permission", "a.b"), then);
         show.start(steve.player, plan);
         stage.ticks(39);
         String before = steve.says();
         stage.ticks(1);
         check(before.equals("One///") && steve.says().equals("//then/") && alex.packets == 0, "the next action comes when it is over, and nobody else sees any of it", before + " " + steve.says() + " " + alex.packets);
         check(plan.steps().get(0).forOthers() && !plan.steps().get(1).forOthers() && plan.steps().get(0).fields().equals(Map.of("text", "One")), "it is known that a real run shows it to others, and what is written there", plan.steps());
         stage.ticks(100);
         check(show.running() == 0 && stage.animations.size() == 0 && stage.later.isEmpty() && steve.says().equals("///") && stage.errors.isEmpty(), "nothing is left", show.running() + " " + stage.later);

         show.start(steve.player, plan(entry("show", "title", "text", "Long", "in", "none", "stay", "10m", "out", "none"), then));
         stage.ticks(1199);
         before = steve.says();
         stage.ticks(1);
         check(before.equals("Long///") && steve.says().equals("//then/"), "one of ten minutes is taken away after a minute", before + " " + steve.says());

         show.start(steve.player, plan(entry("show", "title", "text", "One", "in", "none", "stay", "20s", "to", "everyone", "wait", "false"), entry("show", "bossbar", "text", "two", "in", "none", "stay", "20s", "wait", "false"), then));
         stage.ticks(20);
         before = steve.says();
         boolean stopped = show.stop(steve.id);
         stage.tick();
         check(before.equals("One//then/two") && stopped && steve.says().equals("///") && stage.animations.size() == 0, "Stop takes away everything that is there", before + " " + steve.says());

         show.start(steve.player, plan(entry("text", "Hi %player_name% from %kicked_from%", "in", "none")));
         check(steve.says().equals("//Hi Steve from <kicked_from>/"), "their own name, and what only a real run knows as an example", steve.says());
         show.start(steve.player, plan(entry("text", "again", "in", "none", "show", "title")));
         check(steve.says().equals("again///") && show.running() == 1, "a new one ends the one before", steve.says());
         stage.ticks(20);
         steve.active = false;
         stage.ticks(200);
         check(show.running() == 0 && stage.animations.size() == 0 && stage.errors.isEmpty(), "someone who leaves is forgotten", show.running() + " " + stage.animations.size());
         Animations.use(null);
      }
      String refused = "";
      try {
         plan(entry("show", "title"));
      } catch (ShowPlan.NotShown error) {
         refused = error.text().key();
      }
      check(refused.equals("diag.animation.needsText"), "what cannot be played is refused with its reason", refused);
   }

   private static void replaced() throws Exception {
      String text = """
         a:
           actions:
             - {type: message, message: hi}
             - {type: animation, show: title, text: One, stay: 2s, x-note: mine, wait: false}
             - {type: animation, show: subtitle, text: two, x-note: his}
             - {type: message, message: bye}
         """;
      check(replaced(text, 1, 2, new ActionLists.Entry("animation", Map.of("show", "subtitle", "text", "two"), 2)).equals("[message hi, animation subtitle two his, message bye]"), "one is gone, the other keeps what the editor does not know of", "");
      check(replaced(text, 1, 2, new ActionLists.Entry("animation", new LinkedHashMap<>(Map.of("show", "title", "text", "One", "wait", "false")), 1), new ActionLists.Entry("animation", Map.of("show", "bossbar", "text", "new"), -1), new ActionLists.Entry("animation", Map.of("text", "bar"), 0))
         .equals("[message hi, animation title One false mine, animation bossbar new, animation bar, message bye]"), "what is not given is taken out, and one from elsewhere is a new one",
         replaced(text, 1, 2, new ActionLists.Entry("animation", new LinkedHashMap<>(Map.of("show", "title", "text", "One", "wait", "false")), 1), new ActionLists.Entry("animation", Map.of("show", "bossbar", "text", "new"), -1), new ActionLists.Entry("animation", Map.of("text", "bar"), 0)));
      YamlDocument kept = DraftDocuments.load(text);
      Map<String, Object> changed = new LinkedHashMap<>();
      changed.put("text", "Two");
      changed.put("show", "title");
      changed.put("times", "2");
      changed.put("wait", "false");
      ActionLists.replace(REGISTRIES.actions(), kept, "a.actions", 1, 1, List.of(new ActionLists.Entry("animation", changed, 1)), ActionTypeRegistry.Scope.TRIGGER).apply(kept);
      String order = ActionLists.read(kept, "a.actions").get(1).toString();
      check(order.equals("{type=animation, show=title, text=Two, x-note=mine, wait=false, times=2}"), "what was there stays where it was written", order);
      ActionLists.Entry one = new ActionLists.Entry("animation", Map.of("text", "x"), -1);
      check(replaced(text, 4, 0, one, one).equals("[message hi, animation title One 2s false mine, animation subtitle two his, message bye, animation x, animation x]"), "they are added at the end", replaced(text, 4, 0, one, one));
      check(replaced(text, 0, 0, one).startsWith("[animation x, message hi"), "or before another", replaced(text, 0, 0, one));
      check(replaced("a:\n  other: 1\n", 0, 0, one).equals("[animation x]"), "also where there is no list yet", replaced("a:\n  other: 1\n", 0, 0, one));
      for (String wrong : List.of("5 0", "-1 1", "3 2", "4 1", "0 -1")) {
         String[] at = wrong.split(" ");
         String told = replaced(text, Integer.parseInt(at[0]), Integer.parseInt(at[1]), one);
         check(told.startsWith("diag."), "not outside the list: " + wrong, told);
      }
      check(replaced(text, 1, 2).equals("diag.actionLists.typeRequired") && replaced(text, 0, 1, new ActionLists.Entry("animation", Map.of("show", "title", "words", "x"), -1)).equals("diag.actionLists.fieldValidAction"), "not nothing, and not a field that does not exist", "");
      ActionLists.Entry[] many = new ActionLists.Entry[ActionParser.MAX_ACTIONS - 2];
      java.util.Arrays.fill(many, one);
      check(replaced(text, 1, 2, many).length() > 100_000 && replaced(text, 1, 1, many).equals("diag.actionParser.tooManyActions"), "as many as a list may have, and not one more", "");
   }

   /** The list afterwards: of each entry its type and the values, or why it was refused. */
   private static String replaced(String text, int index, int count, ActionLists.Entry... list) throws Exception {
      YamlDocument document = DraftDocuments.load(text);
      String before = document.dump();
      try {
         EditOp op = ActionLists.replace(REGISTRIES.actions(), document, "a.actions", index, count, List.of(list), ActionTypeRegistry.Scope.TRIGGER);
         if (!document.dump().equals(before)) return "the document was changed";
         op.apply(document);
      } catch (EditorBrowser.EditorOperationException error) {
         return error.text().key();
      }
      List<String> shown = new ArrayList<>();
      for (Map<String, Object> entry : ActionLists.read(document, "a.actions")) {
         StringBuilder one = new StringBuilder();
         for (String key : List.of("type", "message", "show", "text", "stay", "wait", "x-note")) {
            if (entry.get(key) != null) one.append(one.isEmpty() ? "" : " ").append(entry.get(key));
         }
         shown.add(one.toString());
      }
      return shown.toString();
   }

   private static void written() {
      check(problems().equals("1 needsText"), "without a text there is nothing to move", problems());
      check(problems("text", "x").equals(""), "a text is enough", problems("text", "x"));
      check(problems("frames", "a\nb").equals(""), "or frames", problems("frames", "a\nb"));
      Map<String, String> wrong = new LinkedHashMap<>();
      wrong.put("show=chat", "1 invalidValidValues");
      wrong.put("in=zoom", "1 invalidValidValues");
      wrong.put("while=dance", "1 invalidValidValues");
      wrong.put("out=boom", "1 invalidValidValues");
      wrong.put("to=nobody", "1 invalidValidValues");
      wrong.put("if-busy=push", "1 invalidValidValues");
      wrong.put("in=slide,from=above", "1 invalidValidValues");
      wrong.put("in=slide,track=rails", "1 invalidValidValues");
      wrong.put("stay=3", "1 invalidWriteNumberUnit");
      wrong.put("stay=8d", "1 aboveAtMostGot");
      wrong.put("in-time=0s", "1 aboveAtMostGot");
      wrong.put("while=shine,colors=orange-ish", "1 colour");
      wrong.put("while=shine,colors=#12345", "1 colour");
      wrong.put("times=0", "1 times");
      wrong.put("times=1.5", "1 times");
      wrong.put("show=bossbar,progress=2", "1 progress");
      wrong.put("show=bossbar,color=orange", "1 invalidValidValues");
      wrong.put("show=bossbar,overlay=dots", "1 invalidValidValues");
      wrong.put("wait=maybe", "1 fieldTrueFalse");
      wrong.put("in-sound=Not A Sound", "1 invalidSoundMinecraftSoundIds");
      wrong.put("color=red", "0 noEffect");
      wrong.put("cycle=2s", "0 noEffect");
      wrong.put("in=fade,out=fade,cursor=_", "0 noEffect");
      wrong.put("end=Go", "0 noEffect");
      wrong.put("speed=1s", "0 noEffect");
      wrong.put("in=none,in-time=1s", "0 noEffect");
      wrong.put("while=blink,cycle=200ms", "0 flashes");
      wrong.put("colour=red", "0 unknownFieldNear");
      wrong.forEach((fields, meant) -> {
         String[] pairs = ("text=x," + fields).split("[=,]");
         String told = problems(pairs);
         if (!told.equals(meant)) check(false, fields, told + " instead of " + meant);
      });
      check(true, wrong.size() + " mistakes are told", "");
      Map<String, String> right = new LinkedHashMap<>();
      right.put("stay=0", "");
      right.put("stay=0s", "");
      right.put("after=0", "");
      right.put("while=shine,colors=gold #ff7a18", "");
      right.put("while=colors,colors=GOLD;dark_red", "");
      right.put("times=999999", "");
      right.put("IN=slide,track=none", "0 unknownFieldNear");
      right.put("in=SLIDE,track=none,from=Left", "");
      right.put("show=bossbar,progress=drain,overlay=notched_6,color=PINK", "");
      right.put("stay=1m,wait=false,to=everyone,view_permission=a.b,if-busy=skip", "");
      right.forEach((fields, meant) -> {
         String told = problems(("text=x," + fields).replace(";", " ").split("[=,]"));
         if (!told.equals(meant)) check(false, fields, told + " instead of " + (meant.isEmpty() ? "nothing" : meant));
      });
      check(true, right.size() + " other ways to write it are fine", "");

      Problems proxy = new Problems();
      ActionSequence none = ActionParser.parse("p", List.of(entry("text", "x", "to", "player")), List.of(), "triggers/p", proxy, true, List.of(), true);
      check(none == null && proxy.entries().get(0).text().key().endsWith("nobodyInParticular"), "a trigger without a player has nobody in particular to show it to", proxy.entries());
      Problems usual = new Problems();
      ActionSequence all = ActionParser.parse("p", List.of(entry("text", "x")), List.of(), "triggers/p", usual, true, List.of(), true);
      check(all != null && usual.size() == 0 && ((AnimationAction)all.steps().get(0).action()).animation().to() == Animation.Audience.EVERYONE, "there it is for everyone when nothing is said", usual.entries());
      Problems named = new Problems();
      check(ActionParser.parse("p", List.of(entry("text", "Hi %player_name%")), List.of(), "triggers/p", named, true, List.of(), true) == null, "and cannot say a player's name", named.entries());
   }

   /** How many errors, and the first thing that is said; "" when nothing is. */
   private static String problems(String... fields) {
      Problems problems = new Problems();
      ActionParser.parse("w", List.of(entry(fields)), List.of(), "commands/w", problems);
      return problems.size() == 0 ? "" : problems.errors() + " " + problems.entries().get(0).text().key().replaceAll("^.*\\.", "");
   }

   /** Two lines that make the same sound in the same tick make it once. */
   private static String once(String sounds) {
      Map<String, String> once = new LinkedHashMap<>();
      for (String sound : sounds.split("\n")) {
         once.put(sound.replaceAll(" \\S+$", ""), sound);
      }
      return String.join("\n", once.values()).trim();
   }

   private static String compare(Game game, AnimationPeek peek, int line, long time) {
      Place place = peek.show(line);
      double meant = peek.alpha(line, time);
      double bright = game.bright(place);
      if (meant < 0.0) {
         // a title that is not there while its subtitle is: an empty one
         boolean nothing = bright < 0.0 || AnimationPeek.read(game.text(place)).equals("0");
         return nothing || bright < 0.051 && place == Place.ACTIONBAR ? null : "still there: " + game.says(place);
      }

      String made = peek.made(line, time);
      if (bright < 0.0) {
         return made.indexOf('\n') < 0 || meant == 0.0 ? null : "not there: " + made.replace('\n', ' ');
      }
      if (Math.abs(meant - bright) > 1e-6) {
         return "brightness " + bright + " instead of " + meant;
      }
      String read = AnimationPeek.read(game.text(place));
      if (!read.equals(made)) {
         return "shows " + read.replaceAll(" StyleImpl.*", "").replace('\n', ' ') + " instead of " + made.replaceAll(" StyleImpl.*", "").replace('\n', ' ');
      }
      return place != Place.BOSSBAR || Math.abs(game.bars.get(0).progress() - peek.progress(line, time)) < 1.0 / 182.0 ? null
         : "the bar is at " + game.bars.get(0).progress() + " instead of " + peek.progress(line, time);
   }

   // ---- the usual

   private static void section(String name, Body body) {
      System.out.println("== " + name);
      try {
         body.run();
      } catch (Throwable error) {
         failed++;
         System.out.println("  FAIL  " + name + " ended with " + error);
         error.printStackTrace(System.out);
      }
   }

   private static void check(boolean ok, String name, Object extra) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name + "  " + extra);
      }
   }
}
