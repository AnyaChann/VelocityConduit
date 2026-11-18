import com.bachcter.velocityconduit.editor.YamlSourcePatcher;
import java.util.Optional;

/** Pure-logic regression checks for source-preserving YAML saves. */
public final class YamlSourcePatcherCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      scalarEditKeepsTheOriginalPresentation();
      untouchedFormattingSurvivesEvenWhenTheDumperWouldNormalizeIt();
      structuralChangesUseTheNormalSerializerFallback();
      unicodeBeforeTheEditDoesNotShiftThePatchedToken();
      addingEnabledPreservesTheRestOfTheSource();
      addingEnabledSupportsRootDefinitionsAndCrLf();
      addingEnabledToLastDefinitionPreservesMissingFinalNewline();
      flowMappingsFallBackRatherThanGuessingInsertionIndent();
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void scalarEditKeepsTheOriginalPresentation() {
      String original = "# keep comments and source formatting\n"
         + "triggers:\n"
         + "  switch-notice:\n"
         + "    enabled: true\n"
         + "    to:\n"
         + "    - survival\n"
         + "    - creative\n"
         + "    actions:\n"
         + "    - type: actionbar\n"
         + "      message: <aqua>%previous_server% -> %server_name%\n"
         + "    then:\n"
         + "    - show-rules\n";
      String serialized = "triggers:\n"
         + "  switch-notice:\n"
         + "    enabled: false\n"
         + "    to: [survival, creative]\n"
         + "    actions:\n"
         + "      - type: actionbar\n"
         + "        message: \"<gold>%server_name%\"\n"
         + "    then: [show-rules]\n";
      Optional<String> patched = YamlSourcePatcher.preserveScalarEdits(original, serialized);
      check(patched.isPresent(), "scalar-only edit is patchable");
      check(patched.orElse("").equals(original
            .replace("enabled: true", "enabled: false")
            .replace("message: <aqua>%previous_server% -> %server_name%", "message: \"<gold>%server_name%\"")),
         "scalar-only save patches edited scalars while retaining comments, list style, and indentation");
   }

   private static void untouchedFormattingSurvivesEvenWhenTheDumperWouldNormalizeIt() {
      String original = "# original quote and list styles\n"
         + "triggers:\n"
         + "  welcome:\n"
         + "    actions:\n"
         + "    - type: title\n"
         + "      title: '<gold>Welcome %player_name%'\n"
         + "      subtitle: <gray>First time here\n"
         + "    then:\n"
         + "    - show-rules\n";
      String serialized = "triggers:\n"
         + "  welcome:\n"
         + "    actions:\n"
         + "      - type: title\n"
         + "        title: \"<gold>Welcome %player_name%\"\n"
         + "        subtitle: \"<gray>First time here\"\n"
         + "    then: [show-rules]\n";
      Optional<String> patched = YamlSourcePatcher.preserveScalarEdits(original, serialized);
      check(patched.isPresent() && patched.get().equals(original),
         "presentation-only dumper differences produce the exact original source text");
   }

   private static void structuralChangesUseTheNormalSerializerFallback() {
      String original = "triggers:\n  welcome:\n    then:\n    - show-rules\n";
      String serialized = "triggers:\n  welcome:\n    then: [show-rules, return-lobby]\n";
      check(YamlSourcePatcher.preserveScalarEdits(original, serialized).isEmpty(),
         "adding a list entry falls back to the existing serializer rather than risking a broken patch");
   }

   private static void unicodeBeforeTheEditDoesNotShiftThePatchedToken() {
      String original = "motd: 'Welcome 🐈'\nsettings:\n  enabled: true\n";
      String serialized = "motd: \"Welcome 🐈\"\nsettings:\n  enabled: false\n";
      Optional<String> patched = YamlSourcePatcher.preserveScalarEdits(original, serialized);
      check(patched.isPresent() && patched.get().equals("motd: 'Welcome 🐈'\nsettings:\n  enabled: false\n"),
         "Unicode before the changed node does not corrupt character offsets");
   }

   private static void addingEnabledPreservesTheRestOfTheSource() {
      String original = "# keep top-level comment\n"
         + "commands:\n"
         + "  greet:\n"
         + "    type: broadcast # keep inline comment\n"
         + "    message: 'Hello there'\n"
         + "  # comment belongs to the next definition\n"
         + "  next:\n"
         + "    type: sequence\n"
         + "    actions: []\n";
      String expected = original.replace(
         "  # comment belongs to the next definition\n",
         "    enabled: false\n  # comment belongs to the next definition\n"
      );
      Optional<String> patched = YamlSourcePatcher.insertBooleanField(original, "commands", "greet", "enabled", false);
      check(patched.isPresent() && patched.get().equals(expected),
         "adding enabled to a wrapped definition preserves comments, quoting, indentation and sibling definitions");
   }

   private static void addingEnabledSupportsRootDefinitionsAndCrLf() {
      String original = "greet:\r\n  message: 'Hi'\r\nnext:\r\n  message: 'Bye'\r\n";
      String expected = "greet:\r\n  message: 'Hi'\r\n  enabled: true\r\nnext:\r\n  message: 'Bye'\r\n";
      Optional<String> patched = YamlSourcePatcher.insertBooleanField(original, "commands", "greet", "enabled", true);
      check(patched.isPresent() && patched.get().equals(expected),
         "adding enabled supports root definitions and keeps CRLF line endings");
   }

   private static void addingEnabledToLastDefinitionPreservesMissingFinalNewline() {
      String original = "greet:\n  type: broadcast\n  message: 'Hi'";
      String expected = "greet:\n  type: broadcast\n  message: 'Hi'\n  enabled: false\n";
      Optional<String> patched = YamlSourcePatcher.insertBooleanField(original, "commands", "greet", "enabled", false);
      check(patched.isPresent() && patched.get().equals(expected),
         "adding enabled to the last definition works when the source has no final newline");
   }

   private static void flowMappingsFallBackRatherThanGuessingInsertionIndent() {
      String original = "greet: {message: 'Hi'}\n";
      check(YamlSourcePatcher.insertBooleanField(original, "commands", "greet", "enabled", false).isEmpty(),
         "an inline flow mapping is not patched when a safe block insertion point cannot be proven");
   }

   private static void check(boolean condition, String label) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + label);
      } else {
         failed++;
         System.out.println("  FAIL  " + label);
      }
   }
}
