package dev.terravita.api;

import dev.terravita.Soils;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Use on the server thread. No chunk tickets are created. */
public final class SoilApi {
    public static final int VERSION = 1;
    private SoilApi() {}

    /** Minimum X/Z corner of the shared 4 by 4 cell, preserving Y. Pure coordinate arithmetic. */
    public static BlockPos cell(BlockPos ground) {
        return new BlockPos(ground.getX() & ~3,ground.getY(),ground.getZ() & ~3);
    }

    /** Local microclimate and succession. Existing v1 clients can keep using sample(). */
    public static Optional<HabitatSample> habitat(ServerLevel level, BlockPos ground) {
        return Soils.habitat(level, ground);
    }

    /** Empty outside loaded, supported soils in the Overworld. */
    public static Optional<SoilSample> sample(ServerLevel level, BlockPos ground) {
        return Soils.read(level, ground);
    }

    /**
     * Apply signed deltas to the 4x4 cell at this Y. All changes succeed
     * together or none do. Negative deltas require sufficient reserves.
     * Positive deltas saturate at 1. Empty also means denied or unloaded.
     */
    public static Optional<SoilSample> amend(ServerLevel level, BlockPos ground,
            float water, float nutrients, float organicMatter) {
        return Soils.amend(level, ground, water, nutrients, organicMatter);
    }

    /**
     * Apply all six signed deltas in a single protected operation. pH is
     * clamped to 3.5..8.7, succession to 0..1 and modelled water table depth
     * to 0..64 blocks. A positive depth delta lowers the water table.
     */
    public static Optional<HabitatSample> amendHabitat(ServerLevel level,BlockPos ground,float water,
            float nutrients,float organicMatter,float ph,float succession,float depth) {
        return Soils.amendHabitat(level,ground,water,nutrients,organicMatter,ph,succession,depth);
    }
}
