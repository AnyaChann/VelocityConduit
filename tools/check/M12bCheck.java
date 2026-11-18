import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M12b checks: the chat backup browser on top of the M12a shared backup service. These drive the real Brigadier
 * command tree built by {@link EditorCommand} through fake sources (as M8hCheck does) and assert the rendered output,
 * the opaque-ID controls, the token-bound review/confirm/cancel flow, permissions, pagination and the shared restore
 * path. The service-level safety matrix is covered by M12aCheck; this suite proves the chat adapter wires to it with
 * no separate validator, writer or path handling.
 *
 * <p>These are pure-logic checks. No real Velocity proxy or browser is involved; that validation is M12d/QA scope.
 */
public class M12bCheck {
   private static final UUID CONSOLE = new UUID(0L, 0L);
   private static final String ROOT = "/velocityconduit editor";
   private static final Pattern OPAQUE_ID = Pattern.compile("[0-9a-f]{32}");

   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("backups groups: commands/triggers, pagination, console syntax", M12bCheck::groups);
      section("snapshots: newest first, pagination, opaque IDs, inspect", M12bCheck::snapshots);
      section("inspect shows metadata, diff and validation without writing", M12bCheck::inspect);
      section("restore needs a token-bound review then confirm", M12bCheck::restoreFlow);
      section("cancel discards the pending restore", M12bCheck::cancel);
      section("a stale target refuses the restore and preserves the file", M12bCheck::stale);
      section("a deleted target is recreated", M12bCheck::recreate);
      section("reload rejection rolls back through the shared writer", M12bCheck::rollback);
      section("permissions gate browsing and restore", M12bCheck::permissions);
      section("unknown IDs report an actionable error", M12bCheck::unknown);
      section("triggers are backed up and restored the same way", M12bCheck::triggers);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- harness ----------------------------------------------------------------------------------------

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

   private static class FakeSource implements CommandSource {
      private final Set<String> permissions;
      private final List<Component> messages = new ArrayList<>();

      FakeSource(String... permissions) {
         this.permissions = Set.of(permissions);
      }

      static FakeSource admin() {
         return new FakeSource(
            "velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED
         );
      }

      static FakeSource browseOnly() {
         return new FakeSource("velocityconduit.admin", EditorPermission.BROWSE);
      }

      static FakeSource none() {
         return new FakeSource("velocityconduit.admin");
      }

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.fromBoolean(this.permissions.contains(permission));
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      void clear() {
         this.messages.clear();
      }

      String plain() {
         StringBuilder text = new StringBuilder();
         for (Component message : this.messages) {
            text.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         }

         return text.toString();
      }
   }

   private static final class FakeConsoleSource extends FakeSource implements ConsoleCommandSource {
      FakeConsoleSource(String... permissions) {
         super(permissions);
      }

      static FakeConsoleSource admin() {
         return new FakeConsoleSource(
            "velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED
         );
      }
   }

   private static final class Env {
      final Path dir;
      final AtomicBoolean acceptReload;
      final EditorService service;
      final EditorBrowser browser;
      final CommandDispatcher<CommandSource> dispatcher;

      Env(Path dir, AtomicBoolean acceptReload, EditorService service, EditorBrowser browser, CommandDispatcher<CommandSource> dispatcher) {
         this.dir = dir;
         this.acceptReload = acceptReload;
         this.service = service;
         this.browser = browser;
         this.dispatcher = dispatcher;
      }

      Path backupDir(DraftTarget.Kind kind) {
         return this.dir.resolve(kind.directory()).resolve(".editor-backups");
      }
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m12b-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      AtomicBoolean accept = new AtomicBoolean(true);
      EditorService service = new EditorService(
         dir,
         () -> {
            try {
               return context(dir);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         },
         () -> new com.bachcter.velocityconduit.LoadReport(accept.get(), 0, 0, 0, 0, 0, new com.bachcter.velocityconduit.util.Problems())
      );
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      EditorBrowser browser = new EditorBrowser(service, catalog);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<CommandSource>();
      LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin"))
         .then(new EditorCommand(browser, null).build());
      dispatcher.register(root);
      return new Env(dir, accept, service, browser, dispatcher);
   }

