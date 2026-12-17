package com.breadandbayonets.core;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

/**
 * The headless engine. A shell (Swing now, anything later) or an AI talks to it
 * only through submitOrders(), viewFor(side) and the events executeTurn()
 * returns. Time: 2-day order turns of 4 half-days; executeTurn() runs the rest
 * of the turn but stops after a half-day in which contact led to battle, so new
 * orders can be given before calling it again. Orders persist until replaced.
 * No AWT/Swing, no presentation assumptions, deterministic per seed.
 */
public final class Game {
    static final class Events {
        private final GameState s; Events(GameState s) { this.s = s; }
        GameEvent make(GameEvent.Type t, Side side, String col, String node, String msg) {
            return new GameEvent(s.turn(), s.date(), s.halfDaysElapsed(), t, side, col, node, msg);
        }
    }
    private final GameState state; private final CombatResolver resolver; private final Events ev;

    public Game(Scenario scenario, long seed) { this(scenario, seed, new BasicCombatResolver()); }
    public Game(Scenario scenario, long seed, CombatResolver resolver) {
        state = new GameState(scenario, seed); this.resolver = resolver; ev = new Events(state);
        scout(new ArrayList<>());
    }
    private Game(GameState s, CombatResolver r) { state = s; resolver = r; ev = new Events(s); }
    public static Game load(Path dataDir, long seed) throws IOException {
        return new Game(DataLoader.load(dataDir), seed);
    }
    /** Independent deep copy (including RNG), e.g. for AI lookahead on known state. */
    public Game copy() { return new Game(state.copy(), resolver); }
    /** Full state: engine, debug and measurement tools only. AI/UI use views. */
    public GameState state() { return state; }
    public Scenario scenario() { return state.scenario(); }
    public Network network() { return state.network(); }
    public Params params() { return state.params(); }
    public LocalDate date() { return state.date(); }
    public int turn() { return state.turn(); }
    public boolean finished() { return state.finished(); }
    public int halfDaysRemainingInTurn() { return state.halfDaysRemainingInTurn(); }

    /** Validate and set orders for one side; returns errors for rejected orders. */
    public List<String> submitOrders(Side side, List<Order> orders) {
        List<String> errors = new ArrayList<>();
        for (Order o : orders) {
            Column c = state.column(o.columnId());
            if (c == null || !c.alive()) { errors.add("unknown/dead column " + o.columnId()); continue; }
            if (c.side() != side) { errors.add(o.columnId() + " is not " + side.id()); continue; }
            if (o.type() == Order.Type.MOVE) {
                if (o.destinationNodeId() == null || !network().hasNode(o.destinationNodeId())) {
                    errors.add(o.columnId() + ": unknown destination " + o.destinationNodeId()); continue;
                }
                if (Double.isInfinite(network().distanceDays(o.destinationNodeId(), c.position()))) {
                    errors.add(o.columnId() + ": " + o.destinationNodeId() + " unreachable"); continue;
                }
            }
            if (o.type() == Order.Type.DETACH) {
                String err = detach(c, o.spec());
                if (err != null) errors.add(err);
                continue;                       // the parent's own order stands
            }
            if (o.type() == Order.Type.PREPARE && c.position().onEdge()) {
                errors.add(o.columnId() + ": cannot prepare on a road"); continue;
            }
            c.setOrder(o.issuedHalfDay() < 0
                    ? o.withIssuer(o.issuer(), state.halfDaysElapsed(), state.halfDaysElapsed()) : o);
        }
        return errors;
    }

    /** Run the rest of this 2-day turn, stopping after a battle half-day. */
    public Views.TurnResult executeTurn() {
        List<GameEvent> all = new ArrayList<>(); int steps = 0; boolean stopped = false;
        while (!state.finished() && steps < 4) {
            int remaining = state.halfDaysRemainingInTurn();
            Views.TurnResult r = executeHalfDay();
            all.addAll(r.events()); steps++;
            if (r.stoppedForContact()) { stopped = true; break; }
            if (remaining == 1) break;                       // turn boundary reached
        }
        return new Views.TurnResult(all, steps, stopped, state.finished());
    }

    public Views.TurnResult executeHalfDay() {
        if (state.finished()) return new Views.TurnResult(List.of(), 0, false, true);
        List<GameEvent> out = new ArrayList<>();
        if (state.halfDayInTurn() == 0)
            out.add(ev.make(GameEvent.Type.TURN, null, null, null,
                    "Turn " + state.turn() + ", " + state.date()));
        reinforcements(out);
        List<Column> columns = sortedAlive();
        for (Column c : columns) { c.setMovedThisStep(false); c.setArrivalFraction(0); }
        for (Column c : columns) move(c, out);
        boolean contact = battles(out);
        mergeDetachments(out);
        disperseVolunteers(out);
        joinVolunteers(out);
        captureMagazines(out);
        Supply.step(state, out, ev);
        scout(out);
        state.log().addAll(out);
        state.setHalfDaysElapsed(state.halfDaysElapsed() + 1);
        return new Views.TurnResult(out, 1, contact, state.finished());
    }

    private List<Column> sortedAlive() {
        List<Column> r = new ArrayList<>(state.columns().values());
        r.removeIf(c -> !c.alive()); r.sort(Comparator.comparing(Column::id)); return r;
    }
    private void reinforcements(List<GameEvent> out) {
        for (Scenario.Reinforcement r : scenario().reinforcements()) {
            if (state.date().isBefore(r.date()) || !state.arrivedReinforcements().add(r.columnId())) continue;
            Column c = new Column(r.columnId(), r.side(), r.name(), r.commander(),
                    Position.at(r.nodeId()), 0, 80, 10, r.note());
            for (Unit u : r.units()) c.units().add(u.copy());
            c.setFoodRations(c.men() * state.doctrine(r.side()).carryDays() * 0.8);
            state.columns().put(c.id(), c);
            out.add(ev.make(GameEvent.Type.REINFORCEMENT, r.side(), c.id(), r.nodeId(),
                    r.name() + " arrives at " + network().node(r.nodeId()).name() + " (" + c.men() + " men)"));
        }
    }


