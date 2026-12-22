package dev.terravita;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.commands.Commands;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static dev.terravita.BiomeCheck.*;

/** Instrument actual blocks on an empty dedicated server. One test site straddles four chunks. */
@EventBusSubscriber(modid="terravita")
public final class ShapeAudit {
    private static final BlockPos ROOT=new BlockPos(15,245,15);
    private static final List<Species> species=new ArrayList<>();
    private static final List<net.minecraft.resources.ResourceKey<net.minecraft.world.level.levelgen.feature.ConfiguredFeature<?,?>>> vanilla=
            List.of(TreeFeatures.OAK,TreeFeatures.DARK_OAK,TreeFeatures.BIRCH,TreeFeatures.SPRUCE,
                    TreeFeatures.ACACIA,TreeFeatures.JUNGLE_TREE,TreeFeatures.CHERRY);
    private static PrintWriter stats,voxels,juveniles;
    private static int count,index,replays;
    private static long[] rare;
    private static final Set<String> widths=new HashSet<>();
    private static boolean wasPaused;
    private static final long START=0x41f62698a3d52983L;
    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("treebench").requires(s->s.hasPermission(4))
                .then(Commands.argument("samples",IntegerArgumentType.integer(1,600)).executes(c->{
                    var server=c.getSource().getServer();
                    if (stats!=null || !server.isDedicatedServer() || server.getPlayerCount()!=0 ||
                            !Files.exists(Path.of("treebench.enabled"))) return 0;
                    var l=server.overworld();
                    count=IntegerArgumentType.getInteger(c,"samples");
                    index=0;
                    replays=0;
                    species.clear();
                    for (var s:Species.values()) if (s.tree() && s.available()) species.add(s);
                    if (!Waters.margin(l,ROOT,13)) throw new IllegalStateException("load the test area first");
                    wasPaused=TerraVita.paused;
                    TerraVita.paused=true;
                    try {
                        widths.clear();
                        rare=SizeCheck.births();
                        for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++)
                            set(l,ROOT.offset(x,-1,z),Blocks.GRASS_BLOCK);
                        stats=new PrintWriter(Files.newBufferedWriter(Path.of("trees.csv")));
                        voxels=new PrintWriter(Files.newBufferedWriter(Path.of("shapes.tsv")));
                        juveniles=new PrintWriter(Files.newBufferedWriter(Path.of("juveniles.csv")));
                        juveniles.println("species,sample,seed,step,wood,height,leaves,added");
                        stats.println("species,sample,seed,height,dx,dz,wood,leaves,limit,wood_limit,connected,base,steps,profile_width,giant,trunk,basal_logs");
                        LogUtils.getLogger().info("TREES_BEGIN groups={} samples={}",species.size()+vanilla.size(),count);
                    } catch (Throwable e) { finish(e); return 0; }
                    return 1;
                })));
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        if (stats==null) return;
        try {
            var l=e.getServer().overworld();
            for (int j=0;j<6;j++) {
                int regular=count*(species.size()+vanilla.size());
                if (index<regular) {
                    int num=index%count,group=index/count;
                    if (group<vanilla.size()) measureVanilla(l,group,num);
                    else measure(l,species.get(group-vanilla.size()),num,new SplittableRandom(START+num).nextLong());
                } else {
                    int slot=index-regular;
                    measure(l,species.get(slot/rare.length),count+slot%rare.length,rare[slot%rare.length]);
                }
                if (++index%count==0) { stats.flush(); voxels.flush(); juveniles.flush(); }
                if (index==regular+rare.length*species.size()) { finish(null); return; }
            }
        } catch (Throwable error) { finish(error); }
    }

    static void finish(Throwable error) {
        if (stats!=null) stats.close();
        if (voxels!=null) voxels.close();
        if (juveniles!=null) juveniles.close();
        stats=voxels=juveniles=null;
        TerraVita.paused=wasPaused;
        if (error==null) LogUtils.getLogger().info("TREES_PASS trees={} replays={}",index,replays);
        else LogUtils.getLogger().error("TREES_FAIL tree="+index,error);
    }

    private static void measureVanilla(ServerLevel l,int group,int num) {
        var key=vanilla.get(group);
        var feature=l.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getOrThrow(key);
        if (!feature.place(l,l.getChunkSource().getGenerator(),RandomSource.create(START+num),ROOT))
            throw new IllegalStateException("vanilla "+key+" "+num);
        var leaves=new ArrayList<BlockPos>();
        var wood=new ArrayList<BlockPos>();
        for (var p:BlockPos.betweenClosed(ROOT.offset(-11,0,-11),ROOT.offset(11,35,11))) {
            var state=l.getBlockState(p);
            if (state.is(BlockTags.LEAVES)) leaves.add(p.immutable());
            if (state.is(BlockTags.LOGS)) wood.add(p.immutable());
            if (!state.isAir()) set(l,p,Blocks.AIR);
        }
        write("vanilla_"+key.location().getPath(),num,START+num,wood,leaves,null);
    }

    private static void measure(ServerLevel l,Species s,int num,long seed) {
        var original=simulate(l,s,num,seed,false);
        write(s.id(),num,seed,original.blocks(),original.tree().leaves,original.tree());
        var resumed=simulate(l,s,num,seed,true);
        if (!original.blocks().equals(resumed.blocks()) || !original.tree().save().equals(resumed.tree().save()))
            throw new IllegalStateException("reload diverged "+s+" "+num+" "+seed+" wood="+
                    original.blocks().equals(resumed.blocks())+" first different leaf="+
                    Arrays.mismatch(original.tree().leaves.toArray(),resumed.tree().leaves.toArray())+" same sites="+
                    new HashSet<>(original.tree().leaves).equals(new HashSet<>(resumed.tree().leaves)));
        replays++;
    }

    private static Patch.Plant simulate(ServerLevel l,Species s,int num,long seed,boolean replay) {
        var t=Branching.of(s).individual(seed,false);
        int limit=t.blockLimit;
        set(l,ROOT,ForestBlocks.SAPLINGS.get(s).get());
        var home=patch(l,ROOT);
        home.owners.put(ROOT,ROOT.asLong());
        var p=new Patch.Plant(s,0,0,0,0,Flora.DAY,List.of(ROOT),t);
        home.plants.put(ROOT,p);
        int tallest=0;
        for (int i=0;i<320;i++) {
            settleLight(l);
            var previous=new HashSet<>(t.leaves);
            var wood=TreeGrowth.extend(l,ROOT,p,1);
            if (wood.size()>p.blocks().size()+1) throw new IllegalStateException("wood growth step");
            if (wood.size()!=p.blocks().size()) {
                p=new Patch.Plant(s,0,0,0,0,Flora.DAY,wood,t);
                home.plants.put(ROOT,p);
            }
            tallest=Math.max(tallest,wood.getLast().getY()-ROOT.getY());
            int added=0;
            for (var leaf:t.leaves) if (!previous.contains(leaf)) added++;
            if (!replay) juveniles.println(s.id()+","+num+","+seed+","+i+","+wood.size()+","+
                    (tallest+1)+","+t.liveLeaves()+","+added);
            if (t.liveLeaves()==0 || added>Canopy.MAX_FLUSH || i==0 && added>5)
                throw new IllegalStateException("shoot "+s+" "+num+" step "+i+" leaves "+t.liveLeaves()+" added "+added);
            if (tallest<t.height-1 && wood.size()<t.capacity) for (var leaf:t.leaves)
                if (leaf.getY()>ROOT.getY()+tallest+1) throw new IllegalStateException("leaf ahead of leader "+s+" "+num);
            if (t.blockLimit!=limit || t.used(wood.size())>limit || t.leaves.size()>t.leafLimit() ||
                    wood.size()>t.capacity) throw new IllegalStateException("budget "+s+" "+num);
            if (!t.growing(wood.size())) break;
            if (replay && (i<10 || i%4==0)) {
                var tag=t.save();
                t=TreeState.load(tag,s,wood.size());
                if (!tag.equals(t.save())) throw new IllegalStateException("roundtrip "+s+" "+num+" "+i);
                p=new Patch.Plant(s,0,0,0,0,Flora.DAY,wood,t);
                home.plants.put(ROOT,p);
            }
        }
        if (t.growing(p.blocks().size()) || t.front!=null || t.shootCap!=null)
            throw new IllegalStateException("stalled "+s+" "+num+" "+seed);
        if (num>=count && !t.giant) throw new IllegalStateException("missing upper tail "+s);
        for (var at:t.leaves) if (!Flora.owned(l,at,ROOT) || !l.getBlockState(at).is(s.foliage()))
            throw new IllegalStateException("missing foliage "+at);
        if (Woodland.logs(l,ROOT,p)!=p.blocks().size()) throw new IllegalStateException("missing wood");
        if (!Flora.retire(l,ROOT,p)) throw new IllegalStateException("cleanup "+s);
        return p;
    }

    // Production growth is separated by many ticks. A same-tick accelerated
    // replay must compare branches under the same asynchronously updated light.
    private static void settleLight(ServerLevel l) {
        var light=l.getChunkSource().getLightEngine();
        var done=CompletableFuture.allOf(light.waitForPendingTasks(0,0),light.waitForPendingTasks(1,0),
                light.waitForPendingTasks(0,1),light.waitForPendingTasks(1,1));
        long deadline=System.nanoTime()+2_000_000_000L;
        while (!done.isDone()) {
            if (System.nanoTime()>deadline) throw new IllegalStateException("test lighting timed out");
            light.tryScheduleUpdate();
            LockSupport.parkNanos(40_000);
        }
        done.join();
    }

    private static void write(String kind,int num,long seed,List<BlockPos> wood,List<BlockPos> leaves,TreeState t) {
        var blocks=new HashSet<>(wood);
        blocks.addAll(leaves);
        if (blocks.size()!=wood.size()+leaves.size() || leaves.isEmpty()) throw new IllegalStateException("invalid tree "+kind);
        int top=0,x1=99,x2=-99,z1=99,z2=-99,base=99;
        for (var p:blocks) top=Math.max(top,p.getY()-ROOT.getY()+1);
        for (var p:leaves) {
            x1=Math.min(x1,p.getX()); x2=Math.max(x2,p.getX());
            z1=Math.min(z1,p.getZ()); z2=Math.max(z2,p.getZ());
            base=Math.min(base,p.getY()-ROOT.getY());
        }
        var open=new ArrayDeque<BlockPos>();
        open.add(ROOT); blocks.remove(ROOT);
        while (!open.isEmpty()) {
            var p=open.removeFirst();
            for (var direction:Direction.values()) {
                var q=p.relative(direction);
                if (blocks.remove(q)) open.add(q);
            }
        }
        var data=t==null?new net.minecraft.nbt.CompoundTag():t.save();
        if (t!=null) {
            if (!blocks.isEmpty()) throw new IllegalStateException("detached "+kind+" "+num);
            int dx=x2-x1+1,dz=z2-z1+1;
            if (kind.equals("dark_oak")) {
                int[] rims=new int[4];
                for (var p:leaves) {
                    boolean xEdge=p.getX()==x1 || p.getX()==x2,zEdge=p.getZ()==z1 || p.getZ()==z2;
                    if (xEdge && zEdge || !CrownGrowth.darkSite(t,ROOT,p))
                        throw new IllegalStateException("dark oak corner "+num+" "+p);
                    if (xEdge) rims[p.getX()==x1?0:1]++;
                    if (zEdge) rims[p.getZ()==z1?2:3]++;
                }
                for (int area:rims) if (area==0 || area>dx*(t.giant?6:4))
                    throw new IllegalStateException("dark oak wall "+num+" "+area);
            }
            if (Math.max(dx,dz)>t.crownWidth || kind.endsWith("oak") &&
                    (dx!=t.crownWidth || dz!=dx ||
                            wood.stream().filter(at->at.getY()==ROOT.getY()).count()!=t.trunkWidth*t.trunkWidth))
                throw new IllegalStateException("size "+kind+" "+num+" "+dx+"x"+dz+" / "+t.crownWidth);
        }
        stats.println(kind+","+num+","+seed+","+top+","+(x2-x1+1)+","+(z2-z1+1)+","+wood.size()+","+leaves.size()+","+
                data.getInt("blockLimit")+","+data.getInt("capacity")+","+blocks.isEmpty()+","+base+","+
                data.getInt("steps")+","+data.getInt("crownWidth")+","+data.getBoolean("giant")+","+data.getInt("trunkWidth")+
                ","+wood.stream().filter(at->at.getY()==ROOT.getY()).count());
        boolean first=t!=null && widths.add(kind+t.crownWidth);
        if (num<16 || first || data.getBoolean("giant")) {
            var line=new StringBuilder(kind).append('\t').append(num);
            for (var positions:List.of(wood,leaves)) {
                line.append('\t');
                for (var at:positions) line.append(at.getX()-ROOT.getX()).append(',').append(at.getY()-ROOT.getY())
                        .append(',').append(at.getZ()-ROOT.getZ()).append(' ');
            }
            voxels.println(line);
        }
    }
}
