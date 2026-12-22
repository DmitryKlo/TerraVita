package dev.terravita.api;

/**
 * Immutable reading at the requested soil block. All scalars except pH are
 * fractions in [0, 1]. heightAboveWater uses block Y, or NO_WATER if dry.
 * A sample is a snapshot, not a handle to a chunk.
 */
public record SoilSample(float quality, float moisture, float nutrients,
                         float organicMatter, float pH, float drainage,
                         boolean flooded, int heightAboveWater, long gameTick) {
    public static final int NO_WATER = Integer.MAX_VALUE;
}
