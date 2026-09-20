package io.farfrontier.palemirror.frontier.v3.model;

/** Retained household lifecycle; the resident transition is permitted only from DUE. */
public enum HouseholdBirthStage { PREPARING, CARE, DUE, BIRTH_TRANSITION, COMPLETED, INTERRUPTED, UNKNOWN_AFTER_RESTART }
