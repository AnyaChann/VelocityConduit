package com.bachcter.velocityconduit.editor;

import java.util.List;

/**
 * A window over a list, for paginated chat listings (M8b). Requests are clamped to the valid range, so an admin who
 * asks for page 99 of a 2-page list sees the last page rather than nothing.
 *
 * @param items    the entries on this page
 * @param page     the 1-based page number actually shown
 * @param pageSize how many entries fit on a page
 * @param total    how many entries the whole list has
 */
public record Page<T>(List<T> items, int page, int pageSize, int total) {
   public static final int DEFAULT_PAGE_SIZE = 8;

   public static <T> Page<T> of(List<T> all, int page, int pageSize) {
      List<T> source = all == null ? List.of() : all;
      int size = pageSize <= 0 ? DEFAULT_PAGE_SIZE : pageSize;
      int pages = pagesFor(source.size(), size);
      int requested = page < 1 ? 1 : page;
      int clamped = requested > pages ? pages : requested;
      int from = Math.min(source.size(), (clamped - 1) * size);
      int to = Math.min(source.size(), from + size);
      return new Page<>(List.copyOf(source.subList(from, to)), clamped, size, source.size());
   }

   private static int pagesFor(int total, int pageSize) {
      return total == 0 ? 1 : (total + pageSize - 1) / pageSize;
   }

   /** How many pages the whole list has; at least one, so an empty list still has page 1. */
   public int pages() {
      return pagesFor(this.total, this.pageSize);
   }

   public boolean hasPrevious() {
      return this.page > 1;
   }

   public boolean hasNext() {
      return this.page < this.pages();
   }

   public boolean isEmpty() {
      return this.items.isEmpty();
   }

   /** 1-based index of the first entry on this page (0 when empty). */
   public int firstIndex() {
      return this.items.isEmpty() ? 0 : (this.page - 1) * this.pageSize + 1;
   }

   /** 1-based index of the last entry on this page (0 when empty). */
   public int lastIndex() {
      return this.items.isEmpty() ? 0 : firstIndex() + this.items.size() - 1;
   }
}
