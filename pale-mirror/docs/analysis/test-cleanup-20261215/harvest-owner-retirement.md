# Aggregate harvest owner retirement

c85215579 closes24baseline methods:18in ResourceSiteHarvestProcessTest and6in
ResourceSiteColdHarvestReceiptTest. Main decisions22DELETE/2MERGE: personal food
and pocket-capacity obligations consolidate in one current cultivation case.
The820line cold receipt class has no external consumer and is removed. Harvest
helper file remains for other old tests;18methods and their private pendingHarvest
helper removed, unused explicit imports cleaned. Three files,+37/-1569,net1532
test lines removed.57/103fully-failing classes disposition complete.

Old tests use global harvest worker/job, SceneLease or aggregate engine. Actual
native path is FrontierV3OwnedFieldWork -> CultivationWorkReview/OwnedFieldColdWork
and independent cultivation, stock, equipment and body owners. Registration in
old process catalog does not bypass forbidden nonempty global HumanPopulation.
Per-method obligations and current coverage are in methods.tsv; old whole-field
lineage, skipped-cell counters, global scheduling and scene history are not
restored as artificial obligations of the new owners.

One real coverage gap was found: OwnedFieldColdWork.prepare chooses an actual
free pocket and must defer when none exists. New current test starts a valid
completed-but-unprepared cell, current grant/body/tool, accepted stock Borrow and
all eight named pockets occupied. Preparation returns empty. Only one unrelated
pocket is freed in the stock input; actual preparation then succeeds into that
exact pocket. Its real stock consequence is applied and recovered, all seven
other accounts including personal bread remain exact, and replay is idempotent.
The positive neighboring case demonstrates that the negative was capacity rather
than a missing tool/grant/source/body prerequisite. No fake global residents,
old ten-account limit, new product API or validation weakening introduced.

42PASS/0FAIL/0SKIP11s: CultivationOwnerContinuation32, CultivationHarvestAdmission6,
FrontierV3FieldSelectionAttempt4. Explicit disposable owner journal config enabled
the actual persistent publication/stop test; it was not skipped. New focused case
also PASS5s and frontier compileTestJava PASS. First local compile had a lambda
capturing a reassigned variable; corrected, with the existing stock idempotency
contract confirmed in source. This was a test edit error, not a product defect.
Raw XML/logs retained t5-harvest-owner-group[-results] and pocket-transfer files.
Prior unchanged stock/travel/personal recovery evidence remains applicable.
No full native farming or whole-suite green claim. No production change/deploy.
