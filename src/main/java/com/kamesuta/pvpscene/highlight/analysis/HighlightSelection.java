package com.kamesuta.pvpscene.highlight.analysis;

import java.util.Optional;

/** The deterministic result of choosing a cinematic segment from a replay. */
public record HighlightSelection(Status status, int startTick, int endTick, int focusTick,
                                 double score, Optional<CombatEvent> focusEvent) {
    public enum Status { SELECTED, TOO_SHORT, NO_COMBAT }

    public static HighlightSelection tooShort() {
        return new HighlightSelection(Status.TOO_SHORT, 0, 0, 0, 0, Optional.empty());
    }

    public static HighlightSelection noCombat() {
        return new HighlightSelection(Status.NO_COMBAT, 0, 0, 0, 0, Optional.empty());
    }

    public boolean selected() { return status == Status.SELECTED; }
}
