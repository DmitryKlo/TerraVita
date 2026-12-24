package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.particles.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import static dev.terravita.api.HabitatEditEvent.Kind.*;

final class Canopy {
    static final int MAX_FLUSH=6;
    static long shed,returned;
    static int particles;

    static void flush(ServerLevel l,BlockPos root,BlockPos tip,Patch.Plant p,List<BlockPos> wood) {
        flush(l,root,tip,p,wood,Direction.UP);
    }

    static void flush(ServerLevel l,BlockPos root,BlockPos tip,Patch.Plant p,List<BlockPos> wood,Direction growth) {
        var t=p.tree();
        var s=p.species();
        boolean done=wood.size()>=t.capacity;
        int first=root.getY()+CrownGrowth.base(s,t);
        // The growing point follows the leader, including sideways turns. A
        // lower trunk thickening or a reload must not move it back to the soil.
        if (!t.natural && !done && t.front==null) {
            var leader=t.tips.stream().filter(b->b.order()==0).map(TreeState.Tip::at).findFirst()
                    .orElseGet(()->Collections.max(wood,Comparator.comparingInt(BlockPos::getY)));
            var cap=leader.above();
            // The advancing front is reconstructed after a save. A permanent
            // first tier already present above a log is not an obstruction.
            boolean roof=cap.getY()<=first && (t.shootCap!=null || t.leaves.isEmpty()) &&
                    !cap.equals(t.shootCap) && !canPlace(l,cap,s.foliage());
            if (roof && leader.equals(t.shootCap) && t.liveLeaves()>0) return;
            if ((cap.getY()<first || roof || s.form==Species.Form.DARK_OAK && !CrownGrowth.darkSite(t,root,cap))
                    && wood.stream().noneMatch(q->q.getY()>leader.getY())) {
                if (cap.equals(t.shootCap) && Flora.owned(l,cap,root)) return;
                if (t.shootCap!=null) liftShoot(l,root,s,t);
                if (flushLeaf(l,root,cap,s,t)) {
                    t.shootCap=cap;
                    for (var d:Woodland.SIDES) flushLeaf(l,root,cap.relative(d),s,t);
                } else if (t.liveLeaves()==0) {
                    // A roof can block the next vertical leaf. Keep a bud
                    // attached directly to the last log until a gap opens.
                    for (var d:Woodland.SIDES) if (flushLeaf(l,root,leader.relative(d),s,t)) {
                        t.shootCap=leader;
                        break;
                    }
                }
                return;
            }
        }
        if (t.shootCap!=null) liftShoot(l,root,s,t);
        int remaining=t.leafLimit()-t.leaves.size();
        if (remaining>0) {
            t.front=t.front==null?new CrownGrowth(root,s,t,wood):t.front.shoot(t,tip,wood);
            int quota=Math.clamp((remaining+t.capacity-wood.size())/(t.capacity-wood.size()+1),
                    1,Math.min(MAX_FLUSH,3+t.liveLeaves()/12));
            if (growth.getAxis().isHorizontal() && Branching.of(s).oak() && tip.getY()>=first) {
                var end=tip.relative(growth);
                if (t.inside(end.getX()-root.getX(),end.getZ()-root.getZ(),0) &&
                        (s.form!=Species.Form.DARK_OAK || CrownGrowth.darkSite(t,root,end)) && flushLeaf(l,root,end,s,t)) {
                    t.front.touch(end);
                    quota--;
                }
            }
            // Cover a newly exposed branch before expanding the outer foliage.
            // A leader consumes its own cap on its next upward step.
            if (quota>0 && tip!=null && tip.getY()+1>=first &&
                    t.inside(tip.getX()-root.getX(),tip.getZ()-root.getZ(),0) &&
                    (s.form!=Species.Form.DARK_OAK || CrownGrowth.darkSite(t,root,tip.above())) &&
                    l.getBlockState(tip.above()).isAir() && !covered(t,tip) && flushLeaf(l,root,tip.above(),s,t)) {
                t.front.touch(tip.above());
                quota--;
            }
            if (quota>0) t.front.spread(l,t,quota);
        }
        if (t.leaves.size()>=t.leafLimit() || done && t.front!=null && t.front.exhausted()) {
            t.front=null;
            if (done) t.crownClosed=true;
        }
    }

