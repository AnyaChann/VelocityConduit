package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChooseAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.FlowAction;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.MotdAction;
import com.bachcter.velocityconduit.actions.RandomAction;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * M43e: the event {@code server_list}. Anybody can ask for the server list, as often as they like, so nothing is worked out
 * for a question: the answer is made at most once a second and given to all who ask, by one of them while the others get the
 * one before. When a trigger looks at the address that was typed, there is one answer for each address.
 *
 * <p>The first trigger whose conditions hold and that has a {@code motd} to say answers; the rest of its actions are not run.
 */
final class ServerList {
   private static final long HOLDS_MILLIS = 1_000L;
   /** So many addresses at most, and so many new ones in a second: whoever makes up addresses gets the answer for none. */
   private static final int MOST_ADDRESSES = 256;
   private static final int MOST_NEW = 32;
   private static final long TOLD_MILLIS = 60_000L;

   /** The answer for one address. */
   private static final class Kept {
      private final AtomicBoolean busy = new AtomicBoolean();
      private volatile TriggerSet of;
      private volatile long at;
      private volatile MotdAction.Answer answer;
   }

   private final TriggerManager manager;
   private final LongSupplier clock;
   private final Map<String, Kept> kept = new ConcurrentHashMap<>();
   private final AtomicInteger fresh = new AtomicInteger();
   private volatile long freshSince;
   /** When the history last heard of a trigger, and which ones have said that they are broken. */
   private final Map<String, Long> told = new ConcurrentHashMap<>();

   ServerList(TriggerManager manager, LongSupplier clock) {
      this.manager = manager;
      this.clock = clock;
   }

   /** Something else is loaded: the next question brings a new answer, and until it is there the old one stands. */
   void loaded() {
      this.told.clear();
   }

   /**
    * @param host   the address somebody typed, or null
    * @param online how many players the proxy would say there are
    * @return null when the proxy's own answer stays as it is
    */
   MotdAction.Answer answer(TriggerSet set, String host, int online) {
      List<Trigger> listening = set.get(TriggerType.SERVER_LIST);
      if (listening.isEmpty()) {
         return null;
      }

      long now = this.clock.getAsLong();
      String address = listening.stream().anyMatch(trigger -> trigger.wants().byHost()) ? address(host) : "";
      Kept one = this.kept.get(address);
      if (one == null) {
         if (!address.isEmpty() && !this.hasRoom(now)) {
            address = "";
         }

         one = this.kept.computeIfAbsent(address, name -> new Kept());
      }

      boolean first = one.of != set;
      if (!first && now - one.at < HOLDS_MILLIS && now >= one.at) {
         return one.answer;
      }

      if (!one.busy.compareAndSet(false, true)) {
         return one.answer;
      }

      try {
         one.answer = this.workOut(listening, address, online, now);
         one.at = now;
         one.of = set;
         return one.answer;
      } finally {
         one.busy.set(false);
      }
   }

   private static String address(String host) {
      String name = host == null ? "" : host.trim().toLowerCase(Locale.ROOT);
      return name.length() > 255 ? "" : name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
   }

   private boolean hasRoom(long now) {
      if (now - this.freshSince >= HOLDS_MILLIS || now < this.freshSince) {
         this.freshSince = now;
         this.fresh.set(0);
      }

      if (this.fresh.incrementAndGet() > MOST_NEW) {
         return false;
      }

      if (this.kept.size() >= MOST_ADDRESSES) {
         this.kept.values().removeIf(one -> now - one.at > HOLDS_MILLIS && !one.busy.get());
      }

      return this.kept.size() < MOST_ADDRESSES;
   }

   private MotdAction.Answer workOut(List<Trigger> listening, String address, int online, long now) {
      Map<String, String> values = Map.of("trigger", TriggerType.SERVER_LIST.id, "hostname", address);
      ProxyConditionContext conditions = new ProxyConditionContext(Math.max(0, online), values::get);
      ExecutionContext context = ExecutionContext.forProxy(values::get);
      for (Trigger trigger : listening) {
         LoadBook.Entry book = LoadBook.all().of(LoadBook.Kind.TRIGGER, trigger.name());
         long began = book.begin();
         try {
            MotdAction motd = trigger.proxyCondition().test(conditions) ? first(trigger.actions(), context) : null;
            if (motd != null) {
               MotdAction.Answer answer = motd.answer(context, online);
               book.ran();
               if (this.isNews(trigger.name(), now)) {
                  this.manager.answered(trigger);
               }

               return answer;
            }
         } catch (Exception e) {
            if (this.isNews(trigger.name() + "\n", now)) {
               this.manager.say(Messages.server("log.trigger.failed", "trigger", trigger.name(), "file", trigger.file()), e);
            }
         } finally {
            book.end(began);
         }
      }

      return null;
   }

   private boolean isNews(String what, long now) {
      Long before = this.told.get(what);
      if (before != null && now - before < TOLD_MILLIS) {
         return false;
      }

      this.told.put(what, now);
      return true;
   }

   /** The first {@code motd} of the list that would run now, also inside {@code if}, {@code choose} and {@code random}; or null. */
   private static MotdAction first(ActionSequence list, ExecutionContext context) {
      for (ActionSequence.Step step : list.steps()) {
         if (step.isDelay() || step.check() != null && !step.check().holds(context)) {
            continue;
         }

         if (step.action() instanceof MotdAction motd) {
            return motd;
         }

         if (step.action() instanceof ChooseAction || step.action() instanceof RandomAction) {
            FlowAction.Turn turn = ((FlowAction)step.action()).begin(context).next();
            MotdAction inside = turn.list() == null ? null : first(turn.list(), turn.context() == null ? context : turn.context());
            if (inside != null) {
               return inside;
            }
         }
      }

      return null;
   }
}
