package dev.terravita;

import it.unimi.dsi.fastutil.ints.IntHeapPriorityQueue;
import java.util.BitSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** An incremental frontier. Only face-neighbours of live wood or leaves can
 * compete for light. No future block positions are reserved in the world. */
final class CrownGrowth {
    private static final Direction[] SIDES=Direction.values();
    private final IntHeapPriorityQueue queue=new IntHeapPriorityQueue();
    private final BitSet seen=new BitSet();
    private final BlockPos root;
    private final Species species;
    private final int width,west,north,base,height,roof;
    private int ceiling;
    private final long genes;
    private final boolean giant;

    static int base(Species species,TreeState t) {
        int h=t.height;
        int extra=t.giant?Math.max(2,h/6):0;
        return Math.max(1,switch(species.form) {
            case CEDAR,SPRUCE -> h/5;
            case CYPRESS -> h/4;
            case WILLOW -> h/4;
            case ACACIA,JUNGLE,BIRCH,YELLOW_BIRCH -> h-3-extra;
            case OAK,AUTUMNAL_OAK -> h-(t.crownWidth>=10?5:4)-extra;
            case DARK_OAK,PALE_CHERRY,WALNUT -> h-5-extra;
            case AZALEA -> h-3-extra;
            default -> h-4-extra;
        });
    }

    CrownGrowth(BlockPos root,Species s,TreeState t,List<BlockPos> wood) {
        this.root=root;
        species=s;
        width=t.crownWidth;
        west=t.negativeExtent(0);
        north=t.negativeExtent(1);
        height=t.height;
        base=base(s,t);
        genes=t.genes;
        giant=t.giant;
        roof=height+(giant?3:s.form==Species.Form.DARK_OAK || Branching.of(s).oak() && width>=10?2:
                s.form==Species.Form.BIRCH || s.form==Species.Form.ACACIA?0:1);
        for (var p:wood) ceiling=Math.max(ceiling,p.getY()-root.getY()+1);
        if (ceiling>=height || wood.size()>=t.capacity) ceiling=roof;
        for (var p:wood) mark(p);
        for (var p:t.leaves) mark(p);
        for (var p:wood) touch(p);
        for (var p:t.leaves) touch(p);
    }

    // Until the leader reaches the target, open only the next layer above the
    // current wood. Only juvenile oaks use leader height for ranking. Re-rank
    // them when a higher shoot opens a new layer, exactly as on a chunk reload.
    CrownGrowth shoot(TreeState t,BlockPos at,List<BlockPos> wood) {
        int next=at==null?ceiling:at.getY()-root.getY()+1;
        if (wood.size()>=t.capacity || next>=height) next=roof;
        if (next>ceiling) {
            if (Branching.of(species).oak()) return new CrownGrowth(root,species,t,wood);
            int rim=root.getY()+ceiling;
            ceiling=next;
            for (var p:t.leaves) if (p.getY()>=rim) touch(p);
        }
        if (at!=null) {
            mark(at);
            touch(at);
        }
        return this;
    }

    private int slot(int x,int y,int z) {
        return (y-base)*width*width+(x+west)*width+(z+north);
    }
    private boolean fits(int x,int y,int z) {
        return y>=base && y<=roof && x>=-west && x<width-west && z>=-north && z<width-north;
    }
    private void mark(BlockPos at) {
        int x=at.getX()-root.getX(),y=at.getY()-root.getY(),z=at.getZ()-root.getZ();
        if (fits(x,y,z)) seen.set(slot(x,y,z));
    }

    void touch(BlockPos at) {
        int dx=at.getX()-root.getX(),dy=at.getY()-root.getY(),dz=at.getZ()-root.getZ();
        for (var side:SIDES) {
            int x=dx+side.getStepX(),y=dy+side.getStepY(),z=dz+side.getStepZ();
            if (y>ceiling || !fits(x,y,z)) continue;
            int i=slot(x,y,z);
            if (seen.get(i)) continue;
            seen.set(i);
            double rank=priority(x,y,z);
            if (Double.isFinite(rank)) queue.enqueue((Math.clamp((int)(rank*4096),-32000,32000)<<16)|i);
        }
    }

    private static double noise(long genes,int x,int y,int z) {
        long v=genes+x*0x9e3779b97f4a7c15L+y*0x632be59bd9b4e019L+z*0x94d049bb133111ebL;
        v=(v^(v>>>30))*0xbf58476d1ce4e5b9L;
        v=(v^(v>>>27))*0x94d049bb133111ebL;
        return ((v^(v>>>31))>>>11)*0x1.0p-53;
    }

    // A rank alone eventually admits every corner when neighbouring trees
    // block the preferred sites. The rim must taper even with unused budget.
    // Adjacent columns share a lobe, with smaller variations at the surface.
    static boolean darkSite(TreeState t,BlockPos root,BlockPos at) {
        int x=at.getX()-root.getX()+t.negativeExtent(0);
        int z=at.getZ()-root.getZ()+t.negativeExtent(1);
        int y=at.getY()-root.getY();
        if (y<base(Species.DARK_OAK,t)) return false;
        return darkSite(t.genes,t.crownWidth,x,z,(y-t.height)/(t.giant?1.6:1.));
    }

