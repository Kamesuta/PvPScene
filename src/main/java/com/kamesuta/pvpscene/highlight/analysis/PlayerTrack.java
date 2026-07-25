package com.kamesuta.pvpscene.highlight.analysis;

import java.util.List;

/** Ordered player motion samples.  A missing tick means AdvancedReplay emitted no move packet. */
public record PlayerTrack(String player, List<PositionSample> samples) {
    public PlayerTrack { samples = List.copyOf(samples); }
    public record PositionSample(int tick, double x, double y, double z, float yaw, float pitch) { }
}
