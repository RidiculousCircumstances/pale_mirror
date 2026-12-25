# Unchanged legacy staffing-policy fixture failures

The expanded core run included21 SettlementStaffingPolicyTest tests and8failures.
This task does not change SettlementStaffingPolicy or that fixture file. At baseline
f559809ef, fixedPolicy() provides six ports but the unchanged constructor requires
one for all seven ResidentWorkKind values (including MEDICAL). Other fixture failures
come from competing usable machine instances and an assumed second declared field.
These fail before the new quota-scope boundary. Existing tests are retained as requested;
no full-suite-green claim. See staffing-check*.log and actual XML reports.

OwnedFieldLandPlanningTest6 and the actual NeoForge field continuation/scope/tool
checks are the relevant current boundary; their results are reported separately.
