# Paid replenishment class closure — 2627c8672

Six formerly failing methods/335lines removed;90added/oneexisting line replaced in
two current test classes;net −246test lines,unique method count −4 in this slice.
T0776–T0781: MERGE1/MOVE1/DELETE1/REWRITE1/FIX_PRODUCT2. The live product fix
5ff30f1fb was already built/delivered separately; this slice changes tests only.
Fully-failing disposition now47/103. Detailed replacement mapping in methods.tsv.

The ordinary purchase and meal paths are covered by current TransportPurchaseJourney
and PortableMealJourney. The old global FinancialBudget envelope has no live
owner; current finite cumulative authorization and exact account/reservation
comparisons retain the financial obligations.

## Suspension

New current case reaches an accepted stock Borrow, opens real authority SUSPEND
for household MEAL, then drains Release before handoff. Exact finance hold and
cargo claim survive; paused authority cannot acquire another stock loan. After
meal release, authority RESUME obtains a newer execution; transport/cargo rebind
that grant and finish the same claim. Old grant cannot actuate. Authority, stock
and transport snapshots exercise actual codecs between messages. No new global
resident or production API was introduced.

## Player edits

Independent adviser traced current native entry:
FrontierV3DepotMenuClickMixin→ServerLifecycle.holdQuantityMenuMove→
OwnedStockNative.holdPlayerMenu→FrontierV3PlayerStockMenu.hold→PlayerStockContainerMove.
Menu hold previews effect.apply BEFORE allowing Minecraft mutation. This current
player effect calls FungibleContainerPlayerEdit.classify with withdrawableClaims
Set.of(). SourceStockDepartureSelection rejects a withdrawal that would need to
forfeit a cargo claim. The old test explicitly granted global claim-loss rights
via forfeitAffectedClaims/SourceStockClaimLoss; that behavior is unsupported here.

The replacement creates an actual source Cargo Admit, reserving two of four coal,
then performs current BeginLoad→Loaded and real HOT bindings. Preview leaving one
is refused with the exact claim-loss validation message, rather than a stale
layout/body error. Preview leaving two is prepared without credit/spend, then
APPLIED→Closed→ACK and owner snapshots retain precisely the same claim and
RESERVED cargo, with only the free remainder leaving stock. This is an intentional
current denial, not a fake refund. Earlier fixture attempt used source-load1 after
two owner mutations and was correctly refused; corrected to state.revision()+1.
No production validation was weakened.

Contact refusal/unknown/applied-effect obligations are protected by the three
5ff current cases; see paid-contact-rejection.md. Current native planning excludes
the cancelled contact when selecting another proposal. No arbitrary timer/retry
or old simulation continuation was added.

Final27PASS/0FAIL/0SKIP in26s:10purchase,7nativeStock,10architecture. Old class
references0;test compilationPASS. Earlier focused suspension20PASS and player
preview11PASS remain raw diagnostics; final run includes both. No actual player
Minecraft click or HOT blocked caravan was executed; source composition and owner
protocols are proven at their stated scope. No new game artifact/deployment needed.
