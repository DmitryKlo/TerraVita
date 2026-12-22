package dev.terravita;

import com.mojang.serialization.Codec;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.*;
import java.util.function.Supplier;

/** All persisted state lives on the owning chunk. Positions are absolute. */
final class Patch {
    static final DeferredRegister<AttachmentType<?>> TYPES =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, "terravita");
    private static final Codec<Patch> CODEC = CompoundTag.CODEC.xmap(Patch::load, Patch::save);
    static final Supplier<AttachmentType<Patch>> TYPE = TYPES.register("ecology",
            () -> AttachmentType.builder(Patch::new).serialize(CODEC, p -> !p.empty()).build());

    record Cell(float moisture, float nutrients, float humus, long tick) {}
    // born stays in world ticks because the release journal uses it as a stable key.
    record Seeds(Species species, long origin, long born, int count, long next, boolean ashore, long accelerated) {
        Seeds(Species species,long origin,long born,int count,long next,boolean ashore) {
            this(species,origin,born,count,next,ashore,0);
        }
        long age(long now) { return now-born+accelerated; }
    }
    record Plant(Species species, long born, long last, int herbStage, long stress,
                 long nextSeed, List<BlockPos> blocks,TreeState tree) {
        Plant(Species s,long born,long last,int stage,long stress,long seed,List<BlockPos> blocks) {
            this(s,born,last,stage,stress,seed,blocks,null);
        }
        Plant shift(long dt) {
            return new Plant(species,born-dt,last-dt,herbStage,stress,nextSeed-dt,blocks,tree);
        }
        boolean woody() { return tree!=null && !tree.seedling; }
        boolean blooming() {
            if (!species.tree()) return herbStage==2;
            return woody() && blocks.size()>=4 && tree.liveLeaves()>=5;
        }
        float ageFraction() {
            int days=tree!=null?tree.lifeDays(species):species.traits().age();
            return SiteModel.clamp((last-born)/(double)(Flora.DAY*days));
        }
        float shade() {
            if (tree==null) return 0;
            return Math.min(.95f,.025f+tree.liveLeaves()*.008f);
        }
    }

    final Map<BlockPos, Cell> soil = new HashMap<>();
    final Map<BlockPos, Plant> plants = new LinkedHashMap<>();
    final Map<BlockPos, Long> owners = new HashMap<>();
    final Map<BlockPos, Seeds> seeds = new LinkedHashMap<>();
    final Habitat habitat = new Habitat();
    long nextWild;
    long nextPass;
    int cursor;
    int driftCursor;
    transient int foliageCursor;
    boolean protectedArea;
    boolean forestSurveyed;

    boolean empty() {
        return !forestSurveyed && !simulated();
    }
    boolean simulated() {
        return !habitat.empty() || protectedArea || !soil.isEmpty() || !plants.isEmpty() || !owners.isEmpty() || !seeds.isEmpty();
    }

    static LevelChunk loaded(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static Patch existing(LevelChunk chunk) {
        return chunk != null && chunk.hasData(TYPE) ? chunk.getData(TYPE) : null;
    }

    static Patch edit(LevelChunk chunk) {
        chunk.setUnsaved(true);
        return chunk.getData(TYPE);
    }

    private static CompoundTag entry(BlockPos pos) {
        CompoundTag n = new CompoundTag();
        n.putLong("at", pos.asLong());
        return n;
    }

    private CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema", 6);
        tag.putBoolean("surveyed",forestSurveyed);
        tag.put("habitat",habitat.save());
        tag.putBoolean("protect", protectedArea);
        tag.putLong("wild", nextWild);
        ListTag cells = new ListTag(), roots = new ListTag(), drift = new ListTag();
        soil.forEach((pos, c) -> {
            CompoundTag n = entry(pos);
            n.putFloat("water", c.moisture);
            n.putFloat("food", c.nutrients);
            n.putFloat("humus", c.humus);
            n.putLong("tick", c.tick);
            cells.add(n);
        });
        tag.put("soil", cells);
        plants.forEach((pos, p) -> {
            CompoundTag n = entry(pos);
            n.putString("species", p.species.name());
            n.putLong("born", p.born);
            n.putLong("last", p.last);
            if (p.tree!=null) n.put("tree",p.tree.save());
            else n.putInt("stage", p.herbStage);
            n.putLong("stress", p.stress);
            n.putLong("seed", p.nextSeed);
            n.putLongArray("blocks", p.blocks.stream().mapToLong(BlockPos::asLong).toArray());
            roots.add(n);
        });
        tag.put("plants", roots);
        long[] pairs = new long[owners.size() * 2];
        int i = 0;
        for (var owner : owners.entrySet()) {
            pairs[i++] = owner.getKey().asLong();
            pairs[i++] = owner.getValue();
        }
        tag.putLongArray("ownership", pairs);
        seeds.forEach((pos, s) -> {
            CompoundTag n = entry(pos);
            n.putString("species", s.species.name());
            n.putLong("origin", s.origin);
            n.putLong("born", s.born);
            n.putLong("next", s.next);
            n.putLong("accelerated",s.accelerated);
            n.putInt("count", s.count);
            n.putBoolean("ashore", s.ashore);
            drift.add(n);
        });
        tag.put("seeds", drift);
        return tag;
    }

    private static Patch load(CompoundTag tag) {
        Patch p = new Patch();
        p.habitat.load(tag.getCompound("habitat"));
        p.protectedArea = tag.getBoolean("protect");
        p.forestSurveyed = tag.getBoolean("surveyed");
        p.nextWild = tag.getLong("wild");
        for (Tag raw : tag.getList("soil", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) raw;
            p.soil.put(BlockPos.of(n.getLong("at")), new Cell(n.getFloat("water"),
                    n.getFloat("food"), n.getFloat("humus"), n.getLong("tick")));
        }
        for (Tag raw : tag.getList("plants", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) raw;
            var species=Species.valueOf(n.getString("species"));
            var blocks=Arrays.stream(n.getLongArray("blocks")).mapToObj(BlockPos::of).toList();
            p.plants.put(BlockPos.of(n.getLong("at")), new Plant(species,
                    n.getLong("born"), n.getLong("last"), n.getInt("stage"), n.getLong("stress"),
                    n.getLong("seed"),blocks,
                    n.contains("tree")?TreeState.load(n.getCompound("tree"),species,blocks.size()):null));
        }
        long[] pairs = tag.getLongArray("ownership");
        for (int i = 0; i + 1 < pairs.length; i += 2) p.owners.put(BlockPos.of(pairs[i]), pairs[i + 1]);
        for (Tag raw : tag.getList("seeds", Tag.TAG_COMPOUND)) {
            CompoundTag n = (CompoundTag) raw;
            p.seeds.put(BlockPos.of(n.getLong("at")), new Seeds(Species.valueOf(n.getString("species")),
                    n.getLong("origin"), n.getLong("born"), n.getInt("count"), n.getLong("next"),
                    n.getBoolean("ashore"), n.getLong("accelerated")));
        }
        return p;
    }
}