    // ---- detachments ------------------------------------------------------
    private List<Column> activeDetachments() {
        return sortedAlive().stream().filter(c -> c.parentColumnId() != null).toList();
    }
    /** Why this column may not detach that many men now, or null. For UI tooltips. */
    public String detachProblem(String columnId, int men) {
        Column c = state.column(columnId);
        if (c == null || !c.alive()) return "unknown/dead column " + columnId;
        return detachProblem(c, new Order.DetachSpec(men, Order.Composition.LIGHT,
                Mission.VANGUARD, null, MarchMode.LIGHT));
    }
    private String detachProblem(Column c, Order.DetachSpec spec) {
        Params p = params();
        if (spec == null || spec.mission() == null || spec.mission() == Mission.NONE
                || spec.composition() == null) return c.id() + ": detachment needs a mission and composition";
        if (c.detachment()) return c.id() + ": a detachment does not shed detachments";
        if (c.position().onEdge()) return c.id() + ": detachments are shed at a node only";
        if (c.men() < p.detachParentMinMen())
            return c.id() + ": too small to detach (" + c.men() + " men, " + p.detachParentMinMen() + " needed)";
        if (spec.men() < p.detachMinMen() || spec.men() > p.detachMaxMen())
            return c.id() + ": detachment must be " + p.detachMinMen() + "-" + p.detachMaxMen() + " men";
        if (spec.men() > c.men() * p.detachMaxShare())
            return c.id() + ": a detachment is at most a third of its parent";
        if (c.men() - spec.men() < p.detachParentKeepMen())
            return c.id() + ": the parent must keep " + p.detachParentKeepMen() + " men";
        if (activeDetachments().stream().filter(d -> c.id().equals(d.parentColumnId())).count()
                >= p.detachPerParent())
            return c.id() + ": it already has a detachment out";
        if (activeDetachments().stream().filter(d -> d.side() == c.side()).count() >= p.detachPerSide())
            return c.id() + ": the side already has " + p.detachPerSide() + " detachments out";
        if (spec.objectiveNodeId() != null && !network().hasNode(spec.objectiveNodeId()))
            return c.id() + ": unknown detachment objective " + spec.objectiveNodeId();
        int foot = c.units().stream().filter(u -> u.guns() == 0
                && !u.type().equalsIgnoreCase("artillery")).mapToInt(Unit::men).sum();
        if (foot < spec.men()) return c.id() + ": not enough men without the guns";
        return null;
    }
    /** Shed a detachment at order time; returns an error or null. Men and food conserved. */
    private String detach(Column parent, Order.DetachSpec spec) {
        String problem = detachProblem(parent, spec);
        if (problem != null) return problem;
        int parentMen = parent.men();
        Map<Unit, Integer> taken = composition(parent, spec);
        Scenario.Subcommander sub = null;
        for (Scenario.Subcommander x : scenario().subcommanders())
            if (x.columnId().equals(parent.id()) && !state.usedSubcommanders().contains(x.name())) sub = x;
        if (sub != null) state.usedSubcommanders().add(sub.name());
        String id = parent.id() + "_det" + state.nextDetachmentNumber(parent.id());
        Column d = new Column(id, parent.side(),
                sub != null ? sub.name() + "'s detachment" : parent.name() + " detachment",
                sub != null ? sub.name() : "unknown", parent.position(), 0,
                parent.ammo(), parent.fatigue(), sub != null ? sub.note() : "");
        for (var e : taken.entrySet()) {
            if (e.getValue() <= 0) continue;
            Unit u = e.getKey(); u.setMen(u.men() - e.getValue());
            d.units().add(new Unit(u.type(), u.name(), e.getValue(), 0, u.quality(), u.note()));
        }
        parent.units().removeIf(u -> u.men() <= 0 && u.guns() <= 0);
        double food = parent.foodRations() * spec.men() / parentMen;   // no free rations
        parent.setFoodRations(parent.foodRations() - food); d.setFoodRations(food);
        d.setParentColumnId(parent.id()); d.setMission(spec.mission());
        d.setMissionNodeId(spec.objectiveNodeId()); d.setDetachment(true);
        d.setCommanderQuality(sub != null ? sub.quality() : 3);
        d.setCreatedHalfDay(state.halfDaysElapsed()); d.setHungerFraction(parent.hungerFraction());
        MarchMode mode = spec.mode() == null ? MarchMode.LIGHT : spec.mode();
        if (spec.objectiveNodeId() != null && !spec.objectiveNodeId().equals(parent.position().nodeId()))
            d.setOrder(Order.move(id, spec.objectiveNodeId(), mode));
        else if (spec.mission() == Mission.GARRISON) d.setOrder(Order.prepare(id));
        else d.setOrder(Order.hold(id));
        state.columns().put(id, d); state.addDetachmentCreated(parent.side());
        state.log().add(ev.make(GameEvent.Type.INFO, parent.side(), id, parent.position().nodeId(),
                parent.name() + " detaches " + d.name() + " (" + d.men() + " men, "
                        + spec.mission().name().toLowerCase(Locale.ROOT)
                        + (spec.objectiveNodeId() == null ? ""
                           : " toward " + network().node(spec.objectiveNodeId()).name()) + ")"));
        return null;
    }
    private Map<Unit, Integer> composition(Column parent, Order.DetachSpec spec) {
        List<Unit> avail = parent.units().stream().filter(u -> u.men() > 0 && u.guns() == 0
                && !u.type().equalsIgnoreCase("artillery")).toList();
        Map<Unit, Integer> out = new LinkedHashMap<>();
        if (spec.composition() == Order.Composition.BALANCED) {
            int total = avail.stream().mapToInt(Unit::men).sum(), done = 0;
            List<Unit> byFrac = new ArrayList<>(avail);
            for (Unit u : avail) {
                int n = (int) Math.floor((double) spec.men() * u.men() / total);
                out.put(u, n); done += n;
            }
            byFrac.sort(Comparator.comparingDouble((Unit u) ->
                    -(((double) spec.men() * u.men() / total) % 1.0)).thenComparing(Unit::name));
            for (Unit u : byFrac) {
                if (done >= spec.men()) break;
                if (out.get(u) < u.men()) { out.merge(u, 1, Integer::sum); done++; }
            }
            return out;
        }
        List<String> order = spec.composition() == Order.Composition.LIGHT
                ? List.of("jaeger", "cavalry", "cossack", "infantry", "militia")
                : List.of("infantry", "jaeger", "militia", "cavalry", "cossack");
        int left = spec.men();
        for (String type : order) for (Unit u : avail) {
            if (left <= 0) break;
            if (!u.type().equalsIgnoreCase(type)) continue;
            int n = Math.min(left, u.men()); out.put(u, n); left -= n;
        }
        for (Unit u : avail) {                     // any type the preset did not name
            if (left <= 0) break;
            int n = Math.min(left, u.men() - out.getOrDefault(u, 0));
            if (n > 0) { out.merge(u, n, Integer::sum); left -= n; }
        }
        return out;
    }
    /** A detachment that ends a half-day with its parent rejoins it (not in the half-day it was shed). */
    private void mergeDetachments(List<GameEvent> out) {
        for (Column d : activeDetachments()) {
            Column parent = state.column(d.parentColumnId());
            if (parent == null || !parent.alive()) { d.setParentColumnId(null); continue; }
            if (d.createdHalfDay() >= state.halfDaysElapsed() || d.position().onEdge()
                    || parent.position().onEdge()
                    || !d.position().nodeId().equals(parent.position().nodeId())) continue;
            int volunteers = d.volunteerMen();
            d.units().removeIf(Unit::volunteer);   // the parishes do not join the brigade
            int total = parent.men() + d.men();
            if (total > 0) {
                parent.setAmmo((parent.ammo() * parent.men() + d.ammo() * d.men()) / total);
                parent.setFatigue((parent.fatigue() * parent.men() + d.fatigue() * d.men()) / total);
            }
            parent.setFoodRations(parent.foodRations() + d.foodRations());
            for (Unit u : d.units()) {
                Unit match = parent.units().stream().filter(x -> x.name().equals(u.name())
                        && x.type().equals(u.type())).findFirst().orElse(null);
                if (match != null) match.setMen(match.men() + u.men());
                else parent.units().add(u.copy());
            }
            state.columns().remove(d.id());
            out.add(ev.make(GameEvent.Type.INFO, d.side(), parent.id(), parent.position().nodeId(),
                    d.name() + " rejoins " + parent.name()
                            + (volunteers > 0 ? "; " + volunteers + " volunteers go home" : "")));
        }
    }
    // ---- local volunteers ---------------------------------------------------
    private void disperseVolunteers(List<GameEvent> out) {
        for (Column c : sortedAlive()) {
            int gone = 0;
            for (Unit u : c.units()) if (u.volunteer() && (u.expiresHalfDay() <= state.halfDaysElapsed()
                    || (u.originNodeId() != null && network().distanceDays(u.originNodeId(), c.position())
                        > params().volunteerRangeDays()))) gone += u.men();
            if (gone == 0) continue;
            final int now = state.halfDaysElapsed();
            c.units().removeIf(u -> u.volunteer() && (u.expiresHalfDay() <= now
                    || (u.originNodeId() != null && network().distanceDays(u.originNodeId(), c.position())
                        > params().volunteerRangeDays())));
            out.add(ev.make(GameEvent.Type.INFO, c.side(), c.id(), network().nearestNode(c.position()),
                    gone + " local volunteers leave " + c.name() + " and go home"));
        }
    }
    private void joinVolunteers(List<GameEvent> out) {
        for (Column c : sortedAlive()) {
            if (!c.detachment() || c.men() > params().detachMaxMen() || c.volunteerMen() >= 100) continue;
            double factor = state.doctrine(c.side()).volunteerFactor();
            if (factor <= 0) continue;
            String district = network().nearestNode(c.position());
            NodeState ns = state.nodes().get(district);
            if (ns.will() < params().volunteerMinWill()) continue;
            if (sortedAlive().stream().anyMatch(x -> x.side() != c.side()
                    && network().nearestNode(x.position()).equals(district))) continue;
            String key = c.side() + "@" + district;
            Integer last = state.volunteerLastHalfDay().get(key);
            if (last != null && state.halfDaysElapsed() - last < params().volunteerCooldownDays() * 2) continue;
            int men = (int) Math.round(Math.min(params().volunteerMaxMen(),
                    network().node(district).bakePerDay() / 8.0)
                    * (0.6 + ns.will() / 100.0) * factor);
            men = Math.min(men, params().volunteerMaxMen());
            if (men < 40) continue;
            Unit u = new Unit("militia", "Local volunteers", men, 0, 1, "");
            u.setExpiresHalfDay(state.halfDaysElapsed() + (int) Math.round(params().volunteerDays() * 2));
            u.setOriginNodeId(district); c.units().add(u);
            state.volunteerLastHalfDay().put(key, state.halfDaysElapsed());
            ns.setCapacity(ns.capacity() - men * 14.0);    // men off the farms, and they eat
            ns.setWill(ns.will() - men / 60.0);
            state.addVolunteersRaised(c.side(), men);
            out.add(ev.make(GameEvent.Type.INFO, c.side(), c.id(), district,
                    men + " local volunteers join " + c.name() + " in the "
                            + network().node(district).name() + " district"));
        }
    }