   private static int run(Env env, FakeSource source, String command) {
      try {
         return env.dispatcher.execute(command, source);
      } catch (Exception e) {
         return -1;
      }
   }

   // ---- fixtures ---------------------------------------------------------------------------------------

   private static final String V1 = "demo:\n  type: broadcast\n  command: demo\n  message: \"one # keep me\"\n  enabled: true\n";
   private static final String V2 = "demo:\n  type: broadcast\n  command: demo\n  message: \"two\"\n  enabled: true\n";
   private static final String V3 = "demo:\n  type: broadcast\n  command: demo\n  message: \"three\"\n  enabled: true\n";

   private static final String TW1 = "welcome:\n  on: join\n  actions:\n    - type: message\n      message: \"old welcome\"\n";
   private static final String TW2 = "welcome:\n  on: join\n  actions:\n    - type: message\n      message: \"new welcome\"\n";

   private static void write(Path file, String text) throws Exception {
      Files.createDirectories(file.getParent());
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static String read(Path file) throws Exception {
      return Files.readString(file, StandardCharsets.UTF_8);
   }

   private static String stamp(int index) {
      return String.format("20260101T0000%05d", index);
   }

   /** Writes a retained snapshot exactly as the writer names them. No writer is involved, so timestamps are explicit. */
   private static void snapshot(Env env, DraftTarget.Kind kind, String file, int index, String content) throws Exception {
      write(env.backupDir(kind).resolve(file + "." + stamp(index) + ".bak"), content);
   }

   private static String targetPath(Env env, DraftTarget.Kind kind, String file) {
      return kind.directory() + "/" + file;
   }

   private static String idOf(Env env, DraftTarget.Kind kind, String file, String contentMarker) {
      for (var backup : env.service.backups().backups(admin(), kind, file, 1, 100).items()) {
         try {
            if (read(env.backupDir(kind).resolve(backup.snapshotName())).contains(contentMarker)) {
               return backup.id();
            }
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }

      throw new IllegalStateException("no snapshot of " + file + " containing " + contentMarker);
   }

   private static EditorActor admin() {
      return new EditorActor() {
         @Override
         public UUID id() {
            return CONSOLE;
         }

         @Override
         public boolean hasPermission(String node) {
            return true;
         }
      };
   }

   // ---- extracted control values -----------------------------------------------------------------------

   private static List<String> clickCommands(FakeSource source, ClickEvent.Action action) {
      List<String> values = new ArrayList<>();
      for (Component message : source.messages) {
         collect(message, action, values);
      }

      return values;
   }

   private static void collect(Component component, ClickEvent.Action action, List<String> values) {
      ClickEvent click = component.clickEvent();
      if (click != null && click.action() == action) {
         values.add(click.value());
      }

      for (Component child : component.children()) {
         collect(child, action, values);
      }
   }

   /** The last rendered restore token (chat click or console text), without the command prefix. */
   private static String lastToken(FakeSource source) {
      String fromClick = clickCommands(source, ClickEvent.Action.RUN_COMMAND).stream()
         .filter(value -> value.startsWith(ROOT + " backups confirm "))
         .map(value -> value.substring(value.lastIndexOf(' ') + 1))
         .reduce((first, second) -> second)
         .orElse(null);
      if (fromClick != null) {
         return fromClick;
      }

      Matcher matcher = Pattern.compile(Pattern.quote(ROOT) + " backups confirm (\\S+)").matcher(source.plain());
      String token = null;
      while (matcher.find()) {
         token = matcher.group(1);
      }

      return token;
   }

   private static String renderedBackupId(FakeSource source) {
      Matcher matcher = Pattern.compile(Pattern.quote(ROOT) + " backups (?:show|restore) (\\S+)").matcher(source.plain());
      if (matcher.find()) {
         return matcher.group(1);
      }

      return clickCommands(source, ClickEvent.Action.RUN_COMMAND).stream()
         .filter(value -> value.startsWith(ROOT + " backups show ") || value.startsWith(ROOT + " backups restore "))
         .map(value -> value.substring(value.lastIndexOf(' ') + 1))
         .findFirst()
         .orElse(null);
   }

   // ---- 1. groups --------------------------------------------------------------------------------------

   private static void groups() throws Exception {
      Env env = env();
      // demo.yml with two snapshots; a paginated set of bulk groups; one trigger group.
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 200, V1);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 201, V2);
      for (int i = 1; i <= 9; i++) {
         String name = "bulk" + i + ".yml";
         write(env.dir.resolve("commands/" + name), "bulk" + i + ":\n  type: broadcast\n  command: bulk" + i + "\n  enabled: true\n");
         snapshot(env, DraftTarget.Kind.COMMAND, name, 10 + i, "bulk" + i + ":\n  type: broadcast\n  command: bulk" + i + "\n  enabled: true\n");
      }

      write(env.dir.resolve("triggers/welcome.yml"), TW2);
      snapshot(env, DraftTarget.Kind.TRIGGER, "welcome.yml", 5, TW1);

      FakeSource source = FakeSource.admin();
      check(run(env, source, "velocityconduit editor backups") >= 0, "the backups root renders");
      check(source.plain().contains("[Commands] [Triggers] [Menu]") && !source.plain().contains("snapshots <command|trigger>"),
         "a player gets buttons for the commands and triggers backups, not a syntax list");
      check(source.plain().contains("Opaque backup IDs only"), "the root states that only opaque IDs are typed");
      FakeConsoleSource rootConsole = FakeConsoleSource.admin();
      run(env, rootConsole, "velocityconduit editor backups");
      check(rootConsole.plain().contains("backups commands [page]") && rootConsole.plain().contains("backups snapshots <command|trigger> <file> [page]"),
         "the console usage names the commands/triggers/snapshots routes");

      source.clear();
      check(run(env, source, "velocityconduit editor backups commands") >= 0, "listing command backups executes");
      String listing = source.plain();
      check(listing.contains("Backups: Commands files (1-8 of 10)"), "command groups are paginated with a count");
      check(listing.contains("demo.yml 2 backup(s)"), "a group reports its snapshot count on one line");
      FakeConsoleSource groupConsole = FakeConsoleSource.admin();
      run(env, groupConsole, "velocityconduit editor backups commands");
      check(groupConsole.plain().contains("current file present"), "a group reports the current-target status (console)");
      check(listing.contains("[Snapshots]"), "a group offers a Snapshots control");
      boolean snapshotsControl = clickCommands(source, ClickEvent.Action.RUN_COMMAND).stream()
         .anyMatch(value -> value.equals(ROOT + " backups snapshots command demo.yml") && !value.contains(".editor-backups"));
      check(snapshotsControl, "the Snapshots control carries the file, not a backup path");

      source.clear();
      check(run(env, source, "velocityconduit editor backups commands 2") >= 0, "the second group page executes");
      check(source.plain().contains("(9-10 of 10)"), "the second page is bounded correctly");
      check(source.plain().contains("[< Prev]"), "the second page offers a Prev control");

      source.clear();
      check(run(env, source, "velocityconduit editor backups triggers") >= 0, "trigger backups list separately");
      check(source.plain().contains("Backups: Triggers files") && source.plain().contains("welcome.yml"), "the trigger group is listed under triggers");
      check(!source.plain().contains("demo.yml"), "command backups do not leak into the trigger list");

      // Console: executable command text, never a click-only label.
      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor backups commands");
      check(clickCommands(console, ClickEvent.Action.RUN_COMMAND).isEmpty() && clickCommands(console, ClickEvent.Action.SUGGEST_COMMAND).isEmpty(),
         "console controls do not rely on click events");
      check(console.plain().contains("velocityconduit editor backups snapshots command demo.yml"),
         "the console prints the executable snapshots command");
   }

