package dev.terravita;

import com.google.gson.*;
import dev.terravita.api.TerraVitaApi.BiomeClimate;
import net.minecraft.core.registries.Registries;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static dev.terravita.JsonInput.*;

/** A candidate is private to one load. No live profiles are mutated during validation. */
final class RuleBuilder {
    private final Map<Rule,Number> settings=new EnumMap<>(Rule.class);
    private final Map<Species,Species.Profile> profiles=new LinkedHashMap<>();
    private final Map<ResourceLocation,Species> byId=new LinkedHashMap<>();
    private final Map<ResourceLocation,Species> items=new LinkedHashMap<>();
    private final Map<Block,Soils.Ground> soils=new IdentityHashMap<>();
    private final Map<ResourceLocation,BiomeClimate> biomes=new HashMap<>();
    private final List<String> sources=new ArrayList<>();

    private final net.minecraft.core.RegistryAccess access;
    RuleBuilder(net.minecraft.core.RegistryAccess access) {
        this.access=access;
        for (Rule rule:Rule.values()) settings.put(rule,rule.initial);
        for (Species s:Species.values()) {
            profiles.put(s,s.defaults);
            byId.put(s.key,s);
        }
    }

    Rules.Snapshot finish(long revision) {
        if (settings.get(Rule.STORAGE).doubleValue() < Math.max(settings.get(Rule.BROOD).doubleValue(),
                settings.get(Rule.SWARM).doubleValue()))
            throw new IllegalArgumentException("bees.storage must cover broodReserve and swarmReserve");
        var materials=new IdentityHashMap<Species,Species.Material>();
        profiles.forEach((s,p)->{
            var stem=s.stem(p);
            var foliage=s.foliage(p);
            if (foliage!=Blocks.AIR && (!s.tree() || stem!=Blocks.AIR))
                materials.put(s,new Species.Material(stem,foliage));
        });
        return new Rules.Snapshot(revision,Collections.unmodifiableMap(settings),
                Collections.unmodifiableMap(profiles),Map.copyOf(materials),Collections.unmodifiableMap(byId),
                Map.copyOf(items),Map.copyOf(soils),Map.copyOf(biomes),NaturalTrees.compile(profiles),List.copyOf(sources));
    }

    void apply(String source,JsonObject root) {
        try {
            if (root.has("settings")) settings(object(root.get("settings"),"settings"));
            if (root.has("species")) for (var e:object(root.get("species"),"species").entrySet()) {
                try { species(id(e.getKey()),object(e.getValue(),e.getKey())); }
                catch (IllegalArgumentException ex) { throw new IllegalArgumentException(e.getKey()+": "+ex.getMessage()); }
            }
            if (root.has("soils")) for (var e:object(root.get("soils"),"soils").entrySet()) {
                Block block=block(id(e.getKey()));
                var o=object(e.getValue(),e.getKey());
                keys(o,"drainage","nutrients","organicMatter","ph");
                var g=soils.get(block);
                if (g==null) g=Soils.baseline(block.defaultBlockState());
                if (g==null) g=new Soils.Ground(.54f,.63f,.46f,6.5f);
                soils.put(block,new Soils.Ground((float)number(o,"drainage",g.drainage(),0,1),
                        (float)number(o,"nutrients",g.food(),0,1),
                        (float)number(o,"organicMatter",g.humus(),0,1),(float)number(o,"ph",g.ph(),3.5,8.7)));
            }
            if (root.has("biomes")) for (var e:object(root.get("biomes"),"biomes").entrySet()) {
                var biome=id(e.getKey());
                if (!access.registryOrThrow(Registries.BIOME).containsKey(biome))
                    throw new IllegalArgumentException("Unknown biome "+biome);
                var o=object(e.getValue(),e.getKey());
                keys(o,"temperatureOffset","moistureOffset");
                var previous=biomes.getOrDefault(biome,new BiomeClimate(0,0));
                biomes.put(biome,new BiomeClimate(
                        (float)number(o,"temperatureOffset",previous.temperatureOffset(),-50,50),
                        (float)number(o,"moistureOffset",previous.moistureOffset(),-1,1)));
            }
            if (root.has("items")) for (var e:object(root.get("items"),"items").entrySet()) {
                var key=id(e.getKey());
                var item=BuiltInRegistries.ITEM.getOptional(key).orElse(Items.AIR);
                if (item==Items.AIR || item==Items.STICK || key.getNamespace().equals("terravita"))
                    throw new IllegalArgumentException("Unknown or reserved item "+key);
                var s=byId.get(id(string(e.getValue(),e.getKey())));
                if (s==null || !s.custom() && !s.available())
                    throw new IllegalArgumentException("Unknown or unavailable species for "+key);
                items.put(key,s);
            }
            sources.add(source);
        } catch (IllegalArgumentException e) { throw new IllegalArgumentException(source+": "+e.getMessage()); }
    }

    private void settings(JsonObject o) {
        var left=new HashSet<>(o.keySet());
        for (Rule r:Rule.values()) if (left.remove(r.key)) {
            if (r.toggle) settings.put(r,flag(o,r.key,false)?1:0);
            else if (r.integral()) settings.put(r,integer(o,r.key,0,(int)r.min,(int)r.max));
            else settings.put(r,number(o,r.key,0,r.min,r.max));
        }
        if (!left.isEmpty()) throw new IllegalArgumentException("Unknown settings "+left);
    }

