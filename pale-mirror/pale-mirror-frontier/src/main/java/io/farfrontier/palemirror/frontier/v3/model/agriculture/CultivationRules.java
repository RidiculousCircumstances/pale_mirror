package io.farfrontier.palemirror.frontier.v3.model.agriculture;

/** Economic adjustment cadence and graybox development limits, not crop physics. */
public record CultivationRules(int stableDemandDays, int areaDeadbandPermille, int maximumNewCells,
                              int searchRadius, int maximumFields, int maximumCells, boolean keepsFieldSown, boolean openSky) {
    /** A town of thirty keeps some eight hundred cells sown. */
    public static final int CELLS_PER_RESIDENT = 27;
    public CultivationRules(int stableDemandDays, int areaDeadbandPermille, int maximumNewCells,
            int searchRadius, int maximumFields, int maximumCells) {
        this(stableDemandDays, areaDeadbandPermille, maximumNewCells, searchRadius, maximumFields, maximumCells, false, false);
    }
    public CultivationRules {
        if (stableDemandDays < 1 || areaDeadbandPermille < 0 || areaDeadbandPermille > 1000
                || maximumNewCells < 1 || searchRadius < 1 || searchRadius > 128
                || maximumFields < 1 || maximumFields > 16 || maximumCells < maximumNewCells || maximumCells > 4096)
            throw new IllegalArgumentException("invalid cultivation development policy");
    }
    public static CultivationRules graybox() { return new CultivationRules(2, 100, 64, 64, 4, 1024); }
    /** Developed land stays sown while its crop is used at all. Sizing each sowing by today's stock answers a full
     * store with bare soil, and the gap shows only a growth period later. Ripe grain waits in the field unharmed,
     * and only what is needed is harvested. */
    public CultivationRules keepingFieldSown() {
        return new CultivationRules(stableDemandDays, areaDeadbandPermille, maximumNewCells, searchRadius, maximumFields, maximumCells, true, openSky);
    }
    /** No field under a tree's crown; trees on the land by the farm are felled first and not set again. */
    public CultivationRules underOpenSky() {
        return new CultivationRules(stableDemandDays, areaDeadbandPermille, maximumNewCells, searchRadius, maximumFields, maximumCells, keepsFieldSown, true);
    }
    public String canonicalText() {
        return stableDemandDays + ":" + areaDeadbandPermille + ":" + maximumNewCells + ":" + searchRadius
                + ":" + maximumFields + ":" + maximumCells + (keepsFieldSown ? ":keepsFieldSown" : "") + (openSky ? ":openSky" : "");
    }
}
