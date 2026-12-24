package dev.terravita;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/** Per-individual growth history. Wood is stored in Plant.blocks, dormant leaf sites remain
 * here during winter, and only physically present blocks appear in Patch.owners. */
final class TreeState {
    record Tip(BlockPos at,int heading,int order,int remaining) {}
    final long genes;
    final boolean natural;
    final List<Tip> tips=new ArrayList<>();
    final List<BlockPos> leaves=new ArrayList<>();
    final Set<BlockPos> dormant=new HashSet<>();
    final Map<BlockPos,Block> variants=new HashMap<>();
    final Set<BlockPos> nests=new HashSet<>();
    BlockPos substrate, shootCap;
    // capacity is the wood reservation inside blockLimit. Winter sites stay
    // reserved so a spring thaw can never spend the same block budget twice.
    int height, capacity, blockLimit, crownWidth, trunkWidth, trunkCursor, cursor, steps, failures;
    boolean giant, crownClosed;
    transient CrownGrowth front;
    transient boolean checkContour;
    float energy;
    // World ticks, independent of the accelerated ecological timestamps.
    long nextGrowth;
    boolean seedling;

    TreeState(long genes,boolean natural) {
        this.genes=genes;
        this.natural=natural;
    }

    int liveLeaves() { return Math.max(0,leaves.size()-dormant.size()); }
    int leafLimit() { return blockLimit-capacity; }
    int used(int logs) { return logs+leaves.size(); }
    boolean growing(int logs) { return logs<capacity || !crownClosed && leaves.size()<leafLimit(); }

    // Existing worldgen and pre-2.1 trees keep their actual wood and all winter
    // sites. An oversized specimen is already mature, with no free growth slots.
    void keepExisting(int logs) {
        blockLimit=Math.max(blockLimit,used(logs));
        capacity=Math.clamp(capacity,logs,blockLimit-leaves.size());
        if (logs==capacity && used(logs)==blockLimit) crownClosed=true;
    }

    // Even diameters place the extra column on a side chosen once per axis.
    int negativeExtent(int axis) {
        return (crownWidth-1)/2+((crownWidth&1)==0?(int)(genes>>>(axis+26))&1:0);
    }

    boolean inside(int dx,int dz,int margin) {
        int x=dx+negativeExtent(0), z=dz+negativeExtent(1);
        return x>=margin && z>=margin && x<crownWidth-margin && z<crownWidth-margin;
    }
    int lifeDays(Species species) {
        return (int)(species.traits().age()*(.82+((genes>>>16)&1023)*.36/1023));
    }
    BlockPos soil(BlockPos root) { return substrate==null?root.below():substrate; }
    void forgetLeaf(BlockPos at) {
        leaves.remove(at);
        dormant.remove(at);
        variants.remove(at);
    }

    private static long[] positions(Collection<BlockPos> positions) {
        return positions.stream().mapToLong(BlockPos::asLong).toArray();
    }

    CompoundTag save() {
        CompoundTag tag=new CompoundTag();
        tag.putLong("genes",genes);
        tag.putBoolean("wild",natural);
        tag.putBoolean("seedling",seedling);
        if (substrate!=null) tag.putLong("soil",substrate.asLong());
        if (shootCap!=null) tag.putLong("shootCap",shootCap.asLong());
        tag.putInt("height",height);
        tag.putInt("capacity",capacity);
        tag.putInt("blockLimit",blockLimit);
        tag.putInt("crownWidth",crownWidth);
        tag.putInt("trunkWidth",trunkWidth);
        tag.putInt("trunkCursor",trunkCursor);
        if (giant) tag.putBoolean("giant",true);
        if (crownClosed) tag.putBoolean("crownClosed",true);
        tag.putInt("cursor",cursor);
        tag.putInt("steps",steps);
        if (failures>0) tag.putInt("failures",failures);
        tag.putFloat("energy",energy);
        if (nextGrowth!=0) tag.putLong("nextGrowth",nextGrowth);
        tag.putLongArray("leaves",positions(leaves));
        if (!dormant.isEmpty()) tag.putLongArray("dormant",positions(dormant));
        if (!nests.isEmpty()) tag.putLongArray("nests",positions(nests));
        if (!variants.isEmpty()) {
            var kinds=new ListTag();
            variants.forEach((at,block)->{
                var n=new CompoundTag();
                n.putLong("at",at.asLong());
                n.putString("id",BuiltInRegistries.BLOCK.getKey(block).toString());
                kinds.add(n);
            });
            tag.put("variants",kinds);
        }
        long[] buds=new long[tips.size()*2];
        int i=0;
        for (var tip:tips) {
            buds[i++]=tip.at.asLong();
            buds[i++]=tip.heading | ((long)tip.order<<8) | ((long)tip.remaining<<16);
        }
        tag.putLongArray("tips",buds);
        return tag;
    }

    static TreeState load(CompoundTag tag) {
        var t=new TreeState(tag.getLong("genes"),tag.getBoolean("wild"));
        t.seedling=tag.getBoolean("seedling");
        if (tag.contains("soil")) t.substrate=BlockPos.of(tag.getLong("soil"));
        if (tag.contains("shootCap")) t.shootCap=BlockPos.of(tag.getLong("shootCap"));
        t.height=tag.getInt("height");
        t.capacity=tag.getInt("capacity");
        t.blockLimit=tag.getInt("blockLimit");
        t.crownWidth=tag.getInt("crownWidth");
        t.trunkWidth=tag.getInt("trunkWidth");
        t.trunkCursor=tag.getInt("trunkCursor");
        t.giant=tag.getBoolean("giant");
        t.crownClosed=tag.getBoolean("crownClosed");
        t.cursor=tag.getInt("cursor");
        t.steps=tag.getInt("steps");
        t.failures=tag.getInt("failures");
        t.energy=tag.getFloat("energy");
        t.nextGrowth=tag.getLong("nextGrowth");
        for (long key:tag.getLongArray("leaves")) t.leaves.add(BlockPos.of(key));
        for (long key:tag.getLongArray("dormant")) t.dormant.add(BlockPos.of(key));
        for (long key:tag.getLongArray("nests")) t.nests.add(BlockPos.of(key));
        for (var entry:tag.getList("variants",Tag.TAG_COMPOUND)) {
            var n=(CompoundTag)entry;
            BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(n.getString("id")))
                    .ifPresent(block->t.variants.put(BlockPos.of(n.getLong("at")),block));
        }
        long[] buds=tag.getLongArray("tips");
        for (int i=0;i+1<buds.length;i+=2) {
            int flags=(int)buds[i+1];
            t.tips.add(new Tip(BlockPos.of(buds[i]),flags&3,(flags>>>8)&255,flags>>>16));
        }
        return t;
    }

    static TreeState load(CompoundTag tag,Species species,int logs) {
        var t=load(tag);
        if (!tag.contains("blockLimit") || t.crownWidth<3) {
            var size=TreeSize.draw(Branching.of(species),t.genes);
            int oldHeight=t.height;
            size.apply(t);
            if (!t.seedling) t.height=oldHeight;
        }
        t.keepExisting(logs);
        // Older generated crowns may have filled an entire bounding box.
        // Recheck only our own oaks, never reshape adopted worldgen foliage.
        t.checkContour=species.form==Species.Form.DARK_OAK && !t.natural && !t.seedling;
        return t;
    }
}