    private static Block block(ResourceLocation id) {
        Block b=BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.AIR);
        var state=b.defaultBlockState();
        if (state.isAir() || state.hasBlockEntity() || !state.getFluidState().isEmpty())
            throw new IllegalArgumentException("Unknown or unsupported block "+id);
        return b;
    }

    private void species(ResourceLocation key,JsonObject o) {
        keys(o,"template","stem","foliage","enabled","pioneer","natural","minMoisture","minNutrients",
                "minLight","resistance","minTemperature","maxTemperature","minPh","maxPh","dispersal",
                "maturityDays","lifespanDays","evergreen","flowering","nectar","growthRate","size","seedChance",
                "height","branching","minCrown","maxCrown","biomes","excludeBiomes","substrates");
        Species s=byId.get(key);
        boolean newSpecies=s==null;
        if (o.has("template")) {
            Species base=byId.get(id(string(o.get("template"),"template")));
            if (base==null || base.custom()) throw new IllegalArgumentException("Expected a built-in template");
            if (newSpecies) {
                if (Set.of("terravita","minecraft").contains(key.getNamespace()))
                    throw new IllegalArgumentException("Use your own namespace for new species");
                if (byId.size()>=512) throw new IllegalArgumentException("Species registry is full");
                s=Species.custom(key,base.form);
                byId.put(key,s);
            } else if (base.form!=s.form) throw new IllegalArgumentException("Cannot change an existing template");
        }
        if (s==null) throw new IllegalArgumentException("Unknown species. New species need a template");
        var p=profiles.getOrDefault(s,s.defaults);
        var t=p.traits();
        Block stem=p.stem(),leaves=p.foliage();
        if ((o.has("stem") || o.has("foliage")) && !s.custom())
            throw new IllegalArgumentException("Use a new species id to replace blocks");
        if (!s.tree() && (o.has("stem") || o.has("size") || o.has("natural") || o.has("evergreen") ||
                o.has("height") || o.has("branching") || o.has("minCrown") || o.has("maxCrown")))
            throw new IllegalArgumentException("Tree-only field on an herb");
        if (o.has("stem")) {
            stem=block(id(string(o.get("stem"),"stem")));
            if (!stem.defaultBlockState().hasProperty(BlockStateProperties.AXIS))
                throw new IllegalArgumentException("stem must have an axis");
        }
        if (o.has("foliage")) {
            leaves=block(id(string(o.get("foliage"),"foliage")));
            if (s.tree() ? !(leaves instanceof LeavesBlock) :
                    !(leaves instanceof BushBlock) || leaves instanceof SaplingBlock || leaves instanceof CropBlock ||
                            leaves.defaultBlockState().is(net.minecraft.tags.BlockTags.CROPS) ||
                            leaves.defaultBlockState().is(net.minecraft.tags.BlockTags.SAPLINGS))
                throw new IllegalArgumentException("Expected leaves for trees or a non-crop bush for herbs");
        }
        if (s.custom() && !s.base().available() && (leaves==null || s.tree() && stem==null))
            throw new IllegalArgumentException("Unavailable template blocks. Specify all blocks or use requires");
        var vector=t.vector();
        if (o.has("dispersal")) vector=Species.Vector.valueOf(string(o.get("dispersal"),"dispersal").toUpperCase(Locale.ROOT));
        Set<Waters.Season> flowers=p.flowers();
        if (o.has("flowering")) {
            if (!o.get("flowering").isJsonArray()) throw new IllegalArgumentException("flowering must be an array");
            var seasons=EnumSet.noneOf(Waters.Season.class);
            for (var element:o.getAsJsonArray("flowering")) {
                var season=Waters.Season.valueOf(string(element,"flowering").toUpperCase(Locale.ROOT));
                if (season==Waters.Season.ANY || !seasons.add(season))
                    throw new IllegalArgumentException("Expected distinct flowering seasons");
            }
            flowers=Set.copyOf(seasons);
        }
        var traits=new Species.Traits((float)number(o,"resistance",t.resistance(),0,1),
                integer(o,"minTemperature",t.low(),-100,100),integer(o,"maxTemperature",t.high(),-100,100),
                (float)number(o,"minPh",t.phMin(),0,14),(float)number(o,"maxPh",t.phMax(),0,14),vector,
                integer(o,"maturityDays",t.mature(),1,9999),integer(o,"lifespanDays",t.age(),2,10000));
        if (traits.low()>traits.high() || traits.phMin()>traits.phMax() || traits.mature()>=traits.age())
            throw new IllegalArgumentException("Inverted temperature, pH or maturity range");
        var shape=new Species.Shape(number(o,"height",p.shape().height(),.5,2),
                number(o,"branching",p.shape().branching(),.1,4),
                integer(o,"minCrown",p.shape().minCrown(),3,TreeSize.MAX_WIDTH),
                integer(o,"maxCrown",p.shape().maxCrown(),3,TreeSize.MAX_WIDTH));
        if (shape.minCrown()>shape.maxCrown()) throw new IllegalArgumentException("Inverted crown range");
        profiles.put(s,new Species.Profile(traits,number(o,"minMoisture",p.water(),.001,1),
                number(o,"minNutrients",p.food(),.001,1),integer(o,"minLight",p.light(),0,15),
                flag(o,"evergreen",p.evergreen()),flowers,flag(o,"nectar",p.nectar()),
                flag(o,"enabled",p.enabled()),flag(o,"pioneer",newSpecies?false:p.pioneer()),
                flag(o,"natural",newSpecies?false:p.natural()),number(o,"growthRate",p.growth(),.01,16),
                number(o,"size",p.size(),.5,3),number(o,"seedChance",p.seeds(),0,1),stem,leaves,
                shape,p.placement().patch(o,access)));
    }
}
