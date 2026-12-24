package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import java.util.*;
import dev.terravita.api.GrowthEvent;
import dev.terravita.api.PlantingEvent;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import static dev.terravita.api.HabitatEditEvent.Kind.DECAY;
import static dev.terravita.api.HabitatEditEvent.Kind.GROW;
import static dev.terravita.TreeState.Tip;

final class TreeGrowth {
    static final int REACH=9;
    static final int ROOTING_TICKS=60, STEP_TICKS=40;
    static long segments,branches;

    static TreeState create(Species species,long genes,boolean natural) {
        var tree=Branching.of(species).individual(genes,natural);
        var shape=species.profile().shape();
        double scale=species.profile().size();
        if (scale!=1 || !shape.equals(Species.Shape.DEFAULT)) {
            tree.height=Math.clamp((int)Math.round(tree.height*shape.height()),4,38);
            tree.crownWidth=Math.clamp(tree.crownWidth,shape.minCrown(),shape.maxCrown());
            if (Branching.of(species).oak()) tree.trunkWidth=TreeSize.trunk(Branching.of(species),tree.crownWidth);
            int minimum=tree.height+OakTrunk.extraLogs(tree.height,tree.trunkWidth)+2;
            tree.blockLimit=Math.max(minimum+8,(int)Math.round(tree.blockLimit*scale));
            tree.capacity=Math.clamp((int)Math.round(tree.capacity*scale),minimum,tree.blockLimit-8);
        }
        return tree;
    }

    static boolean register(ServerLevel l,BlockPos root,Species s) {
        return register(l,root,s,false);
    }
    static boolean register(ServerLevel l,BlockPos root,Species s,boolean plantingApproved) {
        var chunk=Patch.loaded(l,root);
        if (chunk==null || !s.accepts(l,root.below()) || !l.getBlockState(root).is(s.sapling())) return false;
        var current=Patch.existing(chunk);
        if (current!=null && current.plants.containsKey(root)) return Flora.owned(l,root,root);
        if (!TerraVita.allowed(l,root,GROW) || !TerraVita.allowed(l,root.below(),GROW)) return false;
        if (!plantingApproved && Callbacks.post(new PlantingEvent(l,root.below(),root,s.key,
                PlantingEvent.Cause.SAPLING)).isCanceled()) return false;
        long now=l.getGameTime();
        var tree=create(s,genes(l,root,now),false);
        tree.nextGrowth=now+Rule.ROOT_TIME.i();
        var data=Patch.edit(chunk);
        data.owners.put(root.immutable(),root.asLong());
        data.plants.put(root.immutable(),new Patch.Plant(s,now,now,0,0,now+Flora.DAY,List.of(root.immutable()),tree));
        TestMode.change(l,root,0,s);
        Callbacks.emit(l,root,PLANTED,s,1);
        return true;
    }

    static long genes(ServerLevel l,BlockPos root,long salt) {
        return new SplittableRandom(l.getSeed()^root.asLong()^Long.rotateLeft(salt,29)).nextLong();
    }

    // Adopt existing shapes in place. A live terminal and outward lateral tips can
    // continue to extend without replacing the old trunk with a generated template.
    static void resume(TreeState t,BlockPos root,List<BlockPos> wood) {
        if (wood.isEmpty()) return;
        var r=Branching.draw(t);
        BlockPos top=Collections.max(wood,Comparator.comparingInt(BlockPos::getY));
        int h=top.getY()-root.getY()+1;
        t.height=Math.max(t.height,h);
        t.keepExisting(wood.size());
        if (t.capacity<=wood.size()) return;
        Branching.bud(t,top,r.nextInt(4),0,t.height-h);
        var ends=new ArrayList<BlockPos>();
        for (var q:wood) if (q.getY()>=root.getY()+Math.max(2,h/2) && !q.equals(top)) ends.add(q);
        for (int i=0;i<4 && !ends.isEmpty();i++) {
            var q=ends.remove(r.nextInt(ends.size()));
            int dx=q.getX()-root.getX(),dz=q.getZ()-root.getZ();
            int d=(dx|dz)==0?r.nextInt(4):Math.abs(dx)>Math.abs(dz)?(dx>0?1:3):(dz>0?2:0);
            Branching.bud(t,q,d,1,r.nextInt(2,5));
        }
    }

