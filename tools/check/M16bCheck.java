import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import org.slf4j.Logger;

/** M16b: integrations settings, error limit, rate-limited logging, call timeout, delivery gate and {@code check()}. */
public final class M16bCheck {
   private static int checks;
   private static final List<String> logged = new ArrayList<>();

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   public static void main(String[] args) throws Exception {
      settings();
      isolation();
      System.out.println("M16bCheck: " + checks + " checks passed");
   }

   // ------------------------------------------------------------ configuration

   private static IntegrationSettings parse(String yaml, Problems problems) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return IntegrationSettings.parse(document, problems, IntegrationManager.CONFIGURABLE_IDS);
   }

   private static void settings() throws Exception {
      Problems none = new Problems();
      IntegrationSettings d = parse("language:\n  default: en\n", none);
      check(d.equals(IntegrationSettings.DEFAULTS) && none.size() == 0, "no integrations: section keeps today's behaviour");
      check(d.callTimeoutMillis() == 1000 && d.failureThreshold() == 20 && d.off().isEmpty(), "defaults are auto, 1s and 20");

      Problems ok = new Problems();
      IntegrationSettings s = parse("integrations:\n  veloauth: off\n  call-timeout: 2s\n  failure-threshold: 5\n", ok);
      check(s.isOff("veloauth") && s.callTimeoutMillis() == 2000 && s.failureThreshold() == 5 && ok.size() == 0, "off (a bare YAML off is false), 2s and 5 are read");
      check(parse("integrations:\n  veloauth: auto\n", new Problems()).off().isEmpty(), "auto keeps it on");
      check(parse("integrations:\n  veloauth: \"off\"\n", new Problems()).isOff("veloauth"), "a quoted \"off\" works too");
      check(parse("integrations:\n  failure-threshold: 0\n", new Problems()).failureThreshold() == 0, "0 means never switch off");

      Problems bad = new Problems();
      IntegrationSettings b = parse("integrations:\n  veloauth: maybe\n  call-timeout: 50ms\n  failure-threshold: 5000\n  nonsense: 1\n  proxy: off\n", bad);
      check(b.equals(IntegrationSettings.DEFAULTS), "wrong values fall back to the defaults, never switching anything off " + b);
      check(bad.warnings() == 5 && bad.errors() == 0, "each wrong value is a warning, not an error " + bad.entries());
      check(bad.entries().stream().anyMatch(e -> e.toString().contains("nonsense")) && bad.entries().stream().anyMatch(e -> e.toString().contains("always on")), "unknown id and proxy are named");

      Problems notSection = new Problems();
      check(parse("integrations: 3\n", notSection).equals(IntegrationSettings.DEFAULTS) && notSection.warnings() == 1, "a non-section value warns and uses the defaults");
   }

   // ------------------------------------------------------------ isolation

   private static final class Fake implements Integration {
      final String id;
      Discovery found = Discovery.active("1");
      Discovery probe = null;
      BiConsumer<String, Throwable> sink;
      Services services;

      Fake(String id) {
         this.id = id;
      }

      public String id() { return this.id; }
      public String displayName() { return this.id.toUpperCase(); }
      public Kind kind() { return Kind.PLUGIN; }
      public Discovery discover(Context context) { return this.found; }
      public Discovery probe(Context context) { return this.probe == null ? this.found : this.probe; }

      public void start(Context context, Services services, BiConsumer<String, Throwable> errors) {
         this.sink = errors;
         this.services = services;
      }
   }

   private static void isolation() throws Exception {
      Logger logger = (Logger)Proxy.newProxyInstance(M16bCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, (p, m, a) -> {
         if (m.getName().equals("warn") && a != null && a.length > 0 && a[0] instanceof String s) {
            logged.add(s);
         }
         return m.getReturnType() == boolean.class ? Boolean.FALSE : null;
      });
      AtomicLong now = new AtomicLong(1_000_000L);
      AtomicReference<IntegrationSettings> config = new AtomicReference<>(new IntegrationSettings(Set.of(), 150, 5));
      Fake plugin = new Fake("alpha");
      Fake other = new Fake("beta");
      Integration.Context context = new Integration.Context(new Object(), null, logger);
      IntegrationManager manager = new IntegrationManager(context, List.of(plugin, other), config::get, now::get);
      manager.discover();
      List<String> delivered = new ArrayList<>();
      manager.start(new Integration.Services((player, method, server) -> delivered.add(method)));

      // the gate: delivery works, a throwing listener is counted, not thrown
      plugin.services.authenticated().authenticated(null, "login", null);
      check(delivered.equals(List.of("login")), "an ACTIVE integration delivers");
      Fake gamma = new Fake("gamma");
      IntegrationManager throwing = new IntegrationManager(context, List.of(gamma), config::get, now::get);
      throwing.discover();
      throwing.start(new Integration.Services((player, method, server) -> {
         throw new IllegalStateException("listener broke");
      }));
      gamma.services.authenticated().authenticated(null, "login", null);
      check(throwing.report("gamma").orElseThrow().errors() == 1 && throwing.isActive("gamma"), "a throwing listener becomes one counted error and nothing is thrown");

      // rate-limited logging: one line per minute
      logged.clear();
      for (int i = 0; i < 3; i++) {
         plugin.sink.accept("problem " + i, new RuntimeException("x"));
         now.addAndGet(1000);
      }
      check(logged.equals(List.of("problem 0")) && manager.report("alpha").orElseThrow().errors() == 3, "three errors inside a minute: counted three, logged once " + logged);
      now.addAndGet(60_000);
      plugin.sink.accept("later", new RuntimeException("x"));
      check(logged.contains("later"), "a minute later it logs again");

      // the error limit (5 within a minute; 4 are already in the window)
      now.addAndGet(100_000);
      check(manager.isActive("alpha"), "old errors fall out of the window");
      for (int i = 0; i < 4; i++) {
         plugin.sink.accept("burst " + i, new RuntimeException("x"));
      }
      check(manager.isActive("alpha"), "4 errors in a minute with a limit of 5 keep it ACTIVE");
      plugin.sink.accept("burst 5", new RuntimeException("x"));
      IntegrationState state = manager.report("alpha").orElseThrow().state();
      check(state == IntegrationState.FAILED && manager.report("alpha").orElseThrow().reason().contains("5 errors"), "the 5th error in a minute switches it to FAILED with a reason");
      check(logged.stream().anyMatch(m -> m.contains("integrations check")), "and tells the admin how to turn it on again");
      check(manager.isActive("beta"), "another integration is untouched");

      delivered.clear();
      plugin.services.authenticated().authenticated(null, "register", null);
      check(delivered.isEmpty(), "a FAILED integration's events are dropped at the gate");

      // check(): re-arms a tripped integration, and reports nothing changed
      IntegrationManager.CheckResult result = manager.check();
      check(result.rearmed().equals(List.of("alpha")) && manager.isActive("alpha"), "check() re-arms the integration the limit switched off");
      check(result.changes().isEmpty() && !result.restartNeeded(), "no change since start-up, no restart needed");
      plugin.services.authenticated().authenticated(null, "register", null);
      check(delivered.equals(List.of("register")), "events flow again after the re-arm");

      // check(): detection changes and config changes need a restart
      other.probe = Integration.Discovery.absent("gone");
      config.set(new IntegrationSettings(Set.of("alpha"), 150, 5));
      result = manager.check();
      check(result.changes().size() == 1 && result.changes().get(0).id().equals("beta") && result.changes().get(0).to() == IntegrationState.ABSENT, "check() reports an integration that now looks different");
      check(result.modeChanges().equals(List.of("alpha")) && result.restartNeeded(), "and a changed mode, both needing a restart");
      check(manager.isActive("beta") && manager.isActive("alpha"), "but nothing is rebound or unbound until restart");

      // threshold 0 never trips
      config.set(new IntegrationSettings(Set.of(), 150, 0));
      for (int i = 0; i < 50; i++) {
         other.sink.accept("flood", new RuntimeException("x"));
      }
      check(manager.isActive("beta"), "failure-threshold 0 never switches an integration off");

      // call(): result, exception, timeout, fallback when not active. What has to answer gets time for it, also on a busy computer
      config.set(new IntegrationSettings(Set.of(), 10_000, 0));
      check("ok".equals(manager.call("beta", () -> "ok", "fallback")), "call() returns the read's value");
      check("fallback".equals(manager.call("beta", () -> {
         throw new IllegalStateException("nope");
      }, "fallback")), "a throwing read returns the fallback");
      config.set(new IntegrationSettings(Set.of(), 150, 0));
      long before = manager.report("beta").orElseThrow().errors();
      long started = System.nanoTime();
      Object slow = manager.call("beta", () -> {
         Thread.sleep(5000);
         return "late";
      }, "fallback");
      long millis = (System.nanoTime() - started) / 1_000_000;
      check("fallback".equals(slow) && millis < 4000, "a read slower than call-timeout is abandoned (" + millis + " ms)");
      check(manager.report("beta").orElseThrow().errors() == before + 1, "and counted as an error");
      check("fallback".equals(manager.call("nope", () -> "x", "fallback")), "an unknown integration returns the fallback");
      manager.stop();
   }
}
