package com.pokeserver.client;

import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.SoundEvent;

/** 공간별 BGM: 그 자리에 있을 때만 (마인크래프트 "음악" 소리 크기로 조절). 자리는 서버가 보내는 정보창 "위치" 값으로 고름.
 *  마인크래프트 음악 관리(MusicManager)에 그대로 맡김: MusicMixin이 지금 틀 곡을 바꿔 주고, 자리를 벗어나면 tick()이 끔. */
public final class Bgm {
    private Bgm() {}

    private static final Map<String, Music> MADE = new java.util.HashMap<>();
    static final Music TITLE = music("bgm_1");                      // 마인크래프트 메인 화면
    static final Map<String, Music> AT = Map.of(
            "광장 마을", music("bgm_2"),
            "포켓몬 센터", music("bgm_10"),
            "상점", music("bgm_9"),
            "카지노", music("bgm_9"),                               // 4.30.0 (게임기 화면은 모드 소리)
            "사천왕 본부", music("bgm_42"),                          // 배틀 전·후 (배틀 중엔 배틀 BGM)
            "명예의 전당", music("bgm_45"),                          // 사천왕 본부 맨 끝 방 (클리어하면 오는 곳)
            "체육관", music("bgm_20"),                              // 로비만 (관장을 고르면 가는 경기장은 "경기장"이라 없음)
            "오박사 연구소", music("bgm_13"));                       // 튜토리얼 공간

    /** 같은 곡이 끝나면 쉬지 않고 다시 (delay 0), 다른 음악이 나오던 중이면 바로 바꿈.
     *  4.30.4 같은 곡은 한 객체만 (상점·카지노 둘 다 9번): 따로 만들면 tick()이 같은 소리를 "다른 곡"으로 보고 매 틱 끄고 다시 틀어
     *  소리가 끊기고, 끄기 전에 시작된 소리가 남아 다른 곳에 가도 안 멈췄음. */
    static Music music(String id) {
        return MADE.computeIfAbsent(id, k -> new Music(Holder.direct(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath("pokeserver", "bgm." + k))), 0, 0, true));
    }

    /** 지금 자리의 곡 (없으면 null = 마인크래프트 기본 음악). MusicMixin이 부름. */
    public static Music situational(Minecraft mc) { return now(mc); }

    static Music now(Minecraft mc) {
        if (mc.player == null) return TITLE;
        return AT.get(InfoHud.place);
    }

    /** 매 틱: 우리 곡이 나오는데 그 자리를 벗어났으면 끔 (마인크래프트는 기본 음악으로 바뀔 때 앞 곡을 끝까지 틀기 때문). */
    static void tick(Minecraft mc) {
        Music want = now(mc);
        var mm = mc.getMusicManager();
        if (want != TITLE && mm.isPlayingMusic(TITLE)) mm.stopPlaying(TITLE);
        for (Music m : MADE.values()) if (m != want && m != TITLE && mm.isPlayingMusic(m)) mm.stopPlaying(m);
    }
}
