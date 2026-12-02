package com.pokeserver.mixin;

import com.pokeserver.Nicknames;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 8·9. "[칭호] 닉네임": 서버에선 채팅·안내 문구, 클라이언트에선 머리 위 이름표에 쓰임. */
@Mixin(Player.class)
abstract class PlayerNameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void pokeserver$shownName(CallbackInfoReturnable<Component> cir) {
        Component n = Nicknames.SHOWN.get(((Player) (Object) this).getUUID());
        if (n == null && (Object) this instanceof net.minecraft.server.level.ServerPlayer sp && sp.server != null)
            n = Component.literal(Nicknames.shown(sp));   // 4.12.0 접속 순간(1초마다 채우는 SHOWN에 아직 없음)의 "들어왔습니다" 문구도 닉네임으로
        if (n != null) cir.setReturnValue(n);
    }
}
