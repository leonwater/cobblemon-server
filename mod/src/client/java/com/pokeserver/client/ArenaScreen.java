package com.pokeserver.client;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.PokemonGuiUtilsKt;
import com.cobblemon.mod.common.client.gui.ProfileTransformType;
import com.cobblemon.mod.common.entity.PoseType;
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState;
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
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 배틀 경기장 준비 화면 (서버 Arena.send의 JSON). 4.2.0 대전 화면 모양: 가운데 VS, 양옆 얼굴·이름·포켓몬 6칸,
 *  VS 밑 6:6·6:3(신청한 사람만 고름), 아래 남은 시간 막대, 밑에 확정하기. 내 포켓몬을 누른 순서 = 나가는 순서(번호), 확정하면 "준비 완료". */
public class ArenaScreen extends Screen {
    static final int W = 400, H = 104, SLOT = 22, GAP = 3, NOTCH = 120;
    static final int BG = 0xD80E1424, LINE = 0x40FFFFFF, READY = 0xFF4CD07A, BAR = 0xFF7F8CFF;
    private JsonObject d;
    private final List<String> order = new ArrayList<>();
    private final Map<String, FloatingState> states = new HashMap<>();   // 칸마다 모델 움직임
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

    /** 좁은 화면이면 줄여서 그림 (넘치지 않게). 아래 확정 버튼까지 포함. */
    private float k() { return Math.min(1f, Math.min((width - 8) / (float) W, (height - 8) / (float) (H + 30))); }
    private int x0() { return Math.round((width / k() - W) / 2); }
    private int y0() { return Math.round((height / k() - H - 30) / 2); }
    private boolean host() { return d.get("host").getAsBoolean(); }
    private boolean six() { return d.get("six").getAsBoolean(); }
    private int need() { return Math.min(d.get("need").getAsInt(), d.getAsJsonArray("mine").size()); }
    private boolean ready() { return d.get("ready").getAsBoolean(); }
    private static String name(JsonObject m) {
        return m.has("name") ? m.get("name").getAsString() : Component.translatable(m.get("key").getAsString()).getString();
    }
    // 칸 위치: 왼쪽(나) 12부터, 오른쪽(상대) W-12에서 끝
    private int slotX(boolean mine, int i) { int row = 6 * SLOT + 5 * GAP; return x0() + (mine ? 12 : W - 12 - row) + i * (SLOT + GAP); }
    private int slotY() { return y0() + 56; }
    private int fmtX(boolean sixBtn) { return x0() + W / 2 + (sixBtn ? -33 : 3); }
    private int fmtY() { return y0() + 54; }
    private int btnX() { return x0() + W / 2 - 45; }
    private int btnY() { return y0() + H + 8; }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) { }   // 사진처럼 뒤 경기장이 그대로 보이게 (흐림 없음)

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
        int x = x0(), y = y0(), cx = x + W / 2;
        // 바탕: 위 가운데가 파인 판
        int n1 = cx - NOTCH / 2, n2 = cx + NOTCH / 2;
        g.fill(x + 2, y, n1 - 6, y + 10, BG);
        g.fill(n2 + 6, y, x + W - 2, y + 10, BG);
        for (int i = 0; i < 6; i++) {   // 파인 곳 양쪽 비탈
            g.fill(n1 - 6 + i, y + i * 10 / 6, n1 - 5 + i, y + 10, BG);
            g.fill(n2 + 5 - i, y + i * 10 / 6, n2 + 6 - i, y + 10, BG);
        }
        g.fill(x, y + 2, x + 2, y + H - 2, BG);
        g.fill(x + W - 2, y + 2, x + W, y + H - 2, BG);
        g.fill(x + 2, y + 10, x + W - 2, y + H, BG);
        g.fill(x, y + 10, x + 2, y + H - 2, BG);
        // 양쪽 플레이어
        String tip = side(g, true, mx, my, pt);
        String t2 = side(g, false, mx, my, pt);
        if (tip == null) tip = t2;
        // 가운데 VS + 형식 (신청한 사람만 누름)
        g.pose().pushPose();
        g.pose().translate(cx, y + 18, 0);
        g.pose().scale(3f, 3f, 1);
        var vs = Theme.t("VS");
        g.drawString(font, vs, -font.width(vs) / 2, 0, Theme.TEXT, true);
        g.pose().popPose();
        fmt(g, true, mx, my);
        fmt(g, false, mx, my);
        // 남은 시간 막대 (가운데 글 대신 아래로)
        int left = d.get("left").getAsInt(), bx1 = x + 12, bx2 = x + W - 50, by = y + H - 12;
        g.fill(bx1, by, bx2, by + 3, 0x50FFFFFF);
        g.fill(bx1, by, bx1 + Math.round((bx2 - bx1) * Math.min(1f, left / (float) Math.max(1, total))), by + 3, BAR);
        var sec = Theme.t(left + "초");
        g.drawString(font, sec, x + W - 12 - font.width(sec), by - 2, left <= 10 ? 0xFFFF6060 : Theme.SUBTEXT, false);
        // 확정하기
        boolean ok = ready() || (order.size() == need() && need() > 0);
        int bx = btnX(), byy = btnY();
        boolean hov = ok && in(mx, my, bx, byy, 90, 20);
        Theme.panel(g, bx, byy, bx + 90, byy + 20, ready() ? 0xE02A6A44 : hov ? 0xF0686E7A : 0xE0505662, ok ? 0xFF8A909C : 0xFF3A3F48);
        var lb = Theme.t(ready() ? "확정 취소" : "확정하기");
        g.drawString(font, lb, bx + (90 - font.width(lb)) / 2, byy + 7, ok ? Theme.TEXT : 0xFF8A8F99, false);
        return tip;
    }

    /** 한쪽: 얼굴·이름·준비 완료·포켓몬 6칸. @return 마우스가 올라간 포켓몬 이름 */
    private String side(GuiGraphics g, boolean mine, int mx, int my, float pt) {
        int x = x0(), y = y0();
        int hx = mine ? x + 12 : x + W - 12 - 30, hy = y + 12;
        // 얼굴 (테두리 있는 네모)
        g.fill(hx - 1, hy - 1, hx + 31, hy + 31, 0xFFE8ECF4);
        var mc = Minecraft.getInstance();
        var skin = mine && mc.player != null ? mc.getSkinManager().getInsecureSkin(mc.player.getGameProfile()).texture() : null;
        if (!mine && mc.getConnection() != null) {
            var info = mc.getConnection().getPlayerInfo(UUID.fromString(d.get("oppId").getAsString()));
            if (info != null) skin = info.getSkin().texture();
        }
        if (skin != null) PlayerFaceRenderer.draw(g, skin, hx, hy, 30);
        // 이름 (조금 크게) + 준비 완료
        String nm = Theme.fit(font, d.get(mine ? "me" : "opp").getAsString(), 110);
        int nw = Math.round(font.width(Theme.t(nm)) * 1.3f), nx = mine ? hx + 38 : hx - 8 - nw;
        g.pose().pushPose();
        g.pose().translate(nx, hy + 10, 0);
        g.pose().scale(1.3f, 1.3f, 1);
        g.drawString(font, Theme.t(nm), 0, 0, Theme.TEXT, true);
        g.pose().popPose();
        boolean rd = d.get(mine ? "ready" : "oppReady").getAsBoolean();
        if (rd) {
            var r = Theme.t("준비 완료");
            int rw = font.width(r) + 8, rx = mine ? nx + nw + 6 : nx - 6 - rw;
            Theme.panel(g, rx, hy + 8, rx + rw, hy + 22, 0xE01E5A36, READY);
            g.drawString(font, r, rx + 4, hy + 11, Theme.TEXT, false);
        }
        int row = 6 * SLOT + 5 * GAP, lx = slotX(mine, 0);
        g.fill(lx, y + 49, lx + row, y + 50, LINE);
        // 포켓몬 칸
        JsonArray team = d.getAsJsonArray(mine ? "mine" : "theirs");
        String tip = null;
        for (int i = 0; i < 6; i++) {
            int sx = slotX(mine, i), sy = slotY();
            JsonObject m = i < team.size() ? team.get(i).getAsJsonObject() : null;
            int no = m != null && mine ? order.indexOf(m.get("id").getAsString()) : -1;
            boolean hov = m != null && in(mx, my, sx, sy, SLOT, SLOT);
            boolean full = mine && no < 0 && order.size() >= need();
            int border = rd ? READY : no >= 0 ? Theme.GOLD : hov && mine ? 0xFFE8ECF4 : 0x70FFFFFF;
            Theme.panel(g, sx, sy, sx + SLOT, sy + SLOT, hov && mine ? 0x50FFFFFF : 0x28FFFFFF, border);
            if (m == null) continue;
            mon(g, m, sx, sy, pt, full && !rd);
            if (no >= 0) {   // 나가는 순서
                g.fill(sx + 1, sy + 1, sx + 9, sy + 10, 0xE0101319);
                g.drawString(font, Theme.t(String.valueOf(no + 1)), sx + 3, sy + 2, Theme.GOLD, false);
            }
            if (hov) tip = name(m);
        }
        return tip;
    }

    /** 포켓몬 모델을 칸 안에 (Cobblemon PC 칸과 같은 방식). */
    private void mon(GuiGraphics g, JsonObject m, int sx, int sy, float pt, boolean dim) {
        var sp = PokemonSpecies.getByIdentifier(ResourceLocation.parse(m.get("species").getAsString()));
        if (sp == null) return;
        var asp = new HashSet<String>();
        if (m.has("aspects")) m.getAsJsonArray("aspects").forEach(e -> asp.add(e.getAsString()));
        String key = m.has("id") ? m.get("id").getAsString() : m.get("species").getAsString() + sx;
        var st = states.computeIfAbsent(key, k -> new FloatingState());
        float k = k();
        g.enableScissor(Math.round(sx * k), Math.round(sy * k), Math.round((sx + SLOT) * k), Math.round((sy + SLOT) * k));
        g.pose().pushPose();
        g.pose().translate(sx + SLOT / 2f, sy + 1, 0);
        g.pose().scale(2.2f, 2.2f, 1);
        float c = dim ? 0.45f : 1f;   // 6:3에서 이미 다 고르면 나머지는 어둡게
        PokemonGuiUtilsKt.drawProfilePokemon(new RenderablePokemon(sp, asp, ItemStack.EMPTY), g.pose(),
                QuaternionUtilsKt.fromEulerXYZDegrees(new Quaternionf(), new Vector3f(13f, 35f, 0f)), PoseType.PROFILE, st, pt, 4.5f,
                ProfileTransformType.PROFILE, false, c, c, c, 1f, 0f, 0f, 13);   // Cobblemon PC 칸과 같은 값 (기본값)
        g.pose().popPose();
        g.disableScissor();
    }

    private void fmt(GuiGraphics g, boolean sixBtn, int mx, int my) {
        int bx = fmtX(sixBtn), by = fmtY();
        boolean on = six() == sixBtn, hov = host() && in(mx, my, bx, by, 30, 14);
        Theme.panel(g, bx, by, bx + 30, by + 14, on ? 0xE03A4A8A : hov ? 0xF0343A47 : 0xB0202636, on ? BAR : host() ? 0xFF4A5366 : 0x604A5366);
        var t = Theme.t(sixBtn ? "6:6" : "6:3");
        g.drawString(font, t, bx + (30 - font.width(t)) / 2, by + 4, on || host() ? Theme.TEXT : 0xFF6A7080, false);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    @Override
    public boolean mouseClicked(double rmx, double rmy, int button) {
        double mx = rmx / k(), my = rmy / k();
        String act = null;
        if (host() && in(mx, my, fmtX(true), fmtY(), 30, 14)) act = "six:1";
        else if (host() && in(mx, my, fmtX(false), fmtY(), 30, 14)) act = "six:0";
        else if (in(mx, my, btnX(), btnY(), 90, 20) && (ready() || order.size() == need())) act = "ready:" + (ready() ? 0 : 1);
        else if (!ready()) {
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
