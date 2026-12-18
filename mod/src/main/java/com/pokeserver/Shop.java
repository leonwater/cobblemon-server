package com.pokeserver;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** 4. 상점: 목록은 config/pokeserver/shop.json (서버가 열 때 클라이언트로 그대로 보냄). */
public final class Shop {
    /** badges: 구매에 필요한 배지 수 (판매는 제한 없음). daily: 매일 dailyN개만 살 수 있는 묶음 ("tm"·"gimmick", 없으면 null). */
    public record Entry(String item, long buy, long sell, int badges, String daily) {
        Entry with(long buy) { return new Entry(item, buy, sell, badges, daily); }
    }
    public record Category(String name, String icon, String shop, List<Entry> items) {}   // shop: poke(코블몬 상인) / mc(마인크래프트 상인)
    public record Data(List<Category> categories) {}

    static final Gson GSON = new Gson();
    static String json = "{\"categories\":[]}";
    static Data data = new Data(List.of());

    static void load() {
        Path f = FabricLoader.getInstance().getConfigDir().resolve("pokeserver/shop.json");
        try {
            String s = Files.readString(f);
            data = parse(s);
            json = s;
            PokeServer.LOG.info("상점 분류 {}개 불러옴", data.categories().size());
        } catch (Exception ex) {
            PokeServer.LOG.warn("상점 목록을 못 읽음: {} ({})", f, ex.toString());
        }
    }

    public static Data parse(String s) { return GSON.fromJson(s, Data.class); }

    /** 상점 항목 → 아이템. "pokeserver:farm_deed"는 땅 문서, "cobblemon:technical_machine#기술"은 그 기술의 기술머신. */
    public static ItemStack stack(String id) {
        if ("pokeserver:farm_deed".equals(id)) return Farms.deed();
        if ("pokeserver:shiny_ticket".equals(id)) return Casino.ticket();   // 4.30.0 카지노 경품
        if (Casino.bundle(id) > 0) return Casino.bundleStack(Casino.bundle(id));   // 4.30.0 환전소 코인 묶음
        if (Casino.titleId(id) != null) return Casino.titleStack(Casino.titleId(id));   // 4.30.0 경품 교환소 칭호
        if (Casino.MIRACLE.equals(id)) return Casino.miracleStack();   // 4.30.4 미라클 교환 횟수권
        int hash = id.indexOf('#');
        ResourceLocation rl = ResourceLocation.tryParse(hash < 0 ? id : id.substring(0, hash));
        if (rl == null) return ItemStack.EMPTY;
        ItemStack st = new ItemStack(BuiltInRegistries.ITEM.get(rl));
        if (hash >= 0 && !st.isEmpty()) {   // 코블몬 tm_move 부품 (코블몬이 없으면 아이템도 없어 여기 안 옴)
            var type = tmMove();
            var json = new com.google.gson.JsonObject();
            json.addProperty("move", id.substring(hash + 1));
            if (type == null || type.codec() == null) return ItemStack.EMPTY;
            var value = type.codec().parse(com.mojang.serialization.JsonOps.INSTANCE, json).result().orElse(null);
            if (value == null) return ItemStack.EMPTY;
            @SuppressWarnings("unchecked") var t = (net.minecraft.core.component.DataComponentType<Object>) type;
            st.set(t, value);
        }
        return st;
    }

    // 7·8. 마인크래프트 하루(24000틱, 실제 20분)마다 묶음별로 dailyN개만 살 수 있음. 같은 날엔 누구에게나 같은 상품.
    //  원작의 "날마다 바뀌는 상품"을 게임 속 하루에 맞춤: 자고 일어나 아침이 되면(날짜가 넘어가면) 바뀜. 같은 월드·같은 날이면 늘 같은 상품
    static int dailyN(String group) { return group.equals("tm") ? 10 : 5; }   // 4.26.0 기술머신은 하루 10개
    static long dailyDay = -1;
    static java.util.Set<String> dailyPick = java.util.Set.of();

