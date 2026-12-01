import com.bachcter.velocityconduit.api.ConduitApi;
import com.bachcter.velocityconduit.api.Experimental;
import com.bachcter.velocityconduit.api.event.ConduitReadyEvent;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * M32a: the public API's boundary. The package {@code com.bachcter.velocityconduit.api} (and {@code api.event}) is the
 * whole contract other plugins compile against, so:
 * <ul>
 *   <li>its sources import only the API itself, {@code java.*}, the Velocity API and Adventure, and never name an
 *       internal class;</li>
 *   <li>no public signature (generic types included) mentions an internal type, and it declares no record (a record's
 *       constructor changes when it grows);</li>
 *   <li>neither package carries {@code @Experimental} any more: the API is stable since 1.8.0;</li>
 *   <li>the {@code -api} jar holds every API class and nothing else, and the {@code -api-sources} jar every API source;</li>
 *   <li>every public signature matches {@code tools/check/fixtures/api-signatures.txt}: a signature that disappears or
 *       changes breaks apiVersion 1, and a new one is a change to the contract that must be recorded on purpose (rerun
 *       with VC_UPDATE_FIXTURES=1 to refresh the fixture).</li>
 * </ul>
 * Run from the project root after {@code mvn package}.
 */
public final class ApiBoundaryCheck {
   private static final Path SOURCES = Path.of("src/main/java/com/bachcter/velocityconduit/api");
   private static final Path CLASSES = Path.of("target/classes/com/bachcter/velocityconduit/api");
   private static final Path FIXTURE = Path.of("tools/check/fixtures/api-signatures.txt");
   private static final String API_PATH = "com/bachcter/velocityconduit/api/";
   /** An internal class: anything of this plugin outside the api package. */
   private static final Pattern INTERNAL = Pattern.compile("com\\.bachcter\\.velocityconduit\\.(?!api[.$;\\s])[A-Za-z_$][\\w.$]*");
   private static final List<String> ALLOWED_IMPORTS = List.of(
      "com.bachcter.velocityconduit.api.", "java.", "com.velocitypowered.api.", "net.kyori.adventure."
   );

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

   public static void main(String[] args) throws Exception {
      section("sources: only the API, java.*, the Velocity API and Adventure");
      List<Path> sources;
      try (Stream<Path> walk = Files.walk(SOURCES)) {
         sources = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
      }

      check(!sources.isEmpty(), "the API sources are found under " + SOURCES);
      List<String> badImports = new ArrayList<>();
      List<String> internalNames = new ArrayList<>();
      for (Path source : sources) {
         String text = Files.readString(source, StandardCharsets.UTF_8);
         for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("import ")) {
               String target = trimmed.substring("import ".length()).replace("static ", "").trim();
               if (ALLOWED_IMPORTS.stream().noneMatch(target::startsWith)) {
                  badImports.add(SOURCES.relativize(source) + ": " + trimmed);
               }
            }
         }

