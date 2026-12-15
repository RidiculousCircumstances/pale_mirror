# Expedition food and budget slice — 9dca9fe70

Four old methods in three files retired, including one previously UNVERIFIED.
Per-method decisions/replacements: T0774,T0775,T0791,T0792 in methods.tsv.
The two fully-failing classes are now disposition complete (46/103 total).
304 old file lines removed; current cumulative-budget method adds11 and replaces1;
net −294 test lines. Three current procurement methods now have argued KEEP
classification after direct contract/flow review, not merely because they pass.

Current PortableMealJourney tests actual SUSPEND of a transport grant, exact
personal resource consume (including same-command replay), nutrition credit once,
then RESUME with a newer execution at actual stopped pose. TransportRestJourney
keeps shared-stock transfer separate from consumption and denies reserved food.
TransportSavedProvision tests exact saved source/competing allocation plus three
finite two-item prefixes satisfying a stale six-item manifest with/without current
allocation. These replace old global meal clocks and warehouse mission fixtures.

Current transport purchase uses a bounded cumulative authorization input and
FinanceOwnerState holds, rather than old persisted global FinancialBudget/future
supplier envelope. The existing second purchase now contrasts the same valid
request and physical input: spent8+new8 is rejected under15 and admitted under16.
Actual subsequent purchase still runs to completion and costs16 total; primary
escrow and original seller reservation remain untouched. This preserves a real
budget refusal with a positive discriminator instead of weakening policy to
support the old envelope. Current source refusal preserves zero transfer, complete
accounts and reservations exactly (previous581394282 slice).

Verification: supply/meal/rest17PASS in24s; final procurement16PASS in22s, zero
failures/skips. Ten architectural checks appear in both runs, so33actual executions
cover23unique cases. Raw XML retained separately. Prior current trade journey proof
31PASS remains valid. Full suite not run; no runtime claims or new product fix.
Production unchanged, no deployment needed. Remaining six paid-replenishment and
four old supply scenarios still need explicit review; their old fixture is not
restored. A comment in the paid fixture naming the removed budget test will be
removed together with that next connected group.
