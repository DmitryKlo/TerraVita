package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.phys.AABB;
import static dev.terravita.api.HabitatEditEvent.Kind.NEST;

/** Only nests recorded in the ecology attachment participate in population control. */
final class BeePopulation {
    static final int CAP=BeeDiet.CAP, RANGE=48;
    private static final String HOME="terravita_home", STRAY="terravita_homeless_ticks";
    static long lostTrees, starved, thinned, strays, recovered, born, swarms, founded;

    record Census(int flying,int inside,int nests,int otherInside,int otherNests) {
        int population() { return flying+inside; }
    }

    static Census census(ServerLevel l,BlockPos center) {
        int flying=l.getEntitiesOfClass(Bee.class,new AABB(center).inflate(RANGE),
                b->b.blockPosition().distSqr(center)<=RANGE*RANGE).size();
        int nests=0,inside=0,otherInside=0,otherNests=0;
        for (int x=(center.getX()-RANGE)>>4;x<=(center.getX()+RANGE)>>4;x++)
            for (int z=(center.getZ()-RANGE)>>4;z<=(center.getZ()+RANGE)>>4;z++) {
                var chunk=l.getChunkSource().getChunkNow(x,z);
                if (chunk==null) continue;
                for (var block:chunk.getBlockEntities().values()) {
                    if (!(block instanceof BeehiveBlockEntity hive) || hive.isRemoved()) continue;
                    var at=hive.getBlockPos();
                    if (at.distSqr(center)>RANGE*RANGE) continue;
                    int workers=hive.getOccupantCount();
                    inside+=workers;
                    if (managed(l,at)) nests++;
                    else { otherNests++; otherInside+=workers; }
                }
            }
        return new Census(flying,inside,nests,otherInside,otherNests);
    }

    static String summary(ServerLevel l,BlockPos center) {
        Census c=census(l,center);
        return RANGE+" м · всего "+c.population()+", в полёте "+c.flying+", в гнёздах TerraVita "+
                (c.inside-c.otherInside)+", в остальных "+c.otherInside+", гнёзд TerraVita "+c.nests+
                ", остальных "+c.otherNests+
                " · за сеанс по миру потеряно гнёзд с деревом "+lostTrees+", от голода "+starved+
                ", убыль пчёл от нехватки корма и тесноты "+thinned+", без дома "+strays+
                ", вернулись "+recovered+", расплод "+born+", роений "+swarms;
    }

    static String csv(ServerLevel l,BlockPos at,boolean header) {
        var c=census(l,at);
        return (header?"game_tick,speed,season,x,y,z,flying,managed_inside,other_inside,managed_nests,other_nests,founders,brood,swarms,relinked,tree_losses,starved,thinned,strays\n":"")+
                l.getGameTime()+","+TestMode.speed+","+SeasonClock.read(l).sub()+","+at.getX()+","+at.getY()+","+at.getZ()+","+
                c.flying+","+(c.inside-c.otherInside)+","+c.otherInside+","+c.nests+","+c.otherNests+","+
                founded+","+born+","+swarms+","+recovered+","+lostTrees+","+starved+","+thinned+","+strays+"\n";
    }

    static boolean supported(ServerLevel l,BlockPos tree) {
        Patch patch=Patch.existing(Patch.loaded(l,tree));
        var p=patch==null?null:patch.plants.get(tree);
        if (p!=null && p.species().tree() && p.tree()==null)
            return Flora.owned(l,tree,tree) && l.getBlockState(tree).is(p.species().stem());
        return p!=null && p.woody() && (p.tree().natural || p.blocks().size()>=3) && Flora.owned(l,tree,tree)
                && l.getBlockState(tree).is(p.species().stem());
    }

    static BlockPos host(ServerLevel l,BlockPos at,Habitat.Colony c) {
        if (c.host()!=null) return c.host();
        // In 1.1 a tree nest was one block up and faced away from the trunk.
        var face=l.getBlockState(at).getValue(BeehiveBlock.FACING);
        BlockPos tree=at.relative(face.getOpposite()).below();
        if (Patch.loaded(l,tree)==null) return null;
        if (!supported(l,tree) && TerraVita.beesOnly && Soils.ground(l.getBlockState(at.below()))!=null
                && tree.distSqr(l.getSharedSpawnPos())<48*48)
            return at;
        return tree;
    }

    static boolean managed(ServerLevel l,BlockPos at) {
        var h=Habitat.read(l,at);
        return h!=null && h.hives.containsKey(at) && !h.placed.contains(at) && l.getBlockState(at).is(Blocks.BEE_NEST);
    }

    static boolean entrance(ServerLevel l,BlockPos q) {
        for (var side:Woodland.SIDES) {
            var at=q.relative(side);
            var chunk=Patch.loaded(l,at);
            if (chunk==null) continue;
            var state=chunk.getBlockState(at);
            if (state.getBlock() instanceof BeehiveBlock && state.getValue(BeehiveBlock.FACING)==side.getOpposite())
                return true;
        }
        return false;
    }

    static boolean healthyHost(ServerLevel l,BlockPos root) {
        if (!supported(l,root)) return false;
        var patch=Patch.existing(Patch.loaded(l,root));
        var p=patch.plants.get(root);
        var v=patch.habitat.health.get(root);
        return p.blooming() && p.stress()==0 && p.ageFraction()<.60 &&
                (v==null || v.fire==0 && v.disease<.25 && v.beetles<.25);
    }

