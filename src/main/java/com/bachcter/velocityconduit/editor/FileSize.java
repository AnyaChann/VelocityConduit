package com.bachcter.velocityconduit.editor;

/**
 * How large a file of definitions may be: the YAML reader takes no more than 3,145,728 characters. Whatever Weditor reads or
 * writes as one file or one definition is held to the same size, so nothing that a file can hold is refused on the way.
 */
public final class FileSize {
   public static final int MB = 1024 * 1024;
   public static final int MAX_BYTES = 3 * MB;
   /** The same, as messages name it. */
   public static final int MAX_MB = MAX_BYTES / MB;

   private FileSize() {
   }
}
