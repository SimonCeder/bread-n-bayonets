package com.breadandbayonets.ui;

import com.breadandbayonets.core.Views;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;

/**
 * The map as a Swing component: {@link MapRenderer} plus zoom, pan and clicking.
 * The whole network fits at zoom 1; the wheel zooms towards the cursor, dragging
 * pans, and a click that did not drag is reported to the listener.
 */
final class MapPanel extends JPanel {
    interface Listener {
        void clicked(MapRenderer.Hit hit, boolean rightButton);
        void hovered(String nodeId);
    }

    private final MapRenderer renderer = new MapRenderer();
    private Listener listener;
    private double zoom = 1, panX, panY;
    private int pressX, pressY, lastX, lastY;
    private boolean dragged;
    private String hoverNode;

    MapPanel() {
        setPreferredSize(new Dimension(920, 820));
        setBackground(MapRenderer.LAND);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                pressX = lastX = e.getX(); pressY = lastY = e.getY(); dragged = false;
                requestFocusInWindow();
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (Math.hypot(e.getX() - pressX, e.getY() - pressY) > 5) dragged = true;
                if (dragged) {
                    panX += e.getX() - lastX; panY += e.getY() - lastY;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    repaint();
                }
                lastX = e.getX(); lastY = e.getY();
            }
            @Override public void mouseReleased(MouseEvent e) {
                setCursor(Cursor.getDefaultCursor());
                if (!dragged && listener != null)
                    listener.clicked(hitAt(e.getX(), e.getY()), SwingUtilities.isRightMouseButton(e));
            }
            @Override public void mouseMoved(MouseEvent e) {
                MapRenderer.Hit hit = hitAt(e.getX(), e.getY());
                setCursor(Cursor.getPredefinedCursor(
                        hit.columnId() == null && hit.reportColumnId() == null && hit.nodeId() == null
                                ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
                if (hit.nodeId() == null ? hoverNode != null : !hit.nodeId().equals(hoverNode)) {
                    hoverNode = hit.nodeId();
                    if (listener != null) listener.hovered(hoverNode);
                }
            }
            @Override public void mouseExited(MouseEvent e) {
                if (hoverNode != null) { hoverNode = null; if (listener != null) listener.hovered(null); }
            }
            @Override public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                zoomAt(e.getX(), e.getY(), Math.pow(1.14, -e.getPreciseWheelRotation()));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
        setFocusable(true);
    }

    void setListener(Listener l) { listener = l; }
    MapRenderer renderer() { return renderer; }
    void setView(Views.SideView v) { renderer.setView(v); repaint(); }
    void setSelection(String column, String node, String report) {
        renderer.setSelection(column, node, report); repaint();
    }
    void setHoverNode(String node, boolean previewRoute) {
        renderer.setHoverNode(node, previewRoute); repaint();
    }
    void resetView() { zoom = 1; panX = panY = 0; repaint(); }
    double zoom() { return zoom; }

    void zoomAt(double px, double py, double factor) {
        if (renderer.view() == null || getWidth() == 0) return;
        Point2D.Double data = renderer.toData(px, py, getWidth(), getHeight(), zoom, panX, panY);
        zoom = Math.max(0.6, Math.min(5, zoom * factor));
        Point2D screen = renderer.transform(getWidth(), getHeight(), zoom, panX, panY)
                .transform(data, null);
        panX += px - screen.getX();          // keep the same ground under the cursor
        panY += py - screen.getY();
        repaint();
    }

    Point2D toScreen(double dataX, double dataY) {
        return renderer.transform(Math.max(1, getWidth()), Math.max(1, getHeight()), zoom, panX, panY)
                .transform(new Point2D.Double(dataX, dataY), null);
    }

    MapRenderer.Hit hitAt(double px, double py) {
        return renderer.hit(px, py, Math.max(1, getWidth()), Math.max(1, getHeight()), zoom, panX, panY);
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        renderer.paint((Graphics2D) g, getWidth(), getHeight(), zoom, panX, panY);
    }
}
