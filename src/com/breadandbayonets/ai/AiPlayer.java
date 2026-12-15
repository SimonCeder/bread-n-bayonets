package com.breadandbayonets.ai;

import com.breadandbayonets.core.*;

import java.util.*;

/**
 * The v1 AI: one code path for both sides. It receives only its own side's
 * {@link Views.SideView} (own columns and magazines, enemy scouting reports
 * with age and uncertainty, district state where it stands) plus the static
 * network inside that view. It never sees Game, GameState or an omniscient
 * view, so every enemy judgement below is made from reports, not reality.
 *
 * <p>What differs between the sides is data, not code: the engine's doctrine
 * parameters (in the view) and a per-column scenario bias in {@link AiPlans}
 * (an axis of nodes, a role, an echelon lag, boldness). Those axes are an AI
 * preference, not a script in the engine: supply, reports and crowding decide
 * when a column actually marches, halts to bake, masses, or gives ground, and
 * a column that is beaten or starving departs from its axis as the situation
 * requires.
 *
 * <p>Supply reasoning mirrors the engine's arithmetic from view data only:
 * magazine throughput times {@link Supply#falloff}, shared between the columns
 * drawing on that magazine, plus the district's baking budget (scaled by
 * willingness where known), shared between the columns in the district and
 * halved on the march. A column halts to bake only when halting actually runs
 * a surplus; if its district cannot feed it, halting forever is worse than
 * marching to a fresh district, so it moves on or falls back on a magazine.
 *
 * <p>Stateless and deterministic: the same view always yields the same orders.
 */
public final class AiPlayer {
    /** One order and why the AI gave it (the reason is for tools and debugging). */
    public record Decision(Order order, String reason) {}

    private final Side side;
    private final Map<String, AiPlans.Plan> plans;

    public AiPlayer(Side side) { this(side, AiPlans.forSide(side)); }
    public AiPlayer(Side side, Map<String, AiPlans.Plan> plans) {
        this.side = side; this.plans = Map.copyOf(plans);
    }
    public Side side() { return side; }

    public List<Order> orders(Views.SideView v) {
        return decide(v).stream().map(Decision::order).toList();
    }

    public List<Decision> decide(Views.SideView v) {
        if (v.side() != side)
            throw new IllegalArgumentException("AI for " + side + " was given the view of " + v.side());
        Ctx c = new Ctx(v);
        List<Decision> out = new ArrayList<>();
        List<Views.ColumnView> cols = new ArrayList<>(v.columns());
        cols.sort(Comparator.comparing(Views.ColumnView::id));
        for (Views.ColumnView col : cols) {
            Decision d = decideColumn(c, col);
            if (d != null) out.add(d);
        }
        return out;
    }

    // ---- per-decision context: the view, and estimates derived from it ----
    private final class Ctx {
        final Views.SideView v; final Network net;
        Ctx(Views.SideView v) { this.v = v; this.net = v.network(); }
        AiPlans.Plan plan(Views.ColumnView c) { return plans.get(c.id()); }
    }

    private Decision decideColumn(Ctx c, Views.ColumnView col) {
        AiPlans.Plan p = c.plan(col);
        if (col.onEdge()) {
            // Orders persist in the engine; a column on a road with a
            // destination (including an engine retreat) is left to march.
            if (col.fatigue() >= 90 && col.hungerFraction() < 0.5 && col.foodDays() > 0.7
                    && reportedMenNear(c, c.net.nearestNode(col.position()), 1.0) <= 300)
                return new Decision(Order.hold(col.id()),
                        "resting on the road: fatigue " + Math.round(col.fatigue()));
            if (col.destinationNodeId() != null) return null;
            return move(col, col.edgeToId(), p == null ? MarchMode.NORMAL : p.mode(),
                    "no orders on a road: march on to " + col.edgeToId());
        }
        if (p == null || p.role() == AiPlans.Role.GARRISON)
            return garrison(c, col, p);
        return switch (p.role()) {
            case ADVANCE -> advance(c, col, p);
            case DELAY, SCREEN -> delay(c, col, p);
            case GARRISON -> garrison(c, col, p);
        };
    }

