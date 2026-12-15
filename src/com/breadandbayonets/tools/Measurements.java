package com.breadandbayonets.tools;

import com.breadandbayonets.core.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;

/**
 * The measurements behind docs/MEASUREMENTS.md, rerunnable end to end:
 * {@code ./run.sh measure}. Criteria a and d are AI against AI on the real
 * scenario (both AIs from their own information view only); b is a controlled
 * supply experiment with columns placed by hand and no enemy; c is both the
 * baking pauses the AI actually took in those games and a no-enemy coast
 * advance, so that a pause can be told apart from waiting for battle.
 * Nothing here is scripted into the engine, and controlled setups are built
 * by editing a loaded state in the tool, never by changing data files.
 */
public final class Measurements {
    private static String networkText, scenarioText;
    private static Scenario real;

    public static void main(String[] args) throws Exception {
        Path data = Path.of(args.length > 0 && !args[0].startsWith("--") ? args[0] : "data");
        networkText = Files.readString(data.resolve("network.txt"), StandardCharsets.UTF_8);
        scenarioText = Files.readString(data.resolve("scenario.txt"), StandardCharsets.UTF_8);
        real = DataLoader.parse(networkText, scenarioText);

        List<Driver.Run> runs = new ArrayList<>();
        for (long seed = 1; seed <= 20; seed++) runs.add(Driver.aiVsAi(new Game(real, seed)));
        reach(runs);
        vasa();
        himanko(runs);
        aiVsAi(runs);
        detachments(runs, "seeds 1-20 (tuning)");
        coast(runs, "seeds 1-20 (tuning)");
        if (List.of(args).contains("--tuning-only")) return;
        List<Driver.Run> heldOut = new ArrayList<>();
        for (long seed = 101; seed <= 140; seed++) heldOut.add(Driver.aiVsAi(new Game(real, seed)));
        detachments(heldOut, "seeds 101-140 (held out; never tuned on)");
        coast(heldOut, "seeds 101-140 (held out; never tuned on)");
    }

    // ---- a: Kalajoki and Kuopio in May ------------------------------------
    private static void reach(List<Driver.Run> runs) {
        System.out.println("== a. AI vs AI, seeds 1-20: first Swedish brigade at Kalajoki, Sandels east");
        System.out.println("seed | Kalajoki (column, men, food days) | Sandels Pulkkila | Idensalmi | "
                + "first battle at Kuopio | Kuopio taken (men, food)");
        List<LocalDate> kalajoki = new ArrayList<>(), kuopio = new ArrayList<>();
        int kalajokiMay = 0, kuopioMay = 0, foughtKuopioMay = 0;
        for (int i = 0; i < runs.size(); i++) {
            Driver.Run r = runs.get(i);
            String best = null; LocalDate bd = null;
            for (var e : r.firstAt.entrySet()) {
                Column c = r.game.state().column(e.getKey());
                if (c == null || c.side() != Side.SWEDISH || e.getKey().equals("fieandt")
                        || e.getKey().equals("hq_klingspor")) continue;
                LocalDate d = e.getValue().get("kalajoki");
                if (d != null && (bd == null || d.isBefore(bd))) { bd = d; best = e.getKey(); }
            }
            LocalDate battle = r.game.state().log().stream()
                    .filter(e -> e.type() == GameEvent.Type.COMBAT && "kuopio".equals(e.nodeId())
                            && e.message().startsWith("Battle"))
                    .map(GameEvent::date).findFirst().orElse(null);
            LocalDate taken = dateAt(r, "brigade5_sandels", "kuopio");
            if (bd != null) { kalajoki.add(bd); if (bd.getMonthValue() <= 5) kalajokiMay++; }
            if (taken != null) { kuopio.add(taken); if (taken.getMonthValue() <= 5) kuopioMay++; }
            if (battle != null && battle.getMonthValue() <= 5) foughtKuopioMay++;
            System.out.printf(Locale.ROOT, "%4d | %s (%s, %s men, %s) | %s | %s | %s | %s (%s men, %s)%n",
                    i + 1, bd, best, menAt(r, best, "kalajoki"), foodAt(r, best, "kalajoki"),
                    dateAt(r, "brigade5_sandels", "pulkkila"), dateAt(r, "brigade5_sandels", "idensalmi"),
                    battle, taken, menAt(r, "brigade5_sandels", "kuopio"),
                    foodAt(r, "brigade5_sandels", "kuopio"));
        }
        System.out.printf(Locale.ROOT,
                "Kalajoki held in May %d/20, dates %s..%s, median %s%n"
                        + "Kuopio fought for in May %d/20; taken in May %d/20, taken at all %d/20, "
                        + "dates %s%n%n",
                kalajokiMay, Collections.min(kalajoki), Collections.max(kalajoki), median(kalajoki),
                foughtKuopioMay, kuopioMay, kuopio.size(), kuopio.stream().sorted().toList());
    }

