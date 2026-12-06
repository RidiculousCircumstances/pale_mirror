---
name: pm-client-investigation
description: Investigate a Pale Mirror question that specifically needs real client packets, rendering or player interaction rather than direct Java calls. Extends the existing pilot; does not create a second client harness or mandate native tests for every change.
---

# Observe the actual player path

Identify what source analysis cannot settle: e.g. container click packets,
destruction feedback, missing chunks, graphical body motion or release-only
loading. Use the existing pilot/scenarios and server-ops rules. Do not adopt
Fabric/Loom examples or Windows `um win` commands for our Linux NeoForge stack.

Setup may arrange prerequisites, but the action under test must traverse the
ordinary player/packet/server path. Observe server acknowledgement and the
semantic result, not a sleep or intermediate label. Include client chunk/render
readiness for visual claims; no single render flag proves all chunks arrived.

Bind logs and frames to the current build, world and invocation. Reject stale
artifacts by run identity/fresh creation, not by requiring a different image
hash (a valid fresh frame can be identical). An invalid fixture is not a product
defect. A diagnostic visit is not full native or human acceptance.

Use one on-demand task client at 20 FPS, stop it after the named check, and
preserve only useful bounded evidence. Do not repeat unchanged matrices or
recursively test the harness without a demonstrated method failure.

See the NeoForge AI-test and real-client notes indexed in
`/home/rd/proj/pm-governance/pale-mirror/docs/modding-assistance.md`.
Adapted from Universal Modder `game-automation`; canonical protocol owns gates.