    // ---- roles -----------------------------------------------------------
    private Decision garrison(Ctx c, Views.ColumnView col, AiPlans.Plan p) {
        // A garrison starving in an exhausted district with no magazine in
        // reach is better marching to the nearest magazine than dissolving.
        if (col.hungerFraction() > 0.35 && col.foodDays() < 0.6) {
            String mag = nearestMagazine(c, col.nodeId());
            if (mag != null && !mag.equals(col.nodeId()))
                return move(col, mag, MarchMode.NORMAL, "starving garrison falls back on its magazine");
        }
        return new Decision(col.fatigue() > 45 ? Order.hold(col.id()) : Order.prepare(col.id()),
                "garrison holds " + col.nodeId());
    }

    private Decision advance(Ctx c, Views.ColumnView col, AiPlans.Plan p) {
        List<String> axis = p.axis();
        int idx = axis.indexOf(col.nodeId());
        if (idx < 0) {                                   // off axis (beaten, spawned, diverted)
            String join = nearestAxisNode(c, col.nodeId(), axis);
            if (join.equals(col.nodeId())) idx = axis.indexOf(join);
            else return marchIfSupplied(c, col, p, join, "rejoining its axis at " + join);
        }
        if (idx >= axis.size() - 1) {
            if (col.hungerFraction() > 0.4 && col.foodDays() < 0.6
                    && haltedIncome(c, col) < dailyNeed(c, col) * 0.6 && idx > 0)
                return move(col, axis.get(idx - 1), MarchMode.NORMAL,
                        "objective cannot feed it: falls back one stage");
            return new Decision(col.fatigue() > 45 ? Order.hold(col.id()) : Order.prepare(col.id()),
                    "on its objective " + col.nodeId());
        }
        String next = axis.get(idx + 1);
        int enemyAtNext = reportedMenNear(c, next, 0.75);
        boolean blocked = enemyAtNext > 300;

        // Echelon and dispersion: brigades do not pile into one district and
        // eat it bare unless a reported enemy makes mass worth the hunger.
        int front = frontIndex(c, p);
        if (!blocked) {
            if (groupNeedsMass(c, p, front) && idx < front)
                return marchIfSupplied(c, col, p, next,
                        "closing up: a reported enemy blocks the vanguard");
            // A column that finds itself at the front is the vanguard,
            // whatever its lag on paper; otherwise a beaten vanguard and a
            // lucky rear brigade deadlock the whole army.
            if (idx < front && idx + 1 > front + 1 - p.lag())
                return halt(col, "echelon: waiting its turn behind the vanguard");
            if (ownMenAt(c, next, col.id()) + ownMenMovingTo(c, next) >= 1800 && col.men() >= 700)
                return halt(col, "dispersion: " + next + " already feeds a brigade");
        } else {
            // Attack only with mass actually here (or already on the road in),
            // judged from reports; a prepared defender is worth much more
            // than his headcount, hence a ratio well above one.
            int friendly = ownMenAt(c, col.nodeId(), null) + ownMenMovingTo(c, next);
            if (!inAttackParty(c, col, p, enemyAtNext, ownMenMovingTo(c, next)))
                return halt(col, "echelon: the attack on " + next + " has mass enough without it");
            if (friendly < p.attackRatio() * enemyAtNext + 150
                    && !(friendly >= enemyAtNext && col.foodDays() < 0.8))
                return halt(col, String.format(Locale.ROOT,
                        "massing: %d here against a reported %d at %s", friendly, enemyAtNext, next));
            // An army that cannot eat where it stands does not wait for a
            // textbook ratio: at parity and out of food it marches.
            return marchIfSupplied(c, col, p, next,
                    String.format(Locale.ROOT, "attacking a reported %d at %s with %d massed",
                            enemyAtNext, next, friendly));
        }
        return marchIfSupplied(c, col, p, next, "advancing to " + next);
    }

