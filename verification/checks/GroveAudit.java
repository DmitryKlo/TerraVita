package dev.terravita;

import com.mojang.logging.LogUtils;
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
import sereneseasons.season.SeasonHandler;
import sereneseasons.season.SeasonTime;
import static dev.terravita.BiomeCheck.*;

/** Screenshot fixture in a disposable test client. Excluded from the mod JAR. */
@EventBusSubscriber(modid="terravita",value=Dist.CLIENT)
public final class GroveAudit {
    private static final BlockPos ROW=new BlockPos(857,202,450);
    private static final long[] GENES={1645566838225109933L,3677445651997412734L,2786909623835334173L};
    private static final String[] NAMES={"young","oak","bare","spring","dark","autumnal","conifers","rare"};
    private static final Map<BlockPos,Patch.Plant> grove=new LinkedHashMap<>();
    private static volatile boolean armed;
    private static volatile int stage=-1,shot=-1;
    private static int frames,delay;

    @SubscribeEvent
    static void client(ClientTickEvent.Post event) {
        if (!"grove".equals(System.getProperty("terravita.localProbe"))) return;
        var mc=Minecraft.getInstance();
        if (mc.player==null || mc.level==null || mc.player.tickCount<60 || mc.getSingleplayerServer()==null ||
                !"SyncTest".equals(mc.getUser().getName()) || !mc.gameDirectory.getName().startsWith("testGrove") ||
                !Files.exists(Path.of("tree-gallery.enabled"))) return;
        mc.options.hideGui=true;
        if (!mc.player.getAbilities().flying) {
            mc.player.getAbilities().flying=true;
            mc.player.setDeltaMovement(0,0,0);
            mc.player.onUpdateAbilities();
        }
        armed=true;
        if (stage==NAMES.length) {
            LogUtils.getLogger().info("GROVE_DONE shots={}",NAMES.length);
            armed=false;
            mc.stop();
        } else if (stage>shot && mc.level.hasChunkAt(ROW) && ++frames>50) {
            String name="grove-"+NAMES[stage]+".png";
            Screenshot.grab(mc.gameDirectory,name,mc.getMainRenderTarget(),
                    message->LogUtils.getLogger().info("GROVE_SHOT {}",message.getString()));
            shot=stage;
            frames=0;
        }
    }

    @SubscribeEvent
    static void server(ServerTickEvent.Post event) {
        if (!armed || stage>shot) return;
        var s=event.getServer();
        var l=s.overworld();
        if (s.isDedicatedServer() || l.getSeed()!=875415L || l.players().size()!=1 ||
                !"SyncTest".equals(l.players().getFirst().getGameProfile().getName()) ||
                !"TerraVita - Living Forest".equals(s.getWorldData().getLevelName())) return;
        var player=l.players().getFirst();
        if (delay++==0 && stage<0) {
            TerraVita.paused=true;
            player.teleportTo(l,857.5,207.9,478.5,180f,2.6f);
            player.setDeltaMovement(0,0,0);
            player.getAbilities().flying=true;
            player.onUpdateAbilities();
            l.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false,s);
            l.setDayTime(3200);
            l.setWeatherParameters(30000,0,false,false);
            var calendar=SeasonHandler.getSeasonSavedData(l);
            calendar.seasonCycleTicks=4*SeasonTime.ZERO.getSubSeasonDuration();
            calendar.setDirty();
            SeasonHandler.sendSeasonUpdate(l);
        }
        if (delay<20 || !Waters.margin(l,ROW,40)) return;
        int id=stage+1;
        if (id==0) {
            for (int x=816;x<904;x+=16) for (int z=408;z<488;z+=40)
                s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),"fillbiome "+
                        x+" 196 "+z+" "+(x+15)+" 223 "+(z+39)+" minecraft:forest");
            for (int x=-40;x<=40;x++) for (int z=-40;z<=33;z++)
                set(l,ROW.offset(x,-1,z),Blocks.GRASS_BLOCK);
            plant(l,Species.OAK,Species.OAK,Species.OAK);
            grow(l,6);
        } else if (id==1) grow(l,320);
        else if (id==2 || id==3) {
            boolean winter=id==2;
            var clock=new SeasonClock.Reading(winter?Waters.Season.WINTER:Waters.Season.SPRING,.99f,0,2304000,
                    winter?"LATE_WINTER":"LATE_SPRING",false);
            for (var e:grove.entrySet()) {
                var p=e.getValue();
                int used=p.tree().used(p.blocks().size());
                for (int i=0;i<300;i++) Canopy.cycle(l,e.getKey(),p,clock);
                if (p.tree().used(p.blocks().size())!=used || p.tree().liveLeaves()!=(winter?0:p.tree().leaves.size()))
                    throw new IllegalStateException("seasonal budget "+p.species());
            }
        } else if (id<NAMES.length) {
            if (id==4) plant(l,Species.DARK_OAK,Species.DARK_OAK,Species.DARK_OAK);
            if (id==5) plant(l,Species.AUTUMNAL_OAK,Species.AUTUMNAL_OAK,Species.AUTUMNAL_OAK);
            if (id==6) plant(l,Species.BIRCH,Species.SPRUCE,Species.CEDAR);
            if (id==7) plant(l,Species.OAK,Species.OAK,Species.OAK);
            grow(l,320);
        }
        delay=0;
        stage=id;
    }

    private static void plant(ServerLevel l,Species... species) {
        for (var e:grove.entrySet()) if (!Flora.retire(l,e.getKey(),e.getValue()))
            throw new IllegalStateException("old tree");
        grove.clear();
        for (int i=0;i<species.length;i++) {
            var at=ROW.offset((i-1)*13,0,0);
            var s=species[i];
            var t=Branching.of(s).individual(stage==6 && i==2?-1495335992885050208L:GENES[i],false);
            set(l,at,ForestBlocks.SAPLINGS.get(s).get());
            patch(l,at).owners.put(at,at.asLong());
            var p=new Patch.Plant(s,0,0,0,0,Flora.DAY,List.of(at),t);
            patch(l,at).plants.put(at,p);
            grove.put(at,p);
        }
    }

    private static void grow(ServerLevel l,int steps) {
        for (var entry:grove.entrySet()) {
            var at=entry.getKey();
            var p=entry.getValue();
            var t=p.tree();
            for (int i=0;i<steps && t.growing(p.blocks().size());i++) {
                var logs=TreeGrowth.extend(l,at,p,1);
                p=new Patch.Plant(p.species(),0,0,0,0,Flora.DAY,logs,t);
                patch(l,at).plants.put(at,p);
            }
            entry.setValue(p);
            if (steps>6 && t.used(p.blocks().size())!=t.blockLimit) throw new IllegalStateException("growth budget");
            long base=p.blocks().stream().filter(pos->pos.getY()==at.getY()).count();
            if (steps>6 && base!=t.trunkWidth*t.trunkWidth)
                throw new IllegalStateException("trunk obstructed "+p.species()+" actual="+base);
            LogUtils.getLogger().info("GROVE {} diameter={} base={} wood={} leaves={} cap={}",
                    p.species(),t.crownWidth,t.trunkWidth,p.blocks().size(),t.liveLeaves(),t.blockLimit);
        }
    }
}
