package io.farfrontier.palemirror.frontier.v3.model.supply;

import java.util.*;

/** The people and recipes of one captured basis, numbered once. A speculative schedule asks about every courier for
 * every trip and copies its bookings with every branch; with numbers it reads and clones plain arrays instead of
 * looking the same names up again. Holds only constants of the basis, so all branches share it. */
final class ScheduleCrew {
    /** Eligible people of one process with the work each may give it, the least versatile first. */
    record Staff(int[] people, long[] capacity) { }

    final String[] names;
    private final Map<String, Integer> numbers = new HashMap<>();
    /** Work left to anyone at the start; nothing for a person outside the captured labour. */
    final long[] labour;
    /** Absences in order and without overlaps. */
    final List<List<ProductionChainAllocation.Absence>> absences;
    private final String[] occupation;
    private final long[] occupiedUntil;
    final int[] couriers;
    final LocalHaul.Courier[] courier;
    /** The least of a courier's own budget and the captured labour. */
    final long[] courierBudget;
    private final int[] versatility;
    private final Map<String, List<SupplyPlanner.Process>> producers = new HashMap<>();
    private final Map<SupplyPlanner.Process, Staff> staff = new IdentityHashMap<>();

    ScheduleCrew(ProductionChainAllocation.Basis basis) {
        var people = new TreeSet<>(basis.labour().keySet());
        for (var process : basis.processes()) {
            people.addAll(process.labourCapacity().keySet());
            producers.computeIfAbsent(process.product(), ignored -> new ArrayList<>()).add(process);
        }
        basis.haul().ifPresent(haul -> { people.addAll(haul.couriers().keySet()); people.addAll(haul.busyUntil().keySet()); });
        names = people.toArray(String[]::new);
        labour = new long[names.length]; occupation = new String[names.length]; occupiedUntil = new long[names.length];
        versatility = new int[names.length];
        var absent = new ArrayList<List<ProductionChainAllocation.Absence>>(names.length);
        for (int person = 0; person < names.length; person++) {
            String name = names[person];
            numbers.put(name, person);
            labour[person] = basis.labour().getOrDefault(name, 0L);
            absent.add(LabourCalendar.union(basis.absences().getOrDefault(name, List.of())));
            var occupied = basis.haul().map(haul -> haul.sourceOccupations().get(name)).orElse(null);
            if (occupied != null) { occupation[person] = occupied.process(); occupiedUntil[person] = occupied.availableAt(); }
        }
        absences = List.copyOf(absent);
        for (var process : basis.processes()) for (var name : process.labourCapacity().keySet()) versatility[number(name)]++;
        var carriers = basis.haul().map(LocalHaul::couriers).orElse(Map.of());
        couriers = new int[carriers.size()]; courier = new LocalHaul.Courier[couriers.length]; courierBudget = new long[couriers.length];
        int next = 0;
        for (var entry : carriers.entrySet()) {
            couriers[next] = number(entry.getKey()); courier[next] = entry.getValue();
            courierBudget[next++] = Math.min(entry.getValue().budget(), basis.labour().getOrDefault(entry.getKey(), Long.MAX_VALUE));
        }
    }
    int number(String name) { return numbers.get(name); }
    List<SupplyPlanner.Process> producers(String item) { return producers.getOrDefault(item, List.of()); }
    /** Another duty waits for the captured end of a source visit; the visit itself goes on. */
    long ready(int person, long booked, String process) {
        return occupation[person] != null && !occupation[person].equals(process) ? Math.max(booked, occupiedUntil[person]) : booked;
    }
    Staff staff(SupplyPlanner.Process process) {
        return staff.computeIfAbsent(process, value -> staff(value, value.labourCapacity().keySet()));
    }
    Staff staff(SupplyPlanner.Process process, Set<String> eligible) {
        // Numbers follow the order of names, so they settle a tie exactly as the names do.
        int[] people = eligible.stream().map(this::number).sorted(Comparator.<Integer>comparingInt(person -> versatility[person])
                .thenComparing(Comparator.naturalOrder())).mapToInt(Integer::intValue).toArray();
        return new Staff(people, Arrays.stream(people).mapToLong(person -> process.labourCapacity().get(names[person])).toArray());
    }
}
