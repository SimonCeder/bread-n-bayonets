package com.breadandbayonets.core;

public enum Side {
    SWEDISH("swedish"), RUSSIAN("russian");
    private final String id;
    Side(String id) { this.id = id; }
    public String id() { return id; }
    public Side opposite() { return this == SWEDISH ? RUSSIAN : SWEDISH; }
    public static Side parse(String s) {
        for (Side x : values()) if (x.id.equalsIgnoreCase(s.trim())) return x;
        throw new IllegalArgumentException("unknown side: " + s);
    }
}
