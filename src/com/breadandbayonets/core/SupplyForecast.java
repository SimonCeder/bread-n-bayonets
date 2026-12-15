package com.breadandbayonets.core;

import java.util.*;

/**
 * Shared supply arithmetic for a shell and an AI, computed from a side view
 * only. This mirrors one day of {@link Supply} as closely as that view allows:
 * magazine throughput and falloff shared between the own columns drawing on
 * the best magazine, then the district's willingness-scaled baking budget as
 * an extraction-weighted pool shared per man (moving columns at half weight,
 * unused shares redistributed), then any self-supplied share out of what is
 * left of that same nominal budget. It is an estimate, labelled as such by
 * callers: the engine runs half-days, other columns move and fight, district
 * willingness falls as it is eaten, and an enemy the view cannot see may be
 * eating from the same district. A district the side does not currently know
 * is reported unknown ({@code known == false}, district figures NaN), never
 * filled in from the initial data. The view's doctrine must be the column's
 * own, which is true of every side view.
 */
public final class SupplyForecast {
    private SupplyForecast() {}

    /**
     * Expected rations per day for one column in one district.
     * {@code districtBudgetPerDay} is paper baking scaled by willingness;
     * {@code districtPoolPerDay} is what the columns present can actually
     * draw from it together (doctrine extraction, halved for columns on the
     * march, capped by capacity left). {@code magazineNodeId} is the best
     * magazine in reach, or the nearest own magazine when none is in reach
     * ({@code magazineFalloff == 0}), or null when the side has none.
     */
    public record Balance(boolean known, double eatenPerDay, double districtPerDay,
                          double selfSupplyPerDay, double magazinePerDay,
                          String magazineNodeId, double magazineDistanceDays,
                          double magazineFalloff, double paperBakePerDay,
                          double districtBudgetPerDay, double districtPoolPerDay,
                          int menSharingDistrict, double capacityLeft, double will,
                          String limitingFactor) {
        public double totalPerDay() {
            return (known ? districtPerDay + selfSupplyPerDay : 0) + magazinePerDay;
        }
        public double netPerDay() { return totalPerDay() - eatenPerDay; }
    }

    /** What a column wants into its train in a day: the transported share of
     *  the day's eating plus the gap in the train, intake-capped. The
     *  self-supplied share is counted separately, out of the same budget. */
    private static double wantedPerDay(Doctrine d, Views.ColumnView c) {
        double trainNeed = c.men() * d.transportedShare();
        return Math.min(c.men() * 4.0,
                Math.max(trainNeed, (d.carryDays() - c.foodDays()) * c.men() + trainNeed));
    }

