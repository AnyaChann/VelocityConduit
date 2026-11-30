package com.bachcter.velocityconduit.addon;

import com.bachcter.velocityconduit.api.CommandInfo;
import com.bachcter.velocityconduit.api.IntegrationInfo;
import com.bachcter.velocityconduit.api.RunRecord;
import com.bachcter.velocityconduit.api.RunResult;
import com.bachcter.velocityconduit.api.TriggerInfo;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.types.BaseCommand;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * M32a: immutable copies of the internal definitions, integration reports and history lines, as the API's read-only
 * views. Nothing here holds a reference to a live internal object.
 */
final class ApiViews {
   private ApiViews() {
   }

   record Command(String name, List<String> aliases, String type, Optional<String> permission, List<String> subcommands, String file)
      implements CommandInfo {
   }

   record TriggerView(String name, List<String> events, boolean proxyWide, String file) implements TriggerInfo {
   }

   record Integration(String id, String displayName, Kind kind, State state, String version, String reason, long errors)
      implements IntegrationInfo {
   }

   record Run(
      Instant first, Instant last, int count, String trigger, Optional<UUID> playerId, Optional<String> playerName, String event,
      Outcome outcome, Optional<String> reasonCode, Optional<String> reason
   ) implements RunRecord {
   }

   record Result(Status status, Optional<String> reasonCode, Optional<String> reason) implements RunResult {
   }

   /** M32b: what a run another plugin asked for did. */
   static RunResult result(com.bachcter.velocityconduit.triggers.TriggerManager.ExternalStatus status, com.bachcter.velocityconduit.i18n.Text reason) {
      return new Result(
         RunResult.Status.valueOf(status.name()),
         reason == null || reason.isRaw() ? Optional.empty() : Optional.ofNullable(reason.key()),
         reason == null ? Optional.empty() : Optional.of(reason.english())
      );
   }

   static CommandInfo command(BaseCommand command, List<BaseCommand> children) {
      List<String> subcommands = new ArrayList<>();
      for (BaseCommand child : children == null ? List.<BaseCommand>of() : children) {
         subcommands.add(child.name);
      }

      return new Command(
         command.name,
         command.aliases == null ? List.of() : List.copyOf(command.aliases),
         command.typeId() == null ? "" : command.typeId(),
         Optional.ofNullable(command.permission).filter(permission -> !permission.isBlank()),
         List.copyOf(subcommands),
         command.file() == null ? "" : command.file()
      );
   }

   static TriggerInfo trigger(Trigger trigger) {
      List<String> events = new ArrayList<>();
      for (TriggerType type : trigger.on()) {
         events.add(type.id);
      }

      return new TriggerView(trigger.name(), List.copyOf(events), trigger.proxyWide(), trigger.file() == null ? "" : trigger.file());
   }

   static IntegrationInfo integration(IntegrationReport report) {
      return new Integration(
         report.id(),
         report.displayName(),
         IntegrationInfo.Kind.valueOf(report.kind().name()),
         IntegrationInfo.State.valueOf(report.state().name()),
         report.version() == null ? "" : report.version(),
         report.reason() == null ? "" : report.reason(),
         report.errors()
      );
   }

   static RunRecord run(RunHistory.Entry entry) {
      boolean hasReason = entry.detail() != null;
      return new Run(
         Instant.ofEpochMilli(entry.first()),
         Instant.ofEpochMilli(entry.last()),
         entry.count(),
         entry.trigger(),
         Optional.ofNullable(entry.playerId()),
         Optional.ofNullable(entry.player()),
         entry.event(),
         RunRecord.Outcome.valueOf(entry.outcome().name()),
         hasReason && !entry.detail().isRaw() ? Optional.ofNullable(entry.detail().key()) : Optional.empty(),
         hasReason ? Optional.of(entry.detail().english()) : Optional.empty()
      );
   }
}
