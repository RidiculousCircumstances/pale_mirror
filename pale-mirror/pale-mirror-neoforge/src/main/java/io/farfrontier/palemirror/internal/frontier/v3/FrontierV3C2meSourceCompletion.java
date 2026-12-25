package io.farfrontier.palemirror.internal.frontier.v3;

import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.schedulers.Schedulers;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;

/** Optional C2ME adapter, loaded only by its pseudo-mixin. No executor ownership. */
public final class FrontierV3C2meSourceCompletion {
    private FrontierV3C2meSourceCompletion() { }
    /** A precompleted stage otherwise replays on its subscriber's worker;
     * C2ME postUpgradeToThis requires the native owner thread. */
    public static Completable onOwner(CompletionStage<?> completed, Executor owner) {
        return Completable.fromCompletionStage(completed).observeOn(Schedulers.from(owner));
    }
    /** An observer's cancellation cannot skip ownership release after a native
     * transition already ran. The completion remains on the native owner. */
    public static Completable handoff(Completable transition, Runnable release, Executor owner) {
        var completed = transition.observeOn(Schedulers.from(owner)).doOnComplete(release::run).toCompletionStage(null);
        return onOwner(completed, owner);
    }
}
