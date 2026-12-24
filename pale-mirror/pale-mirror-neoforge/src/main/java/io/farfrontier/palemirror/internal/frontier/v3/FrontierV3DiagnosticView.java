package io.farfrontier.palemirror.internal.frontier.v3;

import java.util.Arrays;

/**
 * Closed production vocabulary for read-only Frontier v3 diagnostics.
 *
 * <p>Command registration and the ordinary test pilot consume this same inventory. A newly
 * rendered diagnostic cannot therefore be admitted by one side and rejected by the other because
 * a second string whitelist was missed. This is an admission vocabulary only: it grants neither
 * diagnostic mutation nor process authority.</p>
 */
public enum FrontierV3DiagnosticView {
    SUMMARY("summary", false),
    /** One permission-gated operator status cut with the recoverable command receipt history. */
    STATUS("status", false),
    PERFORMANCE("performance", false),
    /** Inclusive economic service costs; request a settlement, world, or all. */
    ECONOMIC_SERVICE("economic_service", true),
    /** Read-only use and age of strategic forecast publications for one producer. */
    FORECAST_USE("forecast_use", true),
    /** One settlement's read-only economic timing and readiness details. */
    ECONOMIC_AREA("economic_area", true),
    /** Bounded current route searches and continuations, separate from aggregate performance. */
    PLANNING("planning", false),
    /** On-demand join of queued calculations and their current consumers. */
    PLANNING_QUEUE("planning_queue", false),
    /** One settlement's retained worker search; aggregate counters remain global. */
    PLANNING_SEARCH("planning_search", true),
    /** Current online native players only; no canonical movement or inventory ownership. */
    PLAYERS("players", false),
    /** One explicitly named online player inventory; read-only and permission-gated. */
    PLAYER_INVENTORY("player_inventory", true),
    /** Closed owner/schema/retention composition and derived pressure; read-only. */
    PHYSICAL_LIFECYCLE("physical_lifecycle", false),
    /** One read-only whole-path counter snapshot for retained structural and infection projection work. */
    PROJECTION_WORK("projection_work", false),
    AFTERMATH("aftermath", true),
    PROCESS("process", true),
    /** Bounded read-only inventory of every current settlement harvest process. */
    PROCESS_INVENTORY("process_inventory", true),
    SITE("site", true),
    /** Read-only physical field-claim phase and retained observation fence for one site. */
    FIELD_PHYSICAL("field_physical", true),
    SETTLEMENT("settlement", true),
    SETTLEMENT_LAYOUT("settlement_layout", true),
    SETTLEMENT_SECURITY("settlement_security", true),
    FOREST("forest", true),
    SETTLEMENT_MANAGEMENT("settlement_management", true),
    /** One bounded settlement resident set for a first-visibility audit; read-only and permission-gated. */
    SETTLEMENT_POPULATION("settlement_population", true),
    HIVE("hive", true),
    HIVE_TRANSFER("hive_transfer", true),
    HIVE_MOBILIZATION("hive_mobilization", true),
    ACTOR("actor", true),
    /** Exact resident need, settlement policy, selected activity and retained meal. */
    RESIDENT_LIFE("resident_life", true),
    ITEM("item", true),
    RESOURCE("resource", true),
    STOCK_OBSERVATION("stock_observation", true),
    /** One authenticated player's current physical stack, fenced by its canonical resource account. */
    PLAYER_RESOURCE("player_resource", true),
    CONTAINER("container", true),
    REFERENCE_CONTAINER("reference_container", true),
    MARKET_ORDER("market_order", true),
    /** Current independent settlement commerce, actual cargo and treasury receipts. */
    TRADE("trade", true),
    /** Admitted source alternatives and their first dated release, separate from commerce counters. */
    PRODUCTION_MODEL("production_model", true),
    ROUTE_CONSTRUCTION("route_construction", true),
    ROUTE_MAINTENANCE("route_maintenance", true),
    ROUTE_TOPOLOGY("route_topology", true),
    PHYSICAL_DELTA("physical_delta", true),
    SCENE("scene", true),
    INTENT("intent", true),
    /** Bounded canonical owner/state and retained cause for one typed subject. */
    WHY("why", true),
    TRACE("trace", true),
    /** One retained canonical incident by its stable identity. */
    INCIDENT("incident", true),
    TRANSIT("transit", true),
    RECOVERY("recovery", true),
    MEDICAL("medical", true),
    TRAVERSAL_FOUNDRY("traversal_foundry", true),
    HIVE_FOUNDRY("hive_foundry", true),
    /** One naturally exposed chunk's static-before-dynamic first-visibility receipt. */
    FIRST_VISIBILITY("first_visibility", true);

    private final String token;
    private final boolean requiresId;

    FrontierV3DiagnosticView(String token, boolean requiresId) {
        this.token = token;
        this.requiresId = requiresId;
    }

    public String token() { return token; }
    public boolean requiresId() { return requiresId; }

    public static FrontierV3DiagnosticView require(String token) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("Frontier v3 diagnostic view is required");
        return Arrays.stream(values()).filter(value -> value.token.equals(token)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown Frontier v3 diagnostic view: " + token));
    }

    public static boolean accepts(String token, String id) {
        try {
            FrontierV3DiagnosticView view = require(token);
            return !view.requiresId || (id != null && !id.isBlank());
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }
}
