package com.pokeserver.client.mixin;

import com.pokeserver.client.BattleScale;
import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.net.messages.server.battle.RemoveSpectatorPacket;
import com.pokeserver.client.Theme;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Cobblemon 배틀 화면: 배치(init)와 마우스 좌표를 줄인 화면 기준으로. 이름은 실행 환경(intermediary) 이름. */
@Pseudo
@Mixin(targets = "com.cobblemon.mod.common.client.gui.battle.BattleGUI", remap = false)
abstract class BattleGuiMixin extends Screen {
    protected BattleGuiMixin() { super(Component.empty()); }

    @Inject(method = "method_25426", at = @At("HEAD"))
    private void pokeserver$initHead(CallbackInfo ci) {
        float f = BattleScale.f();
        width = Math.round(width / f);
        height = Math.round(height / f);
        BattleScale.on = true;
    }

    @Inject(method = "method_25426", at = @At("RETURN"))
    private void pokeserver$initEnd(CallbackInfo ci) { BattleScale.on = false; }

    @Inject(method = "method_25402", at = @At("HEAD"), cancellable = true)
    private void pokeserver$click(double mx, double my, int b, CallbackInfoReturnable<Boolean> cir) {
        if (BattleScale.inside) return;
        float f = BattleScale.f();
        if (b == 0 && pokeserver$onExit(mx / f, my / f)) {   // 관전 종료: 코블몬 뒤로 버튼과 같은 처리
            var battle = CobblemonClient.INSTANCE.getBattle();
            new RemoveSpectatorPacket(battle.getBattleId()).sendToServer();
            CobblemonClient.INSTANCE.endBattle();
            cir.setReturnValue(true);
            return;
        }
        BattleScale.inside = BattleScale.on = true;
        try { cir.setReturnValue(mouseClicked(mx / f, my / f, b)); } finally { BattleScale.inside = BattleScale.on = false; }
    }

    /** 관전 중에만: 아래 가운데 "관전 종료" 버튼 (코블몬 뒤로 화살표는 작고 줄인 화면에서 밖으로 밀려 안 보임). */
    @Inject(method = "method_25394", at = @At("RETURN"))
    private void pokeserver$drawExit(GuiGraphics g, int mx, int my, float pt, CallbackInfo ci) {
        if (!pokeserver$spectating()) return;
        int x = (width - EW) / 2, y = height - EH - 6;
        boolean hov = pokeserver$onExit(mx, my);
        g.fill(x, y, x + EW, y + EH, hov ? 0xF0262B36 : 0xE0101319);
        g.renderOutline(x, y, EW, EH, hov ? Theme.ACCENT : 0xFF3A4152);
        float k = BattleScale.crisp(0.7f);
        var t = Theme.t("관전 종료");
        g.pose().pushPose();
        g.pose().translate(x, y + (EH - 8 * k) / 2f, 0);
        g.pose().scale(k, k, 1);
        g.drawString(font, t, Math.round((EW / k - font.width(t)) / 2), 0, hov ? Theme.TEXT : Theme.SUBTEXT, false);
        g.pose().popPose();
    }

    @Unique private static final int EW = 56, EH = 14;

    @Unique private boolean pokeserver$onExit(double mx, double my) {
        int x = (width - EW) / 2, y = height - EH - 6;
        return pokeserver$spectating() && mx >= x && mx < x + EW && my >= y && my < y + EH;
    }

    @Unique private static boolean pokeserver$spectating() {
        var battle = CobblemonClient.INSTANCE.getBattle();
        return battle != null && battle.getSpectating();
    }

    @Inject(method = "method_25403", at = @At("HEAD"), cancellable = true)
    private void pokeserver$drag(double mx, double my, int b, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        if (BattleScale.inside) return;
        float f = BattleScale.f();
        BattleScale.inside = BattleScale.on = true;
        try { cir.setReturnValue(mouseDragged(mx / f, my / f, b, dx / f, dy / f)); } finally { BattleScale.inside = BattleScale.on = false; }
    }

    @Inject(method = "method_25400", at = @At("HEAD"))
    private void pokeserver$typeHead(char c, int m, CallbackInfoReturnable<Boolean> cir) { BattleScale.on = true; }

    @Inject(method = "method_25400", at = @At("RETURN"))
    private void pokeserver$typeEnd(char c, int m, CallbackInfoReturnable<Boolean> cir) { BattleScale.on = false; }

    @Override
    public boolean mouseScrolled(double mx, double my, double h, double v) {
        float f = BattleScale.f();
        BattleScale.on = true;
        try { return super.mouseScrolled(mx / f, my / f, h, v); } finally { BattleScale.on = false; }
    }

    @Override
    public boolean mouseReleased(double mx, double my, int b) {
        float f = BattleScale.f();
        BattleScale.on = true;
        try { return super.mouseReleased(mx / f, my / f, b); } finally { BattleScale.on = false; }
    }
}
