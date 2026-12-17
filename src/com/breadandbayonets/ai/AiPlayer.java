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
 * <p>Supply reasoning is {@link SupplyForecast}, the same arithmetic the
 * shell shows the human, from view data only: magazine throughput and
 * falloff shared between the columns drawing on that magazine, plus the
 * district's willingness-scaled baking pool shared per man and halved on
 * the march, plus any self-supplied share out of that same budget, all
 * against the full ration the men eat. An unknown district is unknown,
 * not its initial data. A column halts to bake only when halting actually runs
 * a surplus; if its district cannot feed it, halting forever is worse than
 * marching to a fresh district, so it moves on or falls back on a magazine.
 *
 * <p>Detachments are generic, because an honest AI cannot know a distant
 * garrison is weak: a front advancing column with a long leg ahead (or one
 * halting to bake or rest before a fair leg), no detachment out and no reported
 * enemy needing mass, sends a light vanguard up to two axis stages on; a
 * delaying corps that is holding puts a screen on the road it came down.
 * Detachments are then driven by their mission in the view, fall back on the
 * parent when spent or overmatched, and rejoin in the engine. It will sometimes
 * lose men doing this; the measurements report that rather than hiding it.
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
            Decision detach = maybeDetach(c, col, d);
            if (detach != null) out.add(detach);
        }
        return out;
    }

    // ---- per-decision context: the view, and estimates derived from it ----
    private final class Ctx {
        final Views.SideView v; final Network net;
        int plannedDetachments; final Set<String> plannedMissions = new HashSet<>();
        Ctx(Views.SideView v) { this.v = v; this.net = v.network(); }
        AiPlans.Plan plan(Views.ColumnView c) { return plans.get(c.id()); }
    }

    private Decision decideColumn(Ctx c, Views.ColumnView col) {
        if (col.detachment()) return detachment(c, col);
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


    // ---- detachments: creation trigger and mission behaviour -------------
    private Decision maybeDetach(Ctx c, Views.ColumnView col, Decision normal) {
        AiPlans.Plan p = c.plan(col);
        Params par = c.v.params();
        if (p == null || col.onEdge() || col.detachment() || col.men() < par.detachParentMinMen()
                || col.foodDays() < 0.5 || col.fatigue() > 78 || col.ammo() < 30) return null;
        long active = c.v.columns().stream().filter(x -> x.parentColumnId() != null).count();
        if (active + c.plannedDetachments >= par.detachPerSide()
                || c.v.columns().stream().anyMatch(x -> col.id().equals(x.parentColumnId()))) return null;
        int now = (c.v.turn() - 1) * 4 + c.v.halfDayInTurn();
        if (c.v.events().stream().anyMatch(e -> e.columnId() != null
                && e.columnId().startsWith(col.id() + "_det") && e.message().contains(" detaches ")
                && now - e.halfDay() < 40)) return null;   // no fortnightly screen loop
        int idx = p.axis().indexOf(col.nodeId());
        if (idx < 0) return null;
        Mission mission; String objective; int size; String why;
        if (p.role() == AiPlans.Role.ADVANCE) {
            if (idx >= p.axis().size() - 1 || idx < frontIndex(c, p)) return null;
            String next = p.axis().get(idx + 1);
            double leg = c.net.distanceDays(col.nodeId(), next);
            boolean halting = normal != null && normal.order().type() != Order.Type.MOVE
                    && (normal.reason().startsWith("baking pause")
                        || normal.reason().startsWith("resting")
                        || normal.reason().startsWith("waiting for ammunition"));
            if (leg < 3.5 && !(halting && leg >= 3)) return null;
            if (reportedMenNear(c, col.nodeId(), 1.5) > 650
                    || reportedMenNear(c, next, 0.75) > 650) return null;
            objective = p.axis().get(Math.min(idx + 2, p.axis().size() - 1));
            if (reportedMenNear(c, objective, 0.75) > 900) objective = next;
            mission = objective.equals(p.axis().get(p.axis().size() - 1))
                    ? Mission.RAID : Mission.VANGUARD;   // the axis objective itself: a night approach
            size = Math.max(140, Math.min(300, (int) Math.round(col.men() * 0.12)));
            why = (halting ? "halting with a long leg ahead" : "a long leg ahead")
                    + ", no detachment out and no reported enemy needing mass";
        } else if (p.role() == AiPlans.Role.DELAY || p.role() == AiPlans.Role.SCREEN) {
            if (col.men() < 1000 || normal == null || normal.order().type() == Order.Type.MOVE) return null;
            List<String> candidates = new ArrayList<>();
            if (idx > 0) candidates.add(p.axis().get(idx - 1));
            for (String n : c.net.neighbours(col.nodeId()))
                if (!p.axis().contains(n) && !candidates.contains(n)) candidates.add(n);
            objective = null;
            for (String n : candidates)
                if (c.net.distanceDays(col.nodeId(), n) <= 4 && reportedMenNear(c, n, 0.75) <= 800) {
                    objective = n; break;
                }
            if (objective == null) return null;
            mission = Mission.SCREEN;
            size = Math.max(140, Math.min(220, (int) Math.round(col.men() * 0.10)));
            why = "holding, and the road behind it should be watched";
        } else return null;
        String key = mission + "@" + objective;
        Mission chosen = mission; String target = objective;
        if (c.plannedMissions.contains(key) || c.v.columns().stream().anyMatch(x ->
                x.mission() == chosen && target.equals(x.missionNodeId()))) return null;
        int foot = col.units().stream().filter(u -> u.guns() == 0
                && !u.type().equalsIgnoreCase("artillery")).mapToInt(Views.UnitView::men).sum();
        size = Math.min(size, Math.min(foot, Math.min(par.detachMaxMen(),
                Math.min((int) (col.men() * par.detachMaxShare()), col.men() - par.detachParentKeepMen()))));
        if (size < par.detachMinMen()) return null;
        c.plannedDetachments++; c.plannedMissions.add(key);
        return new Decision(Order.detach(col.id(), new Order.DetachSpec(size,
                Order.Composition.LIGHT, mission, objective, MarchMode.LIGHT))
                .withIssuer("ai-" + side.id(), -1, -1),
                "detaches a " + mission.name().toLowerCase(Locale.ROOT) + " of " + size
                        + " toward " + objective + ": " + why);
    }

    private Decision detachment(Ctx c, Views.ColumnView col) {
        Views.ColumnView parent = col.parentColumnId() == null ? null : c.v.column(col.parentColumnId());
        String objective = col.missionNodeId();
        if (col.onEdge()) {
            if (col.destinationNodeId() != null) {
                int enemy = reportedMenNear(c, col.destinationNodeId(), 0.75);
                if (enemy > col.men() * 2.5 && col.mission() != Mission.SCREEN
                        && col.destinationNodeId().equals(objective))
                    return move(col, col.nodeId(), MarchMode.LIGHT,
                            "detachment turns back: a reported " + enemy + " ahead of " + col.men());
                if (col.fatigue() >= 86 && col.foodDays() > 0.7
                        && reportedMenNear(c, c.net.nearestNode(col.position()), 1.0) <= 300)
                    return new Decision(Order.hold(col.id()),
                            "detachment rests on the road: fatigue " + Math.round(col.fatigue()));
                return null;                    // orders persist; it eats on the road
            }
            return move(col, objective != null ? objective : col.edgeToId(), MarchMode.LIGHT,
                    "detachment marches on");
        }
        boolean spent = col.ammo() < 18 || col.men() < 100
                || (col.hungerFraction() > 0.4 && col.foodDays() < 0.6);
        int enemyNear = reportedMenNear(c, col.nodeId(), 1.5);
        boolean atObjective = objective != null && objective.equals(col.nodeId());
        if ((spent || (enemyNear > col.men() * 1.6 && !atObjective)
                || enemyNear > col.men() * 2.5) && parent != null) {
            String home = c.net.nearestNode(parent.position());
            if (!home.equals(col.nodeId()))
                return move(col, home, MarchMode.LIGHT, spent
                        ? "spent detachment falls back on its parent"
                        : "overmatched detachment falls back on its parent");
        }
        if (parent != null && objective != null && !atObjective
                && c.net.distanceDays(objective, parent.position())
                        < c.net.distanceDays(objective, col.position()) - 1.0) {
            String home = c.net.nearestNode(parent.position());
            if (!home.equals(col.nodeId()))
                return move(col, home, MarchMode.LIGHT, "no longer ahead of its parent: rejoins it");
        }
        if (objective == null || atObjective)
            return new Decision(col.fatigue() > 45 ? Order.hold(col.id()) : Order.prepare(col.id()),
                    "detachment holds " + col.nodeId() + " (" + col.mission().name().toLowerCase(Locale.ROOT) + ")");
        if (col.fatigue() >= 88)
            return new Decision(Order.hold(col.id()), "detachment rests: fatigue " + Math.round(col.fatigue()));
        if (col.foodDays() < 0.4 && haltedIncome(c, col) > dailyNeed(c, col) * 1.1)
            return new Decision(Order.hold(col.id()), "detachment bakes a day at " + col.nodeId());
        return move(col, objective,
                col.mission() == Mission.RAID && c.net.distanceDays(col.nodeId(), objective) <= 2
                        ? MarchMode.FORCED : MarchMode.LIGHT,
                "detachment (" + col.mission().name().toLowerCase(Locale.ROOT) + ") toward " + objective);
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

    // ---- supply estimates: the shared forecast, from the view only -------
    /** Rations/day the men eat, in full: self-supply comes out of the same
     *  district budget as the official draw, so it is income, not a discount. */
    double dailyNeed(Ctx c, Views.ColumnView col) {
        return col.men();
    }

    double haltedIncome(Ctx c, Views.ColumnView col) {
        return SupplyForecast.balance(c.v, col, col.nodeId(), false).totalPerDay();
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
        return SupplyForecast.balance(c.v, col, node, false).magazinePerDay();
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
