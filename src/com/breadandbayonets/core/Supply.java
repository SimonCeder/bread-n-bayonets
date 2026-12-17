package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.*;

/**
 * Supply, once per half-day. The arithmetic is the rule: a magazine's daily
 * throughput is what can be sent, and the stage falloff is what share of a load
 * arrives as food (the rest is eaten by the transport itself), knee at 3 days
 * one way, practical stop at 6. Grain is not food until throughput bakes it.
 * Districts yield at most their baking capacity (scaled by willingness), deplete,
 * and lose willingness; a moving column draws half of what a halted one does.
 * Doctrine decides carry, self-supply, cash, coercion and restraint; sea lines
 * deliver dry bread after the ice. Unmet need becomes fatigue, sickness, desertion.
 */
public final class Supply {
    private Supply() {}
    /** Share of a sent load that arrives, by one-way days from the magazine. */
    public static double falloff(double days, Params p) {
        double knee = p.supplyKneeDays(), stop = p.supplyStopDays();
        if (days <= 0) return 1.0;
        if (days >= stop) return 0.0;
        if (days <= knee) return 1.0 - (1 - p.supplyKneeShare()) * days / knee;
        return p.supplyKneeShare() * Math.pow(1.0 - (days - knee) / (stop - knee), 1.2);
    }
    static void step(GameState s, List<GameEvent> out, Game.Events ev) {
        LocalDate date = s.date(); Network net = s.network();
        // Sea supply: dry bread into a magazine at the port, not before the ice is out.
        for (Scenario.SeaLine line : s.scenario().seaLines()) {
            LocalDate from = line.fromDate();
            if (s.params().iceOutDate() != null && s.params().iceOutDate().isAfter(from)) from = s.params().iceOutDate();
            if (date.isBefore(from)) continue;
            Magazine m = null;
            for (Magazine x : s.magazines()) if (x.side() == line.side() && x.nodeId().equals(line.nodeId())) m = x;
            if (m == null) { m = new Magazine(line.side(), line.nodeId(), 0, 0, 0, line.rationsPerWeek() / 7.0, "sea"); s.magazines().add(m); }
            m.setBread(m.bread() + line.rationsPerWeek() / 14.0);
            if (s.seaStarted().add(line.side() + "@" + line.nodeId()))
                out.add(ev.make(GameEvent.Type.SEA, line.side(), null, line.nodeId(),
                        "Sea supply reaches " + net.node(line.nodeId()).name()));
        }
        // Milling/baking: throughput caps both conversion and what can be issued.
        Map<Magazine, Double> issueBudget = new IdentityHashMap<>();
        for (Magazine m : s.magazines()) {
            double baked = Math.min(m.grain(), m.throughputPerDay() / 2.0);
            m.setGrain(m.grain() - baked); m.setBread(m.bread() + baked);
            issueBudget.put(m, m.throughputPerDay() / 2.0);
        }
        Map<String, Double> bakeBudget = new HashMap<>(), willLost = new HashMap<>();
        for (NodeDef n : net.nodes().values())
            bakeBudget.put(n.id(), n.bakePerDay() / 2.0 * (0.5 + 0.5 * s.nodes().get(n.id()).will() / 100.0));
        List<Column> columns = new ArrayList<>(s.columns().values());
        columns.removeIf(c -> !c.alive());
        columns.sort(Comparator.comparing(Column::id));
        // A column can take in at most two days of food per half-day; scarce
        // throughput and baking are shared in proportion to requests, so one
        // column cannot hog a magazine or a district.
        Map<Column, Double> wanted = new IdentityHashMap<>();
        for (Column c : columns)
            wanted.put(c, Math.min(Math.max(0, c.men() * s.doctrine(c.side()).carryDays() - c.foodRations()),
                    c.men() * 2.0));
        // 1) Magazines. A magazine with enemy troops on it is cut off.
        Map<Magazine, List<Column>> byMagazine = new IdentityHashMap<>();
        Map<Column, Double> falloffOf = new IdentityHashMap<>();
        for (Column c : columns) {
            Magazine best = null; double bestF = 0;
            for (Magazine m : s.magazines()) {
                if (m.side() != c.side() || enemyAt(s, m.nodeId(), c.side())) continue;
                double f = falloff(net.distanceDays(m.nodeId(), c.position()), s.params());
                if (f > bestF && (m.bread() > 0 || m.ammo() > 0)) { best = m; bestF = f; }
            }
            if (best == null) continue;
            falloffOf.put(c, bestF);
            if (wanted.get(c) > 0) byMagazine.computeIfAbsent(best, k -> new ArrayList<>()).add(c);
            if (c.ammo() < 100) {
                double a = Math.min(100 - c.ammo(), Math.min(best.ammo(), 15 * bestF + 2));
                best.setAmmo(best.ammo() - a); c.setAmmo(c.ammo() + a);
            }
        }
        for (var e : byMagazine.entrySet()) {
            Magazine m = e.getKey();
            double sentNeeded = e.getValue().stream().mapToDouble(c -> wanted.get(c) / falloffOf.get(c)).sum();
            double scale = sentNeeded <= 0 ? 0
                    : Math.min(1, Math.min(m.bread(), issueBudget.get(m)) / sentNeeded);
            for (Column c : e.getValue()) {
                double delivered = wanted.get(c) * scale;
                m.setBread(m.bread() - delivered / falloffOf.get(c));
                c.setFoodRations(c.foodRations() + delivered);
                wanted.put(c, wanted.get(c) - delivered);
            }
        }
        // 2) Official local draw, limited by district baking, capacity, willingness.
        Map<String, List<Column>> byDistrict = new HashMap<>();
        for (Column c : columns) if (wanted.get(c) > 0)
            byDistrict.computeIfAbsent(net.nearestNode(c.position()), k -> new ArrayList<>()).add(c);
        for (var e : byDistrict.entrySet()) {
            NodeState ns = s.nodes().get(e.getKey()); double budget = bakeBudget.get(e.getKey());
            // Accounting: the district budget is a district budget.
            // Shares are per man (moving columns at half weight, doctrine
            // extraction as a weight), unused shares redistributed, and what
            // is left of the budget is remembered for self-supply below.
            // Baseline gave every column a request of up to the whole budget,
            // so a headquarters and a post drew like brigades, two moving columns
            // drew a halted district's full budget, and self-supply
            // bypassed baking altogether.
            Map<Column, Double> weight = new IdentityHashMap<>(), got = new IdentityHashMap<>();
            double menTotal = e.getValue().stream().mapToDouble(Column::men).sum();
            for (Column c : e.getValue()) {
                weight.put(c, c.men() * s.doctrine(c.side()).extractionFactor()
                        * (c.movedThisStep() ? 0.5 : 1.0));
                got.put(c, 0.0);
            }
            double pool = menTotal <= 0 ? 0
                    : Math.min(ns.capacity(), budget * weight.values().stream().mapToDouble(Double::doubleValue).sum() / menTotal);
            for (int iter = 0; iter < 8 && pool > 1e-9; iter++) {
                double w = e.getValue().stream().filter(c -> got.get(c) < wanted.get(c) - 1e-9)
                        .mapToDouble(weight::get).sum();
                if (w <= 0) break;
                double used = 0;
                for (Column c : e.getValue()) {
                    double add = Math.min(wanted.get(c) - got.get(c), pool * weight.get(c) / w);
                    if (add > 0) { got.put(c, got.get(c) + add); used += add; }
                }
                pool -= used; if (used <= 1e-9) break;
            }
            double drawn = 0;
            for (Column c : e.getValue()) {
                double draw = got.get(c); drawn += draw;
                extract(s, ns, c.side(), draw, willLost);
                c.setFoodRations(c.foodRations() + draw);
            }
            bakeBudget.put(e.getKey(), Math.max(0, budget - drawn));
        }
        // 3) Eat: self-supplied share straight from the district, rest from the train.
        for (Column c : columns) {
            Doctrine d = s.doctrine(c.side()); int men = c.men();
            String district = net.nearestNode(c.position()); NodeState ns = s.nodes().get(district);
            double need = men * 0.5, selfWanted = need * (1 - d.transportedShare());
            double self = 0;
            if (selfWanted > 0) {
                self = Math.min(selfWanted * Math.min(1.2, (0.5 + 0.5 * ns.will() / 100.0) * d.extractionFactor()), ns.capacity());
                // Artels still need the district to bake; self-supply
                // comes out of what is left of the same half-day budget.
                self = Math.min(self, Math.min(selfWanted, bakeBudget.getOrDefault(district, 0.0)));
                bakeBudget.put(district, Math.max(0, bakeBudget.getOrDefault(district, 0.0) - self));
                extract(s, ns, c.side(), self, willLost);
            }
            double fromTrain = Math.min(need - self, c.foodRations());
            c.setFoodRations(c.foodRations() - fromTrain);
            double shortfall = need - self - fromTrain;
            c.setHungerFraction(need == 0 ? 0 : Math.max(0, shortfall) / need);
            if (shortfall > need * 0.05) {
                double frac = c.hungerFraction();
                c.setFatigue(c.fatigue() + 18 * frac);
                int lost = c.applyLosses((int) Math.round(men * s.params().starvationLossPerDay() / 2.0 * frac));
                out.add(ev.make(GameEvent.Type.STARVATION, c.side(), c.id(), district,
                        String.format(Locale.ROOT, "%s is short of food (%.0f%% of need unmet, %d sick/deserted)",
                                c.name(), frac * 100, lost)));
            }
        }
    }
    private static boolean enemyAt(GameState s, String node, Side side) {
        for (Column c : s.columns().values())
            if (c.alive() && c.side() != side && !c.position().onEdge() && c.position().nodeId().equals(node)) return true;
        return false;
    }
    private static void extract(GameState s, NodeState ns, Side side, double rations, Map<String, Double> willLost) {
        if (rations <= 0) return;
        ns.setCapacity(ns.capacity() - rations);
        Doctrine d = s.doctrine(side);
        double loss = rations / Math.max(1, ns.initialCapacity()) * 100 * s.params().willLossFactor()
                * (1 - 0.7 * d.cashShare());
        String key = ns.nodeId() + "@" + side;
        loss = Math.min(loss, Math.max(0, 8 * d.pacificationCap() / 2.0 - willLost.getOrDefault(key, 0.0)));
        willLost.merge(key, loss, Double::sum); ns.setWill(ns.will() - loss);
    }
}