    // ---- movement -------------------------------------------------------
    private double mudFactor(EdgeDef e) {
        if (state.date().isAfter(params().mudUntil())) return 1.0;
        double m = params().mudFactor();                       // travel-time multiplier
        double speed = m >= 1 ? 1.0 / m : m;
        return e.poor() ? speed : (1 + speed) / 2.0;           // spring mud and floods
    }
    private void move(Column c, List<GameEvent> out) {
        Order o = c.order();
        if (o == null || o.type() == Order.Type.HOLD) { c.setFatigue(c.fatigue() - 10); return; }
        if (o.type() == Order.Type.PREPARE) {
            if (!c.position().onEdge()) c.setPreparation(c.preparation() + 1);
            c.setFatigue(c.fatigue() - 5); return;
        }
        String dest = o.destinationNodeId(); Network net = network();
        if (!c.position().onEdge() && c.position().nodeId().equals(dest)) {
            c.setOrder(Order.hold(c.id())); c.setFatigue(c.fatigue() - 10); return;
        }
        if (c.position().onEdge() && c.position().nodeId().equals(dest)) reverse(c);
        MarchMode mode = o.mode(); c.setLastMode(mode); c.setPreparation(0);
        if (mode == MarchMode.LIGHT)                          // train shed
            c.setFoodRations(Math.min(c.foodRations(), c.men() * state.doctrine(c.side()).carryDays() * 0.6));
        double budget = mode.speed * (1 - Math.max(0, c.fatigue() - 30) / 200.0), initial = budget;
        c.setMovedThisStep(true);
        while (budget > 1e-9) {
            if (c.delayHalfDays() > 0) {
                double use = Math.min(c.delayHalfDays(), budget);
                c.setDelayHalfDays(c.delayHalfDays() - use); budget -= use; continue;
            }
            Position p = c.position();
            if (!p.onEdge()) {
                if (p.nodeId().equals(dest)) break;
                List<String> path = net.path(p.nodeId(), dest);
                if (path.isEmpty()) break;
                EdgeDef e = net.edge(p.nodeId(), path.get(0));
                c.setPosition(new Position(p.nodeId(), path.get(0), 0));
                if (e.bridge() && c.men() > params().brigadeMen())   // column length at a crossing
                    c.setDelayHalfDays(Math.min(0.75, (c.men() - params().brigadeMen()) / 10000.0));
                continue;
            }
            EdgeDef e = net.edge(p.nodeId(), p.edgeToId());
            double speed = mudFactor(e), left = e.halfDays() - p.progressHalfDays();
            if (budget >= left / speed) {
                budget -= left / speed;
                c.setPosition(Position.at(p.edgeToId()));
                c.setArrivalFraction(initial == 0 ? 1 : 1 - budget / initial);
                out.add(ev.make(GameEvent.Type.ARRIVAL, c.side(), c.id(), p.edgeToId(),
                        c.name() + " reaches " + net.node(p.edgeToId()).name()));
                if (p.edgeToId().equals(dest)) break;
            } else {
                c.setPosition(new Position(p.nodeId(), p.edgeToId(), p.progressHalfDays() + budget * speed));
                c.setArrivalFraction(1); budget = 0;
            }
        }
        // Endurance, not speed: edge days, mode speeds and mud are untouched,
        // but a detachment without train or guns has no column tail starting
        // hours after its head, so it gathers march fatigue at half rate.
        c.setFatigue(c.fatigue() + mode.fatiguePerHalfDay
                * (c.detachment() ? params().detachmentFatigueFactor() : 1.0));
        if (!c.position().onEdge() && c.position().nodeId().equals(dest)) c.setOrder(Order.hold(c.id()));
    }
    private void reverse(Column c) {
        Position p = c.position(); EdgeDef e = network().edge(p.nodeId(), p.edgeToId());
        c.setPosition(new Position(p.edgeToId(), p.nodeId(), e.halfDays() - p.progressHalfDays()));
    }

