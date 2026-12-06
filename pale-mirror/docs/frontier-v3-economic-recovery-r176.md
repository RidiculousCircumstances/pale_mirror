# R176 — funded production recovery

## Observed failure

The retained r174 world on source069ad119 reached tick259106 with41 hungry
Ironmeadow residents, no bread/coal,204 wheat and0.141073 available money.
Runtime conflicts and runnable-queue lag were zero; caravans elsewhere moved.
The market history includes purchases of finished bread and later wheat.
This is an economic shortage, not evidence of a movement freeze or missing money.
Insufficient money alone is not a software defect or authority to create funds.

## Source contradictions and repair

1. SupplyPlanner treated all speculative recovery input as protected stock.
   An unfuelled62-loaf plan protected186 wheat, preventing its use as saleable
   surplus even though the complementary fuel was not secured. Keep full
   recovery demand, but distinguish it from input protection: retain backed
   production (including known late supply), exact committed obligations and
   one restart batch. Existing public safety reserves remain unchanged.
2. Equal overdue requirements competed by commodity spelling. Budgets protected
   only strictly earlier deadlines, so fallback food or upper stock targets
   could spend money needed for a complete production restart. Pure procurement
   budgeting now protects affordable complementary restart inputs at equal
   deadlines. Procurement selection prefers that funded restart. An unaffordable
   kit cannot freeze an affordable direct purchase; earlier deadlines still win.
3. Matching could report PRICE_LIMIT when the actual constraint was available
   purchasing funds. Explicit INSUFFICIENT_PROCUREMENT_FUNDS now distinguishes
   that case. This remains a bounded search disposition, not a complete causal
   report for every commodity/offer.

## Ownership and limits

Production adapters declare recipes, stocks and outstanding obligations.
SupplyPlanner owns resource-neutral quantity/protection advice. ProcurementBudget
owns spending envelopes, ProcurementSelection ranks alternatives, and the existing
ledger/matching/logistics owners retain consent, exact holds, prices, transfer,
delivery and payment. No new stock/money authority, commodity-specific emergency
rule, forced sale, grant, barter, unlimited credit or inventory injection.

The current world must be retained for the live retest. Economic recovery still
requires a willing funded buyer for exports and an available supplier; these
changes do not guarantee prosperity under arbitrary resource/capital scarcity.
No schema/tunable change or fresh-world reset is required.

## Evidence

Focused supply, budget, selection, market-policy/recovery tests passed (exec65331).
Includes the observed204-wheat/no-fuel counterexample, late-backed protection,
an affordable multi-input restart and an unaffordable restart allowing a meal.
Live snapshot projections expose108 wheat for sale instead of protecting the
whole unfunded recovery plan; this is policy evidence, not a completed sale.
Isolated review probes and source receipts are under implementation build/r176-*.
Source commit00977c52. Integration45406 passed:88 affected Frontier tests,
NeoForge741passed/1skipped, guardrails/build/package. GameTest32365 passed375
required tests. Clean detached release46250 passed; deployed to the retained
r174 world with verified pinned artifact and fresh startup. No push or reset.

Live COLD observation17:36:36–17:41:36UTC produced six successful samples.
The requested24000-tick advance completed. Conflicts and ready-queue lag stayed
zero. Final runtime tick308542 recent mean14.54ms/max83.60ms; cumulative host
peak1.89s remains, so this is not proof of zero latency spikes. No native HOT
or full player-facing acceptance is claimed for this assignment.

Nutrition recovery FAILED: Ironmeadow still has41 starving residents, no bread
or fuel,272 wheat and0.141073 available money. Its protection fell to39 wheat
and saleable quantity rose to156, confirming the policy correction but not a
sale. Mossbrook also has no bread and41 hungry residents. All ledger balances
sum to the initial1200: money was redistributed, not lost.

Snapshot r176-economy-live2.txt shows the only active wheat buyers addressed to
Ironmeadow are Northwatch (unit limit0.097267) and Redwillow (0.232854), both
below its0.25 ask. Wealthier homes have no current wheat purchase requirement.
The current upfront-funding model therefore cannot clear these offers. This is
an observed state, not proof that no future purchase could ever occur.

The remaining economic-model decision is open. Reciprocal priced-contract
netting could reduce gross cash requirements when both parties genuinely need
each other's goods; it does not create demand, provisions or resources and is
not yet demonstrated to cure this world. Credit, grants, forced purchases or
price overrides must not be silently introduced as technical fixes.
Receipts: build/r176-observation/, build/r176-final-runtime.jsonl and
build/r176-economy-live2.txt in the implementation checkout. The bounded sampler
was stopped after this causal outcome; live server remains running normally.
