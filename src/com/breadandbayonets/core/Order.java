package com.breadandbayonets.core;

/**
 * An order object. v1 executes immediately (direct column control), but issuer,
 * issued and execute times (in elapsed half-days) are carried so missions and
 * courier delay can be layered on without changing the command interface.
 * MOVE goes to destinationNodeId by shortest path and persists across turns
 * until arrival or replacement; HOLD rests; PREPARE builds preparation (node only).
 */
public record Order(String columnId, Type type, String destinationNodeId, MarchMode mode,
                    String issuer, int issuedHalfDay, int executeHalfDay) {
    public enum Type { MOVE, HOLD, PREPARE }
    public static Order move(String column, String destination, MarchMode mode) {
        return new Order(column, Type.MOVE, destination, mode == null ? MarchMode.NORMAL : mode, "player", -1, -1);
    }
    public static Order move(String column, String destination) { return move(column, destination, MarchMode.NORMAL); }
    public static Order hold(String column) { return new Order(column, Type.HOLD, null, MarchMode.NORMAL, "player", -1, -1); }
    public static Order prepare(String column) { return new Order(column, Type.PREPARE, null, MarchMode.NORMAL, "player", -1, -1); }
    public Order withIssuer(String i, int issued, int execute) {
        return new Order(columnId, type, destinationNodeId, mode, i, issued, execute);
    }
    public String summary() {
        return switch (type) {
            case MOVE -> "move to " + destinationNodeId + " (" + mode.name().toLowerCase() + ")";
            case HOLD -> "hold"; case PREPARE -> "prepare";
        };
    }
}
