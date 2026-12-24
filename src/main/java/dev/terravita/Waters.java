package dev.terravita;

import com.AdamNew.dynamicwaters.HydrologyManager;
import com.AdamNew.dynamicwaters.SeasonsCompat;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** The only class linked to Dynamic Waters 15. Never ask it to build a region. */
final class Waters {
    enum Season { SPRING, SUMMER, AUTUMN, WINTER, ANY }
    record Flow(Vec3 vector, double mean, int network, long measured) {
        double pace() { return vector.horizontalDistance(); }
        boolean unknown() { return network == HydrologyManager.RIVER_WATER_UNKNOWN; }
    }
    private static final LinkedHashMap<BlockPos, Flow> cache = new LinkedHashMap<>();
    private static int remaining;
    static long samples;
    static void reset() { cache.clear(); samples = 0; budget(); }
    static void budget() { remaining = Rule.WATER_SAMPLES.i(); }

    static Season season(ServerLevel level) {
        return SeasonClock.read(level).season();
    }

    static Season realSeason(ServerLevel level) {
        String name = SeasonsCompat.subSeason(level);
        if (name != null) for (Season s : Season.values())
            if (name.endsWith(s.name())) return s;
        return Season.ANY;
    }

    static boolean water(BlockState s) {
        return s.getFluidState().is(FluidTags.WATER) && !s.blocksMotion();
    }

    static boolean open(ServerLevel level, BlockPos p) {
        if (Patch.loaded(level, p) == null || !water(level.getBlockState(p))) return false;
        BlockState up = level.getBlockState(p.above());
        return up.isAir() || (!up.blocksMotion() && up.getFluidState().isEmpty() && !up.is(BlockTags.ICE));
    }

    // Descend only through a continuous column spilling into another surface.
    // A dry cliff or a submerged tunnel is not a passage.
    static BlockPos step(ServerLevel level, BlockPos p, Direction d) {
        BlockPos next = p.relative(d);
        if (!open(level, next)) return null;
        if (falling(level.getBlockState(next))) {
            for (int depth = 1; depth <= 64; depth++) {
                BlockPos drop = next.below(depth);
                if (!water(level.getBlockState(drop))) break;
                BlockPos out = drop.relative(d);
                if (Patch.loaded(level,out)==null) return null;
                if (open(level,out) && !falling(level.getBlockState(out))) return out;
            }
        }
        return next;
    }

    private static boolean falling(BlockState state) {
        return state.getFluidState().getOptionalValue(net.minecraft.world.level.material.FlowingFluid.FALLING)
                .orElse(false);
    }

    static boolean margin(ServerLevel level, BlockPos p, int radius) {
        for (int x = (p.getX()-radius)>>4; x <= (p.getX()+radius)>>4; x++)
            for (int z = (p.getZ()-radius)>>4; z <= (p.getZ()+radius)>>4; z++)
                if (level.getChunkSource().getChunkNow(x,z) == null) return false;
        return true;
    }

    static Flow flow(ServerLevel level, BlockPos p, boolean diagnostic) {
        if (!open(level,p)) return null;
        long now = level.getGameTime();
        Flow previous = cache.get(p);
        if (!diagnostic && previous != null && now - previous.measured < 20) return previous;
        // Seasonal biome checks can reach past the chunk containing this column.
        if ((!diagnostic && remaining <= 0) || !margin(level,p,40)) return null;
        remaining--;
        samples++;
        int x = p.getX(), y = p.getY(), z = p.getZ();
        int network = HydrologyManager.riverWaterAt(x,y,z);
        Vec3 current = HydrologyManager.getRiverFlow(x,y,z,level);
        if (!Double.isFinite(current.lengthSqr())) return null;
        double pace = current.horizontalDistance();
        double mean = previous == null || now - previous.measured > 1200
                ? pace : previous.mean * .75 + pace * .25;
        Flow f = new Flow(current, mean, network, now);
        if (cache.size() >= 4096) cache.pollFirstEntry();
        cache.put(p.immutable(), f);
        return f;
    }

    static void invalidate(BlockPos pos) {
        cache.remove(pos);
        for (Direction d : Direction.Plane.HORIZONTAL) cache.remove(pos.relative(d));
    }
}
