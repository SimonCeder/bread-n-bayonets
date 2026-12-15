package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.*;

/** Loaded, validated data. Reusable: each Game deep-copies the initial state. */
public final class Scenario {
    public record Reinforcement(LocalDate date, Side side, String columnId, String name,
                                String commander, String nodeId, String note, List<Unit> units) {}
    public record SeaLine(Side side, String nodeId, LocalDate fromDate, double rationsPerWeek, String note) {}
    /** A named officer a column can give a detachment to, once. Data, not engine knowledge. */
    public record Subcommander(String columnId, String name, int quality, String note) {}
    private final Network network; private final Params params;
    private final Map<Side, Doctrine> doctrines; private final List<Column> columns;
    private final List<Magazine> magazines; private final List<Reinforcement> reinforcements;
    private final List<SeaLine> seaLines; private final List<Subcommander> subcommanders;
    public Scenario(Network n, Params p, Map<Side, Doctrine> d, List<Column> c, List<Magazine> m,
                    List<Reinforcement> r, List<SeaLine> s) { this(n, p, d, c, m, r, s, List.of()); }
    public Scenario(Network n, Params p, Map<Side, Doctrine> d, List<Column> c, List<Magazine> m,
                    List<Reinforcement> r, List<SeaLine> s, List<Subcommander> sub) {
        network = n; params = p; doctrines = Map.copyOf(d); columns = c; magazines = m;
        reinforcements = r; seaLines = s; subcommanders = sub;
    }
    public Network network() { return network; } public Params params() { return params; }
    public Doctrine doctrine(Side s) { return doctrines.get(s); }
    public Map<Side, Doctrine> doctrines() { return doctrines; }
    public List<Column> columns() { return columns; } public List<Magazine> magazines() { return magazines; }
    public List<Reinforcement> reinforcements() { return reinforcements; }
    public List<SeaLine> seaLines() { return seaLines; }
    public List<Subcommander> subcommanders() { return subcommanders; }
}
