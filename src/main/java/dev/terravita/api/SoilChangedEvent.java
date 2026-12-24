package dev.terravita.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/** Committed amendment of a shared soil cell. Passive ageing does not fire this event. */
public final class SoilChangedEvent extends Event {
    public final ServerLevel level;
    public final BlockPos pos;
    public final HabitatSample before,after;
    public SoilChangedEvent(ServerLevel level,BlockPos pos,HabitatSample before,HabitatSample after) {
        this.level=level; this.pos=pos.immutable(); this.before=before; this.after=after;
    }
}
