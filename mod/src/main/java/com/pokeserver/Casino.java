package com.pokeserver;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/** 4.30.0 카지노 (마을 차원의 닫힌 건물, tools/build_world.py CASINO): G 메뉴 → 카지노, 운영자가 열고 닫음.
 *  게임은 Cobblemon MiniGames 모드(아케이드 코인)로 하고, 코인은 환전소에서 돈으로만 삼 (되팔기 없음). 경품 교환소는 코인으로 삼. */
final class Casino {
    private Casino() {}

    /** 건물 칸 (tools/build_world.py CASINO와 같게). */
    static final int X1 = 5000, X2 = 5050, Z1 = -26, Z2 = 26;

    static boolean inside(ServerPlayer p) {
        return p.level().dimension().location().toString().equals("poke:town") && p.getX() >= X1 && p.getX() <= X2 + 1 && p.getZ() >= Z1 && p.getZ() <= Z2 + 1;
    }

    /** G 메뉴 → 카지노: 닫혀 있으면 막음 (운영자는 준비하려고 늘 들어감). */
    static boolean canEnter(ServerPlayer p) {
        if (ServerData.get(p.server).casinoOpen || Titles.op(p) == 1) return true;
        p.displayClientMessage(Component.literal("카지노는 지금 닫혀 있어요. 운영자가 열면 들어갈 수 있어요.").withStyle(ChatFormatting.RED), true);
        return false;
    }

    /** /pokeserver casino open|close: 닫을 때 안에 있는 사람은 광장으로 내보냄. */
    static int set(CommandSourceStack src, boolean open) {
        var server = src.getServer();
        var d = ServerData.get(server);
        d.casinoOpen = open;
        d.setDirty();
        server.getPlayerList().broadcastSystemMessage(Component.literal(open ? "[카지노] 카지노가 열렸어요! G키 → 워프 → 카지노" : "[카지노] 카지노가 닫혔어요.")
                .withStyle(open ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY), false);
        if (!open) for (var p : java.util.List.copyOf(server.getPlayerList().getPlayers()))
            if (inside(p) && Titles.op(p) != 1) Menu.run(p, "function poke:warp/fixed {key:\"hall\"}");
        src.sendSuccess(() -> Component.literal("카지노 " + (open ? "열림" : "닫힘")), true);
        return 1;
    }

    // ── 아케이드 코인 (MiniGames 모드의 CoinEconomy: 인벤토리 코인 + 코인 케이스 안 코인). 모드가 없으면 0·실패 ──
    private static Object eco;
    private static Method count, consume, give;

    private static boolean eco() {
        if (eco != null) return true;
        try {
            Class<?> c = Class.forName("com.barto.cobblemonminigames.arcade.economy.CoinEconomy");
            eco = c.getField("INSTANCE").get(null);
            count = c.getMethod("countArcadeCoins", ServerPlayer.class);
            consume = c.getMethod("consumeArcadeCoins", ServerPlayer.class, long.class);
            give = c.getMethod("tryGiveArcadeCoins", ServerPlayer.class, long.class);
            return true;
        } catch (ReflectiveOperationException ex) {
            PokeServer.LOG.warn("MiniGames 코인 연결 실패: {}", ex.toString());
            eco = null;
            return false;
        }
    }

    static long coins(ServerPlayer p) {
        try { return eco() ? (long) count.invoke(eco, p) : 0; } catch (ReflectiveOperationException ex) { return 0; }
    }

    static boolean takeCoins(ServerPlayer p, long n) {
        try { return eco() && (boolean) consume.invoke(eco, p, n); } catch (ReflectiveOperationException ex) { return false; }
    }

    /** 코인 주기: 코인 케이스 → 인벤토리 순 (모드가 넣을 자리가 모자라면 아무것도 안 넣고 false). */
    static boolean giveCoins(ServerPlayer p, long n) {
        try { return eco() && give.invoke(eco, p, n).toString().equals("SUCCESS"); } catch (ReflectiveOperationException ex) { return false; }
    }

    /** 환전소 상품 "pokeserver:coins#100" → 코인 100개 묶음 (0이면 코인 묶음이 아님). */
    static long bundle(String id) {
        return id.startsWith("pokeserver:coins#") ? Long.parseLong(id.substring("pokeserver:coins#".length())) : 0;
    }

