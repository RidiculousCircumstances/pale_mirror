# Guard ammunition self-supply

Scope: economic ranged staffing and retained duties -> gross ammunition reserve
-> common production allocation -> existing timber/metal/cotton intermediate
recipes -> actual warehouse pickup -> native shot/depletion -> manufactured
replacement pickup and resumed shooting. Weapon manufacture/repair is a separate
next cut. Hive, trade, scheduler and COLD combat expansion remain excluded.

The dependency audit precedes changes:

- The legacy AmmunitionReserveSupply holds the useful reserve policy but reads
  FrontierWorldState. OwnedGuardAmmunitionDemand takes independent economic and
  security publications, reuses the configured ranged split/reserve, and issues
  no jobs. Retained active ranged appointments remain covered during staffing
  transitions. The target is gross: OwnedProductionDemand already counts carried
  and promised stock; subtracting that coverage here would count it twice.
- FrontierV3OwnedManufacturing composes the target beside bread/bandages through
  its existing SupplyPlanner. Cotton, forestry, mining, fuel and industry already
  consume its result. Capture economy/security explicitly and wait for their
  bootstrap publications instead of interpreting missing state as zero demand.
- Existing guard supply uses common stock custody, source selection and native
  transfer. Empty-stock selection previously returned before patrol/perception;
  skip source work when nothing is withdrawable. While actually preparing an
  available source, stop only this owned body's old movement so its captured
  departure remains stable. Preserve that intent across its own geometry read
  publications; current body/duty/stock/source facts still invalidate, and actual
  navigation/stock permission revalidate execution.
- Existing ranged preparation and shared native executor own ammunition decrement,
  weapon wear and projectile. Add confirmed shot lot identity to activity_trace
  after owner acknowledgement, not a second recorder or combat implementation.
- Extend economy graph with security publication and ammunition consumer/target;
  missing security remains UNKNOWN. No recipe copy or diagnostic mutation.

Focused questions: carried+stored reserve is covered once; actual consumption
reopens production; the same finite cloth cannot back both arrows and medicine;
missing publications cannot appear as satisfied zero demand. Native setup uses
ordinary natural genesis with finite two swords/one crossbow/32 arrows and raw
cotton/ore/timber/coal only. No forced doctor/guard/job/output. A bounded native
hostile target is a separately arranged combat prerequisite; it is not ordinary
world generation. Initial magazine and manufactured lots must be distinguished
through transfers, confirmed shot lot IDs and actual native/canonical counts.

No new actor, writer, persistence format, stock authority or scheduler. MAIN
adoption must use ordinary genesis without any pilot input and a fresh world/DB.
