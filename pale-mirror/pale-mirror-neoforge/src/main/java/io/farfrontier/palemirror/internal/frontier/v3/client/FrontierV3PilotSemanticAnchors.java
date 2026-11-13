package io.farfrontier.palemirror.internal.frontier.v3.client;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Interprets immutable diagnostics as typed visit body cells. */
final class FrontierV3PilotSemanticAnchors {
    private FrontierV3PilotSemanticAnchors() { }



    static FrontierV3PilotVisitTarget visitTarget(JsonObject declaration, Vec3 coordinates) {
        var resolved=BlockPos.containing(coordinates);
        if (declaration.has("x") && declaration.has("y") && declaration.has("z")) {
            return FrontierV3PilotVisitTarget.fromClientFeet(resolved);
        }
        JsonObject reference = declaration.getAsJsonObject("diagnostic");
        String view = reference.get("view").getAsString();
        String field = reference.get("field").getAsString();
        // This diagnostic field declares an actual native entity point, not a body/support cell.
        if(view.equals("actor") && field.equals("equipmentCustodyPosition"))
            return FrontierV3PilotVisitTarget.fromNativePoint(coordinates);
        // SettlementAccessPort publishes the supporting floor, not a standing body.
        if (view.equals("settlement") && field.equals("routeSurface"))
            return FrontierV3PilotVisitTarget.fromSemanticBody(resolved.above());
        // Crop slots name exact standing body cells. Support is derived solely by the observer.
        return view.equals("site") && (field.equals("firstCrop") || field.equals("lastCrop"))
                ? FrontierV3PilotVisitTarget.fromSemanticBody(resolved)
                : FrontierV3PilotVisitTarget.fromClientFeet(resolved);
    }
    static Vec3 coordinates(JsonObject point) {
        var value=new Vec3(point.get("x").getAsDouble(),point.get("y").getAsDouble(),point.get("z").getAsDouble());
        if(!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z))
            throw new IllegalArgumentException("nonfinite diagnostic coordinate");
        return value;
    }
}
