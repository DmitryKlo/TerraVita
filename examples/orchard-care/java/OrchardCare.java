package example.orchard;

import dev.terravita.api.GrowthEvent;
import dev.terravita.api.RegisterProfilesEvent;
import dev.terravita.api.RegisterIntegrationsEvent;
import java.util.OptionalInt;
import dev.terravita.api.SoilApi;
import dev.terravita.api.TerraVitaApi;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/** Independent consumer. Compile against the API JAR and run with the complete mod. */
@Mod("orchardcare")
public final class OrchardCare {
    public OrchardCare() {
        NeoForge.EVENT_BUS.addListener(OrchardCare::defaults);
        NeoForge.EVENT_BUS.addListener(OrchardCare::boostPollinatedTrees);
        NeoForge.EVENT_BUS.addListener(OrchardCare::meters);
    }

    private static void defaults(RegisterProfilesEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath("orchardcare","cherry"), """
                {
                  "format": 1,
                  "species": {
                    "terravita:cherry": { "flowering": ["spring", "summer"] }
                  }
                }
                """);
    }

    // /terravita read orchardcare:water_deficit X Y Z
    private static void meters(RegisterIntegrationsEvent event) {
        var id=ResourceLocation.fromNamespaceAndPath("orchardcare","water_deficit");
        event.meter(id,new TerraVitaApi.Metric(1000,"fraction"),(level,pos)->{
            var sample=SoilApi.sample(level,pos).orElse(null);
            if (sample==null) return OptionalInt.empty();
            return OptionalInt.of(Math.round(Math.max(0,.6f-sample.moisture())*1000));
        });
    }

    private static void boostPollinatedTrees(GrowthEvent event) {
        var plant=TerraVitaApi.plantAt(event.level,event.root).orElse(null);
        if (plant==null || plant.health().pollinatedTicks()==0) return;
        var soil=SoilApi.sample(event.level,plant.soil()).orElse(null);
        if (soil!=null && !soil.flooded() && soil.quality()>=.45f)
            event.setMultiplier(Math.min(16,event.multiplier()*1.25));
    }
}
