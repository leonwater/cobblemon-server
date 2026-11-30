package com.pokeserver.client;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.PokemonGuiUtilsKt;
import com.cobblemon.mod.common.client.gui.ProfileTransformType;
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState;
import com.cobblemon.mod.common.entity.PoseType;
import com.cobblemon.mod.common.pokemon.RenderablePokemon;
import com.cobblemon.mod.common.util.math.QuaternionUtilsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pokeserver.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 배틀 경기장 준비 화면 (서버 Arena.send의 JSON). 대전 화면 모양: 가운데 VS, 양옆 얼굴·이름·포켓몬 6칸(모델).
 *  4.3.0 순서: ① 신청한 사람이 VS 밑 6:6·6:3을 고름(그 전엔 포켓몬 칸이 잠김) → ② 둘 다 포켓몬을 누른 순서대로(번호) → ③ 확정하기 = 준비 완료.
 *  글자·번호·시간은 모두 자기 칸 안에서만 (넘치면 "…"). 화면이 좁으면 통째로 줄여 그림. */
public class ArenaScreen extends Screen {
    // 판 크기·자리 (판 왼쪽 위 기준)
    static final int W = 460, H = 128, PAD = 16, SLOT = 28, GAP = 4, NOTCH = 128, BTN_W = 110, BTN_H = 22;
    static final int HEAD = 34, SLOT_Y = 72, BAR_Y = H - 16, FMT_W = 40, FMT_H = 16, FMT_Y = 48;
    static final int ROW = 6 * SLOT + 5 * GAP;
    static final int BG = 0xE00E1424, EDGE = 0x50FFFFFF, LINE = 0x38FFFFFF, READY = 0xFF4CD07A, BAR = 0xFF7F8CFF, DIM = 0xFF6A7080;
    private JsonObject d;
    private final List<String> order = new ArrayList<>();
    private final Map<String, RenderablePokemon> mons = new HashMap<>();   // 칸 모델 (종·모습이 같으면 다시 안 만듦)
    private final Map<String, FloatingState> states = new HashMap<>();     // 칸마다 모델 움직임
    private int total = -1;   // 처음 받은 남은 시간 (막대 길이 기준)

    ArenaScreen(String json) {
        super(Component.literal("배틀 경기장"));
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
        total = Math.max(total, d.get("left").getAsInt());
    }

    /** 화면이 좁으면 줄여서 그림 (판 + 아래 버튼까지 다 보이게). */
    private float k() { return Math.min(1f, Math.min((width - 8) / (float) W, (height - 8) / (float) (H + 8 + BTN_H))); }
    private int x0() { return Math.round((width / k() - W) / 2); }
    private int y0() { return Math.round((height / k() - H - 8 - BTN_H) / 2); }
    private boolean host() { return d.get("host").getAsBoolean(); }
    private boolean six() { return d.get("six").getAsBoolean(); }
    private boolean picked() { return !d.has("picked") || d.get("picked").getAsBoolean(); }
    private int need() { return Math.min(d.get("need").getAsInt(), d.getAsJsonArray("mine").size()); }
    private boolean ready() { return d.get("ready").getAsBoolean(); }
    private static String name(JsonObject m) {
        return m.has("name") ? m.get("name").getAsString() : Component.translatable(m.get("key").getAsString()).getString();
    }
    private int slotX(boolean mine, int i) { return x0() + (mine ? PAD : W - PAD - ROW) + i * (SLOT + GAP); }
    private int slotY() { return y0() + SLOT_Y; }
    private int fmtX(boolean sixBtn) { return x0() + W / 2 + (sixBtn ? -FMT_W - 3 : 3); }
    private int fmtY() { return y0() + FMT_Y; }
    private int btnX() { return x0() + (W - BTN_W) / 2; }
    private int btnY() { return y0() + H + 8; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) { }   // 뒤 경기장이 그대로 보이게 (흐림 없음)

    @Override
    public void render(GuiGraphics g, int rmx, int rmy, float pt) {
        float k = k();
        int mx = Math.round(rmx / k), my = Math.round(rmy / k);
        g.pose().pushPose();
        g.pose().scale(k, k, 1);
        String tip = draw(g, mx, my, pt);
        g.pose().popPose();
        if (tip != null) g.renderTooltip(font, Theme.t(tip), rmx, rmy);
    }

