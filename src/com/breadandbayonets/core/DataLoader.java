package com.breadandbayonets.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;

/**
 * Parser for the CONTRACT.md data files: UTF-8, | separated, # comments.
 * Extra param/doctrine keys are tolerated, missing ones defaulted; structural
 * problems are collected and thrown together with file:line references.
 */
public final class DataLoader {
    private DataLoader() {}
    public static Scenario load(Path network, Path scenario) throws IOException {
        return parse(Files.readString(network, StandardCharsets.UTF_8),
                     Files.readString(scenario, StandardCharsets.UTF_8));
    }
    public static Scenario load(Path dataDir) throws IOException {
        return load(dataDir.resolve("network.txt"), dataDir.resolve("scenario.txt"));
    }
    private record Line(String where, String[] f) {}
    private static List<Line> lines(String text, String file) {
        List<Line> r = new ArrayList<>(); int n = 0;
        for (String s : text.split("\\R")) {
            n++; s = s.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            r.add(new Line(file + ":" + n, s.split("\\|", -1)));
        }
        return r;
    }
    private static String g(String[] f, int i) { return i < f.length ? f[i].trim() : ""; }
    private static double num(String[] f, int i, double d) {
        String s = g(f, i); if (s.isEmpty() || s.equals("-")) return d;
        return Double.parseDouble(s);
    }

