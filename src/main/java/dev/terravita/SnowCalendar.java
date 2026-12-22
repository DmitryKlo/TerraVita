package dev.terravita;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.Tags;
import sereneseasons.api.season.Season;
import sereneseasons.api.season.SeasonHelper;
import sereneseasons.init.ModConfig;

/** Shared by atmospheric precipitation, vanilla snow checks and the surface pass.
 * Referenced only when Serene Seasons is present. */
public final class SnowCalendar {
    private static final TagKey<Biome> NATURAL=TagKey.create(Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath("terravita","natural_snow"));

    private SnowCalendar() {}

    private static boolean exemptBiome(Holder<Biome> biome) {
        if (biome.is(NATURAL)) return true;
        // The vanilla mountain group also contains meadows, groves and cherry forests.
        // Explicit vanilla exceptions live in the pack. Accept modded mountain tags, too.
        return biome.is(Tags.Biomes.IS_MOUNTAIN) &&
                biome.unwrapKey().map(k->!k.location().getNamespace().equals("minecraft")).orElse(false);
    }

    public static boolean natural(Level level,Holder<Biome> biome,BlockPos at) {
        if (exemptBiome(biome)) return true;
        if (!biome.is(Biomes.FROZEN_OCEAN) && !biome.is(Biomes.DEEP_FROZEN_OCEAN)) return false;
        // A frozen ocean biome can extend onto a gravel beach or a ship. Match the
        // actual iceberg surface both when rendering high above it and at ground level.
        int x=at.getX(),z=at.getZ();
        var chunk=level.getChunkSource().getChunkNow(x>>4,z>>4);
        if (chunk==null) return false;
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x&15,z&15);
        if (y<level.getMinBuildHeight()) return false;
        var pos=new BlockPos(x,y,z);
        var surface=chunk.getBlockState(pos);
        while (surface.is(Blocks.SNOW) && pos.getY()>level.getMinBuildHeight()) {
            pos=pos.below();
            surface=chunk.getBlockState(pos);
        }
        return surface.is(Blocks.PACKED_ICE) || surface.is(Blocks.BLUE_ICE) || surface.is(Blocks.SNOW_BLOCK);
    }

    public static boolean enabled(LevelReader reader) {
        return reader instanceof Level level && level.dimension()==Level.OVERWORLD &&
                ModConfig.seasons.generateSnowAndIce &&
                ModConfig.seasons.isDimensionWhitelisted(level.dimension());
    }

    public static boolean managed(LevelReader reader,Holder<Biome> biome,BlockPos at) {
        return enabled(reader) && !natural((Level)reader,biome,at);
    }

    public static boolean winterPrecipitation(Level level,Holder<Biome> biome) {
        // Serene asks about dry biomes without providing a position. Frozen
        // oceans already support precipitation and need no special handling here.
        return enabled(level) && !exemptBiome(biome) && winter(level);
    }

    public static boolean winter(LevelReader level) {
        return SeasonHelper.getSeasonState((Level)level).getSeason()==Season.WINTER;
    }
}
