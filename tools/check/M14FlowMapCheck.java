import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.FlowMap;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * M14: the Chat editor's simple flow map is read from stored YAML only. It lists the stages of a trigger or command,
 * the triggers that start a trigger and the triggers it starts (then + run_trigger), and says why a link would not
 * carry a run. It must never throw on odd YAML.
 */
public class M14FlowMapCheck {
   private static int passed;
   private static int failed;

   private static final String TRIGGERS = """
      welcome:
        on: [join, first_join]
        enabled: true
        cooldown: 5m
        conditions:
          - permission: vc.vip
        then: [bye, ghost, quiet]
        actions:
          - type: message
            message: hi there
          - delay: 2s
          - type: run_trigger
            trigger: rules
      rules:
        on: chain
        enabled: true
        actions:
          - type: message
            message: read the rules
      bye:
        on: disconnect
        enabled: true
        actions:
          - type: message
            message: bye
      quiet:
        on: chain
        enabled: false
        actions: []
      intro:
        on: chain
        enabled: true
        then: Welcome
        actions:
          - type: message
            message: intro
      """;

   private static final String COMMANDS = """
      greet:
        type: broadcast
        command: greet
        message: hi
        enabled: true
      tour:
        type: sequence
        command: tour
        actions:
          - type: message
            message: one
          - type: message
            message: two
      sh:
        type: console_command
        command: sh
        to-run:
          "1":
            command: say a
          "2":
            command: say b
      """;

