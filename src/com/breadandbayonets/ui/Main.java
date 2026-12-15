package com.breadandbayonets.ui;

import com.breadandbayonets.core.Side;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Dimension;
import java.nio.file.Path;

/**
 * Entry point of the Swing shell.
 *
 * <pre>
 *   ./run.sh play [--seed 1808] [--side swedish|russian] [--omniscient] [--data data]
 * </pre>
 * A bare number is taken as the seed. The window is only a frame around
 * {@link GamePanel}; replacing the graphics later means replacing this package,
 * not the engine.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        long seed = 1808;
        Side side = Side.SWEDISH;
        boolean omniscient = false;
        Path data = Path.of("data");
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--seed" -> seed = Long.parseLong(args[++i]);
                case "--side" -> side = Side.parse(args[++i]);
                case "--data" -> data = Path.of(args[++i]);
                case "--omniscient" -> omniscient = true;
                default -> seed = Long.parseLong(args[i]);
            }
        }
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // The default look and feel is fine.
        }
        GamePanel panel = new GamePanel(data, seed, side, omniscient);
        SwingUtilities.invokeLater(() -> {
            JFrame frame = new JFrame("Bread and Bayonets: Ostrobothnia 1808");
            frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            frame.setContentPane(panel);
            frame.setSize(1440, 930);
            frame.setMinimumSize(new Dimension(1080, 700));
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
        });
    }
}
