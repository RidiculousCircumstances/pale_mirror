# Current meal obligations and legacy harness retirement

Source d8ca38fb5, test-only continuation after delivered 5c1f52f45.
The per-method map is [current-meal-map.tsv](current-meal-map.tsv):34 baseline
methods in SeatedMealProcessTest(18), ResidentMealProcessTest(13),
ConcurrentMealAccessTest(1), ResidentFoodPortionTest(2). Decisions:13DELETE,
18MERGE,3MOVE/REWRITE. Both exclusively referenced assertions helpers removed.
Six files/2158lines removed; whole scoped diff126insertions/2182deletions,
net2056test lines removed. Production unchanged; no new deployment needed.

Current path is ResidentEconomy → assigned OwnedMealPlanning →
PersistentSettlementActivity/SettlementMealReview → ResourceStock, with separate
ResidentAuthority/ActorBody. The old harness mutates forbidden global residents,
uses AmbientLease/shared schedule and aggregate WorldStateCodec. Native main/pilot
has no callers of old ResidentMealProcess/ResidentMealSeating/MealServiceAccess.
A passing old global scheduler/service-turn scenario is not a current contract.
Independent source review and existing owner checks distinguish live obligations
from retired publication timing, sticky entrance arbitration, six-seat occupancy
index, global scheduled wakeups and healing under MEAL execution.

Two resource obligations were transferred before deletion:

- Existing PortableMealJourney positive case now parameterizes bread1of2,
  carrot3+2 partial stock, and carrot9of3+8. Uses explicit supported food policy,
  current authority handoff and cold resource owner. It asserts exact selected
  lot identities, every remaining lot, actual nutrition, once-only debit/replay,
  retained mission and stopped pose, then resumes the prior authority generation.
- Current HOT multi-lot case debits exact9of11, retains physical/canonical2,
  rejects an incorrect physical remainder, waits for exact native closure, and
  confirms food once after event/snapshot recovery. Current account/pocket
  protocol replaces the removed aggregate multi-container-slot meal effect.
- Current post-pickup death case covers retained loan without mutation and
  pending consumption APPLIED/UNUSED. Death cannot guess native outcome or close
  the outstanding loan. Exact closure and release precede meal retirement;
  actual applied food is debited once; otherwise the carried portion survives.
  Repeated owner review/release cannot debit it again or revive the dead body.

Existing current meal cases retain exact source loss/refusal, competing last
portion, immutable home/actor identity, independent resident updates, shared
approach chairs, displacement, saved-body exit, and HOT/COLD closure. Actual body
travel/courtesy/authority/native contact checks remain. No full live geographic
courtesy/meal E2E or historical sticky-winner policy is claimed.

ResidentLifeStateCodecTest's pure enum method T1870 was corrected independently:
current MOVE_TO_DINING tag5 is valid, retired RETURN tag3 must be refused.
The other two aggregate methods remain open for the next owner semantic cut.

Verification:50JUnit executions PASS/0failed/0skipped in40s; includes actual
parameterized3food inputs,7native-stock owner cases,23meal consequences,5seated
household cases,purewire,10architecture. Main/pilot/all test consumers compile
PASS2s after deletion; no residual Java reference to six removed classes/helpers;
scoped diffcheckPASS. Retained owningbuild/test-cleanup-20261215/
t5-current-meal-obligations-results and t5-retired-meal-consumer-compile.log.
First draft compile failed two incorrect test accessor names; corrected to actual
Observed nativeTicket/nativeFingerprint. Next run48PASS/2FAIL refused wrong
closure producer in the two NEW tests. Both corrected to actual physical receipt
producer; production validation never relaxed. Failed logs/XML retained.

Progress after this slice:3782baseline methods stillPENDING;82of103fully-failing
class dispositions complete,19pending+2partial. Full main suite still NOT run.
