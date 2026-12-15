package com.breadandbayonets.ui;

import com.breadandbayonets.core.EdgeDef;
import com.breadandbayonets.core.Game;
import com.breadandbayonets.core.GameEvent;
import com.breadandbayonets.core.MarchMode;
import com.breadandbayonets.core.Mission;
import com.breadandbayonets.core.NodeDef;
import com.breadandbayonets.core.Order;
import com.breadandbayonets.core.Side;
import com.breadandbayonets.core.SupplyForecast;
import com.breadandbayonets.core.Views;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The whole Swing shell except the window: map, selection panel, order controls
 * and log. It is deliberately a replaceable skin. Everything it knows about the
 * game comes from a {@link Views.SideView}, everything it does to the game is an
 * {@link Order} through {@code Game.submitOrders}, and time passes only through
 * {@code executeHalfDay()} / {@code executeTurn()}. There are no game rules here:
 * distances shown are the network's nominal road days and the bread figures
 * are {@link SupplyForecast}, the same view-only arithmetic the AI reasons
 * with, labelled as an estimate.
 *
 * <p>The human plays the chosen side and sees that side's view (the enemy only as
 * scouting reports). The other side is the AI, nobody, or a second human in
 * hotseat. The omniscient checkbox is a debug view for the human only; an
 * automated opponent is always handed its own side's view (see {@link Opponent}).
 */
final class GamePanel extends JPanel {
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final String[] OPPONENTS = {"AI", "None", "Hotseat"};
    private static final MarchMode[] MODES =
            {MarchMode.NORMAL, MarchMode.LIGHT, MarchMode.FORCED, MarchMode.RETREAT};
    private static final String[] MODE_LABELS = {
            "Normal march", "Light (faster, sheds the train)",
            "Forced (fast, tiring)", "Retreat (fast, fights badly if caught)"};

    private final Path dataDir;
    private Game game;
    private Side humanSide;
    private Views.SideView view;
    private String selectedColumn, selectedNode, selectedReport, hoverNode;
    private MarchMode chosenMode = MarchMode.NORMAL;
    private boolean detachArmed; private int detachMen = 200;
    private Mission detachMission = Mission.VANGUARD;
    private Order.Composition detachComposition = Order.Composition.LIGHT;
    /** Ask the automated opponent again: turn start, or after a battle stopped time. */
    private boolean opponentNeedsOrders = true;

    private final MapPanel map = new MapPanel();
    private final JLabel dateLabel = new JLabel();
    private final JLabel viewLabel = new JLabel();
    private final JLabel statusLabel = new JLabel(" ");
    private final JEditorPane infoPane = new JEditorPane();
    private final JPanel controls = new JPanel();
    private final JTextArea logArea = new JTextArea();
    private final JComboBox<String> sideCombo = new JComboBox<>(new String[]{"Swedish", "Russian"});
    private final JComboBox<String> opponentCombo = new JComboBox<>(OPPONENTS);
    private final JTextField seedField = new JTextField(7);
    private final JCheckBox omniscientBox = new JCheckBox("Omniscient (debug)");
    private final JButton halfDayButton = new JButton("Run half-day");
    private final JButton turnButton = new JButton("Run turn (2 days)  ▶");