    static ItemStack bundleStack(long n) {
        var rl = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemonminigames", "arcade_coin");
        ItemStack st = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl));
        if (st.isEmpty()) return st;
        st.set(DataComponents.CUSTOM_NAME, Component.literal("코인 " + n + "개").withStyle(st2 -> st2.withItalic(false).withColor(ChatFormatting.GOLD)));
        return st;
    }

    // ── 경품: 카지노에서 산 물건은 표시를 붙여 돈 상점에 못 팔게 (실력 게임으로 번 코인 → 경품 → 돈 막기) ──
    static final String MARK = "poke_casino";

    static ItemStack mark(ItemStack st) {
        CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.putBoolean(MARK, true));
        var lore = st.getOrDefault(DataComponents.LORE, net.minecraft.world.item.component.ItemLore.EMPTY);   // 원래 설명(변경권 사용법)은 두고 한 줄 더
        st.set(DataComponents.LORE, lore.withLineAdded(Component.literal("카지노 경품 (상점에 팔 수 없음)").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.LIGHT_PURPLE))));
        return st;
    }

    static boolean marked(ItemStack st) {
        var d = st.get(DataComponents.CUSTOM_DATA);
        return d != null && d.contains(MARK);
    }

    // ── 이로치 변경권: 들고 우클릭하거나 /이로치변경 → 파티 포켓몬 고르기 → 확인하면 색이 다른 모습으로 ──
    static final String TICKET = "poke_shiny_ticket";

    static ItemStack ticket() {
        ItemStack st = new ItemStack(Items.NETHER_STAR);
        CompoundTag t = new CompoundTag();
        t.putBoolean(TICKET, true);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        st.set(DataComponents.CUSTOM_NAME, Component.literal("이로치 변경권").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GOLD)));
        st.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.List.of(
                Component.literal("들고 우클릭: 파티 포켓몬 하나를 색이 다른 모습(이로치)으로").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        return st;
    }

    static boolean isTicket(ItemStack st) {
        var d = st.get(DataComponents.CUSTOM_DATA);
        return d != null && d.contains(TICKET);
    }

    static final Map<UUID, UUID> pending = new HashMap<>();   // 플레이어 → 확인을 기다리는 포켓몬

    static void register(CommandDispatcher<CommandSourceStack> d) {
        for (String name : new String[]{"이로치변경", "shinyticket"}) d.register(Commands.literal(name)
                .executes(c -> info(c.getSource().getPlayerOrException()))
                .then(Commands.literal("확인").executes(c -> confirm(c.getSource().getPlayerOrException())))
                .then(Commands.argument("slot", IntegerArgumentType.integer(1, 6))
                        .executes(c -> pick(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "slot")))));
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!level.isClientSide() && player instanceof ServerPlayer p && isTicket(p.getItemInHand(hand))) info(p);
            return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
        });
    }

    static int tickets(ServerPlayer p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (isTicket(s)) n += s.getCount();
        return n;
    }

    static int fail(ServerPlayer p, String msg) {
        p.sendSystemMessage(Component.literal("[이로치 변경권] " + msg).withStyle(ChatFormatting.RED));
        return 0;
    }

    static int info(ServerPlayer p) {
        if (tickets(p) == 0) return fail(p, "이로치 변경권이 없어요. 카지노 경품 교환소에서 코인으로 살 수 있어요.");
        var party = Cobblemon.INSTANCE.getStorage().getParty(p);
        var line = Component.literal("[이로치 변경권] 바꿀 포켓몬 고르기 (가진 변경권 " + tickets(p) + "장): ").withStyle(ChatFormatting.GOLD);
        for (int i = 0; i < 6; i++) {
            var mon = party.get(i);
            if (mon == null || mon.getShiny()) continue;
            line.append(Teleport.button("[" + (i + 1) + " " + mon.getSpecies().getTranslatedName().getString() + "]", ChatFormatting.AQUA, "/이로치변경 " + (i + 1))).append(" ");
        }
        p.sendSystemMessage(line);
        return 1;
    }

    static int pick(ServerPlayer p, int slot) {
        if (tickets(p) == 0) return fail(p, "이로치 변경권이 없어요.");
        var mon = Cobblemon.INSTANCE.getStorage().getParty(p).get(slot - 1);
        if (mon == null) return fail(p, slot + "번 칸이 비어 있어요.");
        if (mon.getShiny()) return fail(p, "이미 색이 다른 포켓몬이에요.");
        pending.put(p.getUUID(), mon.getUuid());
        p.sendSystemMessage(Component.literal("[이로치 변경권] ").withStyle(ChatFormatting.GOLD)
                .append(mon.getSpecies().getTranslatedName().copy().append(" Lv" + mon.getLevel() + " 을(를) 색이 다른 모습으로 바꿀까요? 변경권 1장을 써요. ").withStyle(ChatFormatting.WHITE))
                .append(Teleport.button("[바꾸기]", ChatFormatting.GREEN, "/이로치변경 확인")));
        return 1;
    }

    static int confirm(ServerPlayer p) {
        UUID id = pending.remove(p.getUUID());
        if (id == null) return fail(p, "먼저 /이로치변경 으로 바꿀 포켓몬을 고르세요.");
        if (BattleRegistry.getBattleByParticipatingPlayer(p) != null) return fail(p, "배틀 중에는 못 해요.");
        var party = Cobblemon.INSTANCE.getStorage().getParty(p);
        com.cobblemon.mod.common.pokemon.Pokemon mon = null;
        for (int i = 0; i < 6; i++) if (party.get(i) != null && party.get(i).getUuid().equals(id)) mon = party.get(i);
        if (mon == null) return fail(p, "그 포켓몬이 이제 파티에 없어요. 다시 골라 주세요.");
        if (mon.getShiny()) return fail(p, "이미 색이 다른 포켓몬이에요.");
        // 변경권을 먼저 쓰고(없으면 아무것도 안 바뀜) 바꿈
        boolean used = false;
        for (ItemStack s : p.getInventory().items) if (isTicket(s)) { s.shrink(1); used = true; break; }
        if (!used) return fail(p, "이로치 변경권이 없어요.");
        if (mon.getEntity() != null) mon.recall();
        mon.setShiny(true);
        PokeServer.LOG.info("이로치 변경권: {} → {} Lv{} ({})", p.getGameProfile().getName(), mon.getSpecies().getName(), mon.getLevel(), mon.getUuid());
        p.server.getPlayerList().broadcastSystemMessage(Component.literal("✦ [카지노] " + Nicknames.nick(p) + "님이 이로치 변경권으로 ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(mon.getSpecies().getTranslatedName().copy().withStyle(ChatFormatting.GOLD)).append(" 을(를) 색이 다른 모습으로 바꿨다!"), false);
        return 1;
    }

}
