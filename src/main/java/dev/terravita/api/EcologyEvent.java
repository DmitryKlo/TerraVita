package dev.terravita.api;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/**
 * A completed ecological action on NeoForge.EVENT_BUS. No cancellation.
 * Read snapshots here and defer writes to a later server tick. Amount is a
 * count for batches/blocks, food units for feeding and 1 for a single action.
 */
public final class EcologyEvent extends Event {
    public enum Kind {
        PLANTED, ADOPTED, GREW, RETIRED, SEEDS_RELEASED, GERMINATED, POLLINATED, HEALTH_CHANGED,
        IGNITED, NEST_FOUNDED, NEST_LOST, FED, ERODED, DEPOSITED, LEAVES_SHED, LEAVES_RESTORED, GRAZED, FERTILIZED
    }
    public final ServerLevel level;
    public final BlockPos pos;
    public final Kind kind;
    public final Optional<ResourceLocation> species;
    public final double amount;
    public EcologyEvent(ServerLevel level,BlockPos pos,Kind kind,Optional<ResourceLocation> species,double amount) {
        this.level=level;
        this.pos=pos.immutable();
        this.kind=kind;
        this.species=species;
        this.amount=amount;
    }
}
