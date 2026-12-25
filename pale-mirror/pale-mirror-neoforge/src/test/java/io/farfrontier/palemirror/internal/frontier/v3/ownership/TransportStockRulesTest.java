package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Regression for the native R100 funded mission repeatedly refused at its
 * first provisions Borrow, despite the model declaring the same controller. */
class TransportStockRulesTest {
    private static final WorldId WORLD = new WorldId("test:transport-stock-rules");
    private static final SubjectId HOME = new SubjectId("settlement:buyer"), FOREIGN = new SubjectId("settlement:seller"), ACTOR = new SubjectId("resident:carrier");
    private static CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId subject) { return new CanonicalOwnerId(WORLD, kind, subject); }
    private static final CanonicalOwnerId TRANSPORT = owner(CanonicalOwnerId.Kind.TRANSPORT, HOME);
    private static ResidentAuthorityState.Grant grant(ActorActivityKind kind) {
        var request = new ResidentAuthorityChange.Acquire(owner(CanonicalOwnerId.Kind.ACTOR_EXECUTION, ACTOR), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.ACTIVITY_ACQUIRE, 1),
                0, Optional.empty(), new ResidentAuthorityChange.Activity(kind, new SubjectId("transport:mission"), ActorActivityCapability.Interruption.RETAIN_CONTINUATION),
                ResidentAuthorityChange.Admission.VACANT, Optional.empty());
        return new ResidentAuthorityState.Grant(request, request.successor());
    }
    private static ResourceStockChange.Borrow borrow(CanonicalOwnerId stock, long sequence, ActorActivityKind kind) {
        return new ResourceStockChange.Borrow(stock, new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.RESOURCE_BORROW, sequence), TRANSPORT, grant(kind));
    }
    @Test void nativeRuleAdmitsDeclaredGroupProvisionsButKeepsExclusiveLoanAndRetiredSequence() {
        var stock = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                Map.of(TRANSPORT, Set.of(ActorActivityKind.GROUP_MEMBER)), ResourceStockSources.fresh(List.of()));
        var access = borrow(stock.owner(), 1, ActorActivityKind.GROUP_MEMBER);
        try (var rules = new ResourceStockRules(1)) {
            assertTrue(rules.admits(stock, access));
            stock = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(stock.apply(access)));
            assertFalse(rules.admits(stock, borrow(stock.owner(), 2, ActorActivityKind.GROUP_MEMBER)));
            var release = new ResourceStockChange.Release(stock.owner(), new OwnerOperationId(TRANSPORT, OwnerOperationId.Kind.RESOURCE_RELEASE, 2), access);
            assertTrue(rules.admits(stock, release)); stock = stock.apply(release);
            assertFalse(rules.admits(stock, access));
            assertTrue(rules.admits(stock, borrow(stock.owner(), 3, ActorActivityKind.GROUP_MEMBER)));
        }
    }
    @Test void transportNameCannotAuthorizeForeignStockOrAnotherActivityFamily() {
        var foreign = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, FOREIGN), FungibleResourceLedger.empty(),
                Map.of(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, FOREIGN), Set.of(ActorActivityKind.MEAL)), ResourceStockSources.fresh(List.of()));
        var wrongFamily = ResourceStockState.fresh(owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, HOME), FungibleResourceLedger.empty(),
                Map.of(TRANSPORT, Set.of(ActorActivityKind.PRODUCTION)), ResourceStockSources.fresh(List.of()));
        try (var rules = new ResourceStockRules(1)) {
            assertFalse(rules.admits(foreign, borrow(foreign.owner(), 1, ActorActivityKind.GROUP_MEMBER)), "foreign access still needs an exact cargo permit");
            assertFalse(rules.admits(wrongFamily, borrow(wrongFamily.owner(), 1, ActorActivityKind.PRODUCTION)), "a registry entry cannot turn transport into production");
        }
    }
}
