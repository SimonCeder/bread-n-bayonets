package com.breadandbayonets.core;

/**
 * March modes (v1, deliberately simple). LIGHT sheds the train to 60% of carry
 * capacity at the start of a marching half-day; FORCED is fast and tiring;
 * RETREAT is fast, tiring, and fights badly if caught the same half-day.
 */
public enum MarchMode {
    NORMAL(1.00, 3), LIGHT(1.25, 5), FORCED(1.50, 11), RETREAT(1.40, 9);
    public final double speed; public final double fatiguePerHalfDay;
    MarchMode(double s, double f) { speed = s; fatiguePerHalfDay = f; }
    public static MarchMode parse(String s) { return valueOf(s.trim().toUpperCase()); }
}
