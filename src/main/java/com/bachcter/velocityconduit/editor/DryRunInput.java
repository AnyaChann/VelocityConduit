package com.bachcter.velocityconduit.editor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * M9-F2 S3: parses the <b>hypothetical</b> facts an admin types for a contextual dry run into a
 * {@link DryRunContext}. It is pure logic and touches nothing outside its argument: no proxy, no file, no draft and
 * no state. A fact that was not supplied stays absent in the built context, so the dry run reports {@code UNKNOWN}
 * for it instead of guessing.
 *
 * <p>The grammar is a flat sequence of {@code key value} pairs, for example
 * {@code server lobby player Admin permission vc.welcome}. A repeated {@code permission} adds another node;
 * {@code permission none} marks the permission fact as known-to-be-empty. An unknown key, a missing value or a
 * malformed number is collected as a problem and the caller shows it instead of running the trace.
 *
 * <p>M31: {@code line} comes last and takes the rest, spaces included: the line a player types for a command
 * ({@code player Steve permission vc.warp line /warp lobby fast}).
 */
public final class DryRunInput {
   /** One-line grammar shown in chat and in the usage text. */
   public static final String USAGE =
      "event <e> | player <name> | server <s> | permission <node|all|none> | auth <method> | online <n> | firstjoin <true|false> | line </command ...>";

   private DryRunInput() {
   }

   /** The parsed context plus any problems; {@code ok()} is false when at least one problem was found. */
   public record Result(DryRunContext context, List<com.bachcter.velocityconduit.i18n.Text> problemTexts) {
      public Result {
         problemTexts = List.copyOf(problemTexts);
      }

      /** The problems in English. */
      public List<String> problems() {
         return this.problemTexts.stream().map(com.bachcter.velocityconduit.i18n.Text::english).toList();
      }

      public boolean ok() {
         return this.problemTexts.isEmpty();
      }
   }

   public static Result parse(String input) {
      return parse(split(input));
   }

   /** Parses a token list; every value is treated as inert text, never executed. */
   public static Result parse(List<String> tokens) {
      DryRunContext.Builder builder = DryRunContext.builder();
      Set<String> permissions = new LinkedHashSet<>();
      boolean permissionsSet = false;
      String event = null;
      boolean firstJoinSet = false;
      List<com.bachcter.velocityconduit.i18n.Text> problems = new ArrayList<>();

      int index = 0;
      while (index < tokens.size()) {
         String key = tokens.get(index).toLowerCase(Locale.ROOT);
         if (index + 1 >= tokens.size()) {
            problems.add(com.bachcter.velocityconduit.i18n.Text.of("diag.dryRunInput.needsValue", "key", key, "usage", USAGE));
            break;
         }

         if (key.equals("line")) {
            builder.line(String.join(" ", tokens.subList(index + 1, tokens.size())));
            break;
         }

         String value = tokens.get(index + 1);
         index += 2;
         switch (key) {
            case "event" -> {
               builder.event(value);
               event = value;
            }
            case "player", "player_name" -> builder.playerName(value);
            case "server" -> builder.server(value);
            case "auth", "auth_method" -> builder.authMethod(value);
            case "online", "online_players" -> {
               try {
                  builder.onlinePlayers(Integer.parseInt(value));
               } catch (NumberFormatException e) {
                  problems.add(com.bachcter.velocityconduit.i18n.Text.of("diag.dryRunInput.onlineNumber", "value", value));
               }
            }
            case "firstjoin", "first_join" -> {
               firstJoinSet = true;
               if (value.equalsIgnoreCase("true")) {
                  builder.firstJoin(true);
               } else if (value.equalsIgnoreCase("false")) {
                  builder.firstJoin(false);
               } else {
                  problems.add(com.bachcter.velocityconduit.i18n.Text.of("diag.dryRunInput.firstJoinBoolean", "value", value));
               }
            }
            case "permission", "perm" -> {
               permissionsSet = true;
               if (value.equalsIgnoreCase("all") || value.equals(DryRunContext.ALL_PERMISSIONS)) {
                  permissions.add(DryRunContext.ALL_PERMISSIONS); // M31: every permission, like an admin
               } else if (!value.equalsIgnoreCase("none")) {
                  permissions.add(value);
               }
            }
            default -> problems.add(com.bachcter.velocityconduit.i18n.Text.of("diag.dryRunInput.unknownFact", "key", key, "usage", USAGE));
         }
      }

      if (permissionsSet) {
         builder.permissions(permissions);
      }

      // M31: a first_join event is a first visit; it need not be said twice
      if (!firstJoinSet && "first_join".equalsIgnoreCase(event)) {
         builder.firstJoin(true);
      }

      return new Result(builder.build(), problems);
   }

   private static List<String> split(String input) {
      if (input == null || input.isBlank()) {
         return List.of();
      }

      List<String> tokens = new ArrayList<>();
      for (String token : input.trim().split("\\s+")) {
         if (!token.isEmpty()) {
            tokens.add(token);
         }
      }

      return tokens;
   }
}
