package com.pokeserver.mixin;

import com.cobblemon.mod.common.api.battles.interpreter.BattleMessage;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.pokeserver.TrainerAi;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 트레이너 AI '효과가 없다' 기억(TrainerAi): 효과 없음 (|-immune|) 메시지를 읽기만 함. 배틀 진행은 그대로. */
@Pseudo
@Mixin(targets = "com.cobblemon.mod.common.battles.interpreter.instructions.ImmuneInstruction", remap = false)
abstract class ImmuneMemoryMixin {
    @Shadow(remap = false) public abstract BattleMessage getMessage();

    @Inject(method = "invoke", at = @At("HEAD"))
    private void pokeserver$remember(PokemonBattle battle, CallbackInfo ci) {
        try { TrainerAi.onImmune(battle, getMessage()); } catch (RuntimeException ignored) {}   // 기억 실패해도 배틀은 그대로
    }
}
