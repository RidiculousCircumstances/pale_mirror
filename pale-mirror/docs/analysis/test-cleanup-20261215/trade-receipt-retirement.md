# Global trade receipt cleanup — 581394282

Six methods in four fully-failing classes; 408 old lines removed, 10 lines added
and one existing line replaced; net −399 test lines. No production changes.
The source proofs and per-method current replacements are recorded in methods.tsv
(T0589,T0590,T1101,T1102,T1124,T1125).

The retired tests require nonempty global HumanPopulation, testFixtures kernel,
global ShipmentProcess/GoodsTradeReceiptProcess or expedition replenishment.
Their source-level reachability through old model/catalog declarations is not
proof they execute in the current resident owner runtime. Current collection is
owned by TradeOwnerState and TransportOwnerState; stock/cargo and money commit at
ResourceStockState and FinanceOwnerState. Historical replay, market-history
records, terminal polling intervals and partial invoice semantics are not revived.

Current TradeAgreement.price() is merchandise unitPrice×quantity; its funds()
reserve price(), while transportCost participates in landedCost separately.
This differs from the old explicit freight cash invoice and MarketPriceHistory
assertions. The existing qualifiedCollection pricing case protects distinct real
resource freight versus available cash. The two parcel journey protects fixed
accepted prices across a later public requote and full money/goods closure.

Useful spot-purchase checks move to actual road-purchase journeys. Successful
purchase now asserts exact buyer −8/seller +8; existing checks require actual
custody, final supplier consent, paid-before-personal-use and recovery after each
owner change. Failed source claim admission now compares complete accounts and
reservations before/after cancellation: no spend, no invented refund and the
primary deal's existing hold remains. It already asserts zero buyer food, four
seller food, zero spent, cancellation consent and original mission continuation.
Existing shared step asserts primary finance/sale remain unchanged and rejects
cargo completion before payment. No new generic fixture was introduced.

Verification: 31 PASS/0FAIL/0SKIP in 27s: 14 TradeJourney, six
TransportPurchaseJourney, one GroupTradeJourney and ten architecture checks.
Full suite not yet run. No references to deleted test classes remain in source.
No server delivery needed for this test-only slice. Old production helpers still
have model/process/catalog references; removal awaits the T6 genesis codec cut.
