package com.breadandbayonets.core;

/** A unit inside a column. type: infantry|jaeger|cavalry|cossack|artillery|militia. */
public final class Unit {
    private final String type, name, note; private int men, guns; private final int quality;
    public Unit(String type, String name, int men, int guns, int quality, String note) {
        this.type = type; this.name = name; this.men = men; this.guns = guns;
        this.quality = quality; this.note = note;
    }
    public String type() { return type; } public String name() { return name; }
    public int men() { return men; } public int guns() { return guns; }
    public int quality() { return quality; } public String note() { return note; }
    public void setMen(int m) { men = Math.max(0, m); }
    public void setGuns(int g) { guns = Math.max(0, g); }
    public Unit copy() { return new Unit(type, name, men, guns, quality, note); }
}
