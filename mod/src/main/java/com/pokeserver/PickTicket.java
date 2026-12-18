package com.pokeserver;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.pokemon.PokemonProperties;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.HashSet;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** 4.30.1 포켓몬 선택권: 운영자가 보상으로 줌 (/pokeserver pickticket give). 받은 사람이 운영자에게 건네면
 *  운영자가 /pokeserver pickticket use 이름 포켓몬 → 운영자 가방의 선택권 1장을 쓰고 그 사람에게 포켓몬을 줌.
 *  전설·환상(1시간 전설 출현 종 포함) 제외, 진화형이면 가장 처음 모습, 레벨 1, 성격·개체값·특성·성별·색은 랜덤 (야생과 같은 확률). */
final class PickTicket {
    private PickTicket() {}

    static final String TAG = "poke_pick_ticket";

    static ItemStack stack() {
        ItemStack st = new ItemStack(Items.PAPER);
        CustomData.update(DataComponents.CUSTOM_DATA, st, t -> t.putBoolean(TAG, true));
        st.set(DataComponents.CUSTOM_NAME, Component.literal("포켓몬 선택권").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.AQUA)));
        st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        st.set(DataComponents.LORE, new ItemLore(java.util.List.of(
                Component.literal("운영자에게 건네면 원하는 포켓몬을 받아요").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)),
                Component.literal("전설·환상 제외 · 첫 진화 단계 · 레벨 1").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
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
        t.sendSystemMessage(Component.literal("포켓몬 선택권 " + n + "장을 받았어요! 운영자에게 건네면 원하는 포켓몬을 받을 수 있어요.").withStyle(ChatFormatting.AQUA));
        PokeServer.LOG.info("포켓몬 선택권 지급: {} {}장 (by {})", t.getGameProfile().getName(), n, src.getTextName());
        src.sendSuccess(() -> Component.literal("포켓몬 선택권 " + n + "장 → " + Nicknames.nick(t)), true);
        return n;
    }

    /** /pokeserver pickticket use 이름 포켓몬: 운영자 가방의 선택권(콘솔이면 받는 사람 가방의 것)을 1장 쓰고 포켓몬을 줌. */
    static int use(CommandSourceStack src, String args) {
        String[] a = args.trim().split("\\s+", 2);
        if (a.length < 2) { src.sendFailure(Component.literal("사용법: /pokeserver pickticket use 이름 포켓몬")); return 0; }
        ServerPlayer t = Nicknames.find(src.getServer(), a[0]);
        if (t == null) { src.sendFailure(Component.literal("접속 중인 플레이어가 아니에요: " + a[0])); return 0; }
        // 1. 포켓몬 정하기: 한국어·영어 이름, 폼 이름(알로라식스테일 등)
        String key = a[1].replace(" ", "");
        String id = CobblemonHooks.koNames().getOrDefault(key, key.toLowerCase(java.util.Locale.ROOT));
        String form = null;
        var f = CobblemonHooks.FORMS.get(CobblemonHooks.FORMS.containsKey(key) ? key : key.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9가-힣]", ""));
        if (f != null) { id = f[0]; form = f[1]; }
        var sp = id.matches("[a-z0-9_.-]+") ? com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(id) : null;
        if (sp == null || !sp.getImplemented()) { src.sendFailure(Component.literal("그런 포켓몬이 없어요: " + a[1])); return 0; }
        if (sp.getLabels().contains("legendary") || sp.getLabels().contains("mythical")) { src.sendFailure(Component.literal("전설·환상 포켓몬은 고를 수 없어요: " + a[1])); return 0; }
        FormData fd = sp.getStandardForm();
        if (form != null) for (var x : sp.getForms()) if (x.getName().equals(form)) fd = x;
        if (fd.getAspects().stream().anyMatch(CobblemonHooks.BATTLE_ONLY::contains)) { src.sendFailure(Component.literal("배틀 중에만 되는 모습은 고를 수 없어요: " + a[1])); return 0; }
        String formName = fd.getName();
        for (int guard = 0; fd.getPreEvolution() != null && guard < 5; guard++) fd = fd.getPreEvolution().getForm();   // 가장 처음 진화 단계로
        for (var x : fd.getSpecies().getForms()) if (x.getName().equals(formName) && fd == fd.getSpecies().getStandardForm()) fd = x;   // 지역 폼은 지역 폼 그대로 (알로라 나인테일 → 알로라 식스테일)
        // 2. 선택권 찾기 (아직 안 씀)
        ServerPlayer op = src.getPlayer();
        ServerPlayer holder = op != null ? op : t;
        int slot = find(holder, TAG, "포켓몬 선택권");
        if (slot < 0) { src.sendFailure(Component.literal(op != null ? "가방에 포켓몬 선택권이 없어요. 플레이어에게 선택권을 받은 뒤 쓰세요." : Nicknames.nick(t) + "님 가방에 포켓몬 선택권이 없어요.")); return 0; }
        // 3. 포켓몬 만들기 → 넣기 (파티가 차면 PC) → 성공하면 선택권 1장 씀
        var props = new PokemonProperties();
        props.setSpecies(fd.getSpecies().getResourceIdentifier().toString());
        props.setAspects(new HashSet<>(fd.getAspects()));
        props.setLevel(1);
        Pokemon mon = props.create();
        if (t.getRandom().nextFloat() * Cobblemon.INSTANCE.getConfig().getShinyRate() < 1) mon.setShiny(true);
        var party = Cobblemon.INSTANCE.getStorage().getParty(t);
        boolean ok = party.add(mon) || Cobblemon.INSTANCE.getStorage().getPC(t).add(mon);
        if (!ok) { src.sendFailure(Component.literal(Nicknames.nick(t) + "님 파티와 PC에 자리가 없어요.")); return 0; }
        spend(holder, slot, TAG);
        String fk = fd == fd.getSpecies().getStandardForm() ? "" : CobblemonHooks.formKo(fd.getSpecies(), fd.getName()) + " ";   // 지역 폼 이름 (알로라 등)
        Component name = Component.literal((mon.getShiny() ? "색이 다른 " : "") + fk).append(mon.getSpecies().getTranslatedName()).append(" Lv1");
        PokeServer.LOG.info("포켓몬 선택권 사용: {} ← {} (고른 것 {}, by {})", t.getGameProfile().getName(), mon.getSpecies().getName() + (fd.getAspects().isEmpty() ? "" : " " + fd.getAspects()) + (mon.getShiny() ? " 색이 다름" : ""), a[1], src.getTextName());
        t.sendSystemMessage(Component.literal("포켓몬 선택권으로 ").withStyle(ChatFormatting.AQUA).append(name.copy().withStyle(ChatFormatting.YELLOW)).append(Component.literal(" 을(를) 받았어요!").withStyle(ChatFormatting.AQUA)));
        src.sendSuccess(() -> Component.literal("선택권 사용: " + Nicknames.nick(t) + " ← ").append(name), true);
        return 1;
    }
}
