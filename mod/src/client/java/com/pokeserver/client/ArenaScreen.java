package com.pokeserver.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pokeserver.Net;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** 4.0.0 배틀 경기장 준비 화면 (서버 Arena.send의 JSON): 형식(6:6·6:3, 신청한 사람만), 내 포켓몬을 누른 순서 = 나가는 순서(1번이 선봉),
 *  상대 파티 미리 보기, 준비 완료·나가기. 기존 UI처럼 어두운 반투명 패널·갈무리 글꼴, 긴 이름은 "…". */
public class ArenaScreen extends Screen {
    static final int W = 340, H = 250, ROW = 20;
    private JsonObject d;
    private final List<String> order = new ArrayList<>();

    ArenaScreen(String json) {
        super(Component.literal("배틀 경기장 준비"));
        update(json);
    }

    /** 서버가 보낸 새 상태 (빈 글이면 닫기). */
    static void receive(String json) {
        var mc = Minecraft.getInstance();
        if (json.isEmpty()) { if (mc.screen instanceof ArenaScreen) mc.setScreen(null); return; }
        if (mc.screen instanceof ArenaScreen s) s.update(json); else mc.setScreen(new ArenaScreen(json));
    }

    void update(String json) {
        d = JsonParser.parseString(json).getAsJsonObject();
        order.clear();
        d.getAsJsonArray("order").forEach(e -> order.add(e.getAsString()));
    }

    /** 좁은 화면이면 패널을 줄여서 그림 (넘치지 않게). */
    private float k() { return Math.min(1f, Math.min((width - 8) / (float) W, (height - 8) / (float) H)); }
    private int vw() { return Math.round(width / k()); }
    private int vh() { return Math.round(height / k()); }
    private int x0() { return (vw() - W) / 2; }
    private int y0() { return (vh() - H) / 2; }
    private static String name(JsonObject m) {
        return m.has("name") ? m.get("name").getAsString() : Component.translatable(m.get("key").getAsString()).getString();
    }
    private boolean host() { return d.get("host").getAsBoolean(); }
    private boolean six() { return d.get("six").getAsBoolean(); }
    private int need() { return Math.min(d.get("need").getAsInt(), d.getAsJsonArray("mine").size()); }
    private boolean ready() { return d.get("ready").getAsBoolean(); }

    @Override
    public void renderBackground(GuiGraphics g, int rmx, int rmy, float pt) {
        super.renderBackground(g, rmx, rmy, pt);
        float k = k();
        int mx = Math.round(rmx / k), my = Math.round(rmy / k);
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        draw(g, mx, my);
        g.pose().popPose();
    }

