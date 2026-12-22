package dev.terravita;

import dev.terravita.api.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

final class Flora {
    static final long DAY=24000;
    static final int CAP=26;

    static boolean owned(ServerLevel level,BlockPos pos,BlockPos root) {
        Patch p=Patch.existing(Patch.loaded(level,pos));
        return p!=null && Objects.equals(p.owners.get(pos),root.asLong());
    }

    // No changes until the whole stage fits, including a guard band for block updates.
    static boolean herb(ServerLevel level,BlockPos root,Species species,int stage,Patch.Plant previous) {
        if (species.tree() || !species.available() || !Waters.margin(level,root,6)) return false;
        Map<BlockPos,BlockState> shape=species.herb(root);
        if (!shape.get(root).canSurvive(level,root)) return false;
        for (var e:shape.entrySet()) {
            BlockPos pos=e.getKey();
            if (Patch.loaded(level,pos)==null || !TerraVita.allowed(level,pos,HabitatEditEvent.Kind.GROW)
                    || BeePopulation.entrance(level,pos)) return false;
            BlockState old=level.getBlockState(pos);
            if (!old.getFluidState().isEmpty() || old.hasBlockEntity() ||
                    (!old.isAir() && !owned(level,pos,root))) return false;
            if (old.isAir() && e.getValue().blocksMotion() && !level.isUnobstructed(e.getValue(),pos,
                    net.minecraft.world.phys.shapes.CollisionContext.empty())) return false;
        }
        if (previous!=null) for (BlockPos pos:previous.blocks()) {
            if (!shape.containsKey(pos) && owned(level,pos,root) &&
                    !TerraVita.allowed(level,pos,HabitatEditEvent.Kind.DECAY)) return false;
        }
        if (previous!=null) for (BlockPos pos:previous.blocks())
            if (!shape.containsKey(pos)) erase(level,pos,root);
        for (var e:shape.entrySet()) {
            BlockPos pos=e.getKey();
            BlockState before=level.getBlockState(pos);
            if (!before.getFluidState().isEmpty() || (!before.isAir() && !owned(level,pos,root))) continue;
            if (!before.is(e.getValue().getBlock())) level.setBlock(pos,e.getValue(),Block.UPDATE_CLIENTS);
            if (level.getBlockState(pos).is(e.getValue().getBlock()))
                Patch.edit(Patch.loaded(level,pos)).owners.put(pos,root.asLong());
        }
        long now=level.getGameTime();
        Patch.edit(Patch.loaded(level,root)).plants.put(root.immutable(),new Patch.Plant(species,
                previous==null?now:previous.born(),now,stage,previous==null?0:previous.stress(),
                previous==null?now+DAY:previous.nextSeed(),List.copyOf(shape.keySet())));
        TestMode.change(level,root,previous==null?0:1,species);
        return true;
    }

    private static void erase(ServerLevel level,BlockPos pos,BlockPos root) {
        if (!owned(level,pos,root)) return;
        BlockState state=level.getBlockState(pos);
        if (!state.hasBlockEntity() && state.getFluidState().isEmpty())
            level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
        Patch.edit(Patch.loaded(level,pos)).owners.remove(pos);
    }

    private static boolean canRetire(ServerLevel level,BlockPos root,Collection<BlockPos> positions) {
        for (BlockPos pos:positions) {
            if (Patch.loaded(level,pos)==null) return false;
            if (owned(level,pos,root) && !TerraVita.allowed(level,pos,HabitatEditEvent.Kind.DECAY)) return false;
        }
        return true;
    }

    static boolean retire(ServerLevel level,BlockPos root,Patch.Plant plant) {
        if (!Waters.margin(level,root,6) || !canRetire(level,root,plant.blocks())) return false;
        var t=plant.tree();
        if (t!=null && !canRetire(level,root,t.leaves)) return false;
        if (plant.species().tree()) BeePopulation.treeLost(level,root);
        if (t!=null) for (var pos:t.leaves) erase(level,pos,root);
        for (BlockPos pos:plant.blocks()) erase(level,pos,root);
        Patch.edit(Patch.loaded(level,root)).plants.remove(root);
        Habitat.edit(level,root).health.remove(root);
        TestMode.change(level,root,2,plant.species());
        Soils.amend(level,t==null?root.below():t.soil(root),0,.018f,plant.species().tree()?.09f:.015f);
        return true;
    }

    static boolean die(ServerLevel l,BlockPos root,Patch.Plant p) {
        boolean tree=p.woody();
        boolean stump=tree && Flora.owned(l,root,root) && l.getBlockState(root).is(p.species().stem());
        int logs=tree?Woodland.logs(l,root,p):0;
        if (!retire(l,root,p)) return false;
        if (tree) {
            Woodland.fall(l,root,p,logs,stump);
            SiteModel.change(l,p.tree().soil(root),0,.035f,false);
        }
        return true;
    }

