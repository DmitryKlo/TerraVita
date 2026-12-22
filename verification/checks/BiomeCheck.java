package dev.terravita;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import dev.terravita.api.*;
import com.AdamNew.dynamicwaters.FlowZones;
import static dev.terravita.Check.check;

final class BiomeCheck {
    static void set(ServerLevel l,BlockPos p,Block b) { l.setBlock(p,b.defaultBlockState(),2); }
    static Patch patch(ServerLevel l,BlockPos p) { return Patch.edit(Patch.loaded(l,p)); }
    static void run(ServerLevel l) {
        long now=l.getGameTime();
        BlockPos center=new BlockPos(4,250,-12);
        for (int i=-6;i<=24;i++) for (int j=-5;j<=5;j++) set(l,center.offset(i,-1,j),Blocks.GRASS_BLOCK);
        BlockPos soil=center.below();
        var before=SoilApi.habitat(l,soil).orElseThrow();
        set(l,soil.below(2),Blocks.WATER);
        var wet=SoilApi.habitat(l,soil).orElseThrow();
        check(wet.groundwaterDepth()<before.groundwaterDepth() && wet.groundwaterDepth()<=2,"aquifer");
        SiteModel.change(l,soil,-.3f,.7f,false);
        var after=SoilApi.habitat(l,soil).orElseThrow();
        check(after.soil().pH()<before.soil().pH() && after.succession()>.6f,"acid and succession");
        check(after.light()>=0 && Float.isFinite(after.temperature()),"microclimate");
        check(TreeCheck.legacy(l,center,Species.WILLOW),"tree");
        var tree=patch(l,center).plants.get(center);
        int wood=Woodland.logs(l,center,tree);
        check(wood>=6 && Ecology.yieldBonus(tree,wood,null)>0,"harvest bonus");
        check(Ecology.yieldBonus(tree,3,null)==0,"small harvest");
        check(SoilApi.habitat(l,soil.east()).orElseThrow().canopy()>0,"canopy");
        check(!Flora.room(l,center.east(),Species.WILLOW),"competition");
        BlockPos second=center.east(9);
        check(TreeCheck.legacy(l,second,Species.ALDER),"second tree");
        check(Woodland.infect(l,center,1),"beetles");
        Woodland.spreadBeetles(l,center);
        check(Habitat.vital(l,second).beetles>0,"transmission");
        check(Ecology.yieldBonus(tree,wood,Habitat.vital(l,center))==0,"damaged harvest");
        var stripped=new Habitat();
        stripped.load(patch(l,center).habitat.save());
        check(stripped.health.get(center).beetles>0 && stripped.sites.containsKey(Soils.cell(soil)),"save health");
        check(Flora.die(l,center,tree),"fall");
        check(l.getBlockState(center).is(Species.WILLOW.stem()) && Habitat.read(l,center).wood.get(center).stump(),"stump");
        check(Arrays.stream(Woodland.SIDES).anyMatch(d->Habitat.read(l,center.relative(d)).wood.containsKey(center.relative(d))),"fallen logs");
        var fungal=new Habitat.Litter(now-2*Flora.DAY,.1f,true,true);
        float prior=Soils.read(l,soil).orElseThrow().organicMatter();
        Woodland.decay(l,center,fungal,now);
        check(Habitat.read(l,center).wood.get(center).rot()>.1,"fungal decay");
        check(Soils.read(l,soil).orElseThrow().organicMatter()>prior,"litter carbon");
        Woodland.decay(l,center,new Habitat.Litter(now-1000*Flora.DAY,.9f,true,true),now);
        check(l.getBlockState(center).isAir() && !Habitat.read(l,center).wood.containsKey(center),"end of decay");
        Woodland.lightning(l,second.above(4));
        var v=Habitat.vital(l,second);
        check(v.fire>0,"lightning");
        Woodland.burn(l,second,v,v.fire+1);
        check(l.getBlockState(second).isAir() && Soils.habitat(l,second.below()).orElseThrow().succession()==0,"burn");
        check(Soils.read(l,second.below()).orElseThrow().pH()>6.5f,"ash");
        BlockPos home=center.east(6).north(2);
        BeeCheck.run(l,home,now);
        var cow=EntityType.COW.create(l);
        BlockPos meal=home.south(1);
        cow.moveTo(meal.getX()+.5,meal.getY(),meal.getZ()+.5,0,0);
        boolean accepted=l.addFreshEntity(cow);
        check(accepted!=TerraVita.beesOnly,"bee filter");
        if (accepted) {
            check(Flora.herb(l,meal,Species.SEDGE,2,null),"graze herb");
            Wildlife.graze(l,cow,now);
            check(l.getBlockState(meal).isAir() && cow.getPersistentData().contains("tv_seed"),"graze");
            var manure=meal.east(6).below();
            float food=Soils.read(l,manure).orElseThrow().nutrients();
            cow.moveTo(manure.getX()+.5,manure.getY()+1,manure.getZ()+.5,0,0);
            Wildlife.graze(l,cow,now+1000);
            check(Soils.read(l,manure).orElseThrow().nutrients()>food && patch(l,manure).seeds.containsKey(manure),"animals");
            cow.discard();
        }
        BlockPos grass=center.south(3).west(2);
        check(Flora.herb(l,grass,Species.SEDGE,2,null),"herb mortality setup");
        check(Flora.die(l,grass,patch(l,grass).plants.get(grass)) && l.getBlockState(grass).isAir()
                && !patch(l,grass).habitat.wood.containsKey(grass),"dying herbs leave no logs");
        river(l,now);
    }
    static void river(ServerLevel l,long now) {
        BlockPos source=new BlockPos(-12,233,12), bank=source.north(), dest=source.east();
        for (int x=-3;x<=4;x++) for (int z=-3;z<=3;z++) {
            BlockPos p=source.offset(x,0,z);
            set(l,p.below(),Blocks.STONE);
            set(l,p,z<0?Blocks.DIRT:Blocks.WATER);
        }
        Waters.reset();
        var data=patch(l,source).habitat;
        var fast=new Waters.Flow(new Vec3(1,0,0),1,1,now);
        data.placed.add(bank);
        check(!Riverbed.erode(l,source,fast,now),"protected bank");
        data.placed.clear();
        check(Riverbed.erode(l,source,fast,now),"erosion");
        check(l.getBlockState(bank).is(Blocks.WATER) && data.sediment.containsKey(source),"water and sediment");
        check(!Riverbed.erode(l,source,fast,now),"erosion cooldown");
        var zone=FlowZones.add(l,source,source,14,1);
        try {
            set(l,source.south(),Blocks.DIRT);
            Riverbed.move(l,source,data.sediment.get(source),now+200);
            check(data.sediment.containsKey(dest) && data.sediment.size()==1,"transport");
        } finally { FlowZones.remove(l,zone.id()); Waters.reset(); }
        set(l,source.south(),Blocks.WATER);
        var still=FlowZones.add(l,dest,dest,FlowZones.STILL,1);
        try {
            Riverbed.move(l,dest,data.sediment.get(dest),now+500);
            check(l.getBlockState(dest).is(Blocks.DIRT) && data.sediment.isEmpty(),"sediment bar");
        } finally { FlowZones.remove(l,still.id()); Waters.reset(); }
    }
}
