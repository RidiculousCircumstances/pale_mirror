package io.farfrontier.palemirror.frontier.v3.model;
/** Guard policy decides which exact appointments exceed current coverage; returns use ordinary equipment custody. */
public final class GuardStaffingRelease {
    public static boolean requested(FrontierWorldState state,GuardDuty duty){
        var living=GuardEquipment.in(state,duty.home()).stream().filter(candidate->state.actorLocations().get(candidate.execution().actorId())
                .condition().status()==ActorLifeStatus.ALIVE).toList();
        return requested(SettlementWorkPolicy.permissions(state,duty.home()),living,GuardEquipment.target(state,duty.home()),duty);
    }
    /** The adopted security owner supplies the same explicitly ordered local appointments and economic policy. */
    public static boolean requested(ResidentWorkPermissions permissions, java.util.List<GuardDuty> living, int target, GuardDuty duty) {
        if (target < 0) throw new IllegalArgumentException("negative guard coverage demand");
        return !permissions.permits(ResidentWorkKind.GUARD,duty.execution().actorId()) || living.indexOf(duty) >= target;
    }
    private GuardStaffingRelease(){}
}
