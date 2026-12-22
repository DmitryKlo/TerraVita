package dev.terravita.api;

import dev.terravita.Soils;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Use on the server thread. No chunk tickets are created. */
public final class SoilApi {
    public static final int VERSION = 1;
    private SoilApi() {}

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
}
