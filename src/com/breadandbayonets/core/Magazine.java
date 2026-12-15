package com.breadandbayonets.core;

/** Magazine stock (grain is not food until throughput turns it into bread) + throughput. */
public final class Magazine {
    private Side side; private final String nodeId, note;
    private double grain, bread, ammo, throughputPerDay;
    public Magazine(Side side, String nodeId, double grain, double bread, double ammo,
                    double throughputPerDay, String note) {
        this.side = side; this.nodeId = nodeId; this.grain = grain; this.bread = bread;
        this.ammo = ammo; this.throughputPerDay = throughputPerDay; this.note = note;
    }
    public Side side() { return side; }
    public void setSide(Side s) { side = s; } public String nodeId() { return nodeId; }
    public String note() { return note; }
    public double grain() { return grain; } public void setGrain(double g) { grain = Math.max(0, g); }
    public double bread() { return bread; } public void setBread(double b) { bread = Math.max(0, b); }
    public double ammo() { return ammo; } public void setAmmo(double a) { ammo = Math.max(0, a); }
    public double throughputPerDay() { return throughputPerDay; }
    public void setThroughputPerDay(double t) { throughputPerDay = Math.max(0, t); }
    public Magazine copy() { return new Magazine(side, nodeId, grain, bread, ammo, throughputPerDay, note); }
}
