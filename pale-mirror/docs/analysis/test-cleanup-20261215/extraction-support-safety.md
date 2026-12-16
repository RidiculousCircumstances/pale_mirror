# Open current mining source-support defect

Status IN_PROGRESS. Canonical architecture.yml requires: "A source block occupied
by an actor remains protected from HOT and COLD extraction."
This is a source-proven current contract gap, not observed damage in a real world.

Old ExtractionWorkSafety reads FrontierWorldState.actorLocations, which excludes
independently owned residents. Current actual Native chain:
FrontierV3OwnedMiningWork.reviewWorker -> OwnedMiningEffect.prepare/apply ->
FrontierV3MinecraftBlockExtraction.prepare/apply. It checks actual worker authority,
reach, source/tool/custody, but not another actor supported by the removed block.
ManagedBlockWrites fences storage removal rather than actor support.
COLD OwnedMiningWork.cold sees only its own worker body and similarly cannot
observe another independent actor. Preparation feeds async PersistentExtraction
ReviewWork; MiningWorkReview immediately forms the COLD completion in its decision,
then persists and independently adopts tool/stock consequences.

Actual supported body capture exists in FrontierV3BodyObservation for HOT entities;
ActorBodyOwnerState.poseAt(tick) projects current COLD support/trajectory. A mere
stale collection of bootstrap/global actors is insufficient. Main/adviser are
resolving the exact current publication/preparation boundary and any existing
peer movement fence before choosing a coherent HOT+COLD correction. No production
patch yet. Avoid new global canonical state or timer/retry workaround.

Keep old ExternalChanges occupied-source method pending until actual current
negative and neighboring free-source positive protect no removal/output/wear.
Preserve already applied retained effect recovery; a later occupancy must not
rewrite an applied outcome. No claim that the obsolete aggregate test itself
currently reaches this scenario.
