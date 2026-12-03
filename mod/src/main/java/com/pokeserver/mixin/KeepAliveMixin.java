package com.pokeserver.mixin;

import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 4.17.1 접속 시간 초과 15~30초 → 60초: 서버가 보낸 확인 신호(keep-alive)에 60초 안에 답이 없을 때만 내보냄.
 *  접속 직후 지형을 불러오느라 게임이 잠깐 멈추는 사람이 "Timed out"으로 튕기던 것. (읽기 시간 초과는 ReadTimeoutMixin) */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class KeepAliveMixin {
    @Shadow private long keepAliveTime;

    @Redirect(method = "keepConnectionAlive", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerCommonPacketListenerImpl;disconnect(Lnet/minecraft/network/chat/Component;)V"))
    private void pokeserver$timeout(ServerCommonPacketListenerImpl self, Component reason) {
        if (Util.getMillis() - keepAliveTime >= 60000L) self.disconnect(reason);
    }
}