    /** @return 마우스가 올라간 포켓몬 이름 (말풍선) */
    private String draw(GuiGraphics g, int mx, int my, float pt) {
        int x = x0(), y = y0(), cx = x + W / 2, dip = 10;
        // 파인 곳은 판을 덜 그림: 먼저 위 dip칸을 빼고 그린 뒤 양옆만 채움
        int n1 = cx - NOTCH / 2, n2 = cx + NOTCH / 2;
        g.fill(x, y + dip + 2, x + W, y + H - 2, BG);
        g.fill(x + 2, y + H - 2, x + W - 2, y + H, BG);
        g.fill(x, y + 2, n1 - dip, y + dip + 2, BG);
        g.fill(n2 + dip, y + 2, x + W, y + dip + 2, BG);
        g.fill(x + 2, y, n1 - dip, y + 2, BG);
        g.fill(n2 + dip, y, x + W - 2, y + 2, BG);
        for (int i = 0; i < dip; i++) {
            g.fill(n1 - dip + i, y + i + 1, n1 - dip + i + 1, y + dip + 2, BG);
            g.fill(n2 + dip - i - 1, y + i + 1, n2 + dip - i, y + dip + 2, BG);
        }
        outline(g, x, y, n1, n2, dip);
        // 양쪽 플레이어
        String tip = side(g, true, mx, my, pt);
        String t2 = side(g, false, mx, my, pt);
        if (tip == null) tip = t2;
        // VS
        g.pose().pushPose();
        g.pose().translate(cx, y + 17, 0);
        g.pose().scale(2.6f, 2.6f, 1);
        var vs = Theme.t("VS");
        g.drawString(font, vs, -font.width(vs) / 2, 0, Theme.TEXT, true);
        g.pose().popPose();
        // 형식 (신청한 사람만 누름. 고르기 전엔 반짝임)
        fmt(g, true, mx, my);
        fmt(g, false, mx, my);
        // 남은 시간: 막대 + 오른쪽 작은 칸 (칸 안에서 가운데)
        int left = d.get("left").getAsInt(), tw = 34, tx = x + W - PAD - tw, by = y + BAR_Y;
        int bx1 = x + PAD, bx2 = tx - 8;
        g.fill(bx1, by, bx2, by + 3, 0x40FFFFFF);
        g.fill(bx1, by, bx1 + Math.round((bx2 - bx1) * Mth.clamp(left / (float) Math.max(1, total), 0f, 1f)), by + 3, left <= 10 ? 0xFFE05050 : BAR);
        var sec = Theme.t(left + "초");
        g.drawString(font, sec, tx + (tw - font.width(sec)) / 2, by + 2 - font.lineHeight / 2, left <= 10 ? 0xFFFF6060 : left <= 20 ? Theme.GOLD : Theme.SUBTEXT, false);
        // 확정하기 (판 밖 아래)
        boolean ok = ready() || (picked() && order.size() == need() && need() > 0);
        int bx = btnX(), byy = btnY();
        boolean hov = ok && in(mx, my, bx, byy, BTN_W, BTN_H);
        Theme.panel(g, bx, byy, bx + BTN_W, byy + BTN_H, ready() ? 0xE02A6A44 : hov ? 0xF0686E7A : 0xE0505662, ok ? (ready() ? READY : 0xFF8A909C) : 0xFF3A3F48);
        var lb = Theme.t(ready() ? "확정 취소" : "확정하기");
        g.drawString(font, lb, bx + (BTN_W - font.width(lb)) / 2, byy + (BTN_H - font.lineHeight) / 2 + 1, ok ? Theme.TEXT : 0xFF8A8F99, false);
        return tip;
    }

    private void outline(GuiGraphics g, int x, int y, int n1, int n2, int dip) {
        g.fill(x + 2, y, n1 - dip, y + 1, EDGE);
        g.fill(n2 + dip, y, x + W - 2, y + 1, EDGE);
        for (int i = 0; i < dip; i++) {
            g.fill(n1 - dip + i, y + i + 1, n1 - dip + i + 1, y + i + 2, EDGE);
            g.fill(n2 + dip - i - 1, y + i + 1, n2 + dip - i, y + i + 2, EDGE);
        }
        g.fill(n1, y + dip + 1, n2, y + dip + 2, EDGE);
        g.fill(x + 2, y + H - 1, x + W - 2, y + H, EDGE);
        g.fill(x, y + 2, x + 1, y + H - 2, EDGE);
        g.fill(x + W - 1, y + 2, x + W, y + H - 2, EDGE);
        g.fill(x + 1, y + 1, x + 2, y + 2, EDGE);
        g.fill(x + W - 2, y + 1, x + W - 1, y + 2, EDGE);
        g.fill(x + 1, y + H - 2, x + 2, y + H - 1, EDGE);
        g.fill(x + W - 2, y + H - 2, x + W - 1, y + H - 1, EDGE);
    }

