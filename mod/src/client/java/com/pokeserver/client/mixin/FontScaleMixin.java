package com.pokeserver.client.mixin;

import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.SheetGlyphInfo;
import com.pokeserver.client.Theme;
import java.util.function.Function;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 우리 화면 글꼴(Theme.FONT)만 기본 글꼴 글자를 Theme.SCALE배로: 글자 폭(font.width)도 같이 커져 폭에 맞춘 UI가 따라 커짐.
 *  TTF를 안 써서 4.8.x Windows 멈춤과 무관. 채팅 등 게임 글꼴은 그대로. */
@Mixin(FontSet.class)
public abstract class FontScaleMixin {
    @Shadow @Final private ResourceLocation name;

    @Inject(method = "getGlyphInfo", at = @At("RETURN"), cancellable = true, require = 1)
    private void pokeserver$advance(int cp, boolean filter, CallbackInfoReturnable<GlyphInfo> cir) {
        if (!name.equals(Theme.FONT)) return;
        GlyphInfo g = cir.getReturnValue();
        cir.setReturnValue(new GlyphInfo() {
            public float getAdvance() { return g.getAdvance() * Theme.SCALE; }
            public float getBoldOffset() { return g.getBoldOffset(); }
            public float getShadowOffset() { return g.getShadowOffset(); }
            public BakedGlyph bake(Function<SheetGlyphInfo, BakedGlyph> f) { return g.bake(f); }
        });
    }

    /** 그릴 크기: 줄 가운데(y=4)를 기준으로 키워 위아래로 고르게 (기본 글자는 0~8, 기준선 7). */
    @ModifyVariable(method = "stitch", at = @At("HEAD"), argsOnly = true, require = 1)
    private SheetGlyphInfo pokeserver$size(SheetGlyphInfo s) {
        if (!name.equals(Theme.FONT)) return s;
        float k = Theme.SCALE;
        return new SheetGlyphInfo() {
            public int getPixelWidth() { return s.getPixelWidth(); }
            public int getPixelHeight() { return s.getPixelHeight(); }
            public void upload(int x, int y) { s.upload(x, y); }
            public boolean isColored() { return s.isColored(); }
            public float getOversample() { return s.getOversample(); }
            public float getLeft() { return s.getLeft() * k; }
            public float getRight() { return s.getRight() * k; }
            public float getTop() { return 4 + (s.getTop() - 4) * k; }
            public float getBottom() { return 4 + (s.getBottom() - 4) * k; }
        };
    }
}
