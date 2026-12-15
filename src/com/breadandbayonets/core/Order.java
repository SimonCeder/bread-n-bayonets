package com.breadandbayonets.core;

/**
 * An order object. v1 executes immediately (direct column control), but issuer,
 * issued and execute times (in elapsed half-days) are carried so missions and
 * courier delay can be layered on without changing the command interface.
 * MOVE goes to destinationNodeId by shortest path and persists across turns
 * until arrival or replacement; HOLD rests; PREPARE builds preparation (node only).
 * DETACH sheds a detachment (see {@link DetachSpec}) at order time and leaves
 * the parent's own order untouched, so a parent can be told to hold and detach
 * in the same list. Composition is a preset, never a unit picker: the decision
 * is whether to weaken the parent, for what, and how far.
 */
public record Order(String columnId, Type type, String destinationNodeId, MarchMode mode,
                    String issuer, int issuedHalfDay, int executeHalfDay, DetachSpec spec) {
    public enum Type { MOVE, HOLD, PREPARE, DETACH }
    /** LIGHT: jaeger then horse; BALANCED: proportional, guns excluded; FOOT: infantry first. */
    public enum Composition { LIGHT, BALANCED, FOOT }
    public record DetachSpec(int men, Composition composition, Mission mission,
                             String objectiveNodeId, MarchMode mode) {}
    public static Order move(String column, String destination, MarchMode mode) {
        return new Order(column, Type.MOVE, destination, mode == null ? MarchMode.NORMAL : mode, "player", -1, -1, null);
    }
    public static Order move(String column, String destination) { return move(column, destination, MarchMode.NORMAL); }
    public static Order hold(String column) { return new Order(column, Type.HOLD, null, MarchMode.NORMAL, "player", -1, -1, null); }
    public static Order prepare(String column) { return new Order(column, Type.PREPARE, null, MarchMode.NORMAL, "player", -1, -1, null); }
    public static Order detach(String column, DetachSpec spec) {
        return new Order(column, Type.DETACH, spec == null ? null : spec.objectiveNodeId(),
                spec == null || spec.mode() == null ? MarchMode.NORMAL : spec.mode(), "player", -1, -1, spec);
    }
    public Order withIssuer(String i, int issued, int execute) {
        return new Order(columnId, type, destinationNodeId, mode, i, issued, execute, spec);
    }
    public String summary() {
        return switch (type) {
            case MOVE -> "move to " + destinationNodeId + " (" + mode.name().toLowerCase() + ")";
            case HOLD -> "hold"; case PREPARE -> "prepare";
            case DETACH -> "detach " + (spec == null ? "?" : spec.men() + " men ("
                    + spec.mission().name().toLowerCase() + ")");
        };
    }
}