    // ---- b: the main body at Vasa -----------------------------------------
    private static void vasa() {
        Network net = real.network();
        System.out.println("== b. Controlled: no enemy, no reinforcements, full 5-day train, "
                + "halted from 29 April; land supply only");
        for (String n : List.of("siikajoki", "brahestad", "kalajoki", "gamlakarleby", "nykarleby", "vasa", "lappfjard"))
            System.out.printf(Locale.ROOT, "  Uleaborg-%s %.1f days, magazine falloff %.3f%n", n,
                    net.distanceDays("uleaborg", n),
                    Supply.falloff(net.distanceDays("uleaborg", n), real.params()));
        List<String> main = List.of("hq_klingspor", "brigade1_palmfelt", "brigade2_dobeln",
                "brigade3_gripenberg", "brigade4_cronstedt");
        experiment("main body at Vasa", main, "vasa");
        experiment("2nd Brigade alone at Vasa", List.of("brigade2_dobeln"), "vasa");
        experiment("2nd Brigade alone at Lappfjard (beyond Vasa)", List.of("brigade2_dobeln"), "lappfjard");
        experiment("main body at Kalajoki (for scale)", main, "kalajoki");
        System.out.println();
    }

    private static void experiment(String label, List<String> ids, String node) {
        Game g = controlled(ids);
        for (Column c : g.state().columns().values()) {
            c.setPosition(Position.at(node));
            c.setFoodRations(c.men() * 5.0); c.setFatigue(20); c.setAmmo(80);
            c.setOrder(Order.hold(c.id()));
        }
        int start = men(g);
        System.out.printf(Locale.ROOT, "%s: %d men, district bake %.0f/day, capacity %.0f%n",
                label, start, g.network().node(node).bakePerDay(), g.state().nodes().get(node).capacity());
        int done = 0;
        for (int day : List.of(7, 14, 21, 31)) {
            Driver.runDays(g, day - done); done = day;
            double food = g.state().columns().values().stream().mapToDouble(Column::foodDays).average().orElse(0);
            double hunger = g.state().columns().values().stream()
                    .mapToDouble(c -> c.hungerFraction() * c.men()).sum() / Math.max(1, men(g));
            double fatigue = g.state().columns().values().stream().mapToDouble(Column::fatigue).average().orElse(0);
            System.out.printf(Locale.ROOT,
                    "  day %2d (%s): %d men (%+d), %.2f food days in train, %.0f%% of need unmet, "
                            + "fatigue %.0f, district capacity left %.0f, will %.0f%n",
                    day, g.date(), men(g), men(g) - start, food, hunger * 100, fatigue,
                    g.state().nodes().get(node).capacity(), g.state().nodes().get(node).will());
        }
    }

    /** Real data minus reinforcements, keeping only the named columns. */
    static Game controlled(List<String> ids) {
        String sc = scenarioText.lines()
                .filter(l -> !l.startsWith("reinforcement|") && !l.startsWith("runit|"))
                .reduce("", (a, b) -> a + b + "\n");
        Game g = new Game(DataLoader.parse(networkText, sc), 1);
        g.state().columns().keySet().retainAll(ids);
        return g;
    }

