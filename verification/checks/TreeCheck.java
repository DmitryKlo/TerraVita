package dev.terravita;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import static dev.terravita.Check.check;
import static dev.terravita.BiomeCheck.*;

final class TreeCheck {
    private static final SeasonClock.Reading EARLY=autumn(.30f), MID=autumn(.54f), LATE=autumn(.81f);
    private static SeasonClock.Reading autumn(float progress) {
        return new SeasonClock.Reading(Waters.Season.AUTUMN,progress,1152000+(int)(progress*576000),
                2304000,"AUTUMN",false);
    }
    private static final SeasonClock.Reading COLD=new SeasonClock.Reading(Waters.Season.WINTER,.99f,0,2304000,"LATE_WINTER",false);
    private static final SeasonClock.Reading WARM=new SeasonClock.Reading(Waters.Season.SPRING,.99f,0,2304000,"LATE_SPRING",false);

    static List<BlockPos> fixture(ServerLevel l,BlockPos root,Species s) {
        var all=new ArrayList<BlockPos>();
        for (int i=0;i<6;i++) {
            set(l,root.above(i),s.stem());
            all.add(root.above(i));
        }
        for (var side:Woodland.SIDES) for (int i=4;i<=5;i++) {
            var q=root.above(i).relative(side);
            set(l,q,s.foliage());
            all.add(q);
        }
        set(l,root.above(6),s.foliage());
        all.add(root.above(6));
        return all;
    }

    static boolean legacy(ServerLevel l,BlockPos root,Species s) {
        long now=l.getGameTime();
        var all=fixture(l,root,s);
        for (var at:all) patch(l,at).owners.put(at,root.asLong());
        var old=new Patch.Plant(s,now-14*Flora.DAY,now,2,0,now+Flora.DAY,List.copyOf(all));
        patch(l,root).plants.put(root,old);
        var p=TreeGrowth.migrate(l,root,old);
        return p!=null && p.blocks().size()==6 && p.blooming() && p.tree().leaves.size()==9 &&
                !p.tree().tips.isEmpty() && p.herbStage()==0;
    }

    static void run(ServerLevel l) {
        check(TerraVita.active,"unmarked world active");
        check(ForestBlocks.contents().containsAll(ForestBlocks.ITEMS.getEntries().stream().map(h->h.get()).toList()),"creative items");
        int kinds=0;
        for (var s:Species.values()) if (s.tree() && s.installed()) {
            check(s.available() && ForestBlocks.SAPLINGS.containsKey(s),"registered "+s);
            var shapes=new HashSet<List<BlockPos>>();
            long before=TreeGrowth.branches;
            for (int n=0;n<3;n++) shapes.add(individual(l,s,n));
            check(shapes.size()>1 && TreeGrowth.branches>before,"variable branches "+s);
            kinds++;
        }
        check(kinds+1==ForestBlocks.BLOCKS.getEntries().size(),"creative all blocks");
        oldSave();
        oldDarkOak(l);
        protectedBase(l);
        naturalOak(l);
        System.out.println("TREE_CHECK species="+kinds+" creative="+ForestBlocks.BLOCKS.getEntries().size()+" forms="+(kinds*3));
        survey(l);
    }

