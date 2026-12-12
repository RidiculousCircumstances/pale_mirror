# Wooden tool servicing — 12 December 2026

Outcome: existing economic selection chooses repair/manufacture/purchase; exact
worn tool goes through the workshop and returns to productive field work. No new
servicing owner, forced repair priority or resource gift is part of the change.

## Causal map and corrections

NaturalToolContent → OwnedProductionDemand equipment deficit/projection → finite
production portfolio/service selection → accepted programme recipe allowance →
ProductionStationOwner exact maintenance request → ordinary stock/tool transfer →
attended workshop effect on same item → ordinary return → cultivation tool loan →
field effect and wear → subsequent demand.

Natural wooden hoe/axe/pick/shovel definitions existed, but only manufacture was
registered. Four generic repair recipes now accept one admitted plank and restore
29 durability through the existing exact-target maintenance outcome. No sticks or
fuel; species are alternatives in one recipe, not separate competing services.

Connected regression exposed another real defect: repair funding valued an absent
cheap reference plank even when a different admitted plank existed. Actual repair
could allocate spruce but its budget row requested acacia; it stayed unfunded.
Repair process rows now prefer a complete available allocation, as manufacture
already does, falling back to reference inputs only when not presently supplied.
Exact target/condition/custody, finite materials and station capacity remain owned
and checked by the existing mechanism.

EquipmentStockProjection already expresses useful wear as well as tool count.
Free worn tools can be serviced while serviceable tools work. Occupied field/mining
tool loans are not stolen for repair. A batch needing more than 29 useful wear
can correctly prefer manufacture. Repair selection is economic, not mandatory.

## Verification and current limit

Implementation 419f62c8a; four real natural-catalog regressions failed without
repair registration and again exposed missing material funding with registration
alone. All pass with both corrections. Connected servicing/forestry/mining/station
and architecture checks: 109 passed. Scoped NeoForge jar/verifyPackagedJar passed.
Evidence: implementation build/tool-renewal-20261212/ (ignored).

Installed SHA256 28d544f1f6e3abc9a1dd9872a6e3e5f6f6e1b3a17f0a084288b3fb951dae4b1d.
First compatible same-world restart failed: applied natural genesis records the
content fingerprint and rejected the changed r43 catalog. This is historical
application evidence, not a cache. No compatibility bypass/deletion was used.
Fresh world natural-tool-service-seed140-20261212 and schema-only fresh database
pm_main_tool_service_20261212 bootstrapped successfully, with ordinary seed140/twelve
settlements and no imported canonical inventory/food/owner state. Deployment
script completed initial joint checkpoint and ordinary resume before player access.
Namespace684adae0-3a16-4f6f-b0fc-cd11b6c1142b; process7be02772-7f4c-4edc-be94-cf3c6020e7c3;
330 resident owners recovered, zero failed/conflicted. Receipt fresh-deployment.json.

## Native observations (not formal release acceptance)

Functional COLD100TPS4887..64102: three exact bootstrap hoes naturally wear59→
2/4/7 and return to depot; ordinary stone hoe manufactured before their exhaustion.
Next-shift trace65791..~77k: old hoes reach remaining1; Mossbrook selects and
manufactures new wooden hoes instead of repair. A repair is optional: new tool has
58 useful wear versus29 from repair, both160 work. No captured comparative costs,
so do not assert which price component caused this particular choice.

The next-shift observer stopped early on an existing item-inspection error for
new tool35; trace exported and20TPS restored. Read-only item rendering serializes
reservation.source.ProductionPort.spec containing OptionalInt; its Gson registers
Optional only, not OptionalInt. This is a source-supported diagnostic limitation,
not evidence of stopped tool execution. No opportunistic diagnostic rewrite here.

Broader current graph inspection then found ordinary repair selection in
Northwatch, Dawnbridge and Ashcross. Native Northwatch proof:

- build/food-startup-20261212/graph-1.json at81902 shows original exact
  item:bootstrap-field-tool-settlement-1-0 with remaining1; forge operation repair
  of this sameID is transformed/complete (160000/160000 work, evaluated81899).
- build/tool-renewal-20261212/repair-follow-up-1.json at86074 shows SAME item,
  remaining28 in resident:1-34 custody under cultivation. Recipe restores29, so
  remaining30 after repair is implied by the effect, not a directly sampled cut;
  subsequent remaining28 demonstrates two further units of useful wear.
- These are independently published owner cuts, not atomic timing or repair
  latency proof. No gifts, forced jobs or successful outcomes injected.
- Dawnbridge/Ashcross have exact repair supplies/one plank and courier custody;
  do not claim those repairs completed from their intermediate state.

One actual repaired productive successor is established. Insisting on two natural
repair choices would impose a policy the economy does not promise. Adviser found
no further substantive source defect in this servicing boundary. All task probes
collected; traces stopped;20TPS restored. Whole-region food/trade is still unsolved.

## User's new hunger observation

Fresh-world full interval56802..80802 (requeried after collector lag):334wheat
extraction/195used/65bread output/69bread consumed, versus~660bread/day required.
Earlier clipped cut ended80687 and showed331/64; do not mix them as full-day counts.
At~81902..81917 wheat fields have4367ABSENT/1405GROWING/221MATURE,5993total.
Northwatch has no field job/three unusable original hoes at that cut, concurrent
repair completes and later restores productive tool use. Thus the zero-job cut
is not proof of an indefinite remaining stall after repair.

This fresh world discarded previous production/stock progress, so328hungry cannot
be compared with old namespace counts as a controlled code regression. It is
still real food insufficiency, not a repaired economy. Even all334grain yields
111bread; baking alone cannot reach demand. Need explain slow equipped field
capacity deployment and grain-to-bread underuse, using current owner constraints
and actual waiting phases, not only resource/hunger labels. Never expand fields
or grant bread to conceal a technical blockage. Evidence in food-startup folder.
