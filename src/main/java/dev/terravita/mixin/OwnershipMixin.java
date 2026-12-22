package dev.terravita.mixin;

import dev.terravita.TerraVita;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class OwnershipMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void terravita$forget(BlockPos pos, BlockState state, boolean moving,
                                  CallbackInfoReturnable<BlockState> result) {
        BlockState before = result.getReturnValue();
        if (before != null && before.getBlock() != state.getBlock()) {
            TerraVita.replaced((LevelChunk) (Object) this, pos, before, state);
        }
    }
}
