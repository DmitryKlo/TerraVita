package dev.terravita.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.terravita.NaturalTrees;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TreeFeature.class)
abstract class TreeFeatureMixin {
    // TreeFeature has completed both placement and decoration. Copy coordinates only.
    // No world access, attachments or block edits happen on generation workers.
    @Inject(method="place", at=@At(value="INVOKE",target="Lnet/minecraft/world/level/levelgen/structure/BoundingBox;encapsulatingPositions(Ljava/lang/Iterable;)Ljava/util/Optional;"),require=0)
    private void terravita$record(FeaturePlaceContext<TreeConfiguration> ctx,CallbackInfoReturnable<Boolean> result,
            @Local(ordinal=1) Set<BlockPos> trunk,@Local(ordinal=2) Set<BlockPos> leaves,
            @Local(ordinal=3) Set<BlockPos> decorations) {
        if (ctx.level() instanceof WorldGenRegion region)
            NaturalTrees.capture(region.getLevel(),ctx.origin(),trunk,leaves,decorations);
    }
}
