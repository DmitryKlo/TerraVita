package dev.terravita;

import com.mojang.logging.LogUtils;
import dev.terravita.api.*;
import dev.terravita.api.TerraVitaApi.*;
import dev.terravita.api.RegisterIntegrationsEvent.Meter;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Integer readings for functions, command blocks, map makers and Java add-ons. */
final class Metrics {
    private final Map<ResourceLocation,Metric> descriptions=new TreeMap<>();
    private final Map<ResourceLocation,Meter> readers=new HashMap<>();
    private final Set<ResourceLocation> sampling=new HashSet<>();
    private final Set<ResourceLocation> disabled=new HashSet<>();
    private static Metrics current;

    static void start(RegisterIntegrationsEvent event) {
        var metrics=new Metrics();
        event.meters().forEach((id,entry)->metrics.add(id,entry.metric(),entry.reader()));
        current=metrics;
    }
    static void reset() { current=null; }
    static Map<ResourceLocation,Metric> list(ServerLevel level) {
        return !EcosystemBridge.ready(level) || current==null ? Map.of() : Collections.unmodifiableMap(current.descriptions);
    }
    static OptionalInt read(ServerLevel level,BlockPos at,ResourceLocation id) {
        if (current==null || !EcosystemBridge.ready(level) || Patch.loaded(level,at)==null)
            return OptionalInt.empty();
        return current.sample(level,at,id);
    }
    private OptionalInt sample(ServerLevel level,BlockPos at,ResourceLocation id) {
        var reader=readers.get(id);
        if (reader==null || disabled.contains(id) || !sampling.add(id)) return OptionalInt.empty();
        try {
            return Objects.requireNonNull(Callbacks.call(()->reader.read(level,at.immutable())));
        } catch (RuntimeException ex) {
            disabled.add(id);
            LogUtils.getLogger().error("[TerraVita] Disabled meter {}",id,ex);
            return OptionalInt.empty();
        } finally { sampling.remove(id); }
    }

    private void add(ResourceLocation id,Metric metric,Meter reader) {
        descriptions.put(id,metric);
        readers.put(id,reader);
    }
    private <T> void add(String name,int scale,String unit,BiFunction<ServerLevel,BlockPos,Optional<T>> query,
                         ToDoubleFunction<T> value) {
        add(ResourceLocation.fromNamespaceAndPath("terravita",name),new Metric(scale,unit),(l,q)->{
            T found=query.apply(l,q).orElse(null);
            if (found==null) return OptionalInt.empty();
            long raw=Math.round(scale*value.applyAsDouble(found));
            return OptionalInt.of(Math.clamp(raw,Integer.MIN_VALUE,Integer.MAX_VALUE));
        });
    }
    private void soil(String key,ToDoubleFunction<SoilSample> value) {
        add("soil."+key,1000,"fraction",SoilApi::sample,value);
    }
    private void habitat(String key,ToDoubleFunction<HabitatSample> value) {
        add("habitat."+key,1000,"fraction",SoilApi::habitat,value);
    }
    private void plant(String key,int scale,String unit,ToDoubleFunction<Plant> value) {
        add("plant."+key,scale,unit,TerraVitaApi::plantAt,value);
    }
    private void tree(String key,ToDoubleFunction<Tree> value) {
        add("tree."+key,1,"blocks",(l,q)->TerraVitaApi.plantAt(l,q).flatMap(Plant::tree),value);
    }
    private void bees(String key,ToDoubleFunction<Bees> value) {
        add("bees."+key,1,"count",TerraVitaApi::bees,value);
    }

    private Metrics() {
        soil("quality",SoilSample::quality);
        soil("moisture",SoilSample::moisture);
        soil("nutrients",SoilSample::nutrients);
        soil("organic",SoilSample::organicMatter);
        soil("drainage",SoilSample::drainage);
        add("soil.ph",1000,"pH",SoilApi::sample,SoilSample::pH);
        add("soil.flooded",1,"boolean",SoilApi::sample,v->v.flooded()?1:0);
        habitat("density",HabitatSample::density);
        habitat("canopy",HabitatSample::canopy);
        habitat("succession",HabitatSample::succession);
        add("habitat.temperature",1000,"C",SoilApi::habitat,HabitatSample::temperature);
        add("habitat.groundwater",1000,"blocks",SoilApi::habitat,HabitatSample::groundwaterDepth);
        add("habitat.light",1,"light",SoilApi::habitat,HabitatSample::light);
        plant("age",1,"ticks",Plant::ageTicks);
        plant("lifespan",1,"days",Plant::lifespanDays);
        plant("flowering",1,"boolean",p->p.flowering()?1:0);
        plant("covered",1,"boolean",p->p.covered()?1:0);
        plant("disease",1000,"fraction",p->p.health().disease());
        plant("beetles",1000,"fraction",p->p.health().beetles());
        plant("stress",1,"ticks",p->p.health().stressTicks());
        plant("burning",1,"ticks",p->p.health().burningTicks());
        plant("pollinated",1,"ticks",p->p.health().pollinatedTicks());
        tree("logs",Tree::logs);
        tree("leaves",Tree::liveLeaves);
        tree("limit",Tree::blockLimit);
        tree("crown",Tree::crownWidth);
        tree("height",Tree::targetHeight);
        bees("total",Bees::total);
        bees("flying",Bees::flying);
        bees("inside",Bees::inside);
        bees("nests",Bees::managedNests);
        add("nest.food",1000,"food",TerraVitaApi::colonyAt,Colony::stores);
        add("nest.strength",1,"count",TerraVitaApi::colonyAt,Colony::strength);
        add("seeds.count",1,"count",TerraVitaApi::seedsAt,Seeds::count);
        add("river.speed",1000,"speed",TerraVitaApi::flow,Flow::meanSpeed);
        add("calendar.day",1,"days",(l,q)->TerraVitaApi.calendar(l),TerraVitaApi.Calendar::day);
        add("calendar.season",1,"season",(l,q)->TerraVitaApi.calendar(l),v->switch(v.season()) {
            case SPRING->1; case SUMMER->2; case AUTUMN->3; case WINTER->4;
        });
    }
}
