package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import java.util.Optional;

/** Disposable search hints in the world autosave. Only acknowledged observations advance a cursor.
 * Losing a hint repeats a survey. Land rights, actual terrain and economic demand are checked separately. */
final class FrontierV3ProspectingProgress extends SavedData {
    private final CompoundTag owners;

    FrontierV3ProspectingProgress(CompoundTag owners) { this.owners = owners; }

    static FrontierV3ProspectingProgress get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(
                () -> new FrontierV3ProspectingProgress(new CompoundTag()),
                (tag, registries) -> new FrontierV3ProspectingProgress(tag.getCompound("owners"))),
                "pale_mirror_economic_prospecting");
    }

    Optional<FrontierV3ResourceProspecting.Columns.Progress> read(SubjectId home, SiteUseState.Kind kind, String interest) {
        var interests = owners.getCompound(home.value()).getCompound(kind.name());
        if (!interests.contains(interest)) return Optional.empty();
        var cursor = interests.getCompound(interest);
        return Optional.of(new FrontierV3ResourceProspecting.Columns.Progress(cursor.getInt("radius"),
                cursor.getInt("index"), cursor.getLong("observations")));
    }

    void record(SubjectId home, SiteUseState.Kind kind, String interest, FrontierV3ResourceProspecting.Columns.Progress progress) {
        var domains = owners.getCompound(home.value());
        var interests = domains.getCompound(kind.name());
        var cursor = new CompoundTag();
        cursor.putInt("radius", progress.radius());
        cursor.putInt("index", progress.index());
        cursor.putLong("observations", progress.observations());
        interests.put(interest, cursor);
        domains.put(kind.name(), interests);
        owners.put(home.value(), domains);
        setDirty();
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("owners", owners.copy());
        return tag;
    }
}