    // In a 1.x save blocks contained both leaves and logs. Read only attributed
    // positions, so that a player replacement never becomes part of the tree.
    static Patch.Plant migrate(ServerLevel l,BlockPos root,Patch.Plant p) {
        var t=Branching.of(p.species()).individual(genes(l,root,p.born()),false);
        var wood=new ArrayList<BlockPos>();
        for (var q:p.blocks()) {
            if (Patch.loaded(l,q)==null) return null;
            if (!Flora.owned(l,q,root)) continue;
            var state=l.getBlockState(q);
            if (state.is(p.species().stem())) wood.add(q);
            else if (state.is(p.species().foliage())) t.leaves.add(q);
        }
        t.seedling=wood.isEmpty();
        if (t.seedling) {
            t.forgetLeaf(root);
            wood.add(root);
            t.keepExisting(wood.size());
        } else resume(t,root,wood);
        var result=new Patch.Plant(p.species(),p.born(),p.last(),0,p.stress(),p.nextSeed(),List.copyOf(wood),t);
        Patch.edit(Patch.loaded(l,root)).plants.put(root,result);
        return result;
    }

    static void grow(ServerLevel l,BlockPos root,Patch.Plant plant,long now) {
        if (plant.tree()==null) plant=migrate(l,root,plant);
        if (plant==null) return;
        var t=plant.tree();
        var s=plant.species();
        long age=now-plant.born();
        if (!Flora.owned(l,root,root) || age>=t.lifeDays(s)*Flora.DAY) {
            Flora.die(l,root,plant);
            return;
        }
        var clock=SeasonClock.read(l);
        var season=clock.season();
        long elapsed=Math.clamp(now-plant.last(),1,Flora.DAY);
        var at=t.soil(root);
        var site=Soils.habitat(l,at).orElse(null);
        boolean winter=season==Waters.Season.WINTER;
        boolean wetland=s.form==Species.Form.MANGROVE || s.form==Species.Form.CYPRESS;
        boolean stressed=site==null;
        double vigor=.55;
        if (site!=null) {
            var soil=site.soil();
            boolean ill=Woodland.illness(l,root,plant,site,now);
            boolean dry=soil.moisture()<s.water()*(t.natural?.49:.64);
            boolean cold=site.temperature()<s.traits().low()-8;
            stressed=ill || (soil.flooded() && !wetland) || soil.pH()<s.traits().phMin()-.6 ||
                    soil.pH()>s.traits().phMax()+.5 || (!winter && (dry || cold ||
                    site.temperature()>s.traits().high()+8 || soil.nutrients()<s.food()*.42 ||
                    (t.seedling && site.light()<s.light()-3)));
            double water=Math.min(1.1,soil.moisture()/s.water());
            double food=Math.min(1.1,soil.nutrients()/s.food());
            double exposure=1-.34*site.canopy()-.17*site.density();
            double genetics=.86+((t.genes>>>11)&255)*.28/255.;
            vigor=Math.max(.16,water*food*exposure*genetics*(1-.56*Math.pow(plant.ageFraction(),3)));
        }
        long stress=Math.max(0,plant.stress()+(stressed?elapsed:-elapsed));
        if (stress>=(t.seedling?Rule.SEEDLING_STRESS.i():Rule.TREE_STRESS.i())*Flora.DAY) {
            Flora.die(l,root,plant);
            return;
        }
        var wood=plant.blocks();
        int previousLeaves=t.liveLeaves();
        boolean wasSeedling=t.seedling;
        if (!stressed && !winter && (s.evergreen() || !Canopy.falling(clock)) && t.growing(wood.size())) {
            var strategy=Branching.of(s);
            double seasonFactor=season==Waters.Season.AUTUMN?.42:season==Waters.Season.SPRING?1.22:1;
            var event=Callbacks.post(new GrowthEvent(l,root,s.key));
            double rate=event.isCanceled()?0:Rule.GROWTH.d()*s.profile().growth()*event.multiplier();
            t.energy=(float)Math.min(2,t.energy+strategy.rate*vigor*seasonFactor*elapsed/Flora.DAY*rate);
            // Even at maximum acceleration each new shoot gets time to show.
            // Unloading a chunk never queues a burst of catch-up steps.
            if (rate>0 && t.energy>=1 && now>=t.nextGrowth) {
                t.energy-=1;
                if (!t.natural) t.nextGrowth=now+Rule.STEP_TIME.i();
                wood=extend(l,root,plant,vigor);
            }
        }
        long next=plant.nextSeed();
        if (now>=next) {
            if (!stressed && !winter && plant.blooming()) {
                double fertility=Math.min(1,age/(double)(s.traits().mature()*Flora.DAY))
                        *Math.min(1,t.liveLeaves()/28.)*vigor;
                if (s.flowers(season) && l.random.nextDouble()<fertility) {
                    Dispersal.release(l,at,s);
                    if (Habitat.vital(l,root).pollinated>now) Dispersal.release(l,at,s);
                }
                if (l.random.nextInt(8)==0) Wildlife.found(l,root,List.of());
            }
            if (site!=null && !winter) {
                float demand=(.001f+Math.min(1,t.liveLeaves()/65f)*.002f)*(1+site.density());
                var soil=site.soil();
                Soils.amend(l,at,soil.flooded()?0:-Math.min(soil.moisture(),demand*1.6f),
                        s.form==Species.Form.ALDER?.006f:-Math.min(soil.nutrients(),demand),s.evergreen()?.002f:.0005f);
                SiteModel.change(l,at,s.evergreen()?-.007f:0,.012f,false);
            }
            next=now+Flora.DAY;
        }
        Patch.edit(Patch.loaded(l,root)).plants.put(root,new Patch.Plant(s,plant.born(),now,0,stress,next,wood,t));
        if (wasSeedling!=t.seedling || wood.size()>plant.blocks().size() || t.liveLeaves()>previousLeaves)
            Callbacks.emit(l,root,GREW,s,1);
    }

