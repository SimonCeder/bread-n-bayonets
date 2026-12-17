package com.breadandbayonets.core;

import java.util.Map;

/**
 * One side's doctrine parameters; the engine is symmetric, only these differ.
 * Keys: carryDays (food days carried), transportedShare (share of the ration the
 * official system must supply; the rest is self-supplied locally), cashShare
 * (share of local extraction paid for, protects willingness), coercion 0..1 (pressure on a
 * district), pacificationCap 0..1 (ceiling on forced extraction: willingness can
 * lose at most 8*cap points per day to this side), scoutFactor, volunteerFactor
 * (whose country this is: local volunteers and guides join small detachments of
 * the side the district will help; a scenario elsewhere reverses the numbers).
 */
public record Doctrine(double carryDays, double transportedShare, double cashShare,
                       double coercion, double pacificationCap, double scoutFactor,
                       double volunteerFactor) {
    public static Doctrine of(Side side, Map<String, String> m) {
        Doctrine d = side == Side.SWEDISH
                ? new Doctrine(5, 1.0, 0.10, 0.4, 0.7, 1.1, 1.0)
                : new Doctrine(10, 0.6, 0.50, 0.8, 0.85, 1.0, 0.05);
        return new Doctrine(num(m, "carryDays", d.carryDays), num(m, "transportedShare", d.transportedShare),
                num(m, "cashShare", d.cashShare), num(m, "coercion", d.coercion),
                num(m, "pacificationCap", d.pacificationCap), num(m, "scoutFactor", d.scoutFactor),
                num(m, "volunteerFactor", d.volunteerFactor));
    }
    /** Local extraction multiplier from coercion 0..1. */
    public double extractionFactor() { return 0.75 + 0.5 * coercion; }
    private static double num(Map<String, String> m, String k, double d) {
        try { return m != null && m.containsKey(k) ? Double.parseDouble(m.get(k).trim()) : d; }
        catch (NumberFormatException e) { return d; }
    }
}
