package com.bachcter.velocityconduit.api;

import java.util.List;

/**
 * The trigger run history: the last {@value HistoryQuery#MAX_LIMIT} decisions the trigger runtime made, kept in memory
 * (a restart empties it), identical decisions merged.
 *
 * @since 1.7.0
 */
public interface History {
   /** The newest lines that match the query, newest first. Immutable. */
   List<RunRecord> recent(HistoryQuery query);
}
