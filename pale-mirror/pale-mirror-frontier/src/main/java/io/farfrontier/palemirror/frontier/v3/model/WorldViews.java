package io.farfrontier.palemirror.frontier.v3.model;

import java.lang.ref.WeakReference;
import java.util.*;
import java.util.function.Function;

/** One kind of fact derived from a founded world and never stored. Every planning thread reads the same few worlds, so
 * they share one derived view of each. */
public final class WorldViews<T> {
    private record View<T>(WeakReference<FrontierBootstrap> world, T facts) { }
    private final Function<FrontierBootstrap, T> derive;
    private volatile List<View<T>> views = List.of();
    public WorldViews(Function<FrontierBootstrap, T> derive) { this.derive = Objects.requireNonNull(derive); }

    public T of(FrontierBootstrap bootstrap) {
        for (var view : views) if (view.world().refersTo(bootstrap)) return view.facts();
        synchronized (this) {
            for (var view : views) if (view.world().refersTo(bootstrap)) return view.facts();
            var facts = derive.apply(bootstrap); var next = new ArrayList<View<T>>();
            next.add(new View<>(new WeakReference<>(bootstrap), facts));
            views.stream().filter(view -> !view.world().refersTo(null)).limit(3).forEach(next::add);
            views = List.copyOf(next);
            return facts;
        }
    }
}