    static List<BlockPos> individual(ServerLevel l,Species s,int n) {
        var root=new BlockPos(15,271,-22);
        set(l,root.below(),Blocks.GRASS_BLOCK);
        set(l,root,ForestBlocks.SAPLINGS.get(s).get());
        check(TreeGrowth.register(l,root,s),"register "+s);
        var patch=patch(l,root);
        var p=patch.plants.get(root);
        var t=Branching.of(s).individual(TreeGrowth.genes(l,root,n+7),false);
        int limit=t.blockLimit;
        p=new Patch.Plant(s,p.born(),p.last(),0,0,p.nextSeed(),p.blocks(),t);
        patch.plants.put(root,p);
        TreeGrowth.extend(l,root,p,1);
        check(!t.seedling && l.getBlockState(root).is(s.stem()),"first log "+s);
        var ceiling=root.above();
        set(l,ceiling,Blocks.BRICKS);
        check(TreeGrowth.extend(l,root,p,1).size()==1 && l.getBlockState(ceiling).is(Blocks.BRICKS) &&
                !t.tips.isEmpty(),"blocked leader "+s);
        if (n==2) for (int attempt=0;attempt<11;attempt++)
            check(TreeGrowth.extend(l,root,p,1).size()==1 && l.getBlockState(ceiling).is(Blocks.BRICKS) &&
                    !t.tips.isEmpty(),"repeatedly obstructed leader "+s);
        set(l,ceiling,Blocks.AIR);
        for (int i=0;i<240 && t.growing(p.blocks().size());i++) {
            if (i==3 || i==9 || i==21) {
                var copy=TreeState.load(t.save(),s,p.blocks().size());
                check(copy.front==null && copy.blockLimit==limit && copy.crownWidth==t.crownWidth &&
                        copy.trunkWidth==t.trunkWidth && copy.trunkCursor==t.trunkCursor &&
                        copy.giant==t.giant && copy.capacity==t.capacity,"reload "+s);
                t=copy;
                p=new Patch.Plant(s,p.born(),p.last(),0,0,p.nextSeed(),p.blocks(),t);
                patch.plants.put(root,p);
            }
            var wood=TreeGrowth.extend(l,root,p,1);
            int added=wood.size()-p.blocks().size();
            check(added>=0 && added<=1 && wood.containsAll(p.blocks()),"one step "+s);
            check(t.used(wood.size())<=t.blockLimit && t.leaves.size()<=t.leafLimit(),"birth budget "+s);
            if (added>0) {
                var q=wood.getLast();
                check(p.blocks().stream().anyMatch(old->old.distManhattan(q)==1),"attached "+s);
                p=new Patch.Plant(s,p.born(),p.last(),0,0,p.nextSeed(),wood,t);
                patch.plants.put(root,p);
            }
        }
        check(!t.growing(p.blocks().size()) && p.blocks().size()>=5 && p.blooming() &&
                new HashSet<>(p.blocks()).size()==p.blocks().size(),"grown "+s);
        check(t.liveLeaves()==new HashSet<>(t.leaves).size(),"unique leaves "+s);
        var copy=TreeState.load(t.save());
        check(copy.genes==t.genes && copy.steps==t.steps && copy.leaves.equals(t.leaves) &&
                copy.tips.equals(t.tips) && copy.capacity==t.capacity,"save "+s);
        if (n==0) {
            int foliage=t.liveLeaves();
            Canopy.cycle(l,root,p,EARLY);
            check(!Canopy.falling(EARLY) && Canopy.falling(MID) && t.liveLeaves()==foliage,"early autumn "+s);
            for (int i=0;i<80;i++) Canopy.cycle(l,root,p,MID);
            check(s.evergreen()?t.liveLeaves()==foliage:t.liveLeaves()>0 && t.liveLeaves()<foliage,"mid autumn "+s);
            int sameDate=t.liveLeaves();
            for (int i=0;i<8;i++) Canopy.cycle(l,root,p,MID);
            check(t.liveLeaves()==sameDate,"stable leaf dates "+s);
            for (int i=0;i<80;i++) Canopy.cycle(l,root,p,LATE);
            check(t.liveLeaves()==(s.evergreen()?foliage:0),"bare before winter "+s);
            long before=Canopy.shed;
            for (int i=0;i<20;i++) Canopy.cycle(l,root,p,COLD);
            check(Canopy.shed==before && t.liveLeaves()==(s.evergreen()?foliage:0),"quiet winter "+s);
            copy=TreeState.load(t.save(),s,p.blocks().size());
            check(copy.dormant.equals(t.dormant) && copy.used(p.blocks().size())<=limit &&
                    copy.leaves.size()==foliage && copy.blockLimit==limit,"winter save "+s);
            t=copy;
            p=new Patch.Plant(s,p.born(),p.last(),0,0,p.nextSeed(),p.blocks(),t);
            patch.plants.put(root,p);
            for (int i=0;i<160;i++) Canopy.cycle(l,root,p,WARM);
            check(t.liveLeaves()>=foliage*.85 && t.leaves.size()==foliage && t.used(p.blocks().size())<=limit,
                    "spring "+s+" "+t.liveLeaves()+"/"+foliage);
        }
        var q=p.blocks().getLast();
        set(l,q,Blocks.AIR);
        set(l,q,s.stem());
        check(!Flora.owned(l,q,root) && Flora.retire(l,root,p) && l.getBlockState(q).is(s.stem()),"replacement kept "+s);
        set(l,q,Blocks.AIR);
        return p.blocks();
    }