    /** Spend one growth unit. A blocked bud tries another direction, never replaces
     * a foreign block, and never rewrites a complete tree. */
    static List<BlockPos> extend(ServerLevel l,BlockPos root,Patch.Plant plant,double vigor) {
        var t=plant.tree();
        var wood=plant.blocks();
        var s=plant.species();
        if (!t.growing(wood.size()) || !Flora.owned(l,root,root)) return wood;
        if (wood.size()>=t.capacity) {
            Canopy.flush(l,root,null,plant,wood);
            return wood;
        }
        var strategy=Branching.of(s);
        var r=Branching.draw(t);
        if (t.seedling) {
            if (!Canopy.canPlace(l,root.above(),s.foliage())
                    || !placeWood(l,root,root,s,Direction.UP)) return wood;
            t.seedling=false;
            Branching.bud(t,root,r.nextInt(4),0,t.height-1);
            Canopy.flush(l,root,root,plant,wood);
            segments++;
            TestMode.change(l,root,1,s);
            return wood;
        }
        // Crowded or roofed-in trees keep their buds but retry less often.
        if (t.failures>=6 && (t.steps&3)!=0) return wood;
        boolean rising=t.tips.stream().anyMatch(tip->tip.order()==0);
        if (t.trunkWidth>1) {
            // A square trunk (also in older saves) can be rooted at any of its
            // corners. Do not grow a second offset square around that corner.
            if (t.trunkCursor==0 && wood.size()>1 &&
                    wood.stream().anyMatch(q->q.getY()==root.getY() && !q.equals(root)))
                t.trunkCursor=OakTrunk.extraLogs(t.height,t.trunkWidth);
            var side=OakTrunk.thicken(l,root,s,t,rising);
            if (side!=null) return added(l,root,plant,side,false,Direction.UP);
        }
        boolean trySide=rising && (t.failures&1)!=0;
        if (t.tips.isEmpty() || trySide && t.tips.size()==1) {
            // Epicormic buds can replace a lost branch.
            int from=r.nextInt(wood.size());
            for (int i=0;i<wood.size();i++) {
                var q=wood.get((from+i)%wood.size());
                if (q.getY()<root.getY()+strategy.firstLimb(t)) continue;
                Branching.bud(t,q,r.nextInt(4),1,strategy.limbLength(t,2+r.nextInt(3)));
                break;
            }
            if (t.tips.isEmpty()) return blocked(l,root,plant);
        }
        int idx=r.nextInt(t.tips.size());
        if (trySide && t.tips.get(idx).order()==0) idx=(idx+1)%t.tips.size();
        else if (rising && !trySide && (t.trunkWidth>1 || r.nextDouble()<.83)) for (int i=0;i<t.tips.size();i++)
            if (t.tips.get(i).order()==0) { idx=i; break; }
        var tip=t.tips.remove(idx);
        var from=tip.at();
        // A bud laid down on the leader may have acquired another layer of
        // wood around it. Move it to the bark on that same horizontal axis.
        if (t.trunkWidth>1 && tip.order()==1 && from.getX()==root.getX() && from.getZ()==root.getZ()) {
            var side=from.relative(Woodland.SIDES[tip.heading()]);
            if (wood.contains(side) && Flora.owned(l,side,root) && l.getBlockState(side).is(s.stem())) {
                from=side;
                tip=new Tip(from,tip.heading(),tip.order(),tip.remaining());
            }
        }
        if (!Flora.owned(l,from,root) || !l.getBlockState(from).is(s.stem())) return blocked(l,root,plant);
        int y=from.getY()-root.getY();
        var preferred=strategy.direction(tip,y,r);
        var choice=select(l,root,tip,strategy,preferred,t,s,r);
        if (choice==null || !placeWood(l,root,from.relative(choice),s,choice)) {
            // A passing mob or a temporary obstruction must not permanently stop the leader.
            if (tip.order()==0 && y<t.height-1) t.tips.add(tip);
            return blocked(l,root,plant);
        }
        var at=from.relative(choice);
        int heading=choice.getAxis().isVertical()?tip.heading():Arrays.asList(Woodland.SIDES).indexOf(choice);
        int length=tip.remaining()-1;
        if (tip.order()==0 && choice.getAxis().isHorizontal() && at.getY()-root.getY()<t.height-1) length++;
        Branching.bud(t,at,heading,tip.order(),length);
        strategy.branch(t,tip,at,at.getY()-root.getY(),vigor*s.profile().shape().branching(),r);
        return added(l,root,plant,at,tip.order()>0,choice);
    }

