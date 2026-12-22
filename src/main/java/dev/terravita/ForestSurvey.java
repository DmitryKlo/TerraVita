package dev.terravita;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.terravita.NaturalTrees.*;

/** Conservative fallback for pre-existing forests and generators other than TreeFeature.
 * Only a rooted, unclaimed trunk with a connected non-persistent crown qualifies. */
final class ForestSurvey {
    private int section;
    private final Deque<BlockPos> candidates=new ArrayDeque<>();

    boolean step(ServerLevel l,LevelChunk chunk) {
        if (!candidates.isEmpty()) {
            inspect(l,candidates.removeFirst());
            return false;
        }
        while (section<chunk.getSectionsCount()) {
            int index=section++;
            var slice=chunk.getSection(index);
            if (slice.hasOnlyAir() || !slice.maybeHas(state->stems.containsKey(state.getBlock()))) continue;
            var origin=chunk.getPos().getBlockAt(0,chunk.getSectionYFromSectionIndex(index)<<4,0);
            for (int y=0;y<16;y++) for (int z=0;z<16;z++) for (int x=0;x<16;x++) {
                var state=slice.getBlockState(x,y,z);
                if (!stems.containsKey(state.getBlock())) continue;
                if (state.hasProperty(RotatedPillarBlock.AXIS) &&
                        state.getValue(RotatedPillarBlock.AXIS)!=Direction.Axis.Y) continue;
                var at=origin.offset(x,y,z);
                if (free(l,at) && soil(l,at,state.getBlock())!=null) candidates.add(at);
            }
            return false;
        }
        return true;
    }

    private static boolean built(BlockState s) {
        return s.hasBlockEntity() || s.is(BlockTags.PLANKS) || s.is(BlockTags.DOORS) || s.is(BlockTags.TRAPDOORS)
                || s.is(BlockTags.STAIRS) || s.is(BlockTags.SLABS) || s.is(BlockTags.FENCES) ||
                s.is(net.neoforged.neoforge.common.Tags.Blocks.GLASS_BLOCKS) || s.getBlock() instanceof IronBarsBlock ||
                s.is(Blocks.CRAFTING_TABLE) || s.is(Blocks.TORCH) || s.is(Blocks.WALL_TORCH);
    }

    static boolean inspect(ServerLevel l,BlockPos root) {
        if (!free(l,root) || !Waters.margin(l,root,12)) return false;
        var stem=l.getBlockState(root).getBlock();
        if (!stems.containsKey(stem) || soil(l,root,stem)==null) return false;
        var wood=new LinkedHashSet<BlockPos>();
        var queue=new ArrayDeque<BlockPos>();
        wood.add(root);
        queue.add(root);
        int top=0;
        while (!queue.isEmpty()) {
            var q=queue.remove();
            top=Math.max(top,q.getY()-root.getY());
            for (var d:Direction.values()) {
                var side=q.relative(d);
                if (Patch.loaded(l,side)==null) return false;
                var neighbour=l.getBlockState(side);
                if (built(neighbour) && !neighbour.is(Blocks.BEE_NEST)) return false;
                var h=Habitat.read(l,side);
                if (h!=null && h.placed.contains(side)) return false;
            }
            for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) for (int dy=-1;dy<=1;dy++) {
                var at=q.offset(dx,dy,dz);
                if (at.getY()<root.getY() || wood.contains(at) || Patch.loaded(l,at)==null ||
                        !l.getBlockState(at).is(stem)) continue;
                if (Math.abs(at.getX()-root.getX())>8 || Math.abs(at.getZ()-root.getZ())>8 ||
                        at.getY()-root.getY()>47 || !free(l,at)) return false;
                if (soil(l,at,stem)!=null && (at.getY()!=root.getY() ||
                        Math.abs(at.getX()-root.getX())>1 || Math.abs(at.getZ()-root.getZ())>1)) return false;
                wood.add(at);
                if (wood.size()>256) return false;
                queue.add(at);
            }
        }
        if (top<2 || !wood.contains(root.above())) return false;
        var leaves=new LinkedHashSet<BlockPos>();
        queue.addAll(wood);
        for (int depth=1;depth<=6 && !queue.isEmpty();depth++) {
            int layer=queue.size();
            for (int i=0;i<layer;i++) {
                var q=queue.remove();
                for (Direction d:Direction.values()) {
                    var at=q.relative(d);
                    if (leaves.contains(at) || at.getY()<root.getY()+1 ||
                            Math.abs(at.getX()-root.getX())>11 || Math.abs(at.getZ()-root.getZ())>11 ||
                            Patch.loaded(l,at)==null) continue;
                    var state=l.getBlockState(at);
                    var species=crown(state);
                    if (species==null || !stems.get(stem).contains(species) || !free(l,at)) continue;
                    // A shorter vanilla distance means this leaf is closer to another tree.
                    if (state.hasProperty(LeavesBlock.DISTANCE) && state.getValue(LeavesBlock.DISTANCE)<depth) continue;
                    leaves.add(at);
                    queue.add(at);
                    if (leaves.size()>1024) return false;
                }
            }
        }
        int minY=root.getY()+top;
        if (leaves.stream().noneMatch(p->p.getY()>=minY)) return false;
        return attach(l,root,stem,new ArrayList<>(wood),new ArrayList<>(leaves),false);
    }
}
