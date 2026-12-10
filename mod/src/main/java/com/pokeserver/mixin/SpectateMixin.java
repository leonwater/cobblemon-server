package com.pokeserver.mixin;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.BattleRegistry;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 관전 중에 다른 배틀을 관전하면 코블몬은 새 배틀에 넣기만 하고 옛 배틀 관전자 명단에서 안 뺌
 *  → 옛 배틀 기록이 새 화면에 섞이고, 옛 배틀이 끝나면 새 관전 화면까지 닫힘. 새 관전이 된 뒤에만 나머지 배틀에서 뺌. */
@Pseudo
@Mixin(targets = "com.cobblemon.mod.common.net.serverhandling.battle.SpectateBattleHandler", remap = false)
abstract class SpectateMixin {
    @SuppressWarnings("unchecked")
    @Inject(method = "spectateBattle", at = @At("TAIL"))
    private void pokeserver$leaveOld(ServerPlayer target, ServerPlayer spectator, CallbackInfo ci) {
        PokemonBattle now = BattleRegistry.getBattleByParticipatingPlayer(target);
        UUID me = spectator.getUUID();
        if (now == null || !now.getSpectators().contains(me)) return;
        try {
            var f = BattleRegistry.class.getDeclaredField("battleMap");   // 배틀 목록은 공개 getter가 없음
            f.setAccessible(true);
            for (PokemonBattle b : ((Map<UUID, PokemonBattle>) f.get(null)).values()) if (b != now) b.getSpectators().remove(me);
        } catch (ReflectiveOperationException e) {
            com.pokeserver.PokeServer.LOG.warn("관전 정리 실패", e);
        }
    }
}