         Matcher internal = INTERNAL.matcher(text);
         while (internal.find()) {
            internalNames.add(SOURCES.relativize(source) + ": " + internal.group());
         }
      }

      check(badImports.isEmpty(), "no API source imports anything else" + (badImports.isEmpty() ? "" : " " + badImports));
      check(internalNames.isEmpty(), "no API source names an internal class, in code or Javadoc" + (internalNames.isEmpty() ? "" : " " + internalNames));

      section("compiled API: signatures");
      List<Class<?>> types = apiTypes();
      check(types.contains(ConduitApi.class) && types.contains(ConduitReadyEvent.class), "the compiled API types are found under " + CLASSES);
      List<String> signatures = new ArrayList<>();
      List<String> leaks = new ArrayList<>();
      List<String> records = new ArrayList<>();
      for (Class<?> type : types) {
         if (type.isRecord()) {
            records.add(type.getName());
         }

         List<String> block = signatures(type);
         for (String line : block) {
            Matcher internal = INTERNAL.matcher(line);
            if (internal.find()) {
               leaks.add(line.trim());
            }
         }

         signatures.addAll(block);
      }

      check(leaks.isEmpty(), "no public signature mentions an internal type" + (leaks.isEmpty() ? "" : " " + leaks));
      check(records.isEmpty(), "the API declares no record (adding a component would change its constructor)" + (records.isEmpty() ? "" : " " + records));
      check(!ConduitApi.class.getPackage().isAnnotationPresent(Experimental.class), "the api package is no longer @Experimental (stable since 1.8.0)");
      check(!ConduitReadyEvent.class.getPackage().isAnnotationPresent(Experimental.class), "nor is api.event"); 

      section("the -api and -api-sources jars");
      List<String> classFiles;
      try (Stream<Path> walk = Files.walk(CLASSES)) {
         classFiles = walk.filter(path -> path.toString().endsWith(".class"))
            .map(path -> API_PATH + CLASSES.relativize(path).toString().replace('\\', '/')).sorted().toList();
      }

      List<String> sourceFiles = sources.stream().map(path -> API_PATH + SOURCES.relativize(path).toString().replace('\\', '/')).toList();
      List<Path> apiJars = jars("-api.jar");
      List<Path> sourceJars = jars("-api-sources.jar");
      check(!apiJars.isEmpty(), "target/velocity-conduit-<version>-api.jar was built (mvn package)");
      check(!sourceJars.isEmpty(), "target/velocity-conduit-<version>-api-sources.jar was built (mvn package)");
      for (Path jar : apiJars) {
         Set<String> entries = entries(jar);
         List<String> extra = entries.stream().filter(entry -> !entry.startsWith(API_PATH)).toList();
         List<String> missing = classFiles.stream().filter(file -> !entries.contains(file)).toList();
         check(extra.isEmpty(), jar.getFileName() + " holds nothing outside the API package" + (extra.isEmpty() ? "" : " " + extra));
         check(missing.isEmpty(), jar.getFileName() + " holds every compiled API class" + (missing.isEmpty() ? "" : ", missing " + missing));
      }

      for (Path jar : sourceJars) {
         Set<String> entries = entries(jar);
         List<String> extra = entries.stream().filter(entry -> !entry.startsWith(API_PATH)).toList();
         List<String> missing = sourceFiles.stream().filter(file -> !entries.contains(file)).toList();
         check(extra.isEmpty(), jar.getFileName() + " holds nothing outside the API package" + (extra.isEmpty() ? "" : " " + extra));
         check(missing.isEmpty(), jar.getFileName() + " holds every API source" + (missing.isEmpty() ? "" : ", missing " + missing));
      }

      // M32e: the Javadoc of the API and of nothing else
      List<Path> javadocJars = jars("-api-javadoc.jar");
      check(!javadocJars.isEmpty(), "target/velocity-conduit-<version>-api-javadoc.jar was built (mvn package)");
      for (Path jar : javadocJars) {
         Set<String> entries = entries(jar);
         List<String> outside = entries.stream().filter(entry -> entry.startsWith("com/") && !entry.startsWith(API_PATH)).toList();
         check(entries.contains(API_PATH + "ConduitApi.html") && entries.contains(API_PATH + "event/ConduitReadyEvent.html") && outside.isEmpty(),
            jar.getFileName() + " documents the API package and nothing else" + (outside.isEmpty() ? "" : " " + outside));
      }

      section("the contract: tools/check/fixtures/api-signatures.txt");
      String expected = String.join("\n", signatures) + "\n";
      String recorded = Files.isRegularFile(FIXTURE) ? Files.readString(FIXTURE, StandardCharsets.UTF_8).replace("\r\n", "\n") : "";
      if (!expected.equals(recorded) && "1".equals(System.getenv("VC_UPDATE_FIXTURES"))) {
         Files.createDirectories(FIXTURE.getParent());
         Files.writeString(FIXTURE, expected, StandardCharsets.UTF_8);
         System.out.println("  note  refreshed " + FIXTURE);
         recorded = expected;
      }

      Set<String> now = new LinkedHashSet<>(signatures);
      Set<String> before = new LinkedHashSet<>(List.of(recorded.split("\n")));
      before.remove("");
      List<String> removed = before.stream().filter(line -> !now.contains(line)).toList();
      List<String> added = now.stream().filter(line -> !before.contains(line)).toList();
      check(removed.isEmpty(),
         "no recorded signature disappeared or changed (apiVersion 1 only grows; while the element is @Experimental, refresh with"
            + " VC_UPDATE_FIXTURES=1 on purpose)" + (removed.isEmpty() ? "" : "\n        " + String.join("\n        ", removed)));
      check(added.isEmpty(),
         "every public signature is recorded (a new one changes the contract: refresh with VC_UPDATE_FIXTURES=1 and review the diff)"
            + (added.isEmpty() ? "" : "\n        " + String.join("\n        ", added)));
      check(expected.equals(recorded), "the fixture matches the compiled API line for line");

      System.out.println();
      System.out.println("ApiBoundaryCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }

   /** Every public class compiled into the api packages (nested ones included), by name. */
   private static List<Class<?>> apiTypes() throws IOException, ClassNotFoundException {
      List<String> names;
      try (Stream<Path> walk = Files.walk(CLASSES)) {
         names = walk.filter(path -> path.toString().endsWith(".class"))
            .map(path -> "com.bachcter.velocityconduit.api." + CLASSES.relativize(path).toString().replace('\\', '/').replace('/', '.'))
            .map(name -> name.substring(0, name.length() - ".class".length()))
            .filter(name -> !name.endsWith("package-info"))
            .sorted().toList();
      }

      List<Class<?>> types = new ArrayList<>();
      for (String name : names) {
         Class<?> type = Class.forName(name, false, ApiBoundaryCheck.class.getClassLoader());
         if (Modifier.isPublic(type.getModifiers()) && !type.isAnonymousClass() && !type.isSynthetic()) {
            types.add(type);
         }
      }

      return types;
   }

   /** One type's public face: its declaration, then its public members, sorted. */
   private static List<String> signatures(Class<?> type) throws IllegalAccessException {
      List<String> lines = new ArrayList<>();
      // built by hand rather than Class.toGenericString(), whose wording has changed between JDKs (step 7 runs on JDK 25)
      String kind = type.isAnnotation() ? "@interface" : type.isInterface() ? "interface" : type.isEnum() ? "enum" : type.isRecord() ? "record" : "class";
      int shown = Modifier.PUBLIC | Modifier.STATIC | Modifier.FINAL | (kind.equals("class") ? Modifier.ABSTRACT : 0);
      StringBuilder head = new StringBuilder("type ").append(Modifier.toString(type.getModifiers() & shown)).append(' ').append(kind)
         .append(' ').append(type.getName());
      if (type.getTypeParameters().length > 0) {
         head.append(Stream.of(type.getTypeParameters()).map(Type::getTypeName).collect(Collectors.joining(", ", "<", ">")));
      }
      Type parent = type.getGenericSuperclass();
      if (parent != null && parent != Object.class && !type.isEnum()) {
         head.append(" extends ").append(parent.getTypeName());
      }

      Type[] interfaces = type.getGenericInterfaces();
      if (interfaces.length > 0 && !type.isAnnotation()) {
         head.append(type.isInterface() ? " extends " : " implements ")
            .append(Stream.of(interfaces).map(Type::getTypeName).collect(Collectors.joining(", ")));
      }

      lines.add(head.toString());
      Set<String> members = new TreeSet<>();
      for (Field field : type.getDeclaredFields()) {
         if (Modifier.isPublic(field.getModifiers()) && !field.isSynthetic()) {
            String line = "field " + field.toGenericString();
            boolean constant = Modifier.isStatic(field.getModifiers()) && Modifier.isFinal(field.getModifiers())
               && (field.getType().isPrimitive() || field.getType() == String.class);
            members.add(constant ? line + " = " + field.get(null) : line);
         }
      }

      for (Constructor<?> constructor : type.getDeclaredConstructors()) {
         if (Modifier.isPublic(constructor.getModifiers()) && !constructor.isSynthetic()) {
            members.add("constructor " + constructor.toGenericString());
         }
      }

      for (Method method : type.getDeclaredMethods()) {
         if (Modifier.isPublic(method.getModifiers()) && !method.isSynthetic() && !method.isBridge()) {
            members.add("method " + method.toGenericString());
         }
      }

      for (String member : members) {
         lines.add("  " + member);
      }

      return lines;
   }

   private static List<Path> jars(String suffix) throws IOException {
      Path target = Path.of("target");
      if (!Files.isDirectory(target)) {
         return List.of();
      }

      try (Stream<Path> list = Files.list(target)) {
         return list.filter(path -> {
            String name = path.getFileName().toString();
            return name.startsWith("velocity-conduit-") && name.endsWith(suffix);
         }).sorted().toList();
      }
   }

   /** The files in a jar, without directories and without META-INF. */
   private static Set<String> entries(Path jar) throws IOException {
      Set<String> names = new TreeSet<>();
      try (ZipFile zip = new ZipFile(jar.toFile())) {
         Enumeration<? extends ZipEntry> all = zip.entries();
         while (all.hasMoreElements()) {
            ZipEntry entry = all.nextElement();
            if (!entry.isDirectory() && !entry.getName().startsWith("META-INF/")) {
               names.add(entry.getName());
            }
         }
      }

      return names;
   }
}
