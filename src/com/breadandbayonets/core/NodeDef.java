package com.breadandbayonets.core;

/** Static node data. x/y are layout data only; the engine never reasons from them. */
public record NodeDef(String id, String name, double x, double y, String kind, boolean port,
                      double localCapacity, double will, double bakePerDay, String note) {}
