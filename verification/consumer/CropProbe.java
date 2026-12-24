package example.farm;

import dev.terravita.api.*;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@Mod("soilconsumer")
public final class CropProbe {
    static boolean veto;
    public CropProbe() {
        ExtensionProbe.register();
        NeoForge.EVENT_BUS.addListener(CropProbe::register);
        NeoForge.EVENT_BUS.addListener(CropProbe::protect);
    }

    private static void protect(HabitatEditEvent event) {
        if (veto && event.kind==HabitatEditEvent.Kind.SOIL) event.setCanceled(true);
    }

    private static void check(boolean ok,String name) {
        if (!ok) throw new AssertionError(name);
    }

    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("cropcheck").requires(s->s.hasPermission(4)).executes(c->{
            var level=c.getSource().getLevel();
            BlockPos p=new BlockPos(3,272,3);
            level.setBlock(p,Blocks.FARMLAND.defaultBlockState(),2);
            SoilSample a=SoilApi.sample(level,p).orElseThrow();
            var environment=SoilApi.habitat(level,p).orElseThrow();
            check(environment.soil().equals(a) && environment.groundwaterDepth()>=0,"extended API");
            var b=SoilApi.amend(level,p,.25f,.3f,.1f).orElseThrow();
            check(b.moisture()>a.moisture() && b.nutrients()>a.nutrients(),"irrigation");
            check(SoilApi.amend(level,p,-.05f,-.1f,0).isPresent(),"crop uptake");
            var d=SoilApi.sample(level,p).orElseThrow();
            check(SoilApi.amend(level,p,-.05f,-1,0).isEmpty(),"overdraft");
            check(SoilApi.sample(level,p).orElseThrow().equals(d),"atomicity");
            veto=true;
            try { check(SoilApi.amend(level,p,0,.2f,0).isEmpty(),"veto"); }
            finally { veto=false; }
            check(SoilApi.sample(level,p).orElseThrow().equals(d),"unchanged");
            check(SoilApi.sample(level,p.above()).isEmpty(),"air");
            int loaded=level.getChunkSource().getLoadedChunksCount();
            check(SoilApi.sample(level,p.offset(400000,0,0)).isEmpty(),"missing chunk");
            check(level.getChunkSource().getLoadedChunksCount()==loaded,"chunk side effect");
            try {
                SoilApi.amend(level,p,Float.NaN,0,0);
                throw new AssertionError("NaN");
            } catch (IllegalArgumentException expected) {}
            c.getSource().sendSuccess(()->Component.literal("CROP_PASS "+a+" -> "+d),false);
            return 1;
        }));
    }
}
