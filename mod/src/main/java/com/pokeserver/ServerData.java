package com.pokeserver;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** 월드에 저장되는 서버 데이터: 땅 주인, 잔액, NPC 스킨. (world/data/pokeserver.dat) */
public class ServerData extends SavedData {
    public record Owner(UUID id, String name) {}

    public final Map<Integer, Owner> plotOwners = new HashMap<>();
    public final Map<UUID, Long> money = new HashMap<>();
    public final Map<String, String> npcSkins = new HashMap<>();   // NPC 태그 → 플레이어 이름 또는 URL
    public final Map<UUID, Integer> deedsBought = new HashMap<>();  // 플레이어별로 산 땅 문서 수 (살수록 비싸짐)
    public final Map<UUID, String> nicks = new HashMap<>();         // 8. 튜토리얼에서 정한 닉네임
    public final Map<String, long[]> shopPrices = new HashMap<>();   // 4.11.0 운영자가 바꾼 상점 가격: 물품 id → {구매가, 판매가, 바꿀 때의 원래 구매가, 원래 판매가} (-1 = 원래대로 / 모름)
    public record Added(String cat, long buy, long sell, int badges) {}
    public final Map<String, Added> shopAdded = new java.util.LinkedHashMap<>();   // 4.18.0 운영자가 상점에 넣은 물품: 물품 id → 분류·가격
    public final Map<String, Long> casinoPrices = new HashMap<>();   // 4.30.4 운영자가 바꾼 카지노 경품 값: 물품 id → 코인 (0 = 안 팜). 돈 상점 가격(shopPrices)과 따로
    public final Map<String, Added> casinoAdded = new java.util.LinkedHashMap<>();   // 4.30.4 운영자가 카지노 경품 교환소에 넣은 물품 (buy = 코인, sell 0)
    public final Map<UUID, Integer> capFloor = new HashMap<>();     // 4.10.0 운영자가 올려 준 레벨 제한 (RCT 값보다 낮으면 이 값)
    /** 칭호용 기록: earned(번 돈) spent(상점에서 쓴 돈) pvp(플레이어 배틀 승) legend(전설 포획) title(고른 칭호) got(얻은 칭호 목록). */
    public final Map<UUID, CompoundTag> stats = new HashMap<>();
    /** 1. 전설 자동 출현(1시간마다)은 운영자가 /pokeserver legend 를 처음 친 뒤부터. */
    public boolean legendsOn;
    public boolean casinoOpen;   // 4.30.0 카지노 열림 (운영자 /pokeserver casino open|close, 처음엔 닫힘)
    public long casinoMaxBet = 1000;   // 4.30.0 블랙잭·더비 한 번에 거는 코인 상한 (/pokeserver casino maxbet)
    /** 4.19.0 /pokeserver biomefix off: 야생 바이옴 맞추기를 끄고 고쳤던 청크를 원래 바이옴으로 되돌림 (불러올 때마다). */
    public boolean biomeFixOff;
    /** 4.26.0 오늘의 상품: 고른 날(-1 = 아직), 그날 상품, 상품별로 뜬 횟수 (안 뜬 것일수록 잘 뜨게). */
    public long shopDay = -1;
    public final java.util.List<String> shopPick = new java.util.ArrayList<>();
    public final Map<String, Integer> shopSeen = new HashMap<>();
    /** 4.28.10 최근에 나온 전설 종 id (최근 것이 앞, 최대 CobblemonHooks.LEGEND_RECENT개). 여기 있는 종은 덜 뽑힘. */
    public final java.util.List<String> recentLegends = new java.util.ArrayList<>();
    public final java.util.Set<String> vouchers = new java.util.HashSet<>();   // 4.30.1 발급했고 아직 안 쓴 선택권·이로치 변경권 번호 (위조·복사 막기)

    public CompoundTag stats(UUID id) {
        setDirty();
        return stats.computeIfAbsent(id, k -> new CompoundTag());
    }

