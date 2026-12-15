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
        c.setFatigue(c.fatigue() + mode.fatiguePerHalfDay);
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
            any = true; fight(sw, ru, out);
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
        CombatResolver.Outcome r = resolver.resolve(new CombatResolver.Context(state.date(), node, ea, eb,
                defender, sw, ru, network(), params(), state.rng()));
        int swLost = 0, ruLost = 0;
        for (Column c : concat(sw, ru)) {
            int lost = c.applyLosses(r.lossesByColumn().getOrDefault(c.id(), 0));
            if (c.side() == Side.SWEDISH) swLost += lost; else ruLost += lost;
            c.setAmmo(c.ammo() - r.ammoUsedByColumn().getOrDefault(c.id(), 0.0));
            c.setFatigue(c.fatigue() + 12);
            // Battle reveals the enemy exactly, for now.
            state.reports().get(c.side().opposite()).put(c.id(), new GameState.Report(c.id(), c.name(),
                    c.side(), c.position(), c.men(), 0.05, state.halfDaysElapsed(), state.date()));
        }
        out.add(ev.make(GameEvent.Type.COMBAT, null, null, node,
                r.summary() + "; losses " + swLost + " Swedish, " + ruLost + " Russian"));
        for (Column c : (r.winner() == Side.SWEDISH ? ru : sw)) if (c.alive()) retreat(c, out);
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
            // its pursuers (Kulnev, 29 April, was). Ties go to the origin.
            target = enemyDistance(c.side(), p.edgeToId()) > enemyDistance(c.side(), p.nodeId()) + 1e-9
                    ? p.edgeToId() : p.nodeId();
            if (target.equals(p.nodeId())) reverse(c);
            p = c.position();
            EdgeDef e = net.edge(p.nodeId(), p.edgeToId());
            double prog = Math.min(e.halfDays(), p.progressHalfDays() + 0.5);
            c.setPosition(prog >= e.halfDays() ? Position.at(target) : new Position(p.nodeId(), p.edgeToId(), prog));
        } else {
            List<String> ns = new ArrayList<>(net.neighbours(p.nodeId()));
            ns.removeIf(n -> state.columns().values().stream().anyMatch(x -> x.alive() && x.side() != c.side()
                    && !x.position().onEdge() && x.position().nodeId().equals(n)));
            if (ns.isEmpty()) {
                out.add(ev.make(GameEvent.Type.COMBAT, null, c.id(), p.nodeId(), c.name() + " is cut off and disperses"));
                c.applyLosses(c.men()); return;
            }
            ns.sort(Comparator.comparingDouble(n -> magazineDistance(c.side(), n)));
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
                        quality = 0.55 + 0.7 * (o.men() == 0 ? 0 : (double) light / o.men());
                    }
                }
                if (dist > 3) continue;
                double unc = dist <= 0.25 ? 0.10 : dist <= 1.5 ? 0.25 : 0.45;
                double p = dist <= 0.25 ? 1.0
                        : (dist <= 1.5 ? 0.85 : 0.40) * quality * state.doctrine(side).scoutFactor();
                if (state.rng().nextDouble() > p) continue;
                int est = (int) Math.round(e.men() * (1 + state.rng().range(-unc, unc)));
                state.reports().get(side).put(e.id(), new GameState.Report(e.id(), e.name(), e.side(),
                        e.position(), est, unc, state.halfDaysElapsed(), state.date()));
            }
            state.reports().get(side).values().removeIf(r ->
                    state.halfDaysElapsed() - r.observedHalfDay() > params().reportMaxAgeDays() * 2);
        }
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
                c.units().stream().map(u -> new Views.UnitView(u.type(), u.name(), u.men(), u.guns(), u.quality())).toList());
    }
}
