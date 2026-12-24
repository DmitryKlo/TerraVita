package dev.terravita.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/** Modify a healthy tree's energy gain before a growth update. Cancellation
 * skips this opportunity without stopping ageing, disease or leaf fall. */
public final class GrowthEvent extends Event implements ICancellableEvent {
    public final ServerLevel level;
    public final BlockPos root;
    public final ResourceLocation species;
    private double multiplier=1;

    public GrowthEvent(ServerLevel level,BlockPos root,ResourceLocation species) {
        this.level=level; this.root=root.immutable(); this.species=species;
    }
    public double multiplier() { return multiplier; }
    public void setMultiplier(double value) {
        if (!Double.isFinite(value) || value<0 || value>16) throw new IllegalArgumentException("Multiplier outside [0, 16]");
        multiplier=value;
    }
}