    private Decision delay(Ctx c, Views.ColumnView col, AiPlans.Plan p) {
        List<String> axis = p.axis();                    // fallback axis, toward its base
        int idx = axis.indexOf(col.nodeId());
        if (idx < 0) {
            String join = nearestAxisNode(c, col.nodeId(), axis);
            if (!join.equals(col.nodeId()))
                return move(col, join, p.mode(), "rejoining its fallback axis at " + join);
            idx = axis.indexOf(join);
        }
        int local = ownMenWithin(c, col.nodeId(), 1.0);
        int enemy = reportedMenNear(c, col.nodeId(), 2.5);
        String next = idx + 1 < axis.size() ? axis.get(idx + 1) : null;
        if (next != null && enemy > 500 && enemy > p.standRatio() * Math.max(1, local))
            return move(col, next, MarchMode.NORMAL, String.format(Locale.ROOT,
                    "giving ground: a reported %d against %d here", enemy, local));
        if (next != null && supplyHorizonShort(c, col))
            return move(col, next, MarchMode.NORMAL,
                    "giving ground for food: this district is nearly eaten out");
        if (col.hungerFraction() > 0.35 && col.foodDays() < 0.6 && next != null)
            return move(col, next, MarchMode.NORMAL, "hungry: falling back toward supply");
        return new Decision(col.fatigue() > 55 ? Order.hold(col.id()) : Order.prepare(col.id()),
                "holding " + col.nodeId());
    }

    /**
     * Is this column among those needed for the attack? Group columns standing
     * here, vanguard first, until the wanted ratio against the reported enemy
     * is reached; columns already on the road in count first of all.
     */
    private boolean inAttackParty(Ctx c, Views.ColumnView col, AiPlans.Plan p, int enemy, int alreadyMoving) {
        double wanted = p.attackRatio() * enemy + 150;
        List<Views.ColumnView> here = new ArrayList<>();
        for (Views.ColumnView o : c.v.columns()) {
            AiPlans.Plan q = c.plan(o);
            if (!o.onEdge() && o.nodeId().equals(col.nodeId())
                    && q != null && q.group().equals(p.group())) here.add(o);
        }
        here.sort(Comparator.comparingInt((Views.ColumnView o) -> c.plan(o).lag())
                .thenComparing(Comparator.comparingInt(Views.ColumnView::men).reversed())
                .thenComparing(Views.ColumnView::id));
        double mass = alreadyMoving;
        for (Views.ColumnView o : here) {
            if (mass >= wanted) return false;
            mass += o.men();
            if (o.id().equals(col.id())) return true;
        }
        return true;   // not a group column here (should not happen): do not freeze it
    }

    // ---- marching, subject to food and fatigue ---------------------------
    private Decision marchIfSupplied(Ctx c, Views.ColumnView col, AiPlans.Plan p,
                                     String dest, String why) {
        if (dest.equals(col.nodeId())) return halt(col, why);
        double leg = c.net.distanceDays(col.nodeId(), dest);
        double travel = leg / Math.max(0.4, p.mode().speed * (mud(c) ? 0.82 : 1.0));
        // Food wanted in the train: what the march itself will not provide
        // (a moving column draws half a district's baking, and magazine
        // falloff worsens with every stage) plus a reserve to fight on.
        // A light column sheds its train to 60% of carry, so baking beyond
        // that is food thrown away at the first marching half-day.
        double carryCap = p.mode() == MarchMode.LIGHT
                ? c.v.doctrine().carryDays() * 0.6 : c.v.doctrine().carryDays() * 0.92;
        double wanted = Math.min(carryCap, travel * 0.55 + p.reserveFoodDays());
        double income = haltedIncome(c, col), need = dailyNeed(c, col);
        if (col.foodDays() < wanted && income > need * 1.08)
            return halt(col, String.format(Locale.ROOT,
                    "baking pause at %s: %.1f food days, %.1f wanted for %s, district+magazine %.0f/day against %.0f eaten",
                    col.nodeId(), col.foodDays(), wanted, dest, income, need));
        if (col.fatigue() >= p.restFatigue() && income > need * 0.55)
            return halt(col, String.format(Locale.ROOT, "resting at %s: fatigue %.0f",
                    col.nodeId(), col.fatigue()));
        if (col.ammo() < 22 && bestFalloff(c, col.nodeId()) > 0.15 && income > need * 0.8)
            return halt(col, "waiting for ammunition at " + col.nodeId());
        // If halting runs no surplus the column marches anyway: a fresh
        // district ahead beats starving in an exhausted one.
        return move(col, dest, p.mode(), why + String.format(Locale.ROOT,
                " (%.1f food days, fatigue %.0f)", col.foodDays(), col.fatigue()));
    }

    private boolean mud(Ctx c) { return !c.v.date().isAfter(c.v.params().mudUntil()); }