    public static ServerData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ServerData::new, ServerData::load, null), PokeServer.ID);
    }

    static ServerData load(CompoundTag tag, HolderLookup.Provider registries) {
        ServerData d = new ServerData();
        CompoundTag plots = tag.getCompound("plots");
        for (String k : plots.getAllKeys()) {
            CompoundTag o = plots.getCompound(k);
            d.plotOwners.put(Integer.parseInt(k), new Owner(o.getUUID("id"), o.getString("name")));
        }
        CompoundTag money = tag.getCompound("money");
        for (String k : money.getAllKeys()) d.money.put(UUID.fromString(k), money.getLong(k));
        CompoundTag skins = tag.getCompound("npcSkins");
        for (String k : skins.getAllKeys()) d.npcSkins.put(k, skins.getString(k));
        CompoundTag deeds = tag.getCompound("deedsBought");
        for (String k : deeds.getAllKeys()) d.deedsBought.put(UUID.fromString(k), deeds.getInt(k));
        CompoundTag nicks = tag.getCompound("nicks");
        for (String k : nicks.getAllKeys()) d.nicks.put(UUID.fromString(k), nicks.getString(k));
        CompoundTag stats = tag.getCompound("stats");
        for (String k : stats.getAllKeys()) d.stats.put(UUID.fromString(k), stats.getCompound(k));
        CompoundTag prices = tag.getCompound("shopPrices");
        for (String k : prices.getAllKeys()) {
            CompoundTag t = prices.getCompound(k);
            d.shopPrices.put(k, new long[]{t.contains("buy") ? t.getLong("buy") : -1, t.contains("sell") ? t.getLong("sell") : -1,
                    t.contains("origBuy") ? t.getLong("origBuy") : -1, t.contains("origSell") ? t.getLong("origSell") : -1});   // 4.17 이전 기록은 원래 가격을 모름
        }
        CompoundTag added = tag.getCompound("shopAdded");
        for (String k : added.getAllKeys()) {
            CompoundTag t = added.getCompound(k);
            d.shopAdded.put(k, new Added(t.getString("cat"), t.getLong("buy"), t.getLong("sell"), t.getInt("badges")));
        }
        CompoundTag cp = tag.getCompound("casinoPrices");
        for (String k : cp.getAllKeys()) d.casinoPrices.put(k, cp.getLong(k));
        CompoundTag ca = tag.getCompound("casinoAdded");
        for (String k : ca.getAllKeys()) {
            CompoundTag t = ca.getCompound(k);
            d.casinoAdded.put(k, new Added(t.getString("cat"), t.getLong("buy"), 0, t.getInt("badges")));
        }
        CompoundTag caps = tag.getCompound("capFloor");
        for (String k : caps.getAllKeys()) d.capFloor.put(UUID.fromString(k), caps.getInt(k));
        d.legendsOn = tag.getBoolean("legendsOn");
        d.casinoOpen = tag.getBoolean("casinoOpen");
        if (tag.contains("casinoMaxBet")) d.casinoMaxBet = tag.getLong("casinoMaxBet");
        d.biomeFixOff = tag.getBoolean("biomeFixOff");
        if (tag.contains("shopDay")) d.shopDay = tag.getLong("shopDay");
        var pick = tag.getList("shopPick", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < pick.size(); i++) d.shopPick.add(pick.getString(i));
        CompoundTag seen = tag.getCompound("shopSeen");
        for (String k : seen.getAllKeys()) d.shopSeen.put(k, seen.getInt(k));
        var recent = tag.getList("recentLegends", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < recent.size(); i++) d.recentLegends.add(recent.getString(i));
        var vs = tag.getList("vouchers", net.minecraft.nbt.Tag.TAG_STRING);
        for (int i = 0; i < vs.size(); i++) d.vouchers.add(vs.getString(i));
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        CompoundTag plots = new CompoundTag();
        plotOwners.forEach((n, o) -> {
            CompoundTag t = new CompoundTag();
            t.putUUID("id", o.id());
            t.putString("name", o.name());
            plots.put(String.valueOf(n), t);
        });
        tag.put("plots", plots);
        tag.putBoolean("legendsOn", legendsOn);
        tag.putBoolean("casinoOpen", casinoOpen);
        tag.putLong("casinoMaxBet", casinoMaxBet);
        tag.putBoolean("biomeFixOff", biomeFixOff);
        tag.putLong("shopDay", shopDay);
        var pick = new net.minecraft.nbt.ListTag();
        shopPick.forEach(i -> pick.add(net.minecraft.nbt.StringTag.valueOf(i)));
        tag.put("shopPick", pick);
        CompoundTag seen = new CompoundTag();
        shopSeen.forEach(seen::putInt);
        tag.put("shopSeen", seen);
        var recent = new net.minecraft.nbt.ListTag();
        recentLegends.forEach(i -> recent.add(net.minecraft.nbt.StringTag.valueOf(i)));
        tag.put("recentLegends", recent);
        var vs = new net.minecraft.nbt.ListTag();
        vouchers.forEach(i -> vs.add(net.minecraft.nbt.StringTag.valueOf(i)));
        tag.put("vouchers", vs);
        CompoundTag prices = new CompoundTag();
        shopPrices.forEach((k, v) -> { CompoundTag t = new CompoundTag(); t.putLong("buy", v[0]); t.putLong("sell", v[1]); t.putLong("origBuy", v[2]); t.putLong("origSell", v[3]); prices.put(k, t); });
        tag.put("shopPrices", prices);
        CompoundTag added = new CompoundTag();
        shopAdded.forEach((k, a) -> { CompoundTag t = new CompoundTag(); t.putString("cat", a.cat()); t.putLong("buy", a.buy()); t.putLong("sell", a.sell()); t.putInt("badges", a.badges()); added.put(k, t); });
        tag.put("shopAdded", added);
        CompoundTag cp = new CompoundTag();
        casinoPrices.forEach(cp::putLong);
        tag.put("casinoPrices", cp);
        CompoundTag ca = new CompoundTag();
        casinoAdded.forEach((k, a) -> { CompoundTag t = new CompoundTag(); t.putString("cat", a.cat()); t.putLong("buy", a.buy()); t.putInt("badges", a.badges()); ca.put(k, t); });
        tag.put("casinoAdded", ca);
        CompoundTag caps = new CompoundTag();
        capFloor.forEach((k, v) -> caps.putInt(k.toString(), v));
        tag.put("capFloor", caps);
        CompoundTag money = new CompoundTag();
        this.money.forEach((id, n) -> money.putLong(id.toString(), n));
        tag.put("money", money);
        CompoundTag skins = new CompoundTag();
        npcSkins.forEach(skins::putString);
        tag.put("npcSkins", skins);
        CompoundTag deeds = new CompoundTag();
        deedsBought.forEach((id, n) -> deeds.putInt(id.toString(), n));
        tag.put("deedsBought", deeds);
        CompoundTag nicks = new CompoundTag();
        this.nicks.forEach((id, n) -> nicks.putString(id.toString(), n));
        tag.put("nicks", nicks);
        CompoundTag stats = new CompoundTag();
        this.stats.forEach((id, t) -> stats.put(id.toString(), t));
        tag.put("stats", stats);
        return tag;
    }
}
