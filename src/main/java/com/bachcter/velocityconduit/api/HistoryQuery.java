package com.bachcter.velocityconduit.api;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Which lines of the {@link History} to read. Immutable: each method returns a new query.
 *
 * <pre>{@code
 * api.history().recent(HistoryQuery.trigger("welcome").withPlayer(id).limit(10));
 * }</pre>
 *
 * @since 1.7.0
 */
public final class HistoryQuery {
   /** The most lines one query returns. The history keeps more than that: name a trigger or a player to see further back. */
   public static final int MAX_LIMIT = 500;
   /** How many lines a query returns unless {@link #limit(int)} says otherwise. */
   public static final int DEFAULT_LIMIT = 50;

   private final String trigger;
   private final UUID player;
   private final int limit;

   private HistoryQuery(String trigger, UUID player, int limit) {
      this.trigger = trigger;
      this.player = player;
      this.limit = limit;
   }

   /** Every trigger and player. */
   public static HistoryQuery all() {
      return new HistoryQuery(null, null, DEFAULT_LIMIT);
   }

   /** One trigger's lines (its name, ignoring case). */
   public static HistoryQuery trigger(String name) {
      return all().withTrigger(name);
   }

   /** One player's lines. */
   public static HistoryQuery player(UUID id) {
      return all().withPlayer(id);
   }

   /** The same query, for one trigger only. */
   public HistoryQuery withTrigger(String name) {
      return new HistoryQuery(Objects.requireNonNull(name, "name"), this.player, this.limit);
   }

   /** The same query, for one player only. */
   public HistoryQuery withPlayer(UUID id) {
      return new HistoryQuery(this.trigger, Objects.requireNonNull(id, "id"), this.limit);
   }

   /**
    * The same query, returning at most {@code limit} lines.
    *
    * @throws IllegalArgumentException unless {@code limit} is between 1 and {@value #MAX_LIMIT}
    */
   public HistoryQuery limit(int limit) {
      if (limit < 1 || limit > MAX_LIMIT) {
         throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT + ", not " + limit);
      }

      return new HistoryQuery(this.trigger, this.player, limit);
   }

   public Optional<String> triggerName() {
      return Optional.ofNullable(this.trigger);
   }

   public Optional<UUID> playerId() {
      return Optional.ofNullable(this.player);
   }

   public int limit() {
      return this.limit;
   }

   @Override
   public boolean equals(Object other) {
      return other instanceof HistoryQuery query
         && Objects.equals(this.trigger, query.trigger) && Objects.equals(this.player, query.player) && this.limit == query.limit;
   }

   @Override
   public int hashCode() {
      return Objects.hash(this.trigger, this.player, this.limit);
   }

   @Override
   public String toString() {
      return "HistoryQuery[trigger=" + this.trigger + ", player=" + this.player + ", limit=" + this.limit + "]";
   }
}
