package dev.terravita;

import com.mojang.logging.LogUtils;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Read-only census on a disposable client. Sample actual leaf blocks as
 * well as dormant sites, including the last autumn and first winter tick. */
@EventBusSubscriber(modid="terravita",value=Dist.CLIENT)
public final class FoliageAudit {
    private static final BlockPos WATCH=new BlockPos(878,63,498);
    private static int last=-1;
    private static final Set<Integer> photos=new HashSet<>();
    private static final boolean CAMERA=Boolean.getBoolean("terravita.foliagePhotos");

    @SubscribeEvent
    static void picture(ClientTickEvent.Post e) {
        if (!CAMERA || !"long".equals(System.getProperty("terravita.localProbe"))) return;
        var mc=Minecraft.getInstance();
        if (mc.level==null || mc.player==null || mc.getSingleplayerServer()==null ||
                !"SyncTest".equals(mc.getUser().getName()) || !mc.gameDirectory.getName().startsWith("test")) return;
        mc.options.hideGui=true;
        var date=sereneseasons.api.season.SeasonHelper.getSeasonState(mc.level);
        int day=date.getDay()+1;
        if ((day==38 || day==62 || day==71 || day==75 || day==11) &&
                date.getSeasonCycleTicks()%24000>6000 && photos.add(day))
            Screenshot.grab(mc.gameDirectory,"day-"+day+".png",mc.getMainRenderTarget(),
                    msg->LogUtils.getLogger().info("FOLIAGE_SHOT {}",msg.getString()));
    }

    @SubscribeEvent
    static void inspect(ServerTickEvent.Post e) {
        if (!"long".equals(System.getProperty("terravita.localProbe"))) return;
        var server=e.getServer();
        var l=server.overworld();
        if (server.isDedicatedServer() || l.players().size()!=1 ||
                !"SyncTest".equals(l.players().getFirst().getGameProfile().getName())) return;
        if (CAMERA && last<0 && l.getSeed()==875415L && "TerraVita - Living Forest".equals(server.getWorldData().getLevelName())) {
            // Fixed daylight for comparable screenshots, only in an explicitly
            // opted-in disposable profile. Leave the seasons and weather alone.
            l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,server);
            l.setDayTime(4000);
        }
        var clock=SeasonClock.read(l);
        int time=clock.ticks(),winter=3*clock.period()/4;
        int stride=TestMode.speed;
        int interval=clock.period()/96;
        if (last==time/interval && !(time<winter && time+stride>=winter)) return;
        last=time/interval;
        int chunks=0,trees=0,sites=0,dormant=0,live=0,evergreen=0,wild=0,near=0,snow=0;
        int oak=-1,wood=-1,corners=0,unloaded=0,exception=0;
        var center=l.players().getFirst().chunkPosition();
        for (long key:TerraVita.loaded) {
            int cx=(int)key,cz=(int)(key>>32);
            var chunk=l.getChunkSource().getChunkNow(cx,cz);
            if (chunk==null) continue;
            chunks++;
            boolean close=Math.max(Math.abs(cx-center.x),Math.abs(cz-center.z))<=3;
            if (close) for (int index=0;index<chunk.getSections().length;index++) {
                var section=chunk.getSections()[index];
                if (section.maybeHas(s->s.is(Blocks.SNOW))) for (int i=0;i<4096;i++) {
                    int x=i&15,z=(i>>4)&15,y=i>>8;
                    if (!section.getBlockState(x,y,z).is(Blocks.SNOW)) continue;
                    var pos=chunk.getPos().getBlockAt(x,chunk.getSectionYFromSectionIndex(index)*16+y,z);
                    if (SnowCalendar.natural(l,l.getBiome(pos),pos)) exception++;
                    else snow++;
                }
            }
            var patch=Patch.existing(chunk);
            if (patch==null || patch.protectedArea) continue;
            for (var entry:patch.plants.entrySet()) {
                var root=entry.getKey();
                var p=entry.getValue();
                if (!p.woody() || !Flora.owned(l,root,root)) continue;
                var t=p.tree();
                boolean watched=root.equals(WATCH) && p.species()==Species.DARK_OAK;
                int leaves=0;
                for (var q:t.leaves) {
                    var other=Patch.loaded(l,q);
                    if (other==null) {
                        if (!p.species().evergreen() && !t.dormant.contains(q)) unloaded++;
                        continue;
                    }
                    if (!Flora.owned(l,q,root)) continue;
                    if (!other.getBlockState(q).is(t.variants.getOrDefault(q,p.species().foliage())))
                        throw new IllegalStateException("wrong leaf block "+q);
                    if (t.dormant.contains(q)) throw new IllegalStateException("live dormant leaf "+q);
                    leaves++;
                    if (watched && !CrownGrowth.darkSite(t,root,q)) corners++;
                }
                if (watched) { oak=leaves; wood=p.blocks().size(); }
                if (p.species().evergreen()) { evergreen+=leaves; continue; }
                trees++;
                sites+=t.leaves.size();
                dormant+=t.dormant.size();
                live+=leaves;
                if (t.natural) wild+=leaves;
                if (close) near+=leaves;
            }
        }
        LogUtils.getLogger().info("FOLIAGE phase={} time={} chunks={} trees={} sites={} dormant={} live={} wild={} near={} needles={} snow={} exempt={} unloaded={} oak={} wood={} excess={}",
                clock.sub(),time,chunks,trees,sites,dormant,live,wild,near,evergreen,snow,exception,unloaded,oak,wood,corners);
    }
}
