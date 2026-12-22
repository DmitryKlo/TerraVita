package dev.terravita;

import com.mojang.logging.LogUtils;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import sereneseasons.season.*;
import static dev.terravita.BiomeCheck.*;

/** Let the real tick scheduler grow planted saplings. No direct growth calls,
 * time skips, forced budgets, modified genes or server commands in the mod. */
@EventBusSubscriber(modid="terravita",value=Dist.CLIENT)
public final class SproutAudit {
    private static final BlockPos CENTER=new BlockPos(857,202,450);
    private static final Species[] TYPES={Species.BIRCH,Species.OAK,Species.DARK_OAK,Species.JUNGLE,
            Species.CEDAR,Species.MAPLE,Species.RED_MAPLE,Species.SPRUCE};
    private static final int[] SHOTS={20,110,220,440,880,1510};
    private static final int[] wood=new int[TYPES.length],last=new int[TYPES.length];
    private static final Map<BlockPos,Set<BlockPos>> foliage=new HashMap<>();
    private static volatile boolean armed,done;
    private static volatile int elapsed=-1;
    private static int delay,photo,minGap=Integer.MAX_VALUE,addedMax,first=Integer.MAX_VALUE;
    private static long start;
    private static PrintWriter csv;

    @SubscribeEvent
    static void client(ClientTickEvent.Post e) {
        if (!"sprouts".equals(System.getProperty("terravita.localProbe"))) return;
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || mc.getSingleplayerServer()==null || mc.player.tickCount<60 ||
                !"SyncTest".equals(mc.getUser().getName()) || !mc.gameDirectory.getName().startsWith("testGrove") ||
                !Files.exists(Path.of("tree-gallery.enabled"))) return;
        if (done) { mc.stop(); return; }
        mc.options.hideGui=true;
        if (!mc.player.getAbilities().flying) {
            mc.player.getAbilities().flying=true;
            mc.player.setDeltaMovement(0,0,0);
            mc.player.onUpdateAbilities();
        }
        armed=true;
        if (photo<SHOTS.length && elapsed>=SHOTS[photo] && mc.level.hasChunkAt(CENTER)) {
            String name="sprouts-"+SHOTS[photo++]+".png";
            Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),
                    message->LogUtils.getLogger().info("SPROUT_SHOT {}",message.getString()));
        }
    }

    private static BlockPos root(int i) { return CENTER.offset((i%4)*12-18,0,-16*(i/4)); }

    @SubscribeEvent
    static void server(ServerTickEvent.Post e) {
        if (!armed || done) return;
        var s=e.getServer();
        var l=s.overworld();
        if (s.isDedicatedServer() || l.getSeed()!=875415L || l.players().size()!=1 ||
                !"SyncTest".equals(l.players().getFirst().getGameProfile().getName()) ||
                !"TerraVita - Living Forest".equals(s.getWorldData().getLevelName())) return;
        try {
            if (delay++==0) {
                var player=l.players().getFirst();
                player.teleportTo(l,857.5,211.6,479.5,180f,11.2f);
                player.setDeltaMovement(0,0,0);
                player.getAbilities().flying=true;
                player.onUpdateAbilities();
                l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,s);
                l.setDayTime(5200);
                l.setWeatherParameters(30000,0,false,false);
                s.tickRateManager().setTickRate(32f);
            }
            if (start==0) {
                if (delay>500) throw new IllegalStateException("test site not loaded");
                if (delay<55 || !Waters.margin(l,CENTER,40)) return;
                if (TestMode.speed!=256 || TerraVita.paused) throw new IllegalStateException("test mode");
                var clock=SeasonHandler.getSeasonSavedData(l);
                clock.seasonCycleTicks=3*SeasonTime.ZERO.getSubSeasonDuration();
                clock.setDirty();
                SeasonHandler.sendSeasonUpdate(l);
                for (int x=816;x<904;x+=16) for (int z=408;z<488;z+=40)
                    s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"fillbiome "+
                            x+" 196 "+z+" "+(x+15)+" 223 "+(z+39)+" minecraft:forest");
                // Keep the foreground free from self-seeded trees which would
                // otherwise obscure the eight measured plots in later frames.
                for (int x=-33;x<=33;x++) for (int z=-27;z<=37;z++)
                    set(l,CENTER.offset(x,-1,z),Blocks.OAK_PLANKS);
                for (int i=0;i<TYPES.length;i++) for (int x=-4;x<=4;x++) for (int z=-4;z<=4;z++)
                    set(l,root(i).offset(x,-1,z),Blocks.GRASS_BLOCK);
                csv=new PrintWriter(Files.newBufferedWriter(Path.of("sprouts.csv")));
                csv.println("elapsed,species,height,wood,leaves,added,step");
                for (int i=0;i<TYPES.length;i++) set(l,root(i),ForestBlocks.SAPLINGS.get(TYPES[i]).get());
                start=l.getGameTime();
                LogUtils.getLogger().info("SPROUT_BEGIN speed={} gameTick={}",TestMode.speed,start);
            }
            elapsed=(int)(l.getGameTime()-start);
            for (int i=0;i<TYPES.length;i++) inspect(l,i);
            if (elapsed%100==0) csv.flush();
            if (elapsed>=1600) {
                if (Arrays.stream(wood).min().orElseThrow()<5) throw new IllegalStateException("growth "+Arrays.toString(wood));
                LogUtils.getLogger().info("SPROUT_PASS ticks={} trees={} first={} gap={} maxNewLeaves={} finalWood={}",
                        elapsed,TYPES.length,first,minGap,addedMax,Arrays.toString(wood));
                done=true;
            }
        } catch (Throwable error) {
            LogUtils.getLogger().error("SPROUT_FAIL tick="+elapsed,error);
            done=true;
        }
        if (done && csv!=null) csv.close();
    }

    private static void inspect(ServerLevel l,int i) {
        var at=root(i);
        var s=TYPES[i];
        var p=patch(l,at).plants.get(at);
        if (p==null && elapsed<3) return;
        if (p==null || p.species()!=s || p.tree()==null) throw new IllegalStateException("lost "+s);
        var t=p.tree();
        int current=t.seedling?0:p.blocks().size();
        int height=t.seedling?0:p.blocks().stream().mapToInt(q->q.getY()-at.getY()+1).max().orElseThrow();
        int added=0;
        var old=foliage.getOrDefault(at,Set.of());
        for (var leaf:t.leaves) {
            if (!l.getBlockState(leaf).is(s.foliage())) throw new IllegalStateException("missing leaf "+s);
            if (!old.contains(leaf)) added++;
        }
        if (current>0 && (t.liveLeaves()==0 || current>wood[i]+1 || added>Canopy.MAX_FLUSH))
            throw new IllegalStateException("abrupt growth "+s+" "+current+" "+added);
        if (current!=wood[i] || added>0) {
            first=Math.min(first,elapsed);
            if (last[i]>0) minGap=Math.min(minGap,elapsed-last[i]);
            if (elapsed<TreeGrowth.ROOTING_TICKS || minGap<TreeGrowth.STEP_TICKS)
                throw new IllegalStateException("timing "+s+" "+elapsed+" "+minGap);
            last[i]=elapsed;
            foliage.put(at,new HashSet<>(t.leaves));
        }
        addedMax=Math.max(addedMax,added);
        wood[i]=current;
        csv.println(elapsed+","+s.id()+","+height+","+current+","+t.liveLeaves()+","+added+","+t.steps);
    }
}
