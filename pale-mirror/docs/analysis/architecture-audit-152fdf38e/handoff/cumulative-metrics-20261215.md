# Cumulative audit code reduction — 15 December 2026

Measured implementation range:
152fdf38e23781d781f3f52820c2e2b3d9c036a7 →
ba2a72e027c449a3816dfd019d16c523f212fe61 (19 audit implementation commits).
Final Git diff, rather than summed per-commit churn. Documentation/governance/
pack changes excluded from Java totals.

| Java source set | Lines removed in final diff | Lines added | Net reduction | Files deleted | Files added | Net fewer files |
|---|---:|---:|---:|---:|---:|---:|
| src/main | 1943 | 646 | 1297 | 31 | 3 | 28 |
| src/test and src/testFixtures | 1499 | 774 | 725 | 3 | 1 | 2 |
| Total | 3442 | 1420 | 2022 | 34 | 4 | 30 |

src/main is the actual source-set classification; it includes embedded native
GameTest/pilot client helpers where the project places them. This is not a count
of gameplay logic alone. No changed Java files outside these source sets in the
measured range. New tests, fixes and extracted helpers are included in additions;
moving code between files does not by itself increase the net reduction.

Counts include whitespace/comments, as Git line statistics do. Deleted-file
counts use --no-renames; the four added files are RouteMaterialSource,
FrontierV3ForestryRanking,FrontierV3TradeDiagnostic and
FrontierV3OwnedResourceObservationTest. No renamed whole files were counted as
architecture removal. Type/nested-class/method counts are separate metrics and
not inferred from file count.

Reproduce from the implementation checkout:
git diff --numstat 152fdf38e ba2a72e02 -- .
git diff --name-status --no-renames 152fdf38e ba2a72e02 -- .

Ignored detailed receipt:
build/architecture-audit/cumulative-removals-20261215.json.
This is an interim line/file inventory; the full architecture reinventory,
mechanism/complexity metrics and59-card/471-finding closure remain open.
