package com.breadandbayonets.test;

import com.breadandbayonets.ai.*;
import com.breadandbayonets.core.*;
import com.breadandbayonets.tools.Driver;

import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.*;

/**
 * AI and headless-simulation checks, separate from the core SelfTest:
 * {@code ./run.sh aitest}. Legality, determinism, that the AI's whole world is
 * a SideView, and that the supply/report reasoning does what it claims.
 */
public final class AiSelfTest {
    private static int checks, failures;

    public static void main(String[] args) throws Exception {
        Scenario sc = DataLoader.load(Path.of("data"));

        // The AI cannot be handed the truth: no method or field of the AI
        // package mentions Game, GameState or a mutable Column.
        for (Class<?> c : List.of(AiPlayer.class, AiPlans.class, AiPlayer.Decision.class)) {
            Set<Class<?>> types = new HashSet<>();
            for (Method m : c.getDeclaredMethods()) {
                types.add(m.getReturnType()); types.addAll(List.of(m.getParameterTypes()));
            }
            for (Field f : c.getDeclaredFields()) types.add(f.getType());
            for (Constructor<?> k : c.getDeclaredConstructors()) types.addAll(List.of(k.getParameterTypes()));
            check(c.getSimpleName() + " sees no Game/GameState/Column",
                    !types.contains(Game.class) && !types.contains(GameState.class)
                            && !types.contains(Column.class) && !types.contains(Magazine.class));
        }
        Game g = new Game(sc, 1);
        boolean threw = false;
        try { new AiPlayer(Side.SWEDISH).decide(g.viewFor(Side.RUSSIAN)); }
        catch (IllegalArgumentException e) { threw = true; }
        check("an AI refuses the other side's view", threw);
        threw = false;
        try { new AiPlayer(Side.SWEDISH).decide(g.omniscientView()); }
        catch (IllegalArgumentException e) { threw = true; }
        check("an AI refuses the omniscient view", threw);

        // Stateless: the same view gives the same orders, for own columns only.
        AiPlayer ai = new AiPlayer(Side.SWEDISH);
        Views.SideView v = g.viewFor(Side.SWEDISH);
        check("same view, same orders", ai.orders(v).equals(ai.orders(v)));
        Set<String> own = new HashSet<>();
        v.columns().forEach(c -> own.add(c.id()));
        check("orders only for own columns",
                ai.orders(v).stream().allMatch(o -> own.contains(o.columnId())));
        check("every order is accepted by the engine",
                g.submitOrders(Side.SWEDISH, ai.orders(v)).isEmpty());
        check("both sides have plans for their known columns",
                AiPlans.forSide(Side.SWEDISH).containsKey("brigade5_sandels")
                        && AiPlans.forSide(Side.RUSSIAN).containsKey("barclay"));

        // Supply: a hungry brigade in a district that can bake a surplus halts.
        Game hungry = new Game(sc, 1);
        hungry.state().columns().keySet().retainAll(List.of("brigade2_dobeln"));
        hungry.state().reports().get(Side.SWEDISH).clear();
        Column d = hungry.state().column("brigade2_dobeln");
        d.setPosition(Position.at("kalajoki")); d.setFoodRations(d.men() * 0.5); d.setFatigue(20);
        AiPlayer.Decision pause = decision(new AiPlayer(Side.SWEDISH), hungry, Side.SWEDISH, d.id());
        check("hungry brigade takes a baking pause",
                pause != null && pause.order().type() != Order.Type.MOVE
                        && pause.reason().startsWith("baking pause at kalajoki"));
        d.setFoodRations(d.men() * 5.0);
        AiPlayer.Decision fed = decision(new AiPlayer(Side.SWEDISH), hungry, Side.SWEDISH, d.id());
        check("the same brigade full of bread marches on",
                fed != null && fed.order().type() == Order.Type.MOVE
                        && "gamlakarleby".equals(fed.order().destinationNodeId()));

        // Reports, not reality: a delaying corps gives ground to a reported
        // army that is not there, and stands when no report says otherwise.
        Game quiet = new Game(sc, 1);
        quiet.state().reports().get(Side.RUSSIAN).clear();
        AiPlayer.Decision stand = decision(new AiPlayer(Side.RUSSIAN), quiet, Side.RUSSIAN, "tuchkov_main");
        check("no reports: Tuchkov stands at Brahestad",
                stand != null && stand.order().type() != Order.Type.MOVE);
        quiet.state().reports().get(Side.RUSSIAN).put("ghost", new GameState.Report("ghost",
                "Reported army", Side.SWEDISH, Position.at("siikajoki"), 9000, 0.25, 0, quiet.date()));
        AiPlayer.Decision retreat = decision(new AiPlayer(Side.RUSSIAN), quiet, Side.RUSSIAN, "tuchkov_main");
        check("a reported 9000 at Siikajoki makes him give ground to Kalajoki",
                retreat != null && retreat.order().type() == Order.Type.MOVE
                        && "kalajoki".equals(retreat.order().destinationNodeId()));

        // Mass: a lone brigade does not attack a reported corps.
        Game lone = new Game(sc, 1);
        lone.state().columns().keySet().retainAll(List.of("brigade2_dobeln"));
        lone.state().reports().get(Side.SWEDISH).clear();
        Column b = lone.state().column("brigade2_dobeln");
        b.setPosition(Position.at("kalajoki")); b.setFoodRations(b.men() * 5.0); b.setFatigue(10);
        lone.state().reports().get(Side.SWEDISH).put("ghost", new GameState.Report("ghost",
                "Reported corps", Side.RUSSIAN, Position.at("gamlakarleby"), 5000, 0.25, 0, lone.date()));
        AiPlayer.Decision massing = decision(new AiPlayer(Side.SWEDISH), lone, Side.SWEDISH, b.id());
        check("a lone brigade masses instead of attacking a reported 5000",
                massing != null && massing.order().type() != Order.Type.MOVE);

        // Whole games: legal, finished, deterministic, and the army moves.
        for (long seed : List.of(1L, 2L, 3L, 4L, 5L)) {
            Driver.Run r = Driver.aiVsAi(new Game(sc, seed));
            check("seed " + seed + " finishes with no rejected orders",
                    r.game.finished() && r.orderErrors.isEmpty());
            check("seed " + seed + " no negative men or food",
                    r.game.state().columns().values().stream()
                            .allMatch(c -> c.men() >= 0 && c.foodRations() >= 0));
        }
        String a = Driver.fingerprint(Driver.aiVsAi(new Game(sc, 7)).game);
        String c2 = Driver.fingerprint(Driver.aiVsAi(new Game(sc, 7)).game);
        String other = Driver.fingerprint(Driver.aiVsAi(new Game(sc, 8)).game);
        check("same seed twice is the same game", a.equals(c2));
        check("a different seed is a different game", !a.equals(other));
        Driver.Run r = Driver.aiVsAi(new Game(sc, 2));
        check("the Swedish AI reaches Kalajoki in May (seed 2)",
                r.firstAt.values().stream().anyMatch(m -> m.containsKey("kalajoki")
                        && m.get("kalajoki").getMonthValue() == 5));
        check("Sandels reaches Pulkkila and Idensalmi (seed 2)",
                r.firstAt.get("brigade5_sandels").containsKey("pulkkila")
                        && r.firstAt.get("brigade5_sandels").containsKey("idensalmi"));
        check("baking pauses happen in a real game",
                r.decisions.stream().anyMatch(x -> x.reason().startsWith("baking pause")));
        check("the Russian AI gives ground rather than dissolving",
                r.game.state().columns().values().stream()
                        .filter(x -> x.side() == Side.RUSSIAN).mapToInt(Column::men).sum() > 10000);

        System.out.printf("AiSelfTest: %d checks, %d failures%n", checks, failures);
        if (failures > 0) System.exit(1);
    }

    private static AiPlayer.Decision decision(AiPlayer ai, Game g, Side s, String col) {
        return ai.decide(g.viewFor(s)).stream()
                .filter(x -> x.order().columnId().equals(col)).findFirst().orElse(null);
    }
    private static void check(String name, boolean ok) {
        checks++;
        if (!ok) { failures++; System.out.println("FAIL: " + name); }
    }
}
