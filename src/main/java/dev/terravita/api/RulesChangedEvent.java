package dev.terravita.api;

import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.Event;

/** Published once a new ruleset is active. During startup worlds may not yet exist. */
public final class RulesChangedEvent extends Event {
    public final MinecraftServer server;
    public final long revision;
    public RulesChangedEvent(MinecraftServer server,long revision) { this.server=server; this.revision=revision; }
}