    static boolean room(ServerLevel level,BlockPos root,Species species) {
        int cover=0;
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) {
            Patch patch=Patch.existing(Patch.loaded(level,root.offset(dx*16,0,dz*16)));
            if (patch==null) continue;
            for (var e:patch.plants.entrySet()) {
                if (!e.getValue().species().tree()) continue;
                double d=root.distSqr(e.getKey());
                if (species.tree() && d<25) return false;
                if (d<64) cover++;
            }
        }
        return cover < (species.tree()?4:6);
    }

    static boolean plant(ServerLevel level,BlockPos soil,Species species) {
        BlockPos root=soil.above();
        LevelChunk chunk=Patch.loaded(level,root);
        if (chunk==null || !Waters.margin(level,root,6) || !level.getBlockState(root).isAir()
                || !TerraVita.allowed(level,soil,HabitatEditEvent.Kind.GROW)) return false;
        Patch patch=Patch.existing(chunk);
        if (patch!=null && (patch.plants.size()>=CAP || patch.plants.containsKey(root))) return false;
        if (!room(level,root,species) || BeePopulation.entrance(level,root)) return false;
        SoilSample reading=Soils.read(level,soil).orElse(null);
        if (species.limitation(level,soil,reading)!=null) return false;
        if (species.tree()) {
            if (!TerraVita.allowed(level,root,HabitatEditEvent.Kind.GROW)) return false;
            var sapling=ForestBlocks.SAPLINGS.get(species).get().defaultBlockState();
            if (!sapling.canSurvive(level,root) || !level.setBlock(root,sapling,Block.UPDATE_CLIENTS)) return false;
            if (!TreeGrowth.register(level,root,species)) {
                if (level.getBlockState(root).is(sapling.getBlock()))
                    level.setBlock(root,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS);
                return false;
            }
        } else if (!herb(level,root,species,0,null)) return false;
        Soils.amend(level,soil,0,-.008f,0);
        return true;
    }

    static void grow(ServerLevel level,BlockPos root,Patch.Plant p) {
        long now=level.getGameTime();
        if (now-p.last()<500 || !Waters.margin(level,root,6)) return;
        Species s=p.species();
        if (!s.available()) return;
        if (!s.tree() && Habitat.read(level,root).covered.containsKey(root)) return;
        long age=now-p.born();
        var condition=Habitat.vital(level,root);
        if (condition.fire!=0) return;
        if (s.tree()) {
            if (now-p.last()>=1200 && Waters.margin(level,root,TreeGrowth.REACH))
                TreeGrowth.grow(level,root,p,now);
            return;
        }
        if (!owned(level,root,root) || age>=s.traits().age()*DAY) {
            die(level,root,p);
            return;
        }
        BlockPos ground=root.below();
        HabitatSample habitat=Soils.habitat(level,ground).orElse(null);
        SoilSample soil=habitat==null?null:habitat.soil();
        long elapsed=Math.min(DAY,now-p.last());
        boolean stressed=soil==null || soil.moisture()<s.water*.72 || soil.nutrients()<s.food*.6
                || soil.flooded() || (s.limitation(level,ground,soil)!=null);
        if (habitat!=null) {
            boolean ill=Woodland.illness(level,root,p,habitat,now);
            boolean crowded=habitat.density()>.9 && habitat.canopy()>.5 && p.herbStage()<2;
            boolean incompatible=habitat.temperature()<s.traits().low()-9 || habitat.temperature()>s.traits().high()+6
                    || soil.pH()<s.traits().phMin()-.3 || soil.pH()>s.traits().phMax()+.3;
            stressed |= ill || crowded || incompatible ||
                    (p.herbStage()<1 && habitat.light()<s.light-3) ||
                    (habitat.succession()>.58 && habitat.canopy()>.4 && s.light>=9);
        }
        long stress=Math.max(0,p.stress()+(stressed ? elapsed : -elapsed));
        if (stress>=2*DAY) {
            die(level,root,p);
            return;
        }
        Waters.Season season=Waters.season(level);
        int stage=age>=s.traits().age()*DAY*4/5 ? 3 : age>=s.traits().mature()*DAY ? 2 : age>=DAY ? 1 : 0;
        if (stage>p.herbStage() && !stressed && (season!=Waters.Season.WINTER || s==Species.FROSTED_GRASS)) {
            int next=p.herbStage()+1;
            if (herb(level,root,s,next,p)) p=Patch.existing(Patch.loaded(level,root)).plants.get(root);
            else stress+=elapsed;
        }
        long seed=p.nextSeed();
        if (now>=seed) {
            if (!stressed && p.herbStage()==2 && s.flowers(season)) {
                Dispersal.release(level,ground,s);
                if (condition.pollinated>now) Dispersal.release(level,ground,s);
            }
            if (soil!=null) {
                float litter=.002f;
                float demand=(.002f+p.herbStage()*.001f)*(1+habitat.density());
                Soils.amend(level,ground,-Math.min(soil.moisture(),demand*1.8f),
                        s==Species.CLOVER?.009f:-Math.min(soil.nutrients(),demand),litter);
                SiteModel.change(level,ground,0,.006f,false);
            }
            seed=now+DAY;
        }
        Patch.edit(Patch.loaded(level,root)).plants.put(root,new Patch.Plant(s,p.born(),now,
                p.herbStage(),stress,seed,p.blocks()));
    }
}
