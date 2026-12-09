package com.pokeserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerPlayer;

/** 3·4. 체육관 안내원 → 도전 목록. 목록 정보는 config/pokeserver/league.json (tools/build_league.py가 만듦). */
final class Gym {
    private Gym() {}
    static JsonArray info = new JsonArray();
    static JsonObject gens = new JsonObject();   // 4.28.0 세대 트레이너 (config/pokeserver/gens.json)
    static final int GEN = 10;                   // k세대 트레이너의 도전 점수 = GEN + k (tools/build_world.py GEN)

    static void load() {
        try {
            info = JsonParser.parseString(Files.readString(FabricLoader.getInstance().getConfigDir().resolve("pokeserver/league.json"))).getAsJsonArray();
            gens = JsonParser.parseString(Files.readString(FabricLoader.getInstance().getConfigDir().resolve("pokeserver/gens.json"))).getAsJsonObject();
        } catch (Exception ex) {
            PokeServer.LOG.warn("리그 정보를 못 읽음 ({})", ex.toString());
        }
    }

    /** n(1~8 체육관, 9 사천왕)의 상태: cleared(클리어), open(도전 가능), null(아직 못 감 → 목록에 안 보임).
     *  4.27.0 사천왕은 클리어해도 open: 재도전 (gym/try/9가 클리어한 사람을 재도전 본부 try/10으로 보냄). */
    static String status(ServerPlayer p, int n) {
        if (Titles.op(p) == 1) return "open";   // 4.18.0 운영자: 모든 체육관·사천왕 (순서·재도전 무시, 데이터팩 gym/try도 poke.op 태그면 통과)
        var t = p.getTags();
        if (t.contains(n == 9 ? "poke.e4clear" : "poke.badge" + n)) return n == 9 ? "open" : "cleared";
        return n == 1 || t.contains("poke.badge" + (n - 1)) ? "open" : null;
    }

    /** 도전 중인 체육관 번호 (1~8, 사천왕 9, 아니면 0). */
    static int score(ServerPlayer p) {
        var sb = p.server.getScoreboard();
        var obj = sb.getObjective("poke.gym");
        var s = obj == null ? null : sb.getPlayerScoreInfo(p, obj);
        return s == null ? 0 : s.value();
    }

    /** 지금 그 체육관에서 싸우는 다른 사람의 이름 (없으면 ""). */
    static String busyBy(ServerPlayer me, int n) {
        var sb = me.server.getScoreboard();
        var obj = sb.getObjective("poke.gym");
        if (obj == null) return "";
        for (ServerPlayer o : me.server.getPlayerList().getPlayers()) {
            var s = sb.getPlayerScoreInfo(o, obj);
            if (o != me && s != null && s.value() == n) return Nicknames.nick(o);
        }
        return "";
    }

    static void open(ServerPlayer p) {
        JsonArray out = new JsonArray();
        for (var e : info) {
            JsonObject g = e.getAsJsonObject().deepCopy();
            String st = status(p, g.get("n").getAsInt());
            g.addProperty("status", st == null ? "locked" : st);   // 배지 케이스 화면은 잠긴 칸도 모양으로 보여 줌 (고르기는 pick에서 다시 검사)
            boolean re = rematch(p, g.get("n").getAsInt());
            g.addProperty("rematch", re);
            g.addProperty("busy", busyBy(p, re ? 10 : g.get("n").getAsInt()));   // 재도전은 재도전 본부(poke.gym 10)에 있는 사람
            out.add(g);
        }
        ServerPlayNetworking.send(p, new Net.GymOpen(out.toString()));
    }

