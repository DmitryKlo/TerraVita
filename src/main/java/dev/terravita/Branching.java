package dev.terravita;

import java.util.*;
import net.minecraft.core.*;
import static dev.terravita.TreeState.Tip;

/** Species-specific shoot development. Each successful step lays down one connected
 * segment. Growth direction, branching and terminal foliage are resolved at that step. */
enum Branching {
    // Leader height, rate, secondary forks, spread, crown width, mean total blocks, extra branch wood.
    OAK          (6,10,1.75,.24,1.12, 8,198,11),
    BIRCH        (5, 9,2.00,.04, .40, 5, 74, 3),
    SPRUCE       (7,12,2.25,.02, .55, 6,104, 7),
    ACACIA       (5, 8,1.52,.21, .72, 8,109, 7),
    DARK_OAK     (7,10,2.10,.32,1.15, 8,244,12),
    JUNGLE       (7,14,2.85,.16, .52, 6, 95, 6),
    CHERRY       (5, 9,1.96,.17, .72, 7,158, 9),
    MANGROVE     (5,10,1.65,.14, .65, 7,135,10),
    AZALEA       (4, 6,1.36,.08, .50, 5, 71, 5),
    AUTUMNAL_OAK (6,11,1.67,.27,1.13, 8,203,11),
    YELLOW_BIRCH (6,10,1.89,.07, .45, 5, 80, 4),
    PALE_CHERRY  (5, 9,2.04,.14, .70, 7,154, 9),
    WALNUT       (7,12,1.95,.22, .68, 7,159,11),
    CYPRESS      (9,16,1.87,.04, .38, 5,108, 6),
    WILLOW       (6,10,2.55,.22, .70, 7,172,10),
    ALDER        (6,11,2.21,.09, .50, 6,102, 6),
    CEDAR        (10,18,2.37,.06,.62, 7,182,12),
    MAPLE        (6,11,1.94,.14, .63, 7,138, 8),
    RED_MAPLE    (6,10,2.05,.19, .60, 7,147, 9);

    static final int TIP_LIMIT=24;
    final int low,high,width,meanBlocks,arms;
    final double rate,secondary,spread;
    Branching(int low,int high,double rate,double secondary,double spread,int width,int meanBlocks,int arms) {
        this.low=low; this.high=high; this.rate=rate; this.secondary=secondary;
        this.spread=spread; this.width=width; this.meanBlocks=meanBlocks; this.arms=arms;
    }

    static Branching of(Species s) { return valueOf(s.form.name()); }
    boolean oak() { return this==OAK || this==DARK_OAK || this==AUTUMNAL_OAK; }

    TreeState individual(long seed,boolean natural) {
        var tree=new TreeState(seed,natural);
        TreeSize.draw(this,seed).apply(tree);
        tree.seedling=!natural;
        return tree;
    }

    // Keep the clear bole of a vanilla tree. Conifers carry low whorls, broadleaves
    // concentrate side shoots in the upper crown even when old buds reactivate.
    int firstLimb(TreeState t) {
        return Math.max(2,switch(this) {
            case CEDAR, SPRUCE -> t.height/5;
            case CYPRESS -> t.height/4;
            case ACACIA, JUNGLE, BIRCH, YELLOW_BIRCH -> t.height-3;
            case WILLOW, CHERRY, PALE_CHERRY, AZALEA, MANGROVE -> t.height/2;
            default -> t.height-(t.giant?6:4);
        });
    }

    int limbLength(TreeState t, int length) {
        return Math.clamp((int)Math.round(length*spread)+(t.giant?1:0),1,t.crownWidth/2);
    }

    // The tree carries a stable random sequence across saves. Nearby trees of the same
    // species do not repeatedly branch at the same height or towards the same neighbour.
    static SplittableRandom draw(TreeState t) {
        return new SplittableRandom(t.genes+0x9e3779b97f4a7c15L*(++t.steps));
    }

    static void bud(TreeState t,BlockPos at,int heading,int order,int length) {
        if (length>0 && t.tips.size()<TIP_LIMIT) t.tips.add(new Tip(at,heading&3,order,length));
    }

