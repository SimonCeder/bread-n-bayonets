package com.breadandbayonets.core;

/** A unit inside a column. type: infantry|jaeger|cavalry|cossack|artillery|militia. */
public final class Unit {
    private final String type, name, note; private int men, guns; private final int quality;
    private int expiresHalfDay = -1;              // -1 permanent; volunteers go home
    private String originNodeId;                  // district volunteers came from
    public Unit(String type, String name, int men, int guns, int quality, String note) {
        this.type = type; this.name = name; this.men = men; this.guns = guns;
        this.quality = quality; this.note = note;
    }
    public String type() { return type; } public String name() { return name; }
    public int men() { return men; } public int guns() { return guns; }
    public int quality() { return quality; } public String note() { return note; }
    public void setMen(int m) { men = Math.max(0, m); }
    public void setGuns(int g) { guns = Math.max(0, g); }
    /** Elapsed half-day at which these men disperse, or -1 for permanent. */
    public int expiresHalfDay() { return expiresHalfDay; }
    public void setExpiresHalfDay(int h) { expiresHalfDay = h; }
    public String originNodeId() { return originNodeId; }
    public void setOriginNodeId(String n) { originNodeId = n; }
    public boolean volunteer() { return expiresHalfDay >= 0; }
    public Unit copy() {
        Unit u = new Unit(type, name, men, guns, quality, note);
        u.expiresHalfDay = expiresHalfDay; u.originNodeId = originNodeId; return u;
    }
}
