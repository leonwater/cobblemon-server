package com.pokeserver.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pokeserver.Net;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** 4.28.0 세대 트레이너 안내원 화면 = 체육관 화면(GymScreen)과 같은 구성: 1~9세대가 지그재그 길로 이어지고(칸 = 그 세대 주인공 얼굴),
 *  아래 정보창 왼쪽에 주인공·레벨·상태, 오른쪽에 다음 3·6·9명 보상 + 도전 버튼. 색도 같음 (이김 초록, 도전 가능 하늘색, 도전 중 주황, 잠김 어둡게). */
public class GenScreen extends Screen {
    static final int W = GymScreen.W, H = GymScreen.H, NODE = GymScreen.NODE, STEP = 51, BH = GymScreen.BH, RX = GymScreen.RX;
    static final int DONE = GymScreen.DONE, OPEN = GymScreen.OPEN, BUSY = GymScreen.BUSY, LOCKED = GymScreen.LOCKED, DIM = GymScreen.DIM;

    private final List<JsonObject> gens = new ArrayList<>(), rewards = new ArrayList<>();
    private final Theme.Anim anim = new Theme.Anim();
    private int sel, shaking = -1;
    private long pressedAt, shakeAt, popupAt = -10_000;
    private String popup = "";

    public GenScreen(String json) {
        super(Component.literal("세대 트레이너"));
        JsonObject o = JsonParser.parseString(json).getAsJsonObject();
        if (o.has("trainers")) o.getAsJsonArray("trainers").forEach(e -> gens.add(e.getAsJsonObject()));
        if (o.has("rewards")) o.getAsJsonArray("rewards").forEach(e -> rewards.add(e.getAsJsonObject()));
        for (int k = gens.size() - 1; k >= 0; k--) if ("open".equals(status(k))) sel = k;   // 처음엔 아직 안 이긴 가장 앞 세대
    }

    private int x0() { return (width - W) / 2; }
    private int y0() { return Math.max(4, (height - H) / 2); }
    private int cx(int k) { return x0() + 31 + k * STEP; }
    private int cy(int k) { int ry = y0() + 36; return k % 2 == 0 ? ry + 68 : ry + 30; }   // 홀수 세대는 아래, 짝수 세대는 위
    private int py() { return y0() + 138; }
    private int btnX() { return x0() + 12 + RX; }
    private int btnW() { return W - 24 - RX - 12; }
    private int btnY() { return py() + 58; }
    private String status(int k) { return gens.get(k).get("status").getAsString(); }
    private String busyBy(int k) { return gens.get(k).get("busy").getAsString(); }
    private boolean busy(int k) { return !"locked".equals(status(k)) && !busyBy(k).isEmpty(); }
    private int color(int k) { return busy(k) ? BUSY : switch (status(k)) { case "cleared" -> DONE; case "open" -> OPEN; default -> LOCKED; }; }
    private boolean onNode(double mx, double my, int k) { return Math.abs(mx - cx(k)) <= NODE / 2 && Math.abs(my - cy(k)) <= NODE / 2; }
    private static boolean in(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    private static float pulse() { return (float) (Math.sin(System.currentTimeMillis() / 300.0) * 0.5 + 0.5); }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        anim.frame();
        g.fill(0, 0, width, height, Theme.PANEL);
        int x = x0(), y = y0(), n = gens.size();
        Theme.panel(g, x, y, x + W, y + H, 0xEC141720, Theme.BORDER);
        Component title = Theme.t("세대 트레이너");
        int tw = Math.round(font.width(title) * 1.3f) + 40, tx = x + (W - tw) / 2;
        Theme.panel(g, tx, y + 5, tx + tw, y + 27, 0xF01C2029, Theme.ACCENT);
        g.pose().pushPose();
        g.pose().translate(tx + 20, y + 10, 0);
        g.pose().scale(1.3f, 1.3f, 1);
        g.drawString(font, title, 0, 0, Theme.TEXT, true);
        g.pose().popPose();
        long wins = gens.stream().filter(o -> "cleared".equals(o.get("status").getAsString())).count();
        Component wc = Theme.t("승리 " + wins + " / 9");
        int ww = font.width(wc) + 20;
        Theme.panel(g, x + W - 12 - ww, y + 8, x + W - 12, y + 25, 0xE0201C10, Theme.GOLD);
        g.drawString(font, wc, x + W - 2 - ww, y + 13, Theme.GOLD, false);
        for (int k = 0; k + 1 < n; k++) line(g, cx(k), cy(k), cx(k + 1), cy(k + 1), "locked".equals(status(k + 1)) ? 0xFF3A4152 : color(k + 1), "locked".equals(status(k + 1)));
        for (int k = 0; k < n; k++) node(g, k, anim.to(k, onNode(mx, my, k)));
        if (!gens.isEmpty()) detail(g, sel, anim.to("btn", in(mx, my, btnX(), btnY(), btnW(), BH)));
        popup(g);
    }