    // ---- c: does a Himanko pause emerge? ----------------------------------
    private static void himanko(List<Driver.Run> runs) {
        System.out.println("== c. Baking pauses the AI took (episodes, from its own decision log)");
        Map<String, List<Integer>> byNode = new TreeMap<>();
        int seedsWithCoastPause = 0, episodes = 0;
        List<Integer> coastDays = new ArrayList<>();
        for (Driver.Run r : runs) {
            boolean coast = false;
            for (String[] e : pauseEpisodes(r)) {
                byNode.computeIfAbsent(e[1], k -> new ArrayList<>()).add(Integer.parseInt(e[2]));
                episodes++;
                if (e[0].startsWith("brigade") && !e[0].contains("sandels")
                        && List.of("brahestad", "kalajoki", "gamlakarleby", "jakobstad", "nykarleby")
                                .contains(e[1])) {
                    coast = true; coastDays.add(Integer.parseInt(e[2]));
                }
            }
            if (coast) seedsWithCoastPause++;
        }
        byNode.forEach((n, ds) -> System.out.printf(Locale.ROOT,
                "  %-14s %2d episodes over 20 games, %d-%d days, mean %.1f%n", n, ds.size(),
                Collections.min(ds), Collections.max(ds), ds.stream().mapToInt(x -> x).average().orElse(0)));
        System.out.printf(Locale.ROOT,
                "  %d baking-pause episodes in all; a coast brigade halted to bake in %d/20 games "
                        + "(%d episodes, mean %.1f days)%n",
                episodes, seedsWithCoastPause, coastDays.size(),
                coastDays.stream().mapToInt(x -> x).average().orElse(0));

        System.out.println("   No-enemy coast advance (Swedish AI, Russians removed, seed 1):");
        Game g = controlled(List.of("hq_klingspor", "brigade1_palmfelt", "brigade2_dobeln",
                "brigade3_gripenberg", "brigade4_cronstedt", "uleaborg_garrison"));
        Driver.Run r = Driver.aiVsAi(g);
        for (String col : List.of("brigade2_dobeln", "brigade4_cronstedt", "brigade3_gripenberg", "brigade1_palmfelt")) {
            StringBuilder b = new StringBuilder("  " + col + ":");
            for (String n : List.of("brahestad", "kalajoki", "gamlakarleby", "jakobstad", "nykarleby", "lappo"))
                b.append(String.format(Locale.ROOT, " %s %s (%s food)", n, dateAt(r, col, n), foodAt(r, col, n)));
            System.out.println(b);
        }
        pauseEpisodes(r).forEach(e -> System.out.printf(Locale.ROOT,
                "  pause: %s at %s from %s, %s days%n", e[0], e[1], e[3], e[2]));
        System.out.printf(Locale.ROOT, "  end: %s, %d men of %d, %d starvation half-days%n%n",
                g.date(), men(g), 12320 - 1550, count(r, GameEvent.Type.STARVATION));
    }

    /** [column, node, days, first date] per run of consecutive baking-pause decisions. */
    private static List<String[]> pauseEpisodes(Driver.Run r) {
        Map<String, List<Driver.LoggedDecision>> byCol = new LinkedHashMap<>();
        for (Driver.LoggedDecision d : r.decisions)
            if (!d.reason().startsWith("detaches "))
                byCol.computeIfAbsent(d.columnId(), k -> new ArrayList<>()).add(d);
        List<String[]> out = new ArrayList<>();
        Pattern at = Pattern.compile("baking pause at (\\w+):");
        for (var e : byCol.entrySet()) {
            LocalDate start = null, last = null; String node = null;
            for (Driver.LoggedDecision d : e.getValue()) {
                Matcher m = at.matcher(d.reason());
                if (m.find() && (start == null || m.group(1).equals(node))) {
                    if (start == null) { start = d.date(); node = m.group(1); }
                    last = d.date();
                } else {
                    if (start != null) {
                        // Until the next decision: the column stood baking meanwhile.
                        out.add(new String[]{e.getKey(), node,
                                String.valueOf(Math.max(1, (int) (d.date().toEpochDay() - start.toEpochDay()))),
                                start.toString()});
                        start = null; node = null;
                    }
                    if (m.find()) { start = d.date(); node = m.group(1); last = d.date(); }
                }
            }
            if (start != null) out.add(new String[]{e.getKey(), node,
                    String.valueOf(Math.max(1, (int) (last.toEpochDay() - start.toEpochDay()) + 2)),
                    start.toString()});
        }
        return out;
    }