    GamePanel(Path dataDir, long seed, Side side, boolean omniscient) throws IOException {
        super(new BorderLayout(6, 6));
        this.dataDir = dataDir;
        this.humanSide = side;
        this.game = Game.load(dataDir, seed);
        seedField.setText(Long.toString(seed));
        sideCombo.setSelectedIndex(side == Side.SWEDISH ? 0 : 1);
        omniscientBox.setSelected(omniscient);
        setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        add(buildTop(), BorderLayout.NORTH);
        add(buildCentre(), BorderLayout.CENTER);
        add(buildEast(), BorderLayout.EAST);
        map.setListener(new MapPanel.Listener() {
            public void clicked(MapRenderer.Hit hit, boolean right) { onClicked(hit, right); }
            public void hovered(String nodeId) { onHovered(nodeId); }
        });
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "deselect");
        getActionMap().put("deselect", new javax.swing.AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) { clearSelection(); refresh(null); }
        });
        refresh("Select a column, then click a node to march it there. Wheel zooms, dragging pans.");
    }

    // ------------------------------------------------------------------ layout

    private JPanel buildTop() {
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        JPanel row1 = new JPanel(new BorderLayout(10, 0));
        JPanel titles = new JPanel();
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        dateLabel.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 21));
        viewLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        viewLabel.setForeground(new Color(0x5C5340));
        titles.add(dateLabel);
        titles.add(viewLabel);
        row1.add(titles, BorderLayout.WEST);
        JPanel run = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        turnButton.setFont(turnButton.getFont().deriveFont(Font.BOLD, 14f));
        halfDayButton.addActionListener(e -> runHalfDay());
        turnButton.addActionListener(e -> runTurn());
        run.add(halfDayButton);
        run.add(turnButton);
        row1.add(run, BorderLayout.EAST);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        row2.add(new JLabel("You play:"));
        sideCombo.addActionListener(e -> {
            humanSide = sideCombo.getSelectedIndex() == 0 ? Side.SWEDISH : Side.RUSSIAN;
            clearSelection();
            opponentNeedsOrders = true;
            refresh("Now playing the " + sideName(humanSide) + " side"
                    + (hotseat() ? " (hotseat: hand over, give orders, then run time)." : "."));
        });
        row2.add(sideCombo);
        row2.add(new JLabel("Opponent:"));
        opponentCombo.addActionListener(e -> {
            opponentNeedsOrders = true;
            refresh(switch ((String) opponentCombo.getSelectedItem()) {
                case "AI" -> "The AI plays the " + sideName(humanSide.opposite())
                        + " side from its own reports only.";
                case "Hotseat" -> "Hotseat: switch \"You play\" to give the other side its orders.";
                default -> "No opponent: the other side gets no new orders.";
            });
        });
        row2.add(opponentCombo);
        row2.add(Box.createHorizontalStrut(10));
        row2.add(new JLabel("Seed:"));
        row2.add(seedField);
        JButton newGame = new JButton("New game");
        newGame.addActionListener(e -> newGame());
        row2.add(newGame);
        row2.add(Box.createHorizontalStrut(10));
        omniscientBox.setToolTipText("Debug: see everything, and order both sides. The AI still sees only its own view.");
        omniscientBox.addActionListener(e -> refresh(omniscientBox.isSelected()
                ? "Omniscient debug view: everything visible, both sides orderable. The AI is not told, "
                        + "but it still orders its own side unless the opponent is None."
                : "Back to the " + sideName(humanSide) + " view: the enemy is reports again."));
        row2.add(omniscientBox);
        JButton reset = new JButton("Reset map");
        reset.addActionListener(e -> map.resetView());
        row2.add(reset);
        JButton help = new JButton("Help");
        help.addActionListener(e -> showHelp());
        row2.add(help);
        top.add(row1);
        top.add(row2);
        return top;
    }

    private JPanel buildCentre() {
        JPanel centre = new JPanel(new BorderLayout(0, 2));
        centre.add(map, BorderLayout.CENTER);
        JPanel legend = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                MapRenderer.paintLegend((Graphics2D) g, 6, 3, getWidth() - 12, 12.5f);
            }
        };
        legend.setPreferredSize(new Dimension(600, 48));
        JPanel south = new JPanel();
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        statusLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        statusLabel.setBorder(BorderFactory.createEmptyBorder(3, 6, 1, 6));
        south.add(statusLabel);
        south.add(legend);
        centre.add(south, BorderLayout.SOUTH);
        return centre;
    }

    private JSplitPane buildEast() {
        // An editor pane, not an HTML label: it wraps to the width it is given,
        // and the order controls stay pinned below it instead of scrolling away.
        infoPane.setContentType("text/html");
        infoPane.setEditable(false);
        infoPane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.FALSE);
        JScrollPane infoScroll = new JScrollPane(infoPane);
        infoScroll.setBorder(BorderFactory.createEmptyBorder());
        infoScroll.getVerticalScrollBar().setUnitIncrement(16);
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        JPanel selection = new JPanel(new BorderLayout());
        selection.setBorder(BorderFactory.createTitledBorder("Selection"));
        selection.add(infoScroll, BorderLayout.CENTER);
        selection.add(controls, BorderLayout.SOUTH);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder("Log"));
        logScroll.getVerticalScrollBar().setUnitIncrement(16);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, selection, logScroll);
        split.setPreferredSize(new Dimension(384, 800));
        split.setResizeWeight(0.58);
        split.setDividerLocation(600);   // the bread balance should be readable without scrolling
        return split;
    }

    // ------------------------------------------------------------------ actions

    private boolean hotseat() { return "Hotseat".equals(opponentCombo.getSelectedItem()); }
    private boolean omniscient() { return omniscientBox.isSelected(); }

    /** The automated opponent, or null in hotseat. The AI is connected in {@link Opponent}. */
    private Opponent automatedOpponent() {
        return switch ((String) opponentCombo.getSelectedItem()) {
            case "AI" -> Opponent.ai();
            case "None" -> Opponent.none();
            default -> null;
        };
    }

    void runHalfDay() { execute(false); }
    void runTurn() { execute(true); }

    private void execute(boolean wholeTurn) {
        if (game.finished()) { refresh("The slice is finished. Start a new game to play again."); return; }
        String problem = null;
        Opponent opponent = automatedOpponent();
        if (opponent != null && opponentNeedsOrders) {
            Side other = humanSide.opposite();
            // Only its own view, ever — also when the human is looking at everything.
            List<String> errors = game.submitOrders(other, opponent.ordersFor(game.viewFor(other)));
            if (!errors.isEmpty()) problem = "Opponent orders rejected: " + String.join("; ", errors);
            opponentNeedsOrders = false;
        }
        Views.TurnResult r = wholeTurn ? game.executeTurn() : game.executeHalfDay();
        if (r.stoppedForContact() || game.halfDaysRemainingInTurn() == 4) opponentNeedsOrders = true;
        List<String> battles = r.events().stream()
                .filter(e -> e.type() == GameEvent.Type.COMBAT && e.visibleTo(humanSide))
                .map(GameEvent::message).toList();
        String status;
        if (r.finished()) status = "The slice is finished (" + DATE.format(game.date()) + ").";
        else if (r.stoppedForContact())
            status = "Stopped after battle — give fresh orders, then run the rest of the turn.";
        else status = "Advanced " + r.halfDaysExecuted()
                + (r.halfDaysExecuted() == 1 ? " half-day." : " half-days.");
        if (!battles.isEmpty()) status += "  " + String.join("  ", battles);
        refresh(problem == null ? status : problem + "  " + status);
    }

    private void newGame() {
        long seed;
        try { seed = Long.parseLong(seedField.getText().trim()); }
        catch (NumberFormatException e) { statusLabel.setText("Seed must be a whole number."); return; }
        try {
            game = Game.load(dataDir, seed);
        } catch (IOException e) {
            statusLabel.setText("Could not load " + dataDir + ": " + e.getMessage());
            return;
        }
        clearSelection();
        opponentNeedsOrders = true;
        refresh("New game, seed " + seed + ". Evening of 28 April 1808; turn 1 is 29–30 April.");
    }

    private void clearSelection() { selectedColumn = selectedNode = selectedReport = null; detachArmed = false; }

    void selectColumn(String id) {
        Views.ColumnView c = view.column(id);
        if (c == null) return;
        clearSelection();
        selectedColumn = id;
        chosenMode = c.marchMode() == null ? MarchMode.NORMAL : c.marchMode();
        refresh(controllable(c)
                ? c.name() + " selected. Click a node to march there, or use Hold / Prepare."
                : c.name() + " (not yours to order).");
    }

    private boolean controllable(Views.ColumnView c) {
        return omniscient() || c.side() == humanSide;
    }

    /** Order the selected column to march to a node in the chosen march mode. */
    void orderMoveTo(String nodeId) {
        Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
        if (c == null || !controllable(c)) return;
        submit(c, Order.move(c.id(), nodeId, chosenMode),
                c.name() + ": march to " + nodeName(nodeId) + " ("
                        + chosenMode.name().toLowerCase(Locale.ENGLISH) + "), "
                        + MapRenderer.days(view.network().distanceDays(nodeId, c.position()))
                        + " road days.");
    }

    private void submit(Views.ColumnView c, Order order, String success) {
        List<String> errors = game.submitOrders(c.side(), List.of(order));
        refresh(errors.isEmpty() ? success : "Order rejected: " + String.join("; ", errors));
    }

    private void onClicked(MapRenderer.Hit hit, boolean right) {
        if (right) { clearSelection(); refresh(null); return; }
        if (hit.columnId() != null) { selectColumn(hit.columnId()); return; }
        if (hit.reportColumnId() != null) {
            clearSelection();
            selectedReport = hit.reportColumnId();
            refresh("A scouting report, not a certainty: strength is estimated and the column may have moved.");
            return;
        }
        if (hit.nodeId() != null) {
            Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
            boolean ownNode = c != null && !c.onEdge() && c.nodeId().equals(hit.nodeId());
            if (detachArmed && c != null && controllable(c) && !view.finished()) {
                detachArmed = false;
                submit(c, Order.detach(c.id(), new Order.DetachSpec(detachMen, detachComposition,
                        detachMission, hit.nodeId(), MarchMode.LIGHT)),
                        c.name() + " detaches " + detachMen + " men ("
                                + detachMission.name().toLowerCase(Locale.ENGLISH) + ") toward "
                                + nodeName(hit.nodeId()) + ".");
                view.columns().stream().filter(x -> c.id().equals(x.parentColumnId()))
                        .findFirst().ifPresent(x -> selectColumn(x.id()));
                return;
            }
            if (c != null && controllable(c) && !view.finished() && !ownNode) {
                orderMoveTo(hit.nodeId());
                return;
            }
            clearSelection();
            selectedNode = hit.nodeId();
            refresh(null);
            return;
        }
        clearSelection();
        refresh(null);
    }

    private void onHovered(String nodeId) {
        hoverNode = nodeId;
        Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
        map.setHoverNode(nodeId, c != null && controllable(c));
        if (nodeId == null) return;
        NodeDef n = view.network().node(nodeId);
        if (c != null && controllable(c) && !( !c.onEdge() && c.nodeId().equals(nodeId))) {
            double roadDays = view.network().distanceDays(nodeId, c.position());
            Views.SideView fv = forecastView(c);
            Views.ColumnView fc = fv.column(c.id());
            SupplyForecast.Balance b = fc == null ? null
                    : SupplyForecast.balance(fv, fc, nodeId, false);
            String there = b == null ? ""
                    : !b.known() ? " There: district stocks unknown (" + MapRenderer.men((int) b.paperBakePerDay())
                            + "/day on paper), " + MapRenderer.men(b.menSharingDistrict()) + " of your men would share it."
                    : " There, halted: effective baking " + MapRenderer.men((int) b.districtBudgetPerDay())
                            + "/day shared by " + MapRenderer.men(b.menSharingDistrict()) + " of your men, balance "
                            + signed(b.netPerDay()) + "/day (" + b.limitingFactor() + ").";
            statusLabel.setText("March " + MapRenderer.shortName(c) + " to " + n.name() + ": "
                    + MapRenderer.days(roadDays) + " road days (nominal; mud, fatigue, bridges and "
                    + "march mode change it), food carried " + oneDecimal(c.foodDays()) + " days." + there);
        } else {
            Views.NodeView known = view.knownNodes().get(nodeId);
            statusLabel.setText(n.name() + " — " + n.kind() + (n.port() ? ", port" : "")
                    + (known == null
                       ? ", bakes " + MapRenderer.men((int) n.bakePerDay()) + " rations a day on paper; stocks unknown."
                       : ", effective baking " + MapRenderer.men((int) (n.bakePerDay()
                               * (0.5 + 0.5 * known.will() / 100.0))) + " a day ("
                               + MapRenderer.men((int) n.bakePerDay()) + " on paper), "
                               + MapRenderer.men((int) known.capacity()) + " ration-days left."));
        }
    }

    private void showHelp() {
        JOptionPane.showMessageDialog(this, """
                Bread and Bayonets: Ostrobothnia 1808

                Two-day order turns in half-day steps, from the evening of 28 April 1808.
                Click a column to select it, then click a node to march it there; pick the
                march mode in the selection panel, or use Hold (rest) and Prepare (dig in,
                at a node only). Orders persist until replaced or the destination is reached.
                Run turn stops after a half-day in which columns fought, so you can react.

                The enemy is hidden: dashed counters are scouting reports with an estimated
                strength and an age. "Omniscient (debug)" shows you everything and lets you
                order both sides; the AI still sees only its own reports.

                A column at a node can shed one detachment (100-500 men, no guns):
                pick size, composition and mission in the selection panel, press
                "Detach, then click objective", and click a node. Vanguards and raids
                go ahead of the parent, screens watch a road and refuse a superior
                force, garrisons hold a node. Small parties are hard to report, eat
                on the road and may surprise an unwarned garrison or be joined by
                local volunteers; they are also fragile, and a beaten isolated
                column can occasionally be captured. A detachment that meets its
                parent at a node rejoins it.

                Supply is the game. The pill on a counter is food days carried. Three numbers
                to hold on to: a coastal district feeds about one brigade halted and about
                half a brigade on the march, however many brigades stand in it (the panel
                shows the effective baking, who shares it and the daily balance, not the
                paper figure); magazines deliver nothing beyond about six road days; and a
                prepared corps in a town is worth roughly twice its headcount to an attacker
                who has just marched. Light march sheds the train to 60% of carry at the
                start of every marching half-day. Ammunition rides the magazine line only.
                Spring mud slows the roads and the ice keeps ships out until around June.

                Wheel zooms towards the cursor, dragging pans, right-click or Esc deselects.
                Clicking a node with nothing selected inspects it.""",
                "Help", JOptionPane.INFORMATION_MESSAGE);
    }

    // ------------------------------------------------------------------ refresh

    void refresh(String status) {
        view = omniscient() ? game.omniscientView() : game.viewFor(humanSide);
        if (selectedColumn != null && view.column(selectedColumn) == null) selectedColumn = null;
        if (selectedReport != null && view.enemyReports().stream()
                .noneMatch(r -> r.columnId().equals(selectedReport))) selectedReport = null;
        map.setView(view);
        map.setSelection(selectedColumn, selectedNode, selectedReport);
        dateLabel.setText(DATE.format(view.date()) + "   ·   Turn " + view.turn()
                + "   ·   half-day " + (view.halfDayInTurn() + 1) + " of 4"
                + (view.finished() ? "   ·   finished" : ""));
        viewLabel.setText(omniscient()
                ? "Omniscient debug view — everything visible; the AI still sees only its own reports"
                : sideName(humanSide) + " view — the enemy is scouting reports only"
                        + (hotseat() ? "  ·  hotseat" : "  ·  opponent: " + opponentCombo.getSelectedItem()));
        halfDayButton.setEnabled(!view.finished());
        turnButton.setEnabled(!view.finished());
        infoPane.setText(infoHtml());
        infoPane.setCaretPosition(0);
        rebuildControls();
        StringBuilder log = new StringBuilder();
        for (GameEvent e : view.events()) {
            if (e.type() == GameEvent.Type.TURN && log.length() > 0) log.append('\n');
            log.append(SHORT.format(e.date())).append("  ").append(e.message()).append('\n');
        }
        logArea.setText(log.length() == 0
                ? "Nothing yet. The armies are where the evening of 28 April 1808 left them."
                : log.toString());
        logArea.setCaretPosition(logArea.getDocument().getLength());
        if (status != null) statusLabel.setText(status);
        revalidate();
        repaint();
    }

    private void rebuildControls() {
        controls.removeAll();
        Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
        if (c == null || !controllable(c) || view.finished()) return;
        JLabel label = new JLabel("March mode, then click a destination node:");
        label.setBorder(BorderFactory.createEmptyBorder(8, 2, 3, 2));
        controls.add(label);
        JComboBox<String> mode = new JComboBox<>(MODE_LABELS);
        mode.setMaximumSize(new Dimension(360, 30));
        mode.setAlignmentX(0);
        for (int i = 0; i < MODES.length; i++) if (MODES[i] == chosenMode) mode.setSelectedIndex(i);
        mode.addActionListener(e -> {
            chosenMode = MODES[mode.getSelectedIndex()];
            Views.ColumnView now = view.column(c.id());
            if (now != null && now.destinationNodeId() != null) orderMoveTo(now.destinationNodeId());
            else statusLabel.setText("March mode: " + MODE_LABELS[mode.getSelectedIndex()]
                    + ". Now click a node.");
        });
        controls.add(mode);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        buttons.setAlignmentX(0);
        JButton hold = new JButton("Hold / rest");
        hold.addActionListener(e -> submit(c, Order.hold(c.id()), c.name() + ": hold and rest."));
        JButton prepare = new JButton("Prepare position");
        prepare.setEnabled(!c.onEdge());
        prepare.setToolTipText(c.onEdge() ? "Only at a node" : "Dig in: preparation helps the defender");
        prepare.addActionListener(e -> submit(c, Order.prepare(c.id()),
                c.name() + ": prepare the position at " + nodeName(c.nodeId()) + "."));
        JButton deselect = new JButton("Deselect");
        deselect.addActionListener(e -> { clearSelection(); refresh(null); });
        buttons.add(hold);
        buttons.add(prepare);
        buttons.add(deselect);
        controls.add(buttons);
        if (!c.detachment()) buildDetachControls(c);
    }

    /** Size, preset and mission, then the objective on the map. No unit picker. */
    private void buildDetachControls(Views.ColumnView c) {
        JLabel label = new JLabel("Detachment (no guns, one per column):");
        label.setBorder(BorderFactory.createEmptyBorder(4, 2, 2, 2));
        controls.add(label);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        row.setAlignmentX(0);
        JComboBox<Integer> size = new JComboBox<>(new Integer[]{100, 150, 200, 300, 400, 500});
        size.setSelectedItem(detachMen);
        size.setToolTipText("Men");
        JComboBox<String> mission = new JComboBox<>(
                new String[]{"Vanguard", "Raid", "Screen", "Garrison"});
        mission.setSelectedIndex(detachMission.ordinal() - 1);
        JComboBox<String> composition = new JComboBox<>(
                new String[]{"Light troops", "Balanced", "Foot"});
        composition.setSelectedIndex(detachComposition.ordinal());
        JButton detach = new JButton(detachArmed ? "Click the objective node…" : "Detach, then click objective");
        Runnable update = () -> {
            detachMen = (Integer) size.getSelectedItem();
            detachMission = Mission.values()[mission.getSelectedIndex() + 1];
            detachComposition = Order.Composition.values()[composition.getSelectedIndex()];
            String problem = game.detachProblem(c.id(), detachMen);
            detach.setEnabled(problem == null);
            detach.setToolTipText(problem == null
                    ? "Then click the objective node on the map" : problem);
        };
        size.addActionListener(e -> update.run());
        mission.addActionListener(e -> update.run());
        composition.addActionListener(e -> update.run());
        detach.addActionListener(e -> {
            detachArmed = true;
            refresh("Detach " + detachMen + " men from " + c.name() + ": click the objective node.");
        });
        update.run();
        row.add(size); row.add(mission); row.add(composition);
        controls.add(row);
        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        row2.setAlignmentX(0); row2.add(detach);
        controls.add(row2);
    }

    // ------------------------------------------------------------------ panels

    private String infoHtml() {
        Views.ColumnView c = selectedColumn == null ? null : view.column(selectedColumn);
        if (c != null) return columnHtml(c);
        if (selectedReport != null) {
            for (Views.EnemyReport r : view.enemyReports())
                if (r.columnId().equals(selectedReport)) return reportHtml(r);
        }
        if (selectedNode != null && view.network().node(selectedNode) != null)
            return nodeHtml(view.network().node(selectedNode));
        return overviewHtml();
    }

    private static String page(String body) {
        return "<html><head><style>body{font-family:sans-serif;font-size:12pt;margin:7px}"
                + "h2{font-size:16pt}</style></head><body>" + body + "</body></html>";
    }

    private String overviewHtml() {
        int men = view.columns().stream().filter(c -> omniscient() || c.side() == humanSide)
                .mapToInt(Views.ColumnView::men).sum();
        StringBuilder b = new StringBuilder("<h2 style='margin:2px 0'>Ostrobothnia 1808</h2>");
        b.append("The spring offensive, through ").append(DATE.format(view.params().endDate()))
         .append(". Spring mud until ").append(DATE.format(view.params().mudUntil()));
        if (view.params().iceOutDate() != null)
            b.append("; ice out around ").append(DATE.format(view.params().iceOutDate()));
        b.append(".<br><br>");
        b.append(omniscient() ? "Both armies" : sideName(humanSide) + " columns")
         .append(": <b>").append(view.columns().size()).append("</b> columns, <b>")
         .append(MapRenderer.men(men)).append("</b> men");
        if (!view.enemyReports().isEmpty())
            b.append("<br>Enemy reports: <b>").append(view.enemyReports().size()).append("</b>");
        long shortOfBread = view.columns().stream()
                .filter(c -> (omniscient() || c.side() == humanSide) && c.foodDays() < 1.0).count();
        if (shortOfBread > 0)
            b.append("<br><font color='#B03030'><b>").append(shortOfBread)
             .append(shortOfBread == 1 ? " column" : " columns")
             .append(" under one food day</b></font>");
        b.append("<br><br><b>Magazines</b>");
        for (Views.MagazineView m : view.magazines())
            b.append("<br>").append(esc(nodeName(m.nodeId())))
             .append(omniscient() ? " (" + sideName(m.side()) + ")" : "")
             .append(" — bread ").append(MapRenderer.men((int) m.bread()))
             .append(", grain ").append(MapRenderer.men((int) m.grain()))
             .append(", ").append(MapRenderer.men((int) m.throughputPerDay())).append("/day out");
        b.append("<br><br>Click a column to give it orders, a node to inspect it, "
                + "or a dashed counter to read a scouting report. The pill on a counter is "
                + "food days carried; red means it is nearly out of bread.");
        return page(b.toString());
    }

    private String columnHtml(Views.ColumnView c) {
        StringBuilder b = new StringBuilder();
        b.append("<h2 style='margin:2px 0; color:").append(hex(MapRenderer.sideColor(c.side())))
         .append("'>").append(esc(c.name())).append("</h2>");
        b.append(sideName(c.side()));
        if (c.commander() != null && !c.commander().equalsIgnoreCase("unknown"))
            b.append(" · ").append(esc(c.commander()));
        b.append("<br>").append(esc(positionText(c.nodeId(), c.edgeToId(),
                c.edgeProgressHalfDays(), c.edgeLengthHalfDays())));
        b.append("<br><br><b>").append(MapRenderer.men(c.men())).append(" men</b>");
        if (c.guns() > 0) b.append(" · ").append(c.guns()).append(" guns");
        b.append("<br>Food carried: <b>").append(oneDecimal(c.foodDays())).append(" days</b>");
        if (c.hungerFraction() > 0.03)
            b.append(" <font color='#B03030'><b>hungry — ")
             .append(Math.round(c.hungerFraction() * 100))
             .append("% of the ration missing</b></font>");
        b.append("<br>Ammunition: ").append(Math.round(c.ammo())).append(" / 100");
        b.append("<br>Fatigue: ").append(Math.round(c.fatigue())).append(" / 100 (")
         .append(fatigueWord(c.fatigue())).append(")");
        if (c.preparation() > 0)
            b.append("<br>Preparation: ").append(oneDecimal(c.preparation())).append(" of 3");
        if (c.detachment()) {
            b.append("<br>Detachment: <b>")
             .append(esc(c.mission().name().toLowerCase(Locale.ENGLISH))).append("</b>");
            if (c.missionNodeId() != null) b.append(" toward ").append(esc(nodeName(c.missionNodeId())));
            Views.ColumnView parent = c.parentColumnId() == null ? null : view.column(c.parentColumnId());
            if (parent != null) b.append("<br>Parent: ").append(esc(parent.name()));
        }
        b.append("<br>Orders: <b>").append(esc(orderText(c))).append("</b>");
        if (c.destinationNodeId() != null) {
            double roadDays = view.network().distanceDays(c.destinationNodeId(), c.position());
            b.append("<br>").append(MapRenderer.days(roadDays))
             .append(" road days to go (nominal; mud, fatigue, bridges and march mode change it)");
        }
        b.append(supplyHtml(c));
        b.append("<br><br><b>Units</b>");
        for (Views.UnitView u : c.units())
            b.append("<br>").append(esc(u.name())).append(" — ").append(MapRenderer.men(u.men()))
             .append(" ").append(esc(u.type()))
             .append(u.guns() > 0 ? ", " + u.guns() + " guns" : "")
             .append(", quality ").append(u.quality());
        if (!controllable(c))
            b.append("<br><br><i>Not yours to order in this view.</i>");
        return page(b.toString());
    }

    /** The side view whose doctrine is this column's own (the debug view's is not). */
    private Views.SideView forecastView(Views.ColumnView c) {
        return view.side() == null ? game.viewFor(c.side()) : view;
    }
    private static String signed(double d) {
        return (d < 0 ? "−" : "+") + MapRenderer.men((int) Math.round(Math.abs(d)));
    }
    private String balanceLine(String label, Views.ColumnView c, SupplyForecast.Balance b) {
        StringBuilder x = new StringBuilder("<br>").append(label).append(": district ")
                .append(MapRenderer.men((int) Math.round(b.districtPerDay())));
        if (b.selfSupplyPerDay() > 0.5)
            x.append(" + self-supply ").append(MapRenderer.men((int) Math.round(b.selfSupplyPerDay())));
        x.append(" + magazine ").append(MapRenderer.men((int) Math.round(b.magazinePerDay())))
         .append(" = <b>").append(MapRenderer.men((int) Math.round(b.totalPerDay())))
         .append(" a day</b> (");
        if (b.netPerDay() < -0.5) {
            x.append("<font color='#B03030'><b>").append(signed(b.netPerDay())).append(" a day</b></font>");
            if (c.foodDays() > 0.05)
                x.append(", train empty in about ")
                 .append(oneDecimal(c.foodDays() * c.men() / -b.netPerDay())).append(" days");
        } else x.append(signed(b.netPerDay())).append(" a day");
        return x.append(")").toString();
    }

    /**
     * Where this column's bread actually comes from: {@link SupplyForecast},
     * the same view-only arithmetic the AI uses, never paper baking alone.
     * An estimate — own columns where they stand, no unseen enemy eating
     * from the same district, willingness as it is now.
     */
    private String supplyHtml(Views.ColumnView c) {
        Views.SideView fv = forecastView(c);
        Views.ColumnView fc = fv.column(c.id());
        if (fc == null) fc = c;
        String district = fv.network().nearestNode(fc.position());
        NodeDef n = fv.network().node(district);
        SupplyForecast.Balance halted = SupplyForecast.balance(fv, fc, district, false);
        SupplyForecast.Balance marching = SupplyForecast.balance(fv, fc, district, true);
        StringBuilder b = new StringBuilder("<br><br><b>Bread</b> — eats ")
                .append(MapRenderer.men(c.men())).append(" a day, ")
                .append(oneDecimal(c.foodDays())).append(" days carried (carry ")
                .append(oneDecimal(fv.doctrine().carryDays())).append(")");
        if (!halted.known()) {
            b.append("<br>").append(esc(n.name())).append(" district: <b>stocks unknown</b> — ")
             .append(MapRenderer.men((int) halted.paperBakePerDay()))
             .append(" a day on paper is not income; ")
             .append(MapRenderer.men(halted.menSharingDistrict()))
             .append(" of your men draw on it now.");
        } else {
            b.append("<br>").append(esc(n.name())).append(" district: effective baking <b>")
             .append(MapRenderer.men((int) Math.round(halted.districtBudgetPerDay())))
             .append(" a day</b> at willingness ").append(Math.round(halted.will()))
             .append(" (").append(MapRenderer.men((int) halted.paperBakePerDay())).append(" on paper), ")
             .append("about ").append(MapRenderer.men((int) Math.round(halted.districtPoolPerDay())))
             .append(" drawable together, shared by <b>")
             .append(MapRenderer.men(halted.menSharingDistrict())).append(" of your men</b> (need ")
             .append(MapRenderer.men(halted.menSharingDistrict())).append(" a day); ")
             .append(MapRenderer.men((int) halted.capacityLeft())).append(" ration-days left");
            if (halted.districtPoolPerDay() > 1)
                b.append(", about ").append(oneDecimal(halted.capacityLeft() / halted.districtPoolPerDay()))
                 .append(" days at that draw");
            b.append(".");
            b.append(balanceLine("Here, halted", c, halted));
            b.append(balanceLine("Here, on the march", c, marching));
            b.append("<br>Limiting factor halted: <b>").append(esc(halted.limitingFactor())).append("</b>");
            if (halted.netPerDay() < -0.05 * c.men())
                b.append(" <font color='#B03030'><b>— this district cannot feed it as things stand</b></font>");
        }
        if (halted.magazineNodeId() == null) b.append("<br>No magazine of its own side is known.");
        else if (halted.magazineFalloff() <= 0)
            b.append("<br><font color='#B03030'>Out of magazine reach</font> — ")
             .append(esc(nodeName(halted.magazineNodeId()))).append(" is ")
             .append(MapRenderer.days(halted.magazineDistanceDays()))
             .append(" road days away, and wagons eat the whole load before they arrive.");
        else
            b.append("<br>Magazine ").append(esc(nodeName(halted.magazineNodeId())))
             .append(" delivers about <b>")
             .append(MapRenderer.men((int) Math.round(halted.magazinePerDay())))
             .append(" a day</b> here (").append(MapRenderer.days(halted.magazineDistanceDays()))
             .append(" road days, ").append(Math.round(halted.magazineFalloff() * 100))
             .append("% of what is sent arrives, throughput shared).");
        b.append("<br>Ammunition ").append(Math.round(c.ammo())).append("/100 — about ")
         .append(oneDecimal(c.ammo() / 25.0)).append(" battles; it rides the magazine line only")
         .append(halted.magazineFalloff() <= 0 ? ", so no resupply here." : ".");
        b.append("<br><i>Estimate: your columns where they stand; movement and an unseen "
                + "enemy will change it.</i>");
        return b.toString();
    }

    private String nodeHtml(NodeDef n) {
        StringBuilder b = new StringBuilder("<h2 style='margin:2px 0'>")
                .append(esc(n.name())).append("</h2>");
        b.append(esc(n.kind())).append(n.port() ? " · port" : "");
        Views.NodeView known = view.knownNodes().get(n.id());
        if (known != null) {
            double effective = n.bakePerDay() * (0.5 + 0.5 * known.will() / 100.0);
            int eating = view.columns().stream()
                    .filter(c -> view.network().nearestNode(c.position()).equals(n.id()))
                    .mapToInt(Views.ColumnView::men).sum();
            b.append("<br><br>District effective baking <b>")
             .append(MapRenderer.men((int) Math.round(effective)))
             .append(" rations a day</b> (").append(MapRenderer.men((int) n.bakePerDay()))
             .append(" on paper) — about that many men halted, half as many on the march, "
                     + "before doctrine")
             .append("<br>Food left in the district: ").append(MapRenderer.men((int) known.capacity()))
             .append(" ration-days<br>Willingness: ").append(Math.round(known.will())).append(" / 100")
             .append("<br>").append(omniscient() ? "Men" : "Your men").append(" drawing on it now: <b>")
             .append(MapRenderer.men(eating)).append("</b>");
        } else
            b.append("<br><br>District bakes <b>").append(MapRenderer.men((int) n.bakePerDay()))
             .append("</b> rations a day on paper — not income."
                     + "<br><i>District stocks unknown — nobody of yours is there.</i>");
        for (Views.MagazineView m : view.magazines()) if (m.nodeId().equals(n.id()))
            b.append("<br><br><b>").append(sideName(m.side())).append(" magazine</b>")
             .append("<br>Bread ").append(MapRenderer.men((int) m.bread()))
             .append(" · grain ").append(MapRenderer.men((int) m.grain()))
             .append(" rations<br>Ammunition ").append(Math.round(m.ammo()))
             .append("<br>Milling, baking and transport: ")
             .append(MapRenderer.men((int) m.throughputPerDay())).append(" rations a day out");
        b.append("<br><br><b>Roads</b>");
        for (EdgeDef e : view.network().edgesAt(n.id()))
            b.append("<br>").append(esc(nodeName(e.other(n.id())))).append(" — ")
             .append(MapRenderer.days(e.days())).append(" days, ")
             .append(Math.round(e.km())).append(" km, ").append(e.poor() ? "poor road" : "main road")
             .append(e.bridge() ? ", bridge or ferry" : "");
        if (n.note() != null && !n.note().isBlank())
            b.append("<br><br><i>").append(esc(n.note())).append("</i>");
        return page(b.toString());
    }

    private String reportHtml(Views.EnemyReport r) {
        int edgeLength = 0;
        if (r.onEdge()) {
            EdgeDef e = view.network().edge(r.nodeId(), r.edgeToId());
            edgeLength = e == null ? 0 : e.halfDays();
        }
        return page("<h2 style='margin:2px 0; color:" + hex(MapRenderer.sideColor(r.side())) + "'>"
                + "Enemy report</h2>" + esc(r.name()) + " (" + sideName(r.side()) + ")"
                + "<br>" + esc(positionText(r.nodeId(), r.edgeToId(), r.edgeProgressHalfDays(), edgeLength))
                + "<br><br>Estimated <b>~" + MapRenderer.men(r.estimatedMen()) + " men</b>"
                + "<br>Uncertainty: about " + Math.round(r.uncertainty() * 100) + "%"
                + "<br>Seen " + DATE.format(r.observedDate()) + " — " + MapRenderer.ageText(r.ageHalfDays())
                + "<br><br><i>Where they were, not necessarily where they are.</i>");
    }

    // ------------------------------------------------------------------ wording

    static String sideName(Side s) { return s == Side.SWEDISH ? "Swedish" : "Russian"; }
    private String nodeName(String id) {
        NodeDef n = view == null ? null : view.network().node(id);
        return n == null ? id : n.name();
    }
    private static String oneDecimal(double d) { return String.format(Locale.ENGLISH, "%.1f", d); }
    private static String fatigueWord(double f) {
        return f < 20 ? "fresh" : f < 45 ? "tired" : f < 70 ? "worn" : "exhausted";
    }
    private static String hex(Color c) { return String.format("#%06x", c.getRGB() & 0xFFFFFF); }
    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private String positionText(String nodeId, String edgeToId, double progress, int edgeLength) {
        if (edgeToId == null) return "At " + nodeName(nodeId);
        return "On the road " + nodeName(nodeId) + " → " + nodeName(edgeToId)
                + " (" + MapRenderer.days(progress / 2) + " of "
                + MapRenderer.days(edgeLength / 2.0) + " road days)";
    }

    private String orderText(Views.ColumnView c) {
        if (c.destinationNodeId() != null)
            return "march to " + nodeName(c.destinationNodeId())
                    + " (" + c.marchMode().name().toLowerCase(Locale.ENGLISH) + ")";
        String s = c.orderSummary();
        return s == null || s.isBlank() ? "hold" : s;
    }

    // ------------------------------------------------- hooks for the smoke test
    Views.SideView currentView() { return view; }
    MapPanel mapPanel() { return map; }
    String status() { return statusLabel.getText(); }
    String infoText() {
        try { return infoPane.getDocument().getText(0, infoPane.getDocument().getLength()); }
        catch (javax.swing.text.BadLocationException e) { return ""; }
    }
    void setOpponent(String name) { opponentCombo.setSelectedItem(name); }
    void setOmniscient(boolean on) { omniscientBox.setSelected(on); refresh(null); }
    void click(MapRenderer.Hit hit) { onClicked(hit, false); }
    void hover(String nodeId) { onHovered(nodeId); }
    String detachProblem(String columnId, int men) { return game.detachProblem(columnId, men); }
    void beginDetach(int men, Mission mission, Order.Composition composition) {
        detachMen = men; detachMission = mission; detachComposition = composition; detachArmed = true;
    }
}