    private static void line(GuiGraphics g, int x1, int y1, int x2, int y2, int c, boolean dashed) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i <= steps; i++) {
            if (dashed && (i / 3) % 2 == 1) continue;
            int x = x1 + (x2 - x1) * i / Math.max(1, steps), y = y1 + (y2 - y1) * i / Math.max(1, steps);
            g.fill(x - 1, y - 1, x + 1, y + 1, c);
        }
    }

    private static void lock(GuiGraphics g, int cx, int y, int c) {
        g.renderOutline(cx - 2, y, 5, 4, c);
        g.fill(cx - 3, y + 3, cx + 4, y + 8, c);
        g.fill(cx, y + 5, cx + 1, y + 7, 0xFF101319);
    }

    /** 세대 칸: "N세대"(위), 주인공 얼굴(잠기면 그림자만), 상태 글자(아래). 고른 칸은 흰 테두리, 도전 가능하면 하늘색으로 빛남. */
    private void node(GuiGraphics g, int k, float h) {
        JsonObject o = gens.get(k);
        boolean locked = "locked".equals(status(k)), cleared = "cleared".equals(status(k)), now = "open".equals(status(k)) && !busy(k);
        int c = color(k), x = cx(k) - NODE / 2, y = cy(k) - NODE / 2 - Math.round(h * 2);
        g.drawCenteredString(font, Theme.t(o.get("gen").getAsString()), cx(k), y - 12, locked ? DIM : c);
        if (now) for (int r = 1; r <= 3; r++)
            g.renderOutline(x - r, y - r, NODE + 2 * r, NODE + 2 * r, Math.round((0x70 - r * 0x18) * pulse()) << 24 | (OPEN & 0xFFFFFF));
        Theme.panel(g, x, y, x + NODE, y + NODE, locked ? 0xE0101319 : cleared ? 0xE0142014 : Theme.mix(0xE0102A33, 0xF0183844, h), c);
        if (k == sel) g.renderOutline(x - 2, y - 2, NODE + 4, NODE + 4, 0xFFE8ECF4);
        if (o.has("skin")) {
            var skin = ResourceLocation.fromNamespaceAndPath("rctmod", "textures/trainers/single/" + o.get("skin").getAsString() + ".png");
            if (locked) g.setColor(0.1f, 0.11f, 0.14f, 1f);
            g.blit(skin, x + 7, y + 7, 16, 16, 8, 8, 8, 8, 64, 64);
            g.blit(skin, x + 7, y + 7, 16, 16, 40, 8, 8, 8, 64, 64);
            g.setColor(1f, 1f, 1f, 1f);
        }
        int by = y + NODE + 7;
        if (cleared) {
            g.fill(x + NODE - 8, y + NODE - 8, x + NODE + 1, y + NODE + 1, 0xFF101319);
            g.drawString(font, Theme.t("✔"), x + NODE - 7, y + NODE - 8, DONE, false);
        }
        if (locked) lock(g, cx(k), by, DIM);
        else tag(g, busy(k) ? "도전 중" : cleared ? o.get("name").getAsString() : "도전 가능", cx(k), by, cleared && !busy(k) ? Theme.SUBTEXT : c);
    }

    private void tag(GuiGraphics g, String s, int cx, int y, int c) {
        int w = font.width(Theme.t(s));
        g.fill(cx - w / 2 - 3, y - 2, cx + w / 2 + 3, y + 10, 0xE0141720);
        g.drawCenteredString(font, Theme.t(s), cx, y, c);
    }

    /** 아래 정보창: 왼쪽 주인공·레벨·상태, 오른쪽 다음 보상(처음 이긴 세대 3·6·9명) + 도전 버튼. */
    private void detail(GuiGraphics g, int k, float h) {
        JsonObject o = gens.get(k);
        boolean locked = "locked".equals(status(k)), cleared = "cleared".equals(status(k));
        int px = x0() + 12, py = py(), pw = W - 24, ph = 96, rx = px + RX, rw = btnW();
        Theme.panel(g, px, py, px + pw, py + ph, 0xF0181B22, 0xFF2A303C);
        g.fill(px + 1, py + 1, px + 4, py + ph - 1, locked ? LOCKED : color(k));
        g.fill(rx - 12, py + 12, rx - 11, py + ph - 12, 0x604A5366);
        g.pose().pushPose();
        g.pose().translate(px + 14, py + 12, 0);
        g.pose().scale(1.25f, 1.25f, 1);
        g.drawString(font, Theme.t(o.get("gen").getAsString() + " 주인공"), 0, 0, OPEN, false);
        g.pose().popPose();
        String now = busy(k) ? busyBy(k) + "님이 도전 중" : cleared ? "승리 (다시 도전 가능)" : locked ? "사천왕 클리어 후" : "도전 가능";
        String[][] rows = {{"트레이너", o.get("name").getAsString()}, {"레벨", "Lv. 100 · 경험치 없음"}, {"상태", now}};
        for (int i = 0; i < 3; i++) {
            int ry = py + 40 + i * 16;
            g.drawString(font, Theme.t(rows[i][0]), px + 14, ry, Theme.SUBTEXT, false);
            g.drawString(font, Theme.t(Theme.fit(font, rows[i][1], RX - 100)), px + 84, ry, i == 2 ? (locked ? DIM : color(k)) : Theme.TEXT, false);
        }
        // 보상: 아직 안 받은 가장 앞 단계 (상자 = 몇 세대를 이겨야 하는지)
        JsonObject next = rewards.stream().filter(r -> !r.get("got").getAsBoolean()).findFirst().orElse(null);
        g.drawString(font, Theme.t(next == null ? "보상 · 모두 받음" : "보상 · 처음 이긴 세대 " + next.get("need").getAsInt() + "명"), rx, py + 12, Theme.SUBTEXT, false);
        Theme.panel(g, rx, py + 26, rx + 28, py + 54, 0xE0101319, next == null ? DONE : 0xFF4A4020);
        g.pose().pushPose();
        g.pose().translate(rx + 14, py + 33, 0);
        g.pose().scale(1.6f, 1.6f, 1);
        g.drawCenteredString(font, Theme.t(next == null ? "✔" : String.valueOf(next.get("need").getAsInt())), 0, 0, next == null ? DONE : Theme.GOLD);
        g.pose().popPose();
        if (next != null) {
            int tx = rx + 38, tw = rw - 38;
            g.drawString(font, Theme.t(Theme.money(font, next.get("prize").getAsLong(), "원", tw)), tx, py + 27, Theme.GOLD, false);
            List<String> lines = new ArrayList<>(List.of(""));   // 물품이 길면 물품 단위로 두 줄 ("마스터볼 1"이 쪼개지지 않게)
            for (var e : next.getAsJsonArray("items")) {
                String cur = lines.get(lines.size() - 1), cand = cur.isEmpty() ? e.getAsString() : cur + " · " + e.getAsString();
                if (!cur.isEmpty() && font.width(Theme.t(cand)) > tw) lines.add(e.getAsString()); else lines.set(lines.size() - 1, cand);
            }
            for (int l = 0; l < Math.min(2, lines.size()); l++) g.drawString(font, Theme.t(Theme.fit(font, lines.get(l), tw)), tx, py + 39 + l * 10, Theme.SUBTEXT, false);
        }
        long since = System.currentTimeMillis() - shakeAt;
        float shake = k == shaking && since < 400 ? (float) Math.sin(since / 22.0) * 4f * (1 - since / 400f) : 0f;
        float s = Theme.press(pressedAt);
        int c = locked ? LOCKED : busy(k) ? BUSY : OPEN;
        g.pose().pushPose();
        g.pose().translate(btnX() + rw / 2f + shake, btnY() + BH / 2f, 0);
        g.pose().scale(s, s, 1);
        g.pose().translate(-rw / 2f, -BH / 2f, 0);
        g.fill(0, 0, rw, BH, locked ? 0xE0181B22 : Theme.mix(0xF0102A33, 0xF0183C48, h));
        g.renderOutline(0, 0, rw, BH, c);
        if (!locked) g.renderOutline(2, 2, rw - 4, BH - 4, (c & 0xFFFFFF) | 0x50000000);
        String b = locked ? "잠김" : busy(k) ? "도전 중" : cleared ? "다시 도전 ▶" : "도전 ▶";
        g.drawCenteredString(font, Theme.t(b), rw / 2, (BH - 8) / 2, locked ? DIM : Theme.TEXT);
        g.pose().popPose();
    }

    private void popup(GuiGraphics g) {
        long since = System.currentTimeMillis() - popupAt;
        if (since > 3000) return;
        float a = since > 2700 ? (3000 - since) / 300f : 1f;
        int w = font.width(Theme.t(popup)) + 32, x = (width - w) / 2, y = height / 2 - 14;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        Theme.panel(g, x, y, x + w, y + 28, Theme.mix(0x00181B22, 0xF0181B22, a), Theme.mix(0x00F0A040, BUSY, a));
        g.drawCenteredString(font, Theme.t(popup), width / 2, y + 10, Theme.mix(0x00FFFFFF, Theme.TEXT, a));
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (int k = 0; k < gens.size(); k++)
            if (onNode(mx, my, k)) { sel = k; return true; }
        if (!gens.isEmpty() && !"locked".equals(status(sel)) && in(mx, my, btnX(), btnY(), btnW(), BH)) {
            pressedAt = System.currentTimeMillis();
            if (busy(sel)) {
                shaking = sel;
                shakeAt = popupAt = System.currentTimeMillis();
                popup = busyBy(sel) + "님이 도전 중이에요. 잠시 후 다시 도전해 주세요.";
                return true;
            }
            ClientPlayNetworking.send(new Net.GymPick(gens.get(sel).get("n").getAsInt()));
            onClose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