    // ---- d: AI vs AI, May-June --------------------------------------------
    private static void aiVsAi(List<Driver.Run> runs) {
        System.out.println("== d. AI vs AI, 29 April-30 June, seeds 1-20");
        int errors = 0, finished = 0;
        List<Double> sw = new ArrayList<>(), ru = new ArrayList<>(), battles = new ArrayList<>(),
                starv = new ArrayList<>(), swStarvLost = new ArrayList<>(), ruStarvLost = new ArrayList<>(),
                swCombat = new ArrayList<>(), ruCombat = new ArrayList<>();
        Map<String, Integer> front = new TreeMap<>(), sandelsEnd = new TreeMap<>();
        List<String> coast = List.of("siikajoki", "brahestad", "kalajoki", "gamlakarleby",
                "jakobstad", "nykarleby", "lappo", "kuortane");
        for (int i = 0; i < runs.size(); i++) {
            Driver.Run r = runs.get(i); Game g = r.game;
            errors += r.orderErrors.size(); if (g.finished()) finished++;
            int s = 0, u = 0, best = -1;
            for (Column c : g.state().columns().values()) {
                if (c.side() == Side.SWEDISH) s += c.men(); else u += c.men();
                if (c.side() == Side.SWEDISH && c.id().startsWith("brigade") && !c.id().contains("sandels"))
                    best = Math.max(best, coast.indexOf(g.network().nearestNode(c.position())));
            }
            front.merge(best < 0 ? "off axis" : coast.get(best), 1, Integer::sum);
            Column sandels = g.state().column("brigade5_sandels");
            sandelsEnd.merge(sandels == null || !sandels.alive() ? "gone"
                    : g.network().nearestNode(sandels.position()), 1, Integer::sum);
            sw.add((double) s); ru.add((double) u);
            battles.add((double) g.state().log().stream().filter(e -> e.type() == GameEvent.Type.COMBAT
                    && e.message().startsWith("Battle")).count());
            starv.add((double) count(r, GameEvent.Type.STARVATION));
            int[] lost = losses(g);
            swStarvLost.add((double) lost[0]); ruStarvLost.add((double) lost[1]);
            swCombat.add((double) lost[2]); ruCombat.add((double) lost[3]);
            System.out.println("  " + Sim.summary(i + 1, r));
        }
        System.out.printf(Locale.ROOT,
                "%d/20 finished legally, %d rejected AI orders%n"
                        + "men at 1 July: Swedish mean %.0f (%.0f-%.0f) of 13870 who ever arrived, "
                        + "Russian mean %.0f (%.0f-%.0f) of 15992%n"
                        + "battles mean %.1f (%.0f-%.0f); starvation half-days (all columns) mean %.0f (%.0f-%.0f)%n"
                        + "losses, mean: Swedish %.0f in battle, %.0f sick/deserted from hunger; "
                        + "Russian %.0f in battle, %.0f from hunger%n"
                        + "furthest Swedish coast brigade at the end: %s%nSandels at the end: %s%n",
                finished, errors, mean(sw), Collections.min(sw), Collections.max(sw),
                mean(ru), Collections.min(ru), Collections.max(ru),
                mean(battles), Collections.min(battles), Collections.max(battles),
                mean(starv), Collections.min(starv), Collections.max(starv),
                mean(swCombat), mean(swStarvLost), mean(ruCombat), mean(ruStarvLost), front, sandelsEnd);
        for (long seed : List.of(1L, 7L, 20L)) {
            String a = Driver.fingerprint(Driver.aiVsAi(new Game(real, seed)).game);
            String b = Driver.fingerprint(Driver.aiVsAi(new Game(real, seed)).game);
            System.out.printf(Locale.ROOT, "determinism seed %d: %s (fingerprint %d chars)%n",
                    seed, a.equals(b) ? "identical" : "DIFFERENT", a.length());
        }
    }


