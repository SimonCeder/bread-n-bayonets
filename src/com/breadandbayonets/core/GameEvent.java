package com.breadandbayonets.core;

import java.time.LocalDate;

/** One log entry. side null = visible to both (e.g. a battle); otherwise that side only. */
public record GameEvent(int turn, LocalDate date, int halfDay, Type type, Side side,
                        String columnId, String nodeId, String message) {
    public enum Type { TURN, ORDER, ARRIVAL, CONTACT, COMBAT, SUPPLY, STARVATION,
                       REINFORCEMENT, SEA, SCOUT, INFO }
    public boolean visibleTo(Side s) { return side == null || side == s; }
}
