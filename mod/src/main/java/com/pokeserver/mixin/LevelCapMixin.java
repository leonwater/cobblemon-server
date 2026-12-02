package com.pokeserver.mixin;

import com.pokeserver.ServerData;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 4.10.0 운영자가 올려 준 레벨 제한(/pokeserver levelcap): RCT 레벨 제한 계산(경험치 멈춤·포획 제한·메뉴 표시가 모두 이 값)을
 *  그 값보다 낮지 않게. RCT 진행(이긴 관장 기록)은 건드리지 않음. 서버에서만 (클라이언트 메뉴는 서버가 보낸 값을 씀). */
@Pseudo
@Mixin(targets = "com.gitlab.srcmc.rctmod.api.utils.LevelUtils")
public class LevelCapMixin {
    @Inject(method = "levelCap(Lnet/minecraft/class_1657;)I", at = @At("RETURN"), cancellable = true, remap = false)   // RCT 클래스라 실행 때 이름(intermediary)으로
    private static void pokeserver$floor(Player player, CallbackInfoReturnable<Integer> cir) {
        if (player instanceof ServerPlayer p) {
            Integer f = ServerData.get(p.server).capFloor.get(p.getUUID());
            if (f != null && f > cir.getReturnValue()) cir.setReturnValue(f);
        }
    }
}
