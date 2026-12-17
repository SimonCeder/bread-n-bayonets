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
        return new Game(DataLoader.parse(net, "param|startDate|1808-04-29|\n"
                + "param|endDate|1808-06-30|\nparam|mudUntil|1808-04-01|\n" + body), seed);
    }
    public static void main(String[] args) {
        parser(); movement(); supply(); combatAndInfo(); misc(); detachments();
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
        check("no baking, no self-supply either", ru.state().column("r").hungerFraction() == 1);
        accounting();
        // Sea supply only after the ice.
        Game sea = new Game(DataLoader.parse(LINE, """
                param|mudUntil|1808-04-01|
                param|startDate|1808-05-31|
                param|endDate|1808-06-30|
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
    /** The district budget is a district budget: per man, self-supply included. */
    static void accounting() {
        // A rich coastal district on paper: 4,160/day at willingness 55 is
        // 3,224/day effective, 3,063 to halted columns at 0.95 extraction.
        String net = """
                node|a|A|0|0|town|1|116000|55|4160|
                node|b|B|400|0|village|0|116000|55|4160|
                edge|a|b|200|20|main|0|
                """;
        java.util.function.Function<String, Game> at = cols -> {
            Game g = game(net, cols, 1); g.executeHalfDay(); return g;
        };
        double halfPool = 4160 / 2.0 * 0.775 * 0.95;
        Game one = at.apply(col("x", "swedish", "a", 2150, 1));
        Game two = at.apply(col("x", "swedish", "a", 2150, 1) + col("y", "swedish", "a", 2000, 1));
        Game hq = at.apply(col("hq", "swedish", "a", 370, 1) + col("x", "swedish", "a", 2150, 1)
                + col("y", "swedish", "a", 2000, 1));
        approx("one brigade draws the pool", 116000 - one.state().nodes().get("a").capacity(), halfPool, 1);
        approx("two brigades draw no more in total", 116000 - two.state().nodes().get("a").capacity(), halfPool, 1);
        approx("two brigades and a headquarters draw no more either",
                116000 - hq.state().nodes().get("a").capacity(), halfPool, 1);
        // Food after eating half a day, less the half day still carried, is the draw.
        double hqDraw = hq.state().column("hq").foodRations() - 185;
        double xDraw = hq.state().column("x").foodRations() - 1075;
        check("a headquarters draws per man, not like a brigade",
                hqDraw > 0 && xDraw > hqDraw * 5 && Math.abs(xDraw / 2150 - hqDraw / 370) < 0.01);
        // Two moving columns really halve the district, not just their requests.
        Game moving = game(net, col("x", "swedish", "a", 2150, 1) + col("y", "swedish", "a", 2000, 1), 1);
        moving.submitOrders(Side.SWEDISH, List.of(Order.move("x", "b"), Order.move("y", "b")));
        moving.executeHalfDay();
        approx("two moving columns draw half a halted district",
                116000 - moving.state().nodes().get("a").capacity(), halfPool / 2, 1);
        // An almost-full train's unused share goes to the hungry column.
        Game share = at.apply(col("full", "swedish", "a", 2000, 4.9) + col("hungry", "swedish", "a", 2000, 1));
        check("unused share redistributed",
                share.state().column("hungry").foodRations() - 1000 > halfPool * 0.8);
        // Self-supply: a scarce district and a full official want create no
        // second budget; a small column still self-supplies inside the budget.
        Game corps = at.apply(col("r1", "russian", "a", 3197, 1) + col("r2", "russian", "a", 1400, 1)
                + col("r3", "russian", "a", 750, 1));
        approx("official draw plus self-supply is the extraction-weighted pool, no more",
                116000 - corps.state().nodes().get("a").capacity(), 4160 / 2.0 * 0.775 * 1.15, 1);
        Game small = at.apply(col("r", "russian", "a", 500, 9));
        check("self-supply still works inside the budget",
                116000 - small.state().nodes().get("a").capacity() > 550
                        && small.state().column("r").hungerFraction() == 0);

        // The shared forecast: same arithmetic from a side view only.
        Game f = game(net, col("x", "swedish", "a", 2150, 1) + col("y", "swedish", "a", 2000, 1), 1);
        Views.SideView v = f.viewFor(Side.SWEDISH);
        SupplyForecast.Balance b = SupplyForecast.balance(v, v.column("x"), "a", false);
        approx("forecast effective budget", b.districtBudgetPerDay(), 3224, 1);
        approx("forecast pool", b.districtPoolPerDay(), 3062.8, 1);
        check("forecast sharing and deficit", b.menSharingDistrict() == 4150 && b.netPerDay() < -500
                && b.limitingFactor().equals("district baking shared"));
        f.executeHalfDay();
        approx("forecast matches a controlled half-day (per day)",
                b.districtPerDay(), (f.state().column("x").foodRations() - 1075) * 2, 2);
        SupplyForecast.Balance m = SupplyForecast.balance(v, v.column("x"), "a", true);
        check("forecast marching draws less than halted", m.districtPerDay() < b.districtPerDay());
        SupplyForecast.Balance unknown = SupplyForecast.balance(v, v.column("x"), "b", false);
        check("unknown district is unknown, not its initial data",
                !unknown.known() && Double.isNaN(unknown.capacityLeft())
                        && unknown.limitingFactor().equals("district stocks unknown"));
        Game rf = game(net, col("r1", "russian", "a", 3197, 1) + col("r2", "russian", "a", 1400, 1)
                + col("r3", "russian", "a", 750, 1), 1);
        Views.SideView rv = rf.viewFor(Side.RUSSIAN);
        SupplyForecast.Balance rb = SupplyForecast.balance(rv, rv.column("r1"), "a", false);
        check("forecast: a concentrated corps is short in full, self-supply included",
                rb.selfSupplyPerDay() == 0 && rb.netPerDay() < -900 && rb.eatenPerDay() == 3197);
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

    static final String ROAD = """
            node|a|A|0|0|town|0|200000|40|4000|
            node|b|B|100|0|town|0|200000|40|4000|
            node|c|C|200|0|village|0|200000|40|4000|
            node|d|D|300|0|village|0|200000|40|4000|
            node|e|E|400|0|village|0|200000|40|4000|
            edge|a|b|20|2|main|0|
            edge|b|c|20|2|main|0|
            edge|c|d|20|2|main|0|
            edge|d|e|20|2|main|0|
            """;
    static String parent(String node) {
        return "column|p|swedish|Parent brigade|Cmdr|" + node + "|-|0|4|80|0|\n"
             + "unit|p|infantry|Foot battalion|1000|0|3|\n"
             + "unit|p|jaeger|Jaegers|400|0|4|\n"
             + "unit|p|cavalry|Dragoons|100|0|3|\n"
             + "unit|p|artillery|Battery|100|6|3|\n"
             + "subcommander|p|Ek|4|attested in this synthetic data\n";
    }
    static Order detach(int men, Mission m, String objective) {
        return Order.detach("p", new Order.DetachSpec(men, Order.Composition.LIGHT, m, objective, MarchMode.LIGHT));
    }
    static void detachments() {
        Game g = game(ROAD, parent("a"), 1);
        double food = g.state().column("p").foodRations();
        check("detach accepted", g.submitOrders(Side.SWEDISH, List.of(detach(200, Mission.VANGUARD, "c"))).isEmpty());
        Column d = g.state().column("p_det1");
        check("deterministic detachment id and named subcommander", d != null && d.commander().equals("Ek")
                && d.commanderQuality() == 4 && d.mission() == Mission.VANGUARD);
        check("detach conserves men", g.state().column("p").men() + d.men() == 1600);
        approx("detach conserves food", g.state().column("p").foodRations() + d.foodRations(), food, 0.001);
        check("guns stay with parent, light preset takes jaegers", d.guns() == 0
                && g.state().column("p").guns() == 6 && d.units().get(0).type().equals("jaeger"));
        check("one detachment per parent", !g.submitOrders(Side.SWEDISH, List.of(detach(100, Mission.SCREEN, "b"))).isEmpty());
        check("view carries parent and mission", g.viewFor(Side.SWEDISH).column("p_det1").parentColumnId().equals("p"));
        // Merge: hold it with the parent; not in the creation half-day, then it rejoins.
        g.submitOrders(Side.SWEDISH, List.of(Order.hold("p_det1")));
        g.executeHalfDay();
        check("no merge in creation half-day", g.state().column("p_det1") != null);
        g.executeHalfDay();
        check("merge restores men", g.state().column("p_det1") == null && g.state().column("p").men() == 1600);

        Game bad = game(ROAD, parent("a") + col("small", "swedish", "a", 400, 4)
                + "column|road|swedish|Road|C|a|b|1|4|80|0|\nunit|road|infantry|Bn|1500|0|3|\n", 1);
        check("too large detachment rejected", !bad.submitOrders(Side.SWEDISH, List.of(detach(600, Mission.VANGUARD, "c"))).isEmpty());
        check("small parent rejected", !bad.submitOrders(Side.SWEDISH, List.of(Order.detach("small",
                new Order.DetachSpec(100, Order.Composition.LIGHT, Mission.SCREEN, "b", MarchMode.LIGHT)))).isEmpty());
        check("node only", !bad.submitOrders(Side.SWEDISH, List.of(Order.detach("road",
                new Order.DetachSpec(200, Order.Composition.LIGHT, Mission.SCREEN, "b", MarchMode.LIGHT)))).isEmpty());
        StringBuilder many = new StringBuilder();
        for (int i = 1; i <= 5; i++) many.append(col("p" + i, "swedish", "a", 1500, 4));
        Game cap = game(ROAD, many.toString(), 1);
        int accepted = 0;
        for (int i = 1; i <= 5; i++)
            if (cap.submitOrders(Side.SWEDISH, List.of(Order.detach("p" + i,
                    new Order.DetachSpec(200, Order.Composition.FOOT, Mission.VANGUARD, "c", MarchMode.LIGHT)))).isEmpty()) accepted++;
        check("four detachments per side", accepted == 4);

        Game f = game(ROAD, parent("a"), 1);
        f.submitOrders(Side.SWEDISH, List.of(detach(200, Mission.VANGUARD, "e"), Order.move("p", "e", MarchMode.LIGHT)));
        f.executeHalfDay();
        approx("detachment march fatigue is half", f.state().column("p_det1").fatigue(),
                f.state().column("p").fatigue() / 2, 0.01);
        check("base march speed untouched", f.state().column("p_det1").position().progressHalfDays()
                == f.state().column("p").position().progressHalfDays());

        int smallSeen = 0, bigSeen = 0;
        for (long seed = 1; seed <= 200; seed++) {
            if (!game(ROAD, col("s", "swedish", "a", 2000, 4) + col("r", "russian", "c", 150, 4), seed)
                    .viewFor(Side.SWEDISH).enemyReports().isEmpty()) smallSeen++;
            if (!game(ROAD, col("s", "swedish", "a", 2000, 4) + col("r", "russian", "c", 4000, 4), seed)
                    .viewFor(Side.SWEDISH).enemyReports().isEmpty()) bigSeen++;
        }
        check("small column harder to report than a corps (" + smallSeen + " vs " + bigSeen + ")",
                smallSeen < bigSeen / 2);

        // Surprise is information: fresh report never, unreported raid can.
        java.util.function.Function<Long, Game> raid = seed -> {
            Game x = game(ROAD, parent("a")
                    + "column|r|russian|Garrison|unknown|b|-|0|5|60|20|\nunit|r|infantry|Sick and mixed|300|0|2|\n", seed);
            x.state().column("r").setPreparation(3);
            x.state().reports().get(Side.RUSSIAN).clear();
            x.submitOrders(Side.SWEDISH, List.of(detach(200, Mission.RAID, "b")));
            return x;
        };
        Game warned = raid.apply(3L);
        warned.state().reports().get(Side.RUSSIAN).put("p_det1", new GameState.Report("p_det1",
                "Ek's detachment", Side.SWEDISH, Position.at("a"), 200, 0.1, 0, warned.date()));
        for (int i = 0; i < 3; i++) warned.executeHalfDay();
        check("fresh report prevents surprise", warned.state().log().stream()
                .noneMatch(e -> e.message().contains("surprise (")));
        boolean complete = false;
        for (long seed = 1; seed <= 60 && !complete; seed++) {
            Game x = raid.apply(seed);
            for (int i = 0; i < 3; i++) x.executeHalfDay();
            complete = x.state().log().stream().anyMatch(e -> e.message().contains("complete surprise (")
                    && e.message().contains("report of the attackers"));
        }
        check("unreported raid can achieve complete surprise, with a reason", complete);

        Game cut = game(ROAD, col("att", "swedish", "a", 2000, 4) + col("wa", "swedish", "a", 500, 4)
                + col("wc", "swedish", "c", 500, 4) + col("r", "russian", "b", 200, 4), 1);
        cut.submitOrders(Side.SWEDISH, List.of(Order.move("att", "b")));
        for (int i = 0; i < 3; i++) cut.executeHalfDay();
        check("cut-off column captured and counted", cut.state().column("r").men() == 0
                && cut.state().prisonersTaken(Side.SWEDISH) > 0);
        check("deep copy carries prisoners", cut.copy().state().prisonersTaken(Side.SWEDISH)
                == cut.state().prisonersTaken(Side.SWEDISH));
        // But an enemy days away at the next node has encircled nobody, and
        // a small detachment down one road does not seal it against a brigade.
        String longRoads = """
                node|a|A|0|0|town|0|200000|40|4000|
                node|b|B|200|0|town|0|200000|40|4000|
                node|c|C|400|0|town|0|200000|40|4000|
                edge|a|b|80|8|main|0|
                edge|b|c|80|8|main|0|
                """;
        Game distant = game(longRoads, col("att", "swedish", "b", 2500, 4)
                + col("wa", "swedish", "a", 2000, 4) + col("wc", "swedish", "c", 2000, 4)
                + col("r", "russian", "b", 800, 4), 1);
        distant.executeHalfDay();
        check("distant neighbours are not an encirclement: the beaten column breaks out",
                distant.state().column("r").men() > 500
                        && distant.state().log().stream()
                                .noneMatch(e -> e.message().contains("is cut off and surrenders")));
        Game thin = game(longRoads, col("att", "swedish", "b", 2500, 4)
                + "column|det|swedish|Det|C|b|a|1|4|80|0|\nunit|det|jaeger|J|200|0|3|\n"
                + "column|corps|swedish|Corps|C|b|c|1|4|80|0|\nunit|corps|infantry|Bn|2000|0|3|\n"
                + col("r", "russian", "b", 800, 4), 1);
        thin.executeHalfDay();
        check("a 200-man detachment does not seal a road against 800 men",
                thin.state().column("r").men() > 500
                        && thin.state().log().stream()
                                .noneMatch(e -> e.message().contains("is cut off and surrenders")));

        Game scr = game(ROAD, parent("a") + col("r", "russian", "c", 2000, 4), 1);
        scr.submitOrders(Side.SWEDISH, List.of(detach(200, Mission.SCREEN, "b")));
        scr.executeHalfDay(); scr.executeHalfDay();
        scr.submitOrders(Side.RUSSIAN, List.of(Order.move("r", "b")));
        for (int i = 0; i < 3; i++) scr.executeHalfDay();
        check("screen refuses a superior force without battle", scr.state().log().stream()
                .anyMatch(e -> e.message().contains("falls back without battle"))
                && scr.state().log().stream().noneMatch(e -> e.message().startsWith("Battle")));
        check("screen is revealed", scr.state().reports().get(Side.RUSSIAN).containsKey("p_det1"));

        String rich = ROAD.replace("|40|4000|", "|70|4000|");
        Game vol = game(rich, parent("a"), 1);
        vol.submitOrders(Side.SWEDISH, List.of(detach(200, Mission.GARRISON, "a"), Order.move("p", "e")));
        vol.executeHalfDay();
        Column vd = vol.state().column("p_det1");
        check("volunteers join, eat as men, and are counted", vd.volunteerMen() > 100
                && vd.men() == 200 + vd.volunteerMen() && vol.state().volunteersRaised(Side.SWEDISH) > 100);
        Game copy = vol.copy();
        check("deep copy carries detachment and volunteer expiry",
                copy.state().column("p_det1").mission() == Mission.GARRISON
                && copy.state().column("p_det1").units().stream().anyMatch(u -> u.volunteer() && u.expiresHalfDay() > 0));
        for (int i = 0; i < 17; i++) vol.executeHalfDay();
        check("volunteers expire and the district cannot be farmed at once",
                vol.state().column("p_det1") != null && vol.state().column("p_det1").volunteerMen() == 0);

        try {
            String core = "";
            try (var walk = java.nio.file.Files.walk(java.nio.file.Path.of("src/com/breadandbayonets/core"))) {
                for (java.nio.file.Path x : walk.filter(x -> x.toString().endsWith(".java")).toList())
                    core += java.nio.file.Files.readString(x).toLowerCase();
            }
            boolean clean = true;
            for (String w : List.of("sandels", "obuhov", "tuchkov", "barclay", "klingspor", "kuopio",
                    "pulkkila", "idensalmi", "kalajoki", "siikajoki", "nykarleby", "tammerfors",
                    "uleaborg", "brahestad", "gamlakarleby", "kuortane", "lintulaks"))
                if (core.contains(w)) clean = false;
            check("no scenario names or node ids in core", clean);
        } catch (Exception e) { check("core source readable for name check", false); }
    }
}