    static java.util.Set<String> todays(net.minecraft.server.MinecraftServer server) {
        long day = server.overworld().getDayTime() / 24000L;
        if (day != dailyDay) {
            var d = ServerData.get(server);
            if (d.shopDay != day) pickDay(server, d, day);   // 이날 처음: 새로 고르고 저장 (껐다 켜도 같은 상품)
            dailyPick = java.util.Set.copyOf(d.shopPick);
            dailyDay = day;
        }
        return dailyPick;
    }

    /** 4.26.0 안 뜬 상품일수록 잘 뜸: 묶음에서 가장 적게 뜬 것보다 k번 더 뜬 상품은 무게 1/(1+3k).
     *  무게 있는 비복원 뽑기 (Efraimidis–Spirakis): 열쇠 u^(1/무게)가 큰 순으로 N개. 334종·하루 10개면 모두 한 번씩 뜨는 데 평균 210일 → 68일. */
    static void pickDay(net.minecraft.server.MinecraftServer server, ServerData d, long day) {
        var groups = new java.util.TreeMap<String, java.util.List<String>>();
        for (var c : data.categories()) for (var e : c.items()) if (e.daily() != null && e.buy() > 0) groups.computeIfAbsent(e.daily(), k -> new java.util.ArrayList<>()).add(e.item());
        d.shopPick.clear();
        groups.forEach((g, list) -> {
            var rnd = new java.util.Random(server.overworld().getSeed() ^ (day * 1_000_003L + g.hashCode()));   // 월드 시드도 섞음
            int min = list.stream().mapToInt(i -> d.shopSeen.getOrDefault(i, 0)).min().orElse(0);
            var key = new java.util.HashMap<String, Double>();
            for (var i : list) key.put(i, Math.pow(rnd.nextDouble(), 1 + 3 * (d.shopSeen.getOrDefault(i, 0) - min)));
            list.stream().sorted((a, b) -> Double.compare(key.get(b), key.get(a))).limit(dailyN(g)).forEach(d.shopPick::add);
        });
        for (var i : d.shopPick) d.shopSeen.merge(i, 1, Integer::sum);
        d.shopDay = day;
        d.setDirty();
    }

    /** 오늘 고른 상품이 아니면 구매만 막음 (판매는 그대로). */
    static Entry today(Entry e, net.minecraft.server.MinecraftServer server) { return e.daily() == null || todays(server).contains(e.item()) ? e : e.with(0); }

