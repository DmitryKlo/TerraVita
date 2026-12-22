package dev.terravita;

import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.terravita.api.HabitatEditEvent.Kind.SNOW;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;

/** Snow occupies the same cell as the ground cover. Save the displaced plant in
 * its chunk so vanilla snow layers, shovels and other mods can work normally. */
final class WinterCover {
    private static final TagKey<Block> HERBS=TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("terravita","snow_coverable"));
    private static final Block FROSTED=Species.FROSTED_GRASS.foliage();
    private static final BooleanProperty SNOWLOGGED=
            FROSTED.getStateDefinition().getProperty("snowlogged") instanceof BooleanProperty p?p:null;
    private static final int QUIET=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_SUPPRESS_DROPS;
    private static final LinkedHashSet<BlockPos> exposed=new LinkedHashSet<>();
    private static final LinkedHashSet<BlockPos> canopy=new LinkedHashSet<>();

    record Plant(BlockState lower,BlockState upper,boolean managed) {
        void save(CompoundTag n) {
            n.put("lower",NbtUtils.writeBlockState(lower));
            if (upper!=null) n.put("upper",NbtUtils.writeBlockState(upper));
            if (managed) n.putBoolean("managed",true);
        }
        static Plant load(CompoundTag n) {
            var blocks=BuiltInRegistries.BLOCK.asLookup();
            return new Plant(NbtUtils.readBlockState(blocks,n.getCompound("lower")),
                    n.contains("upper")?NbtUtils.readBlockState(blocks,n.getCompound("upper")):null,
                    n.getBoolean("managed"));
        }
    }

    static boolean eligible(BlockState state) {
        return (state.is(ForestBlocks.LITTER.get()) || state.is(HERBS)) &&
                !state.hasBlockEntity() && state.getFluidState().isEmpty() &&
                !state.is(BlockTags.CROPS) && !state.is(BlockTags.SAPLINGS);
    }

    static boolean snowlogged(BlockState state) {
        return SNOWLOGGED!=null && state.is(FROSTED) && state.getValue(SNOWLOGGED);
    }

    static BlockState uncovered(BlockState state) {
        return snowlogged(state)?state.setValue(SNOWLOGGED,false):state;
    }

    // Some plants (notably big clover) are part of the motion height map.
    // Always address the soil below the lower half of a coverable plant.
    static BlockPos ground(BlockPos surface,BlockState state) {
        if (!eligible(state)) return surface;
        return surface.below(state.hasProperty(DOUBLE_BLOCK_HALF) &&
                state.getValue(DOUBLE_BLOCK_HALF)==DoubleBlockHalf.UPPER?2:1);
    }

    static boolean cover(ServerLevel l,LevelChunk chunk,BlockPos at,BlockState lower) {
        if (!eligible(lower) || !lower.canSurvive(l,at)) return false;
        var patch=Patch.existing(chunk);
        var h=patch==null?null:patch.habitat;
        if (h!=null && (h.covered.containsKey(at) || h.placed.contains(at) ||
                h.placed.contains(at.below()) || h.health.containsKey(at) && h.health.get(at).fire!=0)) return false;
        var plant=patch==null?null:patch.plants.get(at);
        if (plant!=null && (plant.species().tree() || !Flora.owned(l,at,at))) return false;
        BlockState upper=null;
        var above=at.above();
        if (lower.hasProperty(DOUBLE_BLOCK_HALF)) {
            if (lower.getValue(DOUBLE_BLOCK_HALF)!=DoubleBlockHalf.LOWER ||
                    h!=null && h.placed.contains(above) || !TerraVita.allowed(l,above,SNOW)) return false;
            upper=chunk.getBlockState(above);
            if (!upper.is(lower.getBlock()) || !eligible(upper) ||
                    upper.getValue(DOUBLE_BLOCK_HALF)!=DoubleBlockHalf.UPPER ||
                    plant!=null && !Flora.owned(l,above,at)) return false;
        }
        if (lower.is(ForestBlocks.LITTER.get()) && (h==null || !h.mulch.containsKey(at))) {
            ForestFloor.register(l,at,lower.getValue(ForestBlocks.FallenLeaves.AGE));
            h=Habitat.read(l,at);
            if (h==null || !h.mulch.containsKey(at)) return false;
        }
        // Replacement invalidates ownership and visible litter in OwnershipMixin.
        var mulch=h==null?null:h.mulch.get(at);
        if (upper!=null && !l.setBlock(above,Blocks.AIR.defaultBlockState(),QUIET)) return false;
        if (!l.setBlockAndUpdate(at,Blocks.SNOW.defaultBlockState())) {
            if (upper!=null && l.setBlock(above,upper,QUIET) && plant!=null)
                Patch.edit(chunk).owners.put(above,at.asLong());
            return false;
        }
        h=Patch.edit(chunk).habitat;
        h.covered.put(at.immutable(),new Plant(uncovered(lower),upper,plant!=null));
        if (mulch!=null) h.mulch.put(at.immutable(),mulch.buried());
        return true;
    }

    // Never edit the world recursively from a chunk's setBlockState callback.
    static void removed(LevelChunk chunk,Patch patch,BlockPos at) {
        if (patch!=null && (patch.habitat.covered.containsKey(at) || patch.habitat.mulch.containsKey(at))) {
            exposed.add(at.immutable());
            return;
        }
        var below=at.below();
        var leaf=chunk.getBlockState(below);
        if (!leaf.is(BlockTags.LEAVES) || patch!=null && (patch.habitat.placed.contains(at) ||
                patch.habitat.placed.contains(below))) return;
        if (leaf.hasProperty(LeavesBlock.PERSISTENT) && leaf.getValue(LeavesBlock.PERSISTENT) &&
                (patch==null || !patch.owners.containsKey(below))) return;
        canopy.add(below);
    }

    static void reset() { exposed.clear(); canopy.clear(); }

    static void load(LevelChunk chunk) {
        var patch=Patch.existing(chunk);
        if (patch==null || patch.protectedArea) return;
        for (var at:patch.habitat.covered.keySet())
            if (!chunk.getBlockState(at).is(Blocks.SNOW)) exposed.add(at);
    }

    static void tick(ServerLevel l) {
        if (exposed.isEmpty() && canopy.isEmpty()) return;
        boolean warm=SeasonClock.read(l).season()!=Waters.Season.WINTER;
        if (!warm) canopy.clear();
        long deadline=System.nanoTime()+1_500_000;
        for (int i=0;i<384 && (!exposed.isEmpty() || !canopy.isEmpty());i++) {
            if (!exposed.isEmpty()) {
                var at=exposed.removeFirst();
                var chunk=Patch.loaded(l,at);
                if (chunk!=null && !chunk.getBlockState(at).is(Blocks.SNOW)) reveal(l,chunk,at,warm);
            } else ForestFloor.throughfall(l,canopy.removeFirst());
            if ((i&7)==7 && System.nanoTime()>=deadline) break;
        }
    }

    private static void reveal(ServerLevel l,LevelChunk chunk,BlockPos at,boolean warm) {
        var patch=Patch.existing(chunk);
        if (patch==null || patch.protectedArea) return;
        var h=patch.habitat;
        var cover=h.covered.get(at);
        if (cover==null && !h.mulch.containsKey(at)) return;
        var above=at.above();
        boolean tall=cover!=null && cover.upper()!=null;
        if (!TerraVita.allowed(l,at,SNOW) || tall && !TerraVita.allowed(l,above,SNOW)) return;
        Patch.edit(chunk).habitat.covered.remove(at);
        boolean free=chunk.getBlockState(at).isAir() && !h.placed.contains(at) && !h.placed.contains(at.below());
        if (free && warm && h.mulch.containsKey(at)) ForestFloor.thaw(l,h,at);
        if (cover==null) return;
        var lower=uncovered(cover.lower());
        var mulch=h.mulch.get(at);
        if (lower.is(ForestBlocks.LITTER.get()) && mulch==null) return;
        boolean ready=free && eligible(lower) && tall==lower.hasProperty(DOUBLE_BLOCK_HALF) && !BeePopulation.entrance(l,at) &&
                lower.canSurvive(l,at) && (!tall || cover.upper().is(lower.getBlock()) &&
                eligible(cover.upper()) && chunk.getBlockState(above).isAir() && !h.placed.contains(above)
                && !BeePopulation.entrance(l,above));
        boolean restored=ready && l.setBlock(at,lower,tall?QUIET:Block.UPDATE_ALL);
        if (restored && tall && !l.setBlockAndUpdate(above,cover.upper())) {
            l.setBlock(at,Blocks.AIR.defaultBlockState(),QUIET);
            restored=false;
        }
        if (restored && lower.is(ForestBlocks.LITTER.get()))
            h.mulch.put(at,new Habitat.Mulch(l.getGameTime(),mulch.mass(),mulch.rot(),true,mulch.natural()));
        if (!cover.managed()) return;
        var p=patch.plants.get(at);
        if (p==null || p.species().tree() || patch.owners.containsKey(at)) return;
        if (restored) {
            patch.owners.put(at,at.asLong());
            if (tall) patch.owners.put(above,at.asLong());
            patch.plants.put(at,p.shift(p.last()-l.getGameTime()));
        } else {
            patch.plants.remove(at);
            h.health.remove(at);
        }
    }
}
