package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.List;

/** Composition root only. Families supply readiness; the selector owns permission/priority decisions. */
public final class ResidentWorkComposition {
    public static final ResidentWorkSelection SELECTION = create(List.of(
            new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind(){return ResidentWorkKind.MEDICAL;}
                public HumanCapability capability(){return HumanCapability.MEDICINE;}
                public boolean available(FrontierWorldState state,ResidentProfile resident,long tick){return ClinicalCareProcess.availableWork(state,resident);}
                public java.util.Optional<Read> read(FrontierWorldState state,ResidentProfile resident,long tick) {
                    return java.util.Optional.of(ClinicalWorkAvailability.read(state,resident,tick));
                }
            },new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.GUARD; }
                public HumanCapability capability() { return HumanCapability.SECURITY; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return GuardWorkProcess.availableWork(state, resident, tick);
                }
                public java.util.Optional<Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return java.util.Optional.of(GuardWorkAvailability.read(state, resident, tick));
                }
            }, new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.AGRICULTURE; }
                public HumanCapability capability() { return HumanCapability.AGRICULTURE; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ResourceSiteHarvestPlanning.availableWork(state, resident, tick);
                }
                public java.util.Optional<Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ResourceSiteHarvestPlanning.readAvailability(state, resident, tick);
                }
            }, new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.PRODUCTION; }
                public HumanCapability capability() { return HumanCapability.INDUSTRY; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ProductionWorkAvailability.available(state, resident, tick);
                }
                public java.util.Optional<Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ProductionWorkAvailability.read(state, resident, tick);
                }
                public ReadCalculation prepareRead(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ProductionWorkAvailability.prepare(state, resident, tick);
                }
            }, new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.LOGISTICS; }
                public HumanCapability capability() { return HumanCapability.LOGISTICS; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return GoodsShipmentPlanning.availableWork(state, resident, tick) || ResourceHaulingPolicy.available(state, resident, tick);
                }
                public ReadCalculation prepareRead(FrontierWorldState state, ResidentProfile resident, long tick) {
                    var shipping = GoodsShipmentAvailability.prepare(state, resident, tick);
                    return new ReadCalculation() {
                        private ReadCalculation dining;
                        private ReadCalculation consolidation;
                        private ReadCalculation raw;
                        private java.util.Optional<Read> result = java.util.Optional.empty();
                        private boolean done;
                        public boolean advance(io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget budget) {
                            if(done)return true;
                            if(dining==null) {
                                if(!shipping.advance(budget))return false;
                                var delivery=shipping.result().orElseThrow();
                                if(delivery.available()){result=java.util.Optional.of(delivery);done=true;return true;}
                                dining=DiningStorageAvailability.prepare(state,resident,tick);
                            }
                            if(consolidation==null) {
                                if(!dining.advance(budget))return false;
                                var food=dining.result().orElseThrow();
                                if(food.available()){result=java.util.Optional.of(food);done=true;return true;}
                                consolidation=StorageConsolidationAvailability.prepare(state,resident,tick);
                            }
                            if(raw==null) {
                                if(!consolidation.advance(budget))return false;
                                var storage=consolidation.result().orElseThrow();
                                if(storage.available()){result=java.util.Optional.of(storage);done=true;return true;}
                                raw=RawHaulAvailability.prepare(state,resident,tick);
                            }
                            if(!raw.advance(budget))return false;
                            result=raw.result().filter(Read::available);done=true;return true;
                        }
                        public java.util.Optional<Read> result() {
                            if(!done)throw new IllegalStateException("logistics opportunity inquiry is not complete");
                            // One ready branch proves the disjunction. Other local
                            // hauling families still need their own refusal proofs.
                            return result;
                        }
                    };
                }
            }, new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.EXTRACTION; }
                public HumanCapability capability() { return HumanCapability.EXTRACTION; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ExtractionWorkPlanning.availableWork(state, resident, tick);
                }
            }, new ResidentWorkAvailabilityPort() {
                public ResidentWorkKind kind() { return ResidentWorkKind.FORESTRY; }
                public HumanCapability capability() { return HumanCapability.EXTRACTION; }
                public boolean available(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return ForestryWorkPlanning.availableWork(state, resident, tick);
                }
                public java.util.Optional<Read> read(FrontierWorldState state, ResidentProfile resident, long tick) {
                    return java.util.Optional.of(ForestryWorkPlanning.read(state, resident, tick));
                }
            }));
    private ResidentWorkComposition() { }
    private static ResidentWorkSelection create(List<ResidentWorkAvailabilityPort> ports) {
        var registered = ports.stream().map(ResidentWorkAvailabilityPort::kind)
                .collect(java.util.stream.Collectors.toSet());
        if (!registered.equals(java.util.EnumSet.allOf(ResidentWorkKind.class)))
            throw new IllegalArgumentException("every enabled work kind must have one family-owned opportunity port");
        return new ResidentWorkSelection(ports);
    }
}
