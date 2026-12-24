package dev.terravita;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;

/** Compiled selectors used when a plant establishes, never to evict an existing one. */
record Placement(Filter<Biome> biomes,Filter<Biome> excluded,Filter<Block> substrates) {
    static final Placement ANY=new Placement(Filter.empty(),Filter.empty(),Filter.empty());

    boolean accepts(ServerLevel level,BlockPos soil) {
        if (!substrates.names.isEmpty() && !substrates.matches(level.getBlockState(soil).getBlockHolder())) return false;
        if (biomes.names.isEmpty() && excluded.names.isEmpty()) return true;
        var biome=level.getBiome(soil);
        return (biomes.names.isEmpty() || biomes.matches(biome)) && !excluded.matches(biome);
    }

    Placement patch(JsonObject o,RegistryAccess access) {
        return new Placement(biomes.patch(o,"biomes",Registries.BIOME,access),
                excluded.patch(o,"excludeBiomes",Registries.BIOME,access),
                substrates.patch(o,"substrates",Registries.BLOCK,access));
    }

    record Filter<T>(Set<String> names,Set<ResourceKey<T>> ids,Set<TagKey<T>> tags) {
        static <T> Filter<T> empty() { return new Filter<>(Set.of(),Set.of(),Set.of()); }
        boolean matches(Holder<T> value) {
            if (!ids.isEmpty() && value.unwrapKey().filter(ids::contains).isPresent()) return true;
            for (var tag:tags) if (value.is(tag)) return true;
            return false;
        }
        Filter<T> patch(JsonObject o,String field,ResourceKey<Registry<T>> kind,RegistryAccess access) {
            if (!o.has(field)) return this;
            if (!o.get(field).isJsonArray()) throw new IllegalArgumentException(field+" must be an array");
            var names=new HashSet<String>();
            var ids=new HashSet<ResourceKey<T>>();
            var tags=new HashSet<TagKey<T>>();
            for (var e:o.getAsJsonArray(field)) {
                String name=JsonInput.string(e,field);
                if (!names.add(name)) throw new IllegalArgumentException("Duplicate "+field+" selector "+name);
                if (name.startsWith("#")) tags.add(TagKey.create(kind,JsonInput.id(name.substring(1))));
                else {
                    ResourceLocation id=JsonInput.id(name);
                    if (!access.registryOrThrow(kind).containsKey(id))
                        throw new IllegalArgumentException("Unknown "+field+" id "+id);
                    ids.add(ResourceKey.create(kind,id));
                }
            }
            return new Filter<>(Set.copyOf(names),Set.copyOf(ids),Set.copyOf(tags));
        }
    }
}
