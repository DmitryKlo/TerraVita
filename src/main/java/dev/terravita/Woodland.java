package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import dev.terravita.api.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import static dev.terravita.api.HabitatEditEvent.Kind.*;

/** Deadwood stays individually harvestable. No ownership is inherited from natural logs. */
final class Woodland {
    static final Direction[] SIDES={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
    static int logs(ServerLevel l,BlockPos root,Patch.Plant p) {
        int total=0;
        for (var b:p.blocks()) if (Flora.owned(l,b,root) && l.getBlockState(b).is(p.species().stem())) total++;
        return total;
    }
    static boolean place(ServerLevel l,BlockPos at,BlockState log,boolean stump) {
        if (Patch.loaded(l,at)==null || !l.getBlockState(at).isAir() || BeePopulation.entrance(l,at)
                || Soils.ground(l.getBlockState(at.below()))==null || l.getBlockState(at.below()).is(Blocks.FARMLAND)
                || !l.isUnobstructed(log,at,CollisionContext.empty()) || !TerraVita.allowed(l,at,DECAY)) return false;
        var prior=Habitat.read(l,at);
        if (prior!=null && prior.wood.size()>=96) return false;
        if (!l.setBlock(at,log,Block.UPDATE_CLIENTS)) return false;
        Habitat.edit(l,at).wood.put(at.immutable(),new Habitat.Litter(l.getGameTime(),0,false,stump));
        return true;
    }

    static void fall(ServerLevel l,BlockPos root,Patch.Plant p,int logs,boolean stump) {
        if (logs<=0) return;
        BlockState up=p.species().stem().defaultBlockState();
        if (stump && place(l,root,up,true)) logs--;
        int max=0;
        Direction dir=null;
        int start=l.random.nextInt(4);
        for (int i=0;i<4;i++) {
            Direction d=SIDES[(i+start)%4];
            int n=0;
            for (int j=1;j<=Math.min(Rule.FALL_LENGTH.i(),logs);j++) {
                BlockPos q=root.relative(d,j);
                if (Patch.loaded(l,q)==null || !l.getBlockState(q).isAir() ||
                        Soils.ground(l.getBlockState(q.below()))==null || l.getBlockState(q.below()).is(Blocks.FARMLAND)
                        || !TerraVita.allowed(l,q,DECAY)) break;
                n++;
            }
            if (n>max) { max=n; dir=d; }
        }
        if (dir!=null) {
            BlockState side=up.hasProperty(BlockStateProperties.AXIS)?up.setValue(BlockStateProperties.AXIS,dir.getAxis()):up;
            for (int j=1;j<=max;j++) if (!place(l,root.relative(dir,j),side,false)) break;
        }
    }

    static void decay(ServerLevel l,BlockPos pos,Habitat.Litter w,long now) {
        if (now-w.last()<1200 || !Waters.margin(l,pos,2) || !TerraVita.allowed(l,pos,DECAY)) return;
        BlockPos ground=pos.below();
        var sample=Soils.habitat(l,ground).orElse(null);
        float wet=sample==null?.25f:sample.soil().moisture();
        float warm=sample==null?.4f:SiteModel.clamp((sample.temperature()+5)/20);
        boolean fungus=w.fungus() || (wet>.42 && warm>.1 && (w.rot()>.08 || l.random.nextInt(6)==0));
        float rot=w.rot()+(now-w.last())/(float)Flora.DAY*(.008f+wet*.045f)*(.25f+warm)*(fungus?Rule.FUNGI.f():1)*Rule.ROT.f();
        if (fungus) {
            BlockPos cap=pos.above();
            if (l.getBlockState(cap).isAir() && TerraVita.allowed(l,cap,DECAY)) {
                var mushroom=(w.stump()?Blocks.RED_MUSHROOM:Blocks.BROWN_MUSHROOM).defaultBlockState();
                if (mushroom.canSurvive(l,cap)) l.setBlock(cap,mushroom,Block.UPDATE_CLIENTS);
                else if (l.random.nextInt(4)==0) l.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,
                        pos.getX()+.5,pos.getY()+1.1,pos.getZ()+.5,3,.28,.15,.28,0);
            }
            for (Direction side:SIDES) {
                BlockPos q=pos.relative(side);
                Habitat h=Habitat.read(l,q);
                var next=h==null?null:h.wood.get(q);
                if (next!=null && !next.fungus() && TerraVita.allowed(l,q,DECAY)) {
                    Habitat.edit(l,q).wood.put(q,new Habitat.Litter(next.last(),next.rot(),true,next.stump()));
                    break;
                }
            }
        }
        float converted=Math.max(0,Math.min(1,rot)-w.rot());
        if (sample!=null && converted>0 && Soils.amend(l,ground,0,converted*.105f,converted*.24f).isPresent())
            SiteModel.change(l,ground,-converted*.22f,converted*.15f,false);
        if (rot>=1) {
            l.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            Habitat.edit(l,pos).wood.remove(pos);
        } else Habitat.edit(l,pos).wood.put(pos,new Habitat.Litter(now,rot,fungus,w.stump()));
    }

