package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.FrontierGrayboxPlan;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import static io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ServerLifecycle.*;

/** Physical source admission composes the exact lifecycle and provenance proof.
 * The lifecycle facade and isolated native callers share this same boundary.
 */
final class FrontierV3ActorSourceAdmission {
    private FrontierV3ActorSourceAdmission() { }
    static JoinFirewallProof observeSourceJoin(ServerLevel level, Entity entity) {
        Objects.requireNonNull(level, "level"); Objects.requireNonNull(entity, "entity");
        if (!FrontierV3PhysicalWorld.isPhysical(level)) return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false);
        var independent = FrontierV3PersistentHosts.bodies(level);
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        if (independent != null && declaration != null && independent.owns(declaration.actorId()))
            return new JoinFirewallProof(EntityJoinAdmission.RETAINED, independent.join(level, entity));
        var runtime = FrontierV3ActorCarrierComposition.declaredBy(entity).isPresent()
                ? runtimeForNativeMutation(level.getServer()) : runtimeFor(level.getServer());
        return runtime == null ? passiveSourceJoin(level, entity) : observeSourceJoin(level, runtime, entity);
    } // Both the host and isolated native runtimes use the same real join boundary.
    static JoinFirewallProof passiveSourceJoin(ServerLevel level, Entity entity) {
        return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED,
                FrontierV3NativeActorOwnership.recognizes(level, entity));
    }
    static JoinFirewallProof observeSourceJoin(ServerLevel level, FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                               Entity entity) {
        Objects.requireNonNull(level, "level"); Objects.requireNonNull(runtime, "runtime"); Objects.requireNonNull(entity, "entity");
        if (runtime.status().kind() != FrontierV3RuntimeStatus.Kind.ACTIVE)
            return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, runtime.passiveOwnershipState()
                    .map(state -> FrontierV3ActorBodyController.recognizesPassiveBody(level, state, entity)).orElse(false));
        FrontierV3ActorBodyController.observeJoin(level, runtime, entity);
        JoinFirewallProof proof = observeSourceJoin(runtime, entity);
        if (proof.verifiedV3Carrier() && proof.lifecycleAdmission() != EntityJoinAdmission.DUPLICATE_UNINDEXED)
            FrontierV3ActorBodyController.confirmPresent(level, runtime, entity);
        return proof;
    }
    static JoinFirewallProof observeSourceJoin(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime, Entity entity) {
        Objects.requireNonNull(runtime, "runtime"); Objects.requireNonNull(entity, "entity");
        return composeSourceJoin(() -> observeEntityJoin(runtime, entity),
                () -> entity.level() instanceof ServerLevel level && runtime.decodedState()
                        .map(state -> FrontierV3ActorBodyController.recognizesSourceJoin(level,state,entity)).orElse(false));
    }
    static JoinFirewallProof observeSourceJoin(FrontierV3ServerRuntime<FrontierWorldState, ?> runtime,
                                               FrontierV3AmbientCarrierRecognition.ManagedCarrier carrier,
                                               EntityJoinAdmission lifecycleAdmission) {
        Objects.requireNonNull(runtime, "runtime"); Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(lifecycleAdmission, "lifecycle admission");
        return composeSourceJoin(() -> lifecycleAdmission, () -> recognizesManagedAmbientCarrier(runtime, carrier));
    }
    static JoinFirewallProof composeSourceJoin(Supplier<EntityJoinAdmission> lifecycle,
                                               BooleanSupplier recognition) {
        Objects.requireNonNull(lifecycle, "lifecycle action"); Objects.requireNonNull(recognition, "recognition action");
        try {
            return FrontierGrayboxPlan.withoutStructuralDerivation(
                    () -> new JoinFirewallProof(lifecycle.get(), recognition.getAsBoolean()));
        } catch (FrontierGrayboxPlan.StructuralDerivationForbiddenException forbidden) {
            return new JoinFirewallProof(EntityJoinAdmission.NOT_MANAGED, false);
        }
    }
}
