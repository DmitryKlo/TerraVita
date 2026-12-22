package dev.terravita.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.terravita.SeasonSync;
import dev.terravita.client.SeasonTints;
import java.util.HashMap;
import java.util.function.BiFunction;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Keep Serene's phase detection and colour providers, without rebuilding the renderer. */
@Pseudo
@Mixin(targets="sereneseasons.season.SeasonHandlerClient",remap=false)
abstract class SeasonClientMixin {
    @WrapOperation(method="onClientTick",at=@At(value="INVOKE",
            target="Ljava/util/HashMap;compute(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;"))
    private static Object terravita$authoritativeTime(HashMap<?,?> ticks,Object dimension,
                                                      BiFunction<?,?,?> addTick,Operation<Object> original) {
        if (SeasonSync.Client.driving(dimension) && ticks.containsKey(dimension)) return ticks.get(dimension);
        return original.call(ticks,dimension,addTick);
    }

    @WrapOperation(method="onClientTick",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/renderer/LevelRenderer;allChanged()V"))
    private static void terravita$refreshVegetation(LevelRenderer renderer,Operation<Void> original) {
        if (!SeasonSync.Client.driving(Level.OVERWORLD) || !SeasonTints.refresh()) original.call(renderer);
    }
}
