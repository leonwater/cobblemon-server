package com.pokeserver.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 4.7.0 지옥문·엔드 차원문·엔드 관문으로는 어디로도 못 감 (목적지 없음 = 그 자리에 그대로). 지옥·엔더 월드는 G 메뉴 → 탐험으로만.
 *  Entity.setAsInsidePortal을 막으면 낙하 거리가 차원 이동 뒤에도 남는 부작용이 있어(모드 시험 "경기장 안에선 도전 점수 유지") 목적지 계산만 막음. */
@Mixin(PortalProcessor.class)
public class PortalMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void pokeserver$noPortal(ServerLevel level, Entity entity, CallbackInfoReturnable<DimensionTransition> cir) {
        if (entity instanceof ServerPlayer p)
            p.displayClientMessage(Component.literal("차원문은 막혀 있어요. 지옥·엔더 월드는 G 메뉴 → 탐험으로 가세요.").withStyle(ChatFormatting.YELLOW), true);
        cir.setReturnValue(null);
    }
}