    public static Scenario parse(String networkText, String scenarioText) {
        List<String> errors = new ArrayList<>();
        Map<String, NodeDef> nodes = new LinkedHashMap<>(); List<EdgeDef> edges = new ArrayList<>();
        for (Line l : lines(networkText, "network.txt")) {
            String[] f = l.f();
            try {
                switch (g(f, 0)) {
                    case "node" -> {
                        NodeDef nd = new NodeDef(g(f,1), g(f,2), num(f,3,0), num(f,4,0), g(f,5),
                                num(f,6,0) != 0, num(f,7,0), num(f,8,50), num(f,9,0), g(f,10));
                        if (nd.id().isEmpty() || nodes.putIfAbsent(nd.id(), nd) != null)
                            errors.add(l.where() + " duplicate/empty node id " + nd.id());
                    }
                    case "edge" -> edges.add(new EdgeDef(g(f,1), g(f,2), num(f,3,0),
                            (int) Math.round(num(f,4,2)), g(f,5).isEmpty() ? "main" : g(f,5),
                            num(f,6,0) != 0, g(f,7)));
                    default -> errors.add(l.where() + " unknown record " + g(f,0));
                }
            } catch (Exception e) { errors.add(l.where() + " " + e.getMessage()); }
        }
        for (EdgeDef e : edges) {
            if (!nodes.containsKey(e.a()) || !nodes.containsKey(e.b()))
                errors.add("edge with unknown node: " + e.a() + "-" + e.b());
            if (e.halfDays() < 1) errors.add("edge halfDays < 1: " + e.a() + "-" + e.b());
        }
        Network network = new Network(nodes, edges);
        Map<String, String> params = new LinkedHashMap<>();
        Map<Side, Map<String, String>> doctrineRaw = new EnumMap<>(Side.class);
        List<Magazine> magazines = new ArrayList<>(); Map<String, Column> columns = new LinkedHashMap<>();
        Map<String, Double> foodDays = new HashMap<>();
        List<Scenario.SeaLine> sea = new ArrayList<>();
        Map<String, Object[]> reinf = new LinkedHashMap<>(); Map<String, List<Unit>> runits = new HashMap<>();
        List<Line> unitLines = new ArrayList<>();
        List<Scenario.Subcommander> subcommanders = new ArrayList<>();
        for (Line l : lines(scenarioText, "scenario.txt")) {
            String[] f = l.f();
            try {
                switch (g(f, 0)) {
                    case "param" -> params.put(g(f,1), g(f,2));
                    case "doctrine" -> doctrineRaw.computeIfAbsent(Side.parse(g(f,1)), k -> new HashMap<>())
                            .put(g(f,2), g(f,3));
                    case "magazine" -> {
                        needNode(network, g(f,2), l, errors);
                        magazines.add(new Magazine(Side.parse(g(f,1)), g(f,2), num(f,3,0), num(f,4,0),
                                num(f,5,0), num(f,6,0), g(f,7)));
                    }
                    case "column" -> {
                        needNode(network, g(f,5), l, errors);
                        String to = g(f,6); boolean onEdge = !to.isEmpty() && !to.equals("-");
                        if (onEdge) {
                            needNode(network, to, l, errors);
                            if (network.edge(g(f,5), to) == null)
                                errors.add(l.where() + " no edge " + g(f,5) + "-" + to);
                        }
                        Column c = new Column(g(f,1), Side.parse(g(f,2)), g(f,3), g(f,4),
                                onEdge ? new Position(g(f,5), to, num(f,7,0)) : Position.at(g(f,5)),
                                0, num(f,9,80), num(f,10,0), g(f,11));
                        if (columns.putIfAbsent(c.id(), c) != null) errors.add(l.where() + " duplicate column " + c.id());
                        foodDays.put(c.id(), num(f,8,3));
                    }
                    case "unit", "runit" -> unitLines.add(l);
                    case "subcommander" -> subcommanders.add(new Scenario.Subcommander(
                            g(f,1), g(f,2), (int) Math.round(num(f,3,3)), g(f,4)));
                    case "reinforcement" -> {
                        needNode(network, g(f,6), l, errors);
                        reinf.put(g(f,3), new Object[]{LocalDate.parse(g(f,1)), Side.parse(g(f,2)),
                                g(f,3), g(f,4), g(f,5), g(f,6), g(f,7)});
                    }
                    case "sea" -> {
                        needNode(network, g(f,2), l, errors);
                        sea.add(new Scenario.SeaLine(Side.parse(g(f,1)), g(f,2),
                                LocalDate.parse(g(f,3)), num(f,4,0), g(f,5)));
                    }
                    default -> errors.add(l.where() + " unknown record " + g(f,0));
                }
            } catch (Exception e) { errors.add(l.where() + " " + e.getMessage()); }
        }
        for (Line l : unitLines) {
            String[] f = l.f();
            try {
                Unit u = new Unit(g(f,2), g(f,3), (int) Math.round(num(f,4,0)),
                        (int) Math.round(num(f,5,0)), (int) Math.round(num(f,6,3)), g(f,7));
                if (g(f,0).equals("unit")) {
                    Column c = columns.get(g(f,1));
                    if (c == null) errors.add(l.where() + " unit for unknown column " + g(f,1));
                    else c.units().add(u);
                } else runits.computeIfAbsent(g(f,1), k -> new ArrayList<>()).add(u);
            } catch (Exception e) { errors.add(l.where() + " " + e.getMessage()); }
        }
        for (Column c : columns.values()) {
            c.setFoodRations(foodDays.getOrDefault(c.id(), 3.0) * c.men());
            if (c.units().isEmpty()) errors.add("column without units: " + c.id());
        }
        List<Scenario.Reinforcement> reinforcements = new ArrayList<>();
        for (Object[] a : reinf.values()) {
            List<Unit> us = runits.getOrDefault((String) a[2], List.of());
            if (us.isEmpty()) errors.add("reinforcement without runits: " + a[2]);
            reinforcements.add(new Scenario.Reinforcement((LocalDate) a[0], (Side) a[1], (String) a[2],
                    (String) a[3], (String) a[4], (String) a[5], (String) a[6], us));
        }
        for (String id : runits.keySet()) if (!reinf.containsKey(id)) errors.add("runit for unknown reinforcement " + id);
        for (Scenario.Subcommander sub : subcommanders)
            if (!columns.containsKey(sub.columnId()) && !reinf.containsKey(sub.columnId()))
                errors.add("subcommander for unknown column " + sub.columnId());
        if (!errors.isEmpty()) throw new IllegalArgumentException("data errors:\n  " + String.join("\n  ", errors));
        Map<Side, Doctrine> doctrines = new EnumMap<>(Side.class);
        for (Side s : Side.values()) doctrines.put(s, Doctrine.of(s, doctrineRaw.get(s)));
        return new Scenario(network, new Params(params), doctrines,
                new ArrayList<>(columns.values()), magazines, reinforcements, sea, subcommanders);
    }
    private static void needNode(Network n, String id, Line l, List<String> errors) {
        if (!n.hasNode(id)) errors.add(l.where() + " unknown node " + id);
    }
}
