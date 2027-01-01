package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.MenuLook;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where an item of a menu lies: {@code 12}, {@code 10-17}, {@code "1, 3, 5"}, a list of those, {@code border} or {@code rest}.
 *
 * @param slots   counted from 0
 * @param fills   whether it only lies where nothing else does
 * @param outside the numbers that are below the last row, as they are written
 * @param wrong   what cannot be read, or null
 */
public record MenuSlots(Set<Integer> slots, boolean fills, List<Integer> outside, String wrong) {
   public static final String BORDER = "border", REST = "rest";
   private static final Pattern SPAN = Pattern.compile("(\\d{1,3})\\s*(?:-|\\.\\.)\\s*(\\d{1,3})");

   public static MenuSlots read(Object raw, int rows) {
      Set<Integer> slots = new LinkedHashSet<>(), outside = new LinkedHashSet<>();
      int most = rows * MenuLook.WIDTH;
      boolean fills = false;
      for (Object one : raw instanceof List<?> list ? list : raw == null ? List.of() : List.of((Object[])String.valueOf(raw).split(","))) {
         String text = String.valueOf(one).trim().toLowerCase(Locale.ROOT);
         Matcher span = SPAN.matcher(text);
         int from = 0, to = 0;
         if (text.equals(BORDER) || text.equals(REST)) {
            fills = true;
            for (int slot = 0; slot < most; slot++) {
               int column = slot % MenuLook.WIDTH, row = slot / MenuLook.WIDTH;
               if (text.equals(REST) || row == 0 || row == rows - 1 || column == 0 || column == MenuLook.WIDTH - 1) {
                  slots.add(slot);
               }
            }
            continue;
         } else if (span.matches()) {
            from = Integer.parseInt(span.group(1));
            to = Integer.parseInt(span.group(2));
         } else if (text.matches("\\d{1,3}")) {
            from = to = Integer.parseInt(text);
         }

         if (from < 1 || to < from) {
            return new MenuSlots(slots, false, List.copyOf(outside), text);
         }
         for (int slot = from; slot <= to; slot++) {
            if (slot <= most) {
               slots.add(slot - 1);
            } else {
               outside.add(slot);
            }
         }
      }
      return new MenuSlots(slots, fills, List.copyOf(outside), null);
   }

   /** As one would write it: one number, {@code 10-17}, or several of them with commas. */
   public static Object write(Collection<Integer> slots) {
      List<String> spans = new ArrayList<>();
      int from = -1, last = -1;
      for (int slot : new TreeSet<>(slots)) {
         if (from >= 0 && slot == last + 1) {
            last = slot;
            continue;
         }
         span(spans, from, last);
         from = last = slot;
      }
      span(spans, from, last);
      return spans.size() == 1 && from == last ? from + 1 : String.join(", ", spans);
   }

   private static void span(List<String> spans, int from, int last) {
      if (from >= 0) {
         if (last > from + 1) {
            spans.add(from + 1 + "-" + (last + 1));
         } else {
            for (int slot = from; slot <= last; slot++) {
               spans.add(String.valueOf(slot + 1));
            }
         }
      }
   }
}
