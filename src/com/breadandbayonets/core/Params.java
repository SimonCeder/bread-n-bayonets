package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.Map;

/**
 * Typed access to param| keys. Keys read (defaults): startDate 1808-04-29,
 * endDate 1808-06-30, mudUntil 1808-05-15, mudFactor 1.5 (travel-time
 * multiplier on poor roads, half effect on main roads), iceOutDate (none),
 * brigadeMen 2500, supplyKneeDays 3, supplyStopDays 6,
 * supplyKneeShare 0.5 (share arriving at the knee), reportMaxAgeDays 6,
 * willLossFactor 0.6, starvationLossPerDay 0.012, combatLethality 1.0.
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
    public LocalDate startDate() { return date("startDate", LocalDate.of(1808, 4, 29)); }
    public LocalDate endDate() { return date("endDate", LocalDate.of(1808, 6, 30)); }
    public LocalDate mudUntil() { return date("mudUntil", LocalDate.of(1808, 5, 15)); }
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
}
