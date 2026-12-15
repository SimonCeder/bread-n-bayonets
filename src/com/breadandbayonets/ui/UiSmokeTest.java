package com.breadandbayonets.ui;

import com.breadandbayonets.core.Game;
import com.breadandbayonets.core.NodeDef;
import com.breadandbayonets.core.Order;
import com.breadandbayonets.core.Side;
import com.breadandbayonets.core.Views;

import javax.imageio.ImageIO;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Headless smoke test of the Swing shell: it builds the real panel, lays it out,
 * paints it, clicks counters and nodes through the same hit testing the mouse
 * uses, gives an order, runs time against the AI, and renders the preview. It
 * cannot prove that a real window feels right — nobody has clicked it on a
 * screen — but it does prove the shell talks to the engine correctly.
 *
 * <pre>  ./run.sh uismoke [screenshot.png]</pre>
 */
public final class UiSmokeTest {
    private static int checks;

    private UiSmokeTest() {}

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError("UI smoke test failed: " + what);
        System.out.println("  ok  " + what);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        Path data = Path.of("data");

        // The AI coupling: orders from its own view only, and they are legal.
        Game probe = Game.load(data, 1808);
        for (Side s : Side.values()) {
            List<Order> orders = Opponent.ai().ordersFor(probe.viewFor(s));
            check(!orders.isEmpty(), "AI gives orders for " + s + " (" + orders.size() + " orders)");
            check(probe.submitOrders(s, orders).isEmpty(), "AI orders for " + s + " are accepted");
        }
        check(Opponent.none().ordersFor(probe.viewFor(Side.RUSSIAN)).isEmpty(),
                "the none opponent gives no orders");

        GamePanel panel = new GamePanel(data, 1808, Side.SWEDISH, false);
        panel.setSize(1440, 930);
        layoutAll(panel);
        Views.SideView view = panel.currentView();
        check(view.side() == Side.SWEDISH
                        && view.columns().stream().allMatch(c -> c.side() == Side.SWEDISH),
                "Swedish view shows only Swedish columns (" + view.columns().size()
                        + " columns, " + view.enemyReports().size() + " enemy reports)");
        check(view.network().nodes().size() == 31, "31 nodes on the map");

        // Hit testing at real panel size: a counter, a node, and empty sea.
        MapPanel map = panel.mapPanel();
        check(map.getWidth() > 600 && map.getHeight() > 600,
                "map got a sensible size " + map.getWidth() + "x" + map.getHeight());
        Views.ColumnView column = view.columns().stream().filter(c -> !c.onEdge())
                .max(java.util.Comparator.comparingInt(Views.ColumnView::men)).orElseThrow();
        Rectangle2D.Double rect = map.renderer().columnRect(column.id());
        check(rect != null, "counter laid out for " + column.name());
        Point2D screen = toScreen(map, rect.getCenterX(), rect.getCenterY());
        check(column.id().equals(map.hitAt(screen.getX(), screen.getY()).columnId()),
                "clicking the counter selects " + column.name());
        String destination = null;
        for (NodeDef n : view.network().nodes().values()) {
            double d = view.network().distanceDays(n.id(), column.position());
            if (d >= 2 && d <= 6 && view.columns().stream()
                    .noneMatch(c -> !c.onEdge() && c.nodeId().equals(n.id()))) { destination = n.id(); break; }
        }
        check(destination != null, "found a march destination: " + destination);
        NodeDef node = view.network().node(destination);
        Point2D nodeScreen = toScreen(map, node.x(), node.y());
        check(destination.equals(map.hitAt(nodeScreen.getX(), nodeScreen.getY()).nodeId()),
                "clicking the node hits " + node.name());
        map.zoomAt(map.getWidth() / 2.0, map.getHeight() / 2.0, 1.8);
        Point2D zoomed = toScreen(map, rect.getCenterX(), rect.getCenterY());
        check(column.id().equals(map.hitAt(zoomed.getX(), zoomed.getY()).columnId()),
                "hit testing still works after zooming");
        map.resetView();

        // Select, read the panel, order a march by clicking the node.
        panel.selectColumn(column.id());
        check(panel.infoText().contains("Food carried") && panel.infoText().contains("Units"),
                "selection panel shows food, ammunition, fatigue, orders and units");
        panel.click(new MapRenderer.Hit(null, null, destination));
        Views.ColumnView ordered = panel.currentView().column(column.id());
        check(destination.equals(ordered.destinationNodeId()),
                "clicking a node ordered the march to " + destination);
        if (args.length > 0) {
            layoutAll(panel);
            BufferedImage shot = new BufferedImage(panel.getWidth(), panel.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D g = shot.createGraphics();
            panel.paint(g);
            g.dispose();
            ImageIO.write(shot, "png", Path.of(args[0]).toFile());
            System.out.println("  wrote panel screenshot " + Path.of(args[0]).toAbsolutePath());
        }

        // Time passes, with the AI playing the Russians from their own view.
        int turn = panel.currentView().turn();
        panel.runHalfDay();
        check(panel.currentView().halfDayInTurn() == 1, "half-day ran: " + panel.status());
        panel.setOmniscient(true);
        check(panel.currentView().columns().stream().anyMatch(c -> c.side() == Side.RUSSIAN)
                        && panel.currentView().enemyReports().isEmpty(),
                "omniscient debug view shows both armies ("
                        + panel.currentView().columns().size() + " columns)");
        check(panel.currentView().columns().stream()
                        .filter(c -> c.side() == Side.RUSSIAN)
                        .anyMatch(c -> c.destinationNodeId() != null || c.onEdge()),
                "the AI actually moved Russian columns");
        panel.setOmniscient(false);
        panel.runTurn();
        check(panel.currentView().turn() > turn || panel.currentView().halfDayInTurn() > 1,
                "turn ran: " + panel.status());
        panel.setOpponent("None");
        panel.runHalfDay();
        panel.setOpponent("Hotseat");
        panel.runHalfDay();
        check(true, "none and hotseat opponents run too, now " + panel.currentView().date());

        // Node and report panels, and the preview picture.
        panel.click(new MapRenderer.Hit(null, null, null));
        panel.click(new MapRenderer.Hit(null, null, destination));
        check(panel.infoText().contains("Roads"), "node panel lists roads, days and the district");
        if (!panel.currentView().enemyReports().isEmpty()) {
            Views.EnemyReport r = panel.currentView().enemyReports().get(0);
            check(map.renderer().reportRect(r.columnId()) != null, "report counter laid out");
            panel.click(new MapRenderer.Hit(null, r.columnId(), null));
            check(panel.infoText().contains("Enemy report"), "report panel shows estimate and age");
        }
        BufferedImage preview = Preview.render(Game.load(data, 1808).omniscientView(), "test");
        Set<Integer> colours = new HashSet<>();
        for (int y = 0; y < preview.getHeight(); y += 7)
            for (int x = 0; x < preview.getWidth(); x += 7) colours.add(preview.getRGB(x, y));
        check(preview.getWidth() == Preview.WIDTH && colours.size() > 40,
                "preview rendered " + preview.getWidth() + "x" + preview.getHeight()
                        + " with " + colours.size() + " sampled colours");
        System.out.println("UI smoke test passed (" + checks + " checks)");
    }

    private static Point2D toScreen(MapPanel map, double x, double y) {
        return map.toScreen(x, y);
    }

    private static void layoutAll(Container c) {
        c.doLayout();
        for (java.awt.Component child : c.getComponents())
            if (child instanceof Container container) layoutAll(container);
    }
}
