package com.pokeserver.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.spongepowered.asm.mixin.Mixin;

/** 4.8.1 Windows에서 Pretendard의 일부 글자가 "FreeType error 0x7 (Loading glyph)"로 안 읽혀 자원 불러오기가 실패하고 게임이 멈췄음
 *  (리눅스 시험 클라이언트에선 안 남). 안 읽히는 글자만 건너뜀(null) → 그 글자는 다음 글꼴(마인크래프트 기본)로 그려짐. */
@Mixin(TrueTypeGlyphProvider.class)
public class GlyphSafeMixin {
    private static int pokeserver$failed;

    @WrapMethod(method = "getGlyph")
    private GlyphInfo pokeserver$skipBroken(int codepoint, Operation<GlyphInfo> original) {
        try {
            return original.call(codepoint);
        } catch (IllegalStateException e) {
            if (pokeserver$failed++ < 5)
                org.slf4j.LoggerFactory.getLogger("pokeserver").warn("글꼴에서 못 읽는 글자 건너뜀: U+{} ({})", Integer.toHexString(codepoint).toUpperCase(), e.getMessage());
            return null;
        }
    }
}
