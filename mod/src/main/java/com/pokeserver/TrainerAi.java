package com.pokeserver;

import com.cobblemon.mod.common.api.battles.interpreter.BattleContext;
import com.cobblemon.mod.common.api.battles.interpreter.BattleMessage;
import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.pokemon.BattlePokemon;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 트레이너(RCT) AI 보정에 쓰는 배틀 기억. 믹스인(TrainerZMoveMixin·MoveMemoryMixin·ImmuneMemoryMixin)이 부름.
 *  RCT는 상대 타입을 Cobblemon 폼에서 읽어서, 메가진화·특성 등으로 실제와 어긋나면 '효과가 없다'가 나도 같은 기술을 계속 고름
 *  → 실제로 효과가 없던 (쓴 포켓몬, 맞은 포켓몬, 기술)은 그 배틀 동안 다시 고르지 않게 기억. */
public final class TrainerAi {
    private TrainerAi() {}

    private static final Map<UUID, String> lastMove = new ConcurrentHashMap<>();       // 배틀 → "쓴 포켓몬:기술"
    private static final Map<UUID, Set<String>> immune = new ConcurrentHashMap<>();   // 배틀 → "쓴:맞은:기술"

    /** |move|쓴 포켓몬|기술|대상 */
    public static void onMove(PokemonBattle battle, BattleMessage m) {
        BattlePokemon user = m.battlePokemon(0, battle);
        var move = m.moveAt(1);
        if (user != null && move != null) lastMove.put(battle.getBattleId(), user.getUuid() + ":" + move.getName());
    }

    /** |-immune|맞은 포켓몬 : 바로 앞 기술이 이 포켓몬에게 효과 없음 */
    public static void onImmune(PokemonBattle battle, BattleMessage m) {
        BattlePokemon target = m.battlePokemon(0, battle);
        String last = lastMove.get(battle.getBattleId());
        if (target == null || last == null || last.startsWith(target.getUuid() + ":")) return;   // 자기 자신에게 쓴 기술은 제외
        String[] um = last.split(":", 2);
        immune.computeIfAbsent(battle.getBattleId(), k -> ConcurrentHashMap.newKeySet()).add(um[0] + ":" + target.getUuid() + ":" + um[1]);
        immune.keySet().removeIf(id -> BattleRegistry.getBattle(id) == null);   // 끝난 배틀 기억 정리
        lastMove.keySet().removeIf(id -> BattleRegistry.getBattle(id) == null);
    }

    public static boolean knownImmune(BattlePokemon user, BattlePokemon target, String moveId) {
        if (target == null) return false;
        var set = immune.get(user.getActor().getBattle().getBattleId());
        return set != null && set.contains(user.getUuid() + ":" + target.getUuid() + ":" + moveId);
    }

    /** 소금절이(매 턴 1/8, 물·강철 1/4)·멸망의노래: 교체해야 풀림. RCT는 이 둘을 모름 */
    public static boolean shouldEscape(BattlePokemon p) {
        var all = p.getContextManager().get(BattleContext.Type.VOLATILE);   // 걸린 게 없으면 빈 목록이 아니라 null (4.28.5 배틀 오류 원인)
        if (all == null) return false;
        for (BattleContext c : all) {
            String id = c.getId().toLowerCase();
            if (id.contains("saltcure") || id.contains("perish")) return true;
        }
        return false;
    }
}
