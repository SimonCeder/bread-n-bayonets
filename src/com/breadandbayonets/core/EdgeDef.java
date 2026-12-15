package com.breadandbayonets.core;

public record EdgeDef(String a, String b, double km, int halfDays, String quality,
                      boolean bridge, String note) {
    public boolean touches(String id) { return a.equals(id) || b.equals(id); }
    public String other(String id) { return a.equals(id) ? b : a; }
    public double days() { return halfDays / 2.0; }
    public boolean poor() { return "poor".equalsIgnoreCase(quality); }
}