    /** District nearly eaten out and no magazine making up the difference. */
    private boolean supplyHorizonShort(Ctx c, Views.ColumnView col) {
        Views.NodeView known = c.v.knownNodes().get(col.nodeId());
        if (known == null) return false;
        double income = haltedIncome(c, col), need = dailyNeed(c, col);
        double districtUse = Math.max(1, ownMenAt(c, col.nodeId(), null));
        double capacityDays = known.capacity() / districtUse;
        boolean magazineCovers = magazineIncome(c, col, col.nodeId()) > need * 0.75;
        return !magazineCovers && (capacityDays < 4.0 || (income < need * 0.85 && col.foodDays() < 3.0));
    }

    // ---- supply estimates, from the view only ----------------------------
    /** Rations/day the train must provide (the self-supplied share is local). */
    double dailyNeed(Ctx c, Views.ColumnView col) {
        return col.men() * c.v.doctrine().transportedShare();
    }

    double haltedIncome(Ctx c, Views.ColumnView col) {
        return magazineIncome(c, col, col.nodeId()) + districtIncome(c, col, col.nodeId());
    }

    private double bestFalloff(Ctx c, String node) {
        double best = 0;
        for (Views.MagazineView m : c.v.magazines())
            if (m.bread() + m.grain() > 0)
                best = Math.max(best, Supply.falloff(c.net.distanceDays(m.nodeId(), node), c.v.params()));
        return best;
    }

    /** Delivered rations/day from the best magazine, throughput shared by draw. */
    private double magazineIncome(Ctx c, Views.ColumnView col, String node) {
        Views.MagazineView best = null; double bestF = 0;
        for (Views.MagazineView m : c.v.magazines()) {
            if (m.bread() + m.grain() <= 0) continue;
            double f = Supply.falloff(c.net.distanceDays(m.nodeId(), node), c.v.params());
            if (f > bestF) { best = m; bestF = f; }
        }
        if (best == null || bestF <= 0) return 0;
        // The engine shares sent throughput in proportion to wanted/falloff;
        // approximating wanted by men, delivered = throughput*men/sum(men/f).
        double denom = 0;
        for (Views.ColumnView o : c.v.columns()) {
            String at = o.id().equals(col.id()) ? node : c.net.nearestNode(o.position());
            double f = Supply.falloff(c.net.distanceDays(best.nodeId(), at), c.v.params());
            if (f > 0 && bestMagazineNode(c, at) != null && bestMagazineNode(c, at).equals(best.nodeId()))
                denom += o.men() / f;
        }
        double throughput = Math.min(best.throughputPerDay(), best.bread() + best.grain());
        return denom <= 0 ? 0 : Math.min(col.men() * 2.0, throughput * col.men() / denom);
    }

    private String bestMagazineNode(Ctx c, String node) {
        String best = null; double bestF = 0;
        for (Views.MagazineView m : c.v.magazines()) {
            if (m.bread() + m.grain() <= 0) continue;
            double f = Supply.falloff(c.net.distanceDays(m.nodeId(), node), c.v.params());
            if (f > bestF) { best = m.nodeId(); bestF = f; }
        }
        return best;
    }

    /** Halted district draw: baking budget shared as the engine shares it. */
    private double districtIncome(Ctx c, Views.ColumnView col, String node) {
        NodeDef n = c.net.node(node);
        Views.NodeView known = c.v.knownNodes().get(node);
        if (known != null && known.capacity() <= 0) return 0;
        double will = known != null ? known.will() : n.will();
        double budget = n.bakePerDay() * (0.5 + 0.5 * will / 100.0);
        double extraction = c.v.doctrine().extractionFactor();
        Map<String, Double> request = new LinkedHashMap<>();
        for (Views.ColumnView o : c.v.columns()) {
            boolean here = o.id().equals(col.id()) || c.net.nearestNode(o.position()).equals(node);
            if (!here) continue;
            // A column already full asks only for what it eats; a hungry one
            // asks for the whole budget. Capped as in the engine, per day.
            double wanted = Math.min(o.men() * 4.0,
                    Math.max(o.men(), (c.v.doctrine().carryDays() - o.foodDays()) * o.men()));
            request.put(o.id(), Math.min(wanted, budget * extraction));
        }
        double total = request.values().stream().mapToDouble(Double::doubleValue).sum();
        if (total <= 0) return 0;
        double cap = known != null ? Math.min(budget, known.capacity()) : budget;
        return request.getOrDefault(col.id(), 0.0) * Math.min(1, cap / total);
    }

