package com.pokeserver.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** 4.17.1 접속 통로의 읽기 시간 초과 30초 → 60초 (그 사이 아무 신호도 안 오면 "Timed out"). KeepAliveMixin과 같이 60초. */
@Mixin(targets = "net.minecraft.server.network.ServerConnectionListener$1")
public abstract class ReadTimeoutMixin {
    @ModifyConstant(method = "initChannel", constant = @Constant(intValue = 30))
    private int pokeserver$readTimeout(int seconds) {
        return 60;
    }
}
