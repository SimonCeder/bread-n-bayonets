package com.breadandbayonets.test;

import com.breadandbayonets.core.*;
import java.util.List;

/** Core self-test on small synthetic data (the engine depends on no node ids). */
public final class SelfTest {
    static int checks, failures;
    static void check(String name, boolean ok) {
        checks++; if (!ok) { failures++; System.out.println("FAIL: " + name); }
    }
    static void approx(String name, double got, double want, double tol) {
        check(name + " got=" + got + " want~" + want, Math.abs(got - want) <= tol);
    }
    static String col(String id, String side, String node, int men, double foodDays) {
        return "column|" + id + "|" + side + "|Column " + id + "|Cmdr|" + node + "|-|0|" + foodDays + "|80|0|\n"
             + "unit|" + id + "|infantry|Battalion|" + men + "|0|3|\n";
    }
    static final String LINE = """
            node|a|Åstad|0|0|town|1|0|50|0|
            node|b|Björkby|100|0|village|0|0|50|0|
            node|c|C|200|0|village|0|0|50|0|
            node|d|D|300|0|village|0|0|50|0|
            node|e|E|400|0|village|0|0|50|0|
            edge|a|b|40|4|main|0|
            edge|b|c|60|6|main|0|
            edge|c|d|60|6|poor|0|
            edge|d|e|100|10|main|0|
            """;
    static Game game(String net, String body, long seed) {
        return new Game(DataLoader.parse(net, "param|mudUntil|1808-04-01|\n" + body), seed);
    }
    public static void main(String[] args) {
        parser(); movement(); supply(); combatAndInfo(); misc();
        System.out.println("SelfTest: " + checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }
    static void parser() {
        Scenario s = DataLoader.parse(LINE, """
                # comment
                param|wagonLoadKg|340|extra key tolerated
                param|brigadeMen|2600|
                doctrine|swedish|carryDays|5|
                doctrine|russian|unknownKey|9|
                column|x|swedish|Ärla kår|Överste|a|b|1.5|4|70|10|note
                unit|x|jaeger|Jägare|600|0|4|
                unit|x|artillery|Batteri|200|6|3|
                """);
        check("nodes", s.network().nodes().size() == 5);
        check("utf8 name", s.network().node("a").name().equals("Åstad"));
        check("param read", s.params().brigadeMen() == 2600);
        check("param default", s.params().supplyStopDays() == 6);
        check("doctrine default russian carry", s.doctrine(Side.RUSSIAN).carryDays() == 10);
        check("edge column", s.columns().get(0).position().onEdge()
                && s.columns().get(0).position().progressHalfDays() == 1.5);
        check("food days to rations", s.columns().get(0).foodRations() == 4.0 * 800);
        check("path", s.network().path("a", "d").equals(List.of("b", "c", "d")));
        approx("distance a-d days", s.network().distanceDays("a", "d"), 8, 0.001);
        boolean threw = false;
        try { DataLoader.parse(LINE, col("x", "swedish", "nowhere", 100, 3)); }
        catch (IllegalArgumentException e) { threw = e.getMessage().contains("nowhere"); }
        check("unknown node rejected", threw);
        threw = false;
        try { DataLoader.parse(LINE, "unit|ghost|infantry|Bn|100|0|3|\n"); }
        catch (IllegalArgumentException e) { threw = true; }
        check("unit without column rejected", threw);
    }
    static void movement() {
        Game g = game(LINE, col("s", "swedish", "a", 2000, 5) + "magazine|swedish|a|0|1000000|500|20000|\n", 1);
        check("order ok", g.submitOrders(Side.SWEDISH, List.of(Order.move("s", "c"))).isEmpty());
        check("bad side rejected", !g.submitOrders(Side.RUSSIAN, List.of(Order.hold("s"))).isEmpty());
        check("bad destination rejected", !g.submitOrders(Side.SWEDISH, List.of(Order.move("s", "zz"))).isEmpty());
        Views.TurnResult r = g.executeTurn();
        check("turn is 4 half-days", r.halfDaysExecuted() == 4 && !r.stoppedForContact());
        check("reached b in 2 days", g.state().column("s").position().nodeId().equals("b"));
        check("date advanced", g.date().toString().equals("1808-05-01"));
        g.executeTurn(); g.executeTurn();
        check("order persisted to c", g.state().column("s").position().nodeId().equals("c")
                && !g.state().column("s").position().onEdge());
        // Forced is faster and more tiring than normal.
        Game f = game(LINE, col("s", "swedish", "a", 2000, 5), 1);
        f.submitOrders(Side.SWEDISH, List.of(Order.move("s", "b", MarchMode.FORCED)));
        f.executeHalfDay();
        approx("forced progress", f.state().column("s").position().progressHalfDays(), 1.5, 0.01);
        check("forced fatigue", f.state().column("s").fatigue() >= 11);
        // Light sheds the train.
        Game l = game(LINE, col("s", "swedish", "a", 2000, 5), 1);
        l.submitOrders(Side.SWEDISH, List.of(Order.move("s", "b", MarchMode.LIGHT)));
        l.executeHalfDay();
        check("light carry shed", l.state().column("s").foodDays() <= 3.0);
        // Bridge column-length penalty only above brigade size.
        String bridge = """
                node|a|A|0|0|town|0|0|50|0|
                node|b|B|100|0|village|0|0|50|0|
                edge|a|b|40|4|main|1|
                """;
        Game br = game(bridge, col("small", "swedish", "a", 2500, 5) + col("big", "swedish", "a", 9000, 5), 1);
        br.submitOrders(Side.SWEDISH, List.of(Order.move("small", "b"), Order.move("big", "b")));
        br.executeHalfDay();
        approx("brigade no bridge penalty", br.state().column("small").position().progressHalfDays(), 1.0, 0.01);
        check("main body bridge delay", br.state().column("big").position().progressHalfDays() < 0.5);
        // Mud slows poor roads most.
        Game mud = new Game(DataLoader.parse(LINE,
                "param|mudUntil|1808-05-15|\nparam|mudFactor|2.0|\n" + col("s", "swedish", "c", 2000, 5)), 1);
        mud.submitOrders(Side.SWEDISH, List.of(Order.move("s", "d")));
        mud.executeHalfDay();
        approx("mud on poor road", mud.state().column("s").position().progressHalfDays(), 0.5, 0.01);
        // Prepare caps at 3; hold rests.
        Game p = game(LINE, col("s", "swedish", "a", 2000, 5).replace("|80|0|", "|80|50|"), 1);
        p.submitOrders(Side.SWEDISH, List.of(Order.prepare("s")));
        for (int i = 0; i < 5; i++) p.executeHalfDay();
        check("preparation cap", p.state().column("s").preparation() == 3);
        check("rest reduces fatigue", p.state().column("s").fatigue() < 50);
    }
    static void supply() {
        Params p = new Params(java.util.Map.of());
        approx("falloff 0", Supply.falloff(0, p), 1, 0.001);
        approx("falloff knee 3", Supply.falloff(3, p), 0.5, 0.001);
        check("falloff 5 small", Supply.falloff(5, p) < 0.2 && Supply.falloff(5, p) > 0);
        check("falloff stop 6", Supply.falloff(6, p) == 0);
        check("falloff 16 days zero", Supply.falloff(16, p) == 0);
        // Magazine delivery at 2 days: throughput is what is sent, falloff what arrives.
        Game g = game(LINE, col("s", "swedish", "b", 2500, 0)
                + "magazine|swedish|a|0|100000|500|10000|\n", 1);
        g.executeHalfDay();
        check("delivered over 2 days", g.state().column("s").foodRations() > 1500);
        check("transport ate the rest", g.state().magazines().get(0).bread() < 100000 - 4000);
        check("carry cap respected", g.state().column("s").foodDays() <= 5);
        // Beyond the stop, nothing arrives by land.
        Game far = game(LINE, col("s", "swedish", "d", 2500, 0)
                + "magazine|swedish|a|0|1000000|500|50000|\n", 1);
        far.executeHalfDay();
        check("8 days: no delivery, hungry", far.state().column("s").hungerFraction() == 1);
        check("starvation losses", far.state().column("s").men() < 2500);
        check("starvation fatigue", far.state().column("s").fatigue() > 0);
        // Grain is not food: throughput (milling/baking) is the bottleneck.
        Game grain = game(LINE, col("s", "swedish", "a", 2500, 0)
                + "magazine|swedish|a|100000|0|500|2000|\n", 1);
        grain.executeHalfDay();
        approx("grain baked at throughput", grain.state().magazines().get(0).grain(), 99000, 1);
        check("baking too slow for brigade", grain.state().column("s").hungerFraction() > 0);
        Game noBake = game(LINE, col("s", "swedish", "a", 2500, 0)
                + "magazine|swedish|a|100000|0|500|0|\n", 1);
        noBake.executeHalfDay();
        check("no throughput, no food", noBake.state().column("s").hungerFraction() == 1);
        // The Vasa arithmetic: 16 model days by land, one large parish baking.
        String vasa = """
                node|base|Base|0|0|town|1|0|50|0|
                node|far|Far|900|0|town|1|400000|100|4000|
                edge|base|far|345|32|main|0|
                """;
        String mag = "magazine|swedish|base|0|5000000|5000|30000|\n";
        Game main = game(vasa, col("s", "swedish", "far", 9000, 0) + mag, 1);
        for (int i = 0; i < 8; i++) main.executeHalfDay();
        check("9000 men cannot be held 16 days out", main.state().column("s").hungerFraction() > 0.4
                && main.state().column("s").men() < 9000);
        Game brigade = game(vasa, col("s", "swedish", "far", 2500, 0) + mag, 1);
        for (int i = 0; i < 8; i++) brigade.executeHalfDay();
        check("a brigade can be further forward", brigade.state().column("s").hungerFraction() == 0
                && brigade.state().column("s").men() == 2500);
        check("district depletes", brigade.state().nodes().get("far").capacity() < 400000);
        check("willingness falls", brigade.state().nodes().get("far").will() < 100);
        // Russian self-supply: same engine, different doctrine.
        String district = """
                node|a|A|0|0|village|0|200000|100|0|
                node|b|B|100|0|village|0|0|50|0|
                edge|a|b|40|4|main|0|
                """;
        Game ru = game(district, col("r", "russian", "a", 2500, 0), 1);
        ru.executeHalfDay();
        approx("russian self-supply covers 40%", ru.state().column("r").hungerFraction(), 0.6, 0.05);
        // Sea supply only after the ice.
        Game sea = new Game(DataLoader.parse(LINE, """
                param|mudUntil|1808-04-01|
                param|startDate|1808-05-31|
                param|iceOutDate|1808-06-01|
                sea|swedish|a|1808-05-01|70000|
                """ + col("s", "swedish", "a", 1000, 5)), 1);
        sea.executeHalfDay(); sea.executeHalfDay();
        check("no sea before ice out", sea.state().magazines().isEmpty());
        sea.executeHalfDay();
        check("sea after ice out", !sea.state().magazines().isEmpty()
                && sea.state().magazines().get(0).bread() > 0);
        // An undefended magazine changes hands.
        Game cap = game(LINE, col("s", "swedish", "b", 1000, 1)
                + "magazine|russian|b|0|50000|100|5000|\n", 1);
        cap.executeHalfDay();
        check("magazine captured", cap.state().magazines().get(0).side() == Side.SWEDISH);
        // Ammunition comes up the same line.
        Game ammo = game(LINE, col("s", "swedish", "a", 1000, 5).replace("|80|", "|20|")
                + "magazine|swedish|a|0|100000|500|10000|\n", 1);
        ammo.executeHalfDay();
        check("ammo resupply", ammo.state().column("s").ammo() > 20);
    }
    static Game battleGame(long seed) {
        String net = """
                node|a|A|0|0|town|0|0|50|0|
                node|b|B|100|0|village|0|0|50|0|
                node|c|C|200|0|village|0|0|50|0|
                edge|a|b|20|2|main|0|
                edge|b|c|40|4|main|0|
                """;
        Game g = game(net, col("s", "swedish", "a", 4000, 5) + col("r", "russian", "b", 1000, 5)
                + "magazine|russian|c|0|100000|500|10000|\n", seed);
        g.submitOrders(Side.SWEDISH, List.of(Order.move("s", "b")));
        return g;
    }
    static void combatAndInfo() {
        Game g = battleGame(42);
        Views.TurnResult r = g.executeTurn();
        check("turn stops at contact", r.stoppedForContact() && r.halfDaysExecuted() < 4);
        check("battle event", r.events().stream().anyMatch(e -> e.type() == GameEvent.Type.COMBAT));
        check("defender losses", g.state().column("r").men() < 1000);
        check("attacker losses", g.state().column("s").men() < 4000);
        check("ammo spent", g.state().column("s").ammo() < 80);
        check("loser retreated off node", g.state().column("r").position().onEdge());
        check("winner holds b", g.state().column("s").position().nodeId().equals("b"));
        check("rest of turn remains", g.halfDaysRemainingInTurn() == 2);
        Game g2 = battleGame(42); g2.executeTurn();
        check("deterministic per seed", g2.state().column("r").men() == g.state().column("r").men()
                && g2.state().column("s").men() == g.state().column("s").men()
                && g2.state().column("r").position().equals(g.state().column("r").position()));
        // Strong prepared defender holds.
        Game h = game(LINE, col("s", "swedish", "a", 1000, 5) + col("r", "russian", "b", 4000, 5), 7);
        h.state().column("r").setPreparation(3);
        h.submitOrders(Side.SWEDISH, List.of(Order.move("s", "b", MarchMode.FORCED)));
        for (int i = 0; i < 4 && h.state().column("r").position().nodeId().equals("b")
                && !h.state().log().stream().anyMatch(e -> e.type() == GameEvent.Type.COMBAT); i++) h.executeHalfDay();
        check("strong defender holds b", h.state().column("r").position().nodeId().equals("b")
                && !h.state().column("r").position().onEdge());
        // Hidden enemy: far away is invisible, close is a report with uncertainty.
        Game far = game(LINE, col("s", "swedish", "a", 2000, 5) + col("r", "russian", "d", 3000, 5)
                + "magazine|russian|d|0|10000|100|5000|\n", 3);
        Views.SideView v = far.viewFor(Side.SWEDISH);
        check("enemy hidden", v.enemyReports().isEmpty() && v.columns().size() == 1);
        check("enemy magazine hidden", v.magazines().isEmpty());
        check("omniscient sees all", far.omniscientView().columns().size() == 2);
        Game near = game(LINE, col("s", "swedish", "a", 2000, 5)
                + "column|r|russian|R|C|a|b|0.4|5|80|0|\nunit|r|cossack|Kosacker|500|0|3|\n", 3);
        Views.SideView nv = near.viewFor(Side.SWEDISH);
        check("close enemy reported", nv.enemyReports().size() == 1);
        if (!nv.enemyReports().isEmpty()) {
            check("report uncertainty", nv.enemyReports().get(0).uncertainty() > 0);
            check("estimate near truth", Math.abs(nv.enemyReports().get(0).estimatedMen() - 500) <= 60);
        }
    }
    static void misc() {
        Game g = game(LINE, col("s", "swedish", "a", 2000, 5) + """
                magazine|swedish|a|0|1000000|500|20000|
                reinforcement|1808-05-01|swedish|new|Nya brigaden|Cmdr|a|
                runit|new|infantry|Bn|1500|0|3|
                """, 5);
        g.executeTurn();
        check("reinforcement not early", g.state().column("new") == null);
        g.executeHalfDay();
        check("reinforcement arrives", g.state().column("new") != null
                && g.state().column("new").men() == 1500 && g.state().column("new").foodDays() > 3);
        Game copy = g.copy();
        copy.state().column("s").applyLosses(500);
        check("deep copy independent", g.state().column("s").men() == 2000
                && copy.state().column("s").men() == 1500);
        // A whole May-June of holding still finishes legally and deterministically.
        Game a = game(LINE, col("s", "swedish", "a", 2000, 5) + col("r", "russian", "e", 2000, 5)
                + "magazine|swedish|a|0|1000000|500|20000|\nmagazine|russian|e|0|1000000|500|20000|\n", 9);
        int guard = 0;
        while (!a.finished() && guard++ < 200) a.executeTurn();
        check("campaign finishes", a.finished() && guard < 200);
        check("supplied columns intact", a.state().column("s").men() == 2000);
    }
}
