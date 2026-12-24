package io.farfrontier.palemirror.frontier.v3.simulation;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Resident-time weights are additive. Daily percentages are never averaged. */
record EconomicWindow(String settlement, long firstDay, long lastDay, long fromTick, long endExclusive,
        long residentTicks, long hungryTicks, long zeroSatietyTicks, long grantedTicks, long handoffTicks, long unassignedTicks, long meals,
        double hungryShare, double zeroSatietyShare) {

    private record Day(String town, long index, long start, long end, long population, long people, long granted,
            long hungry, long empty, long handoff, long unassigned, long meals) {
        static Day parse(String row) {
            var v = row.split(",", -1);
            if (v.length != 21) throw new IllegalArgumentException("unexpected workshop accounting schema");
            var day = new Day(v[0], Long.parseLong(v[1]), Long.parseLong(v[2]), Long.parseLong(v[3]), Long.parseLong(v[4]),
                    Long.parseLong(v[5]), Long.parseLong(v[6]), Long.parseLong(v[7]), Long.parseLong(v[8]),
                    Long.parseLong(v[19]), Long.parseLong(v[20]), Long.parseLong(v[13]));
            if (day.town.isBlank() || day.population < 1 || day.start < 0 || day.end <= day.start
                    || day.people != Math.multiplyExact(day.population, day.end - day.start)
                    || day.granted < 0 || day.handoff < 0 || day.unassigned < 0
                    || Math.addExact(Math.addExact(day.granted, day.handoff), day.unassigned) != day.people
                    || day.empty < 0 || day.hungry < day.empty
                    || day.hungry > day.people || day.meals < 0)
                throw new IllegalArgumentException("inconsistent resident measurements on " + day.index);
            return day;
        }
    }

    static List<EconomicWindow> summarize(Path file, long end, long length) throws IOException {
        var days = new ArrayList<Day>();
        try (var input = Files.newBufferedReader(file)) {
            if (!WorkshopDays.HEADER.stripTrailing().equals(input.readLine()))
                throw new IllegalArgumentException("unknown calendar columns");
            String line;
            while ((line = input.readLine()) != null) {
                var day = Day.parse(line);
                if (day.index != days.size() + 1L || day.start != days.size() * length
                        || day.end != Math.min(end, Math.addExact(day.start, length))
                        || !days.isEmpty() && !day.town.equals(days.getFirst().town))
                    throw new IllegalArgumentException("calendar gap, overlap or town change");
                days.add(day);
            }
        }
        if (days.isEmpty() || days.getLast().end != end)
            throw new IllegalArgumentException("calendar does not cover the measured window");
        var result = new ArrayList<EconomicWindow>();
        result.add(total(days.subList(0, 1)));
        for (int day = 0; day < days.size(); day += 10)
            if (day != 0 || days.size() > 1) result.add(total(days.subList(day, Math.min(day + 10, days.size()))));
        return result;
    }

    private static EconomicWindow total(List<Day> days) {
        var first = days.getFirst();
        var last = days.getLast();
        long ticks = 0, hungry = 0, empty = 0, granted = 0, handoff = 0, unassigned = 0, meals = 0;
        for (var day : days) {
            ticks = Math.addExact(ticks, day.people);
            hungry = Math.addExact(hungry, day.hungry);
            empty = Math.addExact(empty, day.empty);
            granted = Math.addExact(granted, day.granted);
            handoff = Math.addExact(handoff, day.handoff);
            unassigned = Math.addExact(unassigned, day.unassigned);
            meals = Math.addExact(meals, day.meals);
        }
        return new EconomicWindow(first.town, first.index, last.index, first.start, last.end, ticks,
                hungry, empty, granted, handoff, unassigned, meals, (double) hungry / ticks, (double) empty / ticks);
    }
}
