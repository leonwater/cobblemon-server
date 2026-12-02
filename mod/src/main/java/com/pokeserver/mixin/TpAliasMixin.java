package com.pokeserver.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 일반 사용자의 "/tp 닉네임" = "/가기 닉네임" (상대 동의 후 이동). /tp는 바닐라 명령이라(OP·데이터팩이 씀) 등록하지 않고
 *  OP가 아닌 사람이 채팅으로 칠 때만 바꿔 줌. OP는 그대로 바닐라 /tp (바로 이동)이되 닉네임을 마크 아이디로 바꿔 줌. */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class TpAliasMixin {
    @Shadow public ServerPlayer player;

    @ModifyVariable(method = "performUnsignedChatCommand", at = @At("HEAD"), argsOnly = true)
    private String pokeserver$tpToRequest(String command) {
        String[] w = command.trim().split("\\s+");   // 4.12.0 자동완성 뒤 공백·두 칸 띄움도 (전엔 "tp 닉 "이 바닐라 tp로 가 "알 수 없는 명령어")
        boolean tp = w[0].equals("tp") || w[0].equals("teleport");
        if (player.hasPermissions(2)) return com.pokeserver.Nicknames.tpNames(player.server, tp ? String.join(" ", w) : command);   // OP: tp·포켓몬·돈 명령의 플레이어 자리에 닉네임도 받음 (tp 말고는 글자 그대로)
        if (!tp) return command;
        if (w.length == 2) return "가기 " + w[1];
        if (w.length == 3 && com.pokeserver.Nicknames.find(player.server, w[1]) == player) return "가기 " + w[2];   // /tp 나 상대
        return command;
    }

    /** 4.12.0 일반 사용자의 "/tp 닉" 자동완성: 서버엔 일반 사용자용 tp가 없어 "/가기 닉"으로 물어봄 ("tp"·"가기" 둘 다 2글자라 완성 위치가 같음). */
    @org.spongepowered.asm.mixin.injection.Redirect(method = "handleCustomCommandSuggestions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/network/protocol/game/ServerboundCommandSuggestionPacket;getCommand()Ljava/lang/String;"))
    private String pokeserver$tpSuggest(net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket packet) {
        String s = packet.getCommand();
        return !player.hasPermissions(2) && s.startsWith("/tp ") ? "/가기 " + s.substring(4) : s;
    }
}
