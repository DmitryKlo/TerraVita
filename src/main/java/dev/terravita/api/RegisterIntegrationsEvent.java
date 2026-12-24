package dev.terravita.api;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.Event;

/**
 * Posted once per server on NeoForge.EVENT_BUS before worlds open. Providers
 * run on the server thread and must not modify the world or request chunks.
 * IDs determine deterministic ordering. Re-register on the next server start.
 */
public final class RegisterIntegrationsEvent extends Event {
    public final MinecraftServer server;
    private final Map<ResourceLocation,Microclimate> climates=new TreeMap<>();
    private final Map<ResourceLocation,Measurement> meters=new TreeMap<>();
    private final Map<String,Protection> protection=new TreeMap<>();

    public RegisterIntegrationsEvent(MinecraftServer server) { this.server=server; }

    /** Model temperature in degrees Celsius and an additive equilibrium moisture offset. */
    public record Conditions(float temperature,boolean raining,float moistureOffset) {
        public Conditions {
            if (!Float.isFinite(temperature) || !Float.isFinite(moistureOffset) ||
                    Math.abs(temperature)>250 || Math.abs(moistureOffset)>1)
                throw new IllegalArgumentException("Invalid climate conditions");
        }
    }
    @FunctionalInterface public interface Microclimate {
        Conditions apply(ServerLevel level,BlockPos soil,Conditions previous);
    }
    @FunctionalInterface public interface Protection {
        boolean allows(ServerLevel level,BlockPos pos,HabitatEditEvent.Kind operation);
    }

    @FunctionalInterface public interface Meter {
        OptionalInt read(ServerLevel level,BlockPos pos);
    }
    public record Measurement(TerraVitaApi.Metric metric,Meter reader) {}

    /** Expose a read-only value to both Java and /terravita read on a loaded block. */
    public void meter(ResourceLocation id,TerraVitaApi.Metric metric,Meter reader) {
        if (id.getNamespace().equals("terravita") || id.getNamespace().equals("minecraft"))
            throw new IllegalArgumentException("Use your own namespace for a meter");
        var value=new Measurement(Objects.requireNonNull(metric),Objects.requireNonNull(reader));
        if (meters.putIfAbsent(id,value)!=null) throw new IllegalArgumentException("Duplicate meter "+id);
    }
    public Map<ResourceLocation,Measurement> meters() { return Collections.unmodifiableMap(meters); }

    /** For example, season-aware greenhouse heating or irrigation. */
    public void microclimate(ResourceLocation id,Microclimate provider) {
        if (climates.putIfAbsent(Objects.requireNonNull(id),Objects.requireNonNull(provider))!=null)
            throw new IllegalArgumentException("Duplicate climate provider "+id);
    }

    /** Supply the protection mod's actual mod id, even for a separate compatibility addon. */
    public void protection(String modId,Protection provider) {
        if (protection.putIfAbsent(Objects.requireNonNull(modId),Objects.requireNonNull(provider))!=null)
            throw new IllegalArgumentException("Duplicate protection provider "+modId);
    }

    public Map<ResourceLocation,Microclimate> climates() { return Collections.unmodifiableMap(climates); }
    public Map<String,Protection> protections() { return Collections.unmodifiableMap(protection); }
}
