package com.pokeserver;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** 4.29.0 미라클 교환: 파티 포켓몬 하나를 넣으면 같은 레벨의 무작위 포켓몬이 대신 옴 (종·폼·성격·개체값·특성·성별·색 모두 무작위).
 *  4.29.3 횟수는 저절로 차지 않고 운영자가 준 만큼만 (칭호 기록 stats의 miracleBonus, 쓸 때마다 1씩 줄어듦). */
final class MiracleTrade {
    /** 일반 종 하나의 가중치. 전설·환상은 legendWeight(1·2·6)라 어느 전설도 일반 종 하나보다 덜 나옴. */
    static final int NORMAL = 12;
    record Entry(Species sp, List<List<String>> forms, int weight, boolean legend) {}
    static List<Entry> pool;
    static int total, legendTotal;
    static final Map<UUID, UUID> pending = new HashMap<>();   // 플레이어 → 확인을 기다리는 포켓몬

    static void register(CommandDispatcher<CommandSourceStack> d) {
        for (String name : new String[]{"미라클교환", "miracle"}) d.register(Commands.literal(name)
                .executes(c -> info(c.getSource().getPlayerOrException()))
                .then(Commands.literal("확인").executes(c -> confirm(c.getSource().getPlayerOrException())))
                .then(Commands.literal("confirm").executes(c -> confirm(c.getSource().getPlayerOrException())))
                .then(Commands.argument("slot", IntegerArgumentType.integer(1, 6))
                        .executes(c -> pick(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "slot")))));
    }

    static int left(ServerPlayer p) {
        var t = ServerData.get(p.server).stats.get(p.getUUID());
        return t == null ? 0 : t.getInt("miracleBonus");
    }
    static final String NONE = "남은 횟수가 없어요. 운영자가 횟수를 줘야 할 수 있어요.";

    /** /pokeserver miracle give 횟수 이름: 그 사람의 횟수를 더함 (빼기도 됨, 0 아래로는 안 내려감). 접속 안 한 사람도. 이름이 모두·all이면 서버에 온 적 있는 모든 사람. */
    static int give(CommandSourceStack src, int n, String q) {
        var server = src.getServer();
        if (q.equals("모두") || q.equalsIgnoreCase("all")) {
            int k = 0;
            for (var e : PlayerInfo.names(server).entrySet()) if (PlayerInfo.known(server, e.getKey())) { add(server, e.getKey(), n); k++; }
            int count = k;
            src.sendSuccess(() -> Component.literal("미라클 교환 횟수: 서버에 온 적 있는 " + count + "명 모두 " + (n >= 0 ? "+" : "") + n), true);
            if (n > 0) server.getPlayerList().broadcastSystemMessage(Component.literal("✦ 운영자가 모두에게 미라클 교환 횟수를 " + n + "번 줬어요! (/미라클교환)").withStyle(ChatFormatting.YELLOW), false);
            return count;
        }
        var w = PlayerInfo.find(server, q);
        if (w == null) { src.sendFailure(Component.literal("그런 사람을 못 찾았어요: " + q + " (이 서버에 접속한 적 있는 MC 이름이나 닉네임, 모두에게는 '모두')")); return 0; }
        int b = add(server, w.id(), n);
        src.sendSuccess(() -> Component.literal("미라클 교환 횟수: " + w.name() + " " + (n >= 0 ? "+" : "") + n + " → 지금 " + b + "번"), true);
        if (w.online() != null && n > 0) w.online().sendSystemMessage(Component.literal("운영자가 미라클 교환 횟수를 " + n + "번 줬어요! (/미라클교환)").withStyle(ChatFormatting.YELLOW));
        return b;
    }
    static int add(MinecraftServer server, UUID id, int n) {
        var t = ServerData.get(server).stats(id);
        int b = Math.max(0, t.getInt("miracleBonus") + n);
        t.putInt("miracleBonus", b);
        return b;
    }

    static void build(MinecraftServer server) {
        if (CobblemonHooks.legends == null) CobblemonHooks.buildLegends(server);
        var forms = new HashMap<Species, Set<List<String>>>();   // 야생 출현 설정에 있는 폼만 (메가·거다이맥스 같은 배틀 전용 폼이 안 나오게)
        for (var d : CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            var props = new ArrayList<PokemonProperties>();
            if (d instanceof PokemonSpawnDetail pd) props.add(pd.getPokemon());
            else if (d instanceof PokemonHerdSpawnDetail hd) for (var m : hd.getHerdablePokemon()) props.add(m.getPokemon());
            for (var pr : props) {
                if (pr.getSpecies() == null) continue;
                Pokemon mon;
                try { mon = pr.create(); } catch (Exception e) { continue; }
                var a = mon.getForm().getAspects();
                if (a.stream().noneMatch(CobblemonHooks.BATTLE_ONLY::contains)) forms.computeIfAbsent(mon.getSpecies(), k -> new LinkedHashSet<>()).add(List.copyOf(a));
            }
        }
        var legends = new LinkedHashMap<Species, Integer>();
        CobblemonHooks.legends.values().forEach(m -> m.keySet().forEach(sp -> legends.put(sp, CobblemonHooks.legendWeight(sp))));
        var list = new ArrayList<Entry>();
        for (var sp : PokemonSpecies.getImplemented()) {
            boolean legend = sp.getLabels().contains("legendary") || sp.getLabels().contains("mythical");
            if (legend && !legends.containsKey(sp)) continue;   // 1시간 출현에 안 나오는 전설(배틀 전용 등)은 뺌
            var f = forms.get(sp);
            list.add(new Entry(sp, f == null ? List.of(List.of()) : List.copyOf(f), legend ? legends.get(sp) : NORMAL, legend));
        }
        pool = list;
        total = list.stream().mapToInt(Entry::weight).sum();
        legendTotal = list.stream().filter(Entry::legend).mapToInt(Entry::weight).sum();
        PokeServer.LOG.info("미라클 교환 목록: {}종 (전설·환상 {}종, 전설이 나올 확률 {}%)", list.size(), legends.size(), String.format("%.2f", 100.0 * legendTotal / total));
    }

    static int info(ServerPlayer p) {
        p.sendSystemMessage(Component.literal("── 미라클 교환 ──").withStyle(ChatFormatting.GOLD));
        p.sendSystemMessage(Component.literal("파티 포켓몬 하나를 보내면 같은 레벨의 무작위 포켓몬이 옵니다. 나머지(종·성격·개체값·특성·색 등)는 모두 무작위. 전설·환상도 드물게 나와요. 지닌 물건은 돌려받아요."));
        p.sendSystemMessage(Component.literal((left(p) > 0 ? "남은 횟수: " + left(p) + "번 (운영자가 줌)" : NONE)).withStyle(ChatFormatting.YELLOW));
        var party = Cobblemon.INSTANCE.getStorage().getParty(p);
        var line = Component.literal("보낼 포켓몬 고르기: ");
        for (int i = 0; i < 6; i++) {
            var mon = party.get(i);
            if (mon == null) continue;
            String cmd = "/미라클교환 " + (i + 1);
            line.append(Component.literal("[" + (i + 1) + " ").append(mon.getSpecies().getTranslatedName()).append(" Lv" + mon.getLevel() + "]").withStyle(st -> st.withColor(ChatFormatting.AQUA).withBold(true)
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, cmd))
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal("눌러서 이 포켓몬 보내기"))))).append(" ");
        }
        p.sendSystemMessage(line);
        return 1;
    }

    static int fail(ServerPlayer p, String msg) {
        p.sendSystemMessage(Component.literal("[미라클 교환] " + msg).withStyle(ChatFormatting.RED));
        return 0;
    }

    static int pick(ServerPlayer p, int slot) {
        if (left(p) <= 0) return fail(p, NONE);
        var mon = Cobblemon.INSTANCE.getStorage().getParty(p).get(slot - 1);
        if (mon == null) return fail(p, slot + "번 칸이 비어 있어요.");
        pending.put(p.getUUID(), mon.getUuid());
        p.sendSystemMessage(Component.literal("[미라클 교환] ").withStyle(ChatFormatting.GOLD)
                .append(mon.getSpecies().getTranslatedName().copy().append(" Lv" + mon.getLevel() + (mon.getShiny() ? " (색이 다름)" : "")
                        + " 을(를) 보낼까요? 보낸 포켓몬은 돌아오지 않아요. ").withStyle(ChatFormatting.WHITE))
                .append(Teleport.button("[보내기]", ChatFormatting.GREEN, "/미라클교환 확인")));
        return 1;
    }

    static int confirm(ServerPlayer p) {
        UUID id = pending.remove(p.getUUID());
        if (id == null) return fail(p, "먼저 /미라클교환 칸번호 로 보낼 포켓몬을 고르세요.");
        if (left(p) <= 0) return fail(p, NONE);
        if (BattleRegistry.getBattleByParticipatingPlayer(p) != null) return fail(p, "배틀 중에는 못 해요.");
        var party = Cobblemon.INSTANCE.getStorage().getParty(p);
        Pokemon give = null;
        for (int i = 0; i < 6; i++) if (party.get(i) != null && party.get(i).getUuid().equals(id)) give = party.get(i);
        if (give == null) return fail(p, "그 포켓몬이 이제 파티에 없어요. 다시 골라 주세요.");
        // 1. 받을 포켓몬을 먼저 다 만듦 (실패하면 아무것도 안 바뀜)
        if (pool == null) build(p.server);
        var rnd = p.getRandom();
        int r = rnd.nextInt(total);
        Entry e = pool.get(pool.size() - 1);
        for (var x : pool) if ((r -= x.weight()) < 0) { e = x; break; }
        var props = new PokemonProperties();
        props.setSpecies(e.sp().getResourceIdentifier().toString());
        props.setAspects(new HashSet<>(e.forms().get(rnd.nextInt(e.forms().size()))));
        props.setLevel(give.getLevel());
        Pokemon got = props.create();
        if (rnd.nextFloat() * Cobblemon.INSTANCE.getConfig().getShinyRate() < 1) got.setShiny(true);
        // 2. 보낼 포켓몬: 기록을 로그에 남기고(운영자가 되돌릴 수 있게) 꺼내 놓았으면 넣고, 지닌 물건은 돌려줌
        PokeServer.LOG.info("미라클 교환: {} 보냄 {} Lv{} → 받음 {} Lv{}{} / 보낸 포켓몬 NBT {}", p.getGameProfile().getName(), give.getSpecies().getName(), give.getLevel(),
                got.getSpecies().getName(), got.getLevel(), got.getShiny() ? " (색이 다름)" : "", give.saveToNBT(p.server.registryAccess(), new net.minecraft.nbt.CompoundTag()));
        if (give.getEntity() != null) give.recall();
        var held = give.removeHeldItem();
        if (!party.remove(give)) { if (!held.isEmpty()) give.swapHeldItem(held, false, false); return fail(p, "보내지 못했어요. 다시 해 주세요."); }
        party.add(got);
        if (!held.isEmpty() && !p.getInventory().add(held)) p.drop(held, false);
        add(p.server, p.getUUID(), -1);
        // 모두에게: 누가 무엇을 무엇으로 바꿨는지 (4.29.3 전설·환상이면 따로 눈에 띄게)
        var list = p.server.getPlayerList();
        if (e.legend()) {
            list.broadcastSystemMessage(Component.literal("★★★ 미라클 교환에서 전설의 포켓몬이 나왔다! ★★★").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD), false);
            list.broadcastSystemMessage(Component.literal("★ " + Nicknames.nick(p) + "님이 ").withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(give.getSpecies().getTranslatedName().copy().append(" Lv" + give.getLevel()).withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" 을(를) 보내고 ").withStyle(ChatFormatting.LIGHT_PURPLE))
                    .append(Component.literal(got.getShiny() ? "색이 다른 " : "").append(got.getSpecies().getTranslatedName()).append(" Lv" + got.getLevel()).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                    .append(Component.literal(" 을(를) 받았다!").withStyle(ChatFormatting.LIGHT_PURPLE)), false);
        } else list.broadcastSystemMessage(Component.literal("✦ [미라클 교환] " + Nicknames.nick(p) + "님이 ").withStyle(ChatFormatting.GOLD)
                .append(give.getSpecies().getTranslatedName().copy().append(" Lv" + give.getLevel()).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" → ").withStyle(ChatFormatting.GOLD))
                .append(Component.literal(got.getShiny() ? "색이 다른 " : "").withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(got.getSpecies().getTranslatedName().copy().append(" Lv" + got.getLevel()).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" (으)로 교환했다!").withStyle(ChatFormatting.GOLD)), false);
        p.sendSystemMessage(Component.literal("남은 미라클 교환: " + left(p) + "번").withStyle(ChatFormatting.GRAY));
        return 1;
    }
}
