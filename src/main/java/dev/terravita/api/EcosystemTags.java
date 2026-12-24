package dev.terravita.api;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;

/** Server datapack extension points. Exclusions take precedence over inclusions. */
public final class EcosystemTags {
    private EcosystemTags() {}
    /** Additional unmanaged surface blossoms counted by the colony food model. */
    public static final TagKey<Block> NECTAR_SOURCES=block("nectar_sources");
    public static final TagKey<Block> NO_NECTAR=block("no_nectar");
    /** Additional Animal types. Fruit eaters only take animal-dispersed species. */
    public static final TagKey<EntityType<?>> GRAZERS=entity("grazers");
    public static final TagKey<EntityType<?>> FRUIT_EATERS=entity("fruit_eaters");
    public static final TagKey<EntityType<?>> NO_GRAZING=entity("no_grazing");
    public static final TagKey<Block> SNOW_COVERABLE=block("snow_coverable");
    public static final TagKey<Biome> NATURAL_SNOW=TagKey.create(Registries.BIOME,id("natural_snow"));

    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath("terravita",name); }
    private static TagKey<Block> block(String name) { return TagKey.create(Registries.BLOCK,id(name)); }
    private static TagKey<EntityType<?>> entity(String name) { return TagKey.create(Registries.ENTITY_TYPE,id(name)); }
}
