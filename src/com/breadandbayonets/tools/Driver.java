package com.breadandbayonets.tools;

import com.breadandbayonets.ai.AiPlayer;
import com.breadandbayonets.core.*;

import java.time.LocalDate;
import java.util.*;

/**
 * Headless driver shared by the tools and the AI test. Orders are asked for at
 * the start of each 2-day turn and again after a half-day in which contact led
 * to battle — exactly the rhythm {@code Game.executeTurn()} offers a shell —
 * and each AI is handed only {@code viewFor(its side)}. Measurement code may
 * afterwards read the full state; the AI never does.
 */
public final class Driver {
    private Driver() {}

    /** One AI order with its reason, stamped with the game date. */
    public record LoggedDecision(LocalDate date, Side side, String columnId, String reason) {}

    public static final class Run {
        public final Game game;
        public final List<LoggedDecision> decisions = new ArrayList<>();
        public final List<String> orderErrors = new ArrayList<>();
        /** columnId -> nodeId -> first date the column stood there. */
        public final Map<String, Map<String, LocalDate>> firstAt = new LinkedHashMap<>();
        /** columnId -> nodeId -> food days on first arrival. */
        public final Map<String, Map<String, Double>> foodOnArrival = new LinkedHashMap<>();
        public final Map<String, Map<String, Integer>> menOnArrival = new LinkedHashMap<>();
        public final Map<String, Map<String, Double>> fatigueOnArrival = new LinkedHashMap<>();
        /** Daily snapshot lines, if requested. */
        public final List<String> trace = new ArrayList<>();
        /** Every battle with its participants, and a state snapshot per half-day. */
        public final List<BattleObs> battleObs = new ArrayList<>();
        public final List<HalfDayObs> halfDayObs = new ArrayList<>();
        Run(Game g) { game = g; }
    }

    public record BattleObs(LocalDate date, int halfDay, String nodeId,
                            List<String> columnIds, String message) {}
    public record ColumnObs(String id, Side side, String nodeId, boolean onEdge, int men,
                            boolean detachment, String parentColumnId,
                            double foodDays, double fatigue) {}
    public record HalfDayObs(LocalDate date, int halfDay, List<ColumnObs> columns,
                             Map<String, Side> magazines) {
        public ColumnObs column(String id) {
            for (ColumnObs c : columns) if (c.id().equals(id)) return c;
            return null;
        }
    }

    public static Run aiVsAi(Game g) { return aiVsAi(g, null, false); }

    /** Run to the end of the slice, or to {@code until} (exclusive) if given. */
    public static Run aiVsAi(Game g, LocalDate until, boolean trace) {
        Run r = new Run(g);
        Map<Side, AiPlayer> ai = new EnumMap<>(Side.class);
        for (Side s : Side.values()) ai.put(s, new AiPlayer(s));
        boolean needOrders = true;
        int guard = 0;
        record(r);
        while (!g.finished() && (until == null || g.date().isBefore(until)) && guard++ < 10000) {
            if (needOrders) {
                for (Side s : Side.values()) {
                    List<AiPlayer.Decision> ds = ai.get(s).decide(g.viewFor(s));
                    for (AiPlayer.Decision d : ds)
                        r.decisions.add(new LoggedDecision(g.date(), s, d.order().columnId(), d.reason()));
                    r.orderErrors.addAll(g.submitOrders(s, ds.stream().map(AiPlayer.Decision::order).toList()));
                }
                needOrders = false;
            }
            LocalDate dateBefore = g.date(); int halfBefore = g.state().halfDaysElapsed();
            Views.TurnResult t = g.executeHalfDay();
            for (GameEvent e : t.events())
                if (e.type() == GameEvent.Type.COMBAT && e.message().startsWith("Battle")) {
                    List<String> who = new ArrayList<>();
                    for (Column c : g.state().columns().values())
                        if (c.lastBattleHalfDay() == e.halfDay() && (e.nodeId() == null
                                || g.network().distanceDays(e.nodeId(), c.position()) <= 1.0))
                            who.add(c.id());
                    r.battleObs.add(new BattleObs(e.date(), e.halfDay(), e.nodeId(), who, e.message()));
                }
            List<ColumnObs> cols = new ArrayList<>();
            for (Column c : g.state().columns().values()) if (c.alive())
                cols.add(new ColumnObs(c.id(), c.side(),
                        c.position().onEdge() ? g.network().nearestNode(c.position()) : c.position().nodeId(),
                        c.position().onEdge(), c.men(), c.detachment(), c.parentColumnId(),
                        c.foodDays(), c.fatigue()));
            Map<String, Side> mags = new LinkedHashMap<>();
            for (Magazine m : g.state().magazines()) mags.put(m.nodeId(), m.side());
            r.halfDayObs.add(new HalfDayObs(dateBefore, halfBefore, cols, mags));
            record(r);
            if (trace && g.state().halfDaysElapsed() % 2 == 0) r.trace.add(snapshot(g));
            if (t.stoppedForContact() || g.state().halfDayInTurn() == 0) needOrders = true;
        }
        return r;
    }

