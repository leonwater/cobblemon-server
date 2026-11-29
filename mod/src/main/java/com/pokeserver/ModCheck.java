package com.pokeserver;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** 모드팩 밖의 모드로 접속 막기: 클라이언트(우리 모드)가 접속 때 맨 위 모드 id 목록을 보내고, config/pokeserver/mods.json의 허용 목록에 없는 게 있으면 내보냄.
 *  10초 안에 목록이 안 오면(우리 모드가 없거나 3.8.0 전 옛 모드팩) 업데이트하라고 내보냄.
 *  shortcut: 클라이언트가 보내는 목록을 믿음 (일부러 고친 클라이언트는 못 막음), 막아야 할 일이 생기면 서버 쪽 검사(안티치트 모드)로. */
final class ModCheck {
    private ModCheck() {}
    static boolean enabled;
    static final Set<String> ALLOWED = new TreeSet<>();
    static final Map<UUID, Integer> WAITING = new HashMap<>();   // 접속한 사람 → 목록을 받아야 하는 틱

    static void load() {
        ALLOWED.clear(); enabled = false;
        var f = FabricLoader.getInstance().getConfigDir().resolve("pokeserver/mods.json");
        try {
            var o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            o.getAsJsonArray("allowed").forEach(e -> ALLOWED.add(e.getAsString()));
            enabled = o.get("enabled").getAsBoolean() && !ALLOWED.isEmpty();
        } catch (Exception ex) {
            PokeServer.LOG.warn("모드 허용 목록을 못 읽어 검사를 끔: {} ({})", f, ex.toString());
        }
        PokeServer.LOG.info("모드 검사 {}: 허용 {}개", enabled ? "켬" : "끔", ALLOWED.size());
    }

    static void joined(ServerPlayer p) {
        if (enabled) WAITING.put(p.getUUID(), p.server.getTickCount() + 200);
    }

    static void report(ServerPlayer p, String ids) {
        WAITING.remove(p.getUUID());
        if (!enabled) return;
        var extra = new TreeSet<String>();
        for (String id : ids.split(",")) if (!id.isBlank() && !ALLOWED.contains(id.trim())) extra.add(id.trim());
        if (extra.isEmpty()) return;
        PokeServer.LOG.info("모드팩 밖 모드로 접속해 내보냄: {} {}", p.getGameProfile().getName(), extra);
        p.connection.disconnect(Component.literal("서버 모드팩에 없는 모드가 있어요:\n" + String.join(", ", extra)
                + "\n\n그 모드를 mods 폴더에서 빼고 다시 접속해 주세요."));
    }

    /** 1초마다: 10초 안에 목록을 안 보낸 사람 내보냄. */
    static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        WAITING.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) p.connection.disconnect(Component.literal("잡켓몬 서버 모드팩이 아니거나 옛 버전이에요.\n\n게임을 완전히 껐다가 다시 켜 주세요 (켤 때 자동 업데이트)."));
            return true;
        });
    }
}
