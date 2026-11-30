package com.pokeserver.client.mixin;

import com.mojang.blaze3d.font.GlyphInfo;
import org.spongepowered.asm.mixin.Mixin;

/** 4.8.0 TTF 글꼴(Pretendard)의 "굵게"는 같은 글자를 1픽셀 옮겨 한 번 더 그려서 두 번 번진 것처럼 보였음
 *  (경기장·광장 안내 글씨 등 bold 글씨 전부). TTF만 옮기는 폭을 줄여 살짝 두꺼워 보이게. 비트맵 글꼴은 그대로 1. */
@Mixin(targets = "com.mojang.blaze3d.font.TrueTypeGlyphProvider$Glyph")
public abstract class BoldMixin implements GlyphInfo {
    @Override
    public float getBoldOffset() { return 0.35f; }
}
