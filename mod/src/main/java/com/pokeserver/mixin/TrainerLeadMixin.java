package com.pokeserver.mixin;

import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** 트레이너 선봉: RCT는 팀 첫 포켓몬을 먼저 냄 → 가중 무작위 한 마리를 맨 앞으로. 설치기(스텔스록 등) 보유는 4배, 전설·환상·울트라비스트와 관장 에이스는 제외.
 *  NPC 쪽(toBattleActor(TrainerNPC))만 바꿈. 기믹 지정은 포켓몬 UUID 기준이라 순서를 바꿔도 그대로. */
@Pseudo
@Mixin(targets = "com.gitlab.srcmc.rctapi.api.battle.BattleManager", remap = false)
abstract class TrainerLeadMixin {
    @ModifyExpressionValue(method = "toBattleActor(Lcom/gitlab/srcmc/rctapi/api/trainer/TrainerNPC;)Lcom/cobblemon/mod/common/api/battles/model/actor/BattleActor;",
            at = @At(value = "INVOKE", target = "Lcom/gitlab/srcmc/rctapi/api/battle/BattleManager;toBattlePokemons(Lcom/gitlab/srcmc/rctapi/api/trainer/Trainer;Z)Ljava/util/List;"))
    private static List<BattlePokemon> pokeserver$randomLead(List<BattlePokemon> team) {
        if (team.size() < 2) return team;
        int n = team.size(), last = team.get(n - 1).getEffectedPokemon().getLevel();
        // 관장·사천왕 에이스(마지막, 레벨이 가장 높음)는 선봉 제외. 세대 트레이너처럼 레벨이 같으면 마지막도 후보
        boolean ace = team.subList(0, n - 1).stream().allMatch(b -> b.getEffectedPokemon().getLevel() < last);
        var weight = new int[n];
        int sum = 0;
        for (int i = 0; i < n; i++) {
            var p = team.get(i).getEffectedPokemon();
            if ((ace && i == n - 1) || p.isLegendary() || p.isMythical() || p.isUltraBeast()) continue;   // 전설·환상·울트라비스트는 선봉 X
            sum += weight[i] = team.get(i).getMoveSet().getMoves().stream().anyMatch(m -> HAZARD.contains(m.getName())) ? 4 : 1;   // 설치기 보유 = 확률 4배
        }
        if (sum == 0) return team;   // 후보가 없으면 원래 순서
        int r = ThreadLocalRandom.current().nextInt(sum), lead = 0;
        while ((r -= weight[lead]) >= 0) lead++;
        java.util.Collections.swap(team, 0, lead);
        return team;
    }

    private static final List<String> HAZARD = List.of("stealthrock", "spikes", "toxicspikes", "stickyweb");
}
