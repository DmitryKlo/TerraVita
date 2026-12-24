package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import static dev.terravita.api.HabitatEditEvent.Kind.*;
import static dev.terravita.BeePopulation.*;
import static dev.terravita.api.EcosystemTags.*;

final class Wildlife {
    static BeeDiet diet() {
        return new BeeDiet(Rule.FLOWERS.i(),Rule.NECTAR.f(),Rule.FALL.f(),Rule.WINTER.f(),
                Rule.RAIN_FLIGHT.f(),Rule.STORAGE.f(),Rule.BROOD.f(),Rule.UPKEEP.f());
    }
    // Only an explicitly marked sanctuary gets a founder nest on first entry.
    static void introduce(ServerLevel l,BlockPos player) {
        for (int i=0;i<96;i++) {
            int x=player.getX()+l.random.nextIntBetweenInclusive(-14,14);
            int z=player.getZ()+l.random.nextIntBetweenInclusive(-14,14);
            BlockPos soil=Dispersal.ground(l,x,z);
            if (soil==null || !Waters.margin(l,soil,4) || soil.distSqr(player)<16 ||
                    Math.abs(player.getY()-soil.getY())>6 || !l.canSeeSky(soil.above())) continue;
            BlockPos at=soil.above();
            for (Direction side:Woodland.SIDES) {
                if (!l.getBlockState(at.relative(side).above()).isAir() || !nest(l,at,side,null,at,List.of())) continue;
                int count=0;
                for (int dx=-3;dx<=3;dx++) for (int dz=-3;dz<=3;dz++) {
                    BlockPos flower=at.offset(dx,0,dz);
                    if (count>=2*Rule.FLOWERS.i() || flower.distSqr(at)<4 || !l.getBlockState(flower).isAir()) continue;
                    var state=(count%2==0?Blocks.DANDELION:Blocks.POPPY).defaultBlockState();
                    if (state.canSurvive(l,flower) && TerraVita.allowed(l,flower,GROW) &&
                            l.setBlock(flower,state,Block.UPDATE_ALL)) count++;
                }
                var journal=SeedJournal.of(l);
                journal.introduced=true;
                journal.setDirty();
                com.mojang.logging.LogUtils.getLogger().info("[TerraVita] Founder nest {} flowers={}",at.toShortString(),count);
                return;
            }
        }
    }

    static int colonies(ServerLevel l,BlockPos center,int radius) {
        int count=0;
        for (int x=(center.getX()-radius)>>4;x<=(center.getX()+radius)>>4;x++)
            for (int z=(center.getZ()-radius)>>4;z<=(center.getZ()+radius)>>4;z++) {
                Patch p=Patch.existing(l.getChunkSource().getChunkNow(x,z));
                if (p!=null) for (BlockPos nest:p.habitat.hives.keySet())
                    if (nest.distSqr(center)<=radius*radius) count++;
            }
        return count;
    }

