package com.bachcter.velocityconduit.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The lines that differ between two texts, by their longest common part. What the two begin and end with alike is set aside
 * first, so the size that counts is that of the part that changed, not of the file it is in.
 */
final class LineDiff {
   /** The largest part that is compared, in lines of the one times lines of the other: 16 MB while it runs. */
   static final long MAX_CELLS = 4_000_000L;

   /** {@code op}: ' ' the same in both, '-' only before, '+' only after. */
   record Row(char op, String text) {
   }

   private LineDiff() {
   }

   /** Every line of both, in order; empty when too much of them differs to compare it line by line. */
   static Optional<List<Row>> rows(List<String> before, List<String> after) {
      int head = 0;
      int shorter = Math.min(before.size(), after.size());
      while (head < shorter && before.get(head).equals(after.get(head))) head++;
      int tail = 0;
      while (tail < shorter - head && before.get(before.size() - 1 - tail).equals(after.get(after.size() - 1 - tail))) tail++;
      List<String> old = before.subList(head, before.size() - tail);
      List<String> now = after.subList(head, after.size() - tail);
      if ((long) old.size() * now.size() > MAX_CELLS) return Optional.empty();

      List<Row> out = new ArrayList<>(before.size() + now.size());
      for (int i = 0; i < head; i++) out.add(new Row(' ', before.get(i)));
      compare(old, now, out);
      for (int i = before.size() - tail; i < before.size(); i++) out.add(new Row(' ', before.get(i)));
      return Optional.of(out);
   }

   private static void compare(List<String> before, List<String> after, List<Row> out) {
      int n = before.size();
      int m = after.size();
      int[][] common = n == 0 || m == 0 ? null : new int[n + 1][m + 1];
      if (common != null) {
         for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
               common[i][j] = before.get(i).equals(after.get(j)) ? common[i + 1][j + 1] + 1 : Math.max(common[i + 1][j], common[i][j + 1]);
            }
         }
      }
      int i = 0;
      int j = 0;
      while (i < n && j < m) {
         if (before.get(i).equals(after.get(j))) {
            out.add(new Row(' ', before.get(i++)));
            j++;
         } else if (common[i + 1][j] >= common[i][j + 1]) {
            out.add(new Row('-', before.get(i++)));
         } else {
            out.add(new Row('+', after.get(j++)));
         }
      }
      while (i < n) out.add(new Row('-', before.get(i++)));
      while (j < m) out.add(new Row('+', after.get(j++)));
   }
}
