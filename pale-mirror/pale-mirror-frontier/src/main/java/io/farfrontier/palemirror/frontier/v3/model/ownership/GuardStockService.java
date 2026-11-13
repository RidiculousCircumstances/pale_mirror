package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply;
import java.util.*;

/** Security's retained stock protocol, not a second resource grant or quantity ledger. */
public record GuardStockService(ResourceStockChange.Borrow access,Phase phase,Optional<ResourceStockChange.Release> release,
        Optional<RangedSupply> supply,Optional<ResourceStockChange.Transfer> transfer,Optional<Completion> lastTransfer) {
    public enum Phase { ACQUIRING,ACTIVE,REFUSED,RELEASING,RELEASED }
    public record Completion(ResourceStockChange.Transfer request,Optional<ResourceStockChange.Closed> closed) {
        public Completion {
            Objects.requireNonNull(request);Objects.requireNonNull(closed);
            if(closed.filter(value->!value.observed().request().equals(request)).isPresent())throw new IllegalArgumentException("stock completion lost its exact request");
        }
    }
    public GuardStockService {
        Objects.requireNonNull(access);Objects.requireNonNull(phase);Objects.requireNonNull(release);
        Objects.requireNonNull(supply);Objects.requireNonNull(transfer);Objects.requireNonNull(lastTransfer);
        if((phase==Phase.RELEASING || phase==Phase.RELEASED)!=release.isPresent()
                || release.filter(value->!value.access().equals(access)).isPresent()
                || (phase==Phase.ACQUIRING || phase==Phase.REFUSED || phase==Phase.RELEASED) && (supply.isPresent() || transfer.isPresent()))
            throw new IllegalArgumentException("guard stock protocol lost its exact access/release phase");
        supply.ifPresent(value->{
            if(!value.execution().equals(access.activity().execution()) || !value.economicOwner().equals(access.target().subject())
                    || !value.pending().equals(transfer.map(ResourceStockChange.Transfer::step)))
                throw new IllegalArgumentException("guard supply lost its exact stock access or native preimage");
        });
        transfer.ifPresent(value->{
            if(!value.access().equals(access) || supply.filter(plan->plan.order().equals(value.order())).isEmpty())
                throw new IllegalArgumentException("guard stock transfer lost its retained plan");
        });
        lastTransfer.ifPresent(value->{if(!value.request().access().equals(access))throw new IllegalArgumentException("guard stock result belongs to another access");});
    }
    public static GuardStockService acquiring(ResourceStockChange.Borrow access){return new GuardStockService(access,Phase.ACQUIRING,Optional.empty(),Optional.empty(),Optional.empty(),Optional.empty());}
    public GuardStockService acquired(boolean accepted) {
        if(phase!=Phase.ACQUIRING)throw new IllegalArgumentException("stock grant outcome lost its acquisition");
        return new GuardStockService(access,accepted?Phase.ACTIVE:Phase.REFUSED,release,supply,transfer,lastTransfer);
    }
    public GuardStockService releasing(ResourceStockChange.Release request) {
        if(phase!=Phase.ACTIVE || !request.access().equals(access))throw new IllegalArgumentException("stock release lost its active grant");
        // A prepared visit remains retained until the resource owner reconciles it.
        // An unprepared visit can be abandoned without changing any quantity.
        return new GuardStockService(access,Phase.RELEASING,Optional.of(request),transfer.isPresent()?supply:Optional.empty(),transfer,lastTransfer);
    }
    public GuardStockService released(ResourceStockChange.Release expected) {
        if(phase!=Phase.RELEASING || !release.equals(Optional.of(expected)) || transfer.isPresent())throw new IllegalArgumentException("stock release precedes its exact effect closure");
        return new GuardStockService(access,Phase.RELEASED,release,Optional.empty(),Optional.empty(),lastTransfer);
    }
    public boolean closed(){return phase==Phase.REFUSED || phase==Phase.RELEASED;}
    public GuardStockService selected(RangedSupply next) {
        if(phase!=Phase.ACTIVE || supply.isPresent() || next.pending().isPresent())throw new IllegalArgumentException("stock visit cannot replace an outstanding supply");
        return new GuardStockService(access,phase,release,Optional.of(next),Optional.empty(),lastTransfer);
    }
    public GuardStockService prepared(ResourceStockChange.Transfer request) {
        if(phase!=Phase.ACTIVE || supply.isEmpty() || transfer.isPresent()
                || !request.access().equals(access) || !request.order().equals(supply.orElseThrow().order())
                || !request.operation().producer().equals(access.activity().controller()))throw new IllegalArgumentException("stock transfer changed its retained visit or actual issuing owner");
        return new GuardStockService(access,phase,release,Optional.of(supply.orElseThrow().prepared(request.step())),Optional.of(request),lastTransfer);
    }
    public GuardStockService finished(ResourceStockChange.Transfer expected,Optional<ResourceStockChange.Closed> closed) {
        if(!transfer.equals(Optional.of(expected)))throw new IllegalArgumentException("stock outcome lost its outstanding transfer");
        return new GuardStockService(access,phase,release,Optional.empty(),Optional.empty(),Optional.of(new Completion(expected,closed)));
    }
    public GuardStockService cancelled(RangedSupply expected) {
        if(!supply.equals(Optional.of(expected)) || transfer.isPresent())throw new IllegalArgumentException("stock visit cannot cancel an unsettled effect");
        return new GuardStockService(access,phase,release,Optional.empty(),Optional.empty(),lastTransfer);
    }
}