    private static void pair(TreeState t,BlockPos at,int dir,int length) {
        bud(t,at,dir,1,length);
        bud(t,at,dir+2,1,length);
    }

    private static void wheel(TreeState t,BlockPos at,int dir,int length,double chance,SplittableRandom r) {
        for (int i=0;i<4;i++) if (r.nextDouble()<chance) bud(t,at,dir+i,1,length+r.nextInt(2));
    }

    void branch(TreeState t,Tip prior,BlockPos at,int y,double vitality,SplittableRandom r) {
        int start=t.tips.size();
        initiate(t,prior,at,y,vitality,r);
        if (prior.order()==0) for (int i=start;i<t.tips.size();i++) {
            var bud=t.tips.get(i);
            t.tips.set(i,new Tip(at,bud.heading(),bud.order(),limbLength(t,bud.remaining())));
        }
    }

    private void initiate(TreeState t,Tip prior,BlockPos at,int y,double vitality,SplittableRandom r) {
        if (y<firstLimb(t) || t.tips.size()>=TIP_LIMIT) return;
        double vig=vitality*(.81+.38*((t.genes>>>36)&255)/255.);
        int dir=(prior.heading()+1+r.nextInt(3))&3;
        double h=Math.clamp((y+1.)/t.height,0,1);
        if (prior.order()>0) {
            if (prior.order()==1 && prior.remaining()>=2 && r.nextDouble()<secondary*vig) {
                int side=prior.heading()+(r.nextBoolean()?1:-1);
                bud(t,at,side,2,limbLength(t,r.nextInt(1,4)));
                if ((this==DARK_OAK || this==RED_MAPLE) && r.nextBoolean()) bud(t,at,side+2,2,2);
            }
            return;
        }
        int turns=(int)(t.genes+y);
        switch(this) {
            case OAK -> { // open-grown arms, higher chance as the trunk rises
                if (r.nextDouble()<(.21+.70*h)*vig) bud(t,at,turns,1,r.nextInt(3,6));
                if (h>.72 && r.nextDouble()<.38*vig) bud(t,at,dir+2,1,3);
            }
            case BIRCH -> {
                if (h>.36 && r.nextDouble()<.54*vig) bud(t,at,turns,1,r.nextInt(1,4));
            }
            case SPRUCE -> { // tapering, closely spaced whorls
                if ((turns&1)==0 || r.nextDouble()<.16)
                    wheel(t,at,dir,1+(int)((1-h)*3.9),.94*vig,r);
            }
            case ACACIA -> {
                if (h>.48 && r.nextDouble()<.69*vig) {
                    int lean=(int)t.genes&3;
                    bud(t,at,lean+(r.nextBoolean()?0:2),1,r.nextInt(4,7));
                    if (h>.84) bud(t,at,lean+1,1,3);
                }
            }
            case DARK_OAK -> {
                if (h>.4 && r.nextDouble()<.79*vig) {
                    pair(t,at,dir,4);
                    if (r.nextDouble()<.42) bud(t,at,dir+1,1,3);
                }
            }
            case JUNGLE -> {
                if (h>.72 && r.nextDouble()<.72*vig) wheel(t,at,dir,3,.63,r);
                else if (h>.32 && r.nextDouble()<.13*vig) bud(t,at,dir,1,2);
            }
            case CHERRY -> {
                if (h>.39 && r.nextDouble()<.73*vig) pair(t,at,(int)t.genes+(y/2),r.nextInt(3,6));
            }
            case MANGROVE -> {
                if (r.nextDouble()<.62*vig) {
                    bud(t,at,dir,1,3+r.nextInt(2));
                    if (h<.6 && r.nextDouble()<.5) bud(t,at,dir+1,1,2);
                }
            }
            case AZALEA -> {
                if (r.nextDouble()<.84*vig) wheel(t,at,dir,1,.67,r);
            }
            case AUTUMNAL_OAK -> {
                if (h>.34 && r.nextDouble()<.66*vig) {
                    bud(t,at,turns,1,5-(int)(2*h));
                    bud(t,at,turns+1,1,r.nextInt(2,5));
                }
            }
            case YELLOW_BIRCH -> {
                if (h>.26 && r.nextDouble()<.47*vig) {
                    int side=(int)t.genes+2*(y%2);
                    bud(t,at,side,1,2+r.nextInt(2));
                    if (r.nextDouble()<.22) bud(t,at,side+1,1,2);
                }
            }
            case PALE_CHERRY -> {
                if (h>.42 && r.nextDouble()<.8*vig) {
                    bud(t,at,turns,1,4);
                    if (h>.65) bud(t,at,turns-1,1,3);
                }
            }
            case WALNUT -> {
                if (h>.4 && r.nextDouble()<.58*vig) {
                    bud(t,at,dir,1,r.nextInt(4,7));
                    if (r.nextDouble()<.57) bud(t,at,dir+2,1,r.nextInt(3,6));
                }
            }
            case CYPRESS -> {
                if (h>.29 && r.nextDouble()<.79*vig) {
                    int length=1+(int)(2*Math.sin(Math.PI*h));
                    bud(t,at,turns,1,length);
                    if (r.nextBoolean()) bud(t,at,turns+2,1,length);
                }
            }
            case WILLOW -> {
                if (h>.45 && r.nextDouble()<.84*vig) {
                    bud(t,at,dir,1,r.nextInt(4,7));
                    bud(t,at,dir+1+r.nextInt(2),1,r.nextInt(3,6));
                }
            }
            case ALDER -> {
                if (r.nextDouble()<(.35+.29*h)*vig) {
                    bud(t,at,turns,1,3);
                    if (h<.6 && r.nextDouble()<.38) bud(t,at,turns+2,1,5);
                }
            }
            case CEDAR -> { // broad tiers, long lower boughs and short inter-tier shoots
                if (Math.floorMod(turns,3)==0) wheel(t,at,dir,1+(int)(4.5*(1-h)),.93*vig,r);
                else if (r.nextDouble()<.33*vig) bud(t,at,turns,1,2);
            }
            case MAPLE -> {
                if (h>.29 && r.nextDouble()<.72*vig) pair(t,at,turns,3+r.nextInt(2));
            }
            case RED_MAPLE -> {
                if (h>.26 && r.nextDouble()<.78*vig) {
                    pair(t,at,turns,2+r.nextInt(3));
                    if (r.nextDouble()<.35) bud(t,at,turns+1,1,2);
                }
            }
        }
    }

