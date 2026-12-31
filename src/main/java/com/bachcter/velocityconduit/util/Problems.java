package com.bachcter.velocityconduit.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Collects everything that goes wrong (or looks suspicious) while loading the configuration, so the loading code
 * never has to throw or log halfway through. The caller decides what to do with the result.
 */
public final class Problems {
   public enum Level {
      WARN,
      ERROR
   }

   /**
    * One collected problem. {@code diagnostic} carries structured identity (field path, code, action index, ...)
    * when the producer knew it, and is null for a problem that cannot be mapped to a field. The {@code where} and
    * {@code message} strings are unchanged so every existing consumer keeps working.
    */
   /**
    * One problem. {@code message} is the English text (logs, checks); {@code text} is the same message as a key and
    * parameters so an interface can show it in its reader's language (a raw text when the producer gave none).
    */
   public record Entry(Level level, String where, String message, Diagnostic diagnostic, com.bachcter.velocityconduit.i18n.Text text) {
      public Entry(Level level, String where, String message, Diagnostic diagnostic) {
         this(level, where, message, diagnostic, com.bachcter.velocityconduit.i18n.Text.raw(message));
      }

      @Override
      public String toString() {
         return this.where == null || this.where.isEmpty() ? this.message : this.where + ": " + this.message;
      }
   }

   private final List<Entry> entries = new ArrayList<>();
   private boolean usesGame;
   private boolean readsGame;
   private final List<String> path = new ArrayList<>();

   /**
    * M43f: what was read shows something in the players' games by itself (a menu, a sidebar).
    *
    * @param along whether it has to know what goes on there too: whether they do something, in which world they are
    */
   public void readsGame(boolean along) {
      this.usesGame = true;
      this.readsGame |= along;
   }

   /** What was read since then is switched off, so it needs nothing of that. @param uses,reads what {@link #usesGame} and {@link #readsGame} said before it */
   public void neverRuns(boolean uses, boolean reads) {
      this.usesGame = uses;
      this.readsGame = reads;
   }

   public boolean usesGame() {
      return this.usesGame;
   }

   public boolean readsGame() {
      return this.readsGame;
   }

   /**
    * A nested location whose problems are addressed by it: while the scope is open, every problem recorded gets the
    * location as the front of its field path ({@code to-run.3.command}, {@code subcommands.help.message}), and a problem
    * that had no structured identity gets the location itself, so the editor can point at the step or child it is about.
    * The one-based action index of a nested action list is dropped, because it no longer names a block of the top-level
    * list. Close the scope when the nested part has been read.
    */
   public PathScope scope(String segment) {
      this.path.add(segment);
      return new PathScope(this);
   }

   /** Closes the location opened by {@link #scope}; usable in a try-with-resources. */
   public static final class PathScope implements AutoCloseable {
      private final Problems owner;
      private boolean open = true;

      private PathScope(Problems owner) {
         this.owner = owner;
      }

      @Override
      public void close() {
         if (this.open) {
            this.open = false;
            this.owner.path.remove(this.owner.path.size() - 1);
         }
      }
   }

   private String prefix() {
      return String.join(".", this.path);
   }

   private Diagnostic address(Diagnostic identity, Diagnostic.Severity severity, String message) {
      if (this.path.isEmpty()) {
         return identity == null ? null : identity.withSeverity(severity).withDetail(message);
      }

      if (identity == null) {
         return Diagnostic.of(Diagnostic.Codes.NESTED_INVALID, this.prefix(), null, null).withSeverity(severity).withDetail(message);
      }

      String field = identity.fieldPath() == null ? this.prefix() : this.prefix() + "." + identity.fieldPath();
      return new Diagnostic(severity, identity.code(), identity.file(), identity.definition(), identity.kind(), null, field, message);
   }

   public void warn(String where, String message) {
      this.entries.add(new Entry(Level.WARN, where, message, this.address(null, Diagnostic.Severity.WARN, message)));
   }

   public void error(String where, String message) {
      this.entries.add(new Entry(Level.ERROR, where, message, this.address(null, Diagnostic.Severity.ERROR, message)));
   }

   /**
    * Records a warning with structured identity. {@code identity} is the producer-known part of a
    * {@link Diagnostic}; severity and detail are filled here so the producer never has to repeat them.
    */
   public void warn(String where, String message, Diagnostic identity) {
      this.entries.add(new Entry(Level.WARN, where, message, this.address(identity, Diagnostic.Severity.WARN, message)));
   }

   /** Records an error with structured identity; see {@link #warn(String, String, Diagnostic)}. */
   public void error(String where, String message, Diagnostic identity) {
      this.entries.add(new Entry(Level.ERROR, where, message, this.address(identity, Diagnostic.Severity.ERROR, message)));
   }

   public void warn(String where, com.bachcter.velocityconduit.i18n.Text text) {
      this.add(Level.WARN, where, text, null);
   }

   public void error(String where, com.bachcter.velocityconduit.i18n.Text text) {
      this.add(Level.ERROR, where, text, null);
   }

   public void warn(String where, com.bachcter.velocityconduit.i18n.Text text, Diagnostic identity) {
      this.add(Level.WARN, where, text, identity);
   }

   public void error(String where, com.bachcter.velocityconduit.i18n.Text text, Diagnostic identity) {
      this.add(Level.ERROR, where, text, identity);
   }

   /**
    * A warning whose English text is given as it is, beside its translatable text. Only for producers that run while
    * the language catalog itself loads (rendering the English text through the catalog then would loop).
    */
   public void warn(String where, String english, com.bachcter.velocityconduit.i18n.Text text) {
      this.entries.add(new Entry(Level.WARN, where, english, this.address(null, Diagnostic.Severity.WARN, english), text));
   }

   private void add(Level level, String where, com.bachcter.velocityconduit.i18n.Text text, Diagnostic identity) {
      String message = text.english();
      Diagnostic.Severity severity = level == Level.ERROR ? Diagnostic.Severity.ERROR : Diagnostic.Severity.WARN;
      this.entries.add(new Entry(level, where, message, this.address(identity, severity, message), text));
   }

   public List<Entry> entries() {
      return Collections.unmodifiableList(this.entries);
   }

   public int size() {
      return this.entries.size();
   }

   public int errors() {
      return (int)this.entries.stream().filter(entry -> entry.level() == Level.ERROR).count();
   }

   public int warnings() {
      return this.size() - this.errors();
   }

   public boolean hasErrors() {
      return this.errors() > 0;
   }
}
