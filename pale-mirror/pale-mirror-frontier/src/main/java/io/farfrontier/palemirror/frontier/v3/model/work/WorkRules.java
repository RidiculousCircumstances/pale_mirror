package io.farfrontier.palemirror.frontier.v3.model.work;

import io.farfrontier.palemirror.frontier.v3.model.land.LandPlots;

/** Balance of the common choice: how close a date makes work urgent, how long reserve work may wait,
 * how many field cells one farmer reserves at a time, how much a necessary trip to a station
 * brings along, in what plots new land is opened, how far around its buildings a town keeps the ground
 * free of husbandry, how far from its centre a new farm may be founded, whether a town is laid out as a village
 * along a main street on prepared ground, whether it starts from what its own site offers, and whether the forge
 * first serves the trade whose tools will last for the least of its planned work,
 * and whether raw work is dated by the stock that is left. */
public record WorkRules(long urgentTicks, long patienceTicks, int fieldShare, int tripLoad, int tripDeliveries, LandPlots.Rules plots, int townMargin, int farmReach,
        boolean village, boolean site, boolean scarceToolsFirst, boolean datesRawWork) {
    public WorkRules(long urgentTicks, long patienceTicks, int fieldShare, int tripLoad, int tripDeliveries, LandPlots.Rules plots, int townMargin, int farmReach) {
        this(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots, townMargin, farmReach, false, false, false, false);
    }
    public WorkRules asVillage() { return new WorkRules(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots, townMargin, farmReach, true, site, scarceToolsFirst, datesRawWork); }
    /** Fuel is chosen by the labour it costs at this very place. */
    public WorkRules readingSite() { return new WorkRules(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots, townMargin, farmReach, village, true, scarceToolsFirst, datesRawWork); }
    public WorkRules servingScarceTools() { return new WorkRules(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots, townMargin, farmReach, village, site, true, datesRawWork); }
    /** Raw work is due by the day its own stock runs out, so an empty store calls hands before a full one does. */
    public WorkRules datingRawWork() { return new WorkRules(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots, townMargin, farmReach, village, site, scarceToolsFirst, true); }
    public WorkRules onLevelFields(int walk) { return new WorkRules(urgentTicks, patienceTicks, fieldShare, tripLoad, tripDeliveries, plots.preferringLevel(walk), townMargin, farmReach, village, site, scarceToolsFirst, datesRawWork); }
    public WorkRules {
        java.util.Objects.requireNonNull(plots);
        if (urgentTicks < 0 || patienceTicks < 1 || fieldShare < 1 || tripLoad < 1 || tripLoad > 64 || tripDeliveries < 1 || tripDeliveries > 4 || townMargin < 0 || townMargin > 64 || farmReach < 64 || farmReach > 256) throw new IllegalArgumentException("invalid work choice rules");
    }
    public String canonicalText() { return "commonWork=" + urgentTicks + ":" + patienceTicks + ":" + fieldShare + ":" + tripLoad + ":" + tripDeliveries + ":" + plots.canonicalText() + ":town=" + townMargin + ":farm=" + farmReach + (village ? ":village" : "") + (site ? ":site" : "") + (scarceToolsFirst ? ":scarceTools" : "") + (datesRawWork ? ":rawDates" : ""); }
}
