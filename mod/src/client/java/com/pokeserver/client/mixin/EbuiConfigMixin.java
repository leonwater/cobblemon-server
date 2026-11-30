package com.pokeserver.client.mixin;

import com.pokeserver.client.BattleScale;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Extended Battle UI 설정: 7. 배틀 기록 글자는 한 단계 크고 정수 픽셀로 (깨짐 방지), 11. 기록 판 왼쪽 끝 = BATTLE INFO 판 왼쪽 끝. */
@Pseudo
@Mixin(targets = "com.cobblemonextendedbattleui.PanelConfig", remap = false)
abstract class EbuiConfigMixin {
    @Shadow public abstract Integer getPanelX();

    @Inject(method = "getLogFontScale", at = @At("RETURN"), cancellable = true)
    private void pokeserver$crisp(CallbackInfoReturnable<Float> cir) { cir.setReturnValue(BattleScale.crisp(cir.getReturnValueF())); }

    @Inject(method = "getLogX", at = @At("RETURN"), cancellable = true)
    private void pokeserver$alignX(CallbackInfoReturnable<Integer> cir) {
        Integer px = getPanelX();
        if (px != null) cir.setReturnValue(px);
    }

    /** 4. 배틀 정보 판 오른쪽 끝을 SHRINK만큼 왼쪽으로 (오른쪽 상대 파티 볼 줄을 안 가리게). 펼침·접힘 모두. 왼쪽 끝은 그대로 (기본 자리 = 화면 폭 - 200 - 10). 직접 옮긴 값이 있으면 그대로. */
    @Inject(method = {"getPanelWidth", "getCollapsedWidth"}, at = @At("RETURN"), cancellable = true)
    private void pokeserver$width(CallbackInfoReturnable<Integer> cir) { if (cir.getReturnValue() == null) cir.setReturnValue(200 - pokeserver$SHRINK); }

    @Inject(method = "getPanelX", at = @At("RETURN"), cancellable = true)
    private void pokeserver$x(CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValue() == null) cir.setReturnValue(net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth() - 200 - 10);
    }

    @org.spongepowered.asm.mixin.Unique private static final int pokeserver$SHRINK = 24;

    /** 4.3.0: 기본 자리는 정보 판 = 세로 가운데, 기록 판 = 화면 아래 - 높이 - 55 → 낮은 화면(1280×720)에선 기록 판이 정보 판 위로 올라와 글자가 겹침.
     *  직접 옮기지 않았으면 기록 판을 정보 판 바로 아래(4칸)에 두고, 화면 안에 들어가게 높이를 줄임 (최소 60, 최대 기본 120). */
    @Inject(method = "getLogY", at = @At("RETURN"), cancellable = true)
    private void pokeserver$belowPanel(CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValue() != null) return;
        int sh = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledHeight(), below = pokeserver$panelBottom() + 4;
        if (below > 4 && sh - 120 - 55 < below) cir.setReturnValue(Math.min(below, sh - 60 - 6));
    }

    @Inject(method = "getLogHeight", at = @At("RETURN"), cancellable = true)
    private void pokeserver$fitHeight(CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValue() != null) return;
        int sh = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledHeight(), below = pokeserver$panelBottom() + 4;
        if (below > 4 && sh - 120 - 55 < below) cir.setReturnValue(Math.max(60, Math.min(120, sh - below - 6)));
    }

    /** 정보 판 아래 끝 (지난 화면에서 그린 자리, 아직 안 그렸으면 0). */
    @org.spongepowered.asm.mixin.Unique private static java.lang.reflect.Field pokeserver$fy, pokeserver$fh;

    @org.spongepowered.asm.mixin.Unique
    private static int pokeserver$panelBottom() {
        try {
            if (pokeserver$fy == null) {
                var c = Class.forName("com.cobblemonextendedbattleui.BattleInfoPanel");
                var y = c.getDeclaredField("panelBoundsY"); var h = c.getDeclaredField("panelBoundsH");
                y.setAccessible(true); h.setAccessible(true);
                pokeserver$fh = h; pokeserver$fy = y;
            }
            return pokeserver$fy.getInt(null) + pokeserver$fh.getInt(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0;
        }
    }
}