    private String nearestMagazine(Ctx c, String node) {
        String best = null; double bd = 1e18;
        for (Views.MagazineView m : c.v.magazines()) {
            double d = c.net.distanceDays(node, m.nodeId());
            if (d < bd) { bd = d; best = m.nodeId(); }
        }
        return best;
    }

    // ---- reports and friendly mass ---------------------------------------
    /**
     * Reported enemy men within {@code days} of a node. Stale reports fade:
     * full weight for two days, then linearly less. The estimate itself is
     * taken as reported: inflating it for uncertainty as well made every
     * distant corps look half again its size and froze the AI in place.
     */
    int reportedMenNear(Ctx c, String node, double days) {
        double sum = 0;
        for (Views.EnemyReport r : c.v.enemyReports()) {
            if (c.net.distanceDays(node, r.position()) > days) continue;
            double ageDays = r.ageHalfDays() / 2.0;
            double weight = ageDays <= 2 ? 1.0 : Math.max(0.25, 1 - (ageDays - 2) / 6.0);
            sum += r.estimatedMen() * weight;   // the estimate is already uncertain, not kind
        }
        return (int) Math.round(sum);
    }

    private int ownMenAt(Ctx c, String node, String exceptId) {
        int s = 0;
        for (Views.ColumnView o : c.v.columns())
            if (!o.onEdge() && o.nodeId().equals(node) && !o.id().equals(exceptId)) s += o.men();
        return s;
    }
    private int ownMenWithin(Ctx c, String node, double days) {
        int s = 0;
        for (Views.ColumnView o : c.v.columns())
            if (c.net.distanceDays(node, o.position()) <= days) s += o.men();
        return s;
    }
    private int ownMenMovingTo(Ctx c, String node) {
        int s = 0;
        for (Views.ColumnView o : c.v.columns())
            if (o.onEdge() && node.equals(o.destinationNodeId())) s += o.men();
        return s;
    }

    /** Furthest axis index any column of the group has reached or is marching to. */
    private int frontIndex(Ctx c, AiPlans.Plan p) {
        int front = 0;
        for (Views.ColumnView o : c.v.columns()) {
            AiPlans.Plan q = c.plan(o);
            if (q == null || !q.group().equals(p.group())) continue;
            front = Math.max(front, axisIndexOf(c, o, p.axis()));
        }
        return front;
    }
    private int axisIndexOf(Ctx c, Views.ColumnView o, List<String> axis) {
        if (o.onEdge()) {
            int to = axis.indexOf(o.edgeToId()), from = axis.indexOf(o.nodeId());
            return Math.max(to, from);
        }
        int i = axis.indexOf(o.nodeId());
        return i >= 0 ? i : axis.indexOf(nearestAxisNode(c, o.nodeId(), axis));
    }
    /** A reported enemy ahead of the front, and not mass enough there to attack it. */
    private boolean groupNeedsMass(Ctx c, AiPlans.Plan p, int front) {
        if (front + 1 >= p.axis().size()) return false;
        int enemy = reportedMenNear(c, p.axis().get(front + 1), 0.75);
        if (enemy <= 800) return false;
        int there = ownMenAt(c, p.axis().get(front), null)
                + ownMenMovingTo(c, p.axis().get(front + 1)) + ownMenMovingTo(c, p.axis().get(front));
        return there < p.attackRatio() * enemy + 150;
    }
    private String nearestAxisNode(Ctx c, String node, List<String> axis) {
        String best = axis.get(0); double bd = 1e18;
        for (String a : axis) {
            double d = c.net.distanceDays(node, a);
            if (d < bd - 1e-9) { bd = d; best = a; }
        }
        return best;
    }

    private Decision halt(Views.ColumnView col, String why) {
        return new Decision(col.fatigue() > 35 ? Order.hold(col.id()) : Order.prepare(col.id()), why);
    }
    private Decision move(Views.ColumnView col, String dest, MarchMode mode, String why) {
        return new Decision(Order.move(col.id(), dest, mode).withIssuer("ai-" + side.id(), -1, -1), why);
    }
}
