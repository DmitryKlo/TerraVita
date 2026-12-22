package dev.terravita;

import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

final class ForestStats {
    static long generated,discovered,surveyed;
    static void reset() {
        generated=discovered=surveyed=TreeGrowth.segments=TreeGrowth.branches=0;
        Canopy.shed=Canopy.returned=ForestFloor.piles=ForestFloor.composted=0;
        ForestFloor.carbon=0;
    }
    static String summary(ServerLevel l,BlockPos center) {
        int[] counts=new int[5];
        Habitat.visit(l,center,48,(root,p)->{
            if (p.tree()==null) return;
            counts[0]++;
            if (p.tree().natural) counts[1]++;
            if (!p.tree().seedling) counts[2]+=p.blocks().size();
            counts[3]+=p.tree().liveLeaves();
        });
        for (int x=(center.getX()-48)>>4;x<=(center.getX()+48)>>4;x++)
            for (int z=(center.getZ()-48)>>4;z<=(center.getZ()+48)>>4;z++) {
                Patch p=Patch.existing(l.getChunkSource().getChunkNow(x,z));
                if (p!=null) for (BlockPos at:p.habitat.mulch.keySet()) if (at.distSqr(center)<=48*48) counts[4]++;
            }
        return "48 м · деревья "+counts[0]+" (природные "+counts[1]+"), древесина "+counts[2]+
                ", листва "+counts[3]+", опад "+counts[4]+" · за сеанс по миру прирост "+TreeGrowth.segments+
                ", в т. ч. ветви "+TreeGrowth.branches+", опало "+Canopy.shed+", восстановлено "+Canopy.returned+
                ", перегнило "+ForestFloor.composted;
    }

    static String csv(ServerLevel l,boolean header) {
        var reading=SeasonClock.read(l);
        return (header?"game_tick,speed,calendar,subseason,cycle_tick,year_ticks,chunks_examined,worldgen_trees,scanned_trees,wood_steps,branch_steps,shed,regrown,litter_deposits,composted,organic_input\n":"")+
                String.format(Locale.ROOT,"%d,%d,%s,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%.5f%n",
                        l.getGameTime(),TestMode.speed,reading.external()?"sereneseasons":"terravita",
                        reading.sub(),reading.ticks(),reading.period(),surveyed,generated,discovered,
                        TreeGrowth.segments,TreeGrowth.branches,Canopy.shed,Canopy.returned,
                        ForestFloor.piles,ForestFloor.composted,ForestFloor.carbon);
    }
}