   public static void main(String[] args) throws Exception {
      section("trigger stages: WHEN, IF, DO", M14FlowMapCheck::triggerStages);
      section("links: starts, started by, and why a link is blocked", M14FlowMapCheck::links);
      section("command stages", M14FlowMapCheck::commandStages);
      section("odd or missing YAML never throws", M14FlowMapCheck::oddYaml);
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

   private static FlowMap.Definitions definitions(String commands, String triggers) throws Exception {
      Map<String, Section> command = new LinkedHashMap<>();
      Map<String, Section> trigger = new LinkedHashMap<>();
      fill(command, commands);
      fill(trigger, triggers);
      return new FlowMap.Definitions() {
         @Override
         public List<String> names(DraftTarget.Kind kind) {
            return List.copyOf((kind == DraftTarget.Kind.COMMAND ? command : trigger).keySet());
         }

         @Override
         public Section section(DraftTarget.Kind kind, String name) {
            return (kind == DraftTarget.Kind.COMMAND ? command : trigger).get(name);
         }
      };
   }

   private static void fill(Map<String, Section> into, String text) throws Exception {
      YamlDocument document = DraftDocuments.load(text);
      for (String key : document.getRoutesAsStrings(false)) {
         if (document.isSection(key)) {
            into.put(key, document.getSection(key));
         }
      }
   }

   private static FlowMap.Stage stage(FlowMap.Flow flow, FlowMap.StageKind kind) {
      return flow.stages().stream().filter(stage -> stage.kind() == kind).findFirst().orElse(null);
   }

   private static FlowMap.Flow trigger(String name) throws Exception {
      return FlowMap.build(DraftTarget.Kind.TRIGGER, name, definitions(COMMANDS, TRIGGERS));
   }

   private static void triggerStages() throws Exception {
      FlowMap.Flow flow = trigger("welcome");
      check(flow.readable() && flow.enabled(), "a stored trigger is readable and shows its state");
      check(stage(flow, FlowMap.StageKind.WHEN).items().equals(List.of("join", "first_join")), "WHEN lists the events");
      FlowMap.Stage check = stage(flow, FlowMap.StageKind.CHECK);
      check(check.items().size() == 2 && check.items().get(0).contains("vc.vip") && check.items().get(1).equals("cooldown 5m"),
         "IF lists the conditions and the limits");
      FlowMap.Stage run = stage(flow, FlowMap.StageKind.RUN);
      check(run.items().size() == 3 && run.items().get(0).startsWith("1 message"), "DO numbers the actions");
      check(run.items().get(1).equals("2 delay 2s"), "a delay is not prefixed with its type twice");
      check(run.items().get(2).contains("run_trigger") && run.items().get(2).contains("rules"), "run_trigger names its target");
      check(stage(trigger("rules"), FlowMap.StageKind.CHECK).items().isEmpty(), "no conditions or limits means an empty IF (the renderer says 'always')");
   }

   private static void links() throws Exception {
      FlowMap.Flow flow = trigger("welcome");
      List<String> starts = flow.starts().stream().map(link -> link.name() + ":" + link.relation() + ":" + link.actionIndex() + ":" + link.block()).toList();
      check(starts.contains("bye:then:0:NOT_CHAIN"), "a then target that does not listen to chain is flagged");
      check(starts.contains("ghost:then:0:MISSING"), "a then target that does not exist is flagged");
      check(starts.contains("quiet:then:0:DISABLED"), "a then target that is disabled is flagged");
      check(starts.contains("rules:action:3:NONE"), "a run_trigger action links with its action number and no block");
      check(flow.startedBy().size() == 1 && flow.startedBy().get(0).name().equals("intro"), "'started by' finds a caller, matching names case-insensitively");
      check(trigger("intro").starts().get(0).block() == FlowMap.Block.NOT_CHAIN, "a link to a trigger that listens only to join is flagged, matching the name case-insensitively");
      check(trigger("rules").startedBy().size() == 1 && trigger("rules").startedBy().get(0).actionIndex() == 3, "the callee knows the calling action");
      check(trigger("bye").startedBy().size() == 1 && trigger("bye").startedBy().get(0).relation().equals("then"), "a then caller is recorded as then");
   }

   private static void commandStages() throws Exception {
      FlowMap.Flow greet = FlowMap.build(DraftTarget.Kind.COMMAND, "greet", definitions(COMMANDS, TRIGGERS));
      check(stage(greet, FlowMap.StageKind.PLAYER).items().equals(List.of("/greet")), "a command starts from what the player types");
      check(stage(greet, FlowMap.StageKind.RUN).items().equals(List.of("broadcast: hi")), "a single-action command shows its type and message");
      check(greet.starts().isEmpty() && greet.startedBy().isEmpty(), "a command has no chain links");
      FlowMap.Flow tour = FlowMap.build(DraftTarget.Kind.COMMAND, "tour", definitions(COMMANDS, TRIGGERS));
      check(stage(tour, FlowMap.StageKind.RUN).items().size() == 2, "a sequence lists its actions");
      FlowMap.Flow sh = FlowMap.build(DraftTarget.Kind.COMMAND, "sh", definitions(COMMANDS, TRIGGERS));
      check(stage(sh, FlowMap.StageKind.RUN).items().equals(List.of("1 say a", "2 say b")), "a console_command lists its steps");
   }

   private static void oddYaml() throws Exception {
      FlowMap.Flow missing = FlowMap.build(DraftTarget.Kind.TRIGGER, "nope", definitions(COMMANDS, TRIGGERS));
      check(!missing.readable(), "an unknown name is reported as unreadable, not an exception");

      String odd = """
         weird:
           on: 5
           actions: not-a-list
           conditions: 3
           then:
             a: b
         many:
           on: join
           actions:
             - type: message
               message: 1
             - type: message
               message: 2
             - type: message
               message: 3
             - type: message
               message: 4
             - type: message
               message: 5
             - type: message
               message: 6
             - type: message
               message: 7
             - type: message
               message: 8
         """;
      FlowMap.Flow weird = FlowMap.build(DraftTarget.Kind.TRIGGER, "weird", definitions(COMMANDS, odd));
      check(weird.readable(), "unexpected value shapes still produce a flow");
      FlowMap.Flow many = FlowMap.build(DraftTarget.Kind.TRIGGER, "many", definitions(COMMANDS, odd));
      FlowMap.Stage run = stage(many, FlowMap.StageKind.RUN);
      check(run.items().size() == FlowMap.MAX_ITEMS && run.more() == 8 - FlowMap.MAX_ITEMS, "a long action list is cut and counts what it left out");

      String loop = """
         a:
           on: chain
           then: b
         b:
           on: chain
           then: a
         """;
      FlowMap.Flow a = FlowMap.build(DraftTarget.Kind.TRIGGER, "a", definitions(COMMANDS, loop));
      check(a.starts().size() == 1 && a.startedBy().size() == 1, "a chain loop is shown as two one-step links, never walked");
   }
}
