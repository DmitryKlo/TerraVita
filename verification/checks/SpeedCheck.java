package dev.terravita;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import static dev.terravita.Check.check;

final class SpeedCheck {
    static void run(ServerLevel l) {
        Patch p=new Patch();
        BlockPos at=new BlockPos(9,278,-12);
        p.plants.put(at,new Patch.Plant(Species.WILLOW,10000,12000,1,321,24000,List.of(at)));
        p.seeds.put(at,new Patch.Seeds(Species.WILLOW,at.asLong(),10000,12,14000,true));
        p.habitat.wood.put(at,new Habitat.Litter(10000,.5f,true,false));
        p.habitat.hives.put(at,new Habitat.Colony(11000,4,2,50000,at.west().below()));
        p.habitat.health.put(at,new Habitat.Vital());
        p.habitat.health.get(at).fire=150;
        p.soil.put(at,new Patch.Cell(.2f,.4f,.6f,11000));
        p.protectedArea=true;
        TestMode.advance(p,1500);
        check(p.plants.get(at).born()==10000 && p.seeds.get(at).age(11000)==1000,"protected time");
        p.protectedArea=false;
        TestMode.advance(p,1500);
        check(p.plants.get(at).born()==8500 && p.plants.get(at).nextSeed()==22500,"plant clock");
        check(p.seeds.get(at).age(11000)==2500 && p.seeds.get(at).born()==10000 && p.seeds.get(at).next()==12500,"seed key");
        check(p.habitat.wood.get(at).last()==8500 && p.habitat.hives.get(at).split()==48500,"decay and hive clock");
        check(p.habitat.hives.get(at).host().equals(at.west().below()),"clock preserves hive host");
        check(p.habitat.health.get(at).fire==1 && p.soil.get(at).tick()==9500,"fire and soil clock");
        check(!TestMode.configure(0,true) && !TestMode.configure(257,false),"reject invalid speed");
        check(TestMode.speed==1 && (!SeasonClock.read(l).external() || Waters.season(l)==Waters.realSeason(l)),"normal clock");
    }
}
