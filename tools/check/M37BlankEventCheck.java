import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M37: the blank event, on: conditions_met. The real parser and TriggerManager; only the players are fakes. It runs once
 * each time a player's conditions become true, stands alone, needs a condition, and keeps to the per-player limits.
 */
public final class M37BlankEventCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static void section(String name) {
      System.out.println("-- " + name);
   }

   /** A player whose server, permissions and connection a check changes as it goes. */
   private static final class Fake {
      final String name;
      final UUID id;
      final List<String> got = new ArrayList<>();
      final Set<String> permissions = new HashSet<>();
      String server;
      boolean active = true;
      boolean broken;
      final Player player;

      Fake(String name, String server) {
         this.name = name;
         this.id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
         this.server = server;
         this.player = (Player) Proxy.newProxyInstance(M37BlankEventCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
               case "getUniqueId": return this.id;
               case "getUsername": return this.name;
               case "isActive": return this.active;
               case "hasPermission":
                  if (this.broken) {
                     throw new IllegalStateException("permissions are down");
                  }
                  return this.permissions.contains((String) args[0]);
               case "getCurrentServer": return this.server == null ? Optional.empty() : Optional.of(on(this.server));
               case "sendMessage":
                  if (args != null && args.length > 0 && args[0] instanceof Component component) {
                     this.got.add(PlainTextComponentSerializer.plainText().serialize(component));
                  }
                  return null;
               case "hashCode": return System.identityHashCode(proxy);
               case "equals": return proxy == args[0];
               case "toString": return "FakePlayer[" + this.name + "]";
               default:
                  Class<?> type = method.getReturnType();
                  if (type == boolean.class) return false;
                  if (type == int.class || type == long.class) return 0;
                  if (type == Optional.class) return Optional.empty();
                  return null;
            }
         });
      }

      /** What the player was sent since the last time this was asked. */
      List<String> take() {
         List<String> now = List.copyOf(this.got);
         this.got.clear();
         return now;
      }
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M37BlankEventCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private record Loaded(TriggerSet set, Problems problems) {
      boolean error(String part) {
         return this.problems.entries().stream().anyMatch(e -> e.level() == Problems.Level.ERROR && e.message().contains(part));
      }

      boolean warning(String part) {
         return this.problems.entries().stream().anyMatch(e -> e.level() == Problems.Level.WARN && e.message().contains(part));
      }
   }

   private static Loaded load(String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("triggers:\n" + yaml.indent(2)).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      return new Loaded(set, problems);
   }

   private static TriggerSet triggers(String yaml) throws Exception {
      Loaded loaded = load(yaml);
      if (loaded.problems().hasErrors()) {
         throw new IllegalStateException(loaded.problems().entries().toString());
      }

      return loaded.set();
   }

   /** One conditions_met trigger that sends its own name. */
   private static String trigger(String name, String more) {
      return name + ":\n  on: conditions_met\n" + more.indent(2) + "  actions:\n    - type: message\n      message: \"" + name + "\"\n";
   }

   private static final String ARENA = "conditions:\n  - server: arena\n";
   private static final String VIP = "conditions:\n  - permission: vip\n";

   private static final class World {
      final List<String> errors = new ArrayList<>();
      final TriggerManager manager;
      final List<Player> online = new ArrayList<>();
      long now = 1_000_000L;

      World(String yaml) throws Exception {
         Path dir = Files.createTempDirectory("m37");
         ActionSequence.Scheduler direct = (delay, task) -> task.run();
         JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), direct, (message, error) -> { });
         this.manager = new TriggerManager(store, (message, error) -> this.errors.add(message), direct, () -> this.now, RegistrySet.builtIns().build());
         this.manager.apply(triggers(yaml));
      }

      void join(Fake fake) {
         this.online.add(fake.player);
         this.manager.connected(fake.player, null);
      }

      void leave(Fake fake) {
         this.online.remove(fake.player);
         this.manager.disconnected(fake.player);
      }

      void tick() {
         this.now += 1_000L;
         this.manager.tick(this.online);
      }

      List<String> tick(Fake fake) {
         this.tick();
         return fake.take();
      }

      long recorded(String trigger, RunHistory.Outcome outcome) {
         return this.manager.history().newest(RunHistory.all(), 500).stream()
            .filter(entry -> entry.trigger().equals(trigger) && entry.outcome() == outcome).count();
      }
   }

   public static void main(String[] args) throws Exception {
      section("loading: alone, and with at least one condition");
      Loaded good = load(trigger("t", ARENA));
      Trigger parsed = good.set().find("t");
      check(parsed != null && good.problems().entries().isEmpty() && parsed.startsFromEvent() && !parsed.proxyWide(),
         "a trigger with conditions loads without a word, runs for a player and starts chains");
      Loaded none = load(trigger("t", ""));
      check(none.set().find("t") == null && none.error("needs 'conditions'"), "without conditions it is an error");
      Loaded empty = load(trigger("t", "conditions: []\n"));
      check(empty.set().find("t") == null && empty.error("needs 'conditions'"), "an empty list of conditions is the same error");
      check(load(trigger("t", "once: true\n")).error("needs 'conditions'"), "a limit does not stand in for a condition");
      for (String other : List.of("join", "chain", "interval", "schedule")) {
         Loaded both = load("t:\n  on: [conditions_met, " + other + "]\n  every: 10s\n  at: \"09:00\"\n" + ARENA.indent(2) + "  actions:\n    - type: message\n      message: hi\n");
         check(both.set().find("t") == null && both.problems().hasErrors(), "together with " + other + " it is an error");
      }
      check(load("t:\n  on: [join, conditions_met]\n" + ARENA.indent(2) + "  actions:\n    - type: message\n      message: hi\n").error("'conditions_met' stands alone"),
         "the error names the event that stands alone");
      check(load(trigger("t", "conditions:\n  - server: arena\n  - chance: 10\n")).warning("'chance' is drawn again every second"), "a chance warns that it is drawn every second");
      check(!load(trigger("t", ARENA)).warning("chance"), "and nothing else does");
      check(load(trigger("t", ARENA + "every: 10s\n")).warning("'every'"), "timing does not apply to it");
      // M43e: with scope: proxy the conditions are those of the whole proxy
      check(load(trigger("t", ARENA + "scope: proxy\n")).problems().hasErrors() && !load("t:\n  on: conditions_met\n  scope: proxy\n  proxy_conditions:\n    - server_up: arena\n  actions:\n    - type: log\n      message: up\n").problems().hasErrors(),
         "for the whole proxy it takes conditions about the proxy, not about a player");

      section("the editors read the same rules");
      TriggerSchema schema = new TriggerSchema(RegistrySet.builtIns().build());
      check(schema.issues(new java.util.LinkedHashSet<>(List.of("conditions_met", "join")), null, true, false, false).stream().anyMatch(TriggerSchema.Issue::isError)
            && schema.issues(Set.of("conditions_met"), null, true, false, false).isEmpty(), "the editor refuses a second event and accepts it alone");
      check(required(schema, "conditions_met") && !required(schema, "join"), "Only when is required for it and optional for the others");
      Set<String> fields = schema.fieldViews(Set.of("conditions_met"), null).stream()
         .filter(view -> schema.rule(TriggerSchema.Field.of(view.key()), Set.of("conditions_met"), null).shown())
         .map(TriggerSchema.FieldView::key).collect(Collectors.toSet());
      check(fields.equals(Set.of("conditions", "once", "max_times", "cooldown", "while-running", "then")), "it offers the conditions, the per-player limits and what comes after, no event details and no timing: " + fields);

      section("it runs each time the conditions become true");
      World world = new World(trigger("arena", ARENA));
      Fake alex = new Fake("Alex", "lobby");
      world.join(alex);
      check(world.tick(alex).isEmpty() && world.tick(alex).isEmpty(), "nothing while a condition is false");
      check(world.manager.history().newest(RunHistory.all(), 500).isEmpty(), "and the history is not filled with a line a second");
      alex.server = "arena";
      check(world.tick(alex).equals(List.of("arena")), "it runs when they become true");
      check(world.tick(alex).isEmpty() && world.tick(alex).isEmpty(), "and not again while they stay true");
      alex.server = null;
      world.tick();
      alex.server = "arena";
      check(world.tick(alex).isEmpty(), "a moment between two servers is not a change");
      alex.server = "lobby";
      world.tick();
      alex.server = "arena";
      check(world.tick(alex).equals(List.of("arena")), "false and true again runs it again");
      check(world.recorded("arena", RunHistory.Outcome.RAN) >= 1 && world.manager.history().newest(RunHistory.all(), 500).stream().allMatch(e -> e.event().equals("conditions_met")),
         "the history names the event");

      section("joining and leaving");
      Fake bea = new Fake("Bea", "arena");
      world.online.add(bea.player);
      check(world.tick(bea).isEmpty(), "a player whose join has not been handled yet is not looked at");
      world.manager.connected(bea.player, null);
      check(world.tick(bea).equals(List.of("arena")) && world.tick(bea).isEmpty(), "conditions that are true at the join count once");
      check(alex.take().isEmpty(), "each player is looked at on their own");
      world.leave(bea);
      world.tick();
      world.join(bea);
      check(world.tick(bea).equals(List.of("arena")), "a new visit starts anew");
      bea.active = false;
      bea.server = "lobby";
      world.tick();
      bea.active = true;
      bea.server = "arena";
      check(world.tick(bea).isEmpty(), "a player who is disconnecting is not looked at");

      World firsts = new World(trigger("newcomer", "conditions:\n  - first_join: true\n") + trigger("regular", "conditions:\n  - first_join: false\n"));
      Fake cy = new Fake("Cy", "lobby");
      firsts.join(cy);
      check(firsts.tick(cy).equals(List.of("newcomer")) && firsts.tick(cy).isEmpty(), "first_join holds during the whole first visit");
      firsts.leave(cy);
      firsts.join(cy);
      check(firsts.tick(cy).equals(List.of("regular")), "and not on the next one");

      section("the limits of a player");
      World limits = new World(trigger("one", "once: true\n" + VIP) + trigger("two", "max_times: 2\n" + VIP) + trigger("cool", "cooldown: 1h\n" + VIP));
      Fake dan = new Fake("Dan", "lobby");
      limits.join(dan);
      limits.tick();
      dan.permissions.add("vip");
      check(limits.tick(dan).equals(List.of("one", "two", "cool")), "all three run the first time");
      dan.permissions.clear();
      limits.tick();
      dan.permissions.add("vip");
      check(limits.tick(dan).equals(List.of("two")), "the second time once and cooldown refuse, max_times: 2 has one left");
      check(limits.tick(dan).isEmpty(), "a refused run is not tried again while the conditions stay true");
      dan.permissions.clear();
      limits.tick();
      dan.permissions.add("vip");
      check(limits.tick(dan).isEmpty(), "and the third time none is left");
      check(limits.recorded("one", RunHistory.Outcome.SKIPPED) >= 1 && limits.recorded("cool", RunHistory.Outcome.SKIPPED) >= 1, "the history says a limit refused it");

      section("a reload");
      World reload = new World(trigger("arena", ARENA));
      Fake eve = new Fake("Eve", "arena");
      reload.join(eve);
      reload.tick();
      eve.take();
      reload.manager.apply(triggers(trigger("arena", ARENA)));
      check(reload.tick(eve).isEmpty(), "what was true stays known, so nothing runs again");
      reload.manager.apply(triggers(trigger("arena", ARENA) + trigger("added", ARENA)));
      check(reload.tick(eve).equals(List.of("added")), "a trigger the reload added is looked at for the first time");
      reload.manager.apply(triggers(trigger("added", ARENA)));
      reload.tick();
      reload.manager.apply(triggers(trigger("arena", ARENA) + trigger("added", ARENA)));
      check(reload.tick(eve).equals(List.of("arena")), "one that was away and came back starts anew");
      reload.manager.apply(TriggerSet.EMPTY);
      reload.tick();
      reload.manager.apply(triggers(trigger("arena", ARENA)));
      check(reload.tick(eve).equals(List.of("arena")), "also after a while without any such trigger, for a player who joined before");

      section("chains, and conditions that fail");
      World chain = new World(
         "start:\n  on: conditions_met\n" + ARENA.indent(2) + "  then: [next]\n  actions:\n    - type: message\n      message: \"%trigger% on %server_name%\"\n"
            + "next:\n  on: chain\n  actions:\n    - type: message\n      message: next\n");
      Fake fay = new Fake("Fay", "arena");
      chain.join(fay);
      check(chain.tick(fay).equals(List.of("conditions_met on arena", "next")), "it fills %trigger% and starts a chain");

      World broken = new World(trigger("vip", VIP) + trigger("arena", ARENA));
      Fake gus = new Fake("Gus", "arena");
      gus.broken = true;
      broken.join(gus);
      check(broken.tick(gus).equals(List.of("arena")), "a condition that throws does not stop the other triggers");
      broken.tick();
      broken.tick();
      check(broken.errors.size() == 1, "and is reported once, not every second (" + broken.errors.size() + ")");
      gus.broken = false;
      gus.permissions.add("vip");
      check(broken.tick(gus).equals(List.of("vip")), "once it works again, so does the trigger");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static boolean required(TriggerSchema schema, String event) {
      return schema.fieldViews(Set.of(event), null).stream().anyMatch(view -> view.key().equals("conditions") && view.required());
   }
}