    private static boolean darkSite(long genes,int width,int x,int z,double band) {
        double u=Math.abs(2.*x/(width-1)-1),v=Math.abs(2.*z/(width-1)-1);
        double a=Math.max(u,v),b=Math.min(u,v);
        double r=a*a+.68*b*b;
        if (a>1 || r>1.31) return false;
        // Keep a connected path to all four extremes of the target diameter.
        if (band>=-2.55 && band<=-1.95 && b<.43) return true;
        double lobe=noise(genes,x/2,7,z/2)-.5;
        // The smallest dark oaks already have a double trunk. Keep a dense
        // shoulder around those logs without opening up the four corners.
        double shoulder=width==6?.43:0;
        if (band>=1.5 && r>.54) return false;
        double top=1.98+shoulder-.97*r-1.87*r*r+1.35*lobe+.72*(noise(genes,x,11,z)-.5);
        double bottom=-5.2-shoulder+.5*r+1.28*r*r+.95*lobe+.90*(noise(genes,x,13,z)-.5);
        return band>=bottom-.5 && band<=top+.5;
    }

    /** Low scores grow first. The two scales of noise vary lobes and individual
     * corners independently, while keeping the broad layers of vanilla foliage. */
    private double priority(int x,int y,int z) {
        double u=Math.abs(2.*(x+west)/(width-1)-1);
        double v=Math.abs(2.*(z+north)/(width-1)-1);
        double a=Math.max(u,v),b=Math.min(u,v);
        double radial=a*a+.52*b*b;
        int dy=y-height;
        double n=noise(genes,x,y,z)-.5;
        double lobe=noise(genes,(x+west)/2,7,(z+north)/2)-.5;
        double band=dy/(giant?1.6:1.);
        double tuft=n*.19+lobe*.16;
        if (species.form==Species.Form.DARK_OAK && !darkSite(genes,width,x+west,z+north,band))
            return Double.POSITIVE_INFINITY;
        return switch(species.form) {
            case OAK,DARK_OAK,AUTUMNAL_OAK -> oak(band,a,b,radial,lobe,n);
            case SPRUCE -> {
                int layer=roof-y;
                double h=(y-base)/(double)(roof-base);
                // A small terminal cross above alternating broad and thin whorls.
                // Rank the corners last so that small spruces keep the vanilla gaps.
                if (layer==0) yield a==0?-1:2+radial;
                if (layer==1) yield Math.abs(x)+Math.abs(z)<=1?-.85:1.35+radial;
                if (layer==2) yield 1+radial+tuft;
                if (layer%2==0) yield (Math.abs(x)+Math.abs(z)==1?.09+.22*h:.57+radial)+tuft;
                double reach=1.29-.84*h;
                yield radial-reach*reach+tuft*.55;
            }
            case CEDAR -> {
                double h=(y-base)/(double)(roof-base);
                boolean tier=(roof-y)%3==1;
                double reach=.94-.76*h+(tier?.18:-.17);
                double score=radial-reach*reach+tuft*.55;
                // A narrow, continuous green core links the horizontal tiers.
                if (Math.abs(x)+Math.abs(z)==1 && dy<0) score=Math.min(score,-.21+tuft*.45);
                yield score;
            }
            case CYPRESS -> radial-.8*Math.sin(Math.PI*(y-base+.7)/(roof-base+1.2))+tuft;
            case BIRCH,YELLOW_BIRCH -> radial+(band>=-1?.62:0)+(band>=0?.24:0)+tuft*.74;
            case ACACIA -> radial+.80*Math.abs(band+1.05)+tuft;
            case JUNGLE -> radial+.40*Math.abs(band+1.2)+tuft;
            case WILLOW,PALE_CHERRY -> {
                double drape=species.form==Species.Form.WILLOW?1.22:.58;
                double bottom=-2-drape*(1.3+2*noise(genes,x,0,z));
                if (band< -2.2 && a>.55 && band>=bottom) yield .28+.7*noise(genes,x,0,z)+n*.07;
                yield radial*.72+.34*Math.abs(band+1.38)+tuft;
            }
            case CHERRY -> .69*radial+.16*Math.pow(band+1.45+lobe,2)+tuft;
            case MANGROVE,AZALEA -> .85*radial+.44*Math.abs(band+1.6+lobe)+tuft;
            case WALNUT,MAPLE,RED_MAPLE -> .72*radial+.115*Math.pow(band+1.65+lobe,2)+tuft;
            default -> .95*radial+.24*Math.abs(band+1.45)+tuft;
        };
    }

    private double oak(double band,double a,double b,double radial,double lobe,double noise) {
        if (ceiling<height) return radial+.18*Math.abs(band+height-ceiling)+.09*noise;
        boolean dark=species.form==Species.Form.DARK_OAK;
        double offset=species.form==Species.Form.AUTUMNAL_OAK?.95:.65;
        double broad=Math.clamp((width-8)*.25,0,1);
        double layer=band+1.4+.85*radial+lobe*offset+broad*(1.22*radial-.45);
        double cost=((dark?.58:.64)+.12*broad)*radial+layer*layer*((dark?.117:.143)-.045*broad)
                +noise*.22+lobe*(.14+.07*broad);
        // The belt stays continuous out to all four sides. Corners and the
        // contours above and below it vary with every tree.
        if (band>=-2.55 && band<=-1.95 && b<.43) cost=Math.min(cost,.34*a+noise*.045);
        return cost;
    }

    int spread(ServerLevel l,TreeState t,int quota) {
        int placed=0;
        for (int tries=0;tries<64 && !queue.isEmpty() && placed<quota && t.leaves.size()<t.leafLimit();tries++) {
            int i=queue.dequeueInt()&65535;
            var q=root.offset(i/width%width-west,base+i/(width*width),i%width-north);
            if (Patch.loaded(l,q)==null || !l.getBlockState(q).isAir() || !Canopy.adjacent(l,q,root)) continue;
            if (Canopy.flushLeaf(l,root,q,species,t)) {
                touch(q);
                placed++;
            }
        }
        return placed;
    }

    boolean exhausted() { return queue.isEmpty(); }
}