    /** 한쪽: 얼굴·이름·준비 완료·포켓몬 6칸. @return 마우스가 올라간 포켓몬 이름 */
    private String side(GuiGraphics g, boolean mine, int mx, int my, float pt) {
        int x = x0(), y = y0();
        int hx = mine ? x + PAD : x + W - PAD - HEAD, hy = y + 14;
        // 얼굴 (밝은 테두리 네모)
        g.fill(hx - 1, hy - 1, hx + HEAD + 1, hy + HEAD + 1, 0xFFE8ECF4);
        var mc = Minecraft.getInstance();
        var skin = mine && mc.player != null ? mc.getSkinManager().getInsecureSkin(mc.player.getGameProfile()).texture() : null;
        if (!mine && mc.getConnection() != null) {
            var info = mc.getConnection().getPlayerInfo(UUID.fromString(d.get("oppId").getAsString()));
            if (info != null) skin = info.getSkin().texture();
        }
        if (skin != null) PlayerFaceRenderer.draw(g, skin, hx, hy, HEAD);
        // 이름 (크게, 판 가운데 VS 칸 전까지만) + 준비 완료 (이름 밑)
        float ns = 1.4f;
        int room = W / 2 - NOTCH / 2 - PAD - HEAD - 10;   // 이름이 쓸 수 있는 폭
        String nm = Theme.fit(font, d.get(mine ? "me" : "opp").getAsString(), Math.round(room / ns));
        int nw = Math.round(font.width(Theme.t(nm)) * ns), nx = mine ? hx + HEAD + 8 : hx - 8 - nw;
        g.pose().pushPose();
        g.pose().translate(nx, hy + 3, 0);
        g.pose().scale(ns, ns, 1);
        g.drawString(font, Theme.t(nm), 0, 0, Theme.TEXT, true);
        g.pose().popPose();
        boolean rd = d.get(mine ? "ready" : "oppReady").getAsBoolean();
        if (rd) {
            var r = Theme.t("준비 완료");
            int rw = font.width(r) + 10, rh = font.lineHeight + 5, rx = mine ? hx + HEAD + 8 : hx - 8 - rw, ry = hy + HEAD - rh;
            Theme.panel(g, rx, ry, rx + rw, ry + rh, 0xE01E5A36, READY);
            g.drawString(font, r, rx + 5, ry + 3, Theme.TEXT, false);
        }
        int lx = slotX(mine, 0);
        g.fill(lx, y + SLOT_Y - 8, lx + ROW, y + SLOT_Y - 7, LINE);
        // 포켓몬 칸
        JsonArray team = d.getAsJsonArray(mine ? "mine" : "theirs");
        boolean locked = !picked();
        String tip = null;
        for (int i = 0; i < 6; i++) {
            int sx = slotX(mine, i), sy = slotY();
            JsonObject m = i < team.size() ? team.get(i).getAsJsonObject() : null;
            int no = m != null && mine ? order.indexOf(m.get("id").getAsString()) : -1;
            boolean hov = m != null && in(mx, my, sx, sy, SLOT, SLOT);
            boolean pick = mine && !locked && !ready() && m != null;
            boolean full = mine && no < 0 && order.size() >= need();
            int border = rd ? READY : no >= 0 ? Theme.GOLD : hov && pick ? 0xFFE8ECF4 : 0x60FFFFFF;
            Theme.panel(g, sx, sy, sx + SLOT, sy + SLOT, hov && pick ? 0x50FFFFFF : 0x24FFFFFF, border);
            if (m == null) continue;
            mon(g, m, sx, sy, pt, locked || (full && !rd));
            if (no >= 0) badge(g, sx, sy, no + 1);
            if (hov) tip = name(m);
        }
        return tip;
    }

