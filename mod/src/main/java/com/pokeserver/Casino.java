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
 *  게임은 Cobblemon MiniGames 모드(아케이드 코인)로 하고, 코인은 환전소에서 돈으로 사고 되팖 (되팔 땐 조금 싸게). 경품 교환소는 코인으로 삼.
 *  게임 판돈·상금은 mixin/CasinoCoinMixin → onBet·onWin (판돈 상한, 상금 상한, 카지노 칭호 기록). */
public final class Casino {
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

    /** 손에 든 코인 + 코인 케이스 안 코인 (클라이언트도 씀: 환전소 판매 탭의 "보유 N개"). MiniGames CoinEconomy와 같은 칸을 셈. */
    static long coinCount(net.minecraft.world.entity.player.Player p) {
        long n = 0;
        var inv = p.getInventory();
        for (var list : java.util.List.of(inv.items, inv.offhand))
            for (ItemStack s : list) {
                String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
                if (id.equals("cobblemonminigames:arcade_coin")) n += s.getCount();
                else if (id.equals("cobblemonminigames:arcade_coin_case")) n += s.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getInt("ArcadeCoins");
            }
        return n;
    }

    // ── 게임 판돈·상금 (CasinoCoinMixin이 MiniGames CoinEconomy.consumeArcadeCoins·giveArcadeCoins 앞에서 부름) ──
    /** 플레이어가 판돈을 고르는 게임 (블랙잭·더비): 한 번에 거는 코인 상한. 나머지 게임은 config.yml의 정해진 값. */
    static final long MIN_BET = 10;   // 두 게임 모두 10코인 단위 (모드 고정)
    static long maxBet(net.minecraft.server.MinecraftServer s) { return ServerData.get(s).casinoMaxBet; }
    private static final Map<String, Long> LAST_BET = new HashMap<>();   // "uuid/게임" → 마지막으로 건 코인 (상금 배율 계산)
    private static final Map<String, Long> LAST_PLAY = new HashMap<>();  // "uuid/게임" → 마지막으로 판수를 센 시각 (슬롯 3코인 등은 한 판)

    /** 지금 코인을 쓰는 게임 이름 (MiniGames games 패키지 이름: slotmachine, blackjack, derby, roulette, voltorbflip …), 게임이 아니면 null (우리 상점 등). */
    static String game() {
        return StackWalker.getInstance().walk(fs -> fs.map(f -> f.getClassName())
                .filter(c -> c.startsWith("com.barto.cobblemonminigames.games.")).findFirst()
                .map(c -> c.substring("com.barto.cobblemonminigames.games.".length()).split("\\.")[0]).orElse(null));
    }

    /** 게임이 코인을 걷기 직전. false면 걷지 않음 (게임이 "NO COINS"로 처리). */
    public static boolean onBet(ServerPlayer p, long amount) {
        String g = game();
        if (g == null || amount <= 0) return true;
        if ((g.equals("blackjack") || g.equals("derby")) && amount > maxBet(p.server)) {
            p.displayClientMessage(Component.literal("한 번에 최대 " + maxBet(p.server) + "코인까지 걸 수 있어요.").withStyle(ChatFormatting.RED), true);
            return false;
        }
        long before = coins(p);
        if (before < amount) return true;   // 어차피 모자라 실패
        String k = p.getUUID() + "/" + g;
        LAST_BET.put(k, amount);
        long now = System.currentTimeMillis();
        if (now - LAST_PLAY.getOrDefault(k, 0L) > 3000) Titles.add(p, "casino_play", 1);
        LAST_PLAY.put(k, now);
        if (before >= 100 && before == amount) Titles.add(p, "casino_broke", 1);   // 100코인 넘게 가진 채 전부를 한 번에 검 (잔액 0)
        return true;
    }

    /** 게임이 상금을 주기 직전: 고친 상금을 돌려줌. 더비 잉어킹(원래 999,999,999코인)은 건 코인의 10배까지. */
    public static long onWin(ServerPlayer p, long amount) {
        String g = game();
        if (g == null || amount <= 0) return amount;
        long bet = LAST_BET.getOrDefault(p.getUUID() + "/" + g, 0L);
        if (g.equals("derby")) {
            amount = Math.min(amount, Math.max(bet, MIN_BET) * 10);
            if (bet > 0 && amount >= bet * 5) Titles.add(p, "casino_longshot", 1);
        }
        if (g.equals("slotmachine") && amount >= 300 || g.equals("roulette") && bet > 0 && amount >= bet * 12) Titles.add(p, "casino_jackpot", 1);   // 슬롯 7·7·7 = 300, 룰렛 12배
        if (g.equals("voltorbflip") && voltorbTop(p)) Titles.add(p, "casino_flip", 1);
        if (amount >= 10000) PokeServer.LOG.info("카지노 큰 상금: {} {} {}코인 (건 코인 {})", p.getGameProfile().getName(), g, amount, bet);
        return amount;
    }

