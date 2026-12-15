package com.breadandbayonets.core;

import java.time.LocalDate;
import java.util.*;

/** Full mutable state (engine, debug and measurement tools; not for AI/UI play). */
public final class GameState {
    public record Report(String columnId, String name, Side side, Position position, int estimatedMen,
                         double uncertainty, int observedHalfDay, LocalDate observedDate) {}
    private final Scenario scenario; private Rng rng; private int halfDaysElapsed;
    private final Map<String, Column> columns = new LinkedHashMap<>();
    private final List<Magazine> magazines = new ArrayList<>();
    private final Map<String, NodeState> nodes = new LinkedHashMap<>();
    private final Map<Side, Map<String, Report>> reports = new EnumMap<>(Side.class);
    private final Set<String> arrivedReinforcements = new HashSet<>();
    private final Set<String> seaStarted = new HashSet<>();
    private final List<GameEvent> log = new ArrayList<>();
    private final Map<String, Integer> detachmentCounters = new LinkedHashMap<>();
    private final Set<String> usedSubcommanders = new HashSet<>();
    private final Map<String, Integer> volunteerLastHalfDay = new LinkedHashMap<>();
    // Counted, never free: prisoners removed from play, volunteers raised,
    // detachments shed and what battle and capture cost them.
    private final Map<Side, Integer> prisonersTaken = new EnumMap<>(Side.class);
    private final Map<Side, Integer> volunteersRaised = new EnumMap<>(Side.class);
    private final Map<Side, Integer> detachmentsCreated = new EnumMap<>(Side.class);
    private final Map<Side, Integer> detachmentBattleLosses = new EnumMap<>(Side.class);
    private final Map<Side, Integer> volunteerLosses = new EnumMap<>(Side.class);

    public GameState(Scenario s, long seed) {
        scenario = s; rng = new Rng(seed);
        for (NodeDef n : s.network().nodes().values()) nodes.put(n.id(), new NodeState(n.id(), n.localCapacity(), n.will()));
        for (Column c : s.columns()) columns.put(c.id(), c.copy());
        for (Magazine m : s.magazines()) magazines.add(m.copy());
        for (Side x : Side.values()) reports.put(x, new LinkedHashMap<>());
    }
    private GameState(Scenario s) { scenario = s; for (Side x : Side.values()) reports.put(x, new LinkedHashMap<>()); }
    /** Deterministic detachment ids: a counter, never a clock or a hash. */
    public int nextDetachmentNumber(String parentId) {
        return detachmentCounters.merge(parentId, 1, Integer::sum);
    }
    public Set<String> usedSubcommanders() { return usedSubcommanders; }
    public Map<String, Integer> volunteerLastHalfDay() { return volunteerLastHalfDay; }
    public int prisonersTaken(Side s) { return prisonersTaken.getOrDefault(s, 0); }
    public int volunteersRaised(Side s) { return volunteersRaised.getOrDefault(s, 0); }
    public int detachmentsCreated(Side s) { return detachmentsCreated.getOrDefault(s, 0); }
    public int detachmentBattleLosses(Side s) { return detachmentBattleLosses.getOrDefault(s, 0); }
    public int volunteerLosses(Side s) { return volunteerLosses.getOrDefault(s, 0); }
    void addPrisoners(Side s, int n) { prisonersTaken.merge(s, n, Integer::sum); }
    void addVolunteersRaised(Side s, int n) { volunteersRaised.merge(s, n, Integer::sum); }
    void addDetachmentCreated(Side s) { detachmentsCreated.merge(s, 1, Integer::sum); }
    void addDetachmentBattleLosses(Side s, int n) { detachmentBattleLosses.merge(s, n, Integer::sum); }
    void addVolunteerLosses(Side s, int n) { volunteerLosses.merge(s, n, Integer::sum); }
    public Scenario scenario() { return scenario; }
    public Network network() { return scenario.network(); }
    public Params params() { return scenario.params(); }
    public Doctrine doctrine(Side s) { return scenario.doctrine(s); }
    public Rng rng() { return rng; }
    public int halfDaysElapsed() { return halfDaysElapsed; }
    public void setHalfDaysElapsed(int h) { halfDaysElapsed = h; }
    public LocalDate date() { return params().startDate().plusDays(halfDaysElapsed / 2); }
    public int turn() { return halfDaysElapsed / 4 + 1; }
    public int halfDayInTurn() { return halfDaysElapsed % 4; }
    public int halfDaysRemainingInTurn() { return 4 - halfDaysElapsed % 4; }
    public boolean finished() { return date().isAfter(params().endDate()); }
    public Map<String, Column> columns() { return columns; }
    public Column column(String id) { return columns.get(id); }
    public List<Magazine> magazines() { return magazines; }
    public Map<String, NodeState> nodes() { return nodes; }
    public Map<Side, Map<String, Report>> reports() { return reports; }
    public Set<String> arrivedReinforcements() { return arrivedReinforcements; }
    public Set<String> seaStarted() { return seaStarted; }
    public List<GameEvent> log() { return log; }
    public GameState copy() {
        GameState s = new GameState(scenario);
        s.rng = rng.copy(); s.halfDaysElapsed = halfDaysElapsed;
        for (Column c : columns.values()) s.columns.put(c.id(), c.copy());
        for (Magazine m : magazines) s.magazines.add(m.copy());
        for (NodeState n : nodes.values()) s.nodes.put(n.nodeId(), n.copy());
        for (Side x : Side.values()) s.reports.get(x).putAll(reports.get(x));
        s.arrivedReinforcements.addAll(arrivedReinforcements); s.seaStarted.addAll(seaStarted);
        s.log.addAll(log); s.detachmentCounters.putAll(detachmentCounters);
        s.usedSubcommanders.addAll(usedSubcommanders);
        s.volunteerLastHalfDay.putAll(volunteerLastHalfDay);
        s.prisonersTaken.putAll(prisonersTaken); s.volunteersRaised.putAll(volunteersRaised);
        s.detachmentsCreated.putAll(detachmentsCreated);
        s.detachmentBattleLosses.putAll(detachmentBattleLosses);
        s.volunteerLosses.putAll(volunteerLosses); return s;
    }
}
