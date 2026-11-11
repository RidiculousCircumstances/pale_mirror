package io.farfrontier.palemirror.frontier.v3.kernel;

/** Volatile admission service, explicitly selected by the preparation producer.
 * It grants no semantic ownership, mutation or publication authority. */
public enum ScheduledAdviceService {
    ORDINARY, RESPONSIVE, BACKGROUND
}