    private static List<BlockPos> blocked(ServerLevel l,BlockPos root,Patch.Plant plant) {
        var t=plant.tree();
        t.failures++;
        if (t.front==null || !t.front.exhausted()) Canopy.flush(l,root,null,plant,plant.blocks());
        return plant.blocks();
    }

    private static List<BlockPos> added(ServerLevel l,BlockPos root,Patch.Plant plant,BlockPos at,
                                        boolean branch,Direction direction) {
        var t=plant.tree();
        t.failures=0;
        t.forgetLeaf(at);
        var updated=new ArrayList<>(plant.blocks());
        updated.add(at);
        if (updated.size()>=t.capacity) t.tips.clear();
        Canopy.flush(l,root,at,plant,updated,direction);
        segments++;
        if (branch) branches++;
        TestMode.change(l,root,1,plant.species());
        return List.copyOf(updated);
    }

    private static Direction select(ServerLevel l,BlockPos root,Tip tip,Branching strategy,Direction preferred,
                                    TreeState t,Species species,SplittableRandom random) {
        Direction best=null;
        double score=-1;
        for (Direction d:Direction.values()) {
            if (d==Direction.DOWN && preferred!=d) continue;
            if (tip.order()==0 && d!=Direction.UP &&
                    (tip.at().getY()<root.getY()+2 || t.trunkWidth>1 || strategy.oak())) continue;
            var q=tip.at().relative(d);
            // An upward lateral bud must not occupy the next leader site and
            // permanently trap a straight trunk underneath its own branch.
            if (tip.order()>0 && q.getX()==root.getX() && q.getZ()==root.getZ()) continue;
            if (tip.order()>0 && (strategy==Branching.SPRUCE || strategy==Branching.CEDAR)
                    && q.getY()>=root.getY()+t.height-2) continue;
            if (q.getY()<=root.getY() || q.getY()>=root.getY()+t.height ||
                    !t.inside(q.getX()-root.getX(),q.getZ()-root.getZ(),1) ||
                    Patch.loaded(l,q)==null) continue;
            var old=l.getBlockState(q);
            if (!old.isAir() && !(Flora.owned(l,q,root) && t.leaves.contains(q))) continue;
            // In a narrow gap, keep the last live leaf until the next shoot
            // has somewhere to go. A blocked leader can retry after a cut.
            if (!t.natural && t.liveLeaves()==1 && t.leaves.contains(q) && !t.dormant.contains(q)
                    && !Canopy.roomForShoot(l,q,species)) continue;
            if (q.equals(tip.at().below()) && q.getY()<root.getY()+2) continue;
            int light=l.getBrightness(LightLayer.SKY,q.above());
            double lateral=d.getAxis().isHorizontal()?strategy.spread:1;
            double value=(d==preferred?4.6:0)+(d==Direction.UP && tip.order()==0?2.1:0)
                    +light*.38+random.nextDouble()*lateral;
            if (value>score && TerraVita.allowed(l,q,GROW)) { score=value; best=d; }
        }
        return best;
    }

