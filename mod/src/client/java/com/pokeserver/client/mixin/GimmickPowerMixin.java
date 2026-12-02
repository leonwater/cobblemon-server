package com.pokeserver.client.mixin;

import com.cobblemon.mod.common.api.moves.MoveTemplate;
import com.cobblemon.mod.common.api.moves.Moves;
import com.cobblemon.mod.common.client.gui.battle.subscreen.BattleMoveSelection;
import com.pokeserver.client.GimmickPower;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** 4.11.0 Z·다이맥스 버튼을 누르면 기술 칸이 Z기술로 바뀔 때(setMoveTemplate), 위력만 실제 값으로 고친 그 칸 전용 사본을 씀
 *  → 기술 설명 창(Extended Battle UI·Mega Showdown 미리보기)에 올바른 위력. 실제 배틀 계산(서버 쇼다운)은 원래대로. */
@Mixin(value = BattleMoveSelection.MoveTile.class, remap = false)
abstract class GimmickPowerMixin {
    @ModifyVariable(method = "setMoveTemplate", at = @At("HEAD"), argsOnly = true)
    private MoveTemplate pokeserver$realPower(MoveTemplate t) {
        var tile = (BattleMoveSelection.MoveTile) (Object) this;
        if (tile.getMove() == null) return t;
        double p = GimmickPower.of(Moves.getByName(tile.getMove().getId()), t);
        if (p < 0) return t;
        return new MoveTemplate(t.getName(), t.getNum(), t.getElementalType(), t.getDamageCategory(), p, t.getTarget(),
                t.getAccuracy(), t.getPp(), t.getPriority(), t.getCritRatio(), t.getEffectChances(), t.getWeight());
    }
}
