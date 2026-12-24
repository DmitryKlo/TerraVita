package dev.terravita;

import java.util.*;
import dev.terravita.api.TerraVitaApi;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import static dev.terravita.Check.check;
import static dev.terravita.BiomeCheck.*;

final class BeeCheck {
    static void flowers(ServerLevel l,BlockPos at,int n) {
        for (int i=0;i<n;i++) {
            var p=at.offset(i%6-3,0,3+i/6);
            set(l,p.below(),Blocks.GRASS_BLOCK);
            set(l,p,Blocks.DANDELION);
        }
    }

    static void run(ServerLevel l,BlockPos home,long now) {
        BlockPos tree=home.east(37);
        set(l,tree.below(),Blocks.GRASS_BLOCK);
        check(TreeCheck.legacy(l,tree,Species.WILLOW),"swarm tree");
        var hostPatch=patch(l,tree);
        var living=hostPatch.plants.get(tree);
        check(BeePopulation.healthyHost(l,tree),"young host");
        hostPatch.plants.put(tree,new Patch.Plant(living.species(),now-3000*Flora.DAY,now,0,0,now,
                living.blocks(),living.tree()));
        check(BeePopulation.supported(l,tree) && !BeePopulation.healthyHost(l,tree),
                "old tree preserves existing home but does not attract new swarms");
        hostPatch.plants.put(tree,living);
        Habitat.vital(l,tree).beetles=.6f;
        check(!BeePopulation.healthyHost(l,tree),"avoid infested host");
        Habitat.vital(l,tree).beetles=0;
        flowers(l,tree,2);
        check(!Wildlife.found(l,tree,List.of()),"two flowers cannot feed a new colony");
        flowers(l,tree,12);
        flowers(l,home,8);
        check(Wildlife.nest(l,home,Direction.NORTH,home.south(3),home,List.of()),"founder nest");
        check(BeePopulation.flying(l,home).size()==2,"real bees");
        var colony=Habitat.read(l,home).hives.get(home);
        boolean paused=TerraVita.paused;
        try {
            TerraVita.paused=true;
            check(!TerraVitaApi.feedColony(l,home,1),"no feeding during pause");
            TerraVita.paused=false;
            check(TerraVitaApi.feedColony(l,home,1),"managed nest can be fed");
            check(TerraVitaApi.colonyAt(l,home).orElseThrow().stores()==colony.stores()+1,"new stores");
            check(TerraVitaApi.bees(l,home).orElseThrow().managedNests()>=1,"external census");
        } finally {
            TerraVita.paused=paused;
            Habitat.edit(l,home).hives.put(home,colony);
        }
        check(BeePopulation.entrance(l,home.north()) && !BeePopulation.entrance(l,home.south()),"protect hive entrance");
        var worker=BeePopulation.flying(l,home).getFirst();
        worker.setHivePos(null);
        BeePopulation.checkHome(l,worker);
        check(home.equals(worker.getHivePos()) && BeePopulation.flying(l,home).size()==2,"return after path loss");
        check(Wildlife.diet().equals(BeeDiet.ACTIVE),"default diet matches simulation");
        check(!BeeDiet.ACTIVE.brood(80,2,17,1,.5f,false) && !BeeDiet.ACTIVE.brood(33,2,24,1,.5f,false)
                && BeeDiet.ACTIVE.brood(34,2,18,1,.5f,false),"diet and reserve thresholds");
        check(!BeeDiet.ACTIVE.brood(132,0,24,1,.5f,false),"no spontaneous brood in an empty hive");
        check(!Wildlife.nest(l,home.west(15),Direction.NORTH,null,home.west(15),List.of()),"strict spacing");
        check(BeeDiet.ACTIVE.credit(10,2,8,1,.5f,false,false,2400)>10,"eight flowers feed two");
        check(BeeDiet.ACTIVE.credit(10,2,8,2,.5f,false,false,2400)<10,"rivals share food");
        check(BeeDiet.ACTIVE.credit(10,2,0,1,0,false,false,4800)<8,"daily ration scales with elapsed time");
        check(BeeDiet.ACTIVE.credit(10,3,16,1,.5f,false,false,2400)>10,"surplus can support a swarm");
        check(BeeDiet.ACTIVE.credit(10,2,20,1,1,false,true,2400)<10,"winter has no income");
        var h=Habitat.read(l,home);
        Wildlife.forage(l,home,new Habitat.Colony(now,40,2,now,home),now+2400);
        check(h.hives.get(home).strength()==2 && BeePopulation.flying(l,home).size()==2,"third requires more flowers");
        flowers(l,home,24);
        Wildlife.forage(l,home,h.hives.get(home),now+4800);
        check(BeePopulation.flying(l,home).size()==3,"brood with full rations");
        Wildlife.forage(l,home,new Habitat.Colony(now,60,3,now,home),now+7200);
        check(Wildlife.colonies(l,home,64)==2 && BeePopulation.flying(l,home).size()==1,"actual split");
        BlockPos nest=Arrays.stream(Woodland.SIDES).map(tree.above()::relative)
                .filter(p->BeePopulation.managed(l,p)).findFirst().orElseThrow();
        var daughter=(BeehiveBlockEntity)l.getBlockEntity(nest);
        check(daughter.getOccupantCount()==2 && BeePopulation.flying(l,nest).isEmpty(),"two workers moved inside");
        var habitat=Habitat.read(l,nest);
        Habitat copy=new Habitat();
        copy.load(habitat.save());
        check(copy.hives.get(nest).host().equals(tree),"host round trip");
        copy.load(h.save());
        check(copy.hives.containsKey(home) && !copy.wood.isEmpty(),"habitat round trip");
        check(dev.terravita.api.SoilApi.habitat(l,tree.below()).isPresent(),"tree habitat");

        // One resting and three returning workers, including one outside the old 20-block census.
        var parent=(BeehiveBlockEntity)l.getBlockEntity(home);
        parent.addOccupant(BeePopulation.flying(l,home).getFirst());
        for (int i=0;i<3;i++) check(Wildlife.bee(l,home.west(24+i),home,null),"returning worker");
        var local=BeePopulation.census(l,home);
        check(local.flying()==3 && local.inside()==3 && local.nests()==2,"local census includes both hives");
        check(!Wildlife.bee(l,home.west(20),home,null),"no seventh worker even when three are inside");
        Wildlife.forage(l,home,new Habitat.Colony(now,10,1,now+Flora.DAY,home),now+2400);
        check(parent.getOccupantCount()+BeePopulation.flying(l,home).size()==3,"indoor and outdoor cap");
        check(daughter.getOccupantCount()==2,"unrelated colony intact");

        // Deplete the stores of a family whose workers are both inside.
        for (int i=-3;i<=3;i++) for (int j=3;j<=5;j++) set(l,tree.offset(i,0,j),Blocks.AIR);
        Wildlife.forage(l,nest,new Habitat.Colony(now,0,2,now,tree),now+Flora.DAY);
        check(daughter.getOccupantCount()==1 && habitat.hives.get(nest).strength()==1,"real indoor starvation");
        Wildlife.forage(l,nest,habitat.hives.get(nest),now+2*Flora.DAY);
        check(Wildlife.blossom(l,nest).equals(List.of(tree)) && daughter.getOccupantCount()==1
                && habitat.hives.get(nest).stores()<0,"flowering willow delays starvation");
        Wildlife.forage(l,nest,habitat.hives.get(nest),now+3*Flora.DAY);
        check(l.getBlockState(nest).isAir() && !habitat.hives.containsKey(nest),"starved family gone");

        // One legacy nest straddling a chunk boundary, alongside a crafted hive.
        BeePopulation.collapse(l,home,parent,BeePopulation.flying(l,home),false);
        var across=tree.east().above();
        check((tree.getX()>>4)!=(across.getX()>>4),"cross chunk fixture");
        check(Wildlife.nest(l,across,Direction.EAST,null,tree,List.of()),"tree nest");
        var old=Habitat.read(l,across);
        old.hives.put(across,new Habitat.Colony(now,3,2,now,null));
        var linked=BeePopulation.flying(l,across);
        var seated=(BeehiveBlockEntity)l.getBlockEntity(across);
        seated.addOccupant(linked.getFirst());
        var pet=net.minecraft.world.entity.EntityType.BEE.create(l);
        pet.setCustomName(Component.literal("Keeper"));
        pet.moveTo(across.getX()+2,across.getY(),across.getZ()+.5,0,0);
        pet.setHivePos(across);
        check(l.addFreshEntity(pet),"named bee setup");
        seated.addOccupant(pet);
        var built=tree.west().above();
        set(l,built,Blocks.BEEHIVE);
        check(Flora.die(l,tree,patch(l,tree).plants.get(tree)),"natural tree death");
        check(!old.hives.containsKey(across) && l.getBlockState(across).isAir(),"legacy nest lost with tree");
        check(linked.stream().noneMatch(Bee::isAlive),"returning workers lost");
        check(l.getBlockState(built).is(Blocks.BEEHIVE),"unmanaged hive survives");
        check(BeePopulation.flying(l,across).stream().anyMatch(Bee::hasCustomName),"named occupant rescued");

        var fire=tree.south(15);
        set(l,fire.below(),Blocks.GRASS_BLOCK);
        check(TreeCheck.legacy(l,fire,Species.WILLOW),"fire tree");
        var at=fire.above().east();
        check(Wildlife.nest(l,at,Direction.EAST,null,fire,List.of()),"fire nest");
        check(Woodland.ignite(l,fire),"ignite tree");
        var v=Habitat.vital(l,fire);
        Woodland.burn(l,fire,v,v.fire+1);
        check(l.getBlockState(at).isAir() && !BeePopulation.managed(l,at),"fire collapses nest");

        // Already orphaned nests in a 1.1 save have no remaining tree to trigger retire().
        var orphan=home.north(8).above(3);
        check(Wildlife.nest(l,orphan,Direction.EAST,null,orphan.west().below(),List.of()),"old nest setup");
        var legacy=Habitat.read(l,orphan);
        var unbound=new Habitat.Colony(now,12,2,now,null);
        legacy.hives.put(orphan,unbound);
        var chunk=patch(l,orphan);
        chunk.protectedArea=true;
        Wildlife.forage(l,orphan,unbound,now);
        check(BeePopulation.managed(l,orphan),"protected nest preserved");
        chunk.protectedArea=false;
        Wildlife.forage(l,orphan,unbound,now);
        check(l.getBlockState(orphan).isAir() && !legacy.hives.containsKey(orphan),"legacy orphan cleared");

        var stray=net.minecraft.world.entity.EntityType.BEE.create(l);
        stray.moveTo(home.getX(),home.getY()+2,home.getZ(),0,0);
        check(l.addFreshEntity(stray),"homeless worker setup");
        BeePopulation.mark(stray,orphan);
        for (int i=0;i<59;i++) BeePopulation.checkHome(l,stray);
        check(stray.isAlive(),"homeless worker gets time to find a hive");
        stray.setHivePos(built);
        BeePopulation.checkHome(l,stray);
        check(stray.isAlive() && !stray.getPersistentData().contains("terravita_home"),"player hive ends regulation");
        stray.setHivePos(null);
        BeePopulation.mark(stray,orphan);
        for (int i=0;i<60;i++) BeePopulation.checkHome(l,stray);
        check(!stray.isAlive(),"unadopted worker eventually dies");
        var playerHive=(BeehiveBlockEntity)l.getBlockEntity(built);
        playerHive.storeBee(BeehiveBlockEntity.Occupant.create(0));
        var all=BeePopulation.census(l,built);
        check(all.otherInside()>=1 && all.otherNests()>=1 && all.population()>=all.flying()+1,
                "census also counts sleeping bees in unmanaged hives");
        BeePopulation.collapse(l,built,playerHive,List.of(),true);
        check(playerHive.getOccupantCount()==1 && l.getBlockState(built).is(Blocks.BEEHIVE),"never alter player hive");
    }
}
