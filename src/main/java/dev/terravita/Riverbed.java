package dev.terravita;

import static dev.terravita.api.EcologyEvent.Kind.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.shapes.CollisionContext;
import static dev.terravita.api.HabitatEditEvent.Kind.RIVER;

/** Move a single solid unit from an exposed bank into a flowing reach and then a shoal. */
final class Riverbed {
    static long eroded,transported,deposited;
    static boolean natural(Block block) {
        return block==Blocks.SAND || block==Blocks.GRAVEL || block==Blocks.DIRT ||
                block==Blocks.GRASS_BLOCK || block==Blocks.CLAY || block==Blocks.MUD;
    }
    static boolean clear(ServerLevel level,BlockPos p) {
        if (!Waters.margin(level,p,3) || !TerraVita.allowed(level,p,RIVER)) return false;
        for (var q:BlockPos.betweenClosed(p.offset(-2,-1,-2),p.offset(2,2,2))) {
            var s=level.getBlockState(q);
            if (s.hasBlockEntity() || s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH) ||
                    s.is(net.minecraft.tags.BlockTags.PLANKS) || s.is(net.minecraft.tags.BlockTags.LOGS)
                    || s.is(Blocks.COBBLESTONE) || s.is(Blocks.STONE_BRICKS)) return false;
            Habitat h=Habitat.read(level,q);
            if (h!=null && h.placed.contains(q)) return false;
        }
        return true;
    }

    static boolean source(ServerLevel l,BlockPos p) {
        var b=l.getBlockState(p);
        return b.is(Blocks.WATER) && b.getFluidState().isSource() && l.getBlockState(p.above()).isAir();
    }

    static boolean erode(ServerLevel l,BlockPos water,Waters.Flow flow,long now) {
        if (!Rule.EROSION.on() || flow==null || flow.pace()<Rule.EROSION_PACE.d() || !Waters.margin(l,water,4) || !source(l,water)
                || !TerraVita.allowed(l,water,RIVER)) return false;
        Habitat h=Habitat.read(l,water);
        if (h!=null && (h.nextBank>now || h.sediment.size()>=4 || h.sediment.containsKey(water))) return false;
        int open=0;
        for (Direction d:Woodland.SIDES) if (source(l,water.relative(d))) open++;
        if (open<2) return false;
        for (Direction d:Woodland.SIDES) {
            BlockPos bank=water.relative(d);
            Block material=l.getBlockState(bank).getBlock();
            if (!natural(material) || !l.getBlockState(bank.above()).isAir()
                    || !l.getBlockState(bank.below()).isSolidRender(l,bank.below())) continue;
            double shear=flow.mean()+Math.max(0,d.getStepX()*flow.vector().x+d.getStepZ()*flow.vector().z)*.35;
            if (shear<(material==Blocks.CLAY?1.15:material==Blocks.GRASS_BLOCK?.91:.58)) continue;
            boolean safe=true;
            for (Direction face:Woodland.SIDES) {
                BlockPos q=bank.relative(face);
                if (!source(l,q) && !l.getBlockState(q).isSolidRender(l,q)) safe=false;
            }
            if (!safe || !clear(l,bank)) continue;
            if (!l.setBlock(bank,Blocks.WATER.defaultBlockState(),Block.UPDATE_ALL)) continue;
            Habitat data=Habitat.edit(l,water);
            data.nextBank=now+Rule.EROSION_DELAY.i()*Flora.DAY;
            data.sediment.put(water,new Habitat.Load(material==Blocks.GRASS_BLOCK?Blocks.DIRT:material,now+80,0));
            Waters.invalidate(bank);
            eroded++;
            Callbacks.emit(l,bank,ERODED,null,1);
            return true;
        }
        return false;
    }

    static boolean bar(ServerLevel l,BlockPos at,Habitat.Load load) {
        if (!source(l,at) || !natural(load.material()) ||
                !l.getBlockState(at.below()).isSolidRender(l,at.below()) || !clear(l,at)) return false;
        int wet=0;
        boolean shore=false;
        for (Direction d:Woodland.SIDES) {
            if (source(l,at.relative(d))) wet++;
            else if (natural(l.getBlockState(at.relative(d)).getBlock())) shore=true;
        }
        if (wet<3 || !shore) return false;
        // Keep an open bypass around the bar.
        boolean bypass=false;
        for (Direction d:Woodland.SIDES) if (natural(l.getBlockState(at.relative(d)).getBlock())) {
            BlockPos across=at.relative(d.getOpposite());
            bypass=source(l,across.relative(d.getClockWise())) && source(l,across.relative(d.getCounterClockWise()));
        }
        if (!bypass) return false;
        var state=load.material().defaultBlockState();
        if (!l.isUnobstructed(state,at,CollisionContext.empty()) || !l.setBlock(at,state,Block.UPDATE_ALL)) return false;
        Waters.invalidate(at);
        Habitat.edit(l,at).sediment.remove(at);
        SiteModel.change(l,at,0,0,true);
        Soils.amend(l,at,.14f,.055f,.018f);
        deposited++;
        Callbacks.emit(l,at,DEPOSITED,null,1);
        return true;
    }

    static void move(ServerLevel l,BlockPos at,Habitat.Load load,long now) {
        if (now<load.next() || !TerraVita.allowed(l,at,RIVER)) return;
        Waters.Flow flow=Waters.flow(l,at,false);
        if (flow==null) return;
        if ((flow.mean()<Rule.BAR_PACE.d() || load.distance()>=Rule.BAR_DISTANCE.i()) && load.distance()>0 && bar(l,at,load)) return;
        BlockPos target=null;
        double best=0;
        for (var d:Woodland.SIDES) {
            double dot=d.getStepX()*flow.vector().x+d.getStepZ()*flow.vector().z;
            if (dot<=best) continue;
            BlockPos to=Waters.step(l,at,d);
            if (to==null || !TerraVita.allowed(l,to,RIVER)) continue;
            Habitat h=Habitat.read(l,to);
            if (h!=null && (h.sediment.containsKey(to) || h.sediment.size()>=8)) continue;
            best=dot; target=to;
        }
        Habitat from=Habitat.edit(l,at);
        if (target==null) from.sediment.put(at,new Habitat.Load(load.material(),now+400,load.distance()));
        else {
            Habitat.edit(l,target).sediment.put(target,new Habitat.Load(load.material(),now+80,load.distance()+1));
            from.sediment.remove(at); transported++;
        }
    }

    static void survey(ServerLevel l,LevelChunk c,long now) {
        Patch p=Patch.existing(c);
        if (p!=null && p.habitat.nextBank>now) return;
        int x=c.getPos().getMinBlockX(), z=c.getPos().getMinBlockZ();
        for (int i=0;i<10;i++) {
            int dx=l.random.nextInt(16),dz=l.random.nextInt(16);
            int y=c.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,dx,dz);
            BlockPos at=new BlockPos(x+dx,y,z+dz);
            if (y<=l.getMinBuildHeight() || !source(l,at)) continue;
            if (erode(l,at,Waters.flow(l,at,false),now)) break;
        }
    }
}
