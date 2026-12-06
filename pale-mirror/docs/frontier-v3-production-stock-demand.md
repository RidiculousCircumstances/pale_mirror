# Production driven by stock demand

Accepted2026-10-11. Scope: connect the existing public stock targets to farming,
baking and quarry production; do not add resource destruction, construction,
new recipes, personal wages or another inventory ledger.

## Ownership

`StockTargetDemand` is the commodity-neutral target/coverage calculation.
`ProductionStockDemand` derives managed stock from the existing exact/fungible
inventory. Physical stack bindings do not add stock. Container, actor and cargo
custody count once; tracked player/world-drop custody is not usable public supply.
Ownership is the explicit resource title, not the container's owner or an ID prefix.

`StockSupplyPort` is the closed owner capability for future supply and demand.
`StockSupplyComposition` registers bakery, field, extraction and trade producers;
missing/duplicate keys fail. Each family alone interprets its jobs, recipes,
prepared effects or contracts. No generic policy inspects their concrete stages.
The view/cache is disposable and derived, not durable state or an accounting owner.

## Calculation and boundaries

- Reuse the public commodity target in the persisted goods catalog, with the
  protected food minimum. No selector, schema or saved-world tuning changes.
- Count goods at the quarry, in workers' hands and in transit, not only at the
  home depot. Internal shipments move the same stock and never add supply twice.
- Count accepted purchases as incoming and sales obligations as outgoing until
  title transfer. The trade owner also allows at most one maximum trade batch
  of production for current funded demand from explicitly known mutual peers;
  this is a sales opportunity, not consent, reservation or payment.
- A bakery batch contributes its future output only before the recipe issues
  that output. Its still-accounted inputs are committed consumption. The recipe
  owner declares upstream wheat demand from the output-only shortage view, so
  bread demand can wake agriculture without recursive recipe planning.
- A farmer reserves potential supply only for its bounded current hand-sized
  part, not the entire renewable field. Mature crop is not inventory stock.
- Prepared native extraction contributes its exact unsettled output. Its owner
  excludes its own prepared contribution when deciding continuation, so it can
  settle that effect instead of cancelling its receipt.

## Execution

Public baking stops admitting new batches when covered. Admitted batches finish
their real station/custody sequence even if another actor subsequently supplies
the reserve. Company commercial production is unchanged.

Field admission and actual offers use the same demand. On full-part delivery,
the farmer takes a successor only if demanded and capacity exists. Already
reserved successors remain exact commitments; the current delivery never needs
future capacity. HOT and COLD use the same next-part decision.

Mining staffing/admission/continuation and automatic frontier development use
the same demand. Withdrawal drains carried stone and returns the tool through
the existing owner lifecycle; no teleport, deletion or suspended physical write.
Consumption, withdrawal and title transfer change the derived demand, allowing
ordinary work reconsideration to resume production.

Targets are not hard inventory ceilings: already admitted bounded batches can
finish above the target. Physical capacity remains an independent safety gate.
Old accumulated stock is retained; this correction stops replenishing it until
there is new demand. Stone has no artificial sink. Long-term stone consumption
still requires a separate real product feature such as construction.

## Evidence

Implementation: pm-f06r3-facility-lane-recovery, main alone. Focused canonical
coverage includes production refusal/reopening after player withdrawal, batch
completion across recovery, once-only output accounting, stock transport,
closed registration, mining staffing withdrawal/reopening and existing
multi-farmer/cell-intervention and commercial regressions. Source fixtures are
not claimed as real-player or visual acceptance.

Completed2026-10-11:

- Focused stock/bakery/food/trade checks passed. The connected field/extraction
  suite passed after upstream recipe demand was included and the obsolete test
  expectation of endless mining beyond the fulfilled reserve was corrected.
  Stop/reopen and admitted-batch recovery remain asserted, not timing guesses.
- `:pale-mirror-frontier:test --tests '*ProductionStockDemandTest'
  --tests '*ConcurrentFieldExecutionTest' --tests '*ResourceSiteHarvestProcessTest'
  --tests '*ExtractionSiteTest' --no-daemon`: PASS,49s.
- `:pale-mirror-frontier:test --tests '*ExtractionStockDemandTest'
  -PfrontierV3GameTestSlice=field-turns
  :pale-mirror-neoforge:runFrontierV3SceneGameTestServer --no-daemon`: PASS,38s;
  all17 required native tests passed, including physical field delivery.
- Clean frozen source `a8131068b9778c026da2330bf9ba1d137b63fa59`, tree
  `29dd1600ab8802fe36a69b6adbfc269a2ebe1a0a`, worktree
  `/home/rd/proj/pm-stock-demand-r99-release-20261011`.
  `guardrails check :pale-mirror-neoforge:build
  :pale-mirror-neoforge:verifyPackagedJar -x test --no-daemon`: PASS,11s.
  `-x test` reuses the affected checks above, not a new full test-suite claim.
- CoreSHA512 `c9469f1b91ee6470c3bf789ffb1f755c2ce3551f6bef39b024bf879fa508e60b55b3711b37395965d541d152f24404603770078b0cc029f1532473abce397bde`.
  Visuals unchanged. Preflight, publish/install and final deployment verifier PASS.
  RCON stop confirmed all dimensions saved; same world
  `frontier-v3-shared-mechanisms-r97c-20261010`, schema269/r4 retained.
  Wrapper4026559/start1791665082, invocation14e7633fea63402d90ea48b725b04c64.
- Live tick183590/revision897634: required/inventory/scene/custody conflicts0.
  Quarry `ec4ecc0f` held1269/target64, and `1a92e562` held1270/target64:
  productionRequested=false, retained miners STORE with mandateActive=false,
  cargo10 and10+8 respectively draining via ordinary journeys/activity arbitration.
  This is read-only post-restart evidence, not terminal proof of every journey.
  At tick184374 `ec4ecc0f` has no active miners, site stock171→181,
  total held1269 and extracted1269 unchanged: its carried10 was conserved and
  the covered extraction job closed. Final tick184378 conflicts remain0;
  receipt `pale-mirror/build/stock-demand-r99-final.jsonl`.
- Implementation logs `pale-mirror/build/stock-demand-{policy,native-gates,package}.log`
  and `stock-demand-r99-{post-start,policy-live,live-reserves}.jsonl`;
  frozen packaging `/tmp/pm-stock-demand-r99-package.log`, installer
  `/tmp/pm-stock-demand-r99-install.log`. Failed earlier tests remain failed
  receipts; none was relabelled as acceptance. Private release ref only, active
  branch/index WIP preserved, no remote push. No full graphical HUMAN_CANDIDATE,
  M3 acceptance or measured speedup is claimed by this policy correction.
