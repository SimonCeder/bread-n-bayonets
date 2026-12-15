package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Replaceable battle resolution. The engine detects contact, builds a Context,
 * and applies the Outcome (losses, ammunition, fatigue, loser retreats along an
 * edge). A tactical battle layer can later implement this interface instead.
 * nodeId is set for a node battle; edgeA/edgeB for a meeting on a road.
 * Surprise is an information state computed by the engine from the defender's
 * reports, not a die roll in the resolver: a tactical layer receives the same
 * fact (the defender deploys unready, outposts overrun) and its reason.
 */
public interface CombatResolver {
    enum Surprise { NONE, PARTIAL, COMPLETE }
    record Context(LocalDate date, String nodeId, String edgeA, String edgeB, Side defender,
                   List<Column> swedish, List<Column> russian, Network network,
                   Params params, Rng rng, Surprise surprise, String surpriseReason) {
        public Context(LocalDate date, String nodeId, String edgeA, String edgeB, Side defender,
                       List<Column> swedish, List<Column> russian, Network network,
                       Params params, Rng rng) {
            this(date, nodeId, edgeA, edgeB, defender, swedish, russian, network, params, rng,
                    Surprise.NONE, "");
        }
        public List<Column> of(Side s) { return s == Side.SWEDISH ? swedish : russian; }
    }
    record Outcome(Side winner, Map<String, Integer> lossesByColumn,
                   Map<String, Double> ammoUsedByColumn, double swedishPower, double russianPower,
                   List<String> notes, String summary) {}
    Outcome resolve(Context ctx);
}
