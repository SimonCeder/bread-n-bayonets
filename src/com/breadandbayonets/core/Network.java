package com.breadandbayonets.core;

import java.util.*;

/** Static point-to-point network: nodes, edges, shortest paths (by half-days). */
public final class Network {
    private final Map<String, NodeDef> nodes;
    private final List<EdgeDef> edges;
    private final Map<String, List<EdgeDef>> byNode = new HashMap<>();
    private final Map<String, Map<String, Double>> distCache = new HashMap<>();
    private final Map<String, Map<String, String>> prevCache = new HashMap<>();

    public Network(Map<String, NodeDef> nodes, List<EdgeDef> edges) {
        this.nodes = Collections.unmodifiableMap(new LinkedHashMap<>(nodes));
        this.edges = List.copyOf(edges);
        for (EdgeDef e : edges) {
            byNode.computeIfAbsent(e.a(), k -> new ArrayList<>()).add(e);
            byNode.computeIfAbsent(e.b(), k -> new ArrayList<>()).add(e);
        }
    }
    public Map<String, NodeDef> nodes() { return nodes; }
    public List<EdgeDef> edges() { return edges; }
    public NodeDef node(String id) { return nodes.get(id); }
    public boolean hasNode(String id) { return nodes.containsKey(id); }
    public List<EdgeDef> edgesAt(String id) { return byNode.getOrDefault(id, List.of()); }
    public List<String> neighbours(String id) {
        List<String> r = new ArrayList<>();
        for (EdgeDef e : edgesAt(id)) r.add(e.other(id));
        return r;
    }
    public EdgeDef edge(String a, String b) {
        for (EdgeDef e : edgesAt(a)) if (e.touches(b)) return e;
        return null;
    }
    private void dijkstra(String src) {
        if (distCache.containsKey(src)) return;
        Map<String, Double> d = new HashMap<>(); Map<String, String> p = new HashMap<>();
        PriorityQueue<String> q = new PriorityQueue<>(Comparator.comparingDouble(n -> d.getOrDefault(n, 1e18)));
        d.put(src, 0.0); q.add(src);
        while (!q.isEmpty()) {
            String n = q.poll();
            for (EdgeDef e : edgesAt(n)) {
                String m = e.other(n); double nd = d.get(n) + e.halfDays();
                if (nd < d.getOrDefault(m, 1e18)) { d.put(m, nd); p.put(m, n); q.add(m); }
            }
        }
        distCache.put(src, d); prevCache.put(src, p);
    }
    /** Shortest distance in days (nominal, ignores mud/mode); POSITIVE_INFINITY if unreachable. */
    public double distanceDays(String a, String b) {
        if (a.equals(b)) return 0;
        dijkstra(a);
        Double d = distCache.get(a).get(b);
        return d == null ? Double.POSITIVE_INFINITY : d / 2.0;
    }
    /** Node ids from a (exclusive) to b (inclusive); empty if a==b or unreachable. */
    public List<String> path(String a, String b) {
        if (a.equals(b)) return List.of();
        dijkstra(a);
        if (!distCache.get(a).containsKey(b)) return List.of();
        LinkedList<String> r = new LinkedList<>();
        for (String n = b; n != null && !n.equals(a); n = prevCache.get(a).get(n)) r.addFirst(n);
        return r;
    }
    /** Distance in days between two positions, endpoints and same-edge considered. */
    public double distanceDays(Position p, Position q) {
        if (p.onEdge() && q.onEdge()) {
            EdgeDef e = edge(p.nodeId(), p.edgeToId());
            if (e != null && e.touches(q.nodeId()) && e.touches(q.edgeToId())) {
                double pp = p.nodeId().equals(e.a()) ? p.progressHalfDays() : e.halfDays() - p.progressHalfDays();
                double qq = q.nodeId().equals(e.a()) ? q.progressHalfDays() : e.halfDays() - q.progressHalfDays();
                return Math.abs(pp - qq) / 2.0;
            }
        }
        double best = Double.POSITIVE_INFINITY;
        for (Object[] x : endpoints(p)) for (Object[] y : endpoints(q))
            best = Math.min(best, (Double) x[1] + distanceDays((String) x[0], (String) y[0]) + (Double) y[1]);
        return best;
    }
    public double distanceDays(String node, Position p) { return distanceDays(Position.at(node), p); }
    private List<Object[]> endpoints(Position p) {
        if (!p.onEdge()) return List.<Object[]>of(new Object[]{p.nodeId(), 0.0});
        EdgeDef e = edge(p.nodeId(), p.edgeToId());
        double len = e == null ? p.progressHalfDays() : e.halfDays();
        return List.<Object[]>of(new Object[]{p.nodeId(), p.progressHalfDays() / 2.0},
                                 new Object[]{p.edgeToId(), Math.max(0, len - p.progressHalfDays()) / 2.0});
    }
    /** Nearest node to a position (the district a column draws food from). */
    public String nearestNode(Position p) {
        if (!p.onEdge()) return p.nodeId();
        EdgeDef e = edge(p.nodeId(), p.edgeToId());
        return e != null && p.progressHalfDays() > e.halfDays() / 2.0 ? p.edgeToId() : p.nodeId();
    }
    /** Interpolated layout coordinates for a position (presentation data only). */
    public double[] xy(Position p) {
        NodeDef n = node(p.nodeId());
        if (!p.onEdge()) return new double[]{n.x(), n.y()};
        NodeDef m = node(p.edgeToId()); EdgeDef e = edge(p.nodeId(), p.edgeToId());
        double t = e == null || e.halfDays() == 0 ? 0 : Math.min(1, p.progressHalfDays() / e.halfDays());
        return new double[]{n.x() + (m.x() - n.x()) * t, n.y() + (m.y() - n.y()) * t};
    }
}