    private void draw(GuiGraphics g, int mx, int my) {
        int x = x0(), y = y0();
        Theme.panel(g, x, y, x + W, y + H, Theme.PANEL, Theme.ACCENT);
        g.fill(x, y, x + W, y + 20, Theme.TILE);
        g.drawString(font, Theme.t("배틀 경기장 준비"), x + 8, y + 6, Theme.TEXT, false);
        var left = Theme.t("남은 시간 " + d.get("left").getAsInt() + "초");
        g.drawString(font, left, x + W - 8 - font.width(left), y + 6, Theme.SUBTEXT, false);
        // 형식
        g.drawString(font, Theme.t("형식"), x + 10, y + 30, Theme.SUBTEXT, false);
        btn(g, x + 44, y + 25, 64, 18, "6 : 6", host(), six(), mx, my);
        btn(g, x + 112, y + 25, 64, 18, "6 : 3", host(), !six(), mx, my);
        g.drawString(font, Theme.t(host() ? "신청한 내가 정해요" : "신청한 상대가 정해요"), x + 184, y + 30, Theme.SUBTEXT, false);
        // 내 파티 (누른 순서 = 나가는 순서)
        int cy = y + 52, half = (W - 30) / 2;
        g.drawString(font, Theme.t(Theme.fit(font, "나: " + d.get("me").getAsString(), half - 4)), x + 10, cy, Theme.GOLD, false);
        g.drawString(font, Theme.t(Theme.fit(font, "상대: " + d.get("opp").getAsString(), half - 4)), x + 20 + half, cy, Theme.GOLD, false);
        JsonArray mine = d.getAsJsonArray("mine"), theirs = d.getAsJsonArray("theirs");
        for (int i = 0; i < 6; i++) {
            int ry = cy + 14 + i * ROW;
            if (i < mine.size()) {
                var m = mine.get(i).getAsJsonObject();
                int k = order.indexOf(m.get("id").getAsString());
                boolean hov = in(mx, my, x + 10, ry, half, ROW - 2);
                Theme.panel(g, x + 10, ry, x + 10 + half, ry + ROW - 2, k >= 0 ? Theme.SELECT : hov ? Theme.TILE_HOVER : Theme.TILE, k >= 0 || hov ? Theme.ACCENT : Theme.BORDER);
                if (k >= 0) g.drawString(font, Theme.t(String.valueOf(k + 1)), x + 16, ry + 5, Theme.GOLD, false);
                g.drawString(font, Theme.t(Theme.fit(font, name(m) + "  Lv." + m.get("lv").getAsInt(), half - 30)), x + 30, ry + 5, Theme.TEXT, false);
            }
            if (i < theirs.size()) {
                var m = theirs.get(i).getAsJsonObject();
                Theme.panel(g, x + 20 + half, ry, x + 20 + 2 * half, ry + ROW - 2, Theme.TILE, Theme.BORDER);
                g.drawString(font, Theme.t(Theme.fit(font, name(m) + "  Lv." + m.get("lv").getAsInt(), half - 12)), x + 26 + half, ry + 5, Theme.SUBTEXT, false);
            }
        }
        int by = cy + 14 + 6 * ROW + 2;
        g.drawString(font, Theme.t(Theme.fit(font, "누른 순서대로 출전 (1번이 선봉) · " + order.size() + " / " + need() + "마리", W - 20)), x + 10, by, Theme.SUBTEXT, false);
        g.drawString(font, Theme.t(Theme.fit(font, "배틀 중엔 모두 레벨 50, 끝나면 원래대로", W - 20)), x + 10, by + 12, Theme.SUBTEXT, false);
        var opp = Theme.t(d.get("oppReady").getAsBoolean() ? "상대 준비 완료" : "상대 고르는 중…");
        g.drawString(font, opp, x + 10, by + 24, d.get("oppReady").getAsBoolean() ? Theme.GOLD : Theme.SUBTEXT, false);
        boolean ok = order.size() == need() && need() > 0;
        btn(g, x + 10, y + H - 26, 150, 20, ready() ? "준비 취소" : "준비 완료", ok || ready(), ready(), mx, my);
        btn(g, x + W - 110, y + H - 26, 100, 20, "나가기", true, false, mx, my);
    }

    private void btn(GuiGraphics g, int x, int y, int w, int h, String label, boolean enabled, boolean on, int mx, int my) {
        boolean hov = enabled && in(mx, my, x, y, w, h);
        Theme.panel(g, x, y, x + w, y + h, on ? Theme.SELECT : hov ? Theme.TILE_HOVER : Theme.TILE, enabled ? (on || hov ? Theme.ACCENT : Theme.BORDER) : 0x604A5366);
        var t = Theme.t(label);
        g.drawString(font, t, x + (w - font.width(t)) / 2, y + (h - 8) / 2 + 1, enabled ? Theme.TEXT : 0xFF6A7080, false);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    @Override
    public boolean mouseClicked(double rmx, double rmy, int button) {
        double mx = rmx / k(), my = rmy / k();
        int x = x0(), y = y0(), half = (W - 30) / 2, cy = y + 52;
        String act = null;
        if (host() && in(mx, my, x + 44, y + 25, 64, 18)) act = "six:1";
        else if (host() && in(mx, my, x + 112, y + 25, 64, 18)) act = "six:0";
        else if (in(mx, my, x + 10, y + H - 26, 150, 20) && (ready() || order.size() == need())) act = "ready:" + (ready() ? 0 : 1);
        else if (in(mx, my, x + W - 110, y + H - 26, 100, 20)) act = "cancel";
        else {
            JsonArray mine = d.getAsJsonArray("mine");
            for (int i = 0; i < mine.size(); i++) {
                if (!in(mx, my, x + 10, cy + 14 + i * ROW, half, ROW - 2)) continue;
                String id = mine.get(i).getAsJsonObject().get("id").getAsString();
                if (!order.remove(id) && order.size() < need()) order.add(id);   // 누르면 다음 순서, 다시 누르면 빠짐
                act = "order:" + String.join(",", order);
            }
        }
        if (act == null) return super.mouseClicked(rmx, rmy, button);
        ClientPlayNetworking.send(new Net.ArenaAction(act));
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1f));
        return true;
    }

    @Override
    public void onClose() {
        ClientPlayNetworking.send(new Net.ArenaAction("cancel"));   // ESC = 나가기 (서버가 두 사람 화면을 닫음)
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
