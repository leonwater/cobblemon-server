package com.pokeserver.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import net.minecraft.server.TickTask;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 4.24.1 서버 크래시: 꺼낸 포켓몬이 주인 시야에서 벗어나면(주인이 멀리 순간이동 등) 코블몬이 그 자리에서 바로 지움.
 *  그 순간이 ChunkMap.tick의 엔티티 목록 순회 중이라 목록이 바뀌어 가끔 NPE("this.wrapped is null")로 서버가 꺼짐.
 *  지우기를 이번 틱이 끝난 뒤로 미룸. */
@Mixin(PokemonEntity.class)
abstract class OwnerUnseenMixin {
    @Redirect(method = "stopSeenByPlayer", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/entity/pokemon/PokemonEntity;remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"))
    private void pokeserver$removeLater(PokemonEntity e, Entity.RemovalReason reason) {
        var server = e.getServer();
        if (server == null) { e.remove(reason); return; }
        server.tell(new TickTask(server.getTickCount(), () -> { if (!e.isRemoved()) e.remove(reason); }));
    }
}
