package com.kamesuta.pvpscene.highlight.replay;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.kamesuta.pvpscene.highlight.analysis.*;

class ReplayPreviewExporterTest {
    @Test void exportsDenseTracksEventsAndSelection() {
        PlayerTrack player = new PlayerTrack("alice", List.of(
                new PlayerTrack.PositionSample(0, 1, 64, 2, 3, 4),
                new PlayerTrack.PositionSample(3, 5, 64, 6, 7, 8)));
        CombatEvent event = new CombatEvent(3, CombatEvent.Type.HURT, Optional.of("alice"), 1);
        HighlightSelection selection = new HighlightSelection(HighlightSelection.Status.SELECTED,
                0, 5, 3, 15, Optional.of(event));
        String json = ReplayPreviewExporter.toJson("sample", new ReplayAnalysis(
                5, List.of(player), List.of(event), selection));
        assertTrue(json.contains("\"durationTicks\": 5"));
        assertTrue(json.contains("\"type\": \"HURT\""));
        assertTrue(json.contains("[2,1.0,64.0,2.0,3.0,4.0]"), "sparse samples are held");
        assertTrue(json.contains("[3,5.0,64.0,6.0,7.0,8.0]"));
    }
}