    // ---- e: detachments, surprise, capture --------------------------------
    private static boolean swedishDetachment(Driver.Run r, String id) {
        Column c = r.game.state().column(id);
        return id.contains("_det") && (c == null || c.side() == Side.SWEDISH)
                && !id.startsWith("tuchkov") && !id.startsWith("rajevskij")
                && !id.startsWith("petrovsk") && !id.startsWith("barclay")
                && !id.startsWith("vlastov") && !id.startsWith("pernau");
    }
    private static void detachments(List<Driver.Run> runs, String label) {
        int n = runs.size();
        System.out.println("\n== e. Detachments, surprise, capture, " + label);
        int detFightFirst = 0, takenWindow = 0, takenAtAll = 0, swedishBy23 = 0;
        int obuhovAbsent = 0, obuhovCaptured = 0, kalajokiMay = 0, coastPauseGames = 0;
        int finished = 0, errors = 0, capsOk = 0, swDetachGames = 0, ruDetachGames = 0;
        int battles = 0, complete = 0, completeDetachment = 0, partial = 0;
        List<LocalDate> takenDates = new ArrayList<>(), mainBattle = new ArrayList<>(),
                idensalmi = new ArrayList<>(), kalajoki = new ArrayList<>();
        List<Double> swMen = new ArrayList<>(), ruMen = new ArrayList<>(), battleCounts = new ArrayList<>();
        List<Integer> coastDays = new ArrayList<>();
        long[] created = new long[2], lost = new long[2], merged = new long[2], detLosses = new long[2],
                prisoners = new long[2], volunteers = new long[2], volLost = new long[2];
        int surrenderEvents = 0, pursuitEvents = 0, swHunger = 0;
        for (Driver.Run r : runs) {
            Game g = r.game;
            errors += r.orderErrors.size(); if (g.finished()) finished++;
            LocalDate detBattle = null, main = null;
            for (Driver.BattleObs b : r.battleObs) {
                battles++;
                if (b.message().contains("complete surprise")) {
                    complete++;
                    if (b.columnIds().stream().anyMatch(id -> id.contains("_det"))) completeDetachment++;
                }
                if (b.message().contains("partial surprise")) partial++;
                if (!"kuopio".equals(b.nodeId())) continue;
                if (detBattle == null && b.columnIds().stream().anyMatch(id -> swedishDetachment(r, id)))
                    detBattle = b.date();
                if (main == null && b.columnIds().contains("brigade5_sandels")) main = b.date();
            }
            if (main != null) mainBattle.add(main);
            if (detBattle != null && (main == null || detBattle.isBefore(main))) detFightFirst++;
            LocalDate taken = null; boolean by23 = false, caps = true;
            for (Driver.HalfDayObs h : r.halfDayObs) {
                for (Side side : Side.values()) {
                    var active = h.columns().stream().filter(c -> c.side() == side
                            && c.parentColumnId() != null).toList();
                    if (active.size() > 4) caps = false;
                    Map<String, Long> perParent = new HashMap<>();
                    active.forEach(c -> perParent.merge(c.parentColumnId(), 1L, Long::sum));
                    if (perParent.values().stream().anyMatch(x -> x > 1)) caps = false;
                }
                boolean swAt = h.columns().stream().anyMatch(c -> c.side() == Side.SWEDISH
                        && !c.onEdge() && c.nodeId().equals("kuopio"));
                boolean ruAt = h.columns().stream().anyMatch(c -> c.side() == Side.RUSSIAN
                        && !c.onEdge() && c.nodeId().equals("kuopio"));
                boolean detAt = h.columns().stream().anyMatch(c -> c.side() == Side.SWEDISH
                        && c.detachment() && !c.onEdge() && c.nodeId().equals("kuopio"));
                if (taken == null && detAt && !ruAt && h.magazines().get("kuopio") == Side.SWEDISH)
                    taken = h.date();
                if (!h.date().isAfter(LocalDate.of(1808, 5, 23)) && swAt && !ruAt
                        && h.magazines().get("kuopio") == Side.SWEDISH) by23 = true;
            }
            if (caps) capsOk++;
            if (by23) swedishBy23++;
            if (taken != null) {
                takenAtAll++; takenDates.add(taken);
                if (!taken.isBefore(LocalDate.of(1808, 5, 12)) && !taken.isAfter(LocalDate.of(1808, 5, 16)))
                    takenWindow++;
            }
            Driver.BattleObs firstKuopio = r.battleObs.stream()
                    .filter(b -> "kuopio".equals(b.nodeId())).findFirst().orElse(null);
            boolean captured = g.state().log().stream().anyMatch(e -> "obuhov".equals(e.columnId())
                    && e.message().contains("surrenders"));
            if (captured) obuhovCaptured++;
            Column ob = g.state().column("obuhov");
            if (captured || ob == null || !ob.alive() && firstKuopio == null
                    || firstKuopio != null && !firstKuopio.columnIds().contains("obuhov")) obuhovAbsent++;
            LocalDate id = dateAt(r, "brigade5_sandels", "idensalmi");
            if (id != null) idensalmi.add(id);
            LocalDate best = null;
            for (var e : r.firstAt.entrySet()) {
                Column c = g.state().column(e.getKey());
                if (e.getKey().contains("_det") || e.getKey().equals("fieandt")
                        || e.getKey().equals("hq_klingspor") || c == null || c.side() != Side.SWEDISH) continue;
                LocalDate d = e.getValue().get("kalajoki");
                if (d != null && (best == null || d.isBefore(best))) best = d;
            }
            if (best != null) { kalajoki.add(best); if (best.getMonthValue() <= 5) kalajokiMay++; }
            boolean coast = false;
            for (String[] e : pauseEpisodes(r))
                if (e[0].startsWith("brigade") && !e[0].contains("sandels") && !e[0].contains("_det")
                        && List.of("brahestad", "kalajoki", "gamlakarleby", "jakobstad", "nykarleby")
                                .contains(e[1])) { coast = true; coastDays.add(Integer.parseInt(e[2])); }
            if (coast) coastPauseGames++;
            swMen.add((double) g.state().columns().values().stream()
                    .filter(c -> c.side() == Side.SWEDISH).mapToInt(Column::men).sum());
            ruMen.add((double) g.state().columns().values().stream()
                    .filter(c -> c.side() == Side.RUSSIAN).mapToInt(Column::men).sum());
            battleCounts.add((double) r.battleObs.size());
            swHunger += losses(g)[0];
            surrenderEvents += (int) g.state().log().stream()
                    .filter(e -> e.message().contains("surrenders:")).count();
            pursuitEvents += (int) g.state().log().stream()
                    .filter(e -> e.message().startsWith("Pursuit takes")).count();
            if (g.state().detachmentsCreated(Side.SWEDISH) > 0) swDetachGames++;
            if (g.state().detachmentsCreated(Side.RUSSIAN) > 0) ruDetachGames++;
            for (Side side : Side.values()) {
                int i = side == Side.SWEDISH ? 0 : 1;
                created[i] += g.state().detachmentsCreated(side);
                detLosses[i] += g.state().detachmentBattleLosses(side);
                prisoners[i] += g.state().prisonersTaken(side);
                volunteers[i] += g.state().volunteersRaised(side);
                volLost[i] += g.state().volunteerLosses(side);
                long existing = g.state().columns().values().stream()
                        .filter(c -> c.side() == side && c.detachment()).count();
                lost[i] += g.state().columns().values().stream()
                        .filter(c -> c.side() == side && c.detachment() && !c.alive()).count();
                merged[i] += g.state().detachmentsCreated(side) - existing;
            }
        }
        System.out.printf(Locale.ROOT,
                "1 coup: Swedish detachment fights at Kuopio before the main body %d/%d [want >=%.0f]; "
                + "Kuopio taken by a detachment %d/%d at all, %d in 12-16 May [want %.0f-%.0f], dates %s, median %s%n"
                + "2 brigade: first main-body battle at Kuopio median %s [want 19-21 May] (%d games); "
                + "Idensalmi median %s (the sketch's 'Kuopio or Idensalmi' cannot be read literally: "
                + "the baseline already reaches Idensalmi about 12 May)%n"
                + "3 Kuopio Swedish by 23 May %d/%d [want >=%.0f]%n"
                + "4 Obuhov captured/dispersed/not at the first Kuopio battle %d/%d [want >=%.0f]; "
                + "captured itself %d/%d%n"
                + "5 surprise: complete %d of %d battles (%.0f%%) [want <=25%%], %d of them with a detachment; partial %d%n"
                + "6 baselines: Kalajoki in May %d/%d median %s [want >=%.0f, 7-10 May]; coast baking pause "
                + "%d/%d, mean %.1f days [want >=%.0f, 2-4]; men 1 July Swedish %.0f (baseline 10108), "
                + "Russian %.0f (14506) [want within about 700 or explained]%n"
                + "7 legality: %d/%d finished, %d rejected AI orders, caps held in %d/%d%n"
                + "8 both sides: Swedish detachments in %d/%d games, Russian %d/%d [want >=%.0f each]; "
                + "prisoners taken Swedish %d, Russian %d across the set%n"
                + "   detachments created Swedish %d (lost %d, rejoined %d, battle/capture losses %d men), "
                + "Russian %d (lost %d, rejoined %d, losses %d); volunteers raised %d/%d, volunteer battle "
                + "losses %d/%d; surrender events %d, pursuit-prisoner events %d in %d games; battles mean %.1f; "
                + "Swedish hunger losses mean %.0f%n",
                detFightFirst, n, n * 12 / 20.0, takenAtAll, n, takenWindow, n * 4 / 20.0, n * 12 / 20.0,
                takenDates.stream().sorted().toList(), takenDates.isEmpty() ? null : median(takenDates),
                mainBattle.isEmpty() ? null : median(mainBattle), mainBattle.size(),
                idensalmi.isEmpty() ? null : median(idensalmi),
                swedishBy23, n, n * 14 / 20.0, obuhovAbsent, n, n * 10 / 20.0, obuhovCaptured, n,
                complete, battles, battles == 0 ? 0 : complete * 100.0 / battles, completeDetachment, partial,
                kalajokiMay, n, kalajoki.isEmpty() ? null : median(kalajoki), n * 19 / 20.0,
                coastPauseGames, n, coastDays.stream().mapToInt(x -> x).average().orElse(0), n * 18 / 20.0,
                mean(swMen), mean(ruMen), finished, n, errors, capsOk, n,
                swDetachGames, n, ruDetachGames, n, n * 15 / 20.0, prisoners[0], prisoners[1],
                created[0], lost[0], merged[0], detLosses[0], created[1], lost[1], merged[1], detLosses[1],
                volunteers[0], volunteers[1], volLost[0], volLost[1], surrenderEvents, pursuitEvents, n,
                mean(battleCounts), swHunger / (double) n);
    }

