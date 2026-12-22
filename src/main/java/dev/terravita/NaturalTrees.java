package dev.terravita;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import static dev.terravita.api.HabitatEditEvent.Kind.*;

/** Newly generated features hand over exact block coordinates. Old and custom forests
 * use a bounded survey on the server thread. Neither path loads additional chunks. */
public final class NaturalTrees {
    private record Hint(long[] trunk,long[] leaves,long[] decorations) {}
    private static volatile MinecraftServer server;
    private static final ConcurrentMap<Long,ConcurrentLinkedQueue<Hint>> hints=new ConcurrentHashMap<>();
    private static final AtomicInteger pending=new AtomicInteger();
    private static final Map<Long,ForestSurvey> surveys=new HashMap<>();
    static final Map<Block,EnumSet<Species>> stems=new IdentityHashMap<>();
    private static final Map<Block,Species> crowns=new IdentityHashMap<>();
    private static int remaining;
    private static long budget;

    static void reset(MinecraftServer next) {
        server=null;
        hints.clear();
        pending.set(0);
        surveys.clear();
        stems.clear();
        crowns.clear();
        if (next==null) return;
        for (var s:Species.values()) {
            if (!s.tree() || !s.available() || s==Species.ALDER || (s==Species.WILLOW && !Species.nml())) continue;
            stems.computeIfAbsent(s.stem(),k->EnumSet.noneOf(Species.class)).add(s);
            crowns.put(s.foliage(),s);
        }
        crowns.put(Blocks.FLOWERING_AZALEA_LEAVES,Species.AZALEA);
        extra("nomansland:apple_fruit_leaves",Species.OAK);
        extra("nomansland:pear_fruit_leaves",Species.AUTUMNAL_OAK);
        extra("nomansland:frosted_leaves",Species.CEDAR);
        extra("goodending:dense_birch_leaves",Species.BIRCH);
        extra("goodending:dense_dark_oak_leaves",Species.DARK_OAK);
        server=next;
    }

