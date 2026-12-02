package com.pokeserver.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.spongepowered.asm.mixin.Mixin;

/** 4.8.2 글자를 화면용 그림으로 올릴 때도 FreeType를 씀 → GlyphSafeMixin과 같은 잠금으로 한 번에 하나만. */
@Mixin(targets = "com.mojang.blaze3d.font.TrueTypeGlyphProvider$Glyph$1")
public class GlyphUploadMixin {
    @WrapMethod(method = "upload")
    private void pokeserver$oneAtATime(int x, int y, Operation<Void> original) {
        synchronized (TrueTypeGlyphProvider.class) { original.call(x, y); }
    }
}
