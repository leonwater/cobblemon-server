package com.pokeserver.mixin;

import com.cobblemon.mod.common.api.spawning.SpawningZone;
import com.cobblemon.mod.common.api.spawning.SpawningZoneGenerator;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.cobblemon.mod.common.api.spawning.selection.SpawningSelector;
import com.cobblemon.mod.common.api.spawning.spawner.Spawner;
import com.cobblemon.mod.common.api.spawning.spawner.SpawningZoneInput;
import com.mojang.brigadier.context.CommandContext;
import com.pokeserver.CobblemonHooks;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.Map;

/** /checkspawn: 1) 옆 사람·포켓몬 때문에 자리가 빠지지 않게(실제 스폰은 16칸 넘게 떨어진 곳이라 그 영향이 없음)
 *  2) 서버 규칙으로 안 나오는 것(전설·환상, 초보 구역 제한, 광장)을 빼고 나머지 비율로 다시 계산
 *  3) 4.22.1 누구나 쓸 수 있게 (코블몬 기본은 운영자만). 결과는 친 사람에게만 보임. */
@Mixin(targets = "com.cobblemon.mod.common.command.CheckSpawnsCommand", remap = false)
abstract class CheckSpawnMixin {
    @Redirect(method = "register", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/util/PermissionUtilsKt;permission$default(Lcom/mojang/brigadier/builder/ArgumentBuilder;Lcom/cobblemon/mod/common/api/permission/Permission;ZILjava/lang/Object;)Lcom/mojang/brigadier/builder/ArgumentBuilder;"))
    private static com.mojang.brigadier.builder.ArgumentBuilder<?, ?> pokeserver$everyone(com.mojang.brigadier.builder.ArgumentBuilder<?, ?> b, com.cobblemon.mod.common.api.permission.Permission perm, boolean x, int mask, Object o) {
        return b;
    }

    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/api/spawning/SpawningZoneGenerator;generate(Lcom/cobblemon/mod/common/api/spawning/spawner/Spawner;Lcom/cobblemon/mod/common/api/spawning/spawner/SpawningZoneInput;)Lcom/cobblemon/mod/common/api/spawning/SpawningZone;"))
    private SpawningZone pokeserver$ignoreEntities(SpawningZoneGenerator gen, Spawner spawner, SpawningZoneInput input) {
        SpawningZone zone = gen.generate(spawner, input);
        zone.setNearbyEntityPositions(List.of());
        return zone;
    }

    @Redirect(method = "execute", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/api/spawning/selection/SpawningSelector;getProbabilities(Lcom/cobblemon/mod/common/api/spawning/spawner/Spawner;Ljava/lang/String;Ljava/util/List;)Ljava/util/Map;"))
    private Map<SpawnDetail, Float> pokeserver$serverRules(SpawningSelector sel, Spawner spawner, String bucket, List<?> positions, CommandContext<CommandSourceStack> ctx, ServerPlayer player) {
        @SuppressWarnings("unchecked") Map<SpawnDetail, Float> all = sel.getProbabilities(spawner, bucket, (List) positions);
        return CobblemonHooks.naturalOnly(all, player.serverLevel(), player.blockPosition());
    }
}
