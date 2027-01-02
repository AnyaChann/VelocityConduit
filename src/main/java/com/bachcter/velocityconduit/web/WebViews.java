package com.bachcter.velocityconduit.web;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorFeedback;
import com.bachcter.velocityconduit.editor.FlowPreview;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Read-only presentation DTOs (M10a design D6, §5). Each maps an existing {@link EditorBrowser} view 1:1 onto plain
 * maps for {@link Json}; no field is derived by re-parsing or re-validating, so the adapter cannot drift from the
 * shared core. Previews are inert: this class only formats values the loader already produced and never runs an action.
 */
public final class WebViews {
   private WebViews() {
   }

   /** A list page: the summaries, whether the actor may edit, and the pagination window. */
   public static Map<String, Object> listing(EditorBrowser.Listing listing) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(listing.kind()));
      out.put("query", listing.query());
      out.put("canEdit", listing.canEdit());
      out.put("page", listing.page().page());
      out.put("pageSize", listing.page().pageSize());
      out.put("pages", listing.page().pages());
      out.put("total", listing.page().total());
      List<Map<String, Object>> items = new ArrayList<>();
      for (DefinitionEntry entry : listing.page().items()) {
         items.add(summary(entry));
      }

      out.put("items", items);
      return out;
   }

   public static Map<String, Object> summary(DefinitionEntry entry) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(entry.kind()));
      out.put("name", entry.name());
      out.put("file", entry.file());
      out.put("origin", origin(entry));
      out.put("state", entry.state());
      out.put("enabled", entry.enabled());
      out.put("type", entry.type());
      out.put("summary", entry.summary());
      return out;
   }

   /** A definition's detail, plus (for a command sequence) its read-only action timeline with inert preview notes. */
   public static Map<String, Object> detail(EditorBrowser.Detail detail, EditorBrowser.ActionList actions) {
      return detail(detail, actions, null);
   }

   /**
    * M10 fix B: a definition's detail plus, for a command sequence or trigger, its read-only action rows, and, for a
    * non-sequence command, the guided command form the web form editor renders. Each value comes from the shared core;
    * nothing is derived by re-parsing.
    */
   public static Map<String, Object> detail(
      EditorBrowser.Detail detail, EditorBrowser.ActionList actions, EditorBrowser.CommandForm form
   ) {
      return detail(detail, actions, form, null);
   }

   /**
    * M10 add: a definition's detail plus, for a trigger, the event/scope settings form the web trigger editor renders.
    */
   public static Map<String, Object> detail(
      EditorBrowser.Detail detail,
      EditorBrowser.ActionList actions,
      EditorBrowser.CommandForm form,
      EditorBrowser.TriggerSettings trigger
   ) {
      Map<String, Object> out = summary(detail.entry());
      // A draft may change a live command's type before apply; the form is built from the draft and is authoritative
      // for the editor UI, so do not render a stale type badge from the loaded catalog entry.
      if (form != null) {
         out.put("type", form.type());
      }
      out.put("fields", fields(detail.fields()));
      out.put("textFormats", textFormats(detail.fields(), form));
      out.put("extraFields", fields(detail.extraFields()));
      out.put("canEdit", detail.canEdit());
      out.put("canEditHere", detail.canEditHere());
      out.put("actions", actions == null ? List.of() : actionRows(actions));
      out.put("form", form == null ? null : commandForm(form));
      out.put("trigger", trigger == null ? null : triggerSettings(trigger));
      return out;
   }

   /**
    * M10 add: the trigger event/scope settings form — the actor's current events and scope, the full event vocabulary,
    * which schema fields apply, and the current field values. Every value comes from the shared core, never the client.
    */
   public static Map<String, Object> triggerSettings(EditorBrowser.TriggerSettings settings) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("name", settings.entry() == null ? null : settings.entry().name());
      out.put("events", settings.events());
      out.put("scope", settings.scope());
      out.put("proxyWide", settings.proxyWide());
      out.put("options", settings.options());
      out.put("shownFields", settings.shownFields());
      out.put("hiddenFields", settings.hiddenFields());
      out.put("values", settings.values());
      out.put("thenTargets", settings.thenTargets());
      out.put("scopeWhen", settings.scopeWhen());
      out.put("eventContexts", settings.eventContexts());
      out.put("eventCapabilities", settings.eventCapabilities());
      out.put("conditionSchema", settings.conditionSchema());
      out.put("actionSlots", slots(settings.actionSlots()));
      out.put("dedicatedFields", settings.dedicatedFields());
      out.put("eventInfo", settings.eventInfo());

      List<Map<String, Object>> fieldSpecs = new ArrayList<>();
      for (var spec : settings.fieldSpecs()) {
         Map<String, Object> field = new LinkedHashMap<>();
         field.put("key", spec.key());
         field.put("label", spec.label());
         field.put("kind", spec.kind());
         field.put("placeholder", spec.placeholder());
         field.put("help", spec.help());
         field.put("group", spec.group());
         field.put("placement", spec.group().equals(com.bachcter.velocityconduit.editor.TriggerSchema.GROUP_AFTER_ACTIONS) ? "after-actions"
            : com.bachcter.velocityconduit.editor.TriggerSchema.EVENT_GROUPS.contains(spec.group()) ? "event" : "settings");
         field.put("groupHelp", com.bachcter.velocityconduit.editor.TriggerSchema.groupHelp(spec.group()));
         field.put("advanced", spec.advanced());
         field.put("required", spec.required());
         field.put("when", spec.when());
         List<Map<String, Object>> options = new ArrayList<>();
         for (var option : spec.options()) {
            Map<String, Object> choice = new LinkedHashMap<>();
            choice.put("value", option.value());
            choice.put("label", option.label());
            options.add(choice);
         }
         field.put("options", options);
         fieldSpecs.add(field);
      }
      out.put("fieldSpecs", fieldSpecs);
      return out;
   }

   /**
    * M10 fix B: the guided command form the web form editor renders — the type choices and, for each valid field of
    * the current type, its schema and current value. Editing posts to {@code /form} or {@code /field}.
    */
   public static Map<String, Object> commandForm(EditorBrowser.CommandForm form) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("type", form.type());
      out.put("types", form.types());
      List<Map<String, Object>> fields = new ArrayList<>();
      for (EditorBrowser.FormField spec : form.fields()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("key", spec.key());
         item.put("required", spec.required());
         item.put("help", spec.help());
         item.put("kind", spec.kind().name());
         if (spec.formatted()) item.put("formatted", true);
         spec.offer().describe(item);
         if (spec.common()) item.put("common", true);
         item.put("value", spec.value());
         if (spec.kind() == com.bachcter.velocityconduit.editor.schema.FieldKind.CONDITION_TREE) item.put("tree", form.conditions());
         fields.add(item);
      }

      out.put("fields", fields);
      out.put("conditionSchema", form.conditionSchema());
      out.put("actionSlots", slots(form.actionSlots()));
      out.put("extraFields", fields(form.extraFields()));
      out.put("inactiveFields", fields(form.inactiveFields()));
      List<Map<String, Object>> parameters = new ArrayList<>();
      for (EditorBrowser.ParameterRow parameter : form.parameters()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("name", parameter.name());
         item.put("type", parameter.type());
         item.put("optional", parameter.optional());
         parameters.add(item);
      }

      out.put("parameters", parameters);
      out.put("canEditHere", form.canEditHere());
      out.put("capabilities", form.capabilities());
      return out;
   }

   /**
    * M10c: the block editor view of a command's action list — the ordered rows, the action types valid here, and the
    * per-type field schema the frontend renders from. Every value comes from the shared {@link ActionSchema}, so the
    * browser cannot offer a field the parser would reject.
    */
   public static List<Map<String, Object>> slots(List<com.bachcter.velocityconduit.actions.ActionSlotRegistry.Slot> slots) {
      List<Map<String, Object>> out = new ArrayList<>();
      for (var slot : slots) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", slot.id());
         item.put("key", slot.key());
         item.put("label", slot.label());
         item.put("help", slot.help());
         item.put("required", slot.required());
         out.add(item);
      }

      return out;
   }

   public static Map<String, Object> actionList(EditorBrowser.ActionList list, ActionTypeRegistry registry) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("slot", list.slot());
      out.put("route", list.listRoute());
      out.put("type", list.commandType());
      out.put("canEdit", list.canEditHere());
      out.put("maxActions", com.bachcter.velocityconduit.actions.ActionParser.MAX_ACTIONS);
      out.put("types", list.types());
      // M43d: a list below a 'for_each' has a player, also in a trigger that runs for nobody
      List<String> all = new ArrayList<>(list.types());
      if (!list.typesInside().isEmpty()) {
         out.put("typesInside", list.typesInside());
         list.typesInside().stream().filter(type -> !all.contains(type)).forEach(all::add);
      }

      Map<String, Object> schemas = new LinkedHashMap<>();
      for (String type : all) {
         List<Map<String, Object>> specs = new ArrayList<>();
         for (FieldSpec spec : ActionSchema.fieldsOf(registry, type)) {
            Map<String, Object> field = new LinkedHashMap<>();
            field.put("key", spec.key());
            field.put("required", spec.required());
            field.put("help", spec.help());
            field.put("kind", spec.kind().name());
            if (spec.formatted()) field.put("formatted", true);
            if (ActionSchema.isCommon(registry, type, spec.key())) field.put("common", true);
            spec.offer().describe(field);
            specs.add(field);
         }

         schemas.put(type, specs);
      }

      out.put("schemas", schemas);
      out.put("typeInfo", typeInfo(all, registry));
      out.put("items", actionRows(list));
      return out;
   }

   /** M17c: the name and sentence of each type, as the Wiki reference shows them (registry text, translated by key). */
   static Map<String, Object> typeInfo(List<String> types, ActionTypeRegistry registry) {
      Map<String, Object> typeInfo = new LinkedHashMap<>();
      for (String type : types) {
         ActionTypeRegistry.Type registered = registry.find(type);
         if (registered != null && !registered.label().isEmpty()) {
            typeInfo.put(type, Map.of("label", registered.label(), "description", registered.description()));
         }
      }
      return typeInfo;
   }

   /** M36e: the action a line of a dry run is about, in what the page needs to draw it like a row of the editor. */
   public static Map<String, Object> tracedAction(EditorBrowser.ActionRow row, ActionTypeRegistry registry) {
      ActionTypeRegistry.Type registered = registry.find(row.type());
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("type", row.type());
      out.put("label", registered == null ? "" : registered.label());
      out.put("line", row.line());
      out.put("effect", row.effect());
      return out;
   }

   /** M44d: a condition a dry run cannot work out, for the person to say whether it holds. */
   public static Map<String, Object> ask(com.bachcter.velocityconduit.editor.DryRunConditions.Ask ask) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("key", ask.key());
      out.put("conditions", EditorBrowser.webValue(ask.condition()));
      if (ask.holds() != null) {
         out.put("holds", ask.holds());
      }
      return out;
   }

   /** M13F F4.2: the steps of a console_command; keys are the stored keys, the order is the run order. */
   public static Map<String, Object> stepList(EditorBrowser.StepList list) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("canEdit", list.canEditHere());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (EditorBrowser.StepRow row : list.steps()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("key", row.key());
         item.put("fields", row.fields());
         item.put("foreign", row.foreignFields());
         rows.add(item);
      }

      out.put("steps", rows);
      out.put("maxSteps", com.bachcter.velocityconduit.types.ConsoleCommandType.MAX_STEPS);
      out.put("fieldKeys", com.bachcter.velocityconduit.editor.StepLists.FIELDS);
      out.put("executesOn", List.of("console", "player"));
      out.put("runsOn", List.of("velocity", "backend"));
      return out;
   }

   /** M43c: the subcommands of a command and the other ways to type it, each with its actions. */
   public static Map<String, Object> partList(EditorBrowser.PartList list) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("line", list.line());
      out.put("acts", list.acts());
      out.put("canEdit", list.canEditHere());
      out.put("malformed", list.malformed());
      out.put("argumentTypes", com.bachcter.velocityconduit.types.CommandParameter.TYPES);
      out.put("ways", list.ways());
      out.put("own", list.own() == null ? null : partRow(list.own()));
      List<Map<String, Object>> parts = new ArrayList<>();
      list.parts().forEach(row -> parts.add(partRow(row)));
      out.put("parts", parts);
      return out;
   }

   private static Map<String, Object> partRow(EditorBrowser.PartRow row) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("part", row.part());
      item.put("name", row.name());
      item.put("line", row.line());
      item.put("arguments", row.parameters().stream().map(one -> Map.of("name", one.name(), "type", one.type(), "optional", one.optional())).toList());
      item.put("written", row.arguments());
      item.put("type", row.type());
      item.put("permission", row.permission());
      item.put("aliases", row.aliases());
      item.put("enabled", row.enabled());
      item.put("acts", row.acts());
      item.put("list", row.list());
      item.put("conditions", row.conditions());
      item.put("items", actionRows(row.actions()));
      Map<String, Object> handlers = new LinkedHashMap<>();
      row.handlers().forEach((key, actions) -> handlers.put(key, actionRows(actions)));
      item.put("handlers", handlers);
      item.put("foreign", row.foreignFields());
      return item;
   }

   /** M13F F4.3: the children of a command; {@code inactive} keys are preserved but ignored by the parser. */
   public static Map<String, Object> subcommandList(EditorBrowser.SubcommandList list, CommandTypeRegistry commandTypes) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("canEdit", list.canEditHere());
      out.put("malformed", list.malformed());
      out.put("types", list.types());
      // Per-type form fields from the shared CommandSchema. Its structured fields
      // (actions, to-run) are edited by the editors of their own.
      Map<String, Object> schemas = new LinkedHashMap<>();
      for (String type : list.types()) {
         List<Map<String, Object>> specs = new ArrayList<>();
         for (FieldSpec spec : com.bachcter.velocityconduit.editor.schema.CommandSchema.form(commandTypes, type).fields()) {
            if (spec.key().equals(com.bachcter.velocityconduit.editor.schema.CommandSchema.TYPE)) {
               continue;
            }

            Map<String, Object> field = new LinkedHashMap<>();
            field.put("key", spec.key());
            field.put("required", spec.required());
            field.put("help", spec.help());
            field.put("kind", spec.kind().name());
            field.put("structured", !spec.kind().textEditable());
            if (spec.formatted()) field.put("formatted", true);
            spec.offer().describe(field);
            specs.add(field);
         }

         schemas.put(type, specs);
      }

      out.put("schemas", schemas);
      List<Map<String, Object>> rows = new ArrayList<>();
      for (EditorBrowser.SubcommandRow row : list.children()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("name", row.name());
         item.put("type", row.type());
         item.put("fields", row.fields());
         item.put("inactive", row.inactive());
         item.put("foreign", row.foreignFields());
         rows.add(item);
      }

      out.put("children", rows);
      return out;
   }

   // ---- M15b: import plans --------------------------------------------------------------------------

   static Map<String, Object> textRow(com.bachcter.velocityconduit.i18n.Text text) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("message", text.english());
      out.put("text", text.toJson());
      return out;
   }

   private static Map<String, Object> feedbackRow(EditorFeedback feedback) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("level", feedback.level().name());
      item.put("definition", feedback.definition());
      item.put("where", feedback.route());
      item.put("detail", feedback.detail());
      if (feedback.text() != null) item.put("text", feedback.text().toJson());
      item.put("field", feedback.field());
      return item;
   }

   /** The import plan as the page shows it. Nothing here is a secret; the plan hash and tokens are never included. */
   public static Map<String, Object> importPlan(com.bachcter.velocityconduit.editor.ImportService.Plan plan) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("planId", plan.id());
      Map<String, Object> counts = new LinkedHashMap<>();
      counts.put("imported", plan.counts().imported());
      counts.put("replaced", plan.counts().replaced());
      counts.put("skipped", plan.counts().skipped());
      counts.put("privileged", plan.counts().privileged());
      counts.put("warnings", plan.counts().warnings());
      counts.put("invalid", plan.counts().invalid());
      out.put("counts", counts);
      out.put("privileged", plan.privileged());
      out.put("hasErrors", plan.hasErrors());
      out.put("canReview", plan.canReview());
      out.put("block", plan.block() == null ? null : textRow(plan.block()));
      List<Map<String, Object>> files = new ArrayList<>();
      for (com.bachcter.velocityconduit.editor.ImportService.FileChange file : plan.files()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("path", file.path());
         row.put("created", file.created());
         row.put("definitions", file.definitions());
         files.add(row);
      }
      out.put("files", files);
      List<Map<String, Object>> notes = new ArrayList<>();
      for (com.bachcter.velocityconduit.i18n.Text note : plan.fileNotes()) notes.add(textRow(note));
      for (com.bachcter.velocityconduit.i18n.Text note : plan.warnings()) notes.add(textRow(note));
      out.put("notes", notes);
      List<Map<String, Object>> problems = new ArrayList<>();
      for (EditorFeedback row : plan.problems()) problems.add(feedbackRow(row));
      for (EditorFeedback row : plan.warningRows()) problems.add(feedbackRow(row));
      out.put("problems", problems);
      List<Map<String, Object>> items = new ArrayList<>();
      for (com.bachcter.velocityconduit.editor.ImportService.Item item : plan.items()) {
         Map<String, Object> row = new LinkedHashMap<>();
         row.put("id", item.id());
         row.put("kind", item.kind() == com.bachcter.velocityconduit.editor.DraftTarget.Kind.COMMAND ? "command" : "trigger");
         row.put("name", item.name());
         row.put("source", item.source());
         row.put("status", item.status().name().toLowerCase(java.util.Locale.ROOT));
         row.put("action", item.action().name().toLowerCase(java.util.Locale.ROOT));
         row.put("targetName", item.targetName());
         row.put("privileged", item.privileged());
         row.put("accepted", item.accepted());
         row.put("type", item.type());
         row.put("command", item.command());
         row.put("actions", item.actions());
         List<Map<String, Object>> reasons = new ArrayList<>();
         for (com.bachcter.velocityconduit.i18n.Text reason : item.reasons()) reasons.add(textRow(reason));
         row.put("reasons", reasons);
         List<Map<String, Object>> errors = new ArrayList<>();
         for (com.bachcter.velocityconduit.i18n.Text error : item.errors()) errors.add(textRow(error));
         row.put("errors", errors);
         List<Map<String, Object>> rows = new ArrayList<>();
         for (EditorFeedback feedback : item.problems()) rows.add(feedbackRow(feedback));
         row.put("problems", rows);
         items.add(row);
      }
      out.put("items", items);
      return out;
   }

   /** M10c: a draft validation result, with the parser's messages kept verbatim and mapped to their definition. */
   public static Map<String, Object> validation(DraftValidator.Result result) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("ok", result.ok());
      out.put("errors", result.errors());
      out.put("warnings", result.warnings());
      List<Map<String, Object>> rows = new ArrayList<>();
      for (EditorFeedback feedback : result.feedback()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("level", feedback.level().name());
         item.put("file", feedback.file());
         item.put("definition", feedback.definition());
         item.put("where", feedback.route());
         item.put("detail", feedback.detail());
         if (feedback.text() != null) {
            item.put("text", feedback.text().toJson());
         }
         // M11-T2: structured identity alongside unchanged prose; null when unmappable.
         item.put("field", feedback.field());
         item.put("code", feedback.code());
         item.put("actionIndex", feedback.actionIndex());
         rows.add(item);
      }

      out.put("feedback", rows);
      return out;
   }

   public static Map<String, Object> draft(EditorBrowser.DraftView view) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(view.kind()));
      out.put("name", view.name());
      out.put("file", view.file());
      out.put("revision", view.revision());
      out.put("state", view.state());
      out.put("enabled", view.enabled());
      out.put("enabledChanged", view.enabledChanged());
      // M15c.5: true for a draft that came back from the journal after a restart, until it is edited again.
      out.put("restored", view.restored());
      // M44d: whether anything is left to save, to take back and to put back
      out.put("changed", view.changed());
      out.put("undo", view.undo());
      out.put("redo", view.redo());
      return out;
   }

   public static Map<String, Object> diff(EditorBrowser.DiffView view) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(view.kind()));
      out.put("name", view.name());
      out.put("file", view.file());
      out.put("revision", view.revision());
      out.putAll(diffBody(view.diff(), view.lineTexts()));
      return out;
   }

   /** M10d: the ordered semantic changes, the exact text diff and the counts, without any draft identity fields. */
   public static Map<String, Object> diffBody(DraftDiff.Diff diff, List<com.bachcter.velocityconduit.i18n.Text> lines) {
      Map<String, Object> out = new LinkedHashMap<>();
      List<Map<String, Object>> changes = new ArrayList<>();
      for (DraftDiff.Change change : diff.changes()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("kind", change.kind().name());
         item.put("path", change.path());
         item.put("before", change.before());
         item.put("after", change.after());
         item.put("beforeText", change.beforeText().toJson());
         item.put("afterText", change.afterText().toJson());
         changes.add(item);
      }

      out.put("changes", changes);
      out.put("summary", diff.summary());
      out.put("added", diff.added());
      out.put("removed", diff.removed());
      out.put("changed", diff.changed());
      out.put("lines", lines.stream().map(com.bachcter.velocityconduit.i18n.Text::english).toList());
      out.put("lineTexts", lines.stream().map(com.bachcter.velocityconduit.i18n.Text::toJson).toList());
      return out;
   }

   /**
    * M10d: the review step of the apply flow. The semantic diff, the exact text diff and the draft validation in one
    * read-only DTO, plus the target/origin and whether saving needs the extra confirmation. Nothing is derived by a
    * second validator: the diff and validation come straight from the shared core.
    */
   public static Map<String, Object> review(DraftSession draft, DraftValidator.Result validation, DraftDiff.Diff diff) {
      var target = draft.target();
      boolean defaultTarget = TargetPolicy.classify(target) == TargetPolicy.Source.DEFAULT;
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(target.kind()));
      out.put("name", target.name());
      out.put("file", target.sourceName());
      out.put("origin", TargetPolicy.classify(target).label());
      out.put("revision", draft.revision());
      out.put("state", draft.state().name());
      out.put("defaultTarget", defaultTarget);
      out.put("needsConfirmation", TargetPolicy.requiresConfirmation(target)
          || EditorBrowser.needsSecondConfirmation(draft, false));
      out.put("validation", validation(validation));
      out.put("diff", diffBody(diff, DraftDiff.texts(diff, 40)));
      return out;
   }

   public static Map<String, Object> flow(EditorBrowser.FlowView view) {
      FlowPreview.Preview preview = view.preview();
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kind(preview.kind()));
      out.put("name", preview.name());
      out.put("file", preview.file());
      out.put("revision", preview.revision());
      out.put("validated", preview.validated());
      List<Map<String, Object>> lines = new ArrayList<>();
      for (FlowPreview.Line line : preview.lines()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("depth", line.depth());
         item.put("text", line.text());
         item.put("message", line.message().toJson());
         item.put("result", line.result() == null ? null : line.result().name());
         lines.add(item);
      }

      out.put("lines", lines);
      out.put("warnings", preview.warnings());
      out.put("warningTexts", preview.warningTexts().stream().map(com.bachcter.velocityconduit.i18n.Text::toJson).toList());
      return out;
   }

   /**
    * M12c: one page of backing-up source groups for the recovery view. Every value comes from the shared
    * {@link BackupService}; the adapter never re-parses a backup name or resolves a path.
    */
   public static Map<String, Object> backupGroups(String kindDirectory, Page<BackupService.Group> page) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kindDirectory);
      out.put("page", page.page());
      out.put("pageSize", page.pageSize());
      out.put("pages", page.pages());
      out.put("total", page.total());
      List<Map<String, Object>> groups = new ArrayList<>();
      for (BackupService.Group group : page.items()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("kind", group.kind().directory());
         item.put("targetName", group.targetName());
         item.put("targetPath", group.targetPath());
         item.put("targetExists", group.targetExists());
         item.put("count", group.count());
         item.put("newest", group.newest() == null ? null : group.newest().toEpochMilli());
         groups.add(item);
      }

      out.put("groups", groups);
      return out;
   }

   /** A paginated, globally ordered history of snapshots for one source kind. */
   public static Map<String, Object> backupHistory(String kindDirectory, Page<BackupService.Backup> page) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kindDirectory);
      out.put("page", page.page());
      out.put("pageSize", page.pageSize());
      out.put("pages", page.pages());
      out.put("total", page.total());
      List<Map<String, Object>> snapshots = new ArrayList<>();
      for (BackupService.Backup backup : page.items()) {
         snapshots.add(backup(backup));
      }

      out.put("snapshots", snapshots);
      return out;
   }

   /** M12c: one page of snapshots for a single source, newest first. */
   public static Map<String, Object> backupPage(String kindDirectory, String targetName, Page<BackupService.Backup> page) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("kind", kindDirectory);
      out.put("targetName", targetName);
      out.put("page", page.page());
      out.put("pageSize", page.pageSize());
      out.put("pages", page.pages());
      out.put("total", page.total());
      List<Map<String, Object>> backups = new ArrayList<>();
      for (BackupService.Backup backup : page.items()) {
         backups.add(backup(backup));
      }

      out.put("backups", backups);
      return out;
   }

   public static Map<String, Object> backup(BackupService.Backup backup) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("id", backup.id());
      out.put("kind", backup.kind().directory());
      out.put("targetName", backup.targetName());
      out.put("targetPath", backup.targetPath());
      out.put("timestamp", backup.timestamp() == null ? null : backup.timestamp().toEpochMilli());
      out.put("sizeBytes", backup.sizeBytes());
      out.put("targetExists", backup.targetExists());
      out.put("restorable", backup.restorable());
      out.put("unavailableReason", backup.unavailableReason());
      out.put("unavailableText", backup.unavailableText() == null ? null : backup.unavailableText().toJson());
      out.put("protectedSnapshot", backup.protectedSnapshot());
      return out;
   }

   /**
    * M12c: the read-only preview of one snapshot — operation, fingerprints, the bounded current→snapshot line diff and
    * the validation of the exact snapshot bytes in the current full configuration. Selecting a backup only reads; no
    * value here implies a write.
    */
   public static Map<String, Object> backupPreview(BackupService.Preview preview) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("backup", backup(preview.backup()));
      out.put("operation", preview.operation() == null ? null : preview.operation().name().toLowerCase(Locale.ROOT));
      out.put("snapshotFingerprint", preview.snapshotFingerprint());
      out.put("targetFingerprint", preview.targetFingerprint());
      out.put("privileged", preview.privileged());
      out.put("diffTruncated", preview.diffTruncated());
      out.put("diffUnavailable", preview.diffUnavailable());
      out.put("added", preview.added());
      out.put("removed", preview.removed());
      out.put("wouldBeAccepted", preview.wouldBeAccepted());
      List<Map<String, Object>> diff = new ArrayList<>();
      for (BackupService.DiffLine line : preview.diff()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("op", String.valueOf(line.op()));
         item.put("text", line.text());
         diff.add(item);
      }

      out.put("diff", diff);
      out.put("validation", problems(preview.validation(), preview.feedback()));
      return out;
   }

   /**
    * M12c: presents the full validation decision while reporting only warnings relevant to this snapshot. Keep the
    * original Problems.Entry for display so diagnostic locations and messages stay exact.
    */
   private static Map<String, Object> problems(
      com.bachcter.velocityconduit.util.Problems problems, List<EditorFeedback> contextualFeedback
   ) {
      Map<String, Object> out = new LinkedHashMap<>();
      com.bachcter.velocityconduit.util.Problems source = problems == null ? new com.bachcter.velocityconduit.util.Problems() : problems;
      List<EditorFeedback> visible = contextualFeedback == null ? EditorFeedback.from(source) : contextualFeedback;
      Set<EditorFeedback> visibleSet = new HashSet<>(visible);
      int visibleWarnings = (int)visible.stream().filter(row -> row.level() == com.bachcter.velocityconduit.util.Problems.Level.WARN).count();

      out.put("ok", !source.hasErrors());
      out.put("errors", source.errors());
      out.put("warnings", visibleWarnings);
      List<Map<String, Object>> rows = new ArrayList<>();
      for (com.bachcter.velocityconduit.util.Problems.Entry entry : source.entries()) {
         if (!visibleSet.contains(EditorFeedback.from(entry))) continue;
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("level", entry.level().name());
         item.put("where", entry.where());
         item.put("detail", entry.message());
         if (entry.text() != null) {
            item.put("text", entry.text().toJson());
         }
         rows.add(item);
      }

      out.put("feedback", rows);
      return out;
   }

   public static Map<String, Object> failure(String message) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("message", message);
      return out;
   }

   /** {@code message} stays the English text (older pages, logs); {@code text} lets the page translate it. */
   public static Map<String, Object> failure(com.bachcter.velocityconduit.i18n.Text text) {
      Map<String, Object> out = failure(text.english());
      out.put("text", text.toJson());
      return out;
   }

   /**
    * The definition's source class (M10a design D2, M10c): {@code default} for the shipped built-in file, {@code editor}
    * for editor-managed {@code _*.yml}, {@code manual} for everything else. Delegates to the shared core policy so the
    * web adapter cannot drift from chat/console.
    */
   public static String origin(DefinitionEntry entry) {
      return entry.origin();
   }

   /** Server-owned format metadata for top-level text fields and non-sequence command forms. */
   private static Map<String, Object> textFormats(List<EditorBrowser.Field> fields, EditorBrowser.CommandForm form) {
      Map<String, String> values = new LinkedHashMap<>();
      for (EditorBrowser.Field field : fields) {
         if (field != null && List.of("message", "title", "subtitle").contains(field.key())) {
            values.put(field.key(), field.value());
         }
      }
      if (form != null) {
         for (EditorBrowser.FormField field : form.fields()) {
            if (field != null && List.of("message", "title", "subtitle").contains(field.key())) {
               values.put(field.key(), field.value());
            }
         }
      }
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<String, String> entry : values.entrySet()) {
         if (entry.getValue() == null) continue;
         MessageFormatParser.Detection detection = MessageFormatParser.detect(entry.getValue());
         Map<String, Object> format = new LinkedHashMap<>();
         format.put("format", detection.format().name());
         format.put("valid", detection.valid());
         if (detection.message() != null) {
            format.put("message", detection.message());
            format.put("text", detection.text().toJson());
         }
         out.put(entry.getKey(), format);
      }
      return out;
   }

   /** The ordered action rows, each with an explicit inert preview label; commands/console steps are never simulated. */
   public static List<Map<String, Object>> actionRows(EditorBrowser.ActionList list) {
      return actionRows(list.entries());
   }

   static List<Map<String, Object>> actionRows(List<EditorBrowser.ActionRow> entries) {
      List<Map<String, Object>> rows = new ArrayList<>();
      for (EditorBrowser.ActionRow row : entries) {
         rows.add(action(row));
      }

      return rows;
   }

   /** A read-only action row with an explicit preview label; commands/console steps are never simulated. */
   private static Map<String, Object> action(EditorBrowser.ActionRow row) {
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("index", row.index());
      out.put("type", row.type());
      out.put("summary", row.summary());
      out.put("line", row.line());
      out.put("fields", row.fields());
      out.put("foreignFields", row.foreignFields());
      if (!row.conditions().isEmpty()) {
         out.put("conditions", row.conditions());
      }

      if (!row.pieces().isEmpty()) { // the items of a menu and the parts of a dialog, as they are written
         out.put("pieces", row.pieces());
      }

      if (!row.parts().isEmpty()) {
         List<Map<String, Object>> parts = new ArrayList<>();
         for (EditorBrowser.RowPart part : row.parts()) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("key", part.key());
            one.put("path", part.path());
            if (part.number() > 0) one.put("number", part.number());
            if (part.conditions() != null) one.put("conditions", part.conditions());
            if (!part.weight().isEmpty()) one.put("weight", part.weight());
            one.put("there", part.there());
            one.put("items", actionRows(part.rows()));
            parts.add(one);
         }

         out.put("parts", parts);
      }

      // The classification comes from the action type's registered preview, carried on the row.
      out.put("effect", row.effect());
      out.put("result", row.renderable() ? "STATIC" : "NOT_SIMULATED");
      out.put("previewMode", row.renderable() ? "rendered" : "raw");
      Map<String, Object> textFormats = new LinkedHashMap<>();
      // The action type names its player-visible text fields; the row carries them from the registry.
      for (String key : row.textFields()) {
         String value = row.fields().get(key);
         if (value == null) continue;
         MessageFormatParser.Detection detection = MessageFormatParser.detect(value);
         Map<String, Object> format = new LinkedHashMap<>();
         format.put("format", detection.format().name());
         format.put("valid", detection.valid());
         if (detection.message() != null) {
            format.put("message", detection.message());
            format.put("text", detection.text().toJson());
         }
         textFormats.put(key, format);
      }
      out.put("textFormats", textFormats);
      return out;
   }

   private static List<Map<String, Object>> fields(List<EditorBrowser.Field> fields) {
      List<Map<String, Object>> out = new ArrayList<>();
      for (EditorBrowser.Field field : fields) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("key", field.key());
         item.put("value", field.value());
         out.add(item);
      }

      return out;
   }

   private static String kind(com.bachcter.velocityconduit.editor.DraftTarget.Kind kind) {
      return kind.name().toLowerCase(Locale.ROOT);
   }
}
