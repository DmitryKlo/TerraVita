package dev.terravita.mixin;

import dev.terravita.SnowCalendar;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import sereneseasons.season.SeasonHooks;

/** Keep the rain/snow split consistent in Serene's renderer, its snow hook and Plus.
 * No changes to world generation or to the numerical biome temperature. */
@Pseudo
@Mixin(targets="sereneseasons.season.SeasonHooks",remap=false)
abstract class SeasonWeatherMixin {
    @Inject(method="warmEnoughToRainSeasonal(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/Holder;Lnet/minecraft/core/BlockPos;)Z",
            at=@At("HEAD"),cancellable=true)
    private static void terravita$snowSeason(LevelReader level,Holder<Biome> biome,BlockPos at,
                                             CallbackInfoReturnable<Boolean> result) {
        if (SnowCalendar.managed(level,biome,at)) result.setReturnValue(!SnowCalendar.winter(level));
    }

    @Inject(method="hasPrecipitationSeasonal",at=@At("HEAD"),cancellable=true)
    private static void terravita$dryWinter(Level level,Holder<Biome> biome,CallbackInfoReturnable<Boolean> result) {
        if (SnowCalendar.winterPrecipitation(level,biome)) result.setReturnValue(true);
    }

    @Inject(method="getPrecipitationAtTickIceAndSnowHook",at=@At("HEAD"),cancellable=true)
    private static void terravita$precipitation(LevelReader level,Biome biome,BlockPos at,
                                                CallbackInfoReturnable<Biome.Precipitation> result) {
        if (!(level instanceof Level l) || l.dimension()!=Level.OVERWORLD) return;
        var holder=l.getBiome(at);
        if (SnowCalendar.managed(l,holder,at))
            result.setReturnValue(SeasonHooks.getPrecipitationAtSeasonal(l,holder,at));
    }

    // A cold biome must not immediately refreeze the water opened by spring.
    // Winter retains the thermal threshold and Dynamic Waters' river controls.
    @Inject(method="shouldFreezeWarmEnoughToRainHook",at=@At("HEAD"),cancellable=true)
    private static void terravita$iceTemperature(Biome biome,BlockPos at,LevelReader level,
                                                 CallbackInfoReturnable<Boolean> result) {
        if (!(level instanceof Level l) || l.dimension()!=Level.OVERWORLD) return;
        var holder=l.getBiome(at);
        if (SnowCalendar.managed(l,holder,at))
            result.setReturnValue(!SnowCalendar.winter(l) || SeasonHooks.getBiomeTemperature(l,holder,at)>=0.15f);
    }
}
