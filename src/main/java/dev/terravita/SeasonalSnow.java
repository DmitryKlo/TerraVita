package dev.terravita;

import dev.terravita.api.HabitatEditEvent;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ServerLevelData;

/** Extra seasonal samples only in ticking chunks. Never replay an entire world tick. */
final class SeasonalSnow {
    private static final int SIDE=7, AREA=SIDE*SIDE;
    private static final int MAX_CHUNKS=196, MAX_SAMPLES=1024, MAX_EDITS=160;
    private static final long TIME_NS=1_500_000L;
    private static final LongOpenHashSet visited=new LongOpenHashSet();
    private static final RandomSource random=RandomSource.create();
    private static int cursor;
    static long samples,placed,thawed,frozen,opened;

    static void reset() {
        cursor=0;
        samples=placed=thawed=frozen=opened=0;
        visited.clear();
    }

    static void advanceRain(ServerLevel level,int extra) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_WEATHER_CYCLE) ||
                !(level.getLevelData() instanceof ServerLevelData data) || data.getClearWeatherTime()>0) return;
        // Leave transitions, precipitation strength and seasonal min/max bounds to vanilla and Serene.
        // Never shorten a player-requested clear period or accelerate the lightning timer.
        if (data.getRainTime()>1) data.setRainTime(Math.max(1,data.getRainTime()-extra));
    }

    static void tick(ServerLevel level,int extra,float meltRate) {
        int players=level.players().size();
        if (players==0 || extra<=0) return;
        int layers=Math.clamp(level.getGameRules().getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT),0,8);
        boolean snowing=level.isRaining() && layers>0;
        // Vanilla tries precipitation once per 48 random ticks per chunk. Serene supplies melt rolls.
        double cold=Math.max(0,level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING))*(extra/48.0);
        double warm=Math.max(0,meltRate)*extra;
        double rate=Math.max(cold,warm);
        if (rate==0) return;
        int slots=Math.min(MAX_CHUNKS,players*AREA);
        double quota=Math.min(rate,MAX_SAMPLES/(double)slots);
        int checked=0,changed=0;
        long end=System.nanoTime()+TIME_NS;
        visited.clear();
        for (int i=0;i<slots;i++) {
            int index=Math.floorMod(cursor++,players*AREA);
            var player=level.players().get(index%players);
            if (player.isSpectator()) continue;
            ChunkPos center=player.chunkPosition();
            int cell=index/players, cx=center.x+cell%SIDE-SIDE/2, cz=center.z+cell/SIDE-SIDE/2;
            long key=ChunkPos.asLong(cx,cz);
            if (!visited.add(key) || !level.getChunkSource().isPositionTicking(key)) continue;
            LevelChunk chunk=level.getChunkSource().getChunkNow(cx,cz);
            if (chunk==null) continue;
            Patch patch=Patch.existing(chunk);
            if (patch!=null && patch.protectedArea) continue;
            int tries=(int)(quota+random.nextDouble());
            for (int j=0;j<tries;j++) {
                int col=random.nextInt(256);
                double roll=random.nextDouble()*rate;
                samples++;
                if (sample(level,chunk,patch,col&15,col>>4,roll<cold,roll<warm,snowing?layers:0)) changed++;
                if (++checked>=MAX_SAMPLES || changed>=MAX_EDITS) return;
            }
            if (System.nanoTime()>=end) return;
        }
    }

    static boolean sample(ServerLevel level,LevelChunk chunk,Patch patch,int x,int z,
                          boolean cold,boolean warm,int layers) {
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
        if (y<level.getMinBuildHeight() || y+1>=level.getMaxBuildHeight()) return false;
        var highest=chunk.getPos().getBlockAt(x,y,z);
        var ground=WinterCover.ground(highest,chunk.getBlockState(highest));
        if (ground.getY()<level.getMinBuildHeight()) return false;
        var surface=chunk.getBlockState(ground);
        BlockPos at=ground.above();
        var top=chunk.getBlockState(at);
        // A spring canopy can grow back before snow below it has thawed.
        if (warm && surface.is(BlockTags.LEAVES) && !top.is(Blocks.SNOW)) {
            int under=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
            if (under>=level.getMinBuildHeight() && under<y) {
                var covered=chunk.getPos().getBlockAt(x,under+1,z);
                if (chunk.getBlockState(covered).is(Blocks.SNOW) && melt(level,patch,covered,false)) return true;
            }
        }
        if (warm && (top.is(Blocks.SNOW) || WinterCover.snowlogged(top)) && melt(level,patch,at,false)) return true;
        if (warm && surface.is(Blocks.ICE) && melt(level,patch,ground,true)) return true;
        boolean cover=WinterCover.eligible(top);
        if (!cold || (!surface.is(Blocks.WATER) && layers==0) ||
                (!top.isAir() && !top.is(Blocks.SNOW) && !cover) ||
                (top.is(Blocks.SNOW) && top.getValue(SnowLayerBlock.LAYERS)>=layers)) return false;
        if (patch!=null && patch.habitat.placed.contains(ground)) return false;
        if (surface.is(BlockTags.LEAVES) && SeasonalFoliage.pending(level,patch,ground) &&
                SnowCalendar.winter(level)) return false;
        var biome=level.getBiome(at);
        if (biome.is(sereneseasons.init.ModTags.Biomes.BLACKLISTED_BIOMES) &&
                !SnowCalendar.managed(level,biome,at)) return false;
        if (surface.is(Blocks.WATER)) {
            if (biome.is(sereneseasons.init.ModTags.Biomes.BLACKLISTED_BIOMES) ||
                    SnowCalendar.managed(level,biome,at) && !SnowCalendar.winter(level) ||
                    sereneseasons.season.SeasonHooks.getBiomeTemperature(level,biome,at)>=0.15f ||
                    !surface.getFluidState().isSource() || !top.isAir() || !level.isAreaLoaded(ground,1) ||
                    !editable(level,patch,ground) || !editable(level,patch,at)) return false;
            // Both of Dynamic Waters' river-ice hooks run on this vanilla path.
            level.tickPrecipitation(ground);
            if (!chunk.getBlockState(ground).is(Blocks.ICE)) return false;
            frozen++;
            if (chunk.getBlockState(at).is(Blocks.SNOW)) placed++;
            return true;
        }
        if (surface.is(Blocks.FARMLAND) || surface.hasBlockEntity() ||
                sereneseasons.season.SeasonHooks.getPrecipitationAtSeasonal(level,biome,at)!=Biome.Precipitation.SNOW ||
                BeePopulation.entrance(level,at) || !editable(level,patch,at)) return false;
        var next=Blocks.SNOW.defaultBlockState();
        // Biome.shouldSnow requires air or an existing layer. Ground cover
        // uses the same light, season and support checks with an occupied cell.
        if (cover) {
            if (level.getBrightness(LightLayer.BLOCK,at)>=10 || !next.canSurvive(level,at) ||
                    !WinterCover.cover(level,chunk,at,top)) return false;
            placed++;
            return true;
        }
        if (!biome.value().shouldSnow(level,at)) return false;
        if (top.is(Blocks.SNOW)) {
            next=top.setValue(SnowLayerBlock.LAYERS,top.getValue(SnowLayerBlock.LAYERS)+1);
            Block.pushEntitiesUp(top,next,level,at);
        }
        if (!level.setBlockAndUpdate(at,next)) return false;
        placed++;
        return true;
    }

    private static boolean editable(ServerLevel level,Patch patch,BlockPos at) {
        return (patch==null || !patch.habitat.placed.contains(at)) &&
                TerraVita.allowed(level,at,HabitatEditEvent.Kind.SNOW);
    }

    static boolean melt(ServerLevel level,Patch patch,BlockPos at,boolean ice) {
        var old=level.getBlockState(at);
        boolean frosted=!ice && WinterCover.snowlogged(old);
        if (!frosted && !old.is(ice?Blocks.ICE:Blocks.SNOW)) return false;
        var biome=level.getBiome(at);
        boolean managed=SnowCalendar.managed(level,biome,at);
        if (!managed && biome.is(sereneseasons.init.ModTags.Biomes.BLACKLISTED_BIOMES)) return false;
        boolean warm=managed && !SnowCalendar.winter(level) ||
                (ice ? sereneseasons.season.SeasonHooks.getBiomeTemperature(level,biome,at)>=0.15f :
                sereneseasons.season.SeasonHooks.warmEnoughToRainSeasonal(level,biome,at));
        if (ice && !waterIce(level,patch,at,managed)) return false;
        if (!warm || !editable(level,patch,at)) return false;
        var next=ice?IceBlock.meltsInto():frosted?WinterCover.uncovered(old):Blocks.AIR.defaultBlockState();
        if (!level.setBlockAndUpdate(at,next)) return false;
        if (ice) {
            level.neighborChanged(at,Blocks.WATER,at);
            opened++;
        } else thawed++;
        return true;
    }

    private static boolean waterIce(ServerLevel level,Patch patch,BlockPos at,boolean managed) {
        if (managed && patch!=null && patch.habitat.frozen.contains(at)) return true;
        var below=at.below();
        var bed=level.getBlockState(below);
        if (bed.getFluidState().is(FluidTags.WATER)) return true;
        if (!managed || patch!=null && patch.habitat.placed.contains(below)) return false;
        // A shallow pool can freeze right down to gravel, clay or rock. Avoid
        // turning isolated decorative ice in old structures into water sources.
        if (Soils.ground(bed)!=null || bed.is(BlockTags.BASE_STONE_OVERWORLD) ||
                bed.is(Blocks.ICE) || bed.is(Blocks.SANDSTONE)) return true;
        for (var direction:Woodland.SIDES) {
            var next=at.relative(direction);
            var chunk=Patch.loaded(level,next);
            if (chunk!=null && (chunk.getFluidState(next).is(FluidTags.WATER) ||
                    chunk.getBlockState(next).is(Blocks.ICE) &&
                    (bed.is(Blocks.COBBLESTONE) || bed.is(Blocks.MOSSY_COBBLESTONE)))) return true;
        }
        return false;
    }
}