    // A vertical step has already converted the centre to wood. A horizontal
    // step may leave the old centre behind. Only remove owned shoot sites.
    private static void liftShoot(ServerLevel l,BlockPos root,Species s,TreeState t) {
        for (int i=-1;i<Woodland.SIDES.length;i++) {
            var q=i<0?t.shootCap:t.shootCap.relative(Woodland.SIDES[i]);
            if (!t.leaves.contains(q) || Patch.loaded(l,q)==null) continue;
            if (!Flora.owned(l,q,root)) {
                t.forgetLeaf(q);
                continue;
            }
            var state=l.getBlockState(q);
            if (state.is(s.foliage()) && !state.hasBlockEntity() && state.getFluidState().isEmpty() &&
                    TerraVita.allowed(l,q,DECAY) && l.setBlock(q,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS))
                t.forgetLeaf(q);
        }
        t.shootCap=null;
    }

    private static boolean covered(TreeState t,BlockPos at) {
        for (var leaf:t.leaves)
            if (leaf.getY()>at.getY() && leaf.getX()==at.getX() && leaf.getZ()==at.getZ()) return true;
        return false;
    }

    static boolean flushLeaf(ServerLevel l,BlockPos root,BlockPos q,Species s,TreeState t) {
        if (t.leaves.size()>=t.leafLimit() && !t.dormant.contains(q)) return false;
        if (!place(l,root,q,t.variants.getOrDefault(q,s.foliage()))) return false;
        // A new shoot may reach a dormant site before that leaf's scheduled spring return.
        if (t.dormant.remove(q)) {
            returned++;
            Callbacks.emit(l,q,LEAVES_RESTORED,s,1);
        }
        else if (!t.leaves.contains(q)) t.leaves.add(q);
        return true;
    }

    static boolean adjacent(ServerLevel l,BlockPos at,BlockPos root) {
        for (var side:Direction.values()) if (Flora.owned(l,at.relative(side),root)) return true;
        return false;
    }

    static boolean canPlace(ServerLevel l,BlockPos at,Block leaf) {
        if (Patch.loaded(l,at)==null || !l.getBlockState(at).isAir() || !TerraVita.allowed(l,at,GROW)
                || BeePopulation.entrance(l,at)) return false;
        var state=leaf.defaultBlockState();
        return !state.hasBlockEntity() && l.isUnobstructed(state,at,CollisionContext.empty());
    }

    static boolean roomForShoot(ServerLevel l,BlockPos at,Species species) {
        var leaf=species.foliage();
        if (canPlace(l,at.above(),leaf)) return true;
        for (var d:Woodland.SIDES) if (canPlace(l,at.relative(d),leaf)) return true;
        return false;
    }

    private static boolean place(ServerLevel l,BlockPos root,BlockPos at,Block leaf) {
        if (!canPlace(l,at,leaf)) return false;
        BlockState state=leaf.defaultBlockState();
        if (state.hasProperty(LeavesBlock.PERSISTENT)) state=state.setValue(LeavesBlock.PERSISTENT,true);
        if (!l.setBlock(at,state,Block.UPDATE_CLIENTS)) return false;
        Patch.edit(Patch.loaded(l,at)).owners.put(at,root.asLong());
        return true;
    }

    private static double threshold(TreeState t,BlockPos at) {
        long x=at.asLong()^t.genes;
        x=(x^(x>>>30))*0xbf58476d1ce4e5b9L;
        x=(x^(x>>>27))*0x94d049bb133111ebL;
        return ((x^(x>>>31))>>>11)*0x1.0p-53;
    }

    private static final float FALL_START=1f/3, FALL_END=.75f;

    static boolean falling(SeasonClock.Reading clock) {
        return clock.season()==Waters.Season.WINTER ||
                clock.season()==Waters.Season.AUTUMN && clock.progress()>=FALL_START;
    }

