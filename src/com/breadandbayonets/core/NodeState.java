package com.breadandbayonets.core;

/** Dynamic district state: remaining local capacity (rations) and willingness 0..100. */
public final class NodeState {
    private final String nodeId; private double capacity, will; private final double initialCapacity;
    public NodeState(String nodeId, double capacity, double will) {
        this.nodeId = nodeId; this.capacity = capacity; this.initialCapacity = capacity; this.will = will;
    }
    private NodeState(String id, double c, double w, double init) {
        nodeId = id; capacity = c; will = w; initialCapacity = init;
    }
    public String nodeId() { return nodeId; }
    public double capacity() { return capacity; } public void setCapacity(double c) { capacity = Math.max(0, c); }
    public double will() { return will; } public void setWill(double w) { will = Math.max(0, Math.min(100, w)); }
    public double initialCapacity() { return initialCapacity; }
    public NodeState copy() { return new NodeState(nodeId, capacity, will, initialCapacity); }
}
