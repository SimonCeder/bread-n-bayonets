package com.breadandbayonets.ui;

import com.breadandbayonets.core.Game;
import com.breadandbayonets.core.Side;
import com.breadandbayonets.core.Views;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

/**
 * Headless picture of the map, for looking at the game without a window (and for
 * checking that the counters and names are actually readable).
 *
 * <pre>
 *   ./run.sh preview [--seed 1808] [--out preview.png] [--days N]
 *                    [--view omniscient|swedish|russian] [--data data]
 * --days first plays that many days AI against AI, each side from its own
 * view, so the picture is a legally reachable position, never a staged one.
 * </pre>
 * The default is the omniscient start position, both armies on the map. The same
 * {@link MapRenderer} draws the window, so what is checked here is what is played.
 */
public final class Preview {
    private Preview() {}

    static final int WIDTH = 1700, HEADER = 132, FOOTER = 118;

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        long seed = 1808;
        Path out = Path.of("preview.png"), data = Path.of("data");
        String viewName = "omniscient"; int days = 0;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "--out" -> out = Path.of(args[++i]);
                case "--data" -> data = Path.of(args[++i]);
                case "--view" -> viewName = args[++i];
                case "--days" -> days = Integer.parseInt(args[++i]);
                default -> {
                    if (args[i].endsWith(".png")) out = Path.of(args[i]);
                    else seed = Long.parseLong(args[i]);
                }
            }
        }
        Game game = Game.load(data, seed);
        boolean needOrders = true;
        for (int i = 0; i < days * 2 && !game.finished(); i++) {
            if (needOrders) {
                for (Side side : Side.values())
                    game.submitOrders(side, Opponent.ai().ordersFor(game.viewFor(side)));
                needOrders = false;
            }
            Views.TurnResult r = game.executeHalfDay();
            if (r.stoppedForContact() || game.halfDaysRemainingInTurn() == 4) needOrders = true;
        }
        Views.SideView view = viewName.equalsIgnoreCase("omniscient")
                ? game.omniscientView() : game.viewFor(Side.parse(viewName));
        BufferedImage image = render(view, viewName.equalsIgnoreCase("omniscient")
                ? "omniscient view, both armies shown"
                : GamePanel.sideName(Side.parse(viewName)) + " view, the enemy as reports");
        ImageIO.write(image, "png", out.toFile());
        System.out.println("wrote " + out.toAbsolutePath() + " (" + image.getWidth() + "x"
                + image.getHeight() + ", " + viewName + ", seed " + seed + ", "
                + view.columns().size() + " columns, " + view.enemyReports().size() + " reports)");
    }

    static BufferedImage render(Views.SideView view, String subtitle) {
        MapRenderer renderer = new MapRenderer();
        renderer.setView(view);
        var bounds = renderer.dataBounds();
        int mapHeight = (int) Math.round(WIDTH * bounds.height / bounds.width);
        BufferedImage image = new BufferedImage(WIDTH, HEADER + mapHeight + FOOTER,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0xF2EBD8));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        g.setColor(MapRenderer.INK);
        g.setFont(new Font(Font.SERIF, Font.BOLD, 47));
        g.drawString("Bread and Bayonets: Ostrobothnia 1808", 36, 58);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 25));
        g.setColor(new Color(0x5C5340));
        g.drawString((view.turn() == 1 && view.halfDayInTurn() == 0 ? "Start position" : "Position")
                + " · turn " + view.turn() + " begins "
                + GamePanel.DATE.format(view.date()) + " · " + subtitle, 38, 102);
        Graphics2D map = (Graphics2D) g.create(0, HEADER, WIDTH, mapHeight);
        renderer.paint(map, WIDTH, mapHeight, 1, 0, 0);
        map.dispose();
        g.setColor(new Color(0xC9BB98));
        g.fillRect(0, HEADER + mapHeight, WIDTH, 2);
        MapRenderer.paintLegend(g, 36, HEADER + mapHeight + 18, WIDTH - 72, 22f);
        g.dispose();
        return image;
    }
}
