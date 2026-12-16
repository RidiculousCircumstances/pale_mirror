# Service footprint cost hypothesis

T10 bounded probe at9c83eefc2. Hypothesis: creating TurnoverPreparation for each
surface repeatedly resolves geometry, so reusing its supported immutable-input
cursor may reduce cost while checking every same surface and damage/recovery.
No cells, declarations, assertions or expected outcomes were removed.

Same Java22, single worker,4GiB test heap, native build excluded, exact same method
selector. Before method40.871s/Gradle59s, after40.227s/Gradle58s. Both11PASS0SKIP,
including10architecture rules (5.522s then5.751s). One paired sample and1.6percent
method-time difference do not establish a meaningful reproducible improvement.
Trial edit reverted exactly; current source remains unchanged by this probe.

The original full geometry/mutation/recovery invariant remains covered. Cost is
still about41s for this case; broader startup, geometry enumeration and codec
costs need attribution before further optimization. No arbitrary sampling,
exclusion, sleeps, timeout enlargement or unsupported performance claim added.
Raw logs/XML: t10-service-footprint-before/after[-results] in retained task build.
This is an investigated T10 cost, not closure of allT10/final suite verification.
