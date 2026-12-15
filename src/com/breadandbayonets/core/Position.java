package com.breadandbayonets.core;

/** At a node (edgeTo null) or on an edge, progressHalfDays travelled from nodeId. */
public record Position(String nodeId, String edgeToId, double progressHalfDays) {
    public static Position at(String node) { return new Position(node, null, 0); }
    public boolean onEdge() { return edgeToId != null; }
}
