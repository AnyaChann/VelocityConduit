package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The single source of truth for action types (M11-C): the id, the scopes it is valid in, its editor fields with
 * their requiredness and help text, and the parser handler that turns one YAML entry into an {@link Action}.
 *
 * <p>{@link ActionParser} derives its accepted-type lists and its entry dispatch from here, and the editor
 * {@code ActionSchema} derives its per-scope type lists and field metadata from here. Adding one Type is therefore a
 * single registration instead of edits to several hand-maintained lists and switch chains. The individual
 * {@code parseXxx} methods stay in {@link ActionParser} and hold the domain rules; the registry only wires an id to
 * the handler that runs them.
 *
 * <p>M13F Gate A: a registry is an immutable instance. Types are collected in a {@link Builder} during composition
 * (or test setup) and frozen by {@link Builder#build()}; a duplicate id fails the build instead of replacing a
 * built-in type, and there is no {@code register}, {@code unregister} or {@code reset} on a published registry.
 * Independently built registries never observe one another. Registration order is kept for UI ordering. Callers
 * receive the registry through their constructors as part of a {@link com.bachcter.velocityconduit.registry.RegistrySet};
 * nothing holds one in a static field.
 */
public final class ActionTypeRegistry {
   /** Where an action list lives; a type is offered only in the scopes it is registered for. */
   public enum Scope {
      /** An action list inside a typed command sequence. */
      COMMAND,
      /** The actions of a player-scoped trigger. */
      TRIGGER,
      /** The actions of a proxy-wide trigger (no player available). */
      PROXY_TRIGGER
   }

   /**
    * One field of a type: its YAML key, whether the parser treats it as required, its help text and the value kind
    * (how the editor decodes and encodes it without changing its stored shape). The set of a type's fields is also the
    * set of keys the parser accepts for it; any other key is reported as unknown.
    */
   /**
    * One field of an action.
    *
    * @param formatted text a player sees: its MiniMessage / legacy format is checked when it loads and the editor renders
    *                  it; a list of lines is accepted where the kind is {@link FieldKind#MULTILINE_TEXT}
    * @param summary   null when the field is not part of the action's one-line summary; otherwise the text put in front
    *                  of its value there ({@code ""} for none). Summary fields are joined with " / " in field order.
    * @param offer     M40e: what the editors offer to put into it
    */
   public record Field(String key, boolean required, String help, FieldKind kind, boolean formatted, String summary, FieldOffer offer) {
      public Field {
         kind = kind == null ? FieldKind.STRING : kind;
         offer = offer == null ? FieldOffer.NONE : offer;
      }

      public Field(String key, boolean required, String help, FieldKind kind, boolean formatted, String summary) {
         this(key, required, help, kind, formatted, summary, FieldOffer.NONE);
      }

      public Field(String key, boolean required, String help, FieldKind kind) {
         this(key, required, help, kind, false, null);
      }

      public Field(String key, boolean required, String help) {
         this(key, required, help, FieldKind.STRING);
      }

      /** The same field marked as text a player sees. It is also part of the summary unless that was set otherwise. */
      public Field playerText() {
         return new Field(this.key, this.required, this.help, this.kind, true, this.summary == null ? "" : this.summary, this.offer);
      }

      /** The same field shown in the action's one-line summary. */
      public Field inSummary() {
         return this.inSummary("");
      }

      /** The same field shown in the one-line summary after {@code prefix}, for example "-> " before a trigger name. */
      public Field inSummary(String prefix) {
         return new Field(this.key, this.required, this.help, this.kind, this.formatted, prefix == null ? "" : prefix, this.offer);
      }

      public static Field required(String key, String help) {
         return new Field(key, true, help);
      }

      public static Field optional(String key, String help) {
         return new Field(key, false, help);
      }

      /** The same field with another value kind. */
      public Field of(FieldKind kind) {
         return new Field(this.key, this.required, this.help, kind, this.formatted, this.summary, this.offer);
      }

      /** The same field with something to choose from. */
      public Field offering(FieldOffer offer) {
         return new Field(this.key, this.required, this.help, this.kind, this.formatted, this.summary, this.offer.placeholders() ? offer.withPlaceholders() : offer);
      }

      /**
       * The same field, marked as one whose placeholders are filled when the action runs, such as a command or a value to
       * store: the page offers them. A text a player sees ({@link #playerText()}) offers them without this.
       */
      public Field withPlaceholders() {
         return new Field(this.key, this.required, this.help, this.kind, this.formatted, this.summary, this.offer.withPlaceholders());
      }
   }

   /**
    * How an action is previewed to the person editing, so no adapter keeps its own list of action types: the kind of
    * card ({@code message}, {@code title}, {@code sound}, {@code command}, …) and whether the preview is a static
    * rendering (true) or only a description because running it would act on the proxy or on other triggers (false).
    * A type that declares nothing is {@link #OTHER}: described, never rendered.
    */
   public record Preview(String effect, boolean renderable) {
      public static final Preview OTHER = new Preview("other", false);

      public Preview {
         effect = effect == null || effect.isBlank() ? "other" : effect;
      }
   }

   /** The preview of the bare {@code delay} step. */
   public static final Preview DELAY_PREVIEW = new Preview("delay", true);

   /** M43d: what has to hold for an action, or a pause: every one can have it. */
   public static final String IF = "if";
   /** M43d: who an action is for. */
   public static final String TO = "to";
   /** M43d: whether the next action waits until this one is done. */
   public static final String WAIT = "wait";

   /** M43d: the fields that mean the same wherever they stand. */
   public static final Field IF_FIELD = Field.optional(IF, "conditions, as a trigger has them: when they do not hold, this action is left out").of(FieldKind.CONDITION_TREE);
   public static final Field TO_FIELD = Field.optional(TO, "who it is for: player (default), server, everyone, server:NAME, permission:NODE, or an argument that holds a player's name")
      .offering(FieldOffer.RECIPIENTS);
   public static final Field WAIT_FIELD = Field.optional(WAIT, "the next action waits until this one is done (true or false; default false)").of(FieldKind.BOOLEAN);

   /** The key of a bare pause step. */
   public static final String DELAY = "delay";

   /**
    * The contract of the special {@code delay} step. It is not a registered type: it has no {@code type} key, it is
    * written as {@code delay: 3s}, and its one field is the only key the parser accepts for it.
    */
   public static final Field DELAY_FIELD = Field.required(DELAY, "a pause, e.g. 3s (units: ms, s, m, h)");

   /**
    * Parses one action entry of a registered type. Field reading and problem reporting stay in {@link ActionParser};
    * a handler returns {@code null} after reporting an error.
    */
   @FunctionalInterface
   public interface Handler {
      Action parse(
         Map<String, Object> fields,
         List<CommandParameter> parameters,
         boolean allowRunTrigger,
         boolean proxyWide,
         ActionParser.ActionLocation at,
         Problems problems
      );
   }

   /**
    * One registered action type.
    *
    * @param id      the normalised type id (lower case, '-'/' ' for '_')
    * @param scopes  the scopes the type is offered in (never empty)
    * @param fields  the editor fields, in form order, never including {@code type} itself
    * @param handler the parser handler, never null
    * @param label       M17c: a short name for people ("Chat message"); the Wiki and the type pickers show it
    * @param description M17c: one sentence on what the action does
    * @param example     M17c: one short YAML action entry, as written in an action list (not translated)
    * @param common      M43d: the fields it shares with others: {@link #TO} when others than the player can get it, {@link #WAIT}
    *                    when it takes a while and the list can wait for it. {@link #IF} goes with every type
    */
   public record Type(String id, Set<Scope> scopes, List<Field> fields, Handler handler, Preview preview,
                      String label, String description, String example, String requires, Set<String> common) {
      /** Every part but M43d's {@code common}. */
      public Type(String id, Set<Scope> scopes, List<Field> fields, Handler handler, Preview preview, String label, String description, String example, String requires) {
         this(id, scopes, fields, handler, preview, label, description, example, requires, Set.of());
      }

      public Type(String id, Set<Scope> scopes, List<Field> fields, Handler handler) {
         this(id, scopes, fields, handler, Preview.OTHER);
      }

      public Type(String id, Set<Scope> scopes, List<Field> fields, Handler handler, Preview preview) {
         this(id, scopes, fields, handler, preview, "", "", "");
      }

      /** Every part but M32d's {@code requires}: the integration (another plugin) the action comes from. */
      public Type(String id, Set<Scope> scopes, List<Field> fields, Handler handler, Preview preview, String label, String description, String example) {
         this(id, scopes, fields, handler, preview, label, description, example, "");
      }

      public Type {
         id = normalise(id);
         if (id.isEmpty()) {
            throw new IllegalArgumentException("an action type id is required");
         }

         if (scopes == null || scopes.isEmpty()) {
            throw new IllegalArgumentException("action type '" + id + "' needs at least one scope");
         }

         if (handler == null) {
            throw new IllegalArgumentException("action type '" + id + "' needs a parser handler");
         }

         scopes = Collections.unmodifiableSet(EnumSet.copyOf(scopes));
         fields = List.copyOf(fields == null ? List.of() : fields);
         preview = preview == null ? Preview.OTHER : preview;
         label = label == null ? "" : label.trim();
         description = description == null ? "" : description.trim();
         example = example == null ? "" : example.strip();
         requires = requires == null ? "" : requires.trim().toLowerCase(java.util.Locale.ROOT);
         common = common == null ? Set.of() : Set.copyOf(common);
      }

      /** M43d: a copy that others than the player can get. */
      public Type addressed() {
         return this.sharing(TO);
      }

      /** M43d: a copy the list can wait for. */
      public Type awaited() {
         return this.sharing(WAIT);
      }

      private Type sharing(String key) {
         Set<String> all = new LinkedHashSet<>(this.common);
         all.add(key);
         return new Type(this.id, this.scopes, this.fields, this.handler, this.preview, this.label, this.description, this.example, this.requires, all);
      }

      /** M43d: the fields it shares with others, in the order a form shows them; one the type has itself is not among them. */
      public List<Field> commonFields() {
         List<Field> all = new ArrayList<>();
         for (Field field : List.of(TO_FIELD, IF_FIELD, WAIT_FIELD)) {
            if ((field == IF_FIELD || this.common.contains(field.key())) && this.fields.stream().noneMatch(own -> own.key().equals(field.key()))) {
               all.add(field);
            }
         }

         return all;
      }

      /** Whether the shared field is one of this type. */
      public boolean shares(String key) {
         return this.commonFields().stream().anyMatch(field -> field.key().equals(key));
      }

      /** M32d: a copy that declares the integration (another plugin) it comes from. */
      public Type needing(String integrationId) {
         return new Type(this.id, this.scopes, this.fields, this.handler, this.preview, this.label, this.description, this.example, integrationId, this.common);
      }

      /** The same type with this preview classification. */
      public Type withPreview(String effect, boolean renderable) {
         return new Type(this.id, this.scopes, this.fields, this.handler, new Preview(effect, renderable), this.label, this.description, this.example, this.requires, this.common);
      }

      /** M17c: the same type with the name and sentence people read it by. */
      public Type shown(String label, String description) {
         return new Type(this.id, this.scopes, this.fields, this.handler, this.preview, label, description, this.example, this.requires, this.common);
      }

      /** M17c: the same type with its documented example (one YAML action entry). */
      public Type withExample(String yaml) {
         return new Type(this.id, this.scopes, this.fields, this.handler, this.preview, this.label, this.description, yaml, this.requires, this.common);
      }

      /** The keys of this type's required fields. */
      public Set<String> requiredKeys() {
         Set<String> keys = new LinkedHashSet<>();
         for (Field field : this.fields) {
            if (field.required()) {
               keys.add(field.key());
            }
         }

         return keys;
      }

      /** Every key the parser accepts for this type: {@code type} plus its fields. Anything else is unknown. */
      public Set<String> acceptedKeys() {
         Set<String> keys = new LinkedHashSet<>();
         keys.add("type");
         for (Field field : this.fields) {
            keys.add(field.key());
         }

         for (Field field : this.commonFields()) {
            keys.add(field.key());
         }

         return keys;
      }
   }

   private final Map<String, Type> types;
   /** M43d: the conditions {@code if} and the like can have. */
   private final com.bachcter.velocityconduit.triggers.ConditionRegistry conditions;

   private ActionTypeRegistry(Map<String, Type> types, com.bachcter.velocityconduit.triggers.ConditionRegistry conditions) {
      this.types = Collections.unmodifiableMap(new LinkedHashMap<>(types));
      this.conditions = conditions;
   }

   public com.bachcter.velocityconduit.triggers.ConditionRegistry conditions() {
      return this.conditions;
   }

   /** A mutable builder, used only while composing; {@link Builder#build()} publishes the immutable registry. */
   public static Builder builder() {
      return new Builder();
   }

   /** A builder already holding the built-in types, for tests that add a synthetic type on top. */
   public static Builder builtInBuilder() {
      return new Builder().addBuiltIns();
   }

   /** A new immutable registry holding exactly the built-in types. */
   public static ActionTypeRegistry builtIn() {
      return builtInBuilder().build();
   }

   /** Collects types in registration order and rejects duplicate ids when the registry is built. */
   public static final class Builder {
      private final List<Type> collected = new ArrayList<>();
      private com.bachcter.velocityconduit.triggers.ConditionRegistry conditions;

      private Builder() {
      }

      /** M43d: the conditions {@code if} and the like can have; the built-in ones when this is not said. */
      public Builder conditions(com.bachcter.velocityconduit.triggers.ConditionRegistry conditions) {
         this.conditions = conditions;
         return this;
      }

      public Builder add(Type type) {
         if (type == null) {
            throw new IllegalArgumentException("an action type is required");
         }

         this.collected.add(type);
         return this;
      }

      /**
       * The built-in action types. Registration order is the order the editor offers them in, which keeps the
       * previous hand-written lists and their messages byte-for-byte identical.
       */
      public Builder addBuiltIns() {
         registerDefaults(this);
         return this;
      }

      /** Freezes the collected types. Throws {@link IllegalStateException} when two types share an id. */
      public ActionTypeRegistry build() {
         Map<String, Type> map = new LinkedHashMap<>();
         for (Type type : this.collected) {
            if (map.putIfAbsent(type.id(), type) != null) {
               throw new IllegalStateException("duplicate action type id '" + type.id() + "'");
            }
         }

         return new ActionTypeRegistry(map, this.conditions != null ? this.conditions : com.bachcter.velocityconduit.triggers.ConditionRegistry.builtIn());
      }
   }

   private static void registerDefaults(Builder builder) {
      builder.add(new Type("message", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(Field.required("message", "text sent to the player").of(FieldKind.MULTILINE_TEXT).playerText()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseMessage(fields, parameters, at, problems)).withPreview("message", true)
         .shown("Chat message", "Sends a chat message to the player the action runs for.")
         .withExample("- type: message\n  message: \"<green>Welcome back, %player_name%!\"").addressed());
      builder.add(new Type("broadcast", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("message", "text shown to everyone").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("view_permission", "only players with this permission see it")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseBroadcast(fields, parameters, proxyWide, at, problems)).withPreview("broadcast", true)
         .shown("Broadcast", "Sends a chat message to every player online, or only to players with a permission.")
         .withExample("- type: broadcast\n  message: \"<gold>%player_name% joined the network\"\n  view_permission: network.staff"));
      builder.add(new Type("title", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.optional("title", "big title line").playerText(),
            Field.optional("subtitle", "second line").playerText(),
            Field.optional("fade-in", "ticks to fade in (default 10)").of(FieldKind.NUMBER),
            Field.optional("stay", "ticks to stay (default 70)").of(FieldKind.NUMBER),
            Field.optional("fade-out", "ticks to fade out (default 20)").of(FieldKind.NUMBER)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseTitle(fields, parameters, at, problems)).withPreview("title", true)
         .shown("Title", "Shows a big title and a subtitle in the middle of the player's screen.")
         .withExample("- type: title\n  title: \"<gold>Welcome\"\n  subtitle: \"<gray>to the network\"\n  stay: 60").addressed());
      builder.add(new Type("actionbar", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(Field.required("message", "text shown on the action bar").of(FieldKind.MULTILINE_TEXT).playerText()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseActionBar(fields, parameters, at, problems)).withPreview("actionbar", true)
         .shown("Action bar", "Shows a short line above the player's hotbar.")
         .withExample("- type: actionbar\n  message: \"<aqua>Ping: %player_ping%ms\"").addressed());
      builder.add(new Type("bossbar", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("message", "boss bar label").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("color", "pink, blue, red, green, yellow, purple or white"),
            Field.optional("overlay", "progress or notched_6, notched_10, notched_12, notched_20"),
            Field.optional("progress", "0.0 to 1.0 (default 1.0)").of(FieldKind.NUMBER),
            Field.optional("duration", "how long the bar stays, e.g. 8s")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseBossBar(fields, parameters, at, problems)).withPreview("bossbar", true)
         .shown("Boss bar", "Shows a bar with a label at the top of the player's screen for a while.")
         .withExample("- type: bossbar\n  message: \"<yellow>The event starts soon\"\n  color: yellow\n  progress: 0.5\n  duration: 10s").addressed());
      builder.add(new Type("animation", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.optional("text", "the text that moves; more lines are shown one after another. For a countdown write count (the seconds left) or bar (a bar that empties) between < and >").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("show", "where it stands: actionbar (default), title, subtitle or bossbar").offering(FieldOffer.of("actionbar", "Action bar", "title", "Title", "subtitle", "Subtitle", "bossbar", "Boss bar")),
            Field.optional("in", "how it comes: typewriter (default), words, sweep, scatter, decode, unfold, gather, slide, fade or none").offering(FieldOffer.of(
               "typewriter", "Typewriter", "words", "Word by word", "sweep", "Sweep in", "scatter", "Fill in", "decode", "Decode", "unfold", "Unfold", "gather", "Gather", "slide", "Slide in", "fade", "Light up", "none", "At once")),
            Field.optional("in-time", "how long it comes, e.g. 800ms (default: by the length of the text)"),
            Field.optional("in-sound", "a sound for every letter or word that comes, e.g. block.note_block.hat"),
            Field.optional("cursor", "a sign after a text that is typed, e.g. _"),
            Field.optional("while", "what it does while it stays: none (default), shine, colors, wave, sparkle, pulse, blink, lights, fill or glitch").offering(FieldOffer.of(
               "none", "Still", "shine", "Shine", "colors", "Colours", "wave", "Wave", "sparkle", "Sparkle", "pulse", "Pulse", "blink", "Blink", "lights", "Running lights", "fill", "Fill up", "glitch", "Glitch")),
            Field.optional("cycle", "how long one round of that takes, e.g. 2s"),
            Field.optional("colors", "the colours of that, e.g. gold, #ff7a18"),
            Field.optional("stay", "how long it stays (default 3s); how long a countdown counts").of(FieldKind.NUMBER),
            Field.optional("end", "shown when a countdown is over"),
            Field.optional("count-sound", "a sound for every second of a countdown"),
            Field.optional("out", "how it goes: fade (default), typewriter, words, sweep, scatter, decode, unfold, gather, slide or none").offering(FieldOffer.of(
               "fade", "Fade out", "typewriter", "Erase", "words", "Word after word", "sweep", "Sweep away", "scatter", "Dissolve", "decode", "Scramble", "unfold", "Fold", "gather", "Spread", "slide", "Slide out", "none", "Gone at once")),
            Field.optional("out-time", "how long it goes, e.g. 1s"),
            Field.optional("from", "the side a text slides in from: right (default) or left").offering(FieldOffer.of("right", "From the right", "left", "From the left")),
            Field.optional("track", "dots: the way of a text that slides is marked with dots"),
            Field.optional("frames", "drawn by hand instead of a text: a line for each frame, \"300ms | text\" for one that is seen longer").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("speed", "how long each frame is seen (default 150ms)"),
            Field.optional("still", "frames of different width begin at the same place (default true)").of(FieldKind.BOOLEAN),
            Field.optional("times", "how often it plays (default 1)").of(FieldKind.NUMBER),
            Field.optional("color", "the colour of a boss bar: yellow (default), pink, blue, red, green, purple or white"),
            Field.optional("overlay", "progress or notched_6, notched_10, notched_12, notched_20"),
            Field.optional("progress", "how full a boss bar is: 0.0 to 1.0, drain or fill (default: full; a countdown drains it)").of(FieldKind.NUMBER),
            Field.optional("after", "how long it waits after the animations it plays together with have begun, e.g. 800ms"),
            Field.optional("wait", "the next action waits until it is over (default true); false: an animation at another place plays at the same time").of(FieldKind.BOOLEAN),
            Field.optional("to", "who sees it: player (default), server for everybody on their server, or everyone").offering(FieldOffer.of("player", "Only this player", "server", "Everybody on their server", "everyone", "Everybody")),
            Field.optional("view_permission", "only players with this permission see it"),
            Field.optional("if-busy", "when another animation or title is shown there: replace it (default), wait until it is over, or skip this one").offering(FieldOffer.of(
               "replace", "Take its place", "wait", "Wait for its turn", "skip", "Do not show it"))
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseAnimation(fields, parameters, proxyWide, at, problems)).withPreview("animation", true)
         .shown("Animation", "Moves a text on the action bar, as a title, as a subtitle or on a boss bar.")
         .withExample("- type: animation\n  show: title\n  text: \"<gold><b>TOURNAMENT</b></gold>\"\n  in: unfold\n  while: shine\n  stay: 4s"));
      builder.add(new Type("sound", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("sound", "Minecraft sound id, e.g. ui.toast.in").inSummary(),
            Field.optional("volume", "0.0 to 10.0 (default 1.0)").of(FieldKind.NUMBER),
            Field.optional("pitch", "0.0 to 4.0 (default 1.0)").of(FieldKind.NUMBER)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseSound(fields, at, problems)).withPreview("sound", true)
         .shown("Sound", "Plays a Minecraft sound to the player.")
         .withExample("- type: sound\n  sound: entity.player.levelup\n  volume: 0.8\n  pitch: 1.2").addressed());
      builder.add(new Type("set_var", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("name", "the variable: lower case letters, digits and _").inSummary(),
            Field.optional("value", "the value to store, or the number to add (placeholders allowed)").withPlaceholders().inSummary("= "),
            Field.optional("op", "set (default), add or remove").offering(FieldOffer.SET_ADD_REMOVE)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseSetVar(fields, parameters, at, problems))
         .shown("Set a variable", "Stores a value for the player under a name, adds to a number, or removes it. Conditions and placeholders can read it later.")
         .withExample("- type: set_var\n  name: visits\n  op: add\n  value: 1").addressed());
      builder.add(new Type("connect", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("server", "the backend server to send the player to (placeholders allowed), or several, separated by commas").withPlaceholders().of(FieldKind.STRING_LIST).inSummary("-> ").offering(FieldOffer.SERVERS),
            Field.optional(ServerChoice.PICK, "which of several servers comes first: first, fewest or random").offering(FieldOffer.PICK)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseConnect(fields, parameters, at, problems))
         .shown("Send to a server", "Sends the player to a backend server, or to one of several. It fails when the server is unknown, down or refuses the player, so on_failure can tell them.")
         .withExample("- type: connect\n  server: [lobby-1, lobby-2]\n  pick: fewest").addressed().awaited());
      builder.add(new Type("tablist", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.optional("header", "text above the player list").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("footer", "text below the player list").of(FieldKind.MULTILINE_TEXT).playerText(),
            Field.optional("clear", "removes the header and footer (true or false)").of(FieldKind.BOOLEAN)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseTablist(fields, parameters, at, problems))
         .shown("Tab list", "Sets the text above and below the player list (Tab), or removes it. A side you leave out stays as it is.")
         .withExample("- type: tablist\n  header: \"<gold>My Network\"\n  footer: \"<gray>You are on %server_name%\"").addressed());
      builder.add(new Type("clear_title", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(Field.optional("reset", "also forgets the fade times of earlier titles (true or false)").of(FieldKind.BOOLEAN)),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseClearTitle(fields, at, problems))
         .shown("Clear the title", "Removes the title the player sees now.")
         .withExample("- type: clear_title").addressed());
      builder.add(new Type("kick", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(Field.optional("message", "shown on the player's disconnect screen").of(FieldKind.MULTILINE_TEXT).playerText()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseKick(fields, parameters, at, problems))
         .shown("Kick", "Disconnects the player from the network with a message on their disconnect screen.")
         .withExample("- type: kick\n  message: \"<red>The network is closed for maintenance\"").addressed());
      builder.add(new Type("resource_pack", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("url", "http(s) address of the pack's .zip").inSummary(),
            Field.optional("hash", "the pack's SHA-1, 40 hex characters (lets the client cache it)"),
            Field.optional("required", "a player who declines is disconnected (true or false; privileged)").of(FieldKind.BOOLEAN),
            Field.optional("prompt", "text shown with the offer").of(FieldKind.MULTILINE_TEXT).playerText()
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseResourcePack(fields, parameters, at, problems))
         .shown("Resource pack", "Offers the player a resource pack. Their answer starts an 'A player answers a resource pack' trigger.")
         .withExample("- type: resource_pack\n  url: \"https://example.com/packs/network.zip\"\n  hash: 2fd4e1c67a2d28fced849ee1bb76e7391b93eb12\n  prompt: \"<gold>Our pack adds the custom items\"").addressed());
      builder.add(new Type("transfer", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("host", "the address of the other server (placeholders allowed)").withPlaceholders().inSummary("-> "),
            Field.optional("port", "its port (default 25565)").of(FieldKind.NUMBER)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseTransfer(fields, parameters, at, problems))
         .shown("Transfer to another address", "Moves the player to a server outside this proxy (Minecraft 1.20.5 and newer). The other server must accept transfers.")
         .withExample("- type: transfer\n  host: play.example.net\n  port: 25565").addressed());
      builder.add(new Type("run_trigger", EnumSet.of(Scope.COMMAND, Scope.TRIGGER),
         List.of(Field.required("trigger", "the name of the trigger to start").inSummary("-> ")),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseRunTrigger(fields, at, problems)).withPreview("trigger", false)
         .shown("Start a trigger", "Starts another trigger, one that listens to the chain event, for the same player.")
         .withExample("- type: run_trigger\n  trigger: show-rules"));
      builder.add(new Type("run_random", EnumSet.of(Scope.COMMAND, Scope.TRIGGER),
         List.of(
            Field.required("triggers", "two or more trigger names; one of them is started").of(FieldKind.STRING_LIST).inSummary("-> one of "),
            Field.optional("weights", "one whole number per trigger: how likely each is (default: all equal)").of(FieldKind.STRING_LIST)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseRunRandom(fields, at, problems)).withPreview("trigger", false)
         .shown("Start a random trigger", "Starts one of several triggers that listen to the chain event, picked at random each time; weights make some more likely.")
         .withExample("- type: run_random\n  triggers: [gift-coins, gift-key, gift-title]\n  weights: [6, 3, 1]"));
      builder.add(new Type("console_command", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(Field.required("command", "console command text (no leading '/')").withPlaceholders().inSummary()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseCommand(fields, parameters, true, proxyWide, at, problems)).withPreview("command", false)
         .shown("Console command", "Runs a command as the proxy console.")
         .withExample("- type: console_command\n  command: \"send %player_name% lobby\"").awaited());
      builder.add(new Type("player_command", EnumSet.of(Scope.COMMAND, Scope.TRIGGER, Scope.PROXY_TRIGGER),
         List.of(
            Field.required("command", "command the player runs").withPlaceholders().inSummary(),
            Field.optional("runs-on", "velocity (default) or backend")
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> ActionParser.parseCommand(fields, parameters, false, proxyWide, at, problems)).withPreview("command", false)
         .shown("Player command", "Makes the player run a command, on the proxy or on the backend server they are on.")
         .withExample("- type: player_command\n  command: \"spawn\"\n  runs-on: velocity").addressed().awaited());
      PlainParser.register(builder);
      FlowParser.register(builder);
      ScreenParser.register(builder);
   }

   /**
    * The one-line summary of an action entry for list views: the values of the type's summary fields, each after its
    * prefix, joined with " / ". Empty for an unknown type or one without summary fields.
    */
   public String summarise(String type, Map<String, ?> entry, java.util.function.Function<Object, String> scalar) {
      Type registered = this.find(type);
      if (registered == null || entry == null) {
         return "";
      }

      List<String> parts = new ArrayList<>();
      for (Field field : registered.fields()) {
         Object value = entry.get(field.key());
         if (field.summary() != null && value != null) {
            parts.add(field.summary() + (field.kind() == FieldKind.STRING_LIST && value instanceof List<?> list ? list.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")) : scalar.apply(value)));
         }
      }

      return String.join(" / ", parts);
   }

   /** The keys of a type's player-visible text fields, in field order; empty for an unknown type. */
   public List<String> formattedKeys(String type) {
      Type registered = this.find(type);
      if (registered == null) {
         return List.of();
      }

      return registered.fields().stream().filter(Field::formatted).map(Field::key).toList();
   }

   /** The type with this id, whatever the case/separators, or null when it is not registered. */
   public Type find(String id) {
      return id == null ? null : this.types.get(normalise(id));
   }

   public boolean isKnown(String id) {
      return find(id) != null;
   }

   /** The registered type ids valid in {@code scope}, in registration order. */
   public List<String> types(Scope scope) {
      List<String> ids = new ArrayList<>();
      for (Type type : this.types.values()) {
         if (type.scopes().contains(scope)) {
            ids.add(type.id());
         }
      }

      return List.copyOf(ids);
   }

   /** The fields of a type (empty when unknown or a bare delay), in form order; never includes {@code type}. */
   public List<Field> fieldsOf(String id) {
      Type type = find(id);
      return type == null ? List.of() : type.fields();
   }

   /** The preview classification of an action type id, including the bare {@code delay} step; unknown ids are {@link Preview#OTHER}. */
   public Preview previewOf(String id) {
      if (DELAY.equals(id)) {
         return DELAY_PREVIEW;
      }

      Type type = this.find(id);
      return type == null ? Preview.OTHER : type.preview();
   }

   /** The value kind of a field key; one key keeps one meaning across types. Unknown keys read as plain text. */
   public FieldKind kindOf(String key) {
      for (Type type : this.types.values()) {
         for (Field field : type.fields()) {
            if (field.key().equals(key)) {
               return field.kind();
            }
         }
      }

      return FieldKind.STRING;
   }

   /** Every field key any registered type may use, so the editor can tell a known field from a foreign one. */
   public Set<String> allFieldKeys() {
      Set<String> keys = new LinkedHashSet<>();
      for (Type type : this.types.values()) {
         for (Field field : type.fields()) {
            keys.add(field.key());
         }
      }

      return keys;
   }

   /** Normalises an id the way {@link ActionParser} does (case-insensitive, '-'/' ' for '_'). */
   public static String normalise(String id) {
      return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
   }
}
