package com.kamesuta.pvpscene.highlight.analysis;

import java.util.Optional;

/** A replay action expressed in the small, stable vocabulary used by the director. */
public record CombatEvent(int tick, Type type, Optional<String> subject, double magnitude) {
    public enum Type { ATTACK, HURT, CRITICAL, PROJECTILE, VELOCITY, EXPLOSION, DEATH }
}
