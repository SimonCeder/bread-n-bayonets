package com.breadandbayonets.tools;

import com.breadandbayonets.core.*;

import java.nio.file.Path;
import java.util.*;

/**
 * Headless AI-vs-AI. Usage:
 *   Sim [seed] [--trace] [--events] [--decisions]   one game, May-June 1808
 *   Sim --seeds N [firstSeed]                        N games, one line each
 * Both sides are played by the AI from their own information view only.
 */
public final class Sim {
    public static void main(String[] args) throws Exception {
        List<String> a = new ArrayList<>(List.of(args));
        String dataDir = a.stream().filter(x -> x.startsWith("--data=")).findFirst()
                .map(x -> x.substring(7)).orElse("data");
        a.removeIf(x -> x.startsWith("--data="));
        Scenario sc = DataLoader.load(Path.of(dataDir));
        if (a.remove("--seeds")) {
            int n = a.isEmpty() ? 20 : Integer.parseInt(a.remove(0));
            long first = a.isEmpty() ? 1 : Long.parseLong(a.remove(0));
            for (long s = first; s < first + n; s++) System.out.println(summary(s, Driver.aiVsAi(new Game(sc, s))));
            return;
        }
        boolean trace = a.remove("--trace"), events = a.remove("--events"),
                decisions = a.remove("--decisions");
        long seed = a.isEmpty() ? 1 : Long.parseLong(a.get(0));
        Driver.Run r = Driver.aiVsAi(new Game(sc, seed), null, trace);
        if (trace) r.trace.forEach(System.out::println);
        if (decisions) r.decisions.forEach(d -> System.out.printf("%s %-8s %-22s %s%n",
                d.date(), d.side().id(), d.columnId(), d.reason()));
        if (events) r.game.state().log().forEach(e -> System.out.printf("%s %-14s %s%n",
                e.date(), e.type(), e.message()));
        System.out.println(summary(seed, r));
        System.out.println(Driver.snapshot(r.game));
        if (!r.orderErrors.isEmpty()) System.out.println("ORDER ERRORS: " + r.orderErrors);
    }

    static String summary(long seed, Driver.Run r) {
        Game g = r.game;
        int sw = 0, ru = 0, battles = 0, starv = 0;
        for (Column c : g.state().columns().values())
            if (c.side() == Side.SWEDISH) sw += c.men(); else ru += c.men();
        for (GameEvent e : g.state().log()) {
            if (e.type() == GameEvent.Type.COMBAT && e.message().startsWith("Battle")) battles++;
            if (e.type() == GameEvent.Type.STARVATION) starv++;
        }
        return String.format(Locale.ROOT,
                "seed %d: %s, Swedish %d men, Russian %d, %d battles, %d starvation half-days, "
                        + "Kalajoki %s, Kuopio(Sandels) %s, Gamla Karleby %s, Lappo %s, order errors %d",
                seed, g.date(), sw, ru, battles, starv,
                firstSwedishAt(r, "kalajoki"), at(r, "brigade5_sandels", "kuopio"),
                firstSwedishAt(r, "gamlakarleby"), firstSwedishAt(r, "lappo"), r.orderErrors.size());
    }

    static String at(Driver.Run r, String col, String node) {
        var m = r.firstAt.get(col);
        return m == null || !m.containsKey(node) ? "never" : m.get(node).toString();
    }
    static java.time.LocalDate firstSwedishAtDate(Driver.Run r, String node) {
        java.time.LocalDate best = null;
        for (var e : r.firstAt.entrySet()) {
            Column c = r.game.state().column(e.getKey());
            if (c == null || c.side() != Side.SWEDISH || e.getKey().equals("fieandt")) continue;
            java.time.LocalDate d = e.getValue().get(node);
            if (d != null && (best == null || d.isBefore(best))) best = d;
        }
        return best;
    }
    static String firstSwedishAt(Driver.Run r, String node) {
        var d = firstSwedishAtDate(r, node);
        return d == null ? "never" : d.toString();
    }
}
