import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.ConditionRegistry.Scope;
import com.bachcter.velocityconduit.triggers.ConditionRegistry.ValueKind;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M13F F6: the {@link ConditionRegistry} is the one source for the PLAYER and PROXY condition vocabularies, value
 * shapes, group operators and depth limits. The two parsers stay separate and ask it which names exist; the editor
 * builds its trees, chat grammar and browser controls from it. This check pins that agreement: nested all/any/xor/not,
 * leaf value shapes, depth limits, unknown nodes and the player/proxy restriction behave as the parsers do.
 */
public class M13F6Check {
   private static int passed;
   private static int failed;

   private static final ConditionRegistry REGISTRY = RegistrySet.builtIns().build().conditions();

   public static void main(String[] args) throws Exception {
      section("registry: vocabularies, shapes, order", M13F6Check::vocabulary);
      section("group operators are named for a person", M13F6Check::groupLabels);
      section("testing conditions against a player uses the runtime answer", M13F6Check::probe);
      section("chat value grammar per value kind", M13F6Check::grammar);
      section("parser agreement: names, scope restriction, error text", M13F6Check::parserAgreement);
      section("depth limits: registry, parser and editor", M13F6Check::depth);
      section("tree reading: nested groups, value shapes, unknown nodes", M13F6Check::trees);
      section("Gate A for the condition registry", M13F6Check::gateA);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   private static String message(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return String.valueOf(e.getMessage());
      }
   }

