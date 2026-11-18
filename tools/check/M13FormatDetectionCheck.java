import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.Problems;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** M13 format detection checks; this is a pure-logic test with no proxy or running plugin. */
public final class M13FormatDetectionCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      check(MessageFormatParser.detect("<gold>Gold</gold>").format() == MessageFormatParser.Format.MINIMESSAGE,
         "valid MiniMessage tags are detected");
      check(MessageFormatParser.detect("<#55aaff>Hex</#55aaff>").format() == MessageFormatParser.Format.MINIMESSAGE,
         "MiniMessage hex-colour tags are detected");
      check(MessageFormatParser.detect("<hover:show_text:'<gold>Tip</gold>'>Hover</hover>").format() == MessageFormatParser.Format.MINIMESSAGE,
         "MiniMessage tags with nested tag attributes are detected");
      check(MessageFormatParser.detect("&aGreen &lBold").format() == MessageFormatParser.Format.LEGACY,
         "Legacy ampersand codes are detected");
      check(MessageFormatParser.detect("§bBlue").format() == MessageFormatParser.Format.LEGACY,
         "Legacy section-sign codes are detected");
      check(MessageFormatParser.detect("&aGreen §lBold").format() == MessageFormatParser.Format.LEGACY,
         "ampersand and section-sign codes belong to one Legacy format");
      check(MessageFormatParser.detect("Plain text, no markers").format() == MessageFormatParser.Format.RAW,
         "ordinary text is Raw");
      check(MessageFormatParser.detect("").format() == MessageFormatParser.Format.RAW,
         "empty text is Raw");
      check(MessageFormatParser.detect("<3 <unknown-tag>").format() == MessageFormatParser.Format.RAW,
         "angle-bracket prose and unknown tags remain Raw");
      check(MessageFormatParser.detect("Research & Development").format() == MessageFormatParser.Format.RAW,
         "ordinary ampersands are not treated as Legacy");
      check(MessageFormatParser.detect("R&D").format() == MessageFormatParser.Format.LEGACY,
         "a syntactically valid but ambiguous Legacy marker is detected explicitly");
      check(MessageFormatParser.detect("<red>Mixed</red> &a").format() == MessageFormatParser.Format.MIXED,
         "mixed MiniMessage and Legacy markers are identified");
      check(!MessageFormatParser.detect("<red>Mixed</red> &a").valid(),
         "mixed formatting returns a validation diagnostic");

      check(plain(MessageFormatParser.deserialize("<gold>Gold</gold>")).equals("Gold"),
         "MiniMessage tags render as formatted text");
      check(plain(MessageFormatParser.deserialize("&aGreen")).equals("Green"),
         "Legacy codes are consumed by the Legacy serializer");
      check(plain(MessageFormatParser.deserialize("&aGreen §lBold")).equals("Green Bold"),
         "ampersand and section-sign Legacy codes render consistently in one template");
      check(plain(MessageFormatParser.deserialize("Raw <unknown> text")).equals("Raw <unknown> text"),
         "unknown tag-like text stays literal");
      check(plain(MessageFormatParser.deserialize("\\&aLiteral")).equals("&aLiteral"),
         "escaped ampersand marker stays literal");
      check(plain(MessageFormatParser.deserialize("\\§aLiteral")).equals("§aLiteral"),
         "escaped section marker stays literal");
      check(plain(MessageFormatParser.deserialize("\\<gold>Literal")).equals("<gold>Literal"),
         "escaped MiniMessage marker stays literal");

      boolean mixedRefused = false;
      try {
         MessageFormatParser.deserialize("<red>Mixed</red> &a");
      } catch (IllegalArgumentException expected) {
         mixedRefused = expected.getMessage() != null && expected.getMessage().contains("mixes MiniMessage");
      }
      check(mixedRefused, "runtime formatter refuses mixed syntax with an actionable message");

      Problems mixedActionProblems = new Problems();
      ActionSequence mixedAction = ActionParser.parse("mixed-format",
         List.of(Map.of("type", "message", "message", "<red>Mixed</red> &a")),
         List.of(), "triggers.test.actions", mixedActionProblems);
      check(mixedAction == null && mixedActionProblems.errors() > 0,
         "mixed formats are rejected during action validation before runtime");

      Problems multilineMixedProblems = new Problems();
      ActionSequence multilineMixedAction = ActionParser.parse("mixed-multiline",
         List.of(Map.of("type", "message", "message", List.of("<red>Mixed</red>", "&aLegacy"))),
         List.of(), "triggers.test.actions", multilineMixedProblems);
      check(multilineMixedAction == null && multilineMixedProblems.errors() > 0,
         "list-based message actions validate the joined text as one format");

      ExecutionContext context = new ExecutionContext(null, name -> "<red>&aInjected");
      Component formatted = context.format("User input: %value%", List.of(new CommandParameter("value", "string")));
      check(plain(formatted).equals("User input: <red>&aInjected"),
         "placeholder values are inserted literally and cannot activate formatting");

      Component raw = context.format("Literal \\<gold> and %value%", List.of(new CommandParameter("value", "string")));
      check(plain(raw).equals("Literal <gold> and <red>&aInjected"),
         "template escapes and placeholder values remain literal together");

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static String plain(Component component) {
      return PlainTextComponentSerializer.plainText().serialize(component);
   }

   private static void check(boolean ok, String description) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + description);
      if (ok) passed++; else failed++;
   }
}