    // ---- contact and battle ---------------------------------------------
    private boolean inContact(Column a, Column b) {
        Position p = a.position(), q = b.position();
        if (!p.onEdge() && !q.onEdge()) return p.nodeId().equals(q.nodeId());
        if (p.onEdge() && q.onEdge()) {
            boolean same = (p.nodeId().equals(q.nodeId()) && p.edgeToId().equals(q.edgeToId()))
                    || (p.nodeId().equals(q.edgeToId()) && p.edgeToId().equals(q.nodeId()));
            return same && network().distanceDays(p, q) <= 0.75;
        }
        Position at = p.onEdge() ? q : p, on = p.onEdge() ? p : q;
        EdgeDef e = network().edge(on.nodeId(), on.edgeToId());
        if (at.nodeId().equals(on.nodeId())) return on.progressHalfDays() <= 0.5;
        if (at.nodeId().equals(on.edgeToId())) return e.halfDays() - on.progressHalfDays() <= 0.5;
        return false;
    }
    private boolean battles(List<GameEvent> out) {
        List<Column> all = sortedAlive(); List<List<Column>> groups = new ArrayList<>();
        for (Column c : all) {
            List<Column> g = null;
            for (List<Column> x : groups) if (x.stream().anyMatch(y -> inContact(y, c))) { g = x; break; }
            if (g == null) { g = new ArrayList<>(); groups.add(g); }
            g.add(c);
        }
        boolean any = false;
        for (List<Column> g : groups) {
            List<Column> sw = g.stream().filter(c -> c.side() == Side.SWEDISH).toList();
            List<Column> ru = g.stream().filter(c -> c.side() == Side.RUSSIAN).toList();
            if (sw.isEmpty() || ru.isEmpty()) continue;
            any = true;
            if (!screenRefuses(sw, ru, out) && !screenRefuses(ru, sw, out)) fight(sw, ru, out);
        }
        return any;
    }
    private void fight(List<Column> sw, List<Column> ru, List<GameEvent> out) {
        boolean swStill = sw.stream().anyMatch(c -> !c.movedThisStep());
        boolean ruStill = ru.stream().anyMatch(c -> !c.movedThisStep());
        Side defender;
        if (swStill != ruStill) defender = swStill ? Side.SWEDISH : Side.RUSSIAN;
        else {
            double sp = sw.stream().mapToDouble(Column::preparation).sum();
            double rp = ru.stream().mapToDouble(Column::preparation).sum();
            defender = sp != rp ? (sp > rp ? Side.SWEDISH : Side.RUSSIAN)
                    : (sw.stream().mapToInt(Column::men).sum() >= ru.stream().mapToInt(Column::men).sum()
                       ? Side.SWEDISH : Side.RUSSIAN);
        }
        String node = null, ea = null, eb = null;
        for (Column c : concat(sw, ru)) if (!c.position().onEdge()) { node = c.position().nodeId(); break; }
        if (node == null) { Position p = sw.get(0).position(); ea = p.nodeId(); eb = p.edgeToId(); }
        out.add(ev.make(GameEvent.Type.CONTACT, null, null, node, "Contact" + (node != null
                ? " at " + network().node(node).name() : " on the road")));
        List<Column> defenders = defender == Side.SWEDISH ? sw : ru;
        List<Column> attackers = defender == Side.SWEDISH ? ru : sw;
        for (Column c : attackers)                 // a raid's night approach costs sleep
            if (c.mission() == Mission.RAID && c.movedThisStep() && node != null
                    && node.equals(c.missionNodeId())) c.setFatigue(c.fatigue() + 6);
        SurpriseCheck surprise = surprise(attackers, defenders, node);
        CombatResolver.Outcome r = resolver.resolve(new CombatResolver.Context(state.date(), node, ea, eb,
                defender, sw, ru, network(), params(), state.rng(),
                surprise.level(), surprise.reason()));
        int swLost = 0, ruLost = 0;
        Map<String, Integer> lostBy = new LinkedHashMap<>();
        for (Column c : concat(sw, ru)) {
            int volunteersBefore = c.volunteerMen();
            int lost = c.applyLosses(r.lossesByColumn().getOrDefault(c.id(), 0));
            lostBy.put(c.id(), lost);
            if (c.detachment()) state.addDetachmentBattleLosses(c.side(), lost);
            int volLost = Math.max(0, volunteersBefore - c.volunteerMen());
            if (volLost > 0) {
                state.addVolunteerLosses(c.side(), volLost);
                for (Unit u : c.units()) if (u.volunteer() && u.originNodeId() != null)
                    state.nodes().get(u.originNodeId()).setWill(
                            state.nodes().get(u.originNodeId()).will() - volLost / 30.0);
            }
            if (c.side() == Side.SWEDISH) swLost += lost; else ruLost += lost;
            c.setAmmo(c.ammo() - r.ammoUsedByColumn().getOrDefault(c.id(), 0.0));
            c.setFatigue(c.fatigue() + 12); c.setLastBattleHalfDay(state.halfDaysElapsed());
            // Battle reveals the enemy exactly, for now.
            state.reports().get(c.side().opposite()).put(c.id(), new GameState.Report(c.id(), c.name(),
                    c.side(), c.position(), c.men(), 0.05, state.halfDaysElapsed(), state.date()));
        }
        out.add(ev.make(GameEvent.Type.COMBAT, null, null, node,
                r.summary() + "; losses " + swLost + " Swedish, " + ruLost + " Russian"));
        List<Column> winners = r.winner() == Side.SWEDISH ? sw : ru;
        double odds = (r.winner() == Side.SWEDISH ? r.swedishPower() : r.russianPower())
                / Math.max(1, r.winner() == Side.SWEDISH ? r.russianPower() : r.swedishPower());
        for (Column c : (r.winner() == Side.SWEDISH ? ru : sw)) if (c.alive()) {
            if (captureCheck(c, winners, surprise.level(), defenders.contains(c), odds,
                    lostBy.getOrDefault(c.id(), 0), out)) continue;
            if (c.volunteerMen() > 0) {            // beaten volunteers do not retreat in order
                int gone = c.volunteerMen(); c.units().removeIf(Unit::volunteer);
                out.add(ev.make(GameEvent.Type.INFO, c.side(), c.id(), node,
                        gone + " volunteers scatter from " + c.name() + " after the defeat"));
            }
            if (c.alive()) retreat(c, out);
        }
    }