    // ---- f: the coast, supply accounting and capture ---------------------
    private static void coast(List<Driver.Run> runs, String label) {
        int n = runs.size();
        System.out.println("\n== f. Coast and capture, AI vs AI, " + label);
        List<String> brigades = List.of("brigade1_palmfelt", "brigade2_dobeln",
                "brigade3_gripenberg", "brigade4_cronstedt");
        for (String node : List.of("kalajoki", "gamlakarleby", "jakobstad", "nykarleby", "lappo")) {
            List<LocalDate> dates = new ArrayList<>();
            List<Double> food = new ArrayList<>(), fatigue = new ArrayList<>(), men = new ArrayList<>();
            for (Driver.Run r : runs) {
                String best = null; LocalDate bd = null;
                for (String id : brigades) {
                    LocalDate d = dateAt(r, id, node);
                    if (d != null && (bd == null || d.isBefore(bd))) { bd = d; best = id; }
                }
                if (bd == null) continue;
                dates.add(bd);
                food.add(r.foodOnArrival.get(best).get(node));
                fatigue.add(r.fatigueOnArrival.get(best).get(node));
                men.add((double) r.menOnArrival.get(best).get(node));
            }
            System.out.printf(Locale.ROOT,
                    "  first coast brigade %-14s %d/%d, median %s, arrival mean %.0f men, %.2f food days, fatigue %.0f%n",
                    node, dates.size(), n, dates.isEmpty() ? null : median(dates),
                    mean(men), mean(food), mean(fatigue));
        }
        int held24 = 0, heldEnd = 0, nyBattles = 0;
        List<Double> maxRussian = new ArrayList<>(), swMen = new ArrayList<>(), ruMen = new ArrayList<>(),
                battles = new ArrayList<>();
        long[] hunger = new long[2], combat = new long[2];
        int[] capEvents = new int[3]; long[] capMen = new long[3];   // cut off, isolated, pursuit
        Pattern prisoners = Pattern.compile("(\\d+) prisoners");
        for (Driver.Run r : runs) {
            Driver.HalfDayObs june24 = null, last = null;
            int maxRu = 0;
            for (Driver.HalfDayObs h : r.halfDayObs) {
                if (!h.date().isAfter(LocalDate.of(1808, 6, 24))) june24 = h;
                last = h;
                maxRu = Math.max(maxRu, h.columns().stream().filter(c -> c.side() == Side.RUSSIAN
                        && !c.onEdge() && c.nodeId().equals("nykarleby"))
                        .mapToInt(Driver.ColumnObs::men).sum());
            }
            if (swedishHeld(june24, "nykarleby")) held24++;
            if (swedishHeld(last, "nykarleby")) heldEnd++;
            maxRussian.add((double) maxRu);
            nyBattles += (int) r.battleObs.stream().filter(b -> "nykarleby".equals(b.nodeId())).count();
            battles.add((double) r.battleObs.size());
            swMen.add((double) r.game.state().columns().values().stream()
                    .filter(c -> c.side() == Side.SWEDISH).mapToInt(Column::men).sum());
            ruMen.add((double) r.game.state().columns().values().stream()
                    .filter(c -> c.side() == Side.RUSSIAN).mapToInt(Column::men).sum());
            int[] lost = losses(r.game);
            hunger[0] += lost[0]; hunger[1] += lost[1]; combat[0] += lost[2]; combat[1] += lost[3];
            for (GameEvent e : r.game.state().log()) {
                Matcher m = prisoners.matcher(e.message());
                if (!m.find()) continue;
                int i = e.message().contains("is cut off and surrenders") ? 0
                        : e.message().startsWith("Pursuit takes") ? 2
                        : e.message().contains("surrenders:") ? 1 : -1;
                if (i >= 0) { capEvents[i]++; capMen[i] += Integer.parseInt(m.group(1)); }
            }
        }
        System.out.printf(Locale.ROOT,
                "  Nykarleby Swedish-held (Swedish men there, no Russian) end of 24 June %d/%d, at the end %d/%d; "
                + "battles there %d in %d games; max Russian men there mean %.0f%n"
                + "  men at the end Swedish %.0f, Russian %.0f; battles mean %.1f; hunger losses mean Swedish %.0f, "
                + "Russian %.0f; battle losses mean Swedish %.0f, Russian %.0f%n"
                + "  capture in %d games: cut off %d events (%d men), beaten and isolated %d (%d), pursuit %d (%d); "
                + "%.0f prisoners a game%n",
                held24, n, heldEnd, n, nyBattles, n, mean(maxRussian), mean(swMen), mean(ruMen),
                mean(battles), hunger[0] / (double) n, hunger[1] / (double) n,
                combat[0] / (double) n, combat[1] / (double) n, n,
                capEvents[0], capMen[0], capEvents[1], capMen[1], capEvents[2], capMen[2],
                (capMen[0] + capMen[1] + capMen[2]) / (double) n);
    }
    private static boolean swedishHeld(Driver.HalfDayObs h, String node) {
        return h != null
                && h.columns().stream().anyMatch(c -> c.side() == Side.SWEDISH && !c.onEdge()
                        && c.nodeId().equals(node))
                && h.columns().stream().noneMatch(c -> c.side() == Side.RUSSIAN && !c.onEdge()
                        && c.nodeId().equals(node));
    }

