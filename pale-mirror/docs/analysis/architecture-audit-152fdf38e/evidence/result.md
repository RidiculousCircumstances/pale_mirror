# Field staffing and ready-result delivery — 2026-12-14

Deployed source: `152fdf38e23781d781f3f52820c2e2b3d9c036a7` (includes `f559809ef`). Source and pack tracked state clean; preexisting pack `.f0v-baseline/` preserved. No push.

## Findings and changes

1. Completed field-worker preparation could wait behind ordinary economic observation. Its actual future now wakes the existing bounded completion lane; adoption runs before unrelated housekeeping. The successful offer remains retained until the actual owner review, with fresh permissions/body/tool/stock checks and original lineage.
2. Staffing counted the full potential mature backlog even after the economic owner removed/exhausted harvest admission. Up to 33 farmers remained assigned without an executable harvest. Execution staffing now uses the actually admitted field scope and residual volume, while economic capacity forecasts retain potential output. Real partial work, pending stock operations and cargo retain their workers.
3. At SELECT_CELL, exhausted harvest permission now permits delivery or return/release of the tool. Sowing stays independent. Any positive residual may fund a final whole cell; output rounding does not silently suppress it. Quota/layout/maturity and active-worker changes invalidate staffing readiness.

## Actual evidence

Before ready delivery change: 25 calculations, ready-to-first-read median 1247.149 ms / maximum 2073.526 ms; calculation CPU median 2.966 ms. Later ordinary-time capture: 20 calculations, median 34.999 ms / maximum 86.686 ms. These are different workload windows, not a controlled global performance comparison.

Final delivery check: `staffing-delivery/native`, capture `d514cec5-a703-4325-8056-10ebaf107073`, ordinary 20 ticks/s, approximately 32 s, no player, gifts, forced jobs or reset. Field jobs were 33 before deployment, 4 at capture start and 2 at end. During this recording two workers reached confirmed RELEASE_TOOL→CLEARING and RELEASING→CLOSED. Initial RELEASED states for earlier workers are snapshots, not 32 newly measured completions. 368 events; complete recording, zero producer errors/conflicting or duplicate effects; all 330 residents recovered, no body conflicts. Installed artifact/process/world identity: `staffing-delivery/deployment.json`.

Packaging passed. Relevant focused checks passed earlier in the cut. A final whole-cell test expectation incorrectly assumed a fixture yield; it was corrected using the real fixture yield and reviewed statically without another run, per user instruction to avoid test churn. Unchanged legacy staffing-policy fixtures fail their current constructor/old assumptions; retained evidence is not a full-suite-green claim.

## Still open

This removes worker retention and ready-result delivery defects; it does not prove a healthy economy. At final tick251589, admitted wheat tranche3 is exhausted (cumulative552), production plan2173 retains wooden-hoe repair and no new sufficient grain tranche. The demand projection still reports618 missing wheat. The next source analysis must connect this real demand to economic candidate selection, recovery/renewal and admitted harvest volume. Waiting longer or forcing farmers does not answer that contradiction. Initial economic recovery is also costly; the earlier admitted-allowance crash remains separate. Full sustainable food balance/trade is unconfirmed.

## Verification discipline

No more reassurance runs for this slice. Prefer connected source analysis/diff; use one targeted runtime check only for a remaining runtime-specific question. The final capture is stopped, normal20 restored/retained, no task recorder/client/process left active.