   private static void probe() {
      ConditionRegistry registry = ConditionRegistry.builtIn();
      var steve = new com.bachcter.velocityconduit.triggers.ConditionContext("Steve", "lobby", null, false, node -> node.equals("vip.join"), "");
      List<Object> tree = List.of(Map.of("server", List.of("lobby", "hub")), Map.of("not", List.of(Map.of("permission", "vip.join"))));
      var result = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, tree, steve);
      check(result.error() == null && !result.pass(), "on lobby with vip.join, 'on lobby and not vip.join' does not pass");
      check(result.rows().equals(List.of(true, false)), "each row is answered on its own: on lobby yes, not vip.join no");
      var any = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, List.of(Map.of("any", tree)), steve);
      check(any.pass() && any.rows().equals(List.of(true, false)), "a single top-level 'any' passes when one row does, and lists its children as rows");
      var deep = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, List.of(Map.of("not", List.of(Map.of("any", tree))), Map.of("server", "lobby")), steve);
      check(deep.held().equals(Map.of("0", false, "0-0", true, "0-0-0", true, "0-0-1", false, "0-0-1-0", true, "1", true)), "every condition and group is answered at its place, for the wires of the circuit");
      one(registry, steve);
      var bad = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, List.of(Map.of("username", "[")), steve);
      check(bad.error() != null, "a tree the parser rejects is reported, not answered");
      var proxy = com.bachcter.velocityconduit.editor.ConditionProbe.proxy(registry, List.of(Map.of("online_players", Map.of("min", 5))), 3);
      check(proxy.error() == null && !proxy.pass() && proxy.rows().equals(List.of(false)), "proxy conditions are tested against the live player count");
   }

   /**
    * M43: exactly one, with none, one and two of them true, and in both words the file has for it: xor, and one, the word of 1.16.0;
    * and a list whose only group is turned round is shown with its rows.
    */
   private static void one(ConditionRegistry registry, com.bachcter.velocityconduit.triggers.ConditionContext steve) {
      Map<String, Object> yes = Map.of("server", "lobby"), too = Map.of("permission", "vip.join"), no = Map.of("server", "hub");
      for (String word : List.of("xor", "one")) {
         for (List<Object> list : List.of(List.<Object>of(no, no), List.<Object>of(no, yes, no), List.<Object>of(yes, too), List.<Object>of(yes, no, too))) {
            boolean wanted = list.stream().filter(item -> item != no).count() == 1;
            List<Object> tree = List.of(Map.of(word, list));
            var found = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, tree, steve);
            var turned = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, List.of(Map.of("not", tree)), steve);
            check(found.error() == null && found.pass() == wanted && turned.pass() != wanted, "'" + word + "' holds when exactly one does, and 'not' turns it round: " + list);
            check(found.rows().size() == list.size() && turned.rows().equals(found.rows()), "its conditions are the rows of the page, turned round or not: " + list);
            Problems problems = new Problems();
            String failure = ConditionParser.parse(tree, "test", problems, registry).failure(steve);
            check((failure == null) == wanted && (wanted || failure.startsWith(word + ": [")), "and what failed is named in the word of the file: " + failure);
         }
         for (int online : new int[] {3, 5, 9}) {
            List<Object> tree = List.of(Map.of(word, List.of(Map.of("online_players", Map.of("min", 5)), Map.of("online_players", Map.of("min", 9)))));
            check(com.bachcter.velocityconduit.editor.ConditionProbe.proxy(registry, tree, online).pass() == (online == 5), "'" + word + "' for the proxy with " + online + " online");
         }
      }
      var all = com.bachcter.velocityconduit.editor.ConditionProbe.player(registry, List.of(Map.of("not", List.of(yes, too))), steve);
      check(!all.pass() && all.rows().equals(List.of(true, true)), "the whole list turned round shows its rows as well");
   }

   private static void groupLabels() {
      ConditionRegistry registry = ConditionRegistry.builtIn();
      check(registry.groupLabel("all").equals("All of these") && registry.groupLabel("any").equals("Any of these"),
         "all and any read as 'All of these' and 'Any of these'");
      check(registry.groupLabel("not").equals("Not all of these"), "not reads as 'Not all of these', matching not(and(children))");
      @SuppressWarnings("unchecked")
      Map<String, Object> player = (Map<String, Object>) registry.describe().get("player");
      @SuppressWarnings("unchecked")
      Map<String, Object> info = (Map<String, Object>) player.get("groupInfo");
      check(info != null && info.keySet().equals(new java.util.LinkedHashSet<>(registry.groups())), "the browser gets a label and help for every group");
      for (Scope scope : Scope.values()) {
         for (String id : registry.leafIds(scope)) {
            check(!registry.leafLabel(id, false).equals(id) && !registry.leafLabel(id, true).equals(registry.leafLabel(id, false)),
               "'" + id + "' reads as a phrase, with a distinct negated phrase");
         }
      }
      check(registry.leafLabel("server", true).equals("is not on server"), "the negated phrase of server is 'is not on server'");
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> playerLeaves = (List<Map<String, Object>>) ((Map<String, Object>) registry.describe().get("player")).get("leaves");
      check(playerLeaves.stream().anyMatch(leaf -> "server".equals(leaf.get("id")) && "servers".equals(leaf.get("suggest"))),
         "the server condition tells the editor to suggest the proxy's registered servers");
      ConditionRegistry bare = ConditionRegistry.builder().groups(List.of("all")).build();
      check(bare.groupLabel("all").equals("all"), "a group registered without a label is shown by its id");
   }

   private static void vocabulary() {
      check(REGISTRY.leafIds(Scope.PLAYER).equals(List.of("server", "permission", "first_join", "auth_method", "username", "var", "time", "chance", "client_version", "run_count", "locale", "client_brand", "server_online", "last_seen", "server_up", "compare", "online_for", "playtime", "ping", "hostname", "online_mode", "date", "global", "online", "online_with", "afk", "world", "game_mode", "health", "luckperms_group", "luckperms_permission", "bedrock", "bedrock_linked", "maintenance", "maintenance_server", "ajqueue_queued", "vanished")), "the player leaves, in the parser's order (M17F added var, time, chance, client_version, run_count, locale, client_brand, server_online, last_seen and server_up; M43e compare to online_with; M43f afk to health; M33 the plugin integrations')");
      check(REGISTRY.leafIds(Scope.PROXY).equals(List.of("online_players", "time", "chance", "server_online", "server_up", "compare", "hostname", "date", "global", "online", "online_with", "maintenance", "maintenance_server")), "the proxy leaves (M17F added time, chance, server_online and server_up; M33e Maintenance's)");
      check(REGISTRY.groups().equals(List.of("all", "any", "xor", "not")), "the shared group operators");
      check(REGISTRY.isGroup("one") && REGISTRY.isKnown(Scope.PROXY, "One") && REGISTRY.groupLabel("one").equals(REGISTRY.groupLabel("xor")) && !REGISTRY.names(Scope.PLAYER).contains("one"),
         "'one', the word of 1.16.0, is the same gate as 'xor', and is not offered beside it");
      check(REGISTRY.names(Scope.PLAYER).equals(ConditionParser.NAMES) && REGISTRY.names(Scope.PROXY).equals(ProxyConditionParser.NAMES),
         "the registry names equal the vocabularies the parsers list");
      check(REGISTRY.find(Scope.PLAYER, "server").kind() == ValueKind.TEXT_OR_LIST && REGISTRY.find(Scope.PLAYER, "first_join").kind() == ValueKind.BOOLEAN
            && REGISTRY.find(Scope.PLAYER, "username").kind() == ValueKind.TEXT && REGISTRY.find(Scope.PROXY, "online_players").kind() == ValueKind.COUNT_OR_RANGE,
         "each leaf has the value shape its parser reads");
      check(REGISTRY.find(Scope.PLAYER, "auth_method").options().equals(ConditionParser.AUTH_METHODS), "auth_method lists the methods the parser knows");
      check(REGISTRY.find(Scope.PROXY, "server") == null && REGISTRY.find(Scope.PLAYER, "online_players") == null, "a leaf belongs to exactly one scope");
      check(REGISTRY.isKnown(Scope.PLAYER, "ALL") && REGISTRY.isKnown(Scope.PROXY, "not") && !REGISTRY.isKnown(Scope.PLAYER, "bogus"), "lookups are case-insensitive and groups are shared");
      Map<String, Object> described = REGISTRY.describe();
      check(described.containsKey("player") && described.containsKey("proxy"), "the browser description has both scopes");
   }

   private static void grammar() {
      check(Boolean.TRUE.equals(REGISTRY.decode(Scope.PLAYER, "first_join", " Yes ")) && Boolean.FALSE.equals(REGISTRY.decode(Scope.PLAYER, "first_join", "off")), "booleans accept true/yes/on and false/no/off");
      check(message(() -> REGISTRY.decode(Scope.PLAYER, "first_join", "maybe")).contains("is not true or false"), "a non-boolean is refused with the old text");
      check("lobby".equals(REGISTRY.decode(Scope.PLAYER, "server", "lobby")) && List.of("lobby", "hub").equals(REGISTRY.decode(Scope.PLAYER, "server", "lobby, hub")),
         "one text stays a scalar, several become a list");
      check("^Admin.*".equals(REGISTRY.decode(Scope.PLAYER, "username", " ^Admin.* ")), "a text leaf keeps its text, trimmed");
      check(Integer.valueOf(5).equals(REGISTRY.decode(Scope.PROXY, "online_players", "5")), "an exact count is a number");
      check(Map.of("min", 2, "max", 9).equals(REGISTRY.decode(Scope.PROXY, "online_players", "min=2 max=9")), "bounds are a min/max map");
      check(message(() -> REGISTRY.decode(Scope.PROXY, "online_players", "lots")).contains("needs a number or min=/max= bounds"), "bad bounds are refused");
      check(message(() -> REGISTRY.decode(Scope.PROXY, "online_players", "min=x")).contains("is not a whole number"), "a non-numeric bound is refused");
      check(message(() -> REGISTRY.decode(Scope.PROXY, "server", "lobby")).equals("'server' is not a proxy condition (valid: online_players, time, chance, server_online, server_up, compare, hostname, date, global, online, online_with, maintenance, maintenance_server; use 'group' for all/any/xor/not)"),
         "a player leaf in the proxy scope is refused with the exact old text");
   }

   private static Problems parsePlayer(Object raw, ConditionRegistry registry) {
      Problems problems = new Problems();
      ConditionParser.parse(raw, "t", problems, registry);
      return problems;
   }

   private static Problems parseProxy(Object raw, ConditionRegistry registry) {
      Problems problems = new Problems();
      ProxyConditionParser.parse(raw, "t", problems, registry);
      return problems;
   }

   private static List<Object> list(Object... items) {
      return new ArrayList<>(Arrays.asList(items));
   }

   private static Map<String, Object> one(String key, Object value) {
      Map<String, Object> map = new LinkedHashMap<>();
      map.put(key, value);
      return map;
   }

   private static void parserAgreement() {
      Map<String, Object> playerSamples = new LinkedHashMap<>();
      playerSamples.put("server", "lobby");
      playerSamples.put("permission", list("a.b", "c.d"));
      playerSamples.put("first_join", true);
      playerSamples.put("auth_method", "premium");
      playerSamples.put("username", "^A.*");
      playerSamples.put("var", "visits >= 3");
      playerSamples.put("server_up", "survival");
      playerSamples.put("time", "08:00-22:00");
      playerSamples.put("chance", "25%");
      playerSamples.put("client_version", ">= 1.20.5");
      playerSamples.put("run_count", "welcome >= 3");
      playerSamples.put("locale", "vi_vn");
      playerSamples.put("client_brand", list("fabric", "forge"));
      playerSamples.put("server_online", "lobby >= 5");
      playerSamples.put("last_seen", "> 7d");
      playerSamples.put("luckperms_group", "vip");
      playerSamples.put("luckperms_permission", "network.fly");
      playerSamples.put("bedrock", true);
      playerSamples.put("bedrock_linked", false);
      playerSamples.put("maintenance", false);
      playerSamples.put("maintenance_server", "survival");
      playerSamples.put("ajqueue_queued", true);
      playerSamples.put("vanished", false);
      playerSamples.put("compare", "1 = 1");
      playerSamples.put("online_for", "> 10m");
      playerSamples.put("playtime", "> 10h");
      playerSamples.put("ping", "< 150");
      playerSamples.put("hostname", "play.example.com");
      playerSamples.put("online_mode", true);
      playerSamples.put("date", "12-24 - 12-26");
      playerSamples.put("global", "event");
      playerSamples.put("online", "Alex");
      playerSamples.put("online_with", "network.staff");
      playerSamples.put("afk", "> 10m");
      playerSamples.put("world", "nether");
      playerSamples.put("game_mode", "creative");
      playerSamples.put("health", "< 6");
      for (String id : REGISTRY.leafIds(Scope.PLAYER)) {
         check(!parsePlayer(list(one(id, playerSamples.get(id))), REGISTRY).hasErrors(), "the player parser handles the registered leaf '" + id + "'");
         // M17F: server_up exists in both scopes, so only the player-only leaves must be refused by the proxy parser.
         if (!REGISTRY.leafIds(Scope.PROXY).contains(id)) {
            check(parseProxy(list(one(id, playerSamples.get(id))), REGISTRY).hasErrors(), "the proxy parser rejects the player leaf '" + id + "'");
         }
      }

      for (Object value : List.of(4, one("min", 1))) {
         check(!parseProxy(list(one("online_players", value)), REGISTRY).hasErrors(), "the proxy parser handles online_players " + value);
      }

      check(parsePlayer(list(one("online_players", 4)), REGISTRY).hasErrors(), "the player parser rejects the proxy leaf");
      for (String op : REGISTRY.groups()) {
         check(!parsePlayer(list(one(op, list(one("server", "lobby")))), REGISTRY).hasErrors() && !parseProxy(list(one(op, list(one("online_players", 1)))), REGISTRY).hasErrors(),
            "both parsers handle the group '" + op + "'");
      }

      Problems unknown = parsePlayer(list(one("bogus", 1)), REGISTRY);
      check(unknown.entries().stream().anyMatch(e -> e.message().contains("unknown condition 'bogus' (41 conditions exist; the Wiki's Reference pages list them)")),
         "M34a: an unknown condition with no near name points to the Wiki with the registry's count");
      Problems unknownProxy = parseProxy(list(one("bogus", 1)), REGISTRY);
      check(unknownProxy.entries().stream().anyMatch(e -> e.message().contains("unknown proxy condition 'bogus' (valid proxy conditions: online_players, time, chance, server_online, server_up, compare, hostname, date, global, online, online_with, maintenance, maintenance_server, all, any, xor, not)")),
         "the proxy text is unchanged too");

      // The registry decides which names exist; a registry without a leaf makes the parser treat it as unknown.
      ConditionRegistry withoutUsername = ConditionRegistry.builder().groups(List.of("all", "any", "not"))
         .add(new ConditionRegistry.Leaf("server", Scope.PLAYER, ValueKind.TEXT_OR_LIST, "", "", List.of())).build();
      check(parsePlayer(list(one("username", "x")), withoutUsername).entries().stream().anyMatch(e -> e.message().contains("unknown condition 'username' (valid conditions: server, all, any, not)")),
         "a name the registry lacks is unknown to the parser");

      // A registered name alone adds no behaviour: the typed handler is the parser's.
      ConditionRegistry withPing = ConditionRegistry.builder().groups(List.of("all", "any", "not"))
         .add(new ConditionRegistry.Leaf("pong", Scope.PLAYER, ValueKind.TEXT, "", "", List.of())).build();
      check(parsePlayer(list(one("pong", "5")), withPing).entries().stream().anyMatch(e -> e.message().contains("registered but this parser has no handler")),
         "a leaf with no parser handler is reported, never silently honoured");
   }

   /** {@code groups} nested {@code all} groups around one leaf, as the raw YAML list the parsers read. */
   private static List<Object> nested(int groups, Object leaf) {
      Object node = leaf;
      for (int i = 0; i < groups; i++) {
         node = one("all", list(node));
      }

      return list(node);
   }

   private static void depth() {
      int player = REGISTRY.maxDepth(Scope.PLAYER);
      int proxy = REGISTRY.maxDepth(Scope.PROXY);
      check(player == ConditionParser.MAX_DEPTH && proxy == ProxyConditionParser.MAX_DEPTH, "the registry limits are the parsers' limits");
      for (int groups = 1; groups <= 10; groups++) {
         boolean playerAccepted = !parsePlayer(nested(groups, one("server", "lobby")), REGISTRY).hasErrors();
         boolean proxyAccepted = !parseProxy(nested(groups, one("online_players", 1)), REGISTRY).hasErrors();
         check(playerAccepted == (groups <= player), "the player parser accepts " + groups + " nested groups exactly up to the registry limit " + player);
         check(proxyAccepted == (groups <= proxy), "the proxy parser accepts " + groups + " nested groups exactly up to the registry limit " + proxy);

         // The editor counts nested groups exactly like the parser, so the two accept the same trees.
         List<ConditionTree> tree = ConditionTree.fromList(nested(groups, one("server", "lobby")), REGISTRY, Scope.PLAYER);
         check(ConditionTree.groupDepth(tree) == groups, "the editor counts " + groups + " nested groups as " + groups);
         check((ConditionTree.groupDepth(tree) <= player) == playerAccepted, "the editor and the parser agree on " + groups + " nested groups");
      }

      // The limit is registry data, not a constant in the parser.
      // The built-in server leaf carries its runtime check, so only the depth limit differs from the default set.
      ConditionRegistry shallow = ConditionRegistry.builder().groups(List.of("all", "any", "not")).maxDepth(Scope.PLAYER, 2)
         .add(ConditionRegistry.builtIn().find(Scope.PLAYER, "server")).build();
      check(!parsePlayer(nested(2, one("server", "a")), shallow).hasErrors() && parsePlayer(nested(3, one("server", "a")), shallow).hasErrors(),
         "a registry with a lower limit makes the parser stricter");
   }

   private static void trees() {
      Object raw = list(
         one("server", list("lobby", "hub")),
         one("first_join", "true"),
         one("any", list(one("permission", "vc.vip"), one("not", list(one("username", "^Bot"))))),
         one("all", list(one("auth_method", "premium"))));
      List<ConditionTree> player = ConditionTree.fromList(raw, REGISTRY, Scope.PLAYER);
      check(player != null && player.size() == 4, "a nested all/any/not tree is read");
      check(ConditionTree.toList(player).equals(raw), "writing it back reproduces the same YAML shape (list vs scalar, string vs boolean kept)");
      Object words = list(one("one", list(one("server", "lobby"), one("not", list(one("xor", list(one("server", "hub"), one("server", "arena"))))))));
      List<ConditionTree> both = ConditionTree.fromList(words, REGISTRY, Scope.PLAYER);
      check(both != null && ConditionTree.toList(both).equals(words) && ConditionTree.groupDepth(both) == 3 && words.equals(ConditionTree.toList(ConditionTree.fromList(words))),
         "XOR keeps the word it has in the file, 'xor' or 'one', with the registry and without");

      Object proxyRaw = list(one("online_players", 5), one("not", list(one("online_players", one("min", 1)))));
      List<ConditionTree> proxyTree = ConditionTree.fromList(proxyRaw, REGISTRY, Scope.PROXY);
      check(proxyTree != null && ConditionTree.toList(proxyTree).equals(proxyRaw), "an exact count and a min/max map both round-trip");

      check(ConditionTree.fromList(list(one("bogus", 1)), REGISTRY, Scope.PLAYER) == null, "an unknown condition makes the tree unsupported");
      check(ConditionTree.fromList(list(one("any", list(one("bogus", 1)))), REGISTRY, Scope.PLAYER) == null, "an unknown condition nested in a group does too");
      check(ConditionTree.fromList(list(one("online_players", 1)), REGISTRY, Scope.PLAYER) == null, "a proxy condition is not a player condition");
      check(ConditionTree.fromList(list(one("server", "lobby")), REGISTRY, Scope.PROXY) == null, "a player condition is not a proxy condition");
      check(ConditionTree.fromList(list(Map.of("a", 1, "b", 2)), REGISTRY, Scope.PLAYER) == null, "a node with two keys is unsupported");
      check(ConditionTree.fromList("not a list", REGISTRY, Scope.PLAYER) == null, "a non-list value is unsupported");
      check(ConditionTree.fromList(list(one("bogus", 1))) != null, "the lenient reader used by the previews still reads it");
   }

   private static void gateA() {
      check(message(() -> RegistrySet.builtIns().condition(new ConditionRegistry.Leaf("server", Scope.PLAYER, ValueKind.TEXT, "", "", List.of())).build()).contains("duplicate player condition 'server'"),
         "a duplicate leaf in a scope fails the build");
      check(message(() -> RegistrySet.builtIns().condition(new ConditionRegistry.Leaf("all", Scope.PROXY, ValueKind.TEXT, "", "", List.of())).build()).contains("collides with a group operator"),
         "a leaf named like a group operator fails the build");
      for (String word : List.of("xor", "one")) {
         check(message(() -> RegistrySet.builtIns().condition(new ConditionRegistry.Leaf(word, Scope.PLAYER, ValueKind.TEXT, "", "", List.of())).build()).contains("collides with a group operator"),
            "so does one named '" + word + "'");
      }
      ConditionRegistry extended = RegistrySet.builtIns().condition(new ConditionRegistry.Leaf("pong", Scope.PLAYER, ValueKind.TEXT, "", "", List.of())).build().conditions();
      check(extended.find(Scope.PLAYER, "pong") != null && REGISTRY.find(Scope.PLAYER, "pong") == null && ConditionRegistry.builtIn().find(Scope.PLAYER, "pong") == null,
         "a synthetic leaf is visible only in the set that registered it");
      check(Arrays.stream(ConditionRegistry.class.getMethods()).noneMatch(m -> List.of("register", "unregister", "reset").contains(m.getName())), "no register, unregister or reset");
      boolean immutable;
      try {
         REGISTRY.leafIds(Scope.PLAYER).add("x");
         immutable = false;
      } catch (UnsupportedOperationException e) {
         immutable = true;
      }

      check(immutable, "the leaf id list cannot be modified");
   }
}
