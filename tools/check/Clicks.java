import java.lang.reflect.Method;
import net.kyori.adventure.text.event.ClickEvent;

/**
 * Reads a click event the same way on every Adventure the plugin meets: 4.x (Velocity 3.x) and 5.x (Velocity 4.x).
 * The checks are compiled once, against the Adventure of pom.xml's Velocity, and run unchanged on the others, so they
 * must not link to what changed between the two: {@code ClickEvent.Action}'s constants (an enum in 4, typed fields in
 * 5) and {@code ClickEvent.value()} (removed in 5, where the text is in {@code payload()}). An action is told by its
 * name, which is "run_command" and so on in both.
 */
final class Clicks {
   static final String RUN_COMMAND = "run_command";
   static final String SUGGEST_COMMAND = "suggest_command";
   static final String COPY_TO_CLIPBOARD = "copy_to_clipboard";
   static final String OPEN_URL = "open_url";

   private Clicks() {
   }

   /** True when {@code click} is there and does {@code action} (one of the names above). */
   static boolean is(ClickEvent click, String action) {
      return click != null && action.equals(click.action().toString());
   }

   /** The command, text or URL a click carries. */
   static String value(ClickEvent click) {
      try {
         Method value;
         try {
            value = ClickEvent.class.getMethod("value");
         } catch (NoSuchMethodException adventure5) {
            Object payload = ClickEvent.class.getMethod("payload").invoke(click);
            return (String) Class.forName("net.kyori.adventure.text.event.ClickEvent$Payload$Text").getMethod("value").invoke(payload);
         }
         return (String) value.invoke(click);
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException("cannot read the click event " + click, e);
      }
   }
}
