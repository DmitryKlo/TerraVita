package trial.terravita;

import com.mojang.logging.LogUtils;
import dev.terravita.SeasonSync;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Opt-in disposable test profile only. Verify the client hands the clock back at ×1. */
final class SwitchCheck {
    private static int tick,locked,checks,errors;

    static void read(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var server=mc.getSingleplayerServer();
        if (!Trial.done || server==null || mc.level==null || mc.player==null || mc.player.tickCount<35 ||
                !Trial.NAME.equals(server.getWorldData().getLevelName()) ||
                !mc.getUser().getName().equals("SyncTest") || !mc.gameDirectory.getName().startsWith("test")) return;
        boolean installed=ModList.get().isLoaded("sereneseasons");
        boolean driving=SeasonSync.Client.driving(Level.OVERWORLD);
        tick++;
        if (tick%40==1) {
            String instruction=switch (tick) {
                case 1 -> "terravita speed 17";
                case 41 -> "terravita pause true";
                case 81 -> "terravita pause false";
                case 121 -> "terravita speed normal";
                case 161 -> "terravita speed max";
                case 201 -> installed?"gamerule doSeasonCycle false":"terravita pause true";
                default -> installed?"gamerule doSeasonCycle true":"terravita pause false";
            };
            server.execute(()->server.getCommands().performPrefixedCommand(server.createCommandSourceStack(),instruction));
        }
        if ((tick-1)%40>=15) {
            checks++;
            if (driving!=(installed && (tick<=120 || tick>160))) errors++;
            if (installed && (tick>=56 && tick<=80 || tick>=216 && tick<=240)) {
                int current=sereneseasons.api.season.SeasonHelper.getSeasonState(mc.level).getSeasonCycleTicks();
                if (tick==56 || tick==216) locked=current;
                else if (current!=locked) errors++;
            }
        }
        if (tick==280) {
            LogUtils.getLogger().info("TV_SWITCH installed={} checks={} errors={}",installed,checks,errors);
            mc.stop();
        }
    }
}