    private static int[] losses(Game g) {
        int[] r = new int[4];
        Pattern sick = Pattern.compile("(\\d+) sick/deserted");
        Pattern combat = Pattern.compile("losses (\\d+) Swedish, (\\d+) Russian");
        for (GameEvent e : g.state().log()) {
            Matcher m = sick.matcher(e.message());
            if (e.type() == GameEvent.Type.STARVATION && m.find())
                r[e.side() == Side.SWEDISH ? 0 : 1] += Integer.parseInt(m.group(1));
            Matcher c = combat.matcher(e.message());
            if (c.find()) { r[2] += Integer.parseInt(c.group(1)); r[3] += Integer.parseInt(c.group(2)); }
        }
        return r;
    }

    // ---- small helpers ------------------------------------------------------
    private static int men(Game g) {
        return g.state().columns().values().stream().mapToInt(Column::men).sum();
    }
    private static long count(Driver.Run r, GameEvent.Type t) {
        return r.game.state().log().stream().filter(e -> e.type() == t).count();
    }
    private static LocalDate dateAt(Driver.Run r, String col, String node) {
        var m = r.firstAt.get(col); return m == null ? null : m.get(node);
    }
    private static String foodAt(Driver.Run r, String col, String node) {
        var m = col == null ? null : r.foodOnArrival.get(col);
        return m == null || !m.containsKey(node) ? "-" : String.format(Locale.ROOT, "%.1f", m.get(node));
    }
    private static String menAt(Driver.Run r, String col, String node) {
        var m = col == null ? null : r.menOnArrival.get(col);
        return m == null || !m.containsKey(node) ? "-" : String.valueOf(m.get(node));
    }
    private static LocalDate median(List<LocalDate> ds) {
        List<LocalDate> s = ds.stream().sorted().toList();
        return s.get(s.size() / 2);
    }
    private static double mean(List<Double> xs) {
        return xs.stream().mapToDouble(x -> x).average().orElse(0);
    }
}
