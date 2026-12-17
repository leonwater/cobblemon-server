package com.pokeserver;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToLongFunction;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/** 4.28.12 /pokeserver info: 접속 안 한 사람도 (MC 이름·닉네임). 읽기만 함 — ServerData.stats(id)처럼 새 기록을 만드는 함수는 안 씀.
 *  접속 중이면 살아 있는 값, 아니면 월드 파일(playerdata 태그·stats 놀이 시간)과 ServerData로 "마지막 접속 때" 값. */
final class PlayerInfo {
    private PlayerInfo() {}

    record Who(MinecraftServer server, UUID id, String name, ServerPlayer online) {}

    /** usercache.json 직접 읽기 (만료돼도 남아 있고, GameProfileCache.get(name)처럼 Mojang에 묻지 않음). uuid → MC 이름 */
    static Map<UUID, String> names(MinecraftServer server) {
        var out = new LinkedHashMap<UUID, String>();
        try {
            for (var e : com.google.gson.JsonParser.parseString(Files.readString(server.getServerDirectory().resolve("usercache.json"))).getAsJsonArray()) {
                var o = e.getAsJsonObject();
                try { out.putIfAbsent(UUID.fromString(o.get("uuid").getAsString()), o.get("name").getAsString()); } catch (RuntimeException ignored) {}
            }
        } catch (java.io.IOException | RuntimeException ignored) {}
        for (var p : server.getPlayerList().getPlayers()) out.put(p.getUUID(), p.getGameProfile().getName());
        return out;
    }