    Direction direction(Tip tip,int y,SplittableRandom r) {
        Direction forward=Woodland.SIDES[tip.heading()];
        if (tip.order()==0) {
            if (y<2) return Direction.UP;
            double lean=switch(this) {
                case ACACIA -> .29;
                case MANGROVE, AZALEA -> .14;
                case CHERRY, PALE_CHERRY, WILLOW -> .11;
                case WALNUT, AUTUMNAL_OAK -> .04;
                default -> 0;
            };
            return r.nextDouble()<lean?forward:Direction.UP;
        }
        if (this==WILLOW && tip.remaining()<=2 && y>2 && r.nextDouble()<.64) return Direction.DOWN;
        double rise=switch(this) {
            case CEDAR, SPRUCE, ACACIA -> .04;
            case WILLOW, PALE_CHERRY, JUNGLE -> .15;
            case CHERRY, OAK, MANGROVE, AUTUMNAL_OAK, AZALEA -> .25;
            case DARK_OAK, WALNUT, MAPLE, RED_MAPLE -> .36;
            case CYPRESS, BIRCH, ALDER, YELLOW_BIRCH -> .57;
        };
        if (r.nextDouble()<(this==SPRUCE || this==CEDAR?rise:1-(1-rise)*spread)) return Direction.UP;
        return r.nextDouble()<secondary*.53?(r.nextBoolean()?forward.getClockWise():forward.getCounterClockWise()):forward;
    }
}
