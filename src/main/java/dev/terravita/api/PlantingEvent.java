package dev.terravita.api;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/**
 * Cancel before a species joins the simulation. A veto does not delete blocks
 * already placed by a player or world generator. PLANTING covers explicit
 * API, command and item requests. SAPLING covers an existing seedling block.
 */
public final class PlantingEvent extends Event implements ICancellableEvent {
    public enum Cause { PLANTING, SAPLING, GERMINATION, PIONEER, NATURAL }
    public final ServerLevel level;
    public final BlockPos soil,root;
    public final ResourceLocation species;
    public final Cause cause;

    public PlantingEvent(ServerLevel level,BlockPos soil,BlockPos root,ResourceLocation species,Cause cause) {
        this.level=level;
        this.soil=soil.immutable();
        this.root=root.immutable();
        this.species=species;
        this.cause=cause;
    }
}