    static Path dat(MinecraftServer server, UUID id) { return server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat"); }

    /** 이 서버에 실제로 왔던 사람인가 (오타·모르는 사람에게 Cobblemon 저장소를 새로 만들지 않게). */
    static boolean known(MinecraftServer server, UUID id) {
        var d = ServerData.get(server);
        return Files.exists(dat(server, id)) || d.stats.containsKey(id) || d.money.containsKey(id);
    }

    static List<String> suggestions(MinecraftServer server) {
        var d = ServerData.get(server);
        var out = new ArrayList<String>();
        names(server).forEach((id, n) -> { if (known(server, id)) out.add(n); });
        d.nicks.forEach((id, n) -> { if (!out.contains(n) && !n.contains(" ")) out.add(n); });
        return out;
    }

    /** 접속 중 이름·닉네임 → 닉네임 → 지난 접속 기록의 MC 이름 순서. 대소문자 무시. */
    static Who find(MinecraftServer server, String q) {
        var d = ServerData.get(server);
        var names = names(server);
        for (var p : server.getPlayerList().getPlayers())
            if (p.getGameProfile().getName().equalsIgnoreCase(q) || q.equalsIgnoreCase(d.nicks.get(p.getUUID()))) return new Who(server, p.getUUID(), p.getGameProfile().getName(), p);
        for (var e : d.nicks.entrySet())
            if (e.getValue().equalsIgnoreCase(q)) return new Who(server, e.getKey(), names.getOrDefault(e.getKey(), e.getValue()), null);
        for (var e : names.entrySet())
            if (e.getValue().equalsIgnoreCase(q) && known(server, e.getKey())) return new Who(server, e.getKey(), e.getValue(), null);
        return null;
    }

    /** 접속 안 한 사람의 playerdata (태그·마지막 저장 시각). 없으면 빈 태그. */
    static CompoundTag playerData(Who w) {
        try { return NbtIo.readCompressed(dat(w.server(), w.id()), NbtAccounter.unlimitedHeap()); }
        catch (java.io.IOException | RuntimeException e) { return new CompoundTag(); }
    }

    static Set<String> tags(Who w) {
        if (w.online() != null) return w.online().getTags();
        var list = playerData(w).getList("Tags", Tag.TAG_STRING);
        var out = new java.util.HashSet<String>();
        for (int i = 0; i < list.size(); i++) out.add(list.getString(i));
        return out;
    }

    static long playTicks(Who w) {
        if (w.online() != null) return w.online().getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.PLAY_TIME));
        try {
            var j = com.google.gson.JsonParser.parseString(Files.readString(w.server().getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(w.id() + ".json"))).getAsJsonObject();
            return j.getAsJsonObject("stats").getAsJsonObject("minecraft:custom").get("minecraft:play_time").getAsLong();
        } catch (java.io.IOException | RuntimeException e) { return 0; }
    }

    /** 칭호 진행표: 기록 이름 · 값 · 그 기록으로 얻는 칭호 id (쉬운 것부터). */
    record Row(String label, ToLongFunction<Ctx> value, String... titles) {}
    record Ctx(Who who, CompoundTag st, Set<String> tags, List<Integer> dex) {}

    static ToLongFunction<Ctx> st(String k) { return c -> c.st().getLong(k); }
    static final List<Row> ROWS = List.of(
            new Row("배지", c -> c.tags().stream().filter(t -> t.matches("poke\\.badge[1-8]")).count(), "badge1", "badge4", "badge8"),
            new Row("도감(잡음)", c -> c.dex().get(0), "dex50", "dex200", "dex500", "dex_all"),
            new Row("도감(봄)", c -> c.dex().get(1), "seen"),
            new Row("관장전 퍼펙트", st("perfect"), "perfect"),
            new Row("대결 승", st("pvp"), "duel1", "duel2"),
            new Row("최고 연승", st("streakmax"), "streak"),
            new Row("전설 포획", st("legend"), "legend"),
            new Row("색이 다른 포켓몬", st("shiny"), "shiny1", "shiny10"),
            new Row("낚시", st("fish"), "fish"),
            new Row("화석 복원", st("fossil"), "fossil"),
            new Row("야생 배틀 승", st("wild"), "wild"),
            new Row("알파 승", st("alpha"), "alpha"),
            new Row("야생 이동(칸)", st("walk"), "walk"),
            new Row("Lv100", st("lv100"), "lv100"),
            new Row("메가진화", st("mega"), "mega"),
            new Row("Z기술", st("zmove"), "zmove"),
            new Row("다이맥스", st("dmax"), "dmax"),
            new Row("테라스탈", st("tera"), "tera"),
            new Row("메가스톤 종류", st("megastones"), "megastones"),
            new Row("Z크리스탈 종류", st("zcrystals"), "zcrystals"),
            new Row("번 돈", st("earned"), "merchant", "rich"),
            new Row("쓴 돈", st("spent"), "regular", "bigspender"),
            new Row("농장 땅", c -> ServerData.get(c.who().server()).plotOwners.values().stream().filter(o -> o.id().equals(c.who().id())).count(), "landlord"),
            new Row("수확", st("harvest"), "harvest"),
            new Row("놀이 시간(시간)", c -> playTicks(c.who()) / 72_000, "hours"));

    static Titles.Title title(String id) { return Titles.ALL.stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow(); }

    /** 보이는 칭호: Titles.shown과 같은 규칙이지만 얻은 목록(got)으로 판단 (접속 안 해도 됨). */
    static String shown(CompoundTag st, List<String> got) {
        String pick = st.getString("title");
        if (pick.equals("none")) return "§7(숨김)";
        if (pick.equals("custom") && !st.getString("custom").isEmpty()) return st.getString("custom");
        Titles.Title best = null;
        for (var t : Titles.BY_RANK) {
            if (!got.contains(t.id())) continue;
            if (t.id().equals(pick)) return t.shown();
            if (best == null) best = t;
        }
        return best == null ? "§7(없음)" : best.shown();
    }

    static int show(CommandSourceStack src, String q) {
        var server = src.getServer();
        Who w = find(server, q);
        if (w == null) { src.sendFailure(Component.literal("그런 사람을 못 찾았어요: " + q + " (이 서버에 접속한 적 있는 MC 이름이나 닉네임)")); return 0; }
        var d = ServerData.get(server);
        boolean cob = FabricLoader.getInstance().isModLoaded("cobblemon");
        CompoundTag st = d.stats.getOrDefault(w.id(), new CompoundTag());   // 읽기만 (stats(id)는 빈 기록을 만듦)
        var tags = tags(w);
        String nick = d.nicks.getOrDefault(w.id(), w.name());
        var plots = new java.util.TreeSet<Integer>();
        d.plotOwners.forEach((k, o) -> { if (o.id().equals(w.id())) plots.add(k); });
        int badges = (int) tags.stream().filter(t -> t.matches("poke\\.badge[1-8]")).count();
        String when;
        if (w.online() != null) when = "§a접속 중";
        else {
            String t = "모름";
            try { t = java.time.format.DateTimeFormatter.ofPattern("MM/dd HH:mm").format(Files.getLastModifiedTime(dat(server, w.id())).toInstant().atZone(java.time.ZoneId.systemDefault())); } catch (java.io.IOException ignored) {}
            when = "§7오프라인 (마지막 저장 " + t + ", 아래는 그때 기준)";
        }
        String cap = w.online() != null && cob ? String.valueOf(CobblemonHooks.levelCap(w.online()))
                : (d.capFloor.containsKey(w.id()) ? "운영자 최소 " + d.capFloor.get(w.id()) + " (실제 값은 접속 중일 때만)" : "접속 중일 때만 보임");
        var sb = new StringBuilder("§6── " + nick + " (" + w.name() + ") ──§r " + when + "§r\n");
        sb.append("잔액 ").append(Money.fmt(d.money.getOrDefault(w.id(), 0L))).append(" · 배지 ").append(badges).append("개")
                .append(tags.contains("poke.e4clear") ? " · 리그 클리어" : "").append(" · 레벨 제한 ").append(cap)
                .append(" · 농장 ").append(plots.isEmpty() ? "없음" : plots + "번");
        if (cob) sb.append(CobblemonHooks.summary(server, w.id()));
        // 칭호
        var got = st.getString("got").isEmpty() ? List.<String>of() : Arrays.asList(st.getString("got").split(","));
        var gotTitles = Titles.ALL.stream().filter(t -> got.contains(t.id())).toList();
        sb.append("\n§6칭호§r ").append(shown(st, got)).append("§r · 얻은 칭호 ").append(gotTitles.size()).append("/").append(Titles.ALL.size())
                .append(st.getString("custom").isEmpty() ? "" : " · 만든 칭호 " + st.getString("custom") + "§r");
        if (!gotTitles.isEmpty()) sb.append("\n").append(String.join(" ", gotTitles.stream().map(t -> t.shown() + "§r").toList()));
        var ctx = new Ctx(w, st, tags, cob ? CobblemonHooks.dex(server, w.id()) : List.of(0, 0, 0));
        var rows = new ArrayList<String>();
        for (var r : ROWS) {
            long v = r.value().applyAsLong(ctx);
            var next = Arrays.stream(r.titles()).map(PlayerInfo::title).filter(t -> !got.contains(t.id())).findFirst();
            if (v == 0 && next.isPresent() && next.get().id().equals(r.titles()[0])) continue;   // 시작도 안 한 기록은 줄임
            rows.add("§7" + r.label() + "§r " + String.format("%,d", v) + next.map(t -> "§8/" + String.format("%,d", t.need()) + "(" + t.name() + ")§r").orElse("§a✔§r"));
        }
        sb.append("\n§6칭호 기록§r ").append(rows.isEmpty() ? "§7아직 없음" : String.join(" · ", rows));
        String text = sb.toString();
        src.sendSuccess(() -> Component.literal(text), false);
        return 1;
    }
}