    /** Execute half-days with no new orders (controlled measurements). */
    public static void runDays(Game g, double days) {
        for (int i = 0; i < Math.round(days * 2) && !g.finished(); i++) g.executeHalfDay();
    }

    private static void record(Run r) {
        for (Column c : r.game.state().columns().values()) {
            if (!c.alive() || c.position().onEdge()) continue;
            Map<String, LocalDate> m = r.firstAt.computeIfAbsent(c.id(), k -> new LinkedHashMap<>());
            if (m.putIfAbsent(c.position().nodeId(), r.game.date()) == null) {
                r.foodOnArrival.computeIfAbsent(c.id(), k -> new LinkedHashMap<>())
                        .put(c.position().nodeId(), c.foodDays());
                r.menOnArrival.computeIfAbsent(c.id(), k -> new LinkedHashMap<>())
                        .put(c.position().nodeId(), c.men());
                r.fatigueOnArrival.computeIfAbsent(c.id(), k -> new LinkedHashMap<>())
                        .put(c.position().nodeId(), c.fatigue());
            }
        }
    }

    public static String snapshot(Game g) {
        StringBuilder b = new StringBuilder(g.date().toString());
        List<Column> cols = new ArrayList<>(g.state().columns().values());
        cols.sort(Comparator.comparing(Column::id));
        for (Column c : cols) {
            if (!c.alive()) continue;
            Position p = c.position();
            b.append(String.format(Locale.ROOT, " | %s %s %d men %.1fd food f%.0f h%.2f",
                    c.id(), p.onEdge() ? p.nodeId() + ">" + p.edgeToId() : p.nodeId(),
                    c.men(), c.foodDays(), c.fatigue(), c.hungerFraction()));
        }
        return b.toString();
    }

    /** Compact, comparable end state: determinism is this string being equal. */
    public static String fingerprint(Game g) {
        StringBuilder b = new StringBuilder();
        b.append(g.date()).append('/').append(g.state().halfDaysElapsed());
        List<Column> cols = new ArrayList<>(g.state().columns().values());
        cols.sort(Comparator.comparing(Column::id));
        for (Column c : cols)
            b.append(String.format(Locale.ROOT, "|%s:%s:%d:%.3f:%.2f:%.2f", c.id(),
                    c.position().onEdge() ? c.position().nodeId() + ">" + c.position().edgeToId()
                            + "@" + String.format(Locale.ROOT, "%.3f", c.position().progressHalfDays())
                            : c.position().nodeId(),
                    c.men(), c.foodDays(), c.ammo(), c.fatigue()));
        for (Magazine m : g.state().magazines())
            b.append(String.format(Locale.ROOT, "|mag:%s:%s:%.0f:%.0f", m.side().id(), m.nodeId(),
                    m.grain(), m.bread()));
        List<String> nodes = new ArrayList<>(g.state().nodes().keySet());
        Collections.sort(nodes);
        for (String n : nodes)
            b.append(String.format(Locale.ROOT, "|%s:%.0f:%.1f", n,
                    g.state().nodes().get(n).capacity(), g.state().nodes().get(n).will()));
        return b.toString();
    }
}