    static void oldDarkOak(ServerLevel l) {
        var root=new BlockPos(15,247,-9);
        var s=Species.DARK_OAK;
        var t=Branching.DARK_OAK.individual(-3000107562952262959L,false);
        t.seedling=false;
        t.crownClosed=true;
        check(t.crownWidth==6 && t.trunkWidth==2,"narrow dark oak");
        var corner=root.offset(-t.negativeExtent(0),t.height,-t.negativeExtent(1));
        var high=corner.above();
        var replaced=corner.below();
        var inside=root.above(t.height);
        var protectedLeaf=corner.east(5);
        set(l,root,s.stem());
        patch(l,root).owners.put(root,root.asLong());
        for (var q:List.of(corner,replaced,inside,protectedLeaf)) {
            set(l,q,s.foliage());
            t.leaves.add(q);
            patch(l,q).owners.put(q,root.asLong());
        }
        t.leaves.add(high);
        t.dormant.add(high);
        set(l,replaced,Blocks.BRICKS);
        var other=patch(l,protectedLeaf);
        other.protectedArea=true;
        t=TreeState.load(t.save(),s,1);
        var p=new Patch.Plant(s,0,0,0,0,Flora.DAY,List.of(root),t);
        patch(l,root).plants.put(root,p);
        check(t.checkContour && Canopy.cycle(l,root,p,WARM,1)==1,"bounded contour migration");
        Canopy.cycle(l,root,p,WARM);
        check(!t.crownClosed && !t.checkContour && t.dormant.isEmpty() && t.leaves.size()==2 &&
                l.getBlockState(corner).isAir() && l.getBlockState(high).isAir() &&
                l.getBlockState(replaced).is(Blocks.BRICKS) && l.getBlockState(protectedLeaf).is(s.foliage()) &&
                l.getBlockState(inside).is(s.foliage()) && l.getBlockState(root).is(s.stem()),"old crown outline");
        Canopy.cycle(l,root,p,COLD);
        check(t.liveLeaves()==1 && l.getBlockState(protectedLeaf).is(s.foliage()),"protected leaf through winter");
        other.protectedArea=false;
        Canopy.cycle(l,root,p,COLD);
        check(t.liveLeaves()==0 && l.getBlockState(protectedLeaf).isAir(),"late winter catchup");
        check(Flora.retire(l,root,p),"old crown cleanup");
        set(l,replaced,Blocks.AIR);
    }

    static void oldSave() {
        var t=Branching.OAK.individual(75,true);
        t.height=18;
        // Pre-2.1 trees can already exceed the new budget, including bare winter sites.
        for (int i=0;i<360;i++) t.leaves.add(new BlockPos(i%15,12+i/225,i/15%15));
        t.dormant.addAll(t.leaves);
        var legacy=t.save();
        for (String key:List.of("blockLimit","crownWidth","trunkWidth","trunkCursor","giant","crownClosed"))
            legacy.remove(key);
        var copy=TreeState.load(legacy,Species.OAK,90);
        check(copy.blockLimit==450 && copy.height==18 && copy.capacity==90 && !copy.growing(90) &&
                copy.dormant.equals(t.dormant) && copy.leaves.equals(t.leaves),"oversized pre-2.1 winter tree");
        check(copy.save().equals(TreeState.load(copy.save(),Species.OAK,90).save()),"stable size after migration");
    }