    /** A screen alone against at least twice its men reports and falls back; no invisibility. */
    private boolean screenRefuses(List<Column> own, List<Column> enemy, List<GameEvent> out) {
        int ownMen = own.stream().mapToInt(Column::men).sum();
        int enemyMen = enemy.stream().mapToInt(Column::men).sum();
        if (own.stream().anyMatch(c -> c.mission() != Mission.SCREEN) || enemyMen < 2 * ownMen) return false;
        for (Column c : own) {
            if (!c.position().onEdge() && network().neighbours(c.position().nodeId()).stream()
                    .allMatch(n -> blocked(c.side(), c.position().nodeId(), n))) return false;
        }
        for (Column c : own) {
            state.reports().get(c.side().opposite()).put(c.id(), new GameState.Report(c.id(), c.name(),
                    c.side(), c.position(), c.men(), 0.25, state.halfDaysElapsed(), state.date()));
            for (Column e : enemy)
                state.reports().get(c.side()).put(e.id(), new GameState.Report(e.id(), e.name(),
                        e.side(), e.position(), e.men(), 0.25, state.halfDaysElapsed(), state.date()));
            out.add(ev.make(GameEvent.Type.CONTACT, null, c.id(), network().nearestNode(c.position()),
                    c.name() + " screens a superior force and falls back without battle"));
            retreat(c, out);
        }
        return true;
    }
    private record SurpriseCheck(CombatResolver.Surprise level, String reason) {}
    /**
     * Surprise is an information state, not a die roll with flavour: a defender
     * holding a fresh report (two days old at most, placing the attacker within
     * two days) is never surprised. Without warning, a small guided party
     * against an unready garrison usually is; light troops, a screen on the
     * road, works and a recent battle all make it less likely. One bounded
     * seeded check remains, so identical situations are not identical outcomes.
     * Node battles only in this slice; a brigade with guns does not surprise a town.
     */
    private SurpriseCheck surprise(List<Column> att, List<Column> def, String node) {
        SurpriseCheck none = new SurpriseCheck(CombatResolver.Surprise.NONE, "");
        if (node == null || att.stream().noneMatch(Column::movedThisStep)) return none;
        int attMen = att.stream().mapToInt(Column::men).sum();
        int attGuns = att.stream().mapToInt(Column::guns).sum();
        if (attMen > params().surpriseMaxMen() || attGuns > 2) return none;
        Side defSide = def.get(0).side();
        boolean stale = false;
        for (Column c : att) {
            GameState.Report rep = state.reports().get(defSide).get(c.id());
            if (rep == null) continue;
            int age = state.halfDaysElapsed() - rep.observedHalfDay();
            if (age <= 4 && network().distanceDays(rep.position(), c.position()) <= 2) return none;
            stale = true;
        }
        int defMen = Math.max(1, def.stream().mapToInt(Column::men).sum());
        if (defMen > 1500) return none;         // a corps has outposts everywhere
        double lightShare = (double) def.stream().mapToInt(Column::lightMen).sum() / defMen;
        boolean screen = sortedAlive().stream().anyMatch(c -> c.side() == defSide
                && c.mission() == Mission.SCREEN && !def.contains(c)
                && network().distanceDays(node, c.position()) <= 1.0);
        boolean raid = att.stream().anyMatch(c -> c.mission() == Mission.RAID
                && node.equals(c.missionNodeId()));
        boolean guides = att.stream().anyMatch(c -> c.volunteerMen() > 0);
        double p = stale ? 0.45 : 0.75;
        p += raid ? 0.15 : att.stream().anyMatch(Column::detachment) ? 0.05 : 0;
        p += (state.doctrine(att.get(0).side()).scoutFactor() - 1.0) * 0.5;
        if (guides) p += 0.08;
        p += (att.stream().mapToInt(Column::commanderQuality).max().orElse(3) - 3) * 0.04;
        p -= lightShare * 0.45 + (screen ? 0.35 : 0);
        p -= def.stream().mapToDouble(c -> c.preparation() * c.men()).sum() / defMen * 0.03;
        p -= Math.max(0, attMen - 300) / 2000.0 + (defMen > 900 ? 0.10 : 0);
        if (def.stream().anyMatch(c -> state.halfDaysElapsed() - c.lastBattleHalfDay() <= 4)) p -= 0.25;
        p += def.stream().mapToDouble(c -> (c.fatigue() / 200.0 + c.hungerFraction() * 0.1) * c.men()).sum() / defMen;
        p = Math.max(0.03, Math.min(0.92, p));
        String reason = (stale ? "only a stale report of the attackers" : "no report of the attackers")
                + (raid ? ", night approach" : guides ? ", local guides" : "")
                + (screen ? ", despite a screen" : ", no screen on the road");
        double roll = state.rng().nextDouble();
        boolean complete = attMen <= params().surpriseCompleteMaxMen() && attGuns == 0 && defMen <= 900;
        if (complete && roll < p * 0.85)
            return new SurpriseCheck(CombatResolver.Surprise.COMPLETE, reason);
        if (roll < p) return new SurpriseCheck(CombatResolver.Surprise.PARTIAL, reason);
        return none;
    }
    /** Enemy on the far node, or on the road closer to here than to the far end. */
    private boolean blocked(Side side, String from, String to) {
        return roadEnemyMen(side, from, to, false) > 0;
    }
    /**
     * Enemy men closing one road out of {@code from}. Unqualified, that is
     * anyone on the far node or on the nearer half of the road, which is the
     * right test for choosing a retreat. {@code close} is the sterner test
     * for surrender: only an enemy within {@code captureCutoffDays} of here.
     * A corps three days away at the next node, or a post at the far end of a
     * six-day road, has not encircled anybody yet; the beaten column has days
     * to march and a blocker to fight when it meets one.
     */
    private int roadEnemyMen(Side side, String from, String to, boolean close) {
        EdgeDef e = network().edge(from, to);
        double limit = params().captureCutoffDays() * 2;
        int men = 0;
        for (Column x : sortedAlive()) {
            if (x.side() == side) continue;
            Position q = x.position();
            if (!q.onEdge() && q.nodeId().equals(to)) {
                if (!close || e.halfDays() <= limit) men += x.men();
            } else if (q.onEdge() && ((q.nodeId().equals(from) && q.edgeToId().equals(to))
                    || (q.nodeId().equals(to) && q.edgeToId().equals(from)))) {
                double toFrom = q.nodeId().equals(from) ? q.progressHalfDays()
                        : e.halfDays() - q.progressHalfDays();
                if (close ? toFrom <= limit : toFrom < e.halfDays() / 2.0) men += x.men();
            }
        }
        return men;
    }
    /**
     * Completely cut off, for deterministic surrender: every road out sealed
     * close at hand by at least {@code captureCutoffShare} of the beaten
     * column's men. The looser first definition — any enemy on a neighbouring
     * node or the nearer half of a road, of any size — made surrender routine
     * at two-road nodes: a brigade beaten by a corps, with a 280-man
     * detachment a day down one road and a garrison four days away at the
     * other end, gave up whole instead of marching through the detachment.
     */
    private boolean cutOff(Column c) {
        Position p = c.position();
        double sealing = c.men() * params().captureCutoffShare();
        if (p.onEdge()) {
            EdgeDef e = network().edge(p.nodeId(), p.edgeToId());
            double limit = params().captureCutoffDays() * 2;
            int behind = 0, ahead = 0;
            for (Column x : sortedAlive()) {
                if (x.side() == c.side()) continue;
                Position q = x.position();
                Double at = null;              // half-days from p.nodeId along this road
                if (!q.onEdge() && q.nodeId().equals(p.nodeId())) at = 0.0;
                else if (!q.onEdge() && q.nodeId().equals(p.edgeToId())) at = (double) e.halfDays();
                else if (q.onEdge() && q.nodeId().equals(p.nodeId()) && q.edgeToId().equals(p.edgeToId()))
                    at = q.progressHalfDays();
                else if (q.onEdge() && q.nodeId().equals(p.edgeToId()) && q.edgeToId().equals(p.nodeId()))
                    at = e.halfDays() - q.progressHalfDays();
                if (at == null || Math.abs(at - p.progressHalfDays()) > limit) continue;
                if (at < p.progressHalfDays()) behind += x.men();
                else if (at > p.progressHalfDays()) ahead += x.men();
            }
            return behind >= sealing && ahead >= sealing && behind > 0 && ahead > 0;
        }
        return network().neighbours(p.nodeId()).stream().allMatch(n -> {
            int men = roadEnemyMen(c.side(), p.nodeId(), n, true);
            return men > 0 && men >= sealing;
        });
    }
    /**
     * Surrender, deliberately uncommon: completely cut off in the close,
     * credible sense above is deterministic; otherwise only a small, beaten, isolated column with a poor
     * retreat, light troops pursuing it, or surprise against it runs a real risk,
     * and a corps essentially never. Prisoners leave play and are counted; no
     * escort or food burden in this slice. True if the column surrendered whole.
     */
    private boolean captureCheck(Column c, List<Column> winners, CombatResolver.Surprise surprise,
                                 boolean defender, double odds, int lossesTaken, List<GameEvent> out) {
        Side captor = c.side().opposite();
        String node = network().nearestNode(c.position());
        if (cutOff(c)) {
            int men = c.men(); c.applyLosses(men); state.addPrisoners(captor, men);
            if (c.detachment()) state.addDetachmentBattleLosses(c.side(), men);
            out.add(ev.make(GameEvent.Type.COMBAT, null, c.id(), node,
                    c.name() + " is cut off and surrenders: " + men + " prisoners"));
            return true;
        }
        // Friends at hand, or a column of any size, do not surrender whole
        // because a battle went badly; that way capture would be routine.
        int friendlyNear = sortedAlive().stream().filter(x -> x.side() == c.side() && x != c
                && network().distanceDays(c.position(), x.position()) <= 1.0)
                .mapToInt(Column::men).sum();
        if (friendlyNear >= 300 || c.men() > 1000) return false;
        double p = 0.0;
        if (defender && surprise == CombatResolver.Surprise.COMPLETE) p += 0.08;
        else if (defender && surprise == CombatResolver.Surprise.PARTIAL) p += 0.03;
        if (odds > 3) p += 0.04; else if (odds > 2) p += 0.025; else if (odds > 1.4) p += 0.01;
        double friendly = sortedAlive().stream().filter(x -> x.side() == c.side() && x != c)
                .mapToDouble(x -> network().distanceDays(c.position(), x.position())).min().orElse(99);
        if (friendly > 3) p += 0.02;
        if (magazineDistance(c.side(), node) > 6) p += 0.01;
        if (c.fatigue() > 70) p += 0.015;
        if (c.hungerFraction() > 0.3) p += 0.015;
        if (c.ammo() < 20) p += 0.015;
        if (lossesTaken > c.men() * 0.10) p += 0.01;
        int winMen = Math.max(1, winners.stream().mapToInt(Column::men).sum());
        p += (double) winners.stream().mapToInt(Column::lightMen).sum() / winMen * 0.04;
        if (!c.position().onEdge()) {
            List<String> ns = network().neighbours(c.position().nodeId());
            // Roads closed close at hand, not merely occupied days away.
            p += (double) ns.stream()
                    .filter(n -> roadEnemyMen(c.side(), c.position().nodeId(), n, true) > 0).count()
                    / Math.max(1, ns.size()) * 0.06;
        }
        // Per battle half-day, and contact often repeats for several of
        // them: a 12% cap here averaged nearly 9% over hundreds of eligible
        // checks and made whole-column surrender routine. Half, capped at 6%.
        p = Math.min(0.06, p / 2);
        double roll = state.rng().nextDouble();
        if (c.men() <= 600 && p >= 0.02 && roll < p) {
            int men = c.men(); c.applyLosses(men); state.addPrisoners(captor, men);
            if (c.detachment()) state.addDetachmentBattleLosses(c.side(), men);
            out.add(ev.make(GameEvent.Type.COMBAT, null, c.id(), node,
                    c.name() + ", beaten and isolated, surrenders: " + men + " prisoners"));
            return true;
        }
        if (p >= 0.015 && roll < p + 0.02) {                       // stragglers and the wounded, not the column
            int men = c.applyLosses(Math.max(1, (int) Math.round(c.men() * 0.10)));
            state.addPrisoners(captor, men);
            if (c.detachment()) state.addDetachmentBattleLosses(c.side(), men);
            out.add(ev.make(GameEvent.Type.COMBAT, null, c.id(), node,
                    "Pursuit takes " + men + " prisoners from " + c.name()));
        }
        return false;
    }
    private static List<Column> concat(List<Column> a, List<Column> b) {
        List<Column> r = new ArrayList<>(a); r.addAll(b); return r;
    }
    private void retreat(Column c, List<GameEvent> out) {
        c.setPreparation(0); Network net = network(); Position p = c.position();
        String target;
        if (p.onEdge()) {
            // Away from the enemy, not blindly back to the origin: a column
            // already retreating down a road must not be sent back through
            // its pursuers. Ties go to the origin.
            target = enemyDistance(c.side(), p.edgeToId()) > enemyDistance(c.side(), p.nodeId()) + 1e-9
                    ? p.edgeToId() : p.nodeId();
            if (target.equals(p.nodeId())) reverse(c);
            p = c.position();
            EdgeDef e = net.edge(p.nodeId(), p.edgeToId());
            double prog = Math.min(e.halfDays(), p.progressHalfDays() + 0.5);
            c.setPosition(prog >= e.halfDays() ? Position.at(target) : new Position(p.nodeId(), p.edgeToId(), prog));
        } else {
            List<String> ns = new ArrayList<>(net.neighbours(p.nodeId()));
            String here = p.nodeId();
            ns.removeIf(n -> blocked(c.side(), here, n));
            if (ns.isEmpty()) {
                // Every road has an enemy somewhere on it, but the capture
                // check has already said none of them seals it close at hand
                // in strength: break out down the weakest road, and fight the
                // blocker when it is met, rather than dispersing on the spot.
                ns = new ArrayList<>(net.neighbours(p.nodeId()));
                ns.sort(Comparator.comparingInt((String n) -> roadEnemyMen(c.side(), here, n, false))
                        .thenComparingDouble(n -> magazineDistance(c.side(), n)));
            } else ns.sort(Comparator.comparingDouble(n -> magazineDistance(c.side(), n)));
            target = ns.get(0);
            EdgeDef e = net.edge(p.nodeId(), target);
            c.setPosition(new Position(p.nodeId(), target, Math.min(1.0, e.halfDays() / 2.0)));
        }
        c.setOrder(Order.move(c.id(), target, MarchMode.RETREAT).withIssuer("engine",
                state.halfDaysElapsed(), state.halfDaysElapsed()));
        out.add(ev.make(GameEvent.Type.COMBAT, c.side(), c.id(), target,
                c.name() + " retreats toward " + net.node(target).name()));
    }
    private double enemyDistance(Side side, String node) {
        double best = 1e9;
        for (Column x : state.columns().values()) if (x.alive() && x.side() != side)
            best = Math.min(best, network().distanceDays(node, x.position()));
        return best;
    }
    private double magazineDistance(Side side, String node) {
        double best = 1e9;
        for (Magazine m : state.magazines()) if (m.side() == side)
            best = Math.min(best, network().distanceDays(m.nodeId(), node));
        return best;
    }