    private static void extra(String id,Species s) {
        if (s.available()) BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).ifPresent(b->crowns.put(b,s));
    }

    public static void capture(ServerLevel level,BlockPos origin,Set<BlockPos> logs,Set<BlockPos> leaves,Set<BlockPos> other) {
        if (level.getServer()!=server || level.dimension()!=Level.OVERWORLD || logs.isEmpty() || leaves.isEmpty() ||
                logs.size()>512 || leaves.size()>2048 || other.size()>1024) return;
        if (pending.incrementAndGet()>12288) { pending.decrementAndGet(); return; }
        Hint hint=new Hint(keys(logs),keys(leaves),keys(other));
        hints.computeIfAbsent(ChunkPos.asLong(origin),k->new ConcurrentLinkedQueue<>()).offer(hint);
    }
    private static long[] keys(Collection<BlockPos> positions) {
        return positions.stream().mapToLong(BlockPos::asLong).toArray();
    }

    static void forget(long key) {
        var queue=hints.remove(key);
        if (queue!=null) pending.addAndGet(-queue.size());
        surveys.remove(key);
    }

    static void beginTick() {
        remaining=TestMode.speed>1?24:10;
        budget=TestMode.speed>1?2_600_000L:870_000L;
    }

    static void visit(ServerLevel l,LevelChunk chunk,Patch patch,long key) {
        if (remaining<=0 || budget<=0 || patch!=null && patch.forestSurveyed) return;
        if (!Waters.margin(l,chunk.getPos().getMiddleBlockPosition(0),20)) return;
        remaining--;
        long start=System.nanoTime();
        var queue=hints.get(key);
        var hint=queue==null?null:queue.poll();
        if (hint!=null) {
            pending.decrementAndGet();
            adopt(l,hint);
        } else {
            var scan=surveys.computeIfAbsent(key,k->new ForestSurvey());
            if (scan.step(l,chunk)) {
                Patch.edit(chunk).forestSurveyed=true;
                ForestStats.surveyed++;
                forget(key);
            }
        }
        budget-=System.nanoTime()-start;
    }

    static boolean free(ServerLevel l,BlockPos q) {
        var chunk=Patch.loaded(l,q);
        if (chunk==null) return false;
        var p=Patch.existing(chunk);
        return p==null || (!p.protectedArea && !p.owners.containsKey(q) && !p.habitat.placed.contains(q) &&
                !p.habitat.wood.containsKey(q) && !p.plants.containsKey(q));
    }

    static BlockPos soil(ServerLevel l,BlockPos root,Block stem) {
        int depth=stem==Blocks.MANGROVE_LOG?12:1;
        for (int i=1;i<=depth;i++) {
            var under=root.below(i);
            if (Patch.loaded(l,under)==null) return null;
            var state=l.getBlockState(under);
            if (Soils.ground(state)!=null && !state.is(Blocks.FARMLAND)) return under;
            if (!state.is(Blocks.MANGROVE_ROOTS) && !state.isAir() && !state.is(Blocks.WATER)) return null;
        }
        return null;
    }

    static Species crown(BlockState s) {
        if (s.hasBlockEntity() || !s.getFluidState().isEmpty() ||
                s.hasProperty(LeavesBlock.PERSISTENT) && s.getValue(LeavesBlock.PERSISTENT)) return null;
        return crowns.get(s.getBlock());
    }

    private static void adopt(ServerLevel l,Hint hint) {
        List<BlockPos> wood=new ArrayList<>();
        BlockPos root=null;
        Block stem=null;
        for (long xyz:hint.trunk) {
            var q=BlockPos.of(xyz);
            if (Patch.loaded(l,q)==null) return;
            var state=l.getBlockState(q);
            if (!stems.containsKey(state.getBlock())) continue; // includes dirt placed by trunk placers
            if (stem!=null && !state.is(stem) || !free(l,q)) return;
            stem=state.getBlock();
            wood.add(q);
            if ((root==null || q.compareTo(root)<0) && soil(l,q,stem)!=null) root=q;
        }
        if (root==null) return;
        List<BlockPos> leaves=new ArrayList<>();
        for (long xyz:hint.leaves) {
            var at=BlockPos.of(xyz);
            if (free(l,at) && crown(l.getBlockState(at))!=null) leaves.add(at);
        }
        if (!attach(l,root,stem,wood,leaves,true)) return;
        var plant=Patch.existing(Patch.loaded(l,root)).plants.get(root);
        for (long xyz:hint.decorations) {
            var at=BlockPos.of(xyz);
            if (!free(l,at) || !l.getBlockState(at).is(Blocks.BEE_NEST) ||
                    !TerraVita.allowed(l,at,NEST) || !(l.getBlockEntity(at) instanceof BeehiveBlockEntity hive)) continue;
            long now=l.getGameTime();
            Habitat.edit(l,at).hives.put(at,new Habitat.Colony(now,BeeDiet.INITIAL,hive.getOccupantCount(),now+12*Flora.DAY,root));
            plant.tree().nests.add(at);
        }
    }

    static boolean attach(ServerLevel l,BlockPos root,Block stem,List<BlockPos> wood,List<BlockPos> leaves,boolean generated) {
        if (wood.isEmpty() || leaves.isEmpty() || !wood.contains(root) || !stems.containsKey(stem)) return false;
        var ground=soil(l,root,stem);
        if (ground==null || !TerraVita.allowed(l,ground,GROW)) return false;
        var h=Habitat.read(l,ground);
        if (h!=null && h.placed.contains(ground)) return false;
        for (var q:wood) {
            if (!free(l,q) || !l.getBlockState(q).is(stem) || !TerraVita.allowed(l,q,GROW)) return false;
        }
        var counts=new EnumMap<Species,Integer>(Species.class);
        for (var q:leaves) {
            if (!free(l,q)) continue;
            var kind=crown(l.getBlockState(q));
            if (kind!=null && stems.get(stem).contains(kind)) counts.merge(kind,1,Integer::sum);
        }
        if (counts.isEmpty()) return false;
        var s=Collections.max(counts.entrySet(),Map.Entry.comparingByValue()).getKey();
        if (!generated && counts.get(s)<5) return false;
        var t=Branching.of(s).individual(TreeGrowth.genes(l,root,0),true);
        if (!ground.equals(root.below())) t.substrate=ground;
        for (var q:leaves) {
            if (!free(l,q)) continue;
            var state=l.getBlockState(q);
            if (crown(state)!=s || !TerraVita.allowed(l,q,GROW)) continue;
            t.leaves.add(q);
            if (!state.is(s.foliage())) t.variants.put(q,state.getBlock());
        }
        if (t.leaves.isEmpty()) return false;
        wood.sort(BlockPos::compareTo);
        t.leaves.sort(BlockPos::compareTo);
        TreeGrowth.resume(t,root,wood);
        long now=l.getGameTime(),id=root.asLong();
        var rng=Branching.draw(t);
        long age=(long)(Flora.DAY*Math.max(1,t.lifeDays(s)*rng.nextDouble(.07,.58)*Math.min(1,wood.size()/6.)));
        var plant=new Patch.Plant(s,now-age,now,0,0,now+rng.nextLong(1,Flora.DAY),List.copyOf(wood),t);
        Patch.edit(Patch.loaded(l,root)).plants.put(root,plant);
        for (var at:wood) Patch.edit(Patch.loaded(l,at)).owners.put(at,id);
        for (var at:t.leaves) Patch.edit(Patch.loaded(l,at)).owners.put(at,id);
        if (generated) ForestStats.generated++; else ForestStats.discovered++;
        return true;
    }
}
