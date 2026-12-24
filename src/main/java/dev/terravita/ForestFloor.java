package dev.terravita;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.Heightmap;
import static dev.terravita.api.HabitatEditEvent.Kind.DECAY;

/** Each deposit is accounted for once, including litter below snow or low plants. */
final class ForestFloor {
    static long piles,composted;
    static double carbon;
    private static final int LIMIT=192;

    static void register(ServerLevel l,BlockPos at,int stage) {
        if (!TerraVita.allowed(l,at,DECAY) || !TerraVita.allowed(l,at.below(),DECAY)) return;
        Habitat h=Habitat.edit(l,at);
        var m=h.mulch.get(at);
        if (m!=null && m.visible()) return;
        h.mulch.put(at.immutable(),new Habitat.Mulch(l.getGameTime(),m==null?1:m.mass()+1,stage/3f,true,false));
    }

    static void drop(ServerLevel l,BlockPos from) {
        for (int i=0;i<4;i++) {
            int dx=i==0?0:l.random.nextIntBetweenInclusive(-2,2);
            int dz=i==0?0:l.random.nextIntBetweenInclusive(-2,2);
            var q=from.offset(dx,0,dz);
            var chunk=Patch.loaded(l,q);
            if (chunk==null) continue;
            int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,q.getX()&15,q.getZ()&15);
            BlockPos ground=new BlockPos(q.getX(),y,q.getZ());
            if (y>=from.getY() || from.getY()-y>48 || Patch.loaded(l,ground)==null) continue;
            var soil=chunk.getBlockState(ground);
            if (Soils.ground(soil)==null || soil.is(Blocks.FARMLAND)) continue;
            var at=ground.above();
            var top=chunk.getBlockState(at);
            if (!top.getFluidState().isEmpty() || top.hasBlockEntity() ||
                    !TerraVita.allowed(l,at,DECAY) || !TerraVita.allowed(l,ground,DECAY)) continue;
            var h=Habitat.edit(l,at);
            if (h.placed.contains(at) || h.placed.contains(ground)) continue;
            var m=h.mulch.get(at);
            if (m!=null) {
                if (m.mass()>=12) continue;
                // Preserve the already mineralised fraction when a fresh leaf lands.
                h.mulch.put(at,new Habitat.Mulch(m.last(),m.mass()+1,m.rot()*m.mass()/(m.mass()+1),m.visible(),m.natural()));
                return;
            }
            if (h.mulch.size()>=LIMIT) continue;
            boolean visible=top.isAir();
            if (!visible && !top.is(Blocks.SNOW) && !(top.getBlock() instanceof BushBlock) &&
                    !Flora.owned(l,at,at)) continue;
            if (visible && (BeePopulation.entrance(l,at) ||
                    !l.setBlock(at,ForestBlocks.LITTER.get().defaultBlockState(),Block.UPDATE_CLIENTS))) continue;
            h.mulch.put(at,new Habitat.Mulch(l.getGameTime(),1,0,visible,true));
            if (top.is(Blocks.SNOW)) h.covered.putIfAbsent(at,
                    new WinterCover.Plant(ForestBlocks.LITTER.get().defaultBlockState(),null,false));
            piles++;
            return;
        }
    }

    static void decay(ServerLevel l,Habitat h,long now) {
        var at=Habitat.select(h.mulch,h.mulchCursor++);
        decompose(l,h,at,now);
    }

    // The fraction already mineralised before snowfall has been credited.
    // Transfer only the remaining material and keep the ledger on a veto.
    static void thaw(ServerLevel l,Habitat h,BlockPos at) {
        var m=h.mulch.get(at);
        var soil=at.below();
        if (m==null || m.visible() || !TerraVita.allowed(l,at,DECAY) || !TerraVita.allowed(l,soil,DECAY)) return;
        float mass=m.mass()*(1-m.rot());
        if (Soils.amend(l,soil,0,mass*Rule.LITTER_FOOD.f(),mass*Rule.LITTER_MASS.f()).isEmpty()) return;
        h.mulch.remove(at);
        composted++;
        carbon+=mass*Rule.LITTER_MASS.f();
    }

    // Meltwater washing through living leaves carries a small fraction of a
    // litter unit to the soil directly below. A roof or water intercepts it.
    static void throughfall(ServerLevel l,BlockPos leaf) {
        var chunk=Patch.loaded(l,leaf);
        if (chunk==null || !chunk.getBlockState(leaf).is(BlockTags.LEAVES) ||
                !chunk.getBlockState(leaf.above()).isAir() || !TerraVita.allowed(l,leaf,DECAY)) return;
        int x=leaf.getX(),z=leaf.getZ();
        int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x&15,z&15);
        if (y>=leaf.getY() || y<l.getMinBuildHeight() || leaf.getY()-y>48) return;
        var soil=new BlockPos(x,y,z);
        var h=Habitat.read(l,soil);
        if (h!=null && h.placed.contains(soil) || Soils.ground(chunk.getBlockState(soil))==null ||
                !TerraVita.allowed(l,soil,DECAY)) return;
        if (Soils.amend(l,soil,0,Rule.LITTER_FOOD.f()*Rule.THAW.f(),Rule.LITTER_MASS.f()*Rule.THAW.f()).isPresent()) carbon+=Rule.LITTER_MASS.f()*Rule.THAW.f();
    }

    static void decompose(ServerLevel l,Habitat h,BlockPos at,long now) {
        var m=h.mulch.get(at);
        if (m==null || now-m.last()<3200 || !TerraVita.allowed(l,at,DECAY) || !Waters.margin(l,at,6)) return;
        var ground=at.below();
        var top=l.getBlockState(at);
        if (top.is(Blocks.SNOW) || h.covered.containsKey(at)) return;
        var litter=ForestBlocks.LITTER.get();
        if ((m.visible() && !top.is(litter)) || Soils.ground(l.getBlockState(ground))==null) {
            Habitat.edit(l,at).mulch.remove(at);
            return;
        }
        if (!TerraVita.allowed(l,ground,DECAY)) return;
        var site=Soils.habitat(l,ground).orElse(null);
        if (site==null) return;
        float moisture=site.soil().moisture();
        float warmth=SiteModel.clamp((site.temperature()+4)/24);
        float speed=(.025f+.105f*moisture)*(.19f+.95f*warmth);
        float newRot=Math.min(1,m.rot()+speed*(now-m.last())/Flora.DAY);
        float mass=(newRot-m.rot())*m.mass();
        if (Soils.amend(l,ground,0,mass*Rule.LITTER_FOOD.f(),mass*Rule.LITTER_MASS.f()).isEmpty()) return;
        carbon+=mass*Rule.LITTER_MASS.f();
        if (newRot>=1) {
            composted++;
            if (m.visible()) l.setBlock(at,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            Habitat.edit(l,at).mulch.remove(at);
        } else {
            int stage=(int)(newRot*3);
            if (m.visible() && top.getValue(ForestBlocks.FallenLeaves.AGE)!=stage)
                l.setBlock(at,top.setValue(ForestBlocks.FallenLeaves.AGE,stage),Block.UPDATE_CLIENTS);
            Habitat.edit(l,at).mulch.put(at,new Habitat.Mulch(now,m.mass(),newRot,m.visible(),m.natural()));
        }
    }
}