    /** 찌리리공 뒤집기 최고 단계(8)를 이겼나 (모드 세션을 리플렉션으로 봄, 실패하면 false). */
    private static boolean voltorbTop(ServerPlayer p) {
        try {
            Class<?> c = Class.forName("com.barto.cobblemonminigames.games.voltorbflip.VoltorbFlipController");
            Object session = c.getMethod("getSession$cobblemonminigames_common", ServerPlayer.class).invoke(c.getField("INSTANCE").get(null), p);
            Object game = session.getClass().getMethod("getGame").invoke(session);
            return (int) game.getClass().getMethod("getLevel").invoke(game) >= 8 && game.getClass().getMethod("getOutcome").invoke(game).toString().equals("WON");
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    // ── 경품 교환소 칭호: "pokeserver:title#casino_high" (사면 stats casino_buy_<id> = 1 → Titles가 그 칭호를 줌) ──
    static final Map<String, String[]> SHOP_TITLES = Map.of(
            "casino_coin", new String[]{"코인 수집가", "§e"}, "casino_high", new String[]{"하이롤러", "§6"}, "casino_owner", new String[]{"게임코너 오너", "§d"});

    static String titleId(String id) {
        return id.startsWith("pokeserver:title#") ? id.substring("pokeserver:title#".length()) : null;
    }

    static ItemStack titleStack(String t) {
        String[] n = SHOP_TITLES.get(t);
        if (n == null) return ItemStack.EMPTY;
        ItemStack st = new ItemStack(Items.NAME_TAG);
        st.set(DataComponents.CUSTOM_NAME, Component.literal(n[1] + "[" + n[0] + "]").withStyle(s -> s.withItalic(false)));
        st.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.List.of(
                Component.literal("칭호: 사면 바로 생겨요 (G 메뉴 → 칭호)").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        return st;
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

    // ── 4.30.4 미라클 교환 횟수권: 물건 없이 사면 바로 횟수가 늘어남 (칭호처럼, 위조할 물건이 없음) ──
    static final String MIRACLE = "pokeserver:miracle";

    static ItemStack miracleStack() {
        ItemStack st = new ItemStack(Items.PAPER);
        st.set(DataComponents.CUSTOM_NAME, Component.literal("미라클 교환 +1회").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.YELLOW)));
        st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        st.set(DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(java.util.List.of(
                Component.literal("사면 바로 미라클 교환 횟수가 늘어나요 (/미라클교환)").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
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
    }

    /** 서버 시작 때 한 번: 이로치 변경권 우클릭 (4.30.4 명령 등록 안에 있어 /reload마다 겹쳐 붙던 것을 옮김). */
    static void init() {
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!level.isClientSide() && player instanceof ServerPlayer p && isTicket(p.getItemInHand(hand))) info(p);
            return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
        });
    }

    static int tickets(ServerPlayer p) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (isTicket(s) && PickTicket.valid(p.server, s, TICKET)) n++;   // 4.30.1 서버가 발급한 것만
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
        int slot = PickTicket.find(p, TICKET, "이로치 변경권");   // 4.30.1 위조·복사본은 못 씀
        if (slot < 0) return fail(p, "이로치 변경권이 없어요.");
        PickTicket.spend(p, slot, TICKET);
        if (mon.getEntity() != null) mon.recall();
        mon.setShiny(true);
        PokeServer.LOG.info("이로치 변경권: {} → {} Lv{} ({})", p.getGameProfile().getName(), mon.getSpecies().getName(), mon.getLevel(), mon.getUuid());
        p.server.getPlayerList().broadcastSystemMessage(Component.literal("✦ [카지노] " + Nicknames.nick(p) + "님이 이로치 변경권으로 ").withStyle(ChatFormatting.LIGHT_PURPLE)
                .append(mon.getSpecies().getTranslatedName().copy().withStyle(ChatFormatting.GOLD)).append(" 을(를) 색이 다른 모습으로 바꿨다!"), false);
        return 1;
    }

}
