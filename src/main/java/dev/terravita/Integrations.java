package dev.terravita;

import com.mojang.logging.LogUtils;
import dev.terravita.api.HabitatEditEvent;
import dev.terravita.api.RegisterIntegrationsEvent;
import dev.terravita.api.RegisterIntegrationsEvent.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/** No provider or level references survive server shutdown. */
final class Integrations {
    private static final Set<String> CLAIMS=Set.of("ftbchunks","openpartiesandclaims","flan","cadmus","yet_another_claim_mod");
    private static final Map<ResourceLocation,Microclimate> climates=new LinkedHashMap<>();
    private static final Map<String,Protection> protections=new LinkedHashMap<>();
    private static boolean sampling;

    static void reset() {
        Metrics.reset();
        climates.clear();
        protections.clear();
        sampling=false;
    }
    static boolean start(MinecraftServer server) {
        reset();
        var event=Callbacks.post(new RegisterIntegrationsEvent(server));
        Metrics.start(event);
        climates.putAll(event.climates());
        event.protections().forEach((id,p)->{
            if (ModList.get().isLoaded(id)) protections.put(id,p);
        });
        return CLAIMS.stream().anyMatch(id->ModList.get().isLoaded(id) && !protections.containsKey(id));
    }
    static boolean allowed(ServerLevel level,BlockPos pos,HabitatEditEvent.Kind op) {
        if (protections.isEmpty()) return true;
        var at=pos.immutable();
        for (var entry:protections.entrySet()) {
            try {
                if (!Callbacks.call(()->entry.getValue().allows(level,at,op))) return false;
            } catch (RuntimeException ex) {
                TerraVita.unverifiedClaims=true;
                LogUtils.getLogger().error("[TerraVita] Protection adapter {} failed. Automatic edits locked",entry.getKey(),ex);
                return false;
            }
        }
        return true;
    }
    static boolean hasClimate() { return !climates.isEmpty() && !sampling; }
    static Conditions climate(ServerLevel level,BlockPos soil,float temp,boolean rain,float moisture) {
        var value=new Conditions(Math.clamp(temp,-250,250),rain,moisture);
        sampling=true;
        try {
            var it=climates.entrySet().iterator();
            while (it.hasNext()) {
                var entry=it.next();
                var previous=value;
                try {
                    value=Objects.requireNonNull(Callbacks.call(()->entry.getValue().apply(level,soil.immutable(),previous)));
                } catch (RuntimeException ex) {
                    LogUtils.getLogger().error("[TerraVita] Disabled climate adapter {}",entry.getKey(),ex);
                    it.remove();
                }
            }
            return value;
        } finally { sampling=false; }
    }
}
