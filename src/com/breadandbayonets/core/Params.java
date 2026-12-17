package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.Map;

/**
 * Typed access to param| keys. Keys read (defaults): startDate 1800-01-01,
 * endDate 1800-03-01, mudUntil 1800-01-15 (generic; scenarios set their own), mudFactor 1.5 (travel-time
 * multiplier on poor roads, half effect on main roads), iceOutDate (none),
 * brigadeMen 2500, supplyKneeDays 3, supplyStopDays 6,
 * supplyKneeShare 0.5 (share arriving at the knee), reportMaxAgeDays 6,
 * willLossFactor 0.6, starvationLossPerDay 0.012, combatLethality 1.0,
 * and the detachment slice: detachParentMinMen 800, detachParentKeepMen 600,
 * detachMinMen 100, detachMaxMen 500, detachMaxShare 0.34, detachPerParent 1,
 * detachPerSide 4, detachmentFatigueFactor 0.5 (march fatigue only; base
 * march speed, edge days and mud are untouched), surpriseReadinessComplete
 * 0.45, surpriseReadinessPartial 0.70, surpriseCompleteMaxMen 600,
 * surpriseMaxMen 1200, volunteerMaxMen 300, volunteerDays 7,
 * volunteerMinWill 50, volunteerCooldownDays 14, volunteerRangeDays 7,
 * captureCutoffDays 1.0 and captureCutoffShare 0.5 (a road is sealed, for
 * deterministic surrender, only by an enemy that close and at least that
 * share of the beaten column).
 * Extra keys in data are kept in raw() and ignored by the engine.
 */
public final class Params {
    private final Map<String, String> raw;
    public Params(Map<String, String> raw) { this.raw = Map.copyOf(raw); }
    public Map<String, String> raw() { return raw; }
    public double num(String k, double d) {
        try { return raw.containsKey(k) ? Double.parseDouble(raw.get(k).trim()) : d; }
        catch (NumberFormatException e) { return d; }
    }
    public LocalDate date(String k, LocalDate d) {
        try { return raw.containsKey(k) ? LocalDate.parse(raw.get(k).trim()) : d; }
        catch (Exception e) { return d; }
    }
    public LocalDate startDate() { return date("startDate", LocalDate.of(1800, 1, 1)); }
    public LocalDate endDate() { return date("endDate", LocalDate.of(1800, 3, 1)); }
    public LocalDate mudUntil() { return date("mudUntil", LocalDate.of(1800, 1, 15)); }
    public double mudFactor() { return num("mudFactor", 1.5); }
    public LocalDate iceOutDate() { return date("iceOutDate", null); }
    public double brigadeMen() { return num("brigadeMen", 2500); }
    public double supplyKneeDays() { return num("supplyKneeDays", 3); }
    public double supplyStopDays() { return num("supplyStopDays", 6); }
    public double supplyKneeShare() { return num("supplyKneeShare", 0.5); }
    public double reportMaxAgeDays() { return num("reportMaxAgeDays", 6); }
    public double willLossFactor() { return num("willLossFactor", 0.6); }
    public double starvationLossPerDay() { return num("starvationLossPerDay", 0.012); }
    public double combatLethality() { return num("combatLethality", 1.0); }
    public int detachParentMinMen() { return (int) num("detachParentMinMen", 800); }
    public int detachParentKeepMen() { return (int) num("detachParentKeepMen", 600); }
    public int detachMinMen() { return (int) num("detachMinMen", 100); }
    public int detachMaxMen() { return (int) num("detachMaxMen", 500); }
    public double detachMaxShare() { return num("detachMaxShare", 0.34); }
    public int detachPerParent() { return (int) num("detachPerParent", 1); }
    public int detachPerSide() { return (int) num("detachPerSide", 4); }
    public double detachmentFatigueFactor() { return num("detachmentFatigueFactor", 0.5); }
    public double surpriseReadinessComplete() { return num("surpriseReadinessComplete", 0.45); }
    public double surpriseReadinessPartial() { return num("surpriseReadinessPartial", 0.70); }
    public int surpriseCompleteMaxMen() { return (int) num("surpriseCompleteMaxMen", 600); }
    public int surpriseMaxMen() { return (int) num("surpriseMaxMen", 1200); }
    public int volunteerMaxMen() { return (int) num("volunteerMaxMen", 300); }
    public double volunteerDays() { return num("volunteerDays", 7); }
    public double volunteerMinWill() { return num("volunteerMinWill", 50); }
    public double volunteerCooldownDays() { return num("volunteerCooldownDays", 14); }
    public double volunteerRangeDays() { return num("volunteerRangeDays", 7); }
    public double captureCutoffDays() { return num("captureCutoffDays", 1.0); }
    public double captureCutoffShare() { return num("captureCutoffShare", 0.5); }
}
