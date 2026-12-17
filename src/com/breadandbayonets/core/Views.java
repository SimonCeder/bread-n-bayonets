package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Information views: the only state a UI or AI should read. A side view contains
 * its own columns and magazines in full, enemy columns only as scouting reports
 * (with age and uncertainty), and district state only for nodes it occupies or
 * has a magazine at. The omniscient view (side == null) is for debug only.
 */
public final class Views {
    private Views() {}
    public record UnitView(String type, String name, int men, int guns, int quality) {}
    public record ColumnView(String id, Side side, String name, String commander,
                             String nodeId, String edgeToId, double edgeProgressHalfDays,
                             int edgeLengthHalfDays, double x, double y, int men, int guns,
                             double foodDays, double ammo, double fatigue, double preparation,
                             double hungerFraction, String orderSummary, String destinationNodeId,
                             MarchMode marchMode, List<UnitView> units,
                             String parentColumnId, Mission mission, String missionNodeId) {
        public boolean onEdge() { return edgeToId != null; }
        public boolean detachment() { return mission != null && mission != Mission.NONE; }
        public Position position() { return new Position(nodeId, edgeToId, edgeProgressHalfDays); }
    }
    public record EnemyReport(String columnId, String name, Side side, String nodeId, String edgeToId,
                              double edgeProgressHalfDays, double x, double y, int estimatedMen,
                              double uncertainty, int ageHalfDays, LocalDate observedDate) {
        public boolean onEdge() { return edgeToId != null; }
        public Position position() { return new Position(nodeId, edgeToId, edgeProgressHalfDays); }
    }
    public record MagazineView(Side side, String nodeId, double grain, double bread, double ammo,
                               double throughputPerDay) {}
    public record NodeView(String nodeId, double capacity, double will) {}
    public record SideView(Side side, int turn, LocalDate date, int halfDayInTurn,
                           int halfDaysRemainingInTurn, boolean finished, Network network, Params params, Doctrine doctrine,
                           List<ColumnView> columns, List<EnemyReport> enemyReports,
                           List<MagazineView> magazines, Map<String, NodeView> knownNodes,
                           List<GameEvent> events) {
        public ColumnView column(String id) {
            for (ColumnView c : columns) if (c.id().equals(id)) return c;
            return null;
        }
    }
    /** Result of executing half-days; stoppedForContact = order turn interrupted. */
    public record TurnResult(List<GameEvent> events, int halfDaysExecuted,
                             boolean stoppedForContact, boolean finished) {}
}
