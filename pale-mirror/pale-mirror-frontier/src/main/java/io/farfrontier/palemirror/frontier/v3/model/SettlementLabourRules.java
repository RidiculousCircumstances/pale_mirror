package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.work.WorkRules;
import java.util.*;

/** Hashed staffing balance. Capability and executable work semantics belong to each family. */
public record SettlementLabourRules(Map<ResidentWorkKind, Entry> entries, boolean crewsFollowWork, Optional<WorkRules> commonWork, boolean equipsWholeCrew) {
    public SettlementLabourRules(Map<ResidentWorkKind, Entry> entries) { this(entries, false, Optional.empty(), false); }
    public record Entry(int targetWorkers, int minimumLocalStaff, int priority) {
        public Entry {
            if (targetWorkers < 1 || targetWorkers > ResidentWorkPermissions.MAX_WORKERS_PER_KIND
                    || minimumLocalStaff < 0 || minimumLocalStaff > targetWorkers || priority < 1 || priority > 255)
                throw new IllegalArgumentException("invalid staffing target, reserve or priority");
        }
    }
    public SettlementLabourRules {
        entries = Map.copyOf(entries);
        Objects.requireNonNull(commonWork);
        if (!entries.keySet().containsAll(EnumSet.of(ResidentWorkKind.AGRICULTURE, ResidentWorkKind.PRODUCTION, ResidentWorkKind.LOGISTICS)))
            throw new IllegalArgumentException("staffing rules must name every baseline work kind");
    }
    public static SettlementLabourRules initial() {
        return new SettlementLabourRules(Map.of(
                ResidentWorkKind.AGRICULTURE, new Entry(3, 1, 1),
                ResidentWorkKind.PRODUCTION, new Entry(2, 1, 1),
                ResidentWorkKind.LOGISTICS, new Entry(64, 0, 4)));
    }
    public String canonicalText() {
        return entries.entrySet().stream().sorted(Comparator.comparingInt(value -> value.getKey().wireTag()))
                .map(value -> value.getKey().wireTag() + ":" + value.getValue().targetWorkers() + ":"
                        + value.getValue().minimumLocalStaff() + ":" + value.getValue().priority())
                .collect(java.util.stream.Collectors.joining(";")) + (crewsFollowWork ? "|crewsFollowWork" : "")
                + commonWork.map(value -> "|" + value.canonicalText()).orElse("") + (equipsWholeCrew ? "|equipsWholeCrew" : "");
    }
    /** Hands already in a field count towards the work still standing there. Without this every review
     * that finds one ripe cell adds another farmer to those who are about to cut it. */
    public SettlementLabourRules followingWork() { return new SettlementLabourRules(entries, true, commonWork, equipsWholeCrew); }
    /** Residents choose from one list of open work. Without this rule each trade picks its own worker. */
    public SettlementLabourRules choosingWork(WorkRules rules) { return new SettlementLabourRules(entries, crewsFollowWork, Optional.of(rules), equipsWholeCrew); }
    /** Tools are kept ready for as many hands as staffing really calls to the field. Otherwise half of the crew
     * finds only worn tools, and the ripe crop stands while the smith has no order. */
    public SettlementLabourRules equippingWholeCrew() { return new SettlementLabourRules(entries, crewsFollowWork, commonWork, true); }
    /** The part of a working day in which a crew should clear what is ready. */
    public long crewTicks(long dailyWork) { return Math.max(1, crewsFollowWork ? dailyWork / 2 : dailyWork); }
    private static final int STANDING_HANDS = 2, ITEMS_PER_HAND = 32;
    /** Hands worth equipping for this many missing logs or minerals. The trip takes most of the time, so one person
     * brings about 25 a shift. Older rules equip everyone the staffing limit allows. */
    public int equippedHands(ResidentWorkKind kind, long missing) {
        int limit = entries.get(kind).targetWorkers();
        return crewsFollowWork ? Math.toIntExact(Math.min(limit, Math.max(STANDING_HANDS, Math.ceilDiv(Math.max(0, missing), ITEMS_PER_HAND)))) : limit;
    }
    public SettlementLabourRules limiting(ResidentWorkKind kind, int workers) {
        var next = new EnumMap<ResidentWorkKind, Entry>(entries);
        var old = Objects.requireNonNull(next.get(kind), "undeclared staffing family");
        next.put(kind, new Entry(workers, Math.min(old.minimumLocalStaff(), workers), old.priority()));
        return new SettlementLabourRules(next, crewsFollowWork, commonWork, equipsWholeCrew);
    }
    /** Optional content families must be declared explicitly by the selecting profile. */
    public SettlementLabourRules with(ResidentWorkKind kind, Entry entry) {
        var next = new EnumMap<ResidentWorkKind, Entry>(ResidentWorkKind.class); next.putAll(entries);
        if (next.putIfAbsent(Objects.requireNonNull(kind), Objects.requireNonNull(entry)) != null)
            throw new IllegalArgumentException("duplicate staffing family");
        return new SettlementLabourRules(next, crewsFollowWork, commonWork, equipsWholeCrew);
    }
}
