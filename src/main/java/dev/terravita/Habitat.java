package dev.terravita;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Optional version-two extension of a chunk patch. */
final class Habitat {
    record Site(float waterTable,float ph,float progress,long time,long disturbance) {}
    static final class Vital {
        float beetles, disease;
        long last, fire, pollinated, grazed;
        Vital() {}
        Vital(CompoundTag n) {
            beetles=n.getFloat("beetles"); disease=n.getFloat("disease");
            last=n.getLong("last"); fire=n.getLong("fire");
            pollinated=n.getLong("pollinated"); grazed=n.getLong("grazed");
        }
        void save(CompoundTag n) {
            n.putFloat("beetles",beetles); n.putFloat("disease",disease); n.putLong("last",last);
            n.putLong("fire",fire); n.putLong("pollinated",pollinated); n.putLong("grazed",grazed);
        }
    }
    record Litter(long last,float rot,boolean fungus,boolean stump) {}
    record Mulch(long last,float mass,float rot,boolean visible,boolean natural) {
        Mulch buried() { return new Mulch(last,mass,rot,false,natural); }
    }
    // Host is the tree root, or the nest itself for the standalone sanctuary founder.
    // Only older saves have no host. Resolve them once both chunks are available.
    record Colony(long last,float stores,int strength,long split,BlockPos host) {
        Colony shift(long dt) { return new Colony(last-dt,stores,strength,split-dt,host); }
    }
    record Load(Block material,long next,int distance) {}

    final Map<BlockPos,Site> sites=new HashMap<>();
    final Map<BlockPos,Vital> health=new HashMap<>();
    final Map<BlockPos,Litter> wood=new LinkedHashMap<>();
    final Map<BlockPos,Mulch> mulch=new LinkedHashMap<>();
    final Map<BlockPos,WinterCover.Plant> covered=new HashMap<>();
    final Set<BlockPos> frozen=new HashSet<>();
    final Map<BlockPos,Colony> hives=new LinkedHashMap<>();
    final Map<BlockPos,Load> sediment=new LinkedHashMap<>();
    final Set<BlockPos> placed=new HashSet<>();
    long nextBank,nextFauna,nextRot,nextHive,nextFire;
    int rotten,hiveCursor,siltCursor,mulchCursor;
    boolean empty() {
        return sites.isEmpty() && health.isEmpty() && wood.isEmpty() && mulch.isEmpty() && hives.isEmpty() &&
            covered.isEmpty() && frozen.isEmpty() && sediment.isEmpty() && placed.isEmpty() && nextBank==0;
    }
    static Habitat read(ServerLevel l,BlockPos p) {
        Patch patch=Patch.existing(Patch.loaded(l,p));
        return patch==null?null:patch.habitat;
    }
    static Habitat edit(ServerLevel l,BlockPos p) { return Patch.edit(Patch.loaded(l,p)).habitat; }
    static Vital vital(ServerLevel l,BlockPos p) {
        return edit(l,p).health.computeIfAbsent(p.immutable(),x->new Vital());
    }
    static <T> BlockPos select(Map<BlockPos,T> positions,int cursor) {
        return new ArrayList<>(positions.keySet()).get(Math.floorMod(cursor,positions.size()));
    }
    static void visit(ServerLevel l,BlockPos center,int range,BiConsumer<BlockPos,Patch.Plant> visitor) {
        for (int x=(center.getX()-range)>>4;x<=(center.getX()+range)>>4;x++)
            for (int z=(center.getZ()-range)>>4;z<=(center.getZ()+range)>>4;z++) {
                Patch p=Patch.existing(l.getChunkSource().getChunkNow(x,z));
                if (p==null) continue;
                for (var e:p.plants.entrySet()) if (e.getKey().distSqr(center)<=range*range &&
                        e.getValue().species().available() && !p.habitat.covered.containsKey(e.getKey()))
                    visitor.accept(e.getKey(),e.getValue());
            }
    }
    private static <T> ListTag write(Map<BlockPos,T> items,BiConsumer<T,CompoundTag> encoder) {
        ListTag out=new ListTag();
        items.forEach((p,v)->{
            CompoundTag n=new CompoundTag();
            n.putLong("p",p.asLong()); encoder.accept(v,n); out.add(n);
        });
        return out;
    }
    private static <T> void read(CompoundTag tag,String key,Map<BlockPos,T> items,Function<CompoundTag,T> decoder) {
        for (Tag raw:tag.getList(key,Tag.TAG_COMPOUND)) {
            CompoundTag n=(CompoundTag)raw;
            items.put(BlockPos.of(n.getLong("p")),decoder.apply(n));
        }
    }
    CompoundTag save() {
        CompoundTag t=new CompoundTag();
        t.putLong("bank",nextBank);
        t.putLongArray("placed",placed.stream().mapToLong(BlockPos::asLong).toArray());
        if (!frozen.isEmpty()) t.putLongArray("frozen",frozen.stream().mapToLong(BlockPos::asLong).toArray());
        t.put("sites",write(sites,(v,n)->{
            n.putFloat("table",v.waterTable); n.putFloat("ph",v.ph); n.putFloat("progress",v.progress);
            n.putLong("time",v.time); n.putLong("disturbance",v.disturbance);
        }));
        t.put("health",write(health,Vital::save));
        t.put("wood",write(wood,(v,n)->{
            n.putLong("t",v.last); n.putFloat("rot",v.rot); n.putBoolean("fungus",v.fungus); n.putBoolean("stump",v.stump);
        }));
        if (!covered.isEmpty()) t.put("covered",write(covered,WinterCover.Plant::save));
        t.put("mulch",write(mulch,(v,n)->{
            n.putLong("last",v.last); n.putFloat("mass",v.mass); n.putFloat("rot",v.rot); n.putBoolean("visible",v.visible);
            if (v.natural) n.putBoolean("natural",true);
        }));
        t.put("hives",write(hives,(v,n)->{
            n.putLong("t",v.last); n.putLong("split",v.split); n.putFloat("food",v.stores); n.putInt("size",v.strength);
            if (v.host!=null) n.putLong("host",v.host.asLong());
        }));
        t.put("loads",write(sediment,(v,n)->{
            n.putString("id",BuiltInRegistries.BLOCK.getKey(v.material).toString());
            n.putLong("next",v.next); n.putInt("distance",v.distance);
        }));
        return t;
    }
    void load(CompoundTag t) {
        nextBank=t.getLong("bank");
        for (long p:t.getLongArray("placed")) placed.add(BlockPos.of(p));
        for (long p:t.getLongArray("frozen")) frozen.add(BlockPos.of(p));
        read(t,"sites",sites,n->new Site(n.getFloat("table"),n.getFloat("ph"),n.getFloat("progress"),n.getLong("time"),n.getLong("disturbance")));
        read(t,"health",health,Vital::new);
        read(t,"wood",wood,n->new Litter(n.getLong("t"),n.getFloat("rot"),n.getBoolean("fungus"),n.getBoolean("stump")));
        read(t,"covered",covered,WinterCover.Plant::load);
        read(t,"mulch",mulch,n->new Mulch(n.getLong("last"),n.getFloat("mass"),n.getFloat("rot"),
                n.getBoolean("visible"),n.getBoolean("natural")));
        read(t,"hives",hives,n->new Colony(n.getLong("t"),n.getFloat("food"),n.getInt("size"),n.getLong("split"),
                n.contains("host")?BlockPos.of(n.getLong("host")):null));
        read(t,"loads",sediment,n->new Load(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(n.getString("id"))),n.getLong("next"),n.getInt("distance")));
    }
}