    static void protectedBase(ServerLevel l) {
        var root=new BlockPos(-1,243,16);
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) set(l,root.offset(dx,-1,dz),Blocks.GRASS_BLOCK);
        set(l,root,Blocks.OAK_LOG);
        patch(l,root).owners.put(root,root.asLong());
        set(l,root.north(),Blocks.BRICKS);
        set(l,root.west().below(),Blocks.FARMLAND);
        var placed=root.east().below();
        patch(l,placed).habitat.placed.add(placed);
        var litter=root.south();
        ForestFloor.drop(l,litter.above(6));
        var habitat=Habitat.read(l,litter);
        var layer=habitat.mulch.get(litter);
        check(layer!=null && layer.natural() && layer.visible(),"natural leaf layer");
        var handmade=litter.east();
        set(l,handmade,ForestBlocks.LITTER.get());
        ForestFloor.register(l,handmade,0);
        check(!TreeGrowth.placeWood(l,root,handmade,Species.OAK,net.minecraft.core.Direction.UP) &&
                l.getBlockState(handmade).is(ForestBlocks.LITTER.get()),"manually placed litter");
        var t=Branching.OAK.individual(1,true);
        t.trunkWidth=3;
        var step=OakTrunk.thicken(l,root,Species.OAK,t,false);
        check(root.south().equals(step) && l.getBlockState(root.north()).is(Blocks.BRICKS) &&
                l.getBlockState(root.west()).isAir() && l.getBlockState(root.east()).isAir(),
                "thick trunk respects structures, crops and placed soil");
        check(layer.buried().equals(habitat.mulch.get(litter)),"litter preserved under expanding trunk");
        ForestFloor.decompose(l,habitat,litter,l.getGameTime()+1000*Flora.DAY);
        check(!habitat.mulch.containsKey(litter) && l.getBlockState(litter).is(Blocks.OAK_LOG),
                "buried layer decomposes without removing log");
        set(l,handmade,Blocks.AIR);
        patch(l,placed).habitat.placed.remove(placed);
        for (var at:List.of(root,step,root.north())) set(l,at,Blocks.AIR);
        for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++) set(l,root.offset(dx,-1,dz),Blocks.AIR);
    }

    static void naturalOak(ServerLevel l) {
        var root=new BlockPos(15,233,15);
        var wood=new ArrayList<BlockPos>();
        var leaves=new ArrayList<BlockPos>();
        for (int x=-1;x<=2;x++) for (int z=-1;z<=2;z++) {
            var base=root.offset(x,0,z);
            set(l,base.below(),Blocks.GRASS_BLOCK);
            if ((x==0 || x==1) && (z==0 || z==1)) for (int i=0;i<6;i++) {
                set(l,base.above(i),Blocks.DARK_OAK_LOG);
                wood.add(base.above(i));
            }
            set(l,base.above(6),Blocks.DARK_OAK_LEAVES);
            leaves.add(base.above(6));
        }
        check(NaturalTrees.attach(l,root,Blocks.DARK_OAK_LOG,wood,leaves,true),"generated dark oak");
        var patch=patch(l,root);
        var p=patch.plants.get(root);
        var t=p.tree();
        int limit=t.blockLimit;
        for (int i=0;i<300 && t.growing(p.blocks().size());i++) {
            var logs=TreeGrowth.extend(l,root,p,1);
            p=new Patch.Plant(p.species(),p.born(),p.last(),0,0,p.nextSeed(),logs,t);
            patch.plants.put(root,p);
        }
        check(t.natural && !t.growing(p.blocks().size()) && t.liveLeaves()>leaves.size() &&
                p.blocks().containsAll(wood) && t.used(p.blocks().size())<=limit &&
                p.blocks().stream().filter(q->q.getY()==root.getY()).count()==4,"existing 2x2 trunk");
        check(!TreeState.load(t.save(),Species.DARK_OAK,p.blocks().size()).checkContour,"keep worldgen outline");
        check(Flora.retire(l,root,p),"natural oak cleanup");
        for (int x=-1;x<=2;x++) for (int z=-1;z<=2;z++) set(l,root.offset(x,-1,z),Blocks.AIR);
    }

    static void survey(ServerLevel l) {
        var root=new BlockPos(-17,260,-16);
        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++) set(l,root.offset(x,-1,z),Blocks.GRASS_BLOCK);
        var all=fixture(l,root,Species.OAK);
        patch(l,root).habitat.placed.add(root);
        check(!ForestSurvey.inspect(l,root),"player logs excluded");
        patch(l,root).habitat.placed.remove(root);
        patch(l,root).protectedArea=true;
        check(!ForestSurvey.inspect(l,root),"protected forest");
        patch(l,root).protectedArea=false;
        set(l,root.east(),Blocks.OAK_PLANKS);
        check(!ForestSurvey.inspect(l,root),"building excluded");
        set(l,root.east(),Blocks.AIR);
        for (var q:all.subList(6,all.size()))
            l.setBlock(q,Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT,true),2);
        check(!ForestSurvey.inspect(l,root),"artificial canopy excluded");
        fixture(l,root,Species.OAK);
        check(ForestSurvey.inspect(l,root) && !ForestSurvey.inspect(l,root),"single adoption");
        var p=patch(l,root).plants.get(root);
        check(p.tree().natural && p.species()==Species.OAK && p.blocks().size()==6 &&
                Flora.owned(l,root.above(4).east(),root),"cross chunk survey");
        Canopy.cycle(l,root,p,MID);
        check(p.tree().liveLeaves()>0 && !p.tree().dormant.isEmpty(),"gradual leaf fall");
        for (int i=0;i<10;i++) Canopy.cycle(l,root,p,LATE);
        check(p.tree().liveLeaves()==0,"surveyed tree bare before snowfall");
        var layer=root.east();
        var h=Habitat.read(l,layer);
        check(h.mulch.containsKey(layer) && l.getBlockState(layer).is(ForestBlocks.LITTER.get()),"visible litter");
        float old=Soils.read(l,layer.below()).orElseThrow().organicMatter();
        ForestFloor.decompose(l,h,layer,l.getGameTime()+1000*Flora.DAY);
        check(!h.mulch.containsKey(layer) && l.getBlockState(layer).isAir() &&
                Soils.read(l,layer.below()).orElseThrow().organicMatter()>old,"organic credit");
        var preserve=root.above(6);
        set(l,preserve,Blocks.BRICKS);
        for (int i=0;i<10;i++) Canopy.cycle(l,root,p,WARM);
        check(p.tree().liveLeaves()==8 && l.getBlockState(preserve).is(Blocks.BRICKS),"regrowth respects construction");
        check(Flora.retire(l,root,p),"survey cleanup");
    }
}
