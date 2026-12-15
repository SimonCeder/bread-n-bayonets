package com.breadandbayonets.core;

import java.util.*;

/**
 * v1 resolver: effective strength x modifiers x one random factor per side.
 * Modifiers: unit type/quality/guns, fatigue, ammunition, preparation and
 * position (defender), arrival time within the half-day and column tail above
 * brigade size (a big column that just arrived is not all deployed), retreat
 * stance. The defender holds unless the attacker is clearly stronger; losses
 * grow with closeness and are heavier for the loser. Surprise (an information
 * state handed in by the engine) separates works from readiness: preparation
 * does not help men who are asleep, so COMPLETE ignores it, puts only part of
 * the garrison under arms and drops the defender-holds threshold to parity;
 * PARTIAL halves the works and the readiness less. A surprised loser's extra
 * cost is capture in the engine, not higher lethality here.
 */
public final class BasicCombatResolver implements CombatResolver {
    public static double typeFactor(String t) {
        return switch (t.toLowerCase()) {
            case "jaeger" -> 1.05; case "cavalry" -> 1.15; case "cossack" -> 0.80;
            case "artillery" -> 0.60; case "militia" -> 0.55; default -> 1.0;
        };
    }
    public static double columnPower(Column c, boolean defender, Params p, List<String> notes) {
        return columnPower(c, defender, p, notes, Surprise.NONE);
    }
    public static double columnPower(Column c, boolean defender, Params p, List<String> notes,
                                     Surprise surprise) {
        double base = 0;
        for (Unit u : c.units())
            base += u.men() * typeFactor(u.type()) * (0.55 + 0.15 * u.quality()) + u.guns() * 100.0;
        double f = (1 - c.fatigue() / 200.0) * (0.55 + 0.45 * Math.min(1, c.ammo() / 60.0));
        if (defender && c.preparation() > 0 && surprise != Surprise.COMPLETE)
            f *= 1 + 0.15 * c.preparation() * (surprise == Surprise.PARTIAL ? 0.5 : 1.0);
        if (c.movedThisStep()) {
            if (defender || surprise != Surprise.COMPLETE)             // a night approach is deployed
                f *= 1 - 0.25 * c.arrivalFraction();                   // arrived late, partly deployed
            double over = Math.max(0, c.men() - p.brigadeMen());
            f *= 1 - Math.min(0.35, over / 20000.0);                   // tail still on the road
            if (c.lastMode() == MarchMode.RETREAT) f *= 0.80;
        }
        if (notes != null) notes.add(String.format(Locale.ROOT, "%s %d men -> %.0f power%s",
                c.name(), c.men(), base * f, defender ? " (defending)" : ""));
        return base * f;
    }
    @Override public Outcome resolve(Context ctx) {
        List<String> notes = new ArrayList<>();
        Map<Side, Double> power = new EnumMap<>(Side.class), score = new EnumMap<>(Side.class);
        for (Side s : Side.values()) {
            double pw = 0;
            for (Column c : ctx.of(s))
                pw += columnPower(c, s == ctx.defender(), ctx.params(), notes, ctx.surprise());
            if (s == ctx.defender() && ctx.surprise() != Surprise.NONE) {
                double readiness = ctx.surprise() == Surprise.COMPLETE
                        ? ctx.params().surpriseReadinessComplete() : ctx.params().surpriseReadinessPartial();
                pw *= readiness;
                notes.add("surprise " + ctx.surprise().name().toLowerCase(Locale.ROOT)
                        + ": defender readiness x" + String.format(Locale.ROOT, "%.2f", readiness));
            }
            if (s == ctx.defender()) pw *= positionFactor(ctx, notes);
            power.put(s, pw); score.put(s, pw * ctx.rng().range(0.85, 1.15));
        }
        Side def = ctx.defender(), att = def.opposite();
        Side winner = score.get(att) > score.get(def)
                * (ctx.surprise() == Surprise.COMPLETE ? 1.0 : 1.05) ? att : def;
        double closeness = Math.min(score.get(att), score.get(def))
                / Math.max(1, Math.max(score.get(att), score.get(def)));
        Map<String, Integer> losses = new LinkedHashMap<>(); Map<String, Double> ammo = new LinkedHashMap<>();
        for (Side s : Side.values()) {
            double rate = Math.min(0.25, ((s == winner ? 0.025 : 0.05) + (s == winner ? 0.05 : 0.07) * closeness)
                    * ctx.params().combatLethality());
            for (Column c : ctx.of(s)) {
                losses.put(c.id(), (int) Math.round(c.men() * rate * ctx.rng().range(0.8, 1.2)));
                ammo.put(c.id(), 18 + 15 * closeness);
            }
        }
        String where = ctx.nodeId() != null ? ctx.network().node(ctx.nodeId()).name()
                : "the road " + ctx.network().node(ctx.edgeA()).name() + "-" + ctx.network().node(ctx.edgeB()).name();
        String summary = String.format(Locale.ROOT, "Battle at %s: %s %s (power %.0f vs %.0f)%s",
                where, winner == Side.SWEDISH ? "Swedes" : "Russians",
                winner == def ? "hold the position" : "carry the position",
                power.get(Side.SWEDISH), power.get(Side.RUSSIAN),
                ctx.surprise() == Surprise.NONE ? ""
                        : " — " + ctx.surprise().name().toLowerCase(Locale.ROOT)
                                + " surprise (" + ctx.surpriseReason() + ")");
        return new Outcome(winner, losses, ammo, power.get(Side.SWEDISH), power.get(Side.RUSSIAN), notes, summary);
    }
    private double positionFactor(Context ctx, List<String> notes) {
        double f = rawPositionFactor(ctx, notes);
        return ctx.surprise() == Surprise.COMPLETE ? 1.0 + (f - 1.0) * 0.25 : f;
    }
    private double rawPositionFactor(Context ctx, List<String> notes) {
        if (ctx.nodeId() != null) {
            String kind = ctx.network().node(ctx.nodeId()).kind();
            if ("fort".equalsIgnoreCase(kind)) { notes.add("fortified position x1.40"); return 1.40; }
            if ("town".equalsIgnoreCase(kind)) { notes.add("town position x1.15"); return 1.15; }
            return 1.10; // chosen ground
        }
        EdgeDef e = ctx.network().edge(ctx.edgeA(), ctx.edgeB());
        if (e != null && e.bridge()) { notes.add("river crossing x1.20"); return 1.20; }
        return 1.0;
    }
}
