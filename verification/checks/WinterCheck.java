package dev.terravita;

import com.mojang.logging.LogUtils;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.*;
import static dev.terravita.BiomeCheck.*;
import static dev.terravita.Check.check;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF;
import sereneseasons.season.*;

/** Uses a column on the dedicated server whose biome has been set to forest. */
final class WinterCheck {
    private static final BlockPos AT=new BlockPos(14,299,13);
    private static void winter(ServerLevel l,boolean winter) {
        SeasonHandler.getSeasonSavedData(l).seasonCycleTicks=(winter?10:4)*SeasonTime.ZERO.getSubSeasonDuration();
    }
    private static boolean sample(ServerLevel l,boolean cold,int layers) {
        return SeasonalSnow.sample(l,Patch.loaded(l,AT),patch(l,AT),AT.getX()&15,AT.getZ()&15,cold,!cold,layers);
    }
    private static void clear(ServerLevel l) {
        for (int dy=4;dy>=0;dy--) set(l,AT.above(dy),Blocks.AIR);
        set(l,AT.below(2),Blocks.STONE);
        set(l,AT.below(),Blocks.GRASS_BLOCK);
        WinterCover.tick(l);
    }
    static void run(ServerLevel l) {
        var data=SeasonHandler.getSeasonSavedData(l);
        int initial=data.seasonCycleTicks;
        var h=patch(l,AT).habitat;
        clear(l);
        int types=0;
        for (var block:BuiltInRegistries.BLOCK) {
            var state=block.defaultBlockState();
            if (block==ForestBlocks.LITTER.get() || !WinterCover.eligible(state)) continue;
            boolean tall=state.hasProperty(DOUBLE_BLOCK_HALF);
            var upper=tall?state.setValue(DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER):Blocks.AIR.defaultBlockState();
            winter(l,true);
            clear(l);
            if (!state.canSurvive(l,AT)) set(l,AT.below(),Blocks.SAND);
            check(state.canSurvive(l,AT),"support "+block);
            set(l,AT,block);
            if (tall) l.setBlock(AT.above(),upper,Block.UPDATE_CLIENTS);
            check(sample(l,true,3) && l.getBlockState(AT).is(Blocks.SNOW) &&
                    l.getBlockState(AT.above()).isAir(),"snow on "+block+" lower="+l.getBlockState(AT)+
                    " upper="+l.getBlockState(AT.above())+" ground="+l.getBlockState(AT.below())+
                    " y="+Patch.loaded(l,AT).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,14,13)+
                    " entrance="+BeePopulation.entrance(l,AT)+" protected="+h.placed.contains(AT)+
                    " precipitation="+SeasonHooks.getPrecipitationAtSeasonal(l,l.getBiome(AT),AT));
            check(sample(l,true,3) && l.getBlockState(AT).getValue(SnowLayerBlock.LAYERS)==2,"second layer "+block);
            var saved=new Habitat();
            saved.load(h.save());
            check(saved.covered.equals(h.covered) && saved.covered.containsKey(AT),"persistent cover "+block);
            h.covered.put(AT,saved.covered.get(AT));
            winter(l,false);
            check(sample(l,false,0),"warm "+block);
            WinterCover.tick(l);
            check(l.getBlockState(AT)==state && l.getBlockState(AT.above())==upper &&
                    !h.covered.containsKey(AT),"restore "+block);
            types++;
        }
        check(types>=4,"grass tag loaded");
        clear(l);
        winter(l,true);
        if (Species.FROSTED_GRASS.available()) {
            var grass=Species.FROSTED_GRASS.foliage();
            var snowlogged=(BooleanProperty)grass.getStateDefinition().getProperty("snowlogged");
            var white=grass.defaultBlockState().setValue(snowlogged,true);
            l.setBlock(AT,white,Block.UPDATE_ALL);
            winter(l,false);
            check(sample(l,false,0) && l.getBlockState(AT)==grass.defaultBlockState(),"native frost thaw");
            winter(l,true);
            l.setBlock(AT,white,Block.UPDATE_ALL);
            check(sample(l,true,1),"snow over native frost");
            winter(l,false);
            check(sample(l,false,0),"covered frost thaw");
            WinterCover.tick(l);
            check(l.getBlockState(AT)==grass.defaultBlockState(),"no residual frost");
            clear(l);
            winter(l,true);
        }
        set(l,AT,Blocks.SPRUCE_LEAVES);
        check(sample(l,true,1) && l.getBlockState(AT.above()).is(Blocks.SNOW),"snow on living canopy");
        winter(l,false);
        var dry=Soils.read(l,AT.below()).orElseThrow();
        check(sample(l,false,0) && l.getBlockState(AT).is(Blocks.SPRUCE_LEAVES),"keep canopy");
        WinterCover.tick(l);
        var washed=Soils.read(l,AT.below()).orElseThrow();
        check(washed.quality()>dry.quality() && Math.abs(washed.nutrients()-dry.nutrients()-.0045/16)<.00001 &&
                Math.abs(washed.organicMatter()-dry.organicMatter()-.014/16)<.00001,"canopy wash "+dry+" "+washed);
        set(l,AT.above(),Blocks.SNOW);
        h.placed.add(AT.above());
        set(l,AT.above(),Blocks.AIR);
        WinterCover.tick(l);
        check(Soils.read(l,AT.below()).orElseThrow().equals(washed),"no fertiliser from player snow");
        clear(l);
        winter(l,true);
        set(l,AT,Blocks.OAK_SAPLING);
        check(!sample(l,true,1) && l.getBlockState(AT).is(Blocks.OAK_SAPLING),"keep sapling");
        set(l,AT,Blocks.SHORT_GRASS);
        h.placed.add(AT);
        check(!sample(l,true,1),"player plant");
        h.placed.remove(AT);
        check(sample(l,true,1),"shovel grass");
        set(l,AT,Blocks.AIR);
        WinterCover.tick(l);
        check(l.getBlockState(AT).is(Blocks.SHORT_GRASS),"vanilla snow removal");
        check(sample(l,true,1),"building cover");
        set(l,AT,Blocks.BRICKS);
        WinterCover.tick(l);
        check(l.getBlockState(AT).is(Blocks.BRICKS) && !h.covered.containsKey(AT),"building wins");
        clear(l);
        set(l,AT,Blocks.TALL_GRASS);
        l.setBlock(AT.above(),Blocks.TALL_GRASS.defaultBlockState()
                .setValue(DOUBLE_BLOCK_HALF,DoubleBlockHalf.UPPER),Block.UPDATE_CLIENTS);
        h.placed.add(AT.above());
        check(!sample(l,true,1),"protected upper half");
        h.placed.remove(AT.above());
        check(sample(l,true,1),"double plant before construction");
        set(l,AT.above(),Blocks.BRICKS);
        set(l,AT,Blocks.AIR);
        WinterCover.reset();
        WinterCover.load(Patch.loaded(l,AT));
        WinterCover.tick(l);
        check(l.getBlockState(AT).isAir() && l.getBlockState(AT.above()).is(Blocks.BRICKS) &&
                !h.covered.containsKey(AT),"no orphan lower half across reload");
        clear(l);
        check(Flora.herb(l,AT,Species.SEDGE,2,null),"managed fern");
        var patch=patch(l,AT);
        var herb=patch.plants.get(AT);
        check(sample(l,true,1),"cover managed fern");
        patch.plants.put(AT,herb.shift(Flora.DAY*300));
        Flora.grow(l,AT,patch.plants.get(AT));
        check(patch.plants.containsKey(AT) && !Flora.owned(l,AT,AT),"dormant fern");
        winter(l,false);
        check(sample(l,false,0),"managed thaw");
        WinterCover.tick(l);
        check(Flora.owned(l,AT,AT) && patch.plants.get(AT).equals(herb),"managed recovery");
        Flora.retire(l,AT,herb);
        compost(l);
        ice(l);
        cramped(l);
        growth(l);
        clear(l);
        data.seasonCycleTicks=initial;
        data.setDirty();
        LogUtils.getLogger().info("WINTER_PASS plantTypes={} timing={} step={}",types,
                TreeGrowth.ROOTING_TICKS,TreeGrowth.STEP_TICKS);
    }

    private static void compost(ServerLevel l) {
        clear(l);
        var h=patch(l,AT).habitat;
        var soil=AT.below();
        winter(l,true);
        var m=new Habitat.Mulch(l.getGameTime(),4,.25f,true,true);
        set(l,AT,ForestBlocks.LITTER.get());
        h.mulch.put(AT,m);
        check(sample(l,true,1) && h.mulch.get(AT).equals(m.buried()),"keep leaf mass");
        ForestFloor.decompose(l,h,AT,l.getGameTime()+300*Flora.DAY);
        check(h.mulch.get(AT).equals(m.buried()),"no winter double spending");
        set(l,AT,Blocks.AIR);
        WinterCover.tick(l);
        check(l.getBlockState(AT).is(ForestBlocks.LITTER.get()) && h.mulch.get(AT).equals(m),"shovel litter");
        check(sample(l,true,1),"recover snow over leaves");
        winter(l,false);
        var before=Soils.read(l,soil).orElseThrow();
        check(sample(l,false,0),"melt litter");
        WinterCover.tick(l);
        var after=Soils.read(l,soil).orElseThrow();
        check(Math.abs(after.nutrients()-before.nutrients()-.0135)<.00001 &&
                Math.abs(after.organicMatter()-before.organicMatter()-.042)<.00001 &&
                after.quality()>before.quality() && l.getBlockState(AT).isAir() &&
                !h.covered.containsKey(AT) && !h.mulch.containsKey(AT),"mineralised once "+before+" "+after);
        check(!SeasonalSnow.melt(l,patch(l,AT),AT,false),"duplicate melt");
        set(l,AT,Blocks.SNOW);
        check(sample(l,false,0),"plain snow");
        WinterCover.tick(l);
        check(after.equals(Soils.read(l,soil).orElseThrow()),"no compost from snow alone");
        LogUtils.getLogger().info("LITTER_PASS quality={} -> {} food={} -> {} organic={} -> {}",
                before.quality(),after.quality(),before.nutrients(),after.nutrients(),
                before.organicMatter(),after.organicMatter());
    }

    private static void ice(ServerLevel l) {
        clear(l);
        winter(l,false);
        check(SeasonHooks.shouldFreezeWarmEnoughToRainHook(l.getBiome(AT).value(),AT,l),"no spring refreeze");
        for (var bed:List.of(Blocks.WATER,Blocks.GRAVEL,Blocks.CLAY,Blocks.ANDESITE,Blocks.STONE,Blocks.DIRT)) {
            set(l,AT,Blocks.AIR);
            set(l,AT.below(),bed);
            set(l,AT,Blocks.ICE);
            check(!patch(l,AT).habitat.frozen.contains(AT),"legacy ice "+bed);
            check(sample(l,false,0) && l.getBlockState(AT).is(Blocks.WATER),"thaw "+bed);
        }
        set(l,AT.below(),Blocks.BRICKS);
        set(l,AT,Blocks.ICE);
        var h=patch(l,AT).habitat;
        var copy=new Habitat();
        copy.load(h.save());
        check(h.frozen.contains(AT) && copy.frozen.equals(h.frozen),"frozen water across reload");
        patch(l,AT).habitat.placed.add(AT);
        check(!sample(l,false,0) && l.getBlockState(AT).is(Blocks.ICE),"protected ice");
        patch(l,AT).habitat.placed.remove(AT);
        check(sample(l,false,0) && !h.frozen.contains(AT) && l.getBlockState(AT).is(Blocks.WATER),
                "tracked water on artificial bottom");
        set(l,AT,Blocks.AIR);
        set(l,AT,Blocks.ICE);
        check(!sample(l,false,0) && l.getBlockState(AT).is(Blocks.ICE),"decorative ice");
        for (var block:List.of(Blocks.PACKED_ICE,Blocks.BLUE_ICE,Blocks.SNOW_BLOCK,Blocks.POWDER_SNOW)) {
            set(l,AT,block);
            check(!sample(l,false,0) && l.getBlockState(AT).is(block),"preserve "+block);
        }
    }

    private static void growth(ServerLevel l) {
        clear(l);
        winter(l,false);
        var s=Species.OAK;
        set(l,AT,ForestBlocks.SAPLINGS.get(s).get());
        check(TreeGrowth.register(l,AT,s),"seedling clock");
        long now=l.getGameTime();
        var patch=patch(l,AT);
        int last=0;
        for (int tick=0;tick<=TreeGrowth.ROOTING_TICKS+TreeGrowth.STEP_TICKS*3;tick++) {
            var p=patch.plants.get(AT);
            var tree=TreeState.load(p.tree().save(),s,p.blocks().size());
            tree.energy=2;
            p=new Patch.Plant(s,p.born(),now+tick-1200,0,0,p.nextSeed(),p.blocks(),tree);
            patch.plants.put(AT,p);
            TreeGrowth.grow(l,AT,p,now+tick);
            p=patch.plants.get(AT);
            check(p!=null,"seedling alive");
            int segments=tree.seedling?0:p.blocks().size();
            int expected=tick<TreeGrowth.ROOTING_TICKS?0:1+(tick-TreeGrowth.ROOTING_TICKS)/TreeGrowth.STEP_TICKS;
            check(segments==expected && segments<=last+1 && (segments==0 || tree.liveLeaves()>0),
                    "paced growth tick="+tick+" logs="+segments+" expected="+expected+" stress="+p.stress());
            last=segments;
        }
        check(Flora.retire(l,AT,patch.plants.get(AT)),"tree cleanup");
    }

    private static void cramped(ServerLevel l) {
        clear(l);
        winter(l,false);
        var s=Species.JUNGLE;
        var cap=AT.above();
        set(l,AT,ForestBlocks.SAPLINGS.get(s).get());
        check(TreeGrowth.register(l,AT,s),"obstructed sprout");
        var patch=patch(l,AT);
        var p=patch.plants.get(AT);
        set(l,cap,Blocks.BRICKS);
        TreeGrowth.extend(l,AT,p,1);
        check(p.tree().seedling && l.getBlockState(AT).is(ForestBlocks.SAPLINGS.get(s).get()),
                "seedling waits for its first leaf");
        set(l,cap,Blocks.AIR);
        set(l,cap.above(),Blocks.BRICKS);
        for (var side:Woodland.SIDES) set(l,cap.relative(side),Blocks.BRICKS);
        TreeGrowth.extend(l,AT,p,1);
        check(p.tree().liveLeaves()==1 && l.getBlockState(cap).is(s.foliage()),"single leaf in a gap");
        for (int i=0;i<5;i++) check(TreeGrowth.extend(l,AT,p,1).size()==1 &&
                l.getBlockState(cap).is(s.foliage()),"last leaf under a roof");
        for (var side:Woodland.SIDES) set(l,cap.relative(side),Blocks.AIR);
        var wood=TreeGrowth.extend(l,AT,p,1);
        check(wood.size()==2 && p.tree().liveLeaves()>0 && l.getBlockState(cap.above()).is(Blocks.BRICKS),
                "side bud below a roof");
        p=new Patch.Plant(s,p.born(),p.last(),0,0,p.nextSeed(),wood,p.tree());
        patch.plants.put(AT,p);
        check(Flora.retire(l,AT,p),"retire roofed tree");
    }
}
