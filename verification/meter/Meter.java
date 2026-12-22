package example.meter;

import java.util.Arrays;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@Mod("tvmeter")
public final class Meter {
    public Meter() {
        NeoForge.EVENT_BUS.addListener(Meter::register);
    }
    private static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("tvmeter").requires(s->s.hasPermission(4)).executes(c->{
            var src=c.getSource();
            long[] t=src.getServer().getTickTimesNanos().clone();
            Arrays.sort(t);
            long heap=Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();
            src.sendSuccess(()->Component.literal("METER serverTick="+src.getServer().getTickCount()+
                   " loaded="+src.getLevel().getChunkSource().getLoadedChunksCount()+
                   " heapMiB="+(heap >> 20)+" p50_us="+t[49]/1000+" p95_us="+t[94]/1000),false);
            return 1;
        }));
    }
}