    /**
     * Balance for {@code col} standing in {@code nodeId}'s district, halted or
     * on the march. Other own columns are assumed to stay where the view puts
     * them (one on a road at half district weight, as the engine has it).
     */
    public static Balance balance(Views.SideView v, Views.ColumnView col, String nodeId, boolean moving) {
        Network net = v.network(); Doctrine d = v.doctrine();
        NodeDef n = net.node(nodeId);
        List<Views.ColumnView> own = v.columns().stream().filter(c -> c.side() == col.side()).toList();
        Map<String, Position> at = new LinkedHashMap<>();
        for (Views.ColumnView c : own)
            at.put(c.id(), c.id().equals(col.id()) ? Position.at(nodeId) : c.position());
        Map<String, Double> wanted = new LinkedHashMap<>();
        own.forEach(c -> wanted.put(c.id(), wantedPerDay(d, c)));

        // 1) Magazines, in the engine's order: best falloff with food or
        // ammunition (grain counts once a day's throughput has baked it),
        // sent throughput shared in proportion to wanted/falloff.
        Map<String, Views.MagazineView> bestOf = new LinkedHashMap<>();
        Map<String, Double> falloffOf = new LinkedHashMap<>(), delivered = new LinkedHashMap<>();
        for (Views.ColumnView c : own) {
            Views.MagazineView best = null; double bestF = 0;
            for (Views.MagazineView m : v.magazines()) {
                if (m.side() != c.side()) continue;
                double f = Supply.falloff(net.distanceDays(m.nodeId(), at.get(c.id())), v.params());
                double bread = m.bread() + Math.min(m.grain(), m.throughputPerDay());
                if (f > bestF && (bread > 0 || m.ammo() > 0)) { best = m; bestF = f; }
            }
            if (best != null) { bestOf.put(c.id(), best); falloffOf.put(c.id(), bestF); }
            delivered.put(c.id(), 0.0);
        }
        Map<String, List<Views.ColumnView>> byMagazine = new LinkedHashMap<>();
        for (Views.ColumnView c : own) if (bestOf.containsKey(c.id()))
            byMagazine.computeIfAbsent(bestOf.get(c.id()).nodeId(), k -> new ArrayList<>()).add(c);
        for (List<Views.ColumnView> group : byMagazine.values()) {
            Views.MagazineView m = bestOf.get(group.get(0).id());
            double bread = m.bread() + Math.min(m.grain(), m.throughputPerDay());
            double sentNeeded = group.stream()
                    .mapToDouble(c -> wanted.get(c.id()) / falloffOf.get(c.id())).sum();
            double scale = sentNeeded <= 0 ? 0
                    : Math.min(1, Math.min(bread, m.throughputPerDay()) / sentNeeded);
            group.forEach(c -> delivered.put(c.id(), wanted.get(c.id()) * scale));
        }
        Views.MagazineView mag = bestOf.get(col.id());
        double magFalloff = falloffOf.getOrDefault(col.id(), 0.0);
        if (mag == null)                       // nearest own magazine, to say how far out of reach
            for (Views.MagazineView m : v.magazines())
                if (m.side() == col.side() && (mag == null
                        || net.distanceDays(m.nodeId(), Position.at(nodeId))
                           < net.distanceDays(mag.nodeId(), Position.at(nodeId)))) mag = m;
        double magDays = mag == null ? Double.NaN : net.distanceDays(mag.nodeId(), Position.at(nodeId));
        double magazine = delivered.getOrDefault(col.id(), 0.0);

        List<Views.ColumnView> here = own.stream()
                .filter(c -> net.nearestNode(at.get(c.id())).equals(nodeId)).toList();
        int sharing = here.stream().mapToInt(Views.ColumnView::men).sum();
        Views.NodeView known = v.knownNodes().get(nodeId);
        if (known == null)
            return new Balance(false, col.men(), Double.NaN, Double.NaN, magazine,
                    mag == null ? null : mag.nodeId(), magDays, magFalloff,
                    n == null ? Double.NaN : n.bakePerDay(), Double.NaN, Double.NaN,
                    sharing, Double.NaN, Double.NaN, "district stocks unknown");

        // 2) The district pool and per-man shares, exactly as Supply has them.
        double budget = n.bakePerDay() * (0.5 + 0.5 * known.will() / 100.0);
        Map<String, Double> weight = new LinkedHashMap<>(), got = new LinkedHashMap<>(),
                want = new LinkedHashMap<>();
        for (Views.ColumnView c : here) {
            boolean moves = c.id().equals(col.id()) ? moving : c.onEdge();
            weight.put(c.id(), c.men() * d.extractionFactor() * (moves ? 0.5 : 1.0));
            got.put(c.id(), 0.0);
            want.put(c.id(), Math.max(0, wanted.get(c.id()) - delivered.get(c.id())));
        }
        double pool = sharing <= 0 ? 0 : Math.min(known.capacity(),
                budget * weight.values().stream().mapToDouble(Double::doubleValue).sum() / sharing);
        double left = pool;
        for (int iter = 0; iter < 8 && left > 1e-9; iter++) {
            double w = here.stream().filter(c -> got.get(c.id()) < want.get(c.id()) - 1e-9)
                    .mapToDouble(c -> weight.get(c.id())).sum();
            if (w <= 0) break;
            double used = 0;
            for (Views.ColumnView c : here) {
                double add = Math.min(want.get(c.id()) - got.get(c.id()), left * weight.get(c.id()) / w);
                if (add > 0) { got.merge(c.id(), add, Double::sum); used += add; }
            }
            left -= used; if (used <= 1e-9) break;
        }
        double drawn = got.values().stream().mapToDouble(Double::doubleValue).sum();

        // 3) Self-supply out of what is left of the same nominal budget, in
        // the engine's column order; it creates no second budget.
        double remaining = Math.max(0, budget - drawn), capacity = known.capacity() - drawn;
        Map<String, Double> self = new LinkedHashMap<>();
        List<Views.ColumnView> sorted = new ArrayList<>(here);
        sorted.sort(Comparator.comparing(Views.ColumnView::id));
        for (Views.ColumnView c : sorted) {
            double selfWanted = c.men() * (1 - d.transportedShare());
            double s = selfWanted <= 0 ? 0 : Math.min(selfWanted * Math.min(1.2,
                    (0.5 + 0.5 * known.will() / 100.0) * d.extractionFactor()),
                    Math.min(capacity, Math.min(selfWanted, remaining)));
            s = Math.max(0, s); self.put(c.id(), s); remaining -= s; capacity -= s;
        }
        double district = got.getOrDefault(col.id(), 0.0);
        double selfSupply = self.getOrDefault(col.id(), 0.0);
        double net_ = district + selfSupply + magazine - col.men();
        String limiting;
        if (known.capacity() <= 1) limiting = "district exhausted";
        else if (net_ >= 0) limiting = "none";
        else if (known.capacity() < budget) limiting = "district nearly exhausted";
        else if (sharing > col.men() && pool < sharing) limiting = "district baking shared";
        else if (moving) limiting = "marching (half district draw)";
        else if (magFalloff <= 0) limiting = "out of magazine reach";
        else if (magazine <= 1) limiting = "magazine empty";
        else limiting = "district baking and magazine throughput shared";
        return new Balance(true, col.men(), district, selfSupply, magazine,
                mag == null ? null : mag.nodeId(), magDays, magFalloff, n.bakePerDay(),
                budget, pool, sharing, known.capacity(), known.will(), limiting);
    }
}
