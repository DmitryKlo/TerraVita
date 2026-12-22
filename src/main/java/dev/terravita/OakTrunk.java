package dev.terravita;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import static dev.terravita.api.HabitatEditEvent.Kind.GROW;

/** A cambium step adds at most one vertical log around the original leader.
 * A wide oak starts square, loses its corners, then narrows below the crown. */
final class OakTrunk {
    private static final int[][] DOUBLE={{1,0},{0,1},{1,1}};
    private static final int[][] TRIPLE={{1,0},{0,1},{-1,0},{0,-1},{1,1},{-1,1},{-1,-1},{1,-1}};

    static int extraLogs(int height,int thickness) {
        int bole=Math.max(0,height-3);
        return switch(thickness) {
            case 2 -> 3*bole;
            case 3 -> 4*(bole+Math.min(bole,height/4));
            default -> 0;
        };
    }

    static BlockPos thicken(ServerLevel l,BlockPos root,Species species,TreeState t,boolean rising) {
        int count=extraLogs(t.height,t.trunkWidth);
        if (t.trunkCursor>=count || rising && (t.steps&1)==0) return null;
        while (t.trunkCursor<count) {
            int i=t.trunkCursor;
            int y=t.trunkWidth==2?i/3:i<8*(t.height/4)?i/8:i/4-t.height/4;
            var center=root.above(y);
            if (!Flora.owned(l,center,root) || !l.getBlockState(center).is(species.stem())) {
                if (rising) return null;
                t.trunkCursor=count;
                break;
            }
            int[] offset=t.trunkWidth==2?DOUBLE[i%3]:TRIPLE[i<(t.height/4)*8?i%8:i%4];
            int dx=offset[0],dz=offset[1];
            if (t.trunkWidth==2) {
                if (t.negativeExtent(0)*2>=t.crownWidth) dx=-dx;
                if (t.negativeExtent(1)*2>=t.crownWidth) dz=-dz;
            }
            var at=center.offset(dx,0,dz);
            var under=at.below();
            if (Patch.loaded(l,at)==null) return null;
            t.trunkCursor++;
            if (y==0) {
                var base=l.getBlockState(under);
                var habitat=Habitat.read(l,under);
                if (Soils.ground(base)==null || base.is(Blocks.FARMLAND) ||
                        habitat!=null && habitat.placed.contains(under) || !TerraVita.allowed(l,under,GROW)) continue;
                if (dx!=0 && dz!=0 && !Flora.owned(l,center.offset(dx,0,0),root) &&
                        !Flora.owned(l,center.offset(0,0,dz),root)) continue;
            } else if (!Flora.owned(l,under,root) || !l.getBlockState(under).is(species.stem())) continue;
            if (Flora.owned(l,at,root) && !t.leaves.contains(at)) continue;
            if (TreeGrowth.placeWood(l,root,at,species,Direction.UP)) return at;
        }
        return null;
    }
}
