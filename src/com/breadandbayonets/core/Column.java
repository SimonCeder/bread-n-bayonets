package com.breadandbayonets.core;

import java.util.*;

/**
 * Mutable column state. Food is kept in rations (1 = 1 man-day); ammo 0..100;
 * fatigue 0..100; preparation 0..3. Setters exist for the engine and for
 * measurement/debug tools; UI and AI should use orders and views instead.
 */
public final class Column {
    private final String id, name, commander, note; private final Side side;
    private final List<Unit> units = new ArrayList<>();
    private Position position; private double foodRations, ammo, fatigue, preparation;
    private Order order; private double delayHalfDays;          // bridge/column-length delay owed
    private boolean movedThisStep; private double arrivalFraction; // 0 start of half-day .. 1 end
    private MarchMode lastMode = MarchMode.NORMAL; private double hungerFraction;
    private String parentColumnId;                // null for a scenario column
    private Mission mission = Mission.NONE; private String missionNodeId;
    private boolean detachment; private int commanderQuality = 3;
    private int createdHalfDay = -1, lastBattleHalfDay = -999;

    public Column(String id, Side side, String name, String commander, Position p,
                  double foodRations, double ammo, double fatigue, String note) {
        this.id = id; this.side = side; this.name = name; this.commander = commander;
        this.position = p; this.foodRations = foodRations; this.ammo = ammo;
        this.fatigue = fatigue; this.note = note;
    }
    public String id() { return id; } public Side side() { return side; }
    public String name() { return name; } public String commander() { return commander; }
    public String note() { return note; } public List<Unit> units() { return units; }
    public Position position() { return position; } public void setPosition(Position p) { position = p; }
    public int men() { int s = 0; for (Unit u : units) s += u.men(); return s; }
    public int guns() { int s = 0; for (Unit u : units) s += u.guns(); return s; }
    public boolean alive() { return men() > 0; }
    public double foodRations() { return foodRations; }
    public void setFoodRations(double r) { foodRations = Math.max(0, r); }
    public double foodDays() { return men() == 0 ? 0 : foodRations / men(); }
    public double ammo() { return ammo; } public void setAmmo(double a) { ammo = Math.max(0, Math.min(100, a)); }
    public double fatigue() { return fatigue; }
    public void setFatigue(double f) { fatigue = Math.max(0, Math.min(100, f)); }
    public double preparation() { return preparation; }
    public void setPreparation(double p) { preparation = Math.max(0, Math.min(3, p)); }
    public Order order() { return order; } public void setOrder(Order o) { order = o; }
    public double delayHalfDays() { return delayHalfDays; }
    public void setDelayHalfDays(double d) { delayHalfDays = Math.max(0, d); }
    public boolean movedThisStep() { return movedThisStep; }
    public void setMovedThisStep(boolean m) { movedThisStep = m; }
    public double arrivalFraction() { return arrivalFraction; }
    public void setArrivalFraction(double f) { arrivalFraction = Math.max(0, Math.min(1, f)); }
    public MarchMode lastMode() { return lastMode; } public void setLastMode(MarchMode m) { lastMode = m; }
    /** Share of the last half-day's food need that went unmet, 0..1. */
    public double hungerFraction() { return hungerFraction; }
    public void setHungerFraction(double h) { hungerFraction = Math.max(0, Math.min(1, h)); }
    public String parentColumnId() { return parentColumnId; }
    public void setParentColumnId(String id) { parentColumnId = id; }
    public Mission mission() { return mission; } public void setMission(Mission m) { mission = m; }
    public String missionNodeId() { return missionNodeId; }
    public void setMissionNodeId(String n) { missionNodeId = n; }
    /** Created by a DETACH order (stays true if the parent is lost). */
    public boolean detachment() { return detachment; }
    public void setDetachment(boolean d) { detachment = d; }
    /** 1..5, used only as a small term in scouting and surprise, never raw power. */
    public int commanderQuality() { return commanderQuality; }
    public void setCommanderQuality(int q) { commanderQuality = Math.max(1, Math.min(5, q)); }
    public int createdHalfDay() { return createdHalfDay; }
    public void setCreatedHalfDay(int h) { createdHalfDay = h; }
    public int lastBattleHalfDay() { return lastBattleHalfDay; }
    public void setLastBattleHalfDay(int h) { lastBattleHalfDay = h; }
    /** Men of light types (jaeger, cavalry, cossack): screens and pursuit. */
    public int lightMen() {
        int s = 0;
        for (Unit u : units) if (List.of("jaeger", "cavalry", "cossack")
                .contains(u.type().toLowerCase())) s += u.men();
        return s;
    }
    public int volunteerMen() {
        int s = 0; for (Unit u : units) if (u.volunteer()) s += u.men(); return s;
    }
    /** Remove losses proportionally from units; returns men actually lost. */
    public int applyLosses(int losses) {
        int total = men(); if (total == 0 || losses <= 0) return 0;
        losses = Math.min(losses, total); int done = 0;
        for (Unit u : units) {
            int l = Math.min(u.men(), (int) Math.round(losses * (double) u.men() / total));
            u.setMen(u.men() - l); done += l;
        }
        for (Unit u : units) { if (done >= losses) break; int l = Math.min(u.men(), losses - done);
            u.setMen(u.men() - l); done += l; }
        return done;
    }
    public Column copy() {
        Column c = new Column(id, side, name, commander, position, foodRations, ammo, fatigue, note);
        for (Unit u : units) c.units.add(u.copy());
        c.preparation = preparation; c.order = order; c.delayHalfDays = delayHalfDays;
        c.movedThisStep = movedThisStep; c.arrivalFraction = arrivalFraction;
        c.lastMode = lastMode; c.hungerFraction = hungerFraction;
        c.parentColumnId = parentColumnId; c.mission = mission; c.missionNodeId = missionNodeId;
        c.detachment = detachment; c.commanderQuality = commanderQuality;
        c.createdHalfDay = createdHalfDay; c.lastBattleHalfDay = lastBattleHalfDay; return c;
    }
}
