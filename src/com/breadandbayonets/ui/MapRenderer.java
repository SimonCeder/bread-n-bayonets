package com.breadandbayonets.ui;

import com.breadandbayonets.core.EdgeDef;
import com.breadandbayonets.core.Network;
import com.breadandbayonets.core.NodeDef;
import com.breadandbayonets.core.Side;
import com.breadandbayonets.core.Views;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Draws one information view as a map, in the data file's own layout coordinates
 * (network.txt x/y). Nothing about Ostrobothnia is hard-coded here: nodes, roads,
 * ports and even the coastline (a line through the port nodes, pushed out to sea)
 * come from the view, so another scenario or another shell reuses this unchanged.
 * No game rules either — this class only reads a {@link Views.SideView}.
 *
 * <p>Counters are offset from their node or road position and tied to it with a
 * leader line, so the node itself stays visible and clickable as a march
 * destination. Stacks, node names and road-day labels are placed by trying
 * candidate positions and scoring overlaps, which keeps the crowded north
 * (Siikajoki and friends) readable without hand-placed coordinates.
 */
final class MapRenderer {
    static final Color LAND = new Color(0xE9E0C9);
    static final Color SEA = new Color(0xA9C3D2);
    static final Color SEA_EDGE = new Color(0x7FA0B4);
    static final Color INK = new Color(0x2B2519);
    static final Color ROAD_MAIN = new Color(0x8A6A42);
    static final Color ROAD_POOR = new Color(0x9A8465);
    static final Color SWEDISH = new Color(0x2B5C9E);
    static final Color SWEDISH_TRIM = new Color(0xE8C547);
    static final Color RUSSIAN = new Color(0x2F6240);
    static final Color RUSSIAN_TRIM = new Color(0xB03A2E);
    static final Color ROUTE = new Color(0xB03030);
    static final Color CREAM = new Color(0xF6F0DC);

    private static final double COUNTER_W = 98, COUNTER_H = 38, REPORT_W = 86, GAP = 4;
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final Font TOWN_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(17.5f);
    private static final Font NODE_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(16f);
    private static final Font NAME_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(14f);
    private static final Font SMALL_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(11f);
    private static final Font PILL_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(11f);
    private static final Font DAYS_FONT = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(11.5f);

    /** What a click landed on; at most one field is non-null. */
    record Hit(String columnId, String reportColumnId, String nodeId) {
        static final Hit NONE = new Hit(null, null, null);
    }

    private record Leader(double x1, double y1, double x2, double y2, boolean report, Side side) {}
    private record Obstacle(Rectangle2D.Double rect, double weight) {}
    private record PlacedMagazine(Views.MagazineView magazine, Rectangle2D.Double rect) {}
    private record DaysLabel(String text, Rectangle2D.Double rect) {}

    private static final class Layout {
        final Map<String, Rectangle2D.Double> columns = new LinkedHashMap<>();
        final Map<String, Rectangle2D.Double> reports = new LinkedHashMap<>();
        final Map<String, Rectangle2D.Double> labels = new LinkedHashMap<>();
        final List<Leader> leaders = new ArrayList<>();
        final List<PlacedMagazine> magazines = new ArrayList<>();
        final List<DaysLabel> days = new ArrayList<>();
    }

    private Views.SideView view;
    private Layout layout;
    private String selectedColumn, selectedNode, selectedReport, hoverNode;
    private boolean previewRoute;

    void setView(Views.SideView v) { if (v != view) { view = v; layout = null; } }
    Views.SideView view() { return view; }
    void setSelection(String column, String node, String report) {
        selectedColumn = column; selectedNode = node; selectedReport = report;
    }
    void setHoverNode(String node, boolean previewRoute) {
        hoverNode = node; this.previewRoute = previewRoute;
    }

    static Color sideColor(Side s) { return s == Side.SWEDISH ? SWEDISH : RUSSIAN; }
    static Color trimColor(Side s) { return s == Side.SWEDISH ? SWEDISH_TRIM : RUSSIAN_TRIM; }
    static String men(int men) { return String.format(Locale.ENGLISH, "%,d", men); }
    static String days(double d) {
        return d == Math.rint(d) ? Integer.toString((int) d) : String.format(Locale.ENGLISH, "%.1f", d);
    }

    /** Counter label: the commander if known, else the kind of post it is. */
    static String shortName(Views.ColumnView c) {
        String commander = c.commander() == null ? "" : c.commander().trim();
        if (!commander.isEmpty() && !commander.equalsIgnoreCase("unknown"))
            return c.name().startsWith("HQ") ? "HQ " + commander : commander;
        if (c.detachment()) return c.name().replaceAll("(?i) detachment$", "") + " det.";
        String[] words = c.name().trim().split("\\s+");
        String last = words[words.length - 1];
        return words.length == 1 ? c.name()
                : Character.toUpperCase(last.charAt(0)) + last.substring(1);
    }

    // ---------------------------------------------------------------- geometry

    /** Data-coordinate area the map fits into the panel: all nodes plus a margin. */
    Rectangle2D.Double dataBounds() {
        double minX = 1e9, minY = 1e9, maxX = -1e9, maxY = -1e9;
        for (NodeDef n : view.network().nodes().values()) {
            minX = Math.min(minX, n.x()); maxX = Math.max(maxX, n.x());
            minY = Math.min(minY, n.y()); maxY = Math.max(maxY, n.y());
        }
        return new Rectangle2D.Double(minX - 92, minY - 72, maxX - minX + 184, maxY - minY + 144);
    }

