package dev.terravita;

import java.util.*;
import dev.terravita.api.TerraVitaApi.Release;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** A bounded audit trail for explicit releases. Only chunk data can move or grow a seed. */
final class SeedJournal extends SavedData {
    boolean introduced;
    long testTicks;
    private static final Factory<SeedJournal> TYPE = new Factory<>(SeedJournal::new,SeedJournal::load);
    private final LinkedHashMap<Key,Entry> records = new LinkedHashMap<>();

    private record Key(long origin, long born, Species species) {
        Key(Patch.Seeds lot) { this(lot.origin(),lot.born(),lot.species()); }
    }

    private static final class Entry {
        int issued, grown, dead;
        final Map<BlockPos,Integer> positions = new HashMap<>();

        void change(BlockPos at,int delta) {
            if (positions.merge(at.immutable(),delta,Integer::sum)==0) positions.remove(at);
        }
    }

    static SeedJournal of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE,"terravita_releases");
    }

    void mark(BlockPos at,Patch.Seeds lot,int count) {
        Entry entry=records.computeIfAbsent(new Key(lot),k->new Entry());
        entry.issued+=count;
        entry.change(at,count);
        if (records.size()>128) records.pollFirstEntry();
        setDirty();
    }

    void transfer(Patch.Seeds lot,BlockPos from,BlockPos to,int count) {
        if (records.isEmpty()) return;
        Entry e=records.get(new Key(lot));
        if (e==null) return;
        e.change(from,-count);
        e.change(to,count);
        setDirty();
    }

    void finish(Patch.Seeds lot,BlockPos at,int grown) {
        if (records.isEmpty()) return;
        Entry e=records.get(new Key(lot));
        if (e==null) return;
        e.change(at,-lot.count());
        e.grown+=grown;
        e.dead+=lot.count()-grown;
        setDirty();
    }

    record Balance(int issued,int water,int waiting,int bank,int grown,int dead,int mismatch) {
        boolean ok() { return mismatch==0 && issued==water+waiting+bank+grown+dead; }
    }

    private Balance count(ServerLevel level,Key key,Entry e) {
        int water=0, waiting=0, bank=0, mismatch=0;
        for (var pos:e.positions.entrySet()) {
            BlockPos at=pos.getKey();
            int n=pos.getValue();
            var chunk=Patch.loaded(level,at);
            if (chunk==null) { waiting+=n; continue; }
            Patch p=Patch.existing(chunk);
            var actual=p==null?null:p.seeds.get(at);
            if (actual==null || !key.equals(new Key(actual)) || actual.count()!=n) {
                mismatch++;
                continue;
            }
            if (actual.ashore()) bank+=n;
            else if (p.protectedArea || TerraVita.paused || TerraVita.unverifiedClaims ||
                    !level.getChunkSource().isPositionTicking(chunk.getPos().toLong()) ||
                    !Waters.open(level,at) || !Waters.margin(level,at,40)) waiting+=n;
            else water+=n;
        }
        return new Balance(e.issued,water,waiting,bank,e.grown,e.dead,mismatch);
    }

    Balance balance(ServerLevel level,Patch.Seeds lot) {
        Key key=new Key(lot);
        return count(level,key,records.get(key));
    }

    List<Release> history(ServerLevel level,BlockPos origin) {
        var result=new ArrayList<Release>();
        for (var row:records.reversed().entrySet()) {
            Key k=row.getKey();
            if (k.origin!=origin.asLong()) continue;
            Balance b=count(level,k,row.getValue());
            result.add(new Release(k.species.key,k.born,b.issued,b.water,b.waiting,
                    b.bank,b.grown,b.dead,b.mismatch));
        }
        return List.copyOf(result);
    }

    String describe(ServerLevel level,BlockPos origin) {
        StringBuilder out=new StringBuilder();
        for (var row:records.reversed().entrySet()) {
            Key k=row.getKey();
            if (k.origin!=origin.asLong()) continue;
            Balance b=count(level,k,row.getValue());
            out.append("\n").append(k.species.id()).append(" t=").append(k.born)
                .append(" выпуск=").append(b.issued).append(" вода=").append(b.water)
                .append(" ожидание=").append(b.waiting).append(" берег=").append(b.bank)
                .append(" всходы=").append(b.grown).append(" потеряно=").append(b.dead)
                .append(b.ok()?" OK":" ОШИБКА");
        }
        return out.toString();
    }

    @Override
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        ListTag history=new ListTag();
        records.forEach((k,e)->{
            CompoundTag n=new CompoundTag();
            n.putLong("origin",k.origin);
            n.putLong("born",k.born);
            n.putString("species",k.species.name());
            n.putInt("issued",e.issued);
            n.putInt("grown",e.grown);
            n.putInt("dead",e.dead);
            long[] pairs=new long[e.positions.size()*2];
            int i=0;
            for (var p:e.positions.entrySet()) {
                pairs[i++]=p.getKey().asLong();
                pairs[i++]=p.getValue();
            }
            n.putLongArray("positions",pairs);
            history.add(n);
        });
        tag.putBoolean("introduced",introduced);
        tag.putLong("testTicks",testTicks);
        tag.put("history",history);
        return tag;
    }

    private static SeedJournal load(CompoundTag tag,HolderLookup.Provider registries) {
        SeedJournal journal=new SeedJournal();
        journal.introduced=tag.getBoolean("introduced");
        journal.testTicks=tag.getLong("testTicks");
        for (Tag raw:tag.getList("history",Tag.TAG_COMPOUND)) {
            CompoundTag n=(CompoundTag)raw;
            Key key=new Key(n.getLong("origin"),n.getLong("born"),Species.valueOf(n.getString("species")));
            Entry e=new Entry();
            e.issued=n.getInt("issued");
            e.grown=n.getInt("grown");
            e.dead=n.getInt("dead");
            long[] pairs=n.getLongArray("positions");
            for (int i=0;i+1<pairs.length;i+=2) e.positions.put(BlockPos.of(pairs[i]),(int)pairs[i+1]);
            journal.records.put(key,e);
        }
        return journal;
    }
}