    static void treeLost(ServerLevel l,BlockPos root) {
        var tree=Patch.existing(Patch.loaded(l,root)).plants.get(root);
        Set<BlockPos> sites=new HashSet<>();
        if (tree!=null && tree.tree()!=null) sites.addAll(tree.tree().nests);
        for (var side:Woodland.SIDES) sites.add(root.above().relative(side));
        for (var at:sites) {
            if (!managed(l,at)) continue;
            var c=Habitat.read(l,at).hives.get(at);
            var back=l.getBlockState(at).getValue(BeehiveBlock.FACING).getOpposite();
            boolean attached=c.host()==null?at.relative(back).below().equals(root):root.equals(c.host());
            if (attached && TerraVita.allowed(l,at,NEST)
                    && l.getBlockEntity(at) instanceof BeehiveBlockEntity hive)
                collapse(l,at,hive,flying(l,at),true);
        }
    }

    static void mark(Bee b,BlockPos at) {
        b.getPersistentData().putLong(HOME,at.asLong());
        b.getPersistentData().remove(STRAY);
    }

    static boolean ordinary(Bee b) {
        return b.getType()==EntityType.BEE && !b.hasCustomName() && !b.isLeashed()
                && !b.isPassenger() && !b.isVehicle() && b.isAlive();
    }

    // Vanilla AI sometimes forgets its hive while looking for a path. Keep counting
    // these workers until they settle elsewhere, instead of replacing them every visit.
    static List<Bee> flying(ServerLevel l,BlockPos at) {
        var bees=l.getEntitiesOfClass(Bee.class,new AABB(at).inflate(RANGE),b->{
            if (b.hasHive()) return at.equals(b.getHivePos());
            var data=b.getPersistentData();
            return data.contains(HOME) && data.getLong(HOME)==at.asLong();
        });
        for (Bee b:bees) if (b.hasHive() && ordinary(b)) mark(b,at);
        return bees;
    }

    static void checkHome(ServerLevel l,Bee b) {
        if (!ordinary(b)) return;
        var data=b.getPersistentData();
        if (b.hasHive()) {
            var at=b.getHivePos();
            if (Patch.loaded(l,at)==null) return;
            if (managed(l,at)) mark(b,at);
            else if (l.getBlockEntity(at) instanceof BeehiveBlockEntity) {
                data.remove(HOME);
                data.remove(STRAY);
            }
            return;
        }
        if (!data.contains(HOME) && !TerraVita.beesOnly) return;
        if (data.contains(HOME)) {
            var old=BlockPos.of(data.getLong(HOME));
            if (Patch.loaded(l,old)==null || !TerraVita.allowed(l,old,NEST)) return;
            // Vanilla can drop the hive after a pathfinding timeout. Reconnect only
            // a tagged worker to its own accessible nest within vanilla's range.
            if (b.blockPosition().distSqr(old)<30*30 && managed(l,old) &&
                    l.getBlockEntity(old) instanceof BeehiveBlockEntity hive && !hive.isFull() &&
                    l.getBlockState(old.relative(hive.getBlockState().getValue(BeehiveBlock.FACING))).isAir() &&
                    TerraVita.allowed(l,b.blockPosition(),NEST)) {
                b.setHivePos(old);
                mark(b,old);
                recovered++;
                return;
            }
        }
        if (!TerraVita.allowed(l,b.blockPosition(),NEST)) return;
        // One real minute to find a vacancy, even in the accelerated test world.
        int time=data.getInt(STRAY)+20;
        if (time>=1200) { b.discard(); strays++; }
        else data.putInt(STRAY,time);
    }

    // Remove actual workers. The vanilla block entity stores resting bees without
    // UUIDs. Preserve the timers, nectar, and mod data of every surviving occupant.
    static int reduce(ServerLevel l,BeehiveBlockEntity hive,List<Bee> outside,int wanted) {
        int removed=0;
        for (Bee b:outside) {
            if (removed>=wanted) break;
            if (ordinary(b) && TerraVita.allowed(l,b.blockPosition(),NEST)) {
                b.discard();
                removed++;
            }
        }
        if (removed>=wanted || hive.isEmpty()) return removed;
        var nbt=hive.saveWithoutMetadata(l.registryAccess());
        var list=nbt.getList("bees",Tag.TAG_COMPOUND);
        int before=list.size();
        for (int i=list.size()-1;i>=0 && removed<wanted;i--) {
            var bee=list.getCompound(i).getCompound("entity_data");
            if (bee.contains("CustomName") || !"minecraft:bee".equals(bee.getString("id"))) continue;
            list.remove(i);
            removed++;
        }
        if (list.size()!=before) {
            hive.loadWithComponents(nbt,l.registryAccess());
            hive.setChanged();
        }
        return removed;
    }

    static void collapse(ServerLevel l,BlockPos at,BeehiveBlockEntity hive,List<Bee> outside,boolean treeLost) {
        if (!managed(l,at)) return;
        reduce(l,hive,outside,Integer.MAX_VALUE);
        // Release named bees or other mods' tenants. Never delete an unreleased pet.
        if (!hive.isEmpty()) {
            hive.emptyAllLivingFromHive(null,l.getBlockState(at),BeehiveBlockEntity.BeeReleaseStatus.EMERGENCY);
            if (!hive.isEmpty()) return;
        }
        if (l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL)) {
            Habitat.edit(l,at).hives.remove(at);
            if (treeLost) lostTrees++;
            else starved++;
            Callbacks.emit(l,at,NEST_LOST,null,1);
        }
    }
}
