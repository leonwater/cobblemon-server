package com.pokeserver.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 4.30.0 카지노: MiniGames 게임이 코인을 걷고 줄 때 (Casino.onBet·onWin). 판돈 상한, 상금 상한(더비 잉어킹), 카지노 칭호 기록.
 *  모드 클래스라 이름을 그대로 씀 (remap 안 함, class_3222 = ServerPlayer의 intermediary 이름). 모드가 바뀌어 못 찾아도 서버는 켜짐 (require 0). */
@Pseudo
@Mixin(targets = "com.barto.cobblemonminigames.arcade.economy.CoinEconomy", remap = false)
public class CasinoCoinMixin {
    @Inject(method = "consumeArcadeCoins(Lnet/minecraft/class_3222;J)Z", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void poke$bet(ServerPlayer p, long amount, CallbackInfoReturnable<Boolean> cir) {
        if (!com.pokeserver.Casino.onBet(p, amount)) cir.setReturnValue(false);
    }

    @ModifyVariable(method = "giveArcadeCoins(Lnet/minecraft/class_3222;J)V", at = @At("HEAD"), argsOnly = true, remap = false, require = 0)
    private long poke$win(long amount, ServerPlayer p) {
        return com.pokeserver.Casino.onWin(p, amount);
    }
}