    static List<BlockPos> blossom(ServerLevel l,BlockPos center) {
        List<BlockPos> blooms=new ArrayList<>();
        Waters.Season season=Waters.season(l);
        if (season==Waters.Season.WINTER) return blooms;
        Habitat.visit(l,center,16,(root,p)->{
            // Wind-pollinated grass, sedge and conifers cannot sustain a colony.
            boolean nectar=p.species().profile().nectar();
            if (nectar && p.blooming() && p.species().flowers(season) &&
                    Flora.owned(l,root,root)) blooms.add(root);
        });
        int radius=Rule.FORAGE.i();
        for (int x=-radius;x<=radius;x++) for (int z=-radius;z<=radius;z++) {
            if (x*x+z*z>radius*radius) continue;
            BlockPos q=center.offset(x,0,z);
            var chunk=Patch.loaded(l,q);
            if (chunk==null) continue;
            int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,q.getX()&15,q.getZ()&15);
            q=new BlockPos(q.getX(),y+1,q.getZ());
            if (Math.abs(y-center.getY())>=10) continue;
            // A flowering shrub with a collision shape can be the surface itself.
            if (chunk.getBlockState(q).isAir() && chunk.getBlockState(q.below()).is(NECTAR_SOURCES)) q=q.below();
            var surface=chunk.getBlockState(q);
            var data=Patch.existing(chunk);
            if ((surface.is(BlockTags.FLOWERS) || surface.is(NECTAR_SOURCES)) && !surface.is(NO_NECTAR)
                    && (data==null || !data.owners.containsKey(q))) blooms.add(q);
        }
        return blooms;
    }

    static boolean bee(ServerLevel l,BlockPos at,BlockPos nest,BlockPos flower) {
        if (Patch.loaded(l,at)==null || !l.getBlockState(at).isAir()) return false;
        if (census(l,nest).population()>=Rule.BEE_CAP.i()) return false;
        Bee bee=EntityType.BEE.create(l);
        if (bee==null) return false;
        bee.moveTo(at.getX()+.5,at.getY()+.22,at.getZ()+.5,0,0);
        bee.setHivePos(nest);
        mark(bee,nest);
        if (flower!=null && l.getBlockState(flower).is(BlockTags.FLOWERS)) bee.setSavedFlowerPos(flower);
        bee.setStayOutOfHiveCountdown(500);
        return l.addFreshEntity(bee);
    }

    static boolean nest(ServerLevel l,BlockPos at,Direction face,BlockPos flower,BlockPos host,List<Bee> swarm) {
        if (!Rule.NESTS.on() || !Waters.margin(l,at,3) || !l.getBlockState(at).isAir() || !l.getBlockState(at.relative(face)).isAir()
                || colonies(l,at,Rule.SPACING.i())>0 || colonies(l,at,64)>=Rule.NEST_CAP.i()
                || census(l,at).population()+(swarm.isEmpty()?2:
                        swarm.stream().filter(b->b.blockPosition().distSqr(at)>RANGE*RANGE).count())>Rule.BEE_CAP.i()
                || !TerraVita.allowed(l,at,NEST) || !TerraVita.allowed(l,at.relative(face),NEST)) return false;
        var state=Blocks.BEE_NEST.defaultBlockState().setValue(BeehiveBlock.FACING,face);
        if (!l.isUnobstructed(state,at,net.minecraft.world.phys.shapes.CollisionContext.empty())
                || !l.setBlock(at,state,Block.UPDATE_ALL)) return false;
        int workers;
        if (swarm.isEmpty() && TestMode.speed>1 && (!l.isDay() || l.isRaining())) {
            if (!(l.getBlockEntity(at) instanceof BeehiveBlockEntity hive)) {
                l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
                return false;
            }
            hive.storeBee(BeehiveBlockEntity.Occupant.create(0));
            hive.storeBee(BeehiveBlockEntity.Occupant.create(0));
            hive.setChanged();
            workers=2;
        } else if (swarm.isEmpty()) {
            if (!bee(l,at.relative(face),at,flower)) {
                l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
                return false;
            }
            workers=bee(l,at.relative(face).above(),at,flower)?2:1;
        } else {
            if (!(l.getBlockEntity(at) instanceof BeehiveBlockEntity hive)) {
                l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
                return false;
            }
            for (Bee b:swarm) {
                mark(b,at);
                hive.addOccupant(b);
            }
            workers=swarm.size();
        }
        long now=l.getGameTime();
        Habitat.edit(l,at).hives.put(at,new Habitat.Colony(now,BeeDiet.INITIAL,workers,now+Rule.SWARM_DAYS.i()*Flora.DAY,host));
        if (swarm.isEmpty()) founded++; else swarms++;
        Callbacks.emit(l,at,NEST_FOUNDED,null,1);
        return true;
    }

    static boolean found(ServerLevel l,BlockPos root,List<Bee> swarm) {
        if (!Rule.NESTS.on() || !l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING) ||
                ((TestMode.speed==1 || !swarm.isEmpty()) && (!l.isDay() || l.isRaining()))
                || colonies(l,root,Rule.SPACING.i()-2)>0 || colonies(l,root,62)>=(swarm.isEmpty()?1:Rule.NEST_CAP.i())
                || !healthyHost(l,root) || !TerraVita.allowed(l,root,NEST)) return false;
        var blooms=blossom(l,root);
        if (blooms.size()<2*Rule.FLOWERS.i()) return false;
        for (Direction d:Woodland.SIDES)
            if (nest(l,root.above().relative(d),d,blooms.getFirst(),root,swarm)) return true;
        return false;
    }

    static boolean swarm(ServerLevel l,BlockPos from,List<Bee> outside) {
        var migrating=outside.stream().filter(b->ordinary(b) && TerraVita.allowed(l,b.blockPosition(),NEST))
                .limit(2).toList();
        if (migrating.size()<2) return false;
        List<BlockPos> trees=new ArrayList<>();
        Habitat.visit(l,from,60,(root,p)->{
            if (p.woody() && p.blooming() && root.distSqr(from)>Rule.SPACING.i()*Rule.SPACING.i()) trees.add(root);
        });
        Collections.shuffle(trees,new Random(l.random.nextLong()));
        for (int i=0;i<Math.min(6,trees.size());i++) if (found(l,trees.get(i),migrating)) return true;
        return false;
    }

    static void pollinate(ServerLevel l,BlockPos root,Species species,long now) {
        Habitat.vital(l,root).pollinated=now+Rule.POLLEN_DAYS.i()*Flora.DAY;
        Callbacks.emit(l,root,POLLINATED,species,1);
    }

    static void forage(ServerLevel l,BlockPos at,Habitat.Colony c,long now) {
        if (!TerraVita.allowed(l,at,NEST)) return;
        if (!managed(l,at) || !(l.getBlockEntity(at) instanceof BeehiveBlockEntity hive)) {
            Habitat.edit(l,at).hives.remove(at);
            return;
        }
        var tree=host(l,at,c);
        if (tree==null || Patch.loaded(l,tree)==null) return;
        if (!at.equals(tree) && !supported(l,tree)) {
            collapse(l,at,hive,flying(l,at),true);
            return;
        }
        if (now-c.last()<2400 || !Waters.margin(l,at,16)) return;
        var outside=flying(l,at);
        int count=hive.getOccupantCount()+outside.size();
        if (count>CAP) {
            int n=reduce(l,hive,outside,count-CAP);
            thinned+=n;
            count-=n;
        }
        var flowers=blossom(l,at);
        int rivals=Math.max(1,colonies(l,at,Rule.SPACING.i()));
        var season=Waters.season(l);
        boolean winter=season==Waters.Season.WINTER,fall=season==Waters.Season.AUTUMN;
        // A vanilla night can span a whole accelerated year. Integrate the daily
        // light cycle in fast mode, but only launch flights in suitable weather.
        boolean flight=l.isDay() && !l.isRaining() && !winter;
        boolean fast=TestMode.speed>1;
        var diet=diet();
        float sun=fast?(l.isRaining()?diet.rainy():.5f):(flight?1:0);
        float stock=diet.credit(c.stores(),count,flowers.size(),rivals,sun,fall,winter,now-c.last());
        long next=c.split();
        if (stock<=0 && count==0) {
            collapse(l,at,hive,outside,false);
            return;
        }
        if (stock<=-3) {
            int n=reduce(l,hive,outside,1);
            thinned+=n;
            count-=n;
            if (count==0) {
                collapse(l,at,hive,outside,false);
                return;
            }
            stock=0;
        }
        if (flight && count>0 && !flowers.isEmpty()) {
            for (int i=0;i<Math.min(count,flowers.size());i++) {
                BlockPos root=flowers.get(l.random.nextInt(flowers.size()));
                var patch=Patch.existing(Patch.loaded(l,root));
                if (patch!=null && patch.plants.containsKey(root) && TerraVita.allowed(l,root,GROW))
                    pollinate(l,root,patch.plants.get(root).species(),now);
                l.sendParticles(ParticleTypes.HAPPY_VILLAGER,root.getX()+.5,root.getY()+1,root.getZ()+.5,2,.2,.3,.2,0);
            }
        }
        if (flight && stock>=Rule.SWARM.f() && diet.supported(flowers.size(),rivals)>=4 && count==CAP &&
                now>=next && swarm(l,at,outside)) {
            count-=2;
            stock-=24;
            next=now+Rule.SWARM_DAYS.i()*Flora.DAY;
        } else if (!winter && (flight || fast) && diet.brood(stock,count,flowers.size(),rivals,fast?sun:.5f,fall)
                && l.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)) {
            boolean success=false;
            if (flight) {
                Direction side=l.getBlockState(at).getValue(BeehiveBlock.FACING);
                success=bee(l,at.relative(side),at,flowers.getFirst());
            } else if (!hive.isFull() && census(l,at).population()<Rule.BEE_CAP.i()) {
                // Vanilla AI runs in real time. A summer may pass entirely at night at x256.
                // Rear a real occupant in the nest and let vanilla release it at dawn.
                hive.storeBee(BeehiveBlockEntity.Occupant.create(0));
                hive.setChanged();
                success=true;
            }
            if (success) { stock-=BeeDiet.BROOD_COST; count++; born++; }
        }
        Habitat.edit(l,at).hives.put(at,new Habitat.Colony(now,stock,count,next,tree));
    }

    static void animalTick(EntityTickEvent.Post e) {
        if (!TerraVita.active || TerraVita.paused || TerraVita.unverifiedClaims ||
                !(e.getEntity() instanceof Animal a) || !(a.level() instanceof ServerLevel l)
                || l.dimension()!=net.minecraft.world.level.Level.OVERWORLD) return;
        if (a instanceof Bee b) {
            if (b.tickCount%20==0) checkHome(l,b);
            return;
        }
        if (!Rule.GRAZE.on() || TerraVita.beesOnly || a.tickCount%100!=0 || !l.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)) return;
        if (a.getType().is(NO_GRAZING)) return;
        if (a.getType().is(GRAZERS) || fruitEater(a) || a instanceof Sheep || a instanceof Cow || a instanceof Rabbit || a instanceof Goat || a instanceof Pig
                || a instanceof Chicken || a instanceof net.minecraft.world.entity.animal.horse.AbstractHorse)
            graze(l,a,l.getGameTime());
    }

    static boolean fruitEater(Animal animal) {
        return animal instanceof Fox || animal.getType().is(FRUIT_EATERS);
    }

    static void graze(ServerLevel l,Animal animal,long now) {
        var data=animal.getPersistentData();
        if (now<data.getLong("tv_meal")) return;
        if (data.contains("tv_seed")) {
            BlockPos at=animal.blockPosition().below();
            if (Patch.loaded(l,at)==null || !TerraVita.allowed(l,at,GRAZE) ||
                    Soils.amend(l,at,0,Rule.ANIMAL_FOOD.f(),Rule.ANIMAL_HUMUS.f()).isEmpty()) return;
            var s=Species.valueOf(data.getString("tv_seed"));
            if (s.available()) Dispersal.offer(l,at,s,at.asLong(),1,true);
            data.remove("tv_seed"); data.putLong("tv_meal",now+Rule.ANIMAL_REST.i());
            Callbacks.emit(l,at,FERTILIZED,s,1);
            return;
        }
        List<BlockPos> food=new ArrayList<>();
        Habitat.visit(l,animal.blockPosition(),3,(q,p)->{
            if ((p.species().tree()?p.blooming() && p.species().traits().vector()==Species.Vector.ANIMAL:p.herbStage()>=1)
                    && (!fruitEater(animal) || p.species().traits().vector()==Species.Vector.ANIMAL)
                    && Flora.owned(l,q,q) && TerraVita.allowed(l,q,GRAZE)) food.add(q);
        });
        if (food.isEmpty()) return;
        BlockPos root=food.get(l.random.nextInt(food.size()));
        var p=Patch.existing(Patch.loaded(l,root)).plants.get(root);
        if (p.species().tree()) {
            var h=Habitat.vital(l,root);
            if (h.grazed>now) return;
            h.grazed=now+Flora.DAY;
        } else if (!Flora.retire(l,root,p)) return;
        data.putString("tv_seed",p.species().name());
        data.putLong("tv_meal",now+Rule.ANIMAL_DELAY.i());
        animal.heal(1);
        Callbacks.emit(l,root,GRAZED,p.species(),1);
    }
}
