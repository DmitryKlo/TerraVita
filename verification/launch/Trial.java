package trial.terravita;

import java.nio.file.*;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import com.mojang.logging.LogUtils;

@Mod(value="tvtrial",dist=Dist.CLIENT)
public final class Trial {
    static boolean done, inspected;
    static volatile boolean creating;
    static int ticks;
    static final String NAME="TerraVita - Living Forest";
    static final long SEED=875415L;
    public Trial() {
        NeoForge.EVENT_BUS.addListener(Trial::open);
        NeoForge.EVENT_BUS.addListener(Trial::audit);
        NeoForge.EVENT_BUS.addListener(Trial::forestEdge);
        NeoForge.EVENT_BUS.addListener(Trial::creative);
        if ("switch".equals(System.getProperty("terravita.localProbe")))
            NeoForge.EVENT_BUS.addListener(SwitchCheck::read);
        else if ("snow".equals(System.getProperty("terravita.localProbe")) &&
                net.neoforged.fml.ModList.get().isLoaded("sereneseasons")) SnowAudit.register();
        else if (net.neoforged.fml.ModList.get().isLoaded("sereneseasons")) ClockAudit.register();
    }
    static void forestEdge(ServerStartedEvent e) {
        if (!creating || !NAME.equals(e.getServer().getWorldData().getLevelName())) return;
        creating=false;
        var l=e.getServer().overworld();
        if (l.getSeed()!=SEED) return;
        // Only the newly created test world. The default spawn lies beyond the forest.
        l.getChunk(548>>4,586>>4);
        var at=l.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING,new BlockPos(548,0,586));
        if (!l.getBlockState(at.below()).isSolidRender(l,at.below()) || !l.getFluidState(at).isEmpty()) return;
        l.setDefaultSpawnPos(at,0);
        LogUtils.getLogger().info("TV_TRIAL forest edge {}",at.toShortString());
    }
    static void creative(ClientTickEvent.Post e) {
        if (!done || inspected) return;
        var mc=Minecraft.getInstance();
        var server=mc.getSingleplayerServer();
        if (server==null || mc.level==null || mc.player==null || mc.player.tickCount<35 ||
                !NAME.equals(server.getWorldData().getLevelName())) return;
        inspected=true;
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(),true,mc.level.registryAccess());
        var tab=BuiltInRegistries.CREATIVE_MODE_TAB.get(ResourceLocation.fromNamespaceAndPath("terravita","forest"));
        int blocks=0,hidden=0,missing=0;
        var bad=mc.getModelManager().getMissingModel();
        for (var key:BuiltInRegistries.BLOCK.keySet()) {
            if (!key.getNamespace().equals("terravita")) continue;
            var block=BuiltInRegistries.BLOCK.get(key);
            var item=block.asItem();
            blocks++;
            if (item==Items.AIR || tab==null || tab.getDisplayItems().stream().noneMatch(stack->stack.is(item))) hidden++;
            if (mc.getItemRenderer().getModel(item.getDefaultInstance(),mc.level,mc.player,0)==bad) missing++;
            for (var state:block.getStateDefinition().getPossibleStates())
                if (mc.getBlockRenderer().getBlockModel(state)==bad) missing++;
        }
        LogUtils.getLogger().info("TV_TRIAL creative={} tab={} registered={} hidden={} missing_models={}",
                mc.player.isCreative(),tab==null?0:tab.getDisplayItems().size(),blocks,hidden,missing);
    }
    static void open(ClientTickEvent.Post e) {
        if (done) return;
        Minecraft mc=Minecraft.getInstance();
        if (mc.level!=null || !(mc.screen instanceof TitleScreen title) || mc.getOverlay()!=null) return;
        if (++ticks<12) return;
        done=true;
        Path resume=Path.of("config","terravita-resume-forest.request");
        if (Files.isRegularFile(resume)) {
            Path existing=mc.getLevelSource().getBaseDir().resolve(NAME);
            if (!Files.isRegularFile(existing.resolve("level.dat")) ||
                    !Files.isRegularFile(existing.resolve("terravita-bees-only"))) return;
            try {
                Files.move(resume,resume.resolveSibling("terravita-resumed-"+System.currentTimeMillis()+".txt"));
            } catch (IOException error) {
                LogUtils.getLogger().error("TV_TRIAL cannot consume request",error);
                return;
            }
            LogUtils.getLogger().info("TV_TRIAL resuming existing world {}",NAME);
            mc.createWorldOpenFlows().openWorld(NAME,()->mc.setScreen(title));
            return;
        }
        Path request=Path.of("config","terravita-new-forest.request");
        if (!Files.isRegularFile(request)) return;
        Path folder=mc.getLevelSource().getBaseDir().resolve(NAME);
        try {
            Files.createDirectory(folder);
            Files.createFile(folder.resolve("terravita-bees-only"));
            Files.writeString(folder.resolve("terravita-test.properties"),"speed=max\nhud=true\n",StandardOpenOption.CREATE_NEW);
            Files.move(request,folder.resolve("terravita-created.txt"));
        } catch (IOException error) {
            LogUtils.getLogger().error("TV_TRIAL cannot reserve new folder",error);
            return;
        }
        LogUtils.getLogger().info("TV_TRIAL creating new world {}",NAME);
        creating=true;
        var settings=new LevelSettings(NAME,GameType.CREATIVE,false,Difficulty.NORMAL,true,
            new GameRules(),WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(NAME,settings,new WorldOptions(SEED,true,false),
                WorldPresets::createNormalWorldDimensions,title);
    }
    static void audit(ServerTickEvent.Post e) {
        var server=e.getServer();
        if (server.getPlayerCount()==0 || !NAME.equals(server.getWorldData().getLevelName())) return;
        int tick=server.getTickCount();
        if (tick>12000 || tick%(tick>1200?1200:100)!=0 && tick!=1) return;
        int bees=0,other=0;
        for (var l:server.getAllLevels()) for (var entity:l.getAllEntities()) {
            if (entity instanceof Bee) bees++;
            else if (entity instanceof Mob) other++;
        }
        LogUtils.getLogger().info("TV_TRIAL tick={} online={} bees={} otherMobs={} seed={}",
                tick,server.getPlayerCount(),bees,other,server.overworld().getSeed());
    }
}
