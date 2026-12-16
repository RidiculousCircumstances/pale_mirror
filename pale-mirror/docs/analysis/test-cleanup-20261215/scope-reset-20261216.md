# Cleanup priority reset, 16 December 2026

The user replaced automatic repair of every product gap with bounded cleanup.
New mechanics and unfinished historic mechanics are paused. Only cleanup-caused
regressions, proven save/resource/ownership safety failures or critical startup/
recovery/verification blockers justify immediate minimal production repair.
Other product gaps go to deferred-product.tsv; DEFERRED_PRODUCT never means PASS.

Entry HEAD 02a18e9a9 and all three dirty test files matched the handoff. The only
compile blocker was the wrong package import of KnownPedestrianRouteKnowledge.
The class is in the test package; removing the import restored compilation.
Preserved and verified predecessor edits in d7ec21463: 36 JUnit invocations,
0 failures/skips, 48s Gradle including 10 architecture cases. No production edits.
Evidence: implementation build/test-cleanup-20261215/resumed-component-results/
and resumed-movement-tests.log. Source AST covers all 3763 pending declarations.
Current-source-evidence.tsv is evidence, not an automatic KEEP classifier.

The bounded current main Gradle run started at d7ec21463, four modules, one worker,
4GiB Frontier/NeoForge heaps, forkEvery=32 through an ignored diagnostic init.
Rust compilation is excluded as required; the existing staged native library is
used. PostgreSQL uses the existing disposable owner-journal configuration.
No server is deployed. Running proof is per-invocation JSONL; execution results
are joined separately to both baseline and current declaration inventories by
refresh-current-results.py. A missing execution is NOT_RUN, never a historical
FAIL or an inferred PASS. Timeout/infrastructure classification requires evidence.

Disease assessment: T1910 is a real pure invariant and should remain; the absent
current epidemic integration is DP-002. Mid-transfer repair eating is DP-001,
not authorization to add another activity lifecycle. These are distinct from
existing safe station-attendance meal boundaries and exact repair conservation.
