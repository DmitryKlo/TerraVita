package trial.terravita;

import com.mojang.logging.LogUtils;
import dev.terravita.SeasonSync;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicIntegerArray;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import sereneseasons.api.season.SeasonHelper;

/** Test helper only. Match client readings to actual recent server timestamps, including year wraps. */
final class ClockAudit {
    private static final AtomicIntegerArray history=new AtomicIntegerArray(128);
    private static volatile int latest;
    private static int checked,missing,exact,oneBehind,maxAge,changedAt;
    private static final Set<String> phases=new HashSet<>();
    private static final Set<Integer> palette=new HashSet<>();
    private static String phase="";
    private static String observed="";
    private static int observeAt;
    private static boolean done;

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,ClockAudit::sample);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,ClockAudit::read);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,ClockAudit::observe);
    }

    // Passive check of the actual server blocks after a phase change or login.
    private static void observe(ServerTickEvent.Post event) {
        var s=event.getServer();
        if (!Trial.done || s.getTickCount()>12000 || s.overworld().players().isEmpty() ||
                !Trial.NAME.equals(s.getWorldData().getLevelName())) return;
        var l=s.overworld();
        String current=SeasonHelper.getSeasonState(l).getSubSeason().name();
        if (!current.equals(observed)) {
            observed=current;
            observeAt=s.getTickCount()+60;
        } else if (s.getTickCount()==observeAt) {
            SnowAudit.inspect(l,l.players().getFirst().blockPosition(),4,current);
        } else if (s.getTickCount()==observeAt+220 && "long".equals(System.getProperty("terravita.localProbe")) &&
                "SyncTest".equals(l.players().getFirst().getGameProfile().getName())) {
            SnowAudit.inspect(l,l.players().getFirst().blockPosition(),s.getPlayerList().getViewDistance(),current+"+280");
        }
    }

    private static void sample(LevelTickEvent.Pre event) {
        if (!Trial.done || event.getLevel().isClientSide || event.getLevel().dimension()!=Level.OVERWORLD) return;
        var state=SeasonHelper.getSeasonState(event.getLevel());
        int i=latest+1;
        history.set(i&127,state.getSeasonCycleTicks());
        latest=i;
    }

    private static void read(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var server=mc.getSingleplayerServer();
        if (done || !Trial.done || mc.level==null || mc.player==null || mc.player.tickCount<20 ||
                mc.level.dimension()!=Level.OVERWORLD || server==null ||
                !Trial.NAME.equals(server.getWorldData().getLevelName())) return;
        if (!SeasonSync.Client.driving(Level.OVERWORLD)) return;
        var state=SeasonHelper.getSeasonState(mc.level);
        int time=state.getSeasonCycleTicks();
        int i=latest,age=0;
        while (age<Math.min(i,128) && history.get((i-age)&127)!=time) age++;
        if (age==Math.min(i,128)) missing++;
        else {
            if (age==0) exact++;
            if (age==1) oneBehind++;
            maxAge=Math.max(maxAge,age);
        }
        checked++;
        boolean changed=!phase.equals(state.getSubSeason().name());
        if (changed) {
            changedAt=checked;
            phase=state.getSubSeason().name();
            var forest=mc.level.registryAccess().registryOrThrow(Registries.BIOME).getOrThrow(Biomes.FOREST);
            int color=BiomeColors.FOLIAGE_COLOR_RESOLVER.getColor(forest,0,0);
            palette.add(color);
            phases.add(phase);
            var pos=mc.player.blockPosition();
            var biome=mc.level.getBiome(pos);
            LogUtils.getLogger().info("TV_SYNC phase={} day={} cycle={} forest={} palette={} phases={} weather={} raining={}",
                    phase,state.getDay()+1,time,Integer.toHexString(color),palette.size(),phases.size(),
                    biome.value().getPrecipitationAt(pos),mc.level.isRaining());
        }
        if (changed || checked==100 || checked%600==0)
            LogUtils.getLogger().info("TV_SYNC checks={} latest={} oneBehind={} maxAge={} unmatched={}",
                    checked,exact,oneBehind,maxAge,missing);
        // Explicit opt-in limited to the disposable Xvfb profile. Normal launches are read-only.
        if ("long".equals(System.getProperty("terravita.localProbe")) &&
                mc.getUser().getName().equals("SyncTest") && mc.gameDirectory.getName().startsWith("test")) {
            if (checked==75) server.execute(()->server.tickRateManager().setTickRate(60f));
            if (checked==changedAt+55) {
                net.minecraft.client.Screenshot.grab(mc.gameDirectory,phase+".png",mc.getMainRenderTarget(),
                        text->LogUtils.getLogger().info("TV_SYNC screenshot {}",text.getString()));
            }
            if (i>9600 && checked>350) {
                LogUtils.getLogger().info("TV_SYNC DONE checks={} unmatched={} phases={} palette={} maxAge={}",
                        checked,missing,phases.size(),palette.size(),maxAge);
                done=true;
                mc.stop();
            }
        } else if (checked>=12000) done=true;
    }
}
