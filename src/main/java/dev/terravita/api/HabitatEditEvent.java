package dev.terravita.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

/** Cancel on NeoForge.EVENT_BUS to veto an edit during its preflight. */
public final class HabitatEditEvent extends Event implements ICancellableEvent {
    public enum Kind { GROW, DECAY, SOIL, FIRE, NEST, RIVER, GRAZE, SNOW }
    public final ServerLevel level;
    public final BlockPos pos;
    public final Kind kind;
    public HabitatEditEvent(ServerLevel level, BlockPos pos, Kind kind) {
        this.level = level;
        this.pos = pos.immutable();
        this.kind = kind;
    }
}
