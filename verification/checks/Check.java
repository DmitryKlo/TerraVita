package dev.terravita;

import com.AdamNew.dynamicwaters.FlowZones;
import dev.terravita.api.SoilApi;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@EventBusSubscriber(modid="terravita")
public final class Check {
    static int checks;
    static void check(boolean ok,String name) {
        if (!ok) throw new IllegalStateException(name);
        checks++;
    }

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("ecocheck").requires(s->s.hasPermission(4)).executes(c->{
            checks=0;
            try {
                var level=c.getSource().getLevel();
                TerraVita.paused=true;
                soil(level);
                TreeCheck.run(level);
                flow(level);
                establish(level);
                BiomeCheck.run(level);
                SpeedCheck.run(level);
                c.getSource().sendSuccess(()->Component.literal("ECO_PASS checks="+checks+" nml="+Species.nml()),false);
                return 1;
            } catch (Exception e) {
                e.printStackTrace();
                c.getSource().sendFailure(Component.literal("ECO_FAIL "+checks+" "+e));
                return 0;
            } finally { TerraVita.paused=false; }
        }));
    }

    static void soil(ServerLevel level) {
        BlockPos p=new BlockPos(-5,277,-5);
        for (int dx=-4;dx<=4;dx++) level.setBlock(p.offset(dx,0,0),Blocks.DIRT.defaultBlockState(),2);
        var a=SoilApi.sample(level,p).orElseThrow();
        level.setBlock(p.south(),Blocks.WATER.defaultBlockState(),2);
        var b=SoilApi.sample(level,p).orElseThrow();
        check(b.moisture()>a.moisture() && b.heightAboveWater()==0,"bank");
        check(SoilApi.amend(level,p,0,.21f,0).isPresent(),"fertilize");
        check(SoilApi.sample(level,p.west()).orElseThrow().nutrients()>.8,"same cell");
        check(SoilApi.sample(level,p.east()).orElseThrow().nutrients()<.7,"other cell");
        level.setBlock(p.above(),Blocks.WATER.defaultBlockState(),2);
        check(SoilApi.sample(level,p).orElseThrow().flooded(),"flooded");
        level.setBlock(p.above(),Blocks.AIR.defaultBlockState(),2);
        level.setBlock(p.south(),Blocks.AIR.defaultBlockState(),2);
    }

    static int count(ServerLevel l,BlockPos at) {
        Patch p=Patch.existing(Patch.loaded(l,at));
        return p!=null && p.seeds.containsKey(at)?p.seeds.get(at).count():0;
    }

    static void advance(ServerLevel level, BlockPos at) {
        Patch p=Patch.edit(Patch.loaded(level,at));
        var s=p.seeds.get(at);
        var due=new Patch.Seeds(s.species(),s.origin(),s.born(),s.count(),0,s.ashore());
        p.seeds.put(at,due);
        Dispersal.drift(level,at,due);
    }

    static void flow(ServerLevel level) {
        BlockPos p=new BlockPos(15,280,8);
        for (var pos:List.of(p,p.east(),p.south())) level.setBlock(pos,Blocks.WATER.defaultBlockState(),2);
        var zone=FlowZones.add(level,p,p,14,1);
        try {
            Waters.reset();
            check(Dispersal.marked(level,p,Species.WILLOW,16),"release");
            var journal=SeedJournal.of(level);
            var marked=Patch.existing(Patch.loaded(level,p)).seeds.get(p);
            advance(level,p);
            check(count(level,p.east())==8 && count(level,p.south())==8 && count(level,p)==0,"fork");
            check(journal.balance(level,marked).ok(),"fork balance");
            level.setBlock(p.east(),Blocks.STONE.defaultBlockState(),2);
            level.setBlock(p.south(),Blocks.STONE.defaultBlockState(),2);
            check(Dispersal.offer(level,p,Species.ALDER,23,3,false),"dam lot");
            advance(level,p);
            check(count(level,p)==3,"dam");
            level.setBlock(p,Blocks.ICE.defaultBlockState(),2);
            advance(level,p);
            check(count(level,p)==3,"ice");
            for (var q:List.of(p.east(),p.south())) {
                var removed=Patch.edit(Patch.loaded(level,q)).seeds.remove(q);
                check(!journal.balance(level,marked).ok(),"detect missing seeds");
                journal.finish(removed,q,0);
            }
            check(journal.balance(level,marked).ok() && journal.balance(level,marked).dead()==16,"end of fork");
            level.setBlock(p,Blocks.WATER.defaultBlockState(),2);
            level.setBlock(p.east(),Blocks.WATER.defaultBlockState(),2);
            advance(level,p);
            check(count(level,p.east())==3 && count(level,p)==0,"dam removed");
            Patch.edit(Patch.loaded(level,p.east())).seeds.remove(p.east());
            BlockPos drop=p.east();
            for (int i=0;i<5;i++) level.setBlock(drop.below(i),Fluids.FLOWING_WATER.getFlowing(8,true).createLegacyBlock(),2);
            BlockPos lip=drop.below(4).east();
            level.setBlock(lip,Blocks.WATER.defaultBlockState(),2);
            check(lip.equals(Waters.step(level,p,Direction.EAST)),"waterfall");
            level.setBlock(drop.below(2),Blocks.STONE.defaultBlockState(),2);
            check(!lip.equals(Waters.step(level,p,Direction.EAST)),"interrupted fall");
        } finally { FlowZones.remove(level,zone.id()); Waters.reset(); }
    }

    static void establish(ServerLevel level) {
        BlockPos p=new BlockPos(4,290,4), shore=p.north();
        level.setBlock(p,Blocks.WATER.defaultBlockState(),2);
        level.setBlock(shore,Blocks.GRASS_BLOCK.defaultBlockState(),2);
        check(shore.equals(Dispersal.ground(level,shore.getX(),shore.getZ())),"land lookup");
        var zone=FlowZones.add(level,p,p,FlowZones.STILL,1);
        try {
            Patch patch=Patch.edit(Patch.loaded(level,p));
            long born=level.getGameTime()-800;
            var journal=SeedJournal.of(level);
            var tagged=new Patch.Seeds(Species.WILLOW,p.asLong(),born,1,0,false);
            patch.seeds.put(p,tagged);
            journal.mark(p,tagged,1);
            for (int i=0;i<50 && count(level,p)>0;i++) advance(level,p);
            check(count(level,shore)==1 && count(level,p)==0,"settled");
            check(journal.balance(level,tagged).ok() && journal.balance(level,tagged).bank()==1,"bank balance");
            advance(level,shore);
            check(count(level,shore)==0 && patch.plants.containsKey(shore.above()),"germinated");
            check(journal.balance(level,tagged).ok() && journal.balance(level,tagged).grown()==1,"growth balance");
            check(Flora.retire(level,shore.above(),patch.plants.get(shore.above())),"recycled");
            var expired=new Patch.Seeds(Species.WILLOW,p.asLong(),born-20*Flora.DAY,1,0,false);
            patch.seeds.put(p,expired);
            journal.mark(p,expired,1);
            advance(level,p);
            check(count(level,p)==0,"expired");
            check(journal.balance(level,expired).ok() && journal.balance(level,expired).dead()==1,"loss balance");
            check(!Species.WILLOW.flowers(Waters.Season.WINTER) && Species.WILLOW.flowers(Waters.Season.SPRING)
                    && Species.CEDAR.flowers(Waters.Season.AUTUMN),"seasons");
        } finally { FlowZones.remove(level,zone.id()); Waters.reset(); }
    }
}
