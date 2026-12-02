package com.pokeserver.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 4.12.0 일반 사용자 클라이언트도 "/tp 닉네임"을 아는 명령으로: 바닐라 tp는 OP 전용이라 일반 사용자 게임엔 없어서, 치는 동안 빨간
 *  "알 수 없는 명령어"가 떴음 (Enter를 누르면 TpAliasMixin이 /가기로 바꿔 실제로는 됐지만 안 되는 줄 앎). 보내는 명령 목록에만 /가기와 같은 모양의 tp를 넣음. */
@Mixin(Commands.class)
abstract class TpTreeMixin {
    @Inject(method = "sendCommands", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
            "Lnet/minecraft/commands/Commands;fillUsableCommands(Lcom/mojang/brigadier/tree/CommandNode;Lcom/mojang/brigadier/tree/CommandNode;Lnet/minecraft/commands/CommandSourceStack;Ljava/util/Map;)V"))
    private void pokeserver$tpForEveryone(net.minecraft.server.level.ServerPlayer player, CallbackInfo ci, @Local RootCommandNode<SharedSuggestionProvider> root) {
        CommandNode<SharedSuggestionProvider> go = root.getChild("가기");
        if (root.getChild("tp") != null || go == null) return;   // OP는 바닐라 tp가 이미 있음
        var tp = LiteralArgumentBuilder.<SharedSuggestionProvider>literal("tp").build();
        go.getChildren().forEach(tp::addChild);
        root.addChild(tp);
    }
}
