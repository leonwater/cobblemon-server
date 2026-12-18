package com.pokeserver;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.pokemon.Pokemon;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** 4.30.1 포켓몬 선택권: 운영자가 보상으로 줌 (/pokeserver pickticket give). 4.30.2부터 받은 사람이 우클릭 → 채팅에 도감번호 → 모습 버튼 → 받음.
 *  전설·환상·울트라비스트·패러독스 제외, 진화형이면 가장 처음 모습, 레벨 1, 성격·개체값·특성·성별·색은 랜덤 (야생과 같은 확률). */
final class PickTicket {
    private PickTicket() {}

    static final String TAG = "poke_pick_ticket";

    static ItemStack stack() {
        ItemStack st = new ItemStack(Items.PAPER);
        CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.putBoolean(TAG, true));
        st.set(DataComponents.CUSTOM_NAME, Component.literal("포켓몬 선택권").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.AQUA)));
        st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        st.set(DataComponents.LORE, new ItemLore(java.util.List.of(
                Component.literal("우클릭 → 채팅에 도감번호를 입력하면 그 포켓몬을 받아요").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.literal("전설·환상·울트라비스트·패러독스 제외 · 첫 진화 단계 · 레벨 1").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
        return st;
    }

    static boolean is(ItemStack st) {
        var d = st.get(DataComponents.CUSTOM_DATA);
        return d != null && d.contains(TAG);
    }

    // ── 위조·복사 막기 (선택권·이로치 변경권 같이 씀): 한 장마다 고유 번호를 넣고, 서버(ServerData.vouchers)가 발급했고 안 쓴 번호만 받음.
    //    직접 만든 아이템(번호 없음·모르는 번호), 복사한 아이템(같은 번호: 한 장 쓰면 나머지는 무효)은 쓸 수 없고 가방에서 치움 ──
    static ItemStack issue(net.minecraft.server.MinecraftServer s, ItemStack proto, String tag) {
        String id = java.util.UUID.randomUUID().toString();
        ItemStack st = proto.copyWithCount(1);
        CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.putString(tag, id));
        var d = ServerData.get(s);
        d.vouchers.add(id);
        d.setDirty();
        return st;
    }

    static String serial(ItemStack st, String tag) {
        var d = st.get(DataComponents.CUSTOM_DATA);
        return d == null ? "" : d.copyTag().getString(tag);
    }

    static boolean valid(net.minecraft.server.MinecraftServer s, ItemStack st, String tag) {
        String id = serial(st, tag);
        return !id.isEmpty() && st.getCount() == 1 && ServerData.get(s).vouchers.contains(id);
    }

    /** 가방(인벤토리 전체)의 첫 진짜 한 장 칸, 없으면 -1. 가짜·이미 쓴 것은 치우고 로그에 남김. */
    static int find(ServerPlayer p, String tag, String what) {
        var inv = p.getInventory();
        int found = -1, fake = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            var d = st.get(DataComponents.CUSTOM_DATA);
            if (d == null || !d.contains(tag)) continue;
            if (found < 0 && valid(p.server, st, tag)) { found = i; continue; }
            if (valid(p.server, st, tag)) continue;   // 진짜 두 번째 장
            fake += st.getCount();
            PokeServer.LOG.warn("가짜·이미 쓴 {} 치움: {} 칸 {} {}장 번호 '{}'", what, p.getGameProfile().getName(), i, st.getCount(), serial(st, tag));
            inv.setItem(i, ItemStack.EMPTY);
        }
        if (fake > 0) p.sendSystemMessage(Component.literal("가짜이거나 이미 쓴 " + what + " " + fake + "장을 치웠어요.").withStyle(ChatFormatting.RED));
        return found;
    }

    /** 그 칸의 한 장을 씀 (번호를 지움 → 같은 번호 복사본도 무효). */
    static void spend(ServerPlayer p, int slot, String tag) {
        ItemStack st = p.getInventory().getItem(slot);
        var d = ServerData.get(p.server);
        d.vouchers.remove(serial(st, tag));
        d.setDirty();
        st.shrink(1);
    }

    /** /pokeserver pickticket give 개수 이름 */
    static int give(CommandSourceStack src, int n, String who) {
        ServerPlayer t = Nicknames.find(src.getServer(), who);
        if (t == null) { src.sendFailure(Component.literal("접속 중인 플레이어가 아니에요: " + who)); return 0; }
        for (int i = 0; i < n; i++) {
            ItemStack st = issue(src.getServer(), stack(), TAG);
            if (!t.getInventory().add(st)) t.drop(st, false);
        }
        t.sendSystemMessage(Component.literal("포켓몬 선택권 " + n + "장을 받았어요! 우클릭하고 채팅에 도감번호를 입력하면 그 포켓몬을 받아요.").withStyle(ChatFormatting.AQUA));
        PokeServer.LOG.info("포켓몬 선택권 지급: {} {}장 (by {})", t.getGameProfile().getName(), n, src.getTextName());
        src.sendSuccess(() -> Component.literal("포켓몬 선택권 " + n + "장 → " + Nicknames.nick(t)), true);
        return n;
    }

    // ── 4.30.2 플레이어가 직접 씀: 선택권 우클릭 → 채팅에 도감번호 → 모습 고르기 버튼(/선택권 받기 N) → 지급 ──
    static final java.util.Map<java.util.UUID, Long> WAIT = new java.util.HashMap<>();                 // 도감번호를 기다리는 사람 → 끝나는 틱
    static final java.util.Map<java.util.UUID, java.util.List<FormData>> CHOICE = new java.util.HashMap<>();   // 고를 수 있는 모습

    /** 서버 시작 때 한 번 (명령 등록은 /reload마다 다시 불려서 이벤트가 겹치므로 여기서). */
    static void init() {
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!level.isClientSide() && player instanceof ServerPlayer p && is(p.getItemInHand(hand))) {
                start(p);
                return net.minecraft.world.InteractionResultHolder.success(player.getItemInHand(hand));
            }
            return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
        });
        // 기다리는 중인 사람의 채팅은 모두에게 보내지 않고 도감번호로 씀
        net.fabricmc.fabric.api.message.v1.ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((msg, p, params) -> {
            Long until = WAIT.get(p.getUUID());
            if (until == null) return true;
            if (until < p.server.getTickCount()) { WAIT.remove(p.getUUID()); return true; }
            String t = msg.signedContent().trim();
            p.server.execute(() -> chose(p, t));
            return false;
        });
    }

    static void tell(ServerPlayer p, String msg, ChatFormatting c) {
        p.sendSystemMessage(Component.literal("[포켓몬 선택권] " + msg).withStyle(c));
    }

    static void start(ServerPlayer p) {
        if (find(p, TAG, "포켓몬 선택권") < 0) return;   // 가짜·쓴 것: find가 치우고 알림
        WAIT.put(p.getUUID(), (long) p.server.getTickCount() + 20 * 60);
        CHOICE.remove(p.getUUID());
        tell(p, "받고 싶은 포켓몬의 도감번호를 채팅창에 입력하세요 (예: 6 → 파이리). 1분 안에, 그만두려면 '취소'.", ChatFormatting.AQUA);
        tell(p, "전설·환상·울트라비스트·패러독스 제외 · 진화형은 가장 처음 단계 · 레벨 1 · 나머지는 랜덤", ChatFormatting.GRAY);
    }

    static void chose(ServerPlayer p, String text) {
        if (text.equals("취소")) { WAIT.remove(p.getUUID()); tell(p, "취소했어요. 선택권은 그대로 있어요.", ChatFormatting.GRAY); return; }
        if (!text.matches("\\d{1,4}")) { tell(p, "도감번호를 숫자로만 입력하세요 (예: 25). 그만두려면 '취소'.", ChatFormatting.RED); return; }
        int n = Integer.parseInt(text);
        com.cobblemon.mod.common.pokemon.Species sp = null;
        for (var x : com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getImplemented()) if (x.getNationalPokedexNumber() == n) sp = x;
        if (sp == null) { tell(p, n + "번 포켓몬은 서버에 없어요. 다른 번호를 입력하세요.", ChatFormatting.RED); return; }
        if (sp.getLabels().stream().anyMatch(CobblemonHooks.STRONG::contains)) { tell(p, "전설·환상·울트라비스트·패러독스는 고를 수 없어요. 다른 번호를 입력하세요.", ChatFormatting.RED); return; }
        // 고를 수 있는 모습: 배틀 전용·거다이맥스·진화 차이만 있는 것 빼고, 가장 처음 진화 단계로 바꾼 뒤 겹치는 것 하나로
        var list = new java.util.ArrayList<FormData>();
        for (var f : sp.getForms().isEmpty() ? java.util.List.of(sp.getStandardForm()) : sp.getForms()) {
            if (f.getName().endsWith("-Bias") || f.getAspects().stream().anyMatch(a -> CobblemonHooks.BATTLE_ONLY.contains(a) || a.contains("gmax"))) continue;
            FormData b = base(f);
            if (b.getSpecies().getLabels().stream().anyMatch(CobblemonHooks.STRONG::contains) || list.contains(b)) continue;
            list.add(b);
        }
        if (list.isEmpty()) { tell(p, "그 포켓몬은 고를 수 없어요. 다른 번호를 입력하세요.", ChatFormatting.RED); return; }
        WAIT.remove(p.getUUID());
        CHOICE.put(p.getUUID(), list);
        var line = Component.literal("[포켓몬 선택권] 누르면 선택권 1장을 쓰고 받아요: ").withStyle(ChatFormatting.AQUA);
        for (int i = 0; i < list.size(); i++) {
            String cmd = "/선택권 받기 " + (i + 1);
            line.append(Component.literal("[").append(label(list.get(i))).append("]").withStyle(st -> st.withColor(ChatFormatting.YELLOW).withBold(true)
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, cmd))
                    .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT, Component.literal("눌러서 받기"))))).append(" ");
        }
        p.sendSystemMessage(line);
    }

    /** 가장 처음 진화 단계 (지역 폼은 지역 폼 그대로: 알로라 나인테일 → 알로라 식스테일). */
    static FormData base(FormData fd) {
        String formName = fd.getName();
        for (int guard = 0; fd.getPreEvolution() != null && guard < 5; guard++) fd = fd.getPreEvolution().getForm();
        if (fd == fd.getSpecies().getStandardForm()) for (var x : fd.getSpecies().getForms()) if (x.getName().equals(formName)) fd = x;
        return fd;
    }

    /** 받는 사람 화면에서 한국어로 보이게 번역 키 그대로 (서버에서 문자열로 바꾸면 영어). */
    static net.minecraft.network.chat.MutableComponent label(FormData fd) {
        var name = fd.getSpecies().getTranslatedName().copy();
        return fd == fd.getSpecies().getStandardForm() ? name : Component.literal(CobblemonHooks.formKo(fd.getSpecies(), fd.getName()) + " ").append(name);
    }

    static void register(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> d) {
        d.register(net.minecraft.commands.Commands.literal("선택권").then(net.minecraft.commands.Commands.literal("받기")
                .then(net.minecraft.commands.Commands.argument("n", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 99))
                        .executes(c -> take(c.getSource().getPlayerOrException(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "n"))))));
    }

    static int take(ServerPlayer p, int i) {
        var list = CHOICE.get(p.getUUID());
        if (list == null || i > list.size()) { tell(p, "먼저 선택권을 우클릭하고 도감번호를 입력하세요.", ChatFormatting.RED); return 0; }
        FormData fd = list.get(i - 1);
        int slot = find(p, TAG, "포켓몬 선택권");
        if (slot < 0) { CHOICE.remove(p.getUUID()); tell(p, "가방에 포켓몬 선택권이 없어요.", ChatFormatting.RED); return 0; }
        Pokemon mon = CobblemonHooks.make(fd.getSpecies(), fd.getAspects(), 1);
        if (p.getRandom().nextFloat() * Cobblemon.INSTANCE.getConfig().getShinyRate() < 1) mon.setShiny(true);
        boolean ok = Cobblemon.INSTANCE.getStorage().getParty(p).add(mon) || Cobblemon.INSTANCE.getStorage().getPC(p).add(mon);
        if (!ok) { tell(p, "파티와 PC에 자리가 없어요. 자리를 비운 뒤 다시 누르세요.", ChatFormatting.RED); return 0; }
        spend(p, slot, TAG);   // 넣은 뒤에 씀 (못 넣으면 선택권 그대로)
        CHOICE.remove(p.getUUID());
        var what = Component.literal(mon.getShiny() ? "색이 다른 " : "").append(label(fd)).append(" Lv1");
        PokeServer.LOG.info("포켓몬 선택권 사용: {} ← {} 모습 {}{}", p.getGameProfile().getName(), mon.getSpecies().getName(), mon.getForm().getName(), mon.getShiny() ? " 색이 다름" : "");
        p.server.getPlayerList().broadcastSystemMessage(Component.literal("✦ " + Nicknames.nick(p) + "님이 포켓몬 선택권으로 ").append(what.withStyle(ChatFormatting.YELLOW)).append(" 을(를) 받았다!").withStyle(ChatFormatting.AQUA), false);
        return 1;
    }
}
