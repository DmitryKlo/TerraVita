package dev.terravita;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;

/** Write the effective profile in the same format accepted by the loader. */
final class ProfileExport {
    static String render(Rules.Snapshot current) {
        var out=new JsonObject();
        out.addProperty("format",1);
        var settings=new JsonObject();
        current.settings().forEach((r,n)->{
            if (r.toggle) settings.addProperty(r.key,n.intValue()!=0);
            else settings.addProperty(r.key,n);
        });
        out.add("settings",settings);
        var species=new JsonObject();
        current.profiles().forEach((s,p)->{
            if (s.available()) species.add(s.key.toString(),entry(s,p));
        });
        out.add("species",species);
        var items=new JsonObject();
        new TreeMap<>(current.items()).forEach((k,s)->{
            if (s.available()) items.addProperty(k.toString(),s.key.toString());
        });
        out.add("items",items);
        var soils=new JsonObject();
        current.soils().entrySet().stream().sorted(Comparator.comparing(e->key(e.getKey()))).forEach(e->{
            var soil=new JsonObject();
            var g=e.getValue();
            soil.addProperty("drainage",g.drainage());
            soil.addProperty("nutrients",g.food());
            soil.addProperty("organicMatter",g.humus());
            soil.addProperty("ph",g.ph());
            soils.add(key(e.getKey()),soil);
        });
        out.add("soils",soils);
        var biomes=new JsonObject();
        new TreeMap<>(current.biomes()).forEach((id,c)->{
            var biome=new JsonObject();
            biome.addProperty("temperatureOffset",c.temperatureOffset());
            biome.addProperty("moistureOffset",c.moistureOffset());
            biomes.add(id.toString(),biome);
        });
        out.add("biomes",biomes);
        return new GsonBuilder().setPrettyPrinting().create().toJson(out)+"\n";
    }
    private static String key(Block block) { return BuiltInRegistries.BLOCK.getKey(block).toString(); }
    private static void selectors(JsonObject o,String key,Set<String> values) {
        var list=new JsonArray();
        values.stream().sorted().forEach(list::add);
        o.add(key,list);
    }
    private static JsonObject entry(Species s,Species.Profile p) {
        var out=new JsonObject();
        if (s.custom()) {
            out.addProperty("template",s.base().key.toString());
            if (p.stem()!=null) out.addProperty("stem",key(p.stem()));
            if (p.foliage()!=null) out.addProperty("foliage",key(p.foliage()));
        }
        out.addProperty("enabled",p.enabled());
        out.addProperty("pioneer",p.pioneer());
        if (s.tree()) {
            out.addProperty("natural",p.natural());
            out.addProperty("evergreen",p.evergreen());
            out.addProperty("size",p.size());
            out.addProperty("height",p.shape().height());
            out.addProperty("minCrown",p.shape().minCrown());
            out.addProperty("maxCrown",p.shape().maxCrown());
            out.addProperty("branching",p.shape().branching());
        }
        var t=p.traits();
        out.addProperty("minMoisture",p.water());
        out.addProperty("minNutrients",p.food());
        out.addProperty("minLight",p.light());
        out.addProperty("minTemperature",t.low());
        out.addProperty("maxTemperature",t.high());
        out.addProperty("minPh",t.phMin());
        out.addProperty("maxPh",t.phMax());
        out.addProperty("resistance",t.resistance());
        out.addProperty("growthRate",p.growth());
        out.addProperty("maturityDays",t.mature());
        out.addProperty("lifespanDays",t.age());
        out.addProperty("dispersal",t.vector().name().toLowerCase(Locale.ROOT));
        out.addProperty("seedChance",p.seeds());
        out.addProperty("nectar",p.nectar());
        var seasons=new JsonArray();
        p.flowers().stream().sorted().forEach(f->seasons.add(f.name().toLowerCase(Locale.ROOT)));
        out.add("flowering",seasons);
        selectors(out,"biomes",p.placement().biomes().names());
        selectors(out,"excludeBiomes",p.placement().excluded().names());
        selectors(out,"substrates",p.placement().substrates().names());
        return out;
    }
}
