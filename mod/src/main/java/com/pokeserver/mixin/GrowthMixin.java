package com.pokeserver.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.pokeserver.Farms;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;

/** 농장: 저절로 자라는 일(무작위 틱: 작물·묘목·줄기·덩굴·버섯 등)이 시작된 자리를 기억 → GrowthGuardMixin이 그 땅 밖 블록 변경을 막음. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class GrowthMixin {
    @WrapMethod(method = "randomTick")
    private void pokeserver$growFrom(ServerLevel level, BlockPos pos, RandomSource random, Operation<Void> original) {
        BlockPos prev = Farms.growFrom;
        Farms.growFrom = Farms.isFarm(level) ? pos : null;
        try { original.call(level, pos, random); } finally { Farms.growFrom = prev; }
    }
}
