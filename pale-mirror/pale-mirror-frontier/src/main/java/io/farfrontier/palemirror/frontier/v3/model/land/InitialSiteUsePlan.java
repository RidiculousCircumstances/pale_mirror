package io.farfrontier.palemirror.frontier.v3.model.land;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState;
import io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec;
import java.util.*;

/** Complete declared initial-land ownership. Knowledge never supplies a grant or a completed field. */
public final class InitialSiteUsePlan {
    private interface Owner {SiteUseState initial(FrontierBootstrap b,ResourceSiteState fields,ExtractionSiteState extraction);}
    private static final Map<WorldGenesisSpec.Worksites,Owner> OWNERS=Map.of(
            WorldGenesisSpec.Worksites.AUTHORED_GRAYBOX,GrayboxSiteUsePlan::initial,
            WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT,NaturalSiteUsePlan::initial);
    static {if(!OWNERS.keySet().equals(EnumSet.allOf(WorldGenesisSpec.Worksites.class)))throw new ExceptionInInitializerError("incomplete initial land owners");}
    public static SiteUseState initial(FrontierBootstrap b,ResourceSiteState fields,ExtractionSiteState extraction) {
        return OWNERS.get(b.ruleset().genesis().worksites()).initial(b,fields,extraction);
    }
    private InitialSiteUsePlan() { }
}
