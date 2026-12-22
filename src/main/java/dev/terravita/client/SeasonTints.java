package dev.terravita.client;

import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Refresh existing meshes from the camera outwards. No renderer teardown or chunk requests. */
@EventBusSubscriber(modid="terravita",value=Dist.CLIENT)
public final class SeasonTints {
    private static final LongArrayFIFOQueue pending=new LongArrayFIFOQueue();
    private static WeakReference<ClientLevel> world=new WeakReference<>(null);

    public static boolean refresh() {
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.getCameraEntity()==null) return false;
        mc.level.clearTintCaches();
        world=new WeakReference<>(mc.level);
        pending.clear();
        var center=mc.getCameraEntity().chunkPosition();
        int radius=mc.options.getEffectiveRenderDistance()+1;
        pending.enqueue(center.toLong());
        for (int r=1;r<=radius;r++) {
            for (int i=-r;i<r;i++) {
                pending.enqueue(ChunkPos.asLong(center.x+i,center.z-r));
                pending.enqueue(ChunkPos.asLong(center.x+r,center.z+i));
                pending.enqueue(ChunkPos.asLong(center.x-i,center.z+r));
                pending.enqueue(ChunkPos.asLong(center.x-r,center.z-i));
            }
        }
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    static void redraw(ClientTickEvent.Post event) {
        if (pending.isEmpty()) return;
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.level!=world.get()) { pending.clear(); return; }
        int sections=0;
        long end=System.nanoTime()+800_000L;
        for (int n=0;n<48 && !pending.isEmpty();n++) {
            long pos=pending.dequeueLong();
            int x=ChunkPos.getX(pos),z=ChunkPos.getZ(pos);
            var chunk=mc.level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);
            if (chunk==null) continue;
            var column=chunk.getSections();
            for (int i=0;i<column.length;i++) {
                if (column[i].hasOnlyAir() || !column[i].maybeHas(SeasonTints::tinted)) continue;
                mc.levelRenderer.setSectionDirty(x,chunk.getSectionYFromSectionIndex(i),z);
                sections++;
            }
            if (sections>=48 || System.nanoTime()>=end) break;
        }
    }

    private static boolean tinted(BlockState state) {
        var block=state.getBlock();
        return block instanceof GrassBlock || block instanceof LeavesBlock || state.is(BlockTags.LEAVES) ||
                block instanceof BushBlock || block instanceof VineBlock || block instanceof SugarCaneBlock ||
                block instanceof MangroveRootsBlock || block instanceof TallSeagrassBlock;
    }
}
