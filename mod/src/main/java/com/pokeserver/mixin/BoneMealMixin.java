package com.pokeserver.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.pokeserver.Farms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

/** 농장: 뼛가루(손·발사기)로 자라게 할 때도 시작 자리를 기억 (나무·버섯이 땅 밖으로 못 자라게). */
@Mixin(BoneMealItem.class)
abstract class BoneMealMixin {
    @WrapMethod(method = "growCrop")
    private static boolean pokeserver$growCrop(ItemStack stack, Level level, BlockPos pos, Operation<Boolean> original) {
        BlockPos prev = Farms.growFrom;
        Farms.growFrom = !level.isClientSide() && Farms.isFarm(level) ? pos : null;
        try { return original.call(stack, level, pos); } finally { Farms.growFrom = prev; }
    }

    @WrapMethod(method = "growWaterPlant")
    private static boolean pokeserver$growWaterPlant(ItemStack stack, Level level, BlockPos pos, Direction side, Operation<Boolean> original) {
        BlockPos prev = Farms.growFrom;
        Farms.growFrom = !level.isClientSide() && Farms.isFarm(level) ? pos : null;
        try { return original.call(stack, level, pos, side); } finally { Farms.growFrom = prev; }
    }
}