    // Trim only the excess outline of a previously generated dark oak. Leave
    // neighbouring trees, replacement blocks, temporary shoots and wood intact.
    private static int roundOldOak(ServerLevel l,BlockPos root,Patch.Plant p,int limit) {
        var t=p.tree();
        if (!Waters.margin(l,root,TreeGrowth.REACH)) return 0;
        int removed=0;
        for (int i=t.leaves.size()-1;i>=0;i--) {
            var at=t.leaves.get(i);
            if (t.shootCap!=null && at.distManhattan(t.shootCap)<=1 ||
                    at.getY()<root.getY()+CrownGrowth.base(p.species(),t) ||
                    CrownGrowth.darkSite(t,root,at)) continue;
            if (Patch.loaded(l,at)==null) continue;
            if (!t.dormant.contains(at) && Flora.owned(l,at,root)) {
                var old=l.getBlockState(at);
                if (!old.is(t.variants.getOrDefault(at,p.species().foliage())) ||
                        old.hasBlockEntity() || !old.getFluidState().isEmpty() || !TerraVita.allowed(l,at,DECAY) ||
                        !l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS)) continue;
            }
            t.forgetLeaf(at);
            t.front=null;
            t.crownClosed=false;
            if (++removed>=limit) return removed;
        }
        t.checkContour=false;
        return removed;
    }

    static int cycle(ServerLevel l,BlockPos root,Patch.Plant p,SeasonClock.Reading clock) {
        return cycle(l,root,p,clock,32);
    }

    static int cycle(ServerLevel l,BlockPos root,Patch.Plant p,SeasonClock.Reading clock,int budget) {
        var t=p.tree();
        if (p.species().evergreen() || t.leaves.isEmpty() || budget<=0) return 0;
        int changed=t.checkContour?roundOldOak(l,root,p,Math.min(12,budget)):0;
        boolean fall=falling(clock);
        if (fall) t.front=null;
        if (fall?t.liveLeaves()==0:t.dormant.isEmpty()) return changed;
        // Each leaf has one stable fall date. All leaves are due before the
        // final quarter of autumn. Winter only catches up late chunk loads.
        double phase=switch(clock.season()) {
            case AUTUMN -> (clock.progress()-FALL_START)/(FALL_END-FALL_START);
            case SPRING -> clock.progress()*2.8+.035;
            default -> 1;
        };
        boolean due=phase>=1;
        int n=Math.min(due?128:64,t.leaves.size());
        int limit=Math.min(budget,due?32:Math.clamp(t.leaves.size()/18,3,16));
        if (!fall && !t.natural && t.growing(p.blocks().size())) limit=Math.min(limit,MAX_FLUSH);
        for (int i=0;i<n && changed<limit && !t.leaves.isEmpty();i++) {
            var at=t.leaves.get(Math.floorMod(t.cursor++,t.leaves.size()));
            if (fall==t.dormant.contains(at) || !due && threshold(t,at)>phase || Patch.loaded(l,at)==null) continue;
            if (fall) {
                if (!Flora.owned(l,at,root)) {
                    t.forgetLeaf(at);
                    changed++;
                    continue;
                }
                var old=l.getBlockState(at);
                if (!old.is(t.variants.getOrDefault(at,p.species().foliage())) ||
                        old.hasBlockEntity() || !old.getFluidState().isEmpty() || !TerraVita.allowed(l,at,DECAY)) continue;
                if (!l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_CLIENTS)) continue;
                t.dormant.add(at);
                shed++;
                Callbacks.emit(l,at,LEAVES_SHED,p.species(),1);
                changed++;
                if (particles<10 && (TestMode.speed==1 || TestMode.hud)) {
                    l.sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST,old),
                            at.getX()+.5,at.getY()+.35,at.getZ()+.5,2,.35,.06,.35,0);
                    particles++;
                }
                ForestFloor.drop(l,at);
            } else {
                if (!adjacent(l,at,root)) continue;
                if (place(l,root,at,t.variants.getOrDefault(at,p.species().foliage()))) {
                    t.dormant.remove(at);
                    returned++;
                    Callbacks.emit(l,at,LEAVES_RESTORED,p.species(),1);
                    changed++;
                }
            }
        }
        return changed;
    }
}
