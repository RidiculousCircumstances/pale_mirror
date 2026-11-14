package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.CommandId;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyDied;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Body-owned fatality consequence. Resource settlement remains with its owners. */
final class FrontierV3BodyFatalityOperation {
    private FrontierV3BodyFatalityOperation() { }

    static java.util.UUID commitOwned(ServerLevel level, io.farfrontier.palemirror.frontier.v3.api.WorldId world,
            Mob body, ActorBodyDied consequence, FrontierV3BodyResourceSnapshot snapshot,
            Runnable nativeDeath, BooleanSupplier died) {
        var participant = FrontierV3OperationEntityParticipant.current(body, consequence.body().physicalEpoch());
        var declaration = new FrontierV3OperationReceipt.Declaration(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY,
                consequence.body().actorId(), world.value() + "/epoch:" + consequence.body().physicalEpoch()
                        + "/residence:" + body.getPersistentData().getLong(FrontierV3ActorBodyController.RESIDENCE_KEY),
                FrontierV3OperationConfirmation.fingerprint(consequence), Set.of(participant.identity()));
        var ledger = FrontierV3OperationLedger.get(level);
        if (!ledger.canPrepare(declaration)) throw new IllegalStateException("body fatality cannot lose its retained intent under backpressure");
        var operation = ledger.prepare(declaration);
        ledger.retainOwnerIntent(operation.ticket(), new FrontierV3OperationLedger.OwnerCommand(
                new CommandId("physical-operation:" + operation.ticket()), consequence,
                FrontierV3OperationLedger.OwnerCommand.Closure.EXPLICIT_OWNER,
                snapshot.encode()));
        BooleanSupplier before=()->!died.getAsBoolean() && !body.isRemoved() && level.getEntity(body.getUUID())==body;
        var effect=FrontierV3NativeEffect.observed(()->{nativeDeath.run();return true;});
        var result=FrontierV3MinecraftOperation.apply(level,declaration,List.of(participant),before,effect,died);
        if (!result.complete()) throw new IllegalStateException("body fatality lacks an exact native outcome: "
                + operation.ticket() + " " + result.status());
        // The native death is already witnessed. Retained explicit-owner recovery owns
        // settlement even if this host turn cannot yet publish its canonical consequence.
        return operation.ticket();
    }

    static boolean holdsActor(ServerLevel level,io.farfrontier.palemirror.frontier.v3.api.SubjectId actor){
        var ledger=FrontierV3OperationLedger.get(level);
        return ledger.hasOpen(FrontierV3OperationReceipt.Protocol.OWNED_BODY_FATALITY,actor);
    }
}
