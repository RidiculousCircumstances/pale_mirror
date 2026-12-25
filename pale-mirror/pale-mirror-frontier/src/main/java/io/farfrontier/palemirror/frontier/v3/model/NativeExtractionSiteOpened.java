package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionOrigin;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianAccessReceipt;
import java.util.*;

/** Survey-backed admission only: no block, stock, worker or completed work is issued. */
public record NativeExtractionSiteOpened(Operation operation,long expectedSiteRevision,SubjectId siteId, SubjectId home, ExtractionOrigin.Surveyed origin,
        long landRevision,String planSha256, Set<SubjectId> areas, SubjectId departureFacility,SurfaceAnchor departure, PedestrianAccessReceipt access) implements FrontierPayload {
    public enum Operation {
        DECLARE(1),APPEND_FACE(2);
        private final int tag;Operation(int tag){this.tag=tag;}public int wireTag(){return tag;}
        public static Operation require(int tag){return switch(tag){case 1->DECLARE;case 2->APPEND_FACE;default->throw new IllegalArgumentException("unknown native site admission kind");};}
    }
    public NativeExtractionSiteOpened {
        Objects.requireNonNull(operation);
        if(operation==Operation.DECLARE?expectedSiteRevision!=0:expectedSiteRevision<1)throw new IllegalArgumentException("native site admission has a foreign predecessor");
        Objects.requireNonNull(siteId); Objects.requireNonNull(home); Objects.requireNonNull(origin);
        areas = Set.copyOf(areas); Objects.requireNonNull(departureFacility);Objects.requireNonNull(departure); Objects.requireNonNull(access);
        if(planSha256==null || !planSha256.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("native admission lacks selected geometry proof");
        if (landRevision < 0 || areas.isEmpty() || areas.size() > 16) throw new IllegalArgumentException("invalid native mine admission");
    }
    @Override public String type() { return "frontier.native_extraction_site_opened.v1"; }
}
