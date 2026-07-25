package com.kamesuta.pvpscene.highlight.analysis;

import java.util.List;

/** Immutable, Bukkit-free view of the data needed by highlight and camera composition. */
public record ReplayAnalysis(int durationTicks, List<PlayerTrack> playerTracks,
                             List<CombatEvent> events, HighlightSelection selection) {
    public ReplayAnalysis {
        playerTracks = List.copyOf(playerTracks);
        events = List.copyOf(events);
    }
}
