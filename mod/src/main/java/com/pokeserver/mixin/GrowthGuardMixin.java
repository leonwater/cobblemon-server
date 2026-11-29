package com.pokeserver.mixin;

import com.pokeserver.Farms;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 농장: 자라는 중(Farms.growFrom)에 그 땅 밖(옆 길·남의 땅·높이 범위 밖)을 바꾸려 하면 막음.
 *  시작 자리 자체는 늘 허용 → 이미 땅 밖에 있던 작물은 그 자리에서만 자라고 더 퍼지지 않음. */
@Mixin(Level.class)
abstract class GrowthGuardMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void pokeserver$stayInPlot(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> cir) {
        BlockPos from = Farms.growFrom;
        if (from == null || pos.equals(from) || ((Level) (Object) this).isClientSide()) return;
        if (!Farms.samePlot(from, pos)) cir.setReturnValue(false);
    }
}
