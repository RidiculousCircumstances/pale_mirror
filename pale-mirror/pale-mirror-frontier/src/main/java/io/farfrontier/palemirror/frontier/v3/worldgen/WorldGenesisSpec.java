package io.farfrontier.palemirror.frontier.v3.worldgen;

import io.farfrontier.palemirror.frontier.v3.model.BlockPosition;
import java.util.*;

/** Producer-declared genesis owners and finite preparation policy, persisted through the ruleset digest. */
public record WorldGenesisSpec(Provider provider, Worksites worksites, List<BlockPosition> hiveAnchors,
                               Optional<NaturalPreparation> natural, int streetExtent, OptionalInt foundingResidents) {
    public WorldGenesisSpec(Provider provider, Worksites worksites, List<BlockPosition> hiveAnchors,
                            Optional<NaturalPreparation> natural, int streetExtent) {
        this(provider, worksites, hiveAnchors, natural, streetExtent, OptionalInt.empty());
    }
    public WorldGenesisSpec(Provider provider,Worksites worksites,List<BlockPosition> hiveAnchors,Optional<NaturalPreparation> natural) {
        this(provider,worksites,hiveAnchors,natural,io.farfrontier.palemirror.frontier.v3.model.SettlementLayoutRules.standard().streetExtent());
    }
    public enum Provider {
        AUTHORED_GRAYBOX(1), NATURAL_NOISE(2);
        private final int tag;Provider(int tag){this.tag=tag;}public int wireTag(){return tag;}
    }
    public enum Worksites {
        AUTHORED_GRAYBOX(1), ECONOMIC_DEVELOPMENT(2);
        private final int tag;Worksites(int tag){this.tag=tag;}public int wireTag(){return tag;}
    }
    public record NaturalPreparation(long seed, int settlementSurveyRadius, int hiveSurveyRadius,
                                     int routeCorridorHalfWidth, int maximumChunks, int depthBelowGround, int landParcelChunks,
                                     InitialSitePreparation sitePreparation, List<NaturalSettlementNetwork.Link> connections) {
        public NaturalPreparation(long seed,int settlementSurveyRadius,int hiveSurveyRadius,int routeCorridorHalfWidth,
                int maximumChunks,int depthBelowGround,int landParcelChunks,InitialSitePreparation sitePreparation) {
            this(seed,settlementSurveyRadius,hiveSurveyRadius,routeCorridorHalfWidth,maximumChunks,depthBelowGround,
                    landParcelChunks,sitePreparation,List.of());
        }
        public NaturalPreparation(long seed,int settlementSurveyRadius,int hiveSurveyRadius,int routeCorridorHalfWidth,
                int maximumChunks,int depthBelowGround) {
            this(seed,settlementSurveyRadius,hiveSurveyRadius,routeCorridorHalfWidth,maximumChunks,depthBelowGround,4,InitialSitePreparation.NONE);
        }
        public NaturalPreparation(long seed,int settlementSurveyRadius,int hiveSurveyRadius,int routeCorridorHalfWidth,
                int maximumChunks,int depthBelowGround,int landParcelChunks) {
            this(seed,settlementSurveyRadius,hiveSurveyRadius,routeCorridorHalfWidth,maximumChunks,depthBelowGround,landParcelChunks,InitialSitePreparation.NONE);
        }
        public NaturalPreparation {
            Objects.requireNonNull(sitePreparation); connections=List.copyOf(connections);
            if(landParcelChunks<1 || landParcelChunks>16 || settlementSurveyRadius<64 || settlementSurveyRadius>512 || hiveSurveyRadius<32 || hiveSurveyRadius>128
                    || routeCorridorHalfWidth<16 || routeCorridorHalfWidth>128 || depthBelowGround<4 || depthBelowGround>64 || maximumChunks<16 || maximumChunks>SurveyedTerrain.MAX_TILES)
                throw new IllegalArgumentException("invalid bounded natural genesis preparation policy");
        }
        public String canonicalText() {
            return seed+":"+settlementSurveyRadius+":"+hiveSurveyRadius+":"+routeCorridorHalfWidth+":"+maximumChunks
                    +":"+depthBelowGround+":"+landParcelChunks+":"+sitePreparation.canonicalText()
                    +(connections.isEmpty()?"":":connections="+connections);
        }
        public List<NaturalSettlementNetwork.Link> connections(int settlements) {
            return NaturalSettlementNetwork.validate(settlements, connections);
        }
    }
    private static final WorldGenesisSpec GRAYBOX=new WorldGenesisSpec(Provider.AUTHORED_GRAYBOX,Worksites.AUTHORED_GRAYBOX,
            List.of(new BlockPosition(-420,0,420),new BlockPosition(420,0,420)),Optional.empty());
    /** The historical profile producer declares this exact owner tuple; it does not inspect profile fields. */
    public static WorldGenesisSpec authoredGraybox() { return GRAYBOX; }
    public InitialSitePreparation sitePreparation() {return natural.map(NaturalPreparation::sitePreparation).orElse(InitialSitePreparation.NONE);}
    public WorldGenesisSpec {
        Objects.requireNonNull(provider);Objects.requireNonNull(worksites);Objects.requireNonNull(natural);hiveAnchors=List.copyOf(hiveAnchors);
        Objects.requireNonNull(foundingResidents).ifPresent(count -> {
            if (count < 20 || count > 40) throw new IllegalArgumentException("founding population outside bootstrap range");
        });
        if(streetExtent<32 || streetExtent>160)throw new IllegalArgumentException("invalid initial street extent");
        if(hiveAnchors.size()!=2 || hiveAnchors.stream().distinct().count()!=2 || hiveAnchors.stream().anyMatch(p->p.y()!=0))
            throw new IllegalArgumentException("genesis requires two distinct explicit horizontal hive anchors");
        boolean valid=switch(provider) {
            case AUTHORED_GRAYBOX -> worksites==Worksites.AUTHORED_GRAYBOX && natural.isEmpty();
            case NATURAL_NOISE -> worksites==Worksites.ECONOMIC_DEVELOPMENT && natural.isPresent();
        };
        if(!valid)throw new IllegalArgumentException("missing or mismatched genesis owner/schema tuple");
    }
    public String canonicalText() { return provider.wireTag()+":"+worksites.wireTag()+":"+hiveAnchors+":"+natural.map(NaturalPreparation::canonicalText)+":streetExtent="+streetExtent
            +(foundingResidents.isPresent() ? ":foundingResidents="+foundingResidents.getAsInt() : ""); }
}
