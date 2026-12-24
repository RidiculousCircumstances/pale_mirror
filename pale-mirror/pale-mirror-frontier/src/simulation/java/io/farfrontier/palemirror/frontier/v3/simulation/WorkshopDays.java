package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** Read-only end-of-tick census. Each sample covers [tick,tick+1). A charge
 * changes the household only when its food debit has been acknowledged. */
final class WorkshopDays {
    private static final class Life {
        long hungerStart = -1;
        long emptyStart = -1;
        long lastMeals;
        long previousEdge;
        int metabolism;
    }

    private final WorkshopMap map;
    private final List<SubjectId> roster;
    private final Map<SubjectId, Life> history = new TreeMap<>();
    static final String HEADER = "town,day,fromTick,toExclusive,population,residentTicks,grantedTicks,"
            + "hungryTicks,zeroSatietyTicks,hungryShare,zeroSatietyShare,longestHungerSoFar,longestEmptySoFar,"
            + "meals,totalWheat,totalBread,totalOakLogs,totalOakPlanks,activeGrantsEnd,handoffTicks,unassignedTicks,loavesReleased,satietyAtClose,starvationAtClose,affectedAtClose\n";
    private final StringBuilder days = new StringBuilder(HEADER);
    private long start;
    private long end;
    private long personTicks;
    private long occupied;
    private long handoff;
    private long unassigned;
    private long hungry;
    private long empty;
    private long longest;
    private long longestEmpty;
    private long meals;
    private int active;
    private boolean pending;
    private ResourceStockState lastStock;
    private WorkshopHousehold household;
    private long openingBreadOutput;

    WorkshopDays(WorkshopMap map) {
        this.map = map;
        roster = map.living.stream().map(ResidentProfile::id).sorted().toList();
        for (var subject : roster) history.put(subject, new Life());
    }

    void observe(long tick, WorkshopHousehold home, ResourceStockState resources) {
        if (end != tick) throw new IllegalStateException("census missed a tick");
        end = Math.incrementExact(tick);
        lastStock = resources;
        household = home;
        var life = map.rules.residentLife();
        active = 0;
        pending = false;
        for (var id : roster) {
            var resident = home.authority(id);
            var account = home.view().people().get(id);
            var prior = history.get(id);
            if (!resident.alive()) throw new UnsupportedOperationException("death requires a population boundary");
            personTicks++;
            // An open handoff fences both controllers, including the outgoing grant.
            if (resident.pending().isPresent()) {
                pending = true;
                handoff++;
            } else if (resident.current().isPresent()) active++;
            else unassigned++;
            var level = account.nutrition();
            if (tick == 0 || level.lastEvaluatedTick() != prior.previousEdge) {
                prior.previousEdge = level.lastEvaluatedTick();
                prior.metabolism = resident.profile().orElseThrow().characteristics().effectiveMetabolismPermille(prior.previousEdge);
            }
            var reading = level.accrueThrough(tick, life, prior.metabolism);
            if (reading.wantsFood(life)) {
                if (prior.hungerStart < 0) prior.hungerStart = tick;
                hungry++;
                longest = Math.max(longest, end - prior.hungerStart);
            } else prior.hungerStart = -1;
            if (reading.satietyUnits() == 0) {
                if (prior.emptyStart < 0) prior.emptyStart = tick;
                empty++;
                longestEmpty = Math.max(longestEmpty, end - prior.emptyStart);
            } else prior.emptyStart = -1;
            if (account.mealsConsumed() < prior.lastMeals) throw new IllegalStateException("household consumption reversed");
            meals = Math.addExact(meals, account.mealsConsumed() - prior.lastMeals);
            prior.lastMeals = account.mealsConsumed();
        }
        occupied = Math.addExact(occupied, active);
        if (end % life.dayTicks() == 0) publish();
    }

    /** Driver has separately bounded this half-open segment by the next
     * command, crop stage, observation and household nutrition threshold. */
    void observeIdleUntil(long target, WorkshopHousehold household) {
        long span = target - end;
        long day = map.rules.residentLife().dayTicks();
        if (span < 1 || end == 0 || !idle() || target > household.due() || end / day != (target - 1) / day)
            throw new IllegalArgumentException("unproven idle nutrition interval");
        long elapsed = Math.multiplyExact(span, roster.size());
        personTicks = Math.addExact(personTicks, elapsed);
        unassigned = Math.addExact(unassigned, elapsed);
        for (var life : history.values()) {
            if (life.hungerStart >= 0) {
                hungry += span;
                longest = Math.max(longest, target - life.hungerStart);
            }
            if (life.emptyStart >= 0) {
                empty += span;
                longestEmpty = Math.max(longestEmpty, target - life.emptyStart);
            }
        }
        end = target;
        if (end % day == 0) publish();
    }

    boolean idle() { return active == 0 && !pending && household != null && !household.requiresTick(); }

    private int balance(String kind) { return lastStock.resources().totalQuantity(map.home, kind); }

    private void publish() {
        if (end <= start) return;
        appendDay(days);
        openingBreadOutput = household.book.produced(FoodCatalog.BREAD);
        start = end;
        personTicks = occupied = handoff = unassigned = hungry = empty = meals = 0;
    }

    private StringBuilder appendDay(StringBuilder target) {
        if (occupied + handoff + unassigned != personTicks)
            throw new IllegalStateException("authority time does not close");
        long satiety = 0, severity = 0;
        int affected = 0;
        long boundary = end - 1;
        var rules = map.rules.residentLife();
        for (var member : roster) {
            var row = household.view().people().get(member);
            int rate = household.authority(member).profile().orElseThrow().characteristics().effectiveMetabolismPermille(boundary);
            var reading = row.nutrition().accrueThrough(boundary, rules, rate);
            var hunger = row.starvation().integrateThrough(row.nutrition(), boundary, rules, rate);
            satiety += reading.satietyUnits();
            severity += hunger.severityUnits();
            if (hunger.severityUnits() > 0) affected++;
        }
        long output = Math.subtractExact(household.book.produced(FoodCatalog.BREAD), openingBreadOutput);
        if (output < 0) throw new IllegalStateException("recorded bread output reversed");
        return target.append(map.home.value()).append(',').append(start / map.rules.residentLife().dayTicks() + 1)
                .append(',').append(start).append(',').append(end).append(',').append(roster.size())
                .append(',').append(personTicks).append(',').append(occupied).append(',').append(hungry).append(',').append(empty)
                .append(',').append((double) hungry / personTicks).append(',').append((double) empty / personTicks)
                .append(',').append(longest).append(',').append(longestEmpty).append(',').append(meals)
                .append(',').append(balance("minecraft:wheat")).append(',').append(balance(FoodCatalog.BREAD))
                .append(',').append(balance("minecraft:oak_log")).append(',').append(balance("minecraft:oak_planks"))
                .append(',').append(active).append(',').append(handoff).append(',').append(unassigned)
                .append(',').append(output).append(',').append(satiety).append(',').append(severity)
                .append(',').append(affected).append('\n');
    }

    String snapshot() {
        if (start == end) return days.toString();
        return appendDay(new StringBuilder(days)).toString();
    }

}
