package io.farfrontier.palemirror.frontier.v3.persistence;

import java.io.*;

/** Sole header grammar for early installed-world selection and complete aggregate hydration. */
final class FrontierStateSchema {
    // Runtime field declarations are explicit, not inferred from the genesis layout.
    // Accounts retain exact cumulative cash turnover. Never invent history for old worlds.
    // Prepared container projections retain their exact physical predecessor.
    // Population event grammar includes exact displaced-pickup reapproach.
    // Every expedition provision allocation retains its independently selected
    // source port; replay must never substitute the cargo warehouse.
    // Individual durable items retain condition through every custody boundary.
    // Accepted plans retain nominal supplier-owned conditional price advice.
    // Economic operating envelopes and bounded stock-recovery sale plans are explicit.
    // Explicit tree generations and sparse source losses; old disposable worlds are rejected.
    // Data-declared soil wire identities replace closed observation-specific soil tags.
    // Canonical lifecycle capacity/composition includes the100settlement cohort.
    // Public market orders retain one shared remaining quantity; bilateral schema310 is rejected.
    // Compaction retains the durable epoch floor; erased history cannot be reconstructed.
    // Atomic COLD cell receipts change the closed process event inventory.
    // Peaceful guard appointments retain exact equipment and execution declarations.
    // Lunge guidance and finite aim tracking change the hashed combat policy.
    // One-shot missed-lunge continuations survive recovery with exact body/target identities.
    // Shared combat effort and explicit visible-swing facts survive exact recovery.
    // Cooperative flank intent and its retry/commitment clocks retain explicit ownership.
    // Every resident retains its declared combat-style definition reference, including newborn payloads.
    // Encounter frame commitment and actual flank-progress evidence survive recovery.
    // Fresh native facing is explicit optional observation for personal rear-approach preference.
    // Exact authored building content and explicit structural material wire identities.
    // Explicit manual-passage capability and alternate transit collision shape.
    // Authored inventories replace synthetic settlement stores; optional rack provider has stable tag3.
    // Shared seat reservations retain declared furniture, exact activity and pending body interaction.
    // Rest seating declares an explicit optional table contact; old seat wire records reject.
    // Complete bounded surveyed 3D genesis terrain; missing columns remain unknown.
    // Exact native surface climate is tied to retained surveyed ground.
    // Initial terrain carries an explicit, hashed vegetation site-preparation permission.
    // Extraction fronts may have no authored storage socket; native sources use existing independent endpoints.
    // Native source provenance, selected cut proof and optional mining storage are explicit.
    // Accepted crop intentions are keyed; the last bounded review retains its exact crop.
    // Automatic station admissions retain their complete selected operation and allocations.
    // Security allocations retain their complete local decision inputs and publication clock.
    // Navigation retains independent medium and support-contact safety; old cells reject.
    // Exact witnessed sub-cell departure poses survive native unload and COLD continuation.
    // Native ranged observations retain actual firing range, independently of rounded cell anchors.
    // Genesis assigns independent resident owners before any legacy mutable state is created.
    // Resident ownership is intrinsic; the old per-person runtime selector is removed.
    // Retained last-seen approach and search deadlines are distinct from contact freshness.
    // Typed unsupported poses and retained water transitions require a fresh disposable world.
    static final int VERSION = 376;
    private static final int MAGIC = 0x4656334D;
    private FrontierStateSchema() { }
    static void write(DataOutputStream output) throws IOException {
        output.writeInt(MAGIC); output.writeShort(VERSION);
    }
    static int read(DataInputStream input) throws IOException {
        if (input.readInt() != MAGIC) throw new IllegalArgumentException("unknown Frontier v3 state magic");
        int version = input.readUnsignedShort();
        if (version != VERSION) throw new IllegalArgumentException("Frontier v3 state schema " + version
                + " is incompatible with required schema " + VERSION + "; fresh current-schema world required");
        return version;
    }
}