    static boolean infect(ServerLevel l,BlockPos root,float amount) {
        Patch patch=Patch.existing(Patch.loaded(l,root));
        var p=patch==null?null:patch.plants.get(root);
        if (p==null || !p.woody() || !TerraVita.allowed(l,root,DECAY)) return false;
        var v=Habitat.vital(l,root);
        v.beetles=SiteModel.clamp(v.beetles+amount*(1-.63*p.species().traits().resistance()));
        Callbacks.emit(l,root,HEALTH_CHANGED,p.species(),1);
        return true;
    }

    static boolean illness(ServerLevel l,BlockPos root,Patch.Plant p,HabitatSample site,long now) {
        var v=Habitat.vital(l,root);
        if (now-v.last>=3000) {
            float days=Math.min(1,(now-v.last)/(float)Flora.DAY);
            v.last=now;
            var s=p.species();
            float r=s.traits().resistance(), wet=site.soil().moisture();
            boolean cold=site.temperature()<0 || Waters.season(l)==Waters.Season.WINTER;
            if (p.woody()) {
                // Incidence, recovery and transmission are rates per ecological day.
                // A well watered neighbour can clear a small inoculum before it spreads.
                double drought=Math.max(0,1-wet/s.water());
                double frailty=Math.pow(p.ageFraction(),4);
                double risk=.0015+.07*drought+.053*frailty+(p.stress()>Flora.DAY?.028:0);
                if (!cold && v.beetles==0 && l.random.nextDouble()<risk*(1-r)*days*Rule.BEETLE_RISK.d()) infect(l,root,.38f);
                if (v.beetles>0) {
                    double change=cold?-.082:
                            .16*drought+.19*frailty+.086*v.beetles-.025-.07*r;
                    v.beetles=SiteModel.clamp(v.beetles+days*change);
                    if (v.beetles>.4 && !cold) {
                        l.sendParticles(ParticleTypes.ASH,root.getX()+.5,root.getY()+1,root.getZ()+.5,5,.45,.6,.45,0);
                        if (l.random.nextDouble()<.052*days*v.beetles*Rule.BEETLE_RISK.d()) spreadBeetles(l,root);
                    }
                }
            }
            boolean damp=wet>.68 && site.density()>.26 && !cold;
            double daily=damp?.085*(1-r)*Rule.DISEASE.d():-.065*r;
            v.disease=SiteModel.clamp(v.disease+days*daily);
        }
        return v.disease>.7 || v.beetles>.76;
    }

    static void spreadBeetles(ServerLevel l,BlockPos origin) {
        List<BlockPos> targets=new ArrayList<>();
        Habitat.visit(l,origin,Rule.BEETLE_RADIUS.i(),(b,p)->{
            if (!b.equals(origin) && p.woody()) targets.add(b);
        });
        if (!targets.isEmpty()) infect(l,targets.get(l.random.nextInt(targets.size())),.42f);
    }

    static boolean ignite(ServerLevel l,BlockPos root) {
        Patch p=Patch.existing(Patch.loaded(l,root));
        if (!Rule.FIRE.on() || p==null || !p.plants.containsKey(root) || !p.plants.get(root).species().available() || p.habitat.covered.containsKey(root) ||
                !TerraVita.allowed(l,root,FIRE)) return false;
        var v=Habitat.vital(l,root);
        if (v.fire!=0) return false;
        v.fire=l.getGameTime()+Rule.FIRE_TICKS.i();
        Callbacks.emit(l,root,IGNITED,p.plants.get(root).species(),1);
        return true;
    }
    static void lightning(ServerLevel l,BlockPos at) {
        BlockPos[] best={null};
        Habitat.visit(l,at,17,(root,p)->{
            if (Math.abs(root.getX()-at.getX())<=4 && Math.abs(root.getZ()-at.getZ())<=4 &&
                (best[0]==null || root.distSqr(at)<best[0].distSqr(at))) best[0]=root;
        });
        if (best[0]!=null) ignite(l,best[0]);
    }

    static void burn(ServerLevel l,BlockPos root,Habitat.Vital v,long now) {
        if (v.fire==0 || !TerraVita.allowed(l,root,FIRE)) return;
        Patch patch=Patch.existing(Patch.loaded(l,root));
        var p=patch.plants.get(root);
        if (p==null) { Habitat.edit(l,root).health.remove(root); return; }
        if (!p.species().available()) return;
        l.sendParticles(ParticleTypes.FLAME,root.getX()+.5,root.getY()+1,root.getZ()+.5,22,.6,1,.6,.04);
        l.sendParticles(ParticleTypes.LARGE_SMOKE,root.getX()+.5,root.getY()+2,root.getZ()+.5,9,.5,.5,.5,.06);
        if (now<v.fire) return;
        boolean rain=l.isRaining();
        if (!Flora.retire(l,root,p)) return;
        var soil=root.below();
        Soils.amend(l,soil,0,.12f,0);
        SiteModel.change(l,soil,.42f,0,true);
        Habitat.visit(l,root,p.species().tree()?8:4,(q,next)->{
            var reading=Soils.read(l,q.below()).orElse(null);
            if (reading==null || reading.flooded()) return;
            double chance=Math.max(0,.92-reading.moisture())*(rain?.25:1)*Rule.FIRE_SPREAD.d();
            if (l.random.nextDouble()<chance) ignite(l,q);
        });
    }
}
