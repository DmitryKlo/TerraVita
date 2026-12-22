package dev.terravita.api;

/** Estimated temperature (game degrees Celsius), sky light 0..15, modelled water
 * table depth in blocks. Density is a distance-weighted fraction, not a count. */
public record HabitatSample(SoilSample soil, float temperature, int light, float groundwaterDepth,
                            float density, float canopy, float succession, String community) {}
