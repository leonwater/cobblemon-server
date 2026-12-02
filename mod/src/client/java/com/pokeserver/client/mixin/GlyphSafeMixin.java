package com.pokeserver.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.font.GlyphInfo;
import com.mojang.blaze3d.font.TrueTypeGlyphProvider;
import org.spongepowered.asm.mixin.Mixin;

/** 4.8.1~ Windows에서 로딩이 멈추던 것: 우리 글꼴(Pretendard)을 기본 글꼴·안내판 글꼴 두 곳에서 쓰는데, 마인크래프트가 두 글꼴을
 *  여러 스레드에서 동시에 읽어 FreeType(스레드 안전 아님)이 부딪힘 → 실행마다 다른 오류(0x7, 0x14) → 자원 불러오기 실패 → 멈춤.
 *  4.8.2: FreeType를 쓰는 곳(글자 읽기·그리기)을 한 줄로 세움(같은 잠금). 그래도 실패하는 글자는 건너뜀(null → 다음 글꼴로). */
@Mixin(TrueTypeGlyphProvider.class)
public class GlyphSafeMixin {
    private static int pokeserver$failed;

    @WrapMethod(method = "getGlyph")
    private GlyphInfo pokeserver$oneAtATime(int codepoint, Operation<GlyphInfo> original) {
        synchronized (TrueTypeGlyphProvider.class) {
            try {
                return original.call(codepoint);
            } catch (IllegalStateException e) {
                if (pokeserver$failed++ < 5)
                    org.slf4j.LoggerFactory.getLogger("pokeserver").warn("글꼴에서 못 읽는 글자 건너뜀: U+{} ({})", Integer.toHexString(codepoint).toUpperCase(), e.getMessage());
                return null;
            }
        }
    }
}
