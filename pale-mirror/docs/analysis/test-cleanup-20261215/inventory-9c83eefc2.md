# Interim source inventory

Source9c83eefc2 compared with frozen audit source80ddd8548. TSV is a new execution
artifact; frozen audit files are unchanged. This snapshot precedes the following
24method harvest cleanup. Production/test/fixture/pilot figures count Java files
in their actual source sets and lines via Git blob splitlines, using one batch
cat-file reader; no checkout or old build artifacts used.

Production4470→3603files,414297→329646lines (net867files/84651lines removed).
Tests995→805files,147933→116794lines (net190files/31139lines removed).
TestFixtures83→81files,7629→7485lines (net2files/144lines removed).
Pilot31files/2834lines unchanged. Total Java net1059files/115934lines removed.
These are total net cleanup changes, not all attributed to simulator retirement.
Final report still needs separate retirement/test/other-production attribution.

Existing javac AST scanner parsed4521Java sources, zero stderr/parse errors.
4057@Test+47@ParameterizedTest+1@TestFactory=4105unique JUnit source methods,
versus5020baseline. GameTest129+one generator=130source methods, including30pilot;
a generator may produce more executions. These counts do not measure actual runs,
pass/failure totals, memory or test time. Full suite has not been run.

At this snapshot the baseline decision ledger retains5020stable IDs:3999PENDING,
948DONE_SOURCE,58VERIFIED,14DONE_PRIOR,1DONE.55/103fully-failing classes disposition
complete. Existing owner suite successes are not blanket semantic KEEP decisions.
Raw scan and Git metrics: ignored build/test-cleanup-20261215/inventory-9c83eefc2/.