    /** 나가는 순서 번호: 칸 왼쪽 위 안쪽, 모델보다 앞에. */
    private void badge(GuiGraphics g, int sx, int sy, int n) {
        var t = Theme.t(String.valueOf(n));
        int bw = Math.max(10, font.width(t) + 4), bh = 10;
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(sx + 2, sy + 2, sx + 2 + bw, sy + 2 + bh, Theme.GOLD);
        g.drawString(font, t, sx + 2 + (bw - font.width(t)) / 2, sy + 2 + (bh - font.lineHeight) / 2 + 1, 0xFF101319, false);
        g.pose().popPose();
    }

    /** 포켓몬 모델을 칸 안에 (Cobblemon PC 칸과 같은 방식, 칸 밖은 잘라냄). */
    private void mon(GuiGraphics g, JsonObject m, int sx, int sy, float pt, boolean dim) {
        String key = m.has("id") ? m.get("id").getAsString() : m.get("species").getAsString() + sx;
        var rp = mons.computeIfAbsent(key + m.get("species").getAsString() + m.get("aspects"), kk -> {
            var sp = PokemonSpecies.getByIdentifier(ResourceLocation.parse(m.get("species").getAsString()));
            if (sp == null) return null;
            var asp = new HashSet<String>();
            if (m.has("aspects")) m.getAsJsonArray("aspects").forEach(e -> asp.add(e.getAsString()));
            return new RenderablePokemon(sp, asp, ItemStack.EMPTY);
        });
        if (rp == null) return;
        var st = states.computeIfAbsent(key, kk -> new FloatingState());
        float k = k();
        g.enableScissor(Math.round((sx + 1) * k), Math.round((sy + 1) * k), Math.round((sx + SLOT - 1) * k), Math.round((sy + SLOT - 1) * k));
        g.pose().pushPose();
        g.pose().translate(sx + SLOT / 2f, sy + 2, 0);
        g.pose().scale(2.8f, 2.8f, 1);
        float c = dim ? 0.4f : 1f;   // 형식 고르기 전·다 고른 뒤 나머지는 어둡게
        PokemonGuiUtilsKt.drawProfilePokemon(rp, g.pose(),
                QuaternionUtilsKt.fromEulerXYZDegrees(new Quaternionf(), new Vector3f(13f, 35f, 0f)), PoseType.PROFILE, st, pt, 4.5f,
                ProfileTransformType.PROFILE, false, c, c, c, 1f, 0f, 0f, 13);   // Cobblemon PC 칸과 같은 값 (기본값)
        g.pose().popPose();
        g.disableScissor();
    }

    private void fmt(GuiGraphics g, boolean sixBtn, int mx, int my) {
        int bx = fmtX(sixBtn), by = fmtY();
        boolean on = picked() && six() == sixBtn, hov = host() && in(mx, my, bx, by, FMT_W, FMT_H);
        boolean glow = host() && !picked();   // 아직 안 고름: 신청한 사람에게 반짝여서 알려 줌
        int edge = on ? BAR : glow ? Theme.mix(0xFF4A5366, 0xFFE8ECF4, 0.5f + 0.5f * Mth.sin((System.currentTimeMillis() % 1200) / 1200f * Mth.TWO_PI))
                : hov ? 0xFFE8ECF4 : host() ? 0xFF4A5366 : 0x604A5366;
        Theme.panel(g, bx, by, bx + FMT_W, by + FMT_H, on ? 0xE03A4A8A : hov ? 0xF0343A47 : 0xC0202636, edge);
        var t = Theme.t(sixBtn ? "6 : 6" : "6 : 3");
        g.drawString(font, t, bx + (FMT_W - font.width(t)) / 2, by + (FMT_H - font.lineHeight) / 2 + 1, on || host() ? Theme.TEXT : DIM, false);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    @Override
    public boolean mouseClicked(double rmx, double rmy, int button) {
        double mx = rmx / k(), my = rmy / k();
        String act = null;
        if (host() && in(mx, my, fmtX(true), fmtY(), FMT_W, FMT_H)) act = "six:1";
        else if (host() && in(mx, my, fmtX(false), fmtY(), FMT_W, FMT_H)) act = "six:0";
        else if (in(mx, my, btnX(), btnY(), BTN_W, BTN_H) && (ready() || (picked() && order.size() == need()))) act = "ready:" + (ready() ? 0 : 1);
        else if (picked() && !ready()) {
            JsonArray mine = d.getAsJsonArray("mine");
            for (int i = 0; i < mine.size(); i++) {
                if (!in(mx, my, slotX(true, i), slotY(), SLOT, SLOT)) continue;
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