    static net.minecraft.core.component.DataComponentType<?> tmMove() {
        return BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.fromNamespaceAndPath("cobblemon", "tm_move"));
    }

    /** 판매할 때 이 아이템이 이 상품인가. 기술머신은 기술까지 같아야 함 (지진 기술머신 줄로 다른 기술머신을 못 팔게). */
    public static boolean matches(ItemStack have, String id) {
        if ("pokeserver:farm_deed".equals(id)) return Farms.isDeed(have);
        if (Casino.titleId(id) != null || Casino.MIRACLE.equals(id)) return false;   // 칭호·미라클 횟수는 물건이 아님
        if (have.isEmpty() || Farms.isDeed(have) || Casino.marked(have) || PickTicket.is(have)) return false;   // 4.30.1 포켓몬 선택권은 종이로 못 팖   // 4.30.0 카지노 경품은 못 팖
        if ("pokeserver:shiny_ticket".equals(id)) return Casino.isTicket(have);
        if (Casino.isTicket(have)) return false;
        ItemStack want = stack(id);
        if (want.isEmpty() || !have.is(want.getItem())) return false;
        return id.indexOf('#') < 0 || java.util.Objects.equals(have.get(tmMove()), want.get(tmMove()));
    }

    /** 플레이어 주 인벤토리(입고 있는 장비 제외)에 몇 개 있나. */
    public static int count(net.minecraft.world.entity.player.Player p, String id) {
        if (Casino.bundle(id) > 0) return (int) Math.min(Integer.MAX_VALUE, Casino.coinCount(p) / Casino.bundle(id));   // 4.30.0 코인 되팔기: 묶음 몇 개어치
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (matches(s, id)) n += s.getCount();
        return n;
    }

    static final java.util.Map<java.util.UUID, String> opened = new java.util.HashMap<>();   // 이 사람이 연 상점 (null = 전체, 관리자 명령)

    static void open(ServerPlayer p) { open(p, null); }

    static void open(ServerPlayer p, String shop) {
        opened.put(p.getUUID(), shop);
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, new Net.ShopOpen(jsonFor(p), balance(p), level(p)));
    }

    /** 4.30.0 카지노 경품 교환소(shop "prize")는 돈 대신 아케이드 코인으로 사고, 팔지는 않음. */
    public static final String COIN = "prize";
    static boolean coin(ServerPlayer p) { return COIN.equals(opened.get(p.getUUID())); }
    static long balance(ServerPlayer p) { return coin(p) ? Casino.coins(p) : Money.get(p); }

    /** 이 사람이 지금 보는 분류 (클라이언트가 보내는 분류 번호도 이 목록 기준). */
    static List<Category> cats(ServerPlayer p) {
        String s = opened.get(p.getUUID());
        var d = ServerData.get(p.server);
        return data.categories().stream().filter(c -> s == null ? !COIN.equals(c.shop()) : s.equals(c.shop()))   // 전체 상점(관리자)엔 코인 경품을 안 넣음 (돈으로 코인 값에 사지 않게)
                .map(c -> COIN.equals(c.shop())
                        // 4.30.4 경품 교환소: 운영자가 넣은 경품·바꾼 코인 값 (돈 상점 가격 명령과 따로)
                        ? new Category(c.name(), c.icon(), c.shop(), java.util.stream.Stream.concat(c.items().stream(),
                                d.casinoAdded.entrySet().stream().filter(a -> a.getValue().cat().equals(c.name()) && casinoOriginal(a.getKey()) == null)
                                        .map(a -> new Entry(a.getKey(), a.getValue().buy(), 0, a.getValue().badges(), null)))
                                .map(e -> d.casinoPrices.containsKey(e.item()) ? e.with(d.casinoPrices.get(e.item())) : e).toList())
                        : new Category(c.name(), c.icon(), c.shop(), java.util.stream.Stream.concat(c.items().stream(),   // 4.18.0 운영자가 넣은 물품은 분류 맨 끝 (열린 화면의 번호가 안 밀리게)
                                d.shopAdded.entrySet().stream().filter(a -> a.getValue().cat().equals(c.name()) && original(a.getKey()) == null)
                                        .map(a -> new Entry(a.getKey(), a.getValue().buy(), a.getValue().sell(), a.getValue().badges(), null)))
                                .map(e -> today(priced(e, p.server), p.server)).toList())).toList();
    }

    /** 4.30.4 shop.json의 카지노 경품 항목 (없으면 null). */
    static Entry casinoOriginal(String item) {
        for (var c : data.categories()) if (COIN.equals(c.shop())) for (var e : c.items()) if (e.item().equals(item)) return e;
        return null;
    }

    static java.util.List<String> casinoCats() {
        return data.categories().stream().filter(c -> COIN.equals(c.shop())).map(Category::name).toList();
    }

    static java.util.List<String> casinoIds(net.minecraft.server.MinecraftServer server) {
        return java.util.stream.Stream.concat(data.categories().stream().filter(c -> COIN.equals(c.shop())).flatMap(c -> c.items().stream()).map(Entry::item),
                ServerData.get(server).casinoAdded.keySet().stream()).toList();
    }

    // ── 4.30.4 카지노 경품 교환소 편집 (/pokeserver casino shop …): 값은 코인, 팔기는 없음 ──
    static int casinoAdd(CommandSourceStack src, String item, long coins, int badges, String cat) {
        String why = stack(item).isEmpty() ? "없는 아이템: " + item
                : casinoOriginal(item) != null ? "이미 경품 교환소에 있는 물품이에요. 값은 /pokeserver casino shop price 코인 물품id 로 바꿔 주세요."
                : !casinoCats().contains(cat) ? "경품 교환소에 없는 분류: " + cat + " (탭으로 고르기)"
                : coins <= 0 ? "코인 값은 1 이상이어야 해요." : null;
        if (why != null) { src.sendFailure(Component.literal(why)); return 0; }
        var d = ServerData.get(src.getServer());
        d.casinoAdded.put(item, new ServerData.Added(cat, coins, 0, badges));
        d.casinoPrices.remove(item);
        d.setDirty();
        export(src.getServer());
        src.sendSuccess(() -> Component.literal("경품 교환소 " + cat + "에 " + item + " 넣음: " + coins + "코인" + (badges >= 9 ? " · 사천왕 클리어 뒤" : badges > 0 ? " · 배지 " + badges + "개" : "") + " (교환소를 다시 열면 보임)"), true);
        return 1;
    }

    static int casinoPrice(CommandSourceStack src, long coins, String item) {
        var d = ServerData.get(src.getServer());
        var a = d.casinoAdded.get(item);
        if (a != null) d.casinoAdded.put(item, new ServerData.Added(a.cat(), coins, 0, a.badges()));
        else if (casinoOriginal(item) != null) d.casinoPrices.put(item, coins);
        else { src.sendFailure(Component.literal("경품 교환소에 없는 물품: " + item + " (넣으려면 /pokeserver casino shop add)")); return 0; }
        d.setDirty();
        export(src.getServer());
        src.sendSuccess(() -> Component.literal(item + " 경품 값: " + (coins == 0 ? "안 팜 (숨김)" : coins + "코인")), true);
        return 1;
    }

    static int casinoRemove(CommandSourceStack src, String item) {
        var d = ServerData.get(src.getServer());
        String msg;
        if (d.casinoAdded.remove(item) != null) msg = item + " 경품 교환소에서 뺌";
        else if (d.casinoPrices.remove(item) != null) msg = item + " 경품 값을 원래대로 (" + casinoOriginal(item).buy() + "코인)";
        else { src.sendFailure(Component.literal(item + ": 운영자가 넣거나 바꾼 경품이 아니에요 (원래 경품을 숨기려면 price 0)")); return 0; }
        d.setDirty();
        export(src.getServer());
        src.sendSuccess(() -> Component.literal(msg), true);
        return 1;
    }

    static int casinoList(CommandSourceStack src) {
        var d = ServerData.get(src.getServer());
        var sb = new StringBuilder("경품 교환소 편집: 넣은 물품 " + d.casinoAdded.size() + "개 · 바꾼 값 " + d.casinoPrices.size() + "개");
        d.casinoAdded.forEach((k, a) -> sb.append("\n+ ").append(k).append(": ").append(a.cat()).append(" · ").append(a.buy()).append("코인")
                .append(a.badges() >= 9 ? " · 사천왕 클리어" : a.badges() > 0 ? " · 배지 " + a.badges() : ""));
        d.casinoPrices.forEach((k, v) -> { var o = casinoOriginal(k);
            sb.append("\n✎ ").append(k).append(": ").append(v == 0 ? "안 팜" : v + "코인").append(o == null ? " (⚠ 업데이트로 경품에서 빠짐 → remove)" : " (원래 " + o.buy() + "코인)"); });
        src.sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    /** 4.11.0 운영자가 게임 안에서 바꾼 가격(/pokeserver price)을 덮어씀. 화면과 실제 거래가 모두 이 목록(cats)을 씀. */
    static Entry priced(Entry e, net.minecraft.server.MinecraftServer server) {
        long[] o = ServerData.get(server).shopPrices.get(e.item());
        return o == null ? e : new Entry(e.item(), o[0] >= 0 ? o[0] : e.buy(), o[1] >= 0 ? o[1] : e.sell(), e.badges(), e.daily());
    }

    /** 4.18.0 운영자가 넣은 물품까지 포함한 원래 항목 (가격 명령이 씀, 없으면 null). */
    static Entry find(net.minecraft.server.MinecraftServer server, String item) {
        Entry e = original(item);
        var a = ServerData.get(server).shopAdded.get(item);
        return e != null || a == null ? e : new Entry(item, a.buy(), a.sell(), a.badges(), null);
    }

    /** 4.18.0 게임 안에서 바꾼 가격·넣은 물품을 파일로도 남김 (config/pokeserver/shop_changes.json): 이 파일을 개발 쪽에 주면
     *  tools/build_shop.py(코드)에 그대로 옮겨 다음 업데이트의 shop.json과 맞춤. packwiz가 관리하지 않는 파일이라 업데이트해도 안 지워짐. */
    static void export(net.minecraft.server.MinecraftServer server) {
        var d = ServerData.get(server);
        var out = new com.google.gson.JsonObject();
        var prices = new com.google.gson.JsonObject();
        d.shopPrices.forEach((k, v) -> { var o = new com.google.gson.JsonObject(); if (v[0] >= 0) o.addProperty("buy", v[0]); if (v[1] >= 0) o.addProperty("sell", v[1]); prices.add(k, o); });
        var added = new com.google.gson.JsonObject();
        d.shopAdded.forEach((k, a) -> added.add(k, GSON.toJsonTree(a)));
        out.add("prices", prices);
        out.add("added", added);
        var cprices = new com.google.gson.JsonObject();
        d.casinoPrices.forEach(cprices::addProperty);
        var cadded = new com.google.gson.JsonObject();
        d.casinoAdded.forEach((k, a) -> cadded.add(k, GSON.toJsonTree(a)));
        out.add("casinoPrices", cprices);
        out.add("casinoAdded", cadded);
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("pokeserver/shop_changes.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(out));
        } catch (java.io.IOException ex) {
            PokeServer.LOG.warn("상점 변경 파일을 못 씀: {}", ex.toString());
        }
    }

    /** 4.18.0 되팔아 이득이 없는지 (tools/build_shop.py check()와 같은 규칙): 살 수 있으면 판매가 < 구매가. */
    static boolean fair(long buy, long sell) { return buy == 0 || sell < buy; }

    /** shop.json의 원래 항목 (없으면 null). 4.25.0 기믹 물품은 '오늘의 상점'(daily, 판매가 0)과 '기믹' 두 곳에 있어 늘 파는 쪽을 먼저. */
    static Entry original(String item) {
        Entry first = null;
        for (var c : data.categories()) if (!COIN.equals(c.shop())) for (var e : c.items()) if (e.item().equals(item)) {   // 경품(코인 가격)은 원래 가격이 아님
            if (e.daily() == null) return e;
            if (first == null) first = e;
        }
        return first;
    }

    static java.util.List<String> itemIds(net.minecraft.server.MinecraftServer server) {
        return java.util.stream.Stream.concat(data.categories().stream().flatMap(c -> c.items().stream()).map(Entry::item),
                ServerData.get(server).shopAdded.keySet().stream()).toList();
    }

    /** 3. 땅 문서는 한 사람이 살수록 비싸짐: 기본 가격 × (산 개수 + 1). 다른 사람과는 따로 셈. */
    static long deedPrice(ServerPlayer p, long base, int extra) {
        return base * (ServerData.get(p.server).deedsBought.getOrDefault(p.getUUID(), 0) + extra + 1);
    }

    /** 이 플레이어가 보는 목록 (땅 문서 가격만 사람마다 다름). */
    static String jsonFor(ServerPlayer p) {
        return GSON.toJson(new Data(cats(p).stream().map(c -> new Category(c.name(), c.icon(), c.shop(), c.items().stream()
                .map(e -> isDeedEntry(e) ? e.with(deedPrice(p, e.buy(), 0)) : e).toList())).toList()));
    }

    static boolean isDeedEntry(Entry e) { return "pokeserver:farm_deed".equals(e.item()) && e.buy() > 0; }

    /** 4.18.0 상점에서 쓰는 단계: 배지 수, 사천왕을 깼으면 9 ("badges": 9 = 사천왕 클리어 뒤 상품). 운영자는 모든 상품. */
    static int level(ServerPlayer p) {
        if (Titles.op(p) == 1) return 9;
        return badges(p) + (p.getTags().contains("poke.e4clear") ? 1 : 0);
    }

    /** 모은 배지 수 (태그 poke.badge1~8). */
    public static int badges(net.minecraft.world.entity.player.Player p) {
        int n = 0;
        for (int i = 1; i <= 8; i++) if (p.getTags().contains("poke.badge" + i)) n++;
        return n;
    }

    /** 클라이언트 요청 검증 후 거래. 수량은 1~64. */
    static void trade(ServerPlayer p, boolean sell, int cat, int idx, int qty) {
        var cs = cats(p);
        if (cat < 0 || cat >= cs.size()) return;
        List<Entry> items = cs.get(cat).items();
        if (idx < 0 || idx >= items.size() || qty < 1 || qty > 64) return;
        Entry e = items.get(idx);
        ItemStack proto = stack(e.item());
        if (proto.isEmpty()) return;
        if (!sell) {
            if (e.buy() <= 0 || e.badges() > level(p)) return;
            long total = 0;
            for (int k = 0; k < qty; k++) total += isDeedEntry(e) ? deedPrice(p, e.buy(), k) : e.buy();
            boolean coin = coin(p);
            long bundle = Casino.bundle(e.item());
            String title = Casino.titleId(e.item());
            if (title != null && Titles.stat(p).getLong("casino_buy_" + title) > 0) {   // 4.30.0 칭호는 한 번만
                msg(p, "이미 가진 칭호예요.", ChatFormatting.RED);
                return;
            }
            if (title != null) total = e.buy();   // 수량을 골라도 하나만
            if (coin ? !Casino.takeCoins(p, total) : !Money.take(p, total)) {
                msg(p, coin ? "코인이 부족합니다." : "잔액이 부족합니다.", ChatFormatting.RED);
            } else if (bundle > 0) {   // 4.30.0 환전: 코인은 코인 케이스 → 인벤토리로 (자리가 없으면 돈을 돌려줌)
                if (Casino.giveCoins(p, bundle * qty)) {   // "쓴 돈" 칭호엔 안 셈 (환전을 오가며 칭호를 못 얻게)
                    msg(p, "카지노 코인 " + bundle * qty + "개 환전 (-" + Money.fmt(total) + ")", ChatFormatting.GREEN);
                    PokeServer.LOG.info("카지노 환전: {} 코인 {}개 ({})", p.getGameProfile().getName(), bundle * qty, Money.fmt(total));
                } else {
                    Money.add(p.server, p.getUUID(), total);
                    msg(p, "코인을 넣을 자리가 없어요. 인벤토리를 비우거나 코인 케이스를 가져오세요.", ChatFormatting.RED);
                }
            } else if (Casino.MIRACLE.equals(e.item())) {   // 4.30.4 미라클 교환 횟수: 물건 없이 바로 늘어남
                int now = MiracleTrade.add(p.server, p.getUUID(), qty);
                Titles.add(p, "casino_prize", total);
                ServerData.get(p.server).setDirty();
                msg(p, "미라클 교환 횟수 +" + qty + " → 지금 " + now + "번 (/미라클교환, -" + total + "코인)", ChatFormatting.GREEN);
                PokeServer.LOG.info("카지노 경품: {} 미라클 교환 +{} ({}코인)", p.getGameProfile().getName(), qty, total);
            } else if (title != null) {   // 4.30.0 칭호: 물건 없이 바로 생김 (Titles.check가 알림)
                Titles.add(p, "casino_buy_" + title, 1);
                Titles.add(p, "casino_prize", total);
                ServerData.get(p.server).setDirty();
                msg(p, "칭호를 샀어요! G 메뉴 → 칭호에서 고르세요 (-" + total + "코인)", ChatFormatting.GREEN);
                PokeServer.LOG.info("카지노 경품: {} 칭호 {} ({}코인)", p.getGameProfile().getName(), title, total);
            } else if (coin) {   // 4.30.0 경품: 코인으로 삼, 산 물건엔 표시 (상점에 못 팖)
                Titles.add(p, "casino_prize", total);   // 나옹의 VVIP
                if (Casino.isTicket(proto))   // 4.30.1 이로치 변경권은 한 장마다 서버 발급 번호 (위조·복사 막기)
                    for (int k = 0; k < qty; k++) p.getInventory().placeItemBackInInventory(Casino.mark(PickTicket.issue(p.server, proto, Casino.TICKET)));
                else for (int left = qty; left > 0; left -= proto.getMaxStackSize())
                    p.getInventory().placeItemBackInInventory(Casino.mark(proto.copyWithCount(Math.min(left, proto.getMaxStackSize()))));
                msg(p, proto.getHoverName().getString() + " " + qty + "개 교환 (-" + total + "코인)", ChatFormatting.GREEN);
                PokeServer.LOG.info("카지노 경품: {} {} {}개 ({}코인)", p.getGameProfile().getName(), e.item(), qty, total);
            } else {
                Titles.add(p, "spent", total);
                for (int left = qty; left > 0; left -= proto.getMaxStackSize()) {
                    p.getInventory().placeItemBackInInventory(proto.copyWithCount(Math.min(left, proto.getMaxStackSize())));
                }
                msg(p, proto.getHoverName().getString() + " " + qty + "개 구매 (-" + Money.fmt(total) + ")", ChatFormatting.GREEN);
                if (isDeedEntry(e)) {
                    ServerData d = ServerData.get(p.server);
                    d.deedsBought.merge(p.getUUID(), qty, Integer::sum);
                    d.setDirty();
                    open(p, opened.get(p.getUUID()));   // 다음 문서 가격을 바로 보여 줌
                    return;
                }
            }
        } else {
            if (e.sell() <= 0) return;
            int n = Math.min(qty, count(p, e.item()));
            long bundle = Casino.bundle(e.item());
            if (n == 0) {
                msg(p, bundle > 0 ? "코인이 모자라요." : "판매할 아이템이 없습니다.", ChatFormatting.RED);
            } else if (bundle > 0) {   // 4.30.0 코인 → 돈 (코인 케이스 안 코인도 씀). "번 돈" 칭호엔 안 셈
                if (Casino.takeCoins(p, bundle * n)) {
                    Money.add(p.server, p.getUUID(), e.sell() * n);
                    msg(p, "코인 " + bundle * n + "개 → " + Money.fmt(e.sell() * n), ChatFormatting.GREEN);
                    PokeServer.LOG.info("카지노 되팔기: {} 코인 {}개 ({})", p.getGameProfile().getName(), bundle * n, Money.fmt(e.sell() * n));
                }
            } else {
                int left = n;
                for (ItemStack s : p.getInventory().items) {
                    if (left == 0) break;
                    if (!matches(s, e.item())) continue;
                    int take = Math.min(left, s.getCount());
                    s.shrink(take);
                    left -= take;
                }
                Money.add(p.server, p.getUUID(), e.sell() * n);
                Titles.add(p, "earned", e.sell() * n);
                msg(p, proto.getHoverName().getString() + " " + n + "개 판매 (+" + Money.fmt(e.sell() * n) + ")", ChatFormatting.GREEN);
            }
        }
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, new Net.Balance(balance(p)));
    }

    static void msg(ServerPlayer p, String s, ChatFormatting c) {
        p.displayClientMessage(Component.literal(s).withStyle(c), true);
    }
}
