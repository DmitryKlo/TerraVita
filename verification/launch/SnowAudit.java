package trial.terravita;

import com.mojang.logging.LogUtils;
import dev.terravita.SnowCalendar;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import sereneseasons.api.season.Season;
import sereneseasons.api.season.SeasonHelper;
import sereneseasons.season.SeasonHandler;
import sereneseasons.season.SeasonTime;

/** Opt-in coastal test, only runs in a disposable local copy of the profile. */
final class SnowAudit {
    private static final TagKey<Block> HERBS=TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("terravita","snow_coverable"));
    private static final ResourceLocation LITTER=ResourceLocation.fromNamespaceAndPath("terravita","leaf_litter");
    private static final BlockPos SITE=new BlockPos(853,89,480);
    private static final Set<String> shots=new HashSet<>();
    private static volatile boolean armed,finish;
    private static boolean stopped,ready;
    private static int step,checks,bad,first=-1,snowFrames;
    private static final int START=360,PERIOD=2250;
    private static final Set<Integer> moments=Set.of(-90,-1,0,2,5,10,20,40,60,90,135,190,260,380,550,740,1450,2000,2249);

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,SnowAudit::read);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,SnowAudit::before);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST,SnowAudit::after);
    }

    private static void before(ServerTickEvent.Pre event) {
        if (!armed || finish) return;
        var s=event.getServer();
        var l=s.overworld();
        if (!Trial.NAME.equals(s.getWorldData().getLevelName()) || l.getSeed()!=Trial.SEED ||
                s.isDedicatedServer() || l.players().size()!=1 ||
                !"SyncTest".equals(l.players().getFirst().getGameProfile().getName())) {
            finish=true;
            return;
        }
        var player=l.players().getFirst();
        if (step==0 || (step<START-140 && step%20==0 && !player.blockPosition().closerThan(SITE,1.5))) {
            player.teleportTo(l,853.81,89.37,480.82,29.85f,42f);
            player.setDeltaMovement(0,0,0);
            player.getAbilities().flying=true;
            player.onUpdateAbilities();
        }
        if (step==0) {
            s.tickRateManager().setTickRate(36f);
            l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,s);
            l.setDayTime(6000);
            l.setWeatherParameters(START,0,false,false);
            ready=true;
        }
        if (step==START) l.setWeatherParameters(0,80000,false,false);
        if (step==START-140 || step==START+PERIOD+600) {
            int phase=step<START?9:3;
            int offset=step<START?141:1;
            var data=SeasonHandler.getSeasonSavedData(l);
            data.seasonCycleTicks=phase*SeasonTime.ZERO.getSubSeasonDuration()-offset*256;
            data.setDirty();
            SeasonHandler.sendSeasonUpdate(l);
            LogUtils.getLogger().info("TV_SNOW start phase={} radius={} biome={}",phase,s.getPlayerList().getViewDistance(),
                    l.getBiome(SITE).unwrapKey().orElseThrow().location());
        }
    }

    private static void after(ServerTickEvent.Post event) {
        if (!ready || finish) return;
        var l=event.getServer().overworld();
        int elapsed=step++-START;
        if (elapsed<-100) return;
        if (!l.players().getFirst().blockPosition().closerThan(SITE,3.0)) {
            LogUtils.getLogger().error("TV_SNOW incorrect camera {}",l.players().getFirst().blockPosition());
            finish=true;
            return;
        }
        if (elapsed>=0 && l.isRaining() && first<0) first=elapsed;
        int offset=elapsed>=PERIOD?elapsed-PERIOD:elapsed;
        if (moments.contains(offset)) {
            var state=SeasonHelper.getSeasonState(l);
            int radius=l.getServer().getPlayerList().getViewDistance();
            int[][] counts=new int[3][4];
            for (int i=-radius;i<=radius;i++) for (int j=-radius;j<=radius;j++) {
                int r=Math.max(Math.abs(i),Math.abs(j));
                var chunk=l.getChunkSource().getChunkNow((SITE.getX()>>4)+i,(SITE.getZ()>>4)+j);
                if (chunk==null) continue;
                for (int x=0;x<16;x++) for (int z=0;z<16;z++) {
                    int y=chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z);
                    if (y<l.getMinBuildHeight() || y+1>=l.getMaxBuildHeight()) continue;
                    var ground=chunk.getPos().getBlockAt(x,y,z);
                    var at=ground.above();
                    var top=chunk.getBlockState(at);
                    var floor=chunk.getBlockState(ground);
                    boolean snow=top.is(Blocks.SNOW) || floor.is(Blocks.SNOW);
                    var block=floor.is(Blocks.SNOW)?ground:at;
                    boolean natural=SnowCalendar.natural(l,l.getBiome(block),block);
                    boolean bare=!snow && !natural && top.isAir() && !floor.hasBlockEntity() &&
                            !floor.is(Blocks.FARMLAND) && Blocks.SNOW.defaultBlockState().canSurvive(l,at) &&
                            l.getBrightness(LightLayer.BLOCK,at)<10;
                    for (int k=r<=1?0:r<=3?1:2;k<3;k++) {
                        if (snow) counts[k][natural?2:0]++;
                        if (bare) counts[k][1]++;
                        if (!natural) counts[k][3]++;
                    }
                }
            }
            LogUtils.getLogger().info("TV_SNOW t={} phase={} day={} rain={} r1={} r3={} view={} firstRain={}",
                    offset,state.getSubSeason(),state.getDay()+1,l.isRaining(),counts[0],counts[1],counts[2],first);
            if (elapsed==-1 || elapsed==PERIOD-1 || elapsed==PERIOD+260 || elapsed==PERIOD+740)
                inspect(l,SITE,radius,state.getSubSeason().name());
        }
        if (elapsed>=PERIOD+800) finish=true;
    }

    // Independently count all layers in each loaded section, including those invisible
    // to the surface height map. Report any remaining coastal layer on ordinary terrain.
    static void inspect(ServerLevel l,BlockPos center,int radius,String phase) {
        int chunks=0,ordinary=0,mountains=0,icebergs=0,hidden=0,coast=0;
        int ice=0,shallow=0,exceptionIce=0,herbs=0,litter=0,canopy=0,white=0;
        Block leaves=net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(LITTER);
        for (int i=-radius;i<=radius;i++) for (int j=-radius;j<=radius;j++) {
            var chunk=l.getChunkSource().getChunkNow((center.getX()>>4)+i,(center.getZ()>>4)+j);
            if (chunk==null) continue;
            chunks++;
            var sections=chunk.getSections();
            for (int si=0;si<sections.length;si++) {
                var section=sections[si];
                if (!section.maybeHas(s->s.is(Blocks.SNOW) || s.is(Blocks.ICE) || s.is(HERBS) || s.is(leaves))) continue;
                int base=chunk.getSectionYFromSectionIndex(si)*16;
                for (int cell=0;cell<4096;cell++) {
                    int x=cell&15,z=(cell>>4)&15,y=cell>>8;
                    var block=section.getBlockState(x,y,z);
                    if (block.isAir()) continue;
                    if (block.is(leaves)) { litter++; continue; }
                    if (block.is(HERBS)) {
                        herbs++;
                        if (block.getBlock().getStateDefinition().getProperty("snowlogged") instanceof BooleanProperty p &&
                                block.getValue(p)) white++;
                        continue;
                    }
                    if (!block.is(Blocks.SNOW) && !block.is(Blocks.ICE)) continue;
                    var at=chunk.getPos().getBlockAt(x,y+base,z);
                    var biome=l.getBiome(at);
                    if (block.is(Blocks.ICE)) {
                        if (SnowCalendar.natural(l,biome,at)) exceptionIce++;
                        else {
                            ice++;
                            if (ice<=3 && phase.contains("SPRING"))
                                LogUtils.getLogger().info("TV_ICE {} {} bed={} above={}",phase,at,
                                        chunk.getBlockState(at.below()),chunk.getBlockState(at.above()));
                            if (!chunk.getFluidState(at.below()).is(FluidTags.WATER)) shallow++;
                        }
                        continue;
                    }
                    if (chunk.getBlockState(at.below()).is(BlockTags.LEAVES)) canopy++;
                    boolean ocean=biome.is(Biomes.FROZEN_OCEAN) || biome.is(Biomes.DEEP_FROZEN_OCEAN);
                    if (SnowCalendar.natural(l,biome,at)) {
                        if (ocean) icebergs++;
                        else mountains++;
                    } else {
                        ordinary++;
                        if (ocean) coast++;
                        if (at.getY()<chunk.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z)) hidden++;
                    }
                }
            }
        }
        LogUtils.getLogger().info("TV_SNOW volume={} chunks={} ordinary={} hidden={} coast={} mountain={} iceberg={}",
                phase,chunks,ordinary,hidden,coast,mountains,icebergs);
        LogUtils.getLogger().info("TV_SURFACE phase={} chunks={} ice={} shallow={} exceptionIce={} canopySnow={} herbs={} litter={} snowlogged={}",
                phase,chunks,ice,shallow,exceptionIce,canopy,herbs,litter,white);
    }

    private static void read(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        if (stopped || !Trial.done || mc.player==null || mc.level==null || mc.player.tickCount<65 ||
                !mc.getUser().getName().equals("SyncTest") || !mc.gameDirectory.getName().startsWith("test") ||
                mc.getSingleplayerServer()==null || !Trial.NAME.equals(mc.getSingleplayerServer().getWorldData().getLevelName())) return;
        if (finish) {
            LogUtils.getLogger().info("TV_SNOW DONE checks={} mismatch={} snowfall={} shots={} firstRain={}",
                    checks,bad,snowFrames,shots.size(),first);
            stopped=true;
            mc.stop();
            return;
        }
        armed=true;
        if (!mc.player.getAbilities().flying) {
            mc.player.getAbilities().flying=true;
            mc.player.setDeltaMovement(0,0,0);
            mc.player.onUpdateAbilities();
        }
        if (!mc.player.blockPosition().closerThan(SITE,3.0) || !mc.level.hasChunkAt(SITE)) return;
        var state=SeasonHelper.getSeasonState(mc.level);
        boolean winter=state.getSeason()==Season.WINTER;
        var biome=mc.level.getBiome(SITE);
        var kind=biome.value().getPrecipitationAt(SITE);
        if (SnowCalendar.natural(mc.level,biome,SITE) || (kind==Biome.Precipitation.SNOW)!=winter) bad++;
        checks++;
        if (kind==Biome.Precipitation.SNOW && mc.level.isRaining()) snowFrames++;
        int t=state.getSeasonCycleTicks()/256;
        String name=t>=6750-100 && t<6750?"autumn":t>=6810 && t<6960?"winter":
                t>=8760 && t<8930?"lastSnow":t>=90 && t<230 && !shots.isEmpty()?"thaw":
                t>=2300 && t<2460?"summer":"";
        if (!name.isEmpty() && shots.add(name)) {
            LogUtils.getLogger().info("TV_SNOW frame={} phase={} t={} type={} strength={}",name,state.getSubSeason(),
                    t,kind,mc.level.getRainLevel(1));
            net.minecraft.client.Screenshot.grab(mc.gameDirectory,name+".png",mc.getMainRenderTarget(),
                    msg->LogUtils.getLogger().info("TV_SNOW screenshot {}",msg.getString()));
        }
    }
}
