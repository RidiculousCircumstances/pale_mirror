package io.farfrontier.palemirror.frontier.v3.model;

/** Pure effective-stat calculation. It neither selects jobs nor accrues work. */
public final class ResidentWorkStatistics {
    private ResidentWorkStatistics() { }
    /** What is left of a speed when the worker is tired. Forecasts always count a rested one. */
    public static int slowed(int speedPermille, int fitnessPermille) { return Math.max(1, Math.toIntExact((long) speedPermille * fitnessPermille / 1_000L)); }
    public static int speedPermille(ResidentProfile resident, WorkCatalog.Definition operation, WorkCatalog catalog) {
        long speed = catalog.baseSpeedPermille() + (long) resident.capability(operation.capability()) * catalog.skillGainPermille();
        for (var modifier : resident.characteristics().workModifiers().modifiers().values()) {
            if (modifier.capability() == operation.capability())
                speed = Math.multiplyExact(speed, modifier.factorPermille()) / 1_000L;
        }
        return (int) Math.clamp(speed, catalog.minSpeedPermille(), catalog.maxSpeedPermille());
    }
}