   // ---- 2. snapshots -----------------------------------------------------------------------------------

   private static void snapshots() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      for (int i = 1; i <= 10; i++) {
         snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 100 + i, "demo:\n  type: broadcast\n  command: demo\n  message: \"v" + i + "\"\n  enabled: true\n");
      }

      FakeSource source = FakeSource.admin();
      check(run(env, source, "velocityconduit editor backups snapshots command demo.yml") >= 0, "snapshot listing executes");
      String listing = source.plain();
      check(listing.contains("Backups of demo.yml (1-8 of 10)"), "snapshots are paginated");
      FakeConsoleSource consoleList = FakeConsoleSource.admin();
      run(env, consoleList, "velocityconduit editor backups snapshots command demo.yml");
      String full = consoleList.plain();
      check(full.indexOf("2026-01-01 00:00:00.110") < full.indexOf("2026-01-01 00:00:00.109"),
         "snapshots are newest first");
      check(full.contains("overwrite current file"), "an existing target is shown as overwrite");
      check(listing.contains("2026-01-01 00:00:00 [Inspect] [Restore]") && !listing.contains("overwrite current file"), "a player row is the time with Inspect and Restore; the details are in the hover");
      check(listing.contains("[Back]") && clickCommands(source, ClickEvent.Action.RUN_COMMAND).contains(ROOT + " backups commands"), "the snapshot list has a Back button to the files");
      check(listing.contains("[Inspect]") && listing.contains("[Restore]"), "each restorable snapshot offers Inspect and Restore");

