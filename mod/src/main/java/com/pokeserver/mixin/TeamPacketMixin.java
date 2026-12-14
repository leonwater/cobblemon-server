package com.pokeserver.mixin;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.pokemon.Pokemon;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 4.28.9 배틀 중 튕김: Cobblemon의 이 패킷은 포켓몬 원본을 들고 있다가 네트워크 스레드에서 변환하는데, 그사이 서버 스레드가
 *  같은 포켓몬 데이터(테라·메가 표식 등)를 고치면 ConcurrentModificationException으로 그 플레이어 접속이 끊김.
 *  → 패킷을 만드는 순간(서버 스레드)에 미리 바이트로 바꿔 두고, 보낼 땐 그 바이트만 씀. 내용은 원래 변환과 같음. */
@Pseudo
@Mixin(targets = "com.cobblemon.mod.common.net.messages.client.battle.BattleUpdateTeamPokemonPacket", remap = false)
abstract class TeamPacketMixin {
    @Unique private byte[] pokeserver$bytes;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void pokeserver$snapshot(Pokemon pokemon, CallbackInfo ci) {
        var server = Cobblemon.INSTANCE.getImplementation().server();
        if (server == null || !server.isSameThread()) return;   // 서버 스레드가 아니면 원래대로
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
        try {
            Pokemon.Companion.getS2C_CODEC().encode(buf, pokemon);
            pokeserver$bytes = new byte[buf.readableBytes()];
            buf.readBytes(pokeserver$bytes);
        } catch (RuntimeException e) {
            pokeserver$bytes = null;   // 미리 변환 실패 → 원래대로 보낼 때 변환
        } finally {
            buf.release();
        }
    }

    @Inject(method = "encode", at = @At("HEAD"), cancellable = true)
    private void pokeserver$write(RegistryFriendlyByteBuf buf, CallbackInfo ci) {
        if (pokeserver$bytes == null) return;
        buf.writeBytes(pokeserver$bytes);
        ci.cancel();
    }
}
