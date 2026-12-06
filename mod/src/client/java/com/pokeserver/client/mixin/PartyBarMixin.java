package com.pokeserver.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 파티 창 경험치 막대 비율을 0~1로 묶음. 코블몬은 묶지 않아 클라이언트 경험치가 잠깐 어긋나면 막대가 칸 밖(화면 위)까지 그려짐. */
@Pseudo
@Mixin(targets = "com.cobblemon.mod.common.client.gui.PartyOverlay", remap = false)
abstract class PartyBarMixin {
    @ModifyVariable(method = "method_1753", at = @At("LOAD"), index = 42)   // 42 = 막대 비율 (코블몬 1.8.4)
    private float pokeserver$clampExp(float ratio) {
        return ratio > 1f ? 1f : ratio > 0f ? ratio : 0f;   // NaN도 0
    }
}