    static boolean placeWood(ServerLevel l,BlockPos root,BlockPos q,Species s,Direction d) {
        if (Patch.loaded(l,q)==null || !TerraVita.allowed(l,q,GROW)) return false;
        var old=l.getBlockState(q);
        Habitat.Mulch litter=null;
        if (q.getY()==root.getY() && old.is(ForestBlocks.LITTER.get())) {
            var h=Habitat.read(l,q);
            litter=h==null?null:h.mulch.get(q);
            // Manually placed litter and old saves without provenance are protected.
            if (litter==null || !litter.visible() || !litter.natural() || h.placed.contains(q) ||
                    !TerraVita.allowed(l,q,DECAY)) return false;
        }
        if ((!old.isAir() && litter==null && !Flora.owned(l,q,root)) || old.hasBlockEntity() || !old.getFluidState().isEmpty()
                || BeePopulation.entrance(l,q)) return false;
        BlockState state=s.stem().defaultBlockState();
        if (state.hasProperty(BlockStateProperties.AXIS)) state=state.setValue(BlockStateProperties.AXIS,d.getAxis());
        if (!l.isUnobstructed(state,q,CollisionContext.empty()) || !l.setBlock(q,state,Block.UPDATE_CLIENTS)) return false;
        if (litter!=null) Habitat.edit(l,q).mulch.put(q.immutable(),litter.buried());
        Patch.edit(Patch.loaded(l,q)).owners.put(q.immutable(),root.asLong());
        return true;
    }
}
