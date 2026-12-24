package dev.terravita.api;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/** First observed calendar day and subsequent day or seasonal phase changes.
 * Jumps emit only the destination. Use yearTick and yearLength for exact timing. */
public final class CalendarEvent extends Event {
    public final ServerLevel level;
    public final TerraVitaApi.Calendar date;
    public CalendarEvent(ServerLevel level,TerraVitaApi.Calendar date) { this.level=level; this.date=date; }
}
