package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;
import java.util.Optional;

/** Actor-local creation history. Its immutable source is distinct from the
 * current item, and survives snapshot compaction with the current resource state. */
public sealed interface ExactEquipmentOwnerRecord {
    record Initialized(WorldRegistration world,ExactEquipmentOrigin source,ExactEquipmentState initial) implements ExactEquipmentOwnerRecord {
        public Initialized {
            Objects.requireNonNull(world);Objects.requireNonNull(source);Objects.requireNonNull(initial);
            if(source instanceof ProducedEquipmentOrigin manufactured && !manufactured.authority().world().equals(world))
                throw new IllegalArgumentException("manufactured source belongs to another world registration");
            if (source instanceof ObservedEquipmentOrigin observed && !observed.registration().equals(world))
                throw new IllegalArgumentException("observed source belongs to another world registration");
            if(!initial.owner().world().equals(world.owner().world()) || !initial.owner().equals(source.owner(world.owner().world()))
                    || !initial.equals(ExactEquipmentState.fresh(initial.owner(),source.item(),initial.permittedUses())))
                throw new IllegalArgumentException("equipment initialization lost its complete fresh item/source or registered world");
        }
    }
    record Changed(ExactEquipmentChange change) implements ExactEquipmentOwnerRecord {
        public Changed {Objects.requireNonNull(change);}
    }
    /** Uninitialized is a loader phase, never a live resource or mutation permission. */
    record State(Optional<Initialized> declaration,Optional<ExactEquipmentState> equipment) {
        public State {
            Objects.requireNonNull(declaration);Objects.requireNonNull(equipment);
            if(declaration.isPresent()!=equipment.isPresent() || declaration.filter(value->
                    !value.initial().owner().equals(equipment.orElseThrow().owner())
                    || !value.initial().permittedUses().equals(equipment.orElseThrow().permittedUses())).isPresent())
                throw new IllegalArgumentException("equipment envelope lost its immutable declaration or current owner");
        }
        public static State empty(){return new State(Optional.empty(),Optional.empty());}
        public State apply(ExactEquipmentOwnerRecord event) {
            return switch(event) {
                case Initialized initialized -> {
                    if(declaration.isPresent())throw new IllegalArgumentException("equipment creation appeared twice in its journal");
                    yield new State(Optional.of(initialized),Optional.of(initialized.initial()));
                }
                case Changed changed -> new State(declaration,Optional.of(equipment.orElseThrow(
                        ()->new IllegalArgumentException("equipment change precedes initialization")).apply(changed.change())));
            };
        }
        public long journalSequence(){return equipment.map(value->Math.incrementExact(value.revision())).orElse(0L);}
    }
}
