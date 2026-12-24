package com.bachcter.velocityconduit.util;

/**
 * Structured identity for one validation problem. It is carried next to the original
 * human-readable message on a {@link Problems.Entry} so a presentation layer can map a
 * problem to the exact field without guessing from English prose. The parser stays the
 * authority: this only adds identity where the source already knows it.
 *
 * <p>Producers fill only what they know at the call site. {@code file} and
 * {@code definition} are derived later from the entry's {@code where} prefix and stay
 * {@code null} here. {@code severity} and {@code detail} are filled by {@link Problems}
 * when the entry is recorded, and {@code detail} is the original message verbatim.
 *
 * <p>{@code fieldPath} is a dotted path. A top-level configuration field uses its bare
 * key ({@code command}, {@code message}, {@code to-run}, {@code on}, {@code scope},
 * {@code every}). A field inside an action list uses {@code actions.<index>.<key>} where
 * {@code index} is the one-based action position, the same number the {@code " > action N"}
 * route and the editor's {@code action-block-N} use. {@code actionIndex} carries that same
 * one-based number on its own; both are {@code null} for a problem that is not inside an
 * action list. An unmappable problem carries {@code fieldPath == null} so a consumer never
 * marks an arbitrary input.
 */
public record Diagnostic(
   Severity severity,
   String code,
   String file,
   String definition,
   Kind kind,
   Integer actionIndex,
   String fieldPath,
   String detail
) {
   /** The severity of a diagnostic; mirrors {@link Problems.Level}. */
   public enum Severity {
      ERROR,
      WARN
   }

   /** Which definition kind the field belongs to, when the producer knows it. */
   public enum Kind {
      COMMAND,
      TRIGGER
   }

   /**
    * A diagnostic with the identity known at the producer call site. {@code severity},
    * {@code file}, {@code definition} and {@code detail} are filled in by {@link Problems}
    * (or, for file/definition, by the presentation layer).
    */
   public static Diagnostic of(String code, String fieldPath, Integer actionIndex, Kind kind) {
      return new Diagnostic(null, code, null, null, kind, actionIndex, fieldPath, null);
   }

   /** A diagnostic for a top-level field of either kind. */
   public static Diagnostic field(String code, String fieldPath) {
      return of(code, fieldPath, null, null);
   }

   /** A diagnostic for a top-level field of a command definition. */
   public static Diagnostic command(String code, String fieldPath) {
      return of(code, fieldPath, null, Kind.COMMAND);
   }

   /** A diagnostic for a top-level field of a trigger definition. */
   public static Diagnostic trigger(String code, String fieldPath) {
      return of(code, fieldPath, null, Kind.TRIGGER);
   }

   Diagnostic withSeverity(Severity severity) {
      return new Diagnostic(severity, this.code, this.file, this.definition, this.kind, this.actionIndex, this.fieldPath, this.detail);
   }

   Diagnostic withDetail(String detail) {
      return new Diagnostic(this.severity, this.code, this.file, this.definition, this.kind, this.actionIndex, this.fieldPath, detail);
   }

   /** Fills the definition-level location parsed from the entry's {@code where} prefix (used by the DTO layer). */
   public Diagnostic withLocation(String file, String definition) {
      return new Diagnostic(this.severity, this.code, file, definition, this.kind, this.actionIndex, this.fieldPath, this.detail);
   }

   /** Stable diagnostic codes. Codes are part of the identity a consumer can rely on and must not change silently. */
   public static final class Codes {
      private Codes() {
      }

      // A problem inside a nested step or child that had no structured identity of its own: addressed by its location.
      public static final String NESTED_INVALID = "node.invalid";
      // Subcommand aliases are read but ignored by the parser.
      public static final String SUBCOMMAND_ALIASES_IGNORED = "subcommand.aliases_ignored";

      // Field readers (CommandValidator / ActionParser)
      public static final String FIELD_MISSING = "field.missing";
      public static final String FIELD_EMPTY = "field.empty";
      public static final String FIELD_NOT_TEXT = "field.not_text";
      public static final String FIELD_NOT_LIST = "field.not_list";
      public static final String FIELD_NOT_SECTION = "field.not_section";
      public static final String FIELD_INVALID_BOOLEAN = "field.invalid_boolean";
      public static final String FIELD_INVALID_VALUE = "field.invalid_value";
      public static final String FIELD_INVALID_DURATION = "field.invalid_duration";
      public static final String FIELD_INVALID_NAME = "field.invalid_name";
      public static final String FIELD_INVALID_SOUND = "field.invalid_sound";
      public static final String FIELD_SUSPECT_SOUND = "field.suspect_sound";
      public static final String FIELD_INVALID_ALIAS = "field.invalid_alias";
      public static final String FIELD_UNKNOWN = "field.unknown";

      // Command line
      public static final String COMMAND_UNBALANCED_BRACKETS = "command.unbalanced_brackets";
      public static final String COMMAND_INVALID_PARAMETER = "command.invalid_parameter";
      public static final String COMMAND_INVALID_PARAMETER_NAME = "command.invalid_parameter_name";
      public static final String COMMAND_DUPLICATE_PARAMETER = "command.duplicate_parameter";
      public static final String COMMAND_PARAMETER_ORDER = "command.parameter_order";
      public static final String COMMAND_NAME_MISMATCH = "command.name_mismatch";
      public static final String COMMAND_EXTRA_WORDS = "command.extra_words";
      public static final String COMMAND_MISSING_PARAMETER = "command.missing_parameter";

      // Placeholders
      public static final String PLACEHOLDER_REQUIRES_PLAYER = "placeholder.requires_player";
      public static final String PLACEHOLDER_UNKNOWN = "placeholder.unknown";
      /** M17g: a value only some events fill, used in a trigger none of whose events fills it. */
      public static final String PLACEHOLDER_WRONG_EVENT = "placeholder.wrong_event";
      /** M27c: a value from a player that may hold a space, in a line the proxy console runs. */
      public static final String PLACEHOLDER_CONSOLE_SPACE = "placeholder.console_space";

      // Action lists
      public static final String ACTIONS_EMPTY = "actions.empty";
      public static final String ACTIONS_ONLY_DELAYS = "actions.only_delays";
      public static final String ACTION_NOT_SECTION = "action.not_section";
      public static final String ACTION_DELAY_AND_TYPE = "action.delay_and_type";
      public static final String ACTION_MISSING_TYPE = "action.missing_type";
      public static final String ACTION_INVALID_TYPE = "action.invalid_type";
      public static final String ACTION_TYPE_SCOPE = "action.type_scope";
      public static final String ACTION_TYPE_NEEDS_PLAYER = "action.type_needs_player";
      public static final String ACTION_NEEDS_TITLE = "action.needs_title";
      public static final String ACTION_TRAILING_DELAY = "action.trailing_delay";

      // Trigger fields
      /** A definition uses something that needs an integration which is not installed or switched off (warning). */
      public static final String INTEGRATION_UNAVAILABLE = "integration.unavailable";
      /** ... installed, but in a shape this plugin cannot read (warning). */
      public static final String INTEGRATION_INCOMPATIBLE = "integration.incompatible";
      /** ... switched off after repeated errors (warning). */
      public static final String INTEGRATION_FAILED = "integration.failed";
      public static final String TRIGGER_MISSING_ON = "trigger.missing_on";
      public static final String TRIGGER_EMPTY_ON = "trigger.empty_on";
      public static final String TRIGGER_INVALID_ON = "trigger.invalid_on";
      public static final String TRIGGER_INVALID_SCOPE = "trigger.invalid_scope";
      public static final String TRIGGER_SCOPE_SCHEDULE = "trigger.scope_schedule";
      public static final String TRIGGER_SCOPE_IGNORED = "trigger.scope_ignored";
      public static final String TRIGGER_MISSING_EVERY = "trigger.missing_every";
      public static final String TRIGGER_INVALID_EVERY = "trigger.invalid_every";
      public static final String TRIGGER_EVERY_RANGE = "trigger.every_range";
      public static final String TRIGGER_EVERY_IGNORED = "trigger.every_ignored";
      public static final String TRIGGER_INVALID_START = "trigger.invalid_start";
      public static final String TRIGGER_START_IGNORED = "trigger.start_ignored";
      public static final String TRIGGER_INVALID_MAX_TIMES = "trigger.invalid_max_times";
      public static final String TRIGGER_ONCE_AND_MAX_TIMES = "trigger.once_and_max_times";
      public static final String TRIGGER_INVALID_COOLDOWN = "trigger.invalid_cooldown";
      public static final String TRIGGER_UNKNOWN_FIELD = "trigger.unknown_field";
      public static final String TRIGGER_PROXY_CONDITIONS_SCOPE = "trigger.proxy_conditions_scope";
      public static final String TRIGGER_CONDITIONS_REQUIRE_PLAYER = "trigger.conditions_require_player";
      public static final String TRIGGER_PER_PLAYER_FIELD = "trigger.per_player_field";
      public static final String TRIGGER_THEN_REQUIRES_PLAYER = "trigger.then_requires_player";
      public static final String TRIGGER_PROXY_SINGLE_EVENT = "trigger.proxy_single_event";
      public static final String TRIGGER_STANDALONE_EVENT = "trigger.standalone_event";
      public static final String TRIGGER_MISSING_CONDITIONS = "trigger.missing_conditions";

      // Schedule fields
      public static final String SCHEDULE_MISSING_AT = "schedule.missing_at";
      public static final String SCHEDULE_EMPTY_AT = "schedule.empty_at";
      public static final String SCHEDULE_INVALID_TIME = "schedule.invalid_time";
      public static final String SCHEDULE_DUPLICATE_TIME = "schedule.duplicate_time";
      public static final String SCHEDULE_FIELD_IGNORED = "schedule.field_ignored";
      public static final String SCHEDULE_EMPTY_DAYS = "schedule.empty_days";
      public static final String SCHEDULE_INVALID_DAY = "schedule.invalid_day";
      public static final String SCHEDULE_INVALID_TIMEZONE = "schedule.invalid_timezone";
      public static final String SCHEDULE_UNKNOWN_TIMEZONE = "schedule.unknown_timezone";
   }
}
