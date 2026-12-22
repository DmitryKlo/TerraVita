package dev.terravita;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.ServerLevelData;

/** Bounded passes at winter and spring boundaries and for newly visible chunks.
 * The queue holds coordinates, never chunks or player references. */
final class SnowCover {
    private static final Long2ObjectOpenHashMap<Pass> passes=new Long2ObjectOpenHashMap<>();
    private static final ArrayDeque<Pass> pending=new ArrayDeque<>();
    private static final int MAX_EDITS=384, MAX_COLUMNS=3072, MAX_CELLS=65536;
    private static final long TIME_NS=3_000_000;
    private static long rebuild;
    private static boolean initialized,winter,started;
    private static int changes,work;

    private static final class Pass {
        final long key;
        long queued=Long.MIN_VALUE,revisit;
        int cursor;
        Pass(long key) { this.key=key; }
    }

    static void reset() {
        passes.clear();
        pending.clear();
        initialized=started=false;
        rebuild=0;
    }

    static void forget(long key) { passes.remove(key); }

    static void tick(ServerLevel level,boolean isWinter,boolean changeWeather,int dayLength) {
        if (!initialized || winter!=isWinter) {
            reset();
            initialized=true;
            winter=isWinter;
        }
        if (level.players().isEmpty()) return;
        if (winter) {
            var rules=level.getGameRules();
            if (rules.getInt(GameRules.RULE_SNOW_ACCUMULATION_HEIGHT)<=0 ||
                    rules.getInt(GameRules.RULE_RANDOMTICKING)<=0) return;
            var data=(ServerLevelData)level.getLevelData();
            if (data.getClearWeatherTime()>0) return;
            boolean automatic=changeWeather && rules.getBoolean(GameRules.RULE_WEATHER_CYCLE);
            if (!started && automatic) {
                // Start the first snowfall now. Vanilla still fades the clouds in and controls thunder.
                if (!data.isRaining()) {
                    data.setRaining(true);
                    data.setRainTime(dayLength);
                } else if (data.getRainTime()<dayLength) data.setRainTime(dayLength);
                started=true;
            }
            if (!automatic && !level.isRaining()) return;
        }
        long deadline=System.nanoTime()+TIME_NS;
        if (level.getGameTime()>=rebuild) {
            enqueue(level);
            rebuild=level.getGameTime()+10;
        }
        changes=work=0;
        while (!pending.isEmpty()) {
            Pass pass=pending.peekFirst();
            LevelChunk chunk=level.getChunkSource().getChunkNow(ChunkPos.getX(pass.key),ChunkPos.getZ(pass.key));
            if (chunk==null || passes.get(pass.key)!=pass ||
                    !level.isAreaLoaded(chunk.getPos().getMiddleBlockPosition(level.getSeaLevel()),10)) {
                pending.removeFirst();
                continue;
            }
            Patch patch=Patch.existing(chunk);
            if (patch!=null && patch.protectedArea) {
                pending.removeFirst();
                passes.remove(pass.key);
                continue;
            }
            if (pass.cursor==0 && patch!=null && !patch.habitat.covered.isEmpty()) WinterCover.load(chunk);
            boolean complete=winter ? dust(level,chunk,patch,pass,deadline) : thaw(level,chunk,patch,pass,deadline);
            if (!complete) break;
            pass.cursor=-1;
            // Catch delayed weather updates and plants exposed after the first
            // snowfall. Never rewind an unfinished pass on a busy server.
            pass.revisit=level.getGameTime()+Math.max(240,12000/TestMode.speed);
            pending.removeFirst();
            if (System.nanoTime()>=deadline) break;
        }
    }

    // Alternate players at equal distance. Restart near the camera after travel.
    private static void enqueue(ServerLevel level) {
        pending.clear();
        int range=level.getServer().getPlayerList().getViewDistance();
        long now=level.getGameTime();
        for (int r=0;r<=range;r++) {
            for (var player:level.players()) {
                var center=player.chunkPosition();
                if (r==0) queue(level,center.x,center.z,now);
                for (int j=-r;j<r;j++) {
                    queue(level,center.x+j,center.z-r,now);
                    queue(level,center.x+r,center.z+j,now);
                    queue(level,center.x-j,center.z+r,now);
                    queue(level,center.x-r,center.z-j,now);
                }
            }
        }
    }

    private static void queue(ServerLevel level,int cx,int cz,long now) {
        long key=ChunkPos.asLong(cx,cz);
        var pass=passes.get(key);
        if (pass==null) {
            if (!TerraVita.loaded.contains(key)) return;
            pass=new Pass(key);
            passes.put(key,pass);
        }
        if (pass.cursor<0 && now>=pass.revisit) pass.cursor=0;
        if (pass.cursor>=0 && pass.queued!=now) {
            pending.addLast(pass);
            pass.queued=now;
        }
    }

    private static boolean dust(ServerLevel level,LevelChunk chunk,Patch patch,Pass pass,long deadline) {
        while (pass.cursor<256) {
            // Odd step scatters the first layer across the chunk, without missing a column.
            int col=(pass.cursor++*149+(int)pass.key)&255;
            int x=col&15,z=col>>4;
            int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
            if (y>=level.getMinBuildHeight() && y+1<level.getMaxBuildHeight()) {
                BlockPos ground=chunk.getPos().getBlockAt(x,y,z);
                var at=ground.above();
                var top=chunk.getBlockState(at);
                var surface=chunk.getBlockState(ground);
                if ((top.isAir() || WinterCover.eligible(top) || WinterCover.eligible(surface)) && !surface.is(Blocks.WATER)
                        && !SnowCalendar.natural(level,level.getBiome(at),at)
                        && SeasonalSnow.sample(level,chunk,patch,x,z,true,false,1)) changes++;
            }
            if (++work>=MAX_COLUMNS || changes>=MAX_EDITS ||
                    ((work&31)==0 && System.nanoTime()>=deadline)) return false;
        }
        return true;
    }

    private static boolean thaw(ServerLevel level,LevelChunk chunk,Patch patch,Pass pass,long deadline) {
        // Lower branches, banks and ground under returning leaves are invisible
        // to surface heightmaps. Full snow blocks, powder, packed and blue ice stay intact.
        var sections=chunk.getSections();
        while (pass.cursor<sections.length*4096) {
            int sectionIndex=sections.length-1-(pass.cursor>>12);
            var section=sections[sectionIndex];
            if ((pass.cursor&4095)==0 && (section.hasOnlyAir() ||
                    !section.maybeHas(s->s.is(Blocks.SNOW) || s.is(Blocks.ICE) || WinterCover.snowlogged(s)))) {
                pass.cursor+=4096;
                continue;
            }
            int sectionY=chunk.getSectionYFromSectionIndex(sectionIndex)<<4;
            do {
                int cell=4095-(pass.cursor++&4095);
                int x=cell&15,z=(cell>>4)&15,y=cell>>8;
                var state=section.getBlockState(x,y,z);
                boolean ice=state.is(Blocks.ICE);
                if (ice || state.is(Blocks.SNOW) || WinterCover.snowlogged(state)) {
                    var at=chunk.getPos().getBlockAt(x,sectionY+y,z);
                    if (!SnowCalendar.natural(level,level.getBiome(at),at) && SeasonalSnow.melt(level,patch,at,ice))
                        changes++;
                }
                if (++work>=MAX_CELLS || changes>=MAX_EDITS ||
                        ((work&127)==0 && System.nanoTime()>=deadline)) return false;
            } while ((pass.cursor&4095)!=0);
        }
        return true;
    }
}