    double scale(int w, int h, double zoom) {
        Rectangle2D.Double b = dataBounds();
        return Math.min(w / b.width, h / b.height) * zoom;
    }

    AffineTransform transform(int w, int h, double zoom, double panX, double panY) {
        Rectangle2D.Double b = dataBounds();
        double s = scale(w, h, zoom);
        AffineTransform at = new AffineTransform();
        at.translate((w - b.width * s) / 2 - b.x * s + panX,
                     (h - b.height * s) / 2 - b.y * s + panY);
        at.scale(s, s);
        return at;
    }

    Point2D.Double toData(double px, double py, int w, int h, double zoom, double panX, double panY) {
        AffineTransform at = transform(w, h, zoom, panX, panY);
        return new Point2D.Double((px - at.getTranslateX()) / at.getScaleX(),
                                  (py - at.getTranslateY()) / at.getScaleY());
    }

    Hit hit(double px, double py, int w, int h, double zoom, double panX, double panY) {
        if (view == null) return Hit.NONE;
        Point2D.Double p = toData(px, py, w, h, zoom, panX, panY);
        Layout l = layout();
        List<String> ids = new ArrayList<>(l.columns.keySet());
        for (int i = ids.size() - 1; i >= 0; i--)
            if (l.columns.get(ids.get(i)).contains(p)) return new Hit(ids.get(i), null, null);
        ids = new ArrayList<>(l.reports.keySet());
        for (int i = ids.size() - 1; i >= 0; i--)
            if (l.reports.get(ids.get(i)).contains(p)) return new Hit(null, ids.get(i), null);
        for (PlacedMagazine m : l.magazines)
            if (m.rect().contains(p)) return new Hit(null, null, m.magazine().nodeId());
        double reach = Math.max(16, 13 / scale(w, h, zoom));
        String best = null; double bestD = reach;
        for (NodeDef n : view.network().nodes().values()) {
            double d = Math.hypot(n.x() - p.x, n.y() - p.y);
            if (d < bestD) { bestD = d; best = n.id(); }
        }
        return best == null ? Hit.NONE : new Hit(null, null, best);
    }

    /** Port nodes, north to south; the coastline is this line pushed out to sea. */
    private List<Point2D.Double> coast() {
        List<NodeDef> ports = new ArrayList<>();
        for (NodeDef n : view.network().nodes().values()) if (n.port()) ports.add(n);
        ports.sort(Comparator.comparingDouble(NodeDef::y));
        List<Point2D.Double> pts = new ArrayList<>();
        for (NodeDef n : ports) pts.add(new Point2D.Double(n.x() - 44, n.y()));
        return pts;
    }

    private double coastX(double y, List<Point2D.Double> coast) {
        if (coast.isEmpty()) return -1e9;
        if (y <= coast.get(0).y) return coast.get(0).x;
        for (int i = 1; i < coast.size(); i++) {
            Point2D.Double a = coast.get(i - 1), b = coast.get(i);
            if (y <= b.y) return a.x + (b.x - a.x) * (b.y == a.y ? 0 : (y - a.y) / (b.y - a.y));
        }
        return coast.get(coast.size() - 1).x;
    }

    // ------------------------------------------------------------------ layout

    private Layout layout() {
        if (layout != null) return layout;
        Layout l = new Layout();
        Network net = view.network();
        List<Obstacle> obstacles = new ArrayList<>();
        List<Point2D.Double> roadPoints = new ArrayList<>();
        for (EdgeDef e : net.edges()) {
            NodeDef a = net.node(e.a()), b = net.node(e.b());
            double len = Math.hypot(b.x() - a.x(), b.y() - a.y());
            for (double d = 16; d < len - 10; d += 10)
                roadPoints.add(new Point2D.Double(a.x() + (b.x() - a.x()) * d / len,
                                                  a.y() + (b.y() - a.y()) * d / len));
        }
        for (NodeDef n : net.nodes().values())
            obstacles.add(new Obstacle(new Rectangle2D.Double(n.x() - 11, n.y() - 11, 22, 22), 7));
        Map<String, Integer> magAtNode = new LinkedHashMap<>();
        for (Views.MagazineView m : view.magazines()) {
            NodeDef n = net.node(m.nodeId());
            if (n == null) continue;
            int i = magAtNode.merge(m.nodeId(), 1, Integer::sum) - 1;
            Rectangle2D.Double r = new Rectangle2D.Double(n.x() + 8 + i * 23, n.y() - 29, 20, 20);
            l.magazines.add(new PlacedMagazine(m, r));
            obstacles.add(new Obstacle(r, 16));
        }
        placeCounters(l, obstacles, roadPoints);
        placeLabels(l, obstacles, roadPoints);
        placeDays(l, obstacles, roadPoints);
        return layout = l;
    }

    private double score(Rectangle2D.Double r, List<Obstacle> obstacles,
                         List<Point2D.Double> roadPoints, double roadCost) {
        double s = 0;
        for (Obstacle o : obstacles) s += overlap(r, o.rect()) * o.weight();
        for (Point2D.Double p : roadPoints)
            if (p.x > r.x - 3 && p.x < r.x + r.width + 3 && p.y > r.y - 3 && p.y < r.y + r.height + 3)
                s += roadCost;
        Rectangle2D.Double b = dataBounds();
        double outside = r.width * r.height - overlap(r, b);
        if (outside > 0) s += 600 + outside * 12;
        return s;
    }

