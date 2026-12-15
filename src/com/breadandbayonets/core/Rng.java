package com.breadandbayonets.core;

/** Small deterministic SplitMix64 generator; state is one long, so states deep-copy. */
public final class Rng {
    private long state;
    public Rng(long seed) { this.state = seed; }
    public Rng copy() { Rng r = new Rng(0); r.state = state; return r; }
    public long nextLong() {
        state += 0x9E3779B97F4A7C15L;
        long z = state;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }
    /** Uniform in [0,1). */
    public double nextDouble() { return (nextLong() >>> 11) * (1.0 / (1L << 53)); }
    public double range(double lo, double hi) { return lo + (hi - lo) * nextDouble(); }
}