    /** A magazine with enemy troops on it and no defenders changes hands. */
    private void captureMagazines(List<GameEvent> out) {
        for (Magazine m : state.magazines()) {
            boolean own = false, enemy = false;
            for (Column c : sortedAlive())
                if (!c.position().onEdge() && c.position().nodeId().equals(m.nodeId()))
                    { if (c.side() == m.side()) own = true; else enemy = true; }
            if (enemy && !own) {
                m.setSide(m.side().opposite());
                out.add(ev.make(GameEvent.Type.SUPPLY, null, null, m.nodeId(),
                        "The magazine at " + network().node(m.nodeId()).name() + " is captured"));
            }
        }
    }
    // ---- scouting and views ---------------------------------------------
    private void scout(List<GameEvent> out) {
        for (Side side : Side.values()) {
            List<Column> own = sortedAlive().stream().filter(c -> c.side() == side).toList();
            for (Column e : sortedAlive()) {
                if (e.side() == side) continue;
                double dist = 1e9, quality = 0.55;
                for (Column o : own) {
                    double d = network().distanceDays(o.position(), e.position());
                    if (d < dist) {
                        dist = d;
                        int light = o.units().stream().filter(u -> List.of("jaeger","cavalry","cossack")
                                .contains(u.type().toLowerCase())).mapToInt(Unit::men).sum();
                        quality = 0.55 + 0.7 * (o.men() == 0 ? 0 : (double) light / o.men())
                                + (o.commanderQuality() - 3) * 0.04;
                    }
                }
                if (dist > 3) continue;
                double unc = dist <= 0.25 ? 0.10 : dist <= 1.5 ? 0.25 : 0.45;
                double p = dist <= 0.25 ? 1.0
                        : (dist <= 1.5 ? 0.85 : 0.40) * quality * state.doctrine(side).scoutFactor()
                                * signature(e) * concealment(e);
                if (state.rng().nextDouble() > p) continue;
                int est = (int) Math.round(e.men() * (1 + state.rng().range(-unc, unc)));
                state.reports().get(side).put(e.id(), new GameState.Report(e.id(), e.name(), e.side(),
                        e.position(), est, unc, state.halfDaysElapsed(), state.date()));
            }
            state.reports().get(side).values().removeIf(r ->
                    state.halfDaysElapsed() - r.observedHalfDay() > params().reportMaxAgeDays() * 2);
        }
    }
    /**
     * How easy a column is to find, relative to a brigade with its train.
     * Log-scaled in men, so the step from 150 to 1,500 matters far more than
     * 5,000 to 9,000; guns and a hurried march add signature, standing still
     * sheds some. Same formula for both sides: 150 men halted are about a
     * eighth as visible as the old size-blind rule made them, a brigade of
     * 2,500 with guns somewhat less than it was, a corps about the same.
     */
    static double signature(Column c) {
        double men = -0.31 + 0.93 * Math.log10(Math.max(20, c.men()) / 100.0);
        double guns = Math.min(0.20, c.guns() * 0.02);
        double motion = !c.movedThisStep() ? 0.85 : switch (c.lastMode()) {
            case LIGHT -> 0.92; case FORCED -> 1.08; case RETREAT -> 1.15; case NORMAL -> 1.0;
        };
        return Math.max(0.08, Math.min(1.35, (men + guns) * motion));
    }
    /** Local guides hide a small party in its own country; volunteers know every path. */
    private double concealment(Column c) {
        if (!c.detachment()) return 1.0;
        return 1.0 - 0.25 * Math.min(1, state.doctrine(c.side()).volunteerFactor())
                - (c.volunteerMen() > 0 ? 0.10 : 0);
    }
    public Views.SideView viewFor(Side side) {
        List<Views.ColumnView> cols = new ArrayList<>();
        Map<String, Views.NodeView> known = new LinkedHashMap<>();
        for (Column c : sortedAlive()) if (c.side() == side) {
            cols.add(columnView(c));
            if (!c.position().onEdge()) known.put(c.position().nodeId(), nodeView(c.position().nodeId()));
        }
        List<Views.MagazineView> mags = new ArrayList<>();
        for (Magazine m : state.magazines()) if (m.side() == side) {
            mags.add(new Views.MagazineView(m.side(), m.nodeId(), m.grain(), m.bread(), m.ammo(), m.throughputPerDay()));
            known.put(m.nodeId(), nodeView(m.nodeId()));
        }
        List<Views.EnemyReport> reports = new ArrayList<>();
        for (GameState.Report r : state.reports().get(side).values()) {
            double[] xy = network().xy(r.position());
            reports.add(new Views.EnemyReport(r.columnId(), r.name(), r.side(), r.position().nodeId(),
                    r.position().edgeToId(), r.position().progressHalfDays(), xy[0], xy[1],
                    r.estimatedMen(), r.uncertainty(), state.halfDaysElapsed() - r.observedHalfDay(),
                    r.observedDate()));
        }
        return new Views.SideView(side, state.turn(), state.date(), state.halfDayInTurn(),
                state.halfDaysRemainingInTurn(), state.finished(), network(), params(),
                state.doctrine(side), cols, reports, mags, known,
                state.log().stream().filter(e -> e.visibleTo(side)).toList());
    }
    /** Everything, side == null. Debug/spectator only; never give this to an AI. */
    public Views.SideView omniscientView() {
        List<Views.ColumnView> cols = sortedAlive().stream().map(this::columnView).toList();
        Map<String, Views.NodeView> known = new LinkedHashMap<>();
        for (String id : network().nodes().keySet()) known.put(id, nodeView(id));
        List<Views.MagazineView> mags = state.magazines().stream().map(m -> new Views.MagazineView(
                m.side(), m.nodeId(), m.grain(), m.bread(), m.ammo(), m.throughputPerDay())).toList();
        return new Views.SideView(null, state.turn(), state.date(), state.halfDayInTurn(),
                state.halfDaysRemainingInTurn(), state.finished(), network(), params(),
                state.doctrine(Side.SWEDISH), cols, List.of(), mags, known, List.copyOf(state.log()));
    }
    private Views.NodeView nodeView(String id) {
        NodeState n = state.nodes().get(id); return new Views.NodeView(id, n.capacity(), n.will());
    }
    private Views.ColumnView columnView(Column c) {
        Position p = c.position(); double[] xy = network().xy(p);
        EdgeDef e = p.onEdge() ? network().edge(p.nodeId(), p.edgeToId()) : null;
        Order o = c.order();
        return new Views.ColumnView(c.id(), c.side(), c.name(), c.commander(), p.nodeId(), p.edgeToId(),
                p.progressHalfDays(), e == null ? 0 : e.halfDays(), xy[0], xy[1], c.men(), c.guns(),
                c.foodDays(), c.ammo(), c.fatigue(), c.preparation(), c.hungerFraction(),
                o == null ? "hold" : o.summary(),
                o != null && o.type() == Order.Type.MOVE ? o.destinationNodeId() : null,
                o == null ? MarchMode.NORMAL : o.mode(),
                c.units().stream().map(u -> new Views.UnitView(u.type(), u.name(), u.men(), u.guns(), u.quality())).toList(),
                c.parentColumnId(), c.mission(), c.missionNodeId());
    }
}