    private static double overlap(Rectangle2D.Double a, Rectangle2D.Double b) {
        double w = Math.min(a.x + a.width, b.x + b.width) - Math.max(a.x, b.x);
        double h = Math.min(a.y + a.height, b.y + b.height) - Math.max(a.y, b.y);
        return w > 0 && h > 0 ? w * h : 0;
    }

    private record Group(List<Views.ColumnView> columns, List<Views.EnemyReport> reports,
                         double x, double y) {
        int size() { return columns.size() + reports.size(); }
        boolean isReport() { return !reports.isEmpty(); }
        boolean onRoad() {
            return isReport() ? reports.get(0).onEdge() : columns.get(0).onEdge();
        }
    }

    private void placeCounters(Layout l, List<Obstacle> obstacles, List<Point2D.Double> roadPoints) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (Views.ColumnView c : view.columns()) {
            String key = c.onEdge() ? "road:" + c.id() : "node:" + c.nodeId() + ":" + c.side();
            groups.computeIfAbsent(key, k -> new Group(new ArrayList<>(), new ArrayList<>(), c.x(), c.y()))
                  .columns().add(c);
        }
        for (Views.EnemyReport r : view.enemyReports()) {
            String key = r.onEdge() ? "road?" + r.columnId() : "node?" + r.nodeId();
            groups.computeIfAbsent(key, k -> new Group(new ArrayList<>(), new ArrayList<>(), r.x(), r.y()))
                  .reports().add(r);
        }
        List<Group> ordered = new ArrayList<>(groups.values());
        ordered.sort(Comparator.<Group>comparingInt(Group::size).reversed()
                .thenComparingDouble(Group::y).thenComparingDouble(Group::x));
        if (ordered.isEmpty()) return;
        // Candidate boxes around every anchor, each with its own cost (distance,
        // roads and nodes under it, sea, map edge). Nearness beats tidiness: a
        // counter far from its column lies about where the column is, one lying
        // over a road does not. A single greedy pass strands somebody in the
        // crowded north, so several orders are tried, each polished by moving
        // one stack at a time, and the cheapest whole map wins. Deterministic:
        // the shuffles use a fixed seed.
        record Candidate(Rectangle2D.Double rect, double cost) {}
        List<Point2D.Double> coast = coast();
        List<List<Candidate>> candidates = new ArrayList<>();
        for (Group g : ordered) {
            double cw = g.isReport() ? REPORT_W : COUNTER_W;
            int cols = g.size() <= 2 ? 1 : g.size() <= 6 ? 2 : 3;
            int rows = (g.size() + cols - 1) / cols;
            double boxW = cols * cw + (cols - 1) * GAP, boxH = rows * COUNTER_H + (rows - 1) * GAP;
            List<Candidate> list = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                double angle = i * Math.PI / 12, cos = Math.cos(angle), sin = Math.sin(angle);
                double clear = Math.abs(cos) * boxW / 2 + Math.abs(sin) * boxH / 2 + 11;
                for (double extra : new double[]{0, 9, 20, 36, 58, 90}) {
                    double cx = g.x() + cos * (clear + extra), cy = g.y() + sin * (clear + extra);
                    Rectangle2D.Double r = new Rectangle2D.Double(cx - boxW / 2, cy - boxH / 2, boxW, boxH);
                    double cost = score(r, obstacles, roadPoints, 20)
                            + extra * (g.onRoad() ? 130 : 55) + (1 - cos) * 90 - sin * 20;
                    double sea = coastX(cy, coast) + 8 - (cx - boxW / 2);
                    if (sea > 0) cost += 2500 + sea * 45;   // troops do not stand in the Gulf
                    list.add(new Candidate(r, cost));
                }
            }
            candidates.add(list);
        }
        int n = ordered.size();
        java.util.function.BiFunction<Integer, Candidate[], Candidate> bestFor = (i, placed) -> {
            Candidate best = null; double bestCost = 1e18;
            for (Candidate c : candidates.get(i)) {
                double cost = c.cost();
                for (int j = 0; j < n; j++)
                    if (j != i && placed[j] != null) cost += overlap(c.rect(), placed[j].rect()) * 14;
                if (cost < bestCost) { bestCost = cost; best = c; }
            }
            return best;
        };
        Candidate[] bestAll = null; double bestTotal = 1e18;
        for (int attempt = 0; attempt < 28; attempt++) {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < n; i++) order.add(i);
            if (attempt == 1) order.sort(Comparator.comparing(i -> !ordered.get(i).onRoad()));
            else if (attempt == 2) java.util.Collections.reverse(order);
            else if (attempt > 2) java.util.Collections.shuffle(order, new java.util.Random(1808 + attempt));
            Candidate[] placed = new Candidate[n];
            for (int i : order) placed[i] = bestFor.apply(i, placed);
            for (int pass = 0; pass < 5; pass++) {
                boolean changed = false;
                for (int i : order) {
                    Candidate c = bestFor.apply(i, placed);
                    if (c != placed[i]) { placed[i] = c; changed = true; }
                }
                if (!changed) break;
            }
            double total = 0;
            for (int i = 0; i < n; i++) {
                total += placed[i].cost();
                for (int j = i + 1; j < n; j++)
                    total += overlap(placed[i].rect(), placed[j].rect()) * 14;
            }
            if (total < bestTotal) { bestTotal = total; bestAll = placed; }
        }
        for (int gi = 0; gi < n; gi++) {
            Group g = ordered.get(gi);
            Rectangle2D.Double best = bestAll[gi].rect();
            double cw = g.isReport() ? REPORT_W : COUNTER_W;
            int cols = g.size() <= 2 ? 1 : g.size() <= 6 ? 2 : 3;
            l.leaders.add(new Leader(g.x(), g.y(), best.getCenterX(), best.getCenterY(), g.isReport(),
                    g.isReport() ? g.reports().get(0).side() : g.columns().get(0).side()));
            obstacles.add(new Obstacle(best, 12));
            for (int i = 0; i < g.size(); i++) {
                Rectangle2D.Double r = new Rectangle2D.Double(
                        best.x + (i % cols) * (cw + GAP), best.y + (i / cols) * (COUNTER_H + GAP),
                        cw, COUNTER_H);
                if (g.isReport()) l.reports.put(g.reports().get(i).columnId(), r);
                else l.columns.put(g.columns().get(i).id(), r);
            }
        }
    }

    private void placeLabels(Layout l, List<Obstacle> obstacles, List<Point2D.Double> roadPoints) {
        for (NodeDef n : view.network().nodes().values()) {
            Font f = "town".equals(n.kind()) ? TOWN_FONT : NODE_FONT;
            double w = textWidth(f, n.name()) + 6, h = 21;
            double[][] candidates = {
                {13, -h / 2, 0}, {10, 7, 60}, {10, -h - 7, 80}, {-w / 2, 12, 140},
                {-w / 2, -h - 12, 170}, {-w - 13, -h / 2, 210}, {-w - 10, 7, 250},
                {-w - 10, -h - 7, 270}, {28, -h / 2, 320}, {-w - 28, -h / 2, 380},
                {-w / 2, 30, 400}, {-w / 2, -h - 30, 420}};
            Rectangle2D.Double best = null; double bestScore = 1e18;
            for (double[] c : candidates) {
                Rectangle2D.Double r = new Rectangle2D.Double(n.x() + c[0], n.y() + c[1], w, h);
                double s = score(r, obstacles, roadPoints, 230) + c[2];
                if (s < bestScore) { bestScore = s; best = r; }
            }
            l.labels.put(n.id(), best);
            obstacles.add(new Obstacle(best, 6));
        }
    }

    private void placeDays(Layout l, List<Obstacle> obstacles, List<Point2D.Double> roadPoints) {
        Network net = view.network();
        for (EdgeDef e : net.edges()) {
            NodeDef a = net.node(e.a()), b = net.node(e.b());
            String text = days(e.days()) + "d";
            double w = textWidth(DAYS_FONT, text) + 8, h = 16;
            double dx = b.x() - a.x(), dy = b.y() - a.y(), len = Math.hypot(dx, dy);
            Rectangle2D.Double best = null; double bestScore = 1e18;
            double[] ts = {0.5, 0.37, 0.63, 0.25, 0.75};
            for (int i = 0; i < ts.length; i++) for (double side : new double[]{1, -1}) {
                double cx = a.x() + dx * ts[i] - dy / len * 13 * side;
                double cy = a.y() + dy * ts[i] + dx / len * 13 * side;
                Rectangle2D.Double r = new Rectangle2D.Double(cx - w / 2, cy - h / 2, w, h);
                double s = score(r, obstacles, roadPoints, 55) + i * 90;
                if (s < bestScore) { bestScore = s; best = r; }
            }
            l.days.add(new DaysLabel(text, best));
            obstacles.add(new Obstacle(best, 3));
        }
    }

    static double textWidth(Font f, String s) { return f.getStringBounds(s, FRC).getWidth(); }

    /** Road route of a column to a node, for drawing only (the engine moves it). */
    List<Point2D.Double> routePoints(Views.ColumnView c, String destination) {
        List<Point2D.Double> pts = new ArrayList<>();
        if (destination == null) return pts;
        Network net = view.network();
        pts.add(new Point2D.Double(c.x(), c.y()));
        String start = c.nodeId();
        if (c.onEdge()) {
            double back = c.edgeProgressHalfDays() / 2 + net.distanceDays(c.nodeId(), destination);
            double on = (c.edgeLengthHalfDays() - c.edgeProgressHalfDays()) / 2
                    + net.distanceDays(c.edgeToId(), destination);
            start = back <= on ? c.nodeId() : c.edgeToId();
            NodeDef n = net.node(start);
            pts.add(new Point2D.Double(n.x(), n.y()));
        }
        for (String id : net.path(start, destination)) {
            NodeDef n = net.node(id);
            pts.add(new Point2D.Double(n.x(), n.y()));
        }
        return pts.size() < 2 ? List.of() : pts;
    }

    // ---------------------------------------------------------------- painting

    void paint(Graphics2D g, int w, int h, double zoom, double panX, double panY) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(LAND);
        g.fillRect(0, 0, w, h);
        if (view == null) return;
        Graphics2D m = (Graphics2D) g.create();
        m.transform(transform(w, h, zoom, panX, panY));
        Layout l = layout();
        paintSea(m);
        paintRoads(m);
        paintRoutes(m);
        for (DaysLabel d : l.days) {
            m.setColor(new Color(246, 240, 220, 215));
            m.fill(new RoundRectangle2D.Double(d.rect().x, d.rect().y, d.rect().width, d.rect().height, 8, 8));
            m.setColor(new Color(0x5C4A2E));
            m.setFont(DAYS_FONT);
            m.drawString(d.text(), (float) (d.rect().x + 4), (float) (d.rect().y + 12.5));
        }
        for (Leader leader : l.leaders) {
            m.setColor(leader.report() ? new Color(70, 60, 40, 150) : new Color(60, 48, 28, 200));
            m.setStroke(new BasicStroke(1.4f));
            m.drawLine((int) Math.round(leader.x1()), (int) Math.round(leader.y1()),
                       (int) Math.round(leader.x2()), (int) Math.round(leader.y2()));
            // The column itself, on its road; at a node the node is drawn over this.
            m.setColor(sideColor(leader.side()));
            m.fill(new Ellipse2D.Double(leader.x1() - 4.5, leader.y1() - 4.5, 9, 9));
            m.setColor(CREAM);
            m.setStroke(new BasicStroke(1.4f));
            m.draw(new Ellipse2D.Double(leader.x1() - 4.5, leader.y1() - 4.5, 9, 9));
        }
        paintLabels(m, l);
        paintNodes(m);
        for (PlacedMagazine p : l.magazines) paintMagazine(m, p.rect(), p.magazine().side());
        for (Views.EnemyReport r : view.enemyReports()) {
            Rectangle2D.Double rect = l.reports.get(r.columnId());
            if (rect != null) paintReport(m, r, rect, r.columnId().equals(selectedReport));
        }
        for (Views.ColumnView c : view.columns()) {
            Rectangle2D.Double rect = l.columns.get(c.id());
            if (rect != null) paintCounter(m, c, rect, c.id().equals(selectedColumn));
        }
        m.dispose();
    }

    private void paintSea(Graphics2D m) {
        List<Point2D.Double> coast = coast();
        if (coast.size() < 2) return;
        Rectangle2D.Double b = dataBounds();
        Path2D.Double sea = new Path2D.Double();
        sea.moveTo(coast.get(0).x + 230, b.y - 320);
        sea.lineTo(coast.get(0).x, coast.get(0).y);
        for (int i = 1; i < coast.size() - 1; i++) {
            Point2D.Double p = coast.get(i), q = coast.get(i + 1);
            sea.quadTo(p.x, p.y, (p.x + q.x) / 2, (p.y + q.y) / 2);
        }
        Point2D.Double last = coast.get(coast.size() - 1);
        sea.lineTo(last.x, last.y);
        sea.lineTo(last.x - 60, b.y + b.height + 320);
        sea.lineTo(b.x - 500, b.y + b.height + 320);
        sea.lineTo(b.x - 500, b.y - 320);
        sea.closePath();
        m.setColor(SEA);
        m.fill(sea);
        m.setColor(SEA_EDGE);
        m.setStroke(new BasicStroke(1.6f));
        m.draw(sea);
        m.setColor(new Color(0x4E7086));
        m.setFont(new Font(Font.SERIF, Font.ITALIC, 1).deriveFont(19f));
        String label = "G u l f   o f   B o t h n i a";
        Graphics2D t = (Graphics2D) m.create();
        t.translate(b.x + b.width * 0.07, b.y + b.height * 0.16);
        t.rotate(Math.toRadians(58));
        t.drawString(label, 0, 0);
        t.dispose();
    }

    private void paintRoads(Graphics2D m) {
        Network net = view.network();
        for (EdgeDef e : net.edges()) if (e.bridge()) {          // the river, under the road
            NodeDef a = net.node(e.a()), b = net.node(e.b());
            double dx = b.x() - a.x(), dy = b.y() - a.y(), len = Math.hypot(dx, dy);
            double cx = (a.x() + b.x()) / 2, cy = (a.y() + b.y()) / 2;
            m.setColor(new Color(0x6E96AC));
            m.setStroke(new BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            m.drawLine((int) (cx + dy / len * 17), (int) (cy - dx / len * 17),
                       (int) (cx - dy / len * 17), (int) (cy + dx / len * 17));
        }
        for (EdgeDef e : net.edges()) {
            NodeDef a = net.node(e.a()), b = net.node(e.b());
            if (e.poor()) {
                m.setColor(ROAD_POOR);
                m.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        0, new float[]{7, 6}, 0));
            } else {
                m.setColor(new Color(0x6E573C));
                m.setStroke(new BasicStroke(5.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                m.drawLine((int) a.x(), (int) a.y(), (int) b.x(), (int) b.y());
                m.setColor(new Color(0xB89468));
                m.setStroke(new BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            }
            m.drawLine((int) a.x(), (int) a.y(), (int) b.x(), (int) b.y());
            if (e.bridge()) {                                    // bridge rails
                double dx = b.x() - a.x(), dy = b.y() - a.y(), len = Math.hypot(dx, dy);
                double cx = (a.x() + b.x()) / 2, cy = (a.y() + b.y()) / 2;
                m.setColor(INK);
                m.setStroke(new BasicStroke(1.8f));
                for (double side : new double[]{-5.5, 5.5})
                    m.drawLine((int) (cx - dx / len * 10 - dy / len * side),
                               (int) (cy - dy / len * 10 + dx / len * side),
                               (int) (cx + dx / len * 10 - dy / len * side),
                               (int) (cy + dy / len * 10 + dx / len * side));
            }
        }
    }

    private void paintRoutes(Graphics2D m) {
        Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
        if (c == null) return;
        if (previewRoute && hoverNode != null && !hoverNode.equals(c.destinationNodeId()))
            strokeRoute(m, routePoints(c, hoverNode), new Color(0x2B5C9E), true);
        if (c.destinationNodeId() != null) {
            strokeRoute(m, routePoints(c, c.destinationNodeId()), ROUTE, false);
            NodeDef n = view.network().node(c.destinationNodeId());
            m.setColor(ROUTE);
            m.setStroke(new BasicStroke(2.6f));
            m.draw(new Ellipse2D.Double(n.x() - 15, n.y() - 15, 30, 30));
        }
    }

    private void strokeRoute(Graphics2D m, List<Point2D.Double> pts, Color color, boolean dashed) {
        if (pts.size() < 2) return;
        Path2D.Double p = new Path2D.Double();
        p.moveTo(pts.get(0).x, pts.get(0).y);
        for (int i = 1; i < pts.size(); i++) p.lineTo(pts.get(i).x, pts.get(i).y);
        m.setColor(new Color(255, 252, 240, 200));
        m.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        m.draw(p);
        m.setColor(color);
        m.setStroke(dashed
                ? new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{9, 7}, 0)
                : new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        m.draw(p);
    }

    private void paintLabels(Graphics2D m, Layout l) {
        for (NodeDef n : view.network().nodes().values()) {
            Rectangle2D.Double r = l.labels.get(n.id());
            m.setColor(new Color(240, 233, 210, 175));
            m.fill(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 7, 7));
            m.setColor(INK);
            m.setFont("town".equals(n.kind()) ? TOWN_FONT : NODE_FONT);
            m.drawString(n.name(), (float) (r.x + 3), (float) (r.y + 16));
        }
    }

    private void paintNodes(Graphics2D m) {
        for (NodeDef n : view.network().nodes().values()) {
            if (n.id().equals(hoverNode) || n.id().equals(selectedNode)) {
                m.setColor(n.id().equals(selectedNode) ? ROUTE : new Color(0x6B5A38));
                m.setStroke(new BasicStroke(2.4f));
                m.draw(new Ellipse2D.Double(n.x() - 14, n.y() - 14, 28, 28));
            }
            if (n.port()) {
                m.setColor(new Color(0x3D6E8C));
                m.setStroke(new BasicStroke(2.6f));
                m.draw(new Ellipse2D.Double(n.x() - 10.5, n.y() - 10.5, 21, 21));
            }
            Shape shape = switch (n.kind() == null ? "" : n.kind()) {
                case "junction" -> {
                    Path2D.Double d = new Path2D.Double();
                    d.moveTo(n.x(), n.y() - 7); d.lineTo(n.x() + 7, n.y());
                    d.lineTo(n.x(), n.y() + 7); d.lineTo(n.x() - 7, n.y()); d.closePath();
                    yield d;
                }
                case "fort" -> new Rectangle2D.Double(n.x() - 7, n.y() - 7, 14, 14);
                case "town" -> new Ellipse2D.Double(n.x() - 7.5, n.y() - 7.5, 15, 15);
                default -> new Ellipse2D.Double(n.x() - 5.5, n.y() - 5.5, 11, 11);
            };
            m.setColor(CREAM);
            m.fill(shape);
            m.setColor(INK);
            m.setStroke(new BasicStroke(1.7f));
            m.draw(shape);
            if ("town".equals(n.kind())) {
                m.setColor(INK);
                m.fill(new Ellipse2D.Double(n.x() - 2.4, n.y() - 2.4, 4.8, 4.8));
            }
        }
    }

    static void paintMagazine(Graphics2D m, Rectangle2D.Double r, Side side) {
        m.setColor(sideColor(side));
        m.fill(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 4, 4));
        m.setColor(CREAM);
        m.setStroke(new BasicStroke(1.4f));
        m.draw(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 4, 4));
        m.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont((float) (r.height * 0.68)));
        double w = textWidth(m.getFont(), "M");
        m.drawString("M", (float) (r.getCenterX() - w / 2), (float) (r.y + r.height * 0.78));
    }

    private void paintCounter(Graphics2D m, Views.ColumnView c, Rectangle2D.Double r, boolean selected) {
        if (c.detachment()) r = new Rectangle2D.Double(r.x + 7, r.y + 2, r.width - 14, r.height - 4);
        RoundRectangle2D.Double box = new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, 7, 7);
        m.setColor(new Color(40, 32, 18, 80));
        m.fill(new RoundRectangle2D.Double(r.x + 1.6, r.y + 2.2, r.width, r.height, 7, 7));
        m.setColor(sideColor(c.side()));
        m.fill(box);
        Shape oldClip = m.getClip();
        m.clip(box);
        m.setColor(trimColor(c.side()));
        m.fill(new Rectangle2D.Double(r.x, r.y, 5, r.height));
        m.setClip(oldClip);
        if (selected) {
            m.setColor(new Color(0xFFD23F));
            m.setStroke(new BasicStroke(4f));
            m.draw(new RoundRectangle2D.Double(r.x - 2, r.y - 2, r.width + 4, r.height + 4, 9, 9));
        }
        m.setColor(new Color(0x1E1A10));
        m.setStroke(new BasicStroke(1.2f));
        m.draw(box);
        m.setColor(Color.WHITE);
        m.setFont(fit(NAME_FONT, shortName(c), r.width - 14));
        m.drawString(shortName(c), (float) (r.x + 9), (float) (r.y + 16.5));
        m.setFont(SMALL_FONT);
        m.setColor(new Color(0xEDE6D2));
        String strength = men(c.men()) + (c.guns() > 0 ? "  " + c.guns() + "g" : "");
        m.drawString(strength, (float) (r.x + 9), (float) (r.y + 32.5));
        String food = days(Math.round(c.foodDays() * 10) / 10.0) + "d";
        double pw = textWidth(PILL_FONT, food) + 9;
        m.setColor(c.foodDays() < 1.5 ? new Color(0xD64533)
                : c.foodDays() < 3 ? new Color(0xE8B84B) : CREAM);
        m.fill(new RoundRectangle2D.Double(r.x + r.width - pw - 4, r.y + 19.5, pw, 15, 7, 7));
        m.setColor(c.foodDays() < 1.5 ? Color.WHITE : INK);
        m.setFont(PILL_FONT);
        m.drawString(food, (float) (r.x + r.width - pw + 0.5), (float) (r.y + 31));
        m.setColor(CREAM);                                       // preparation pips
        for (int i = 0; i < Math.round(c.preparation()); i++)
            m.fill(new Rectangle2D.Double(r.x + r.width - 10 - i * 7, r.y + 4, 5, 5));
        if (c.detachment()) {                                   // mission mark
            m.setColor(CREAM);
            m.fill(new Ellipse2D.Double(r.x + r.width - 8, r.y - 6, 15, 15));
            m.setColor(INK); m.setFont(PILL_FONT);
            m.drawString(c.mission().name().substring(0, 1), (float) (r.x + r.width - 4.5), (float) (r.y + 5.5));
        }
        if (c.hungerFraction() > 0.03) {
            m.setColor(new Color(0xD64533));
            m.fill(new Ellipse2D.Double(r.x + r.width - 9, r.y - 5, 14, 14));
            m.setColor(Color.WHITE);
            m.setFont(PILL_FONT);
            m.drawString("!", (float) (r.x + r.width - 3.6), (float) (r.y + 6));
        }
    }

    private void paintReport(Graphics2D m, Views.EnemyReport r, Rectangle2D.Double rect, boolean selected) {
        RoundRectangle2D.Double box = new RoundRectangle2D.Double(rect.x, rect.y, rect.width, rect.height, 7, 7);
        Color base = sideColor(r.side());
        int alpha = (int) (235 - Math.min(1, r.uncertainty()) * 70);
        m.setColor(new Color((base.getRed() + 2 * 246) / 3, (base.getGreen() + 2 * 240) / 3,
                (base.getBlue() + 2 * 220) / 3, alpha));
        m.fill(box);
        if (selected) {
            m.setColor(new Color(0xFFD23F));
            m.setStroke(new BasicStroke(4f));
            m.draw(new RoundRectangle2D.Double(rect.x - 2, rect.y - 2, rect.width + 4, rect.height + 4, 9, 9));
        }
        m.setColor(base);
        m.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                0, new float[]{5, 4}, 0));
        m.draw(box);
        m.setColor(INK);
        m.setFont(NAME_FONT);
        m.drawString("? ~" + men(r.estimatedMen()), (float) (rect.x + 8), (float) (rect.y + 16.5));
        m.setFont(SMALL_FONT);
        m.drawString(ageText(r.ageHalfDays()), (float) (rect.x + 8), (float) (rect.y + 32.5));
    }

    static String ageText(int ageHalfDays) {
        if (ageHalfDays <= 0) return "just seen";
        if (ageHalfDays == 1) return "half a day old";
        double d = ageHalfDays / 2.0;
        return days(d) + (d == 1 ? " day old" : " days old");
    }

    private static Font fit(Font f, String text, double maxWidth) {
        double w = textWidth(f, text);
        return w <= maxWidth ? f : f.deriveFont((float) (f.getSize2D() * maxWidth / w));
    }

    // ------------------------------------------------- hooks for the smoke test
    Rectangle2D.Double columnRect(String id) { return layout().columns.get(id); }
    Rectangle2D.Double reportRect(String id) { return layout().reports.get(id); }
    Rectangle2D.Double labelRect(String nodeId) { return layout().labels.get(nodeId); }

    // ------------------------------------------------------------------ legend

    private record LegendItem(String icon, String label) {}
    private static final List<LegendItem> LEGEND = List.of(
            new LegendItem("swedish", "Swedish"), new LegendItem("russian", "Russian"),
            new LegendItem("report", "enemy report"), new LegendItem("main", "main road"),
            new LegendItem("poor", "poor road"), new LegendItem("bridge", "bridge / ferry"),
            new LegendItem("magazine", "magazine"), new LegendItem("port", "port"),
            new LegendItem("food", "food days carried"), new LegendItem("days", "road days"),
            new LegendItem("detachment", "detachment (V/R/S/G)"));

    /** Legend in screen coordinates, wrapped to the given width. Returns its height. */
    static double paintLegend(Graphics2D g, double x, double y, double width, float fontSize) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 1).deriveFont(fontSize);
        double iconW = fontSize * 2.5, rowH = fontSize * 1.75, cx = x, cy = y;
        g.setFont(font);
        for (LegendItem item : LEGEND) {
            double w = iconW + 6 + textWidth(font, item.label()) + fontSize * 1.2;
            if (cx + w > x + width && cx > x) { cx = x; cy += rowH; }
            paintLegendIcon(g, item.icon(), cx, cy, iconW, fontSize);
            g.setColor(INK);
            g.setFont(font);
            g.drawString(item.label(), (float) (cx + iconW + 6), (float) (cy + fontSize * 1.12));
            cx += w;
        }
        return cy + rowH - y;
    }

    private static void paintLegendIcon(Graphics2D g, String icon, double x, double y,
                                        double w, float fontSize) {
        double h = fontSize * 1.25, midY = y + h / 2 + fontSize * 0.12;
        switch (icon) {
            case "swedish", "russian" -> {
                Side s = icon.equals("swedish") ? Side.SWEDISH : Side.RUSSIAN;
                RoundRectangle2D.Double box = new RoundRectangle2D.Double(x, y + 2, w, h, 5, 5);
                g.setColor(sideColor(s)); g.fill(box);
                Shape old = g.getClip(); g.clip(box);
                g.setColor(trimColor(s)); g.fill(new Rectangle2D.Double(x, y + 2, 4, h));
                g.setClip(old);
                g.setColor(INK); g.setStroke(new BasicStroke(1f)); g.draw(box);
            }
            case "report" -> {
                RoundRectangle2D.Double box = new RoundRectangle2D.Double(x, y + 2, w, h, 5, 5);
                g.setColor(new Color(0xD8E2D2)); g.fill(box);
                g.setColor(RUSSIAN);
                g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        0, new float[]{4, 3}, 0));
                g.draw(box);
                g.setColor(INK);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(fontSize));
                g.drawString("?", (float) (x + w / 2 - fontSize * 0.18), (float) (y + fontSize * 1.12));
            }
            case "detachment" -> {
                RoundRectangle2D.Double box = new RoundRectangle2D.Double(x + w * 0.12, y + 4, w * 0.76, h - 4, 5, 5);
                g.setColor(SWEDISH); g.fill(box);
                g.setColor(INK); g.setStroke(new BasicStroke(1f)); g.draw(box);
                g.setColor(CREAM);
                g.fill(new Ellipse2D.Double(x + w * 0.78, y, fontSize * 0.72, fontSize * 0.72));
                g.setColor(INK);
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(fontSize * 0.62f));
                g.drawString("V", (float) (x + w * 0.78 + fontSize * 0.16), (float) (y + fontSize * 0.56));
            }
            case "main" -> {
                g.setColor(new Color(0x6E573C));
                g.setStroke(new BasicStroke(fontSize * 0.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) x, (int) midY, (int) (x + w), (int) midY);
                g.setColor(new Color(0xB89468));
                g.setStroke(new BasicStroke(fontSize * 0.18f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) x, (int) midY, (int) (x + w), (int) midY);
            }
            case "poor" -> {
                g.setColor(ROAD_POOR);
                g.setStroke(new BasicStroke(fontSize * 0.15f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                        0, new float[]{6, 5}, 0));
                g.drawLine((int) x, (int) midY, (int) (x + w), (int) midY);
            }
            case "bridge" -> {
                g.setColor(new Color(0x6E96AC));
                g.setStroke(new BasicStroke(fontSize * 0.35f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) (x + w / 2), (int) y, (int) (x + w / 2), (int) (y + h + 4));
                g.setColor(new Color(0xB89468));
                g.setStroke(new BasicStroke(fontSize * 0.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine((int) x, (int) midY, (int) (x + w), (int) midY);
                g.setColor(INK); g.setStroke(new BasicStroke(1.6f));
                for (double side : new double[]{-fontSize * 0.28, fontSize * 0.28})
                    g.drawLine((int) (x + w * 0.28), (int) (midY + side),
                               (int) (x + w * 0.72), (int) (midY + side));
            }
            case "magazine" -> paintMagazine(g,
                    new Rectangle2D.Double(x + w / 2 - h / 2, y + 2, h, h), Side.RUSSIAN);
            case "port" -> {
                g.setColor(new Color(0x3D6E8C)); g.setStroke(new BasicStroke(2.2f));
                g.draw(new Ellipse2D.Double(x + w / 2 - h / 2, y + 2, h, h));
                g.setColor(CREAM);
                g.fill(new Ellipse2D.Double(x + w / 2 - h * 0.3, y + 2 + h * 0.2, h * 0.6, h * 0.6));
                g.setColor(INK); g.setStroke(new BasicStroke(1.4f));
                g.draw(new Ellipse2D.Double(x + w / 2 - h * 0.3, y + 2 + h * 0.2, h * 0.6, h * 0.6));
            }
            case "food", "days" -> {
                String text = icon.equals("food") ? "3.5d" : "2d";
                Font f = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(fontSize * 0.85f);
                double pw = textWidth(f, text) + 10;
                g.setColor(icon.equals("food") ? CREAM : new Color(246, 240, 220));
                g.fill(new RoundRectangle2D.Double(x + w / 2 - pw / 2, y + 2, pw, h, 8, 8));
                g.setColor(new Color(0xB8A888)); g.setStroke(new BasicStroke(1f));
                g.draw(new RoundRectangle2D.Double(x + w / 2 - pw / 2, y + 2, pw, h, 8, 8));
                g.setColor(INK); g.setFont(f);
                g.drawString(text, (float) (x + w / 2 - textWidth(f, text) / 2),
                        (float) (y + fontSize * 1.08));
            }
            default -> { }
        }
    }
}