    /** 4.28.0 세대 트레이너 안내원: 세대마다 이김(cleared)·도전 가능(open)·잠김(사천왕 클리어 전) + 도전 중인 사람, 보상 단계마다 받았는지. */
    static void openGens(ServerPlayer p) {
        JsonObject out = gens.deepCopy();
        var t = p.getTags();
        boolean open = t.contains("poke.e4clear") || Titles.op(p) == 1;
        if (out.has("trainers")) for (var e : out.getAsJsonArray("trainers")) {
            JsonObject g = e.getAsJsonObject();
            int n = g.get("n").getAsInt();
            g.addProperty("status", t.contains("poke.genwin" + (n - GEN)) ? "cleared" : open ? "open" : "locked");
            g.addProperty("busy", busyBy(p, n));
        }
        if (out.has("rewards")) for (var e : out.getAsJsonArray("rewards"))
            e.getAsJsonObject().addProperty("got", t.contains("poke.genr" + e.getAsJsonObject().get("need").getAsInt()));
        out.addProperty("open", open);
        ServerPlayNetworking.send(p, new Net.GenOpen(out.toString()));
    }

    /** 4.27.0 사천왕 재도전: 클리어한 사람(운영자 제외: 운영자는 원래 본부로 들어감, gym/try/9). */
    static boolean rematch(ServerPlayer p, int n) {
        return n == 9 && p.getTags().contains("poke.e4clear") && Titles.op(p) != 1;
    }

    /** 클라이언트가 고른 체육관: 다시 확인 후 입장 함수 실행 (순서·혼자·재도전 검사는 함수에서 한 번 더). */
    static void pick(ServerPlayer p, int n) {
        if (n > GEN && n <= GEN + 9) { Menu.run(p, "function poke:gym/try/" + n); return; }   // 4.28.0 세대 트레이너: 사천왕 클리어·혼자 검사는 함수에서
        if (n < 1 || n > 9 || !"open".equals(status(p, n))) return;
        // 운영자가 순서를 건너뛰면 RCT가 "앞 체육관 배지를 먼저" 하고 배틀을 막으므로 앞 관장들을 이긴 걸로 기록 (운영자 레벨 제한만 오름)
        if (Titles.op(p) == 1 && FabricLoader.getInstance().isModLoaded("cobblemon")) CobblemonHooks.syncRctBadges(p, n - 1);
        Menu.run(p, "function poke:gym/try/" + n);
    }

    /** 4. 1초마다: 도전 점수(poke.gym)가 남았는데 배틀 중이 아니면 정리.
     *  - 자기 경기장(n번: x 3000+50(n-1) ~ +30, 사천왕 x 3500~3550, 4.27.0 재도전(10) x 3600~3650, 4.28.0 세대(11~19) x 4100+50(n-11) ~ +30, tools/build_world.py ARENA_X·E4·E4R·GEN_X) 밖이면 바로: 접속 끊김·서버 꺼짐 등으로 승패 처리가 안 돌아 점수가 남은 것
     *  - 4.12.0 경기장 안이어도 3분 동안 배틀을 안 하면 로비로: 아무도 안 싸우는데 "누가 도전 중"으로 막히던 것 */
    static final java.util.Map<java.util.UUID, Integer> IDLE = new java.util.HashMap<>();
    static final int IDLE_LIMIT = 180;

    static void unstick(net.minecraft.server.MinecraftServer server) {
        IDLE.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            int n = score(p);
            if (n <= 0 || p.getTags().contains("poke.battling")) { IDLE.remove(p.getUUID()); continue; }
            double x = p.getX(), x0 = n > GEN ? 4100 + 50 * (n - GEN - 1) : n >= 9 ? 3500 + 100 * (n - 9) : 3000 + 50 * (n - 1), x1 = n == 9 || n == 10 ? x0 + 50 : x0 + 30;
            boolean inside = p.level().dimension().location().toString().equals("poke:town") && x >= x0 - 1 && x <= x1 + 1;
            int idle = IDLE.merge(p.getUUID(), 1, Integer::sum);
            if (inside && idle < IDLE_LIMIT) continue;
            IDLE.remove(p.getUUID());
            Menu.run(p, inside ? "function poke:gym/leave" : "function poke:gym/release");
            p.displayClientMessage(net.minecraft.network.chat.Component.literal(inside ? "3분 동안 배틀을 시작하지 않아 도전을 끝냈어요. 다시 도전할 수 있어요."
                    : "끝나지 않은 체육관 도전을 정리했어요. 다시 도전할 수 있어요.").withStyle(net.minecraft.ChatFormatting.YELLOW), false);
        }
    }
}
