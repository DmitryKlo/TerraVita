package dev.terravita;

import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Visit crowns independently of growth, soil and seed timers. At maximum
 * speed a whole season can take only 2250 ticks, including at the view edge. */
final class SeasonalFoliage {
    private static final LinkedHashSet<Long> chunks=new LinkedHashSet<>();

    static void reset() { chunks.clear(); }
    static void load(long key) { chunks.addFirst(key); }
    static void forget(long key) { chunks.remove(key); }

    // A newly visible deciduous crown can still have a few passes left.
    // Don't use those temporary leaves as supports for winter snow.
    static boolean pending(ServerLevel level,Patch patch,BlockPos leaf) {
        Long owner=patch==null?null:patch.owners.get(leaf);
        if (owner==null) return false;
        var root=BlockPos.of(owner);
        var home=Patch.existing(Patch.loaded(level,root));
        var plant=home==null?null:home.plants.get(root);
        return plant!=null && plant.woody() && plant.species().available() && !plant.species().evergreen();
    }

    static void tick(ServerLevel level) {
        if (chunks.isEmpty()) return;
        var clock=SeasonClock.read(level);
        boolean fast=TestMode.speed>1;
        int remaining=fast?Rule.FAST_FOLIAGE.i():Rule.FOLIAGE.i();
        long deadline=System.nanoTime()+(fast?3_000_000:600_000);
        int visits=Math.min(chunks.size(),fast || clock.season()==Waters.Season.WINTER?48:6);
        // Retain coordinates only. A change to an overhanging leaf dirties
        // both its own chunk and the root chunk owning its dormant site.
        for (int i=0;i<visits && !chunks.isEmpty();i++) {
            long key=chunks.removeFirst();
            chunks.add(key);
            var chunk=level.getChunkSource().getChunkNow((int)key,(int)(key>>32));
            var patch=Patch.existing(chunk);
            if (patch==null || patch.protectedArea || patch.plants.isEmpty()) continue;
            int index=0,skip=patch.foliageCursor;
            patch.foliageCursor=0;
            for (var entry:patch.plants.entrySet()) {
                if (index++<skip) continue;
                var plant=entry.getValue();
                if (!plant.woody() || !plant.species().available() || plant.species().evergreen()) continue;
                var root=entry.getKey();
                if (!Flora.owned(level,root,root)) continue;
                var condition=patch.habitat.health.get(root);
                if (condition!=null && condition.fire>0 && !Canopy.falling(clock)) continue;
                int changes=Canopy.cycle(level,root,plant,clock,remaining);
                if (changes>0) {
                    remaining-=changes;
                    chunk.setUnsaved(true);
                }
                if (remaining<=0 || System.nanoTime()>=deadline) {
                    if (index<patch.plants.size()) patch.foliageCursor=index;
                    return;
                }
            }
        }
    }
}