      String id = renderedBackupId(source);
      check(id != null && OPAQUE_ID.matcher(id).matches(), "the rendered ID is an opaque 32-hex server value");
      check(id != null && !id.contains("/") && !id.contains(".") && !id.toLowerCase().contains("bak"),
         "the rendered ID contains no path or backup filename");

      source.clear();
      check(run(env, source, "velocityconduit editor backups snapshots command demo.yml 2") >= 0, "the second snapshot page executes");
      check(source.plain().contains("(9-10 of 10)"), "the second snapshot page is bounded");

      // Browsing must never mutate the target.
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "browsing snapshots did not touch the target");

      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor backups snapshots command demo.yml");
      check(console.plain().contains("velocityconduit editor backups show ") && console.plain().contains("velocityconduit editor backups restore "),
         "the console prints executable inspect and restore commands");
   }

   // ---- 3. inspect -------------------------------------------------------------------------------------

   private static void inspect() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource source = FakeSource.admin();
      check(run(env, source, "velocityconduit editor backups show " + id) >= 0, "inspecting a snapshot executes");
      String out = source.plain();
      check(out.contains("target: commands/demo.yml"), "inspect names the resolved target");
      check(out.contains("timestamp: 2026-01-01 00:00:00.001"), "inspect shows the snapshot timestamp");
      check(out.contains("overwrite the current file"), "inspect distinguishes an overwrite");
      check(out.contains("validation: the snapshot parses in the current configuration"), "inspect reports validation");
      check(out.contains("Diff (current -> snapshot"), "inspect shows a bounded diff summary");
      check(out.contains("+ ") && out.contains("- "), "the diff includes added and removed lines");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "inspect never writes the target");

      source.clear();
      check(run(env, source, "velocityconduit editor backups restore " + id) >= 0, "the inspect Restore control route executes");
      check(source.plain().contains("Restore commands/demo.yml"), "starting a restore names the target");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "starting a restore writes nothing yet");
   }

   // ---- 4. restore flow --------------------------------------------------------------------------------

   private static void restoreFlow() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor backups restore " + id);
      check(source.plain().contains("[Review]"), "the first step offers a Review control");
      String review = lastToken(source);
      check(review != null, "the Review control is bound to a one-time token");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "the review step writes nothing");

      source.clear();
      check(run(env, source, "velocityconduit editor backups confirm " + review) >= 0, "submitting the review token executes");
      String confirm = lastToken(source);
      check(source.plain().contains("Confirm restore of commands/demo.yml"), "reviewing re-shows the destructive summary");
      check(confirm != null && !confirm.equals(review), "confirmation issues a new token");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "reviewing still writes nothing");

      // Replaying the spent review token is refused.
      source.clear();
      run(env, source, "velocityconduit editor backups confirm " + review);
      check(source.plain().toLowerCase().contains("stale") || source.plain().toLowerCase().contains("replayed"),
         "a replayed review token is refused");

      source.clear();
      check(run(env, source, "velocityconduit editor backups confirm " + confirm) >= 0, "submitting the confirm token executes");
      check(source.plain().contains("Restored commands/demo.yml"), "the confirmation restores the target");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V1), "the restored file is byte-for-byte the snapshot");
      check(source.plain().contains("safety backup of the previous file"), "the result reports the pre-restore safety backup");
   }

   // ---- 5. cancel --------------------------------------------------------------------------------------

   private static void cancel() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor backups restore " + id);
      String token = lastToken(source);
      check(token != null, "a pending restore has a cancel token");

      source.clear();
      check(run(env, source, "velocityconduit editor backups cancel " + token) >= 0, "cancel executes");
      check(source.plain().contains("Restore cancelled; nothing was changed"), "cancel reports that nothing changed");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "cancel leaves the target untouched");

      source.clear();
      run(env, source, "velocityconduit editor backups cancel " + token);
      check(source.plain().contains("no pending restore"), "cancelling a spent token is reported");
   }

   // ---- 6. stale target --------------------------------------------------------------------------------

   private static void stale() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor backups restore " + id);
      String review = lastToken(source);
      run(env, source, "velocityconduit editor backups confirm " + review);
      String confirm = lastToken(source);
      check(confirm != null, "a confirmation token was issued");

      // A concurrent edit after the review must fail the restore, not overwrite it.
      String concurrent = "demo:\n  type: broadcast\n  command: demo\n  message: \"concurrent\"\n  enabled: true\n";
      write(env.dir.resolve("commands/demo.yml"), concurrent);

      source.clear();
      run(env, source, "velocityconduit editor backups confirm " + confirm);
      check(source.plain().contains("Restore refused"), "a stale target refuses the restore");
      check(source.plain().toLowerCase().contains("stale") || source.plain().toLowerCase().contains("changed"),
         "the refusal explains the stale target");
      check(read(env.dir.resolve("commands/demo.yml")).equals(concurrent), "the concurrent edit is preserved");
   }

   // ---- 7. recreate ------------------------------------------------------------------------------------

   private static void recreate() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      Files.delete(env.dir.resolve("commands/demo.yml"));

      FakeSource source = FakeSource.admin();
      source.clear();
      run(env, source, "velocityconduit editor backups commands");
      check(source.plain().contains("current file deleted"), "a deleted target is shown as such");

      run(env, source, "velocityconduit editor backups restore " + id);
      String review = lastToken(source);
      check(source.plain().contains("recreates the deleted file"), "the review says the file is recreated");
      run(env, source, "velocityconduit editor backups confirm " + review);
      String confirm = lastToken(source);
      check(confirm != null, "recreate confirmation token issued");
      source.clear();
      run(env, source, "velocityconduit editor backups confirm " + confirm);
      check(source.plain().contains("Recreated commands/demo.yml"), "the result reports a recreation");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V1), "the deleted target is recreated from the snapshot");
   }

   // ---- 8. rollback ------------------------------------------------------------------------------------

   private static void rollback() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor backups restore " + id);
      String review = lastToken(source);
      run(env, source, "velocityconduit editor backups confirm " + review);
      String confirm = lastToken(source);

      env.acceptReload.set(false);
      source.clear();
      run(env, source, "velocityconduit editor backups confirm " + confirm);
      check(source.plain().contains("Restore refused"), "a rejected reload reports a refusal");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "a rejected reload rolls the target back byte-for-byte");
   }

   // ---- 9. permissions ---------------------------------------------------------------------------------

   private static void permissions() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);
      String id = idOf(env, DraftTarget.Kind.COMMAND, "demo.yml", "keep me");

      FakeSource noPerm = FakeSource.none();
      check(run(env, noPerm, "velocityconduit editor backups commands") < 0, "the editor command is not entered without the browse permission");
      check(noPerm.plain().isBlank(), "a source without the browse permission receives no backup output");

      FakeSource browse = FakeSource.browseOnly();
      check(run(env, browse, "velocityconduit editor backups commands") >= 0, "a browse-only admin can list backups");
      check(browse.plain().contains("demo.yml"), "the browse-only admin sees the group");

      browse.clear();
      run(env, browse, "velocityconduit editor backups restore " + id);
      check(browse.plain().contains("do not have permission to restore backups"), "a browse-only admin cannot start a restore");
      check(read(env.dir.resolve("commands/demo.yml")).equals(V3), "the refused restore wrote nothing");
   }

   // ---- 10. unknown IDs --------------------------------------------------------------------------------

   private static void unknown() throws Exception {
      Env env = env();
      write(env.dir.resolve("commands/demo.yml"), V3);
      snapshot(env, DraftTarget.Kind.COMMAND, "demo.yml", 1, V1);

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor backups show 00000000000000000000000000000000");
      check(source.plain().contains("no backup matches that ID"), "inspecting an unknown ID is reported");

      source.clear();
      run(env, source, "velocityconduit editor backups restore 00000000000000000000000000000000");
      check(source.plain().contains("no longer exists") || source.plain().contains("refresh the backup list"),
         "restoring an unknown ID is refused with a refresh hint");
   }

   // ---- 11. triggers -----------------------------------------------------------------------------------

   private static void triggers() throws Exception {
      Env env = env();
      write(env.dir.resolve("triggers/welcome.yml"), TW2);
      snapshot(env, DraftTarget.Kind.TRIGGER, "welcome.yml", 1, TW1);
      String id = idOf(env, DraftTarget.Kind.TRIGGER, "welcome.yml", "old welcome");

      FakeSource source = FakeSource.admin();
      check(run(env, source, "velocityconduit editor backups triggers") >= 0, "trigger backup groups list");
      check(source.plain().contains("welcome.yml"), "the trigger group is present");

      run(env, source, "velocityconduit editor backups snapshots trigger welcome.yml");
      check(source.plain().contains("[Restore]"), "a trigger snapshot offers Restore");

      run(env, source, "velocityconduit editor backups restore " + id);
      String review = lastToken(source);
      run(env, source, "velocityconduit editor backups confirm " + review);
      String confirm = lastToken(source);
      source.clear();
      run(env, source, "velocityconduit editor backups confirm " + confirm);
      check(source.plain().contains("Restored triggers/welcome.yml"), "a trigger restore reports the trigger path");
      check(read(env.dir.resolve("triggers/welcome.yml")).equals(TW1), "the trigger is restored byte-for-byte");
   }

   // ---- shared context helpers -------------------------------------------------------------------------

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      boolean commands = rel.startsWith("commands");
      Section definitions = document.contains(commands ? "commands" : "triggers")
         ? document.getSection(commands ? "commands" : "triggers")
         : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      Path directory = dir.resolve(kind);
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> files = listing
            .filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList();
         for (Path file : files) {
            result.add(source(dir, file));
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }
}
