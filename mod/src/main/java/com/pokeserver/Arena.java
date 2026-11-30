package com.pokeserver;

import com.cobblemon.mod.common.api.battles.model.PokemonBattle;
import com.cobblemon.mod.common.api.battles.model.actor.BattleActor;
import com.cobblemon.mod.common.api.events.battles.BattleStartedEvent;
import com.cobblemon.mod.common.api.storage.party.PartyStore;
import com.cobblemon.mod.common.api.storage.party.PlayerPartyStore;
import com.cobblemon.mod.common.battles.BattleBuilder;
import com.cobblemon.mod.common.battles.BattleFormat;
import com.cobblemon.mod.common.battles.BattleRegistry;
import com.cobblemon.mod.common.battles.DefaultActionResponse;
import com.cobblemon.mod.common.battles.SuccessfulBattleStart;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.util.PlayerExtensionsKt;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** 4.0.0 배틀 경기장 (poke:town, tools/build_world.py pvp_geom → storage poke:config pvp).
 *  경기장 안에서 플레이어끼리 배틀 신청(R)을 하면 바로 시작하지 않고 두 사람에게 준비 화면: 6:6 / 6:3(6마리 중 3마리), 나갈 순서.
 *  둘 다 준비하면 양 끝 자리로 옮기고 레벨 50·복제 파티로 시작 → 배틀이 끝나도 원래 포켓몬(체력·PP·지닌 물건)·테라스탈 오브 충전은 그대로.
 *  경기장엔 한 번에 한 배틀만 (준비 중 포함). 경기장 밖 배틀은 예전 그대로. */
final class Arena {
    private Arena() {}

    static final class Session {
        final UUID a, b;                 // a = 신청한 사람(형식을 정함, 북쪽 끝), b = 받은 사람(남쪽 끝)
        boolean six = true;              // true = 6:6, false = 6:3
        boolean picked;                  // 4.3.0: 신청한 사람이 형식을 먼저 골라야 포켓몬을 고름
        final List<UUID> orderA = new ArrayList<>(), orderB = new ArrayList<>();
        boolean readyA, readyB;
        int until;                       // 준비 화면 시간 제한 (틱)
        UUID battle;                     // 시작한 배틀 (null = 아직 준비 중)
        final Map<ItemStack, Integer> tera = new IdentityHashMap<>();   // 테라스탈 오브 → 시작 때 충전(손상값)
        Session(UUID a, UUID b, int now) { this.a = a; this.b = b; this.until = now + SETUP_TICKS; }
        boolean isA(ServerPlayer p) { return p.getUUID().equals(a); }
        List<UUID> order(ServerPlayer p) { return isA(p) ? orderA : orderB; }
        int need() { return six ? 6 : 3; }
    }

    static final int SETUP_TICKS = 20 * 180;   // 준비 화면 3분
    static Session cur;
    static boolean starting;                   // 우리가 시작하는 배틀 (BATTLE_STARTED_PRE에서 막지 않음)

    static CompoundTag cfg(MinecraftServer server) {
        return server.getCommandStorage().get(ResourceLocation.fromNamespaceAndPath("poke", "config")).getCompound("pvp");
    }

    static boolean inside(ServerPlayer p) {
        if (!p.level().dimension().location().toString().equals("poke:town")) return false;
        var c = cfg(p.server);
        return c.contains("x1") && p.getX() >= c.getInt("x1") && p.getX() <= c.getInt("x2") + 1 && p.getZ() >= c.getInt("z1") && p.getZ() <= c.getInt("z2") + 1;
    }

    static boolean isBattle(PokemonBattle b) {
        return cur != null && b.getBattleId().equals(cur.battle);
    }

    /** BATTLE_STARTED_PRE 맨 앞: 경기장 안 배틀 신청이면 막고 준비 화면을 띄움. @return 막았으면 true */
    static boolean intercept(BattleStartedEvent.Pre e) {
        if (starting) return false;
        var players = e.getBattle().getPlayers();
        if (players.stream().noneMatch(Arena::inside)) return false;
        e.cancel();
        if (cur != null) {
            e.setReason(Component.literal("경기장에서 다른 배틀(준비 포함)이 진행 중이에요. 끝난 뒤 신청해 주세요.").withStyle(ChatFormatting.RED));
            return true;
        }
        if (!e.getBattle().isPvP() || players.size() != 2 || !players.stream().allMatch(Arena::inside)) {
            e.setReason(Component.literal("경기장에서는 경기장 안 플레이어끼리만 배틀할 수 있어요.").withStyle(ChatFormatting.RED));
            return true;
        }
        // 신청한 사람 = 첫 번째 쪽 (코블몬 신청: 신청자가 side1)
        ServerPlayer a = players.get(0), b = players.get(1);
        cur = new Session(a.getUUID(), b.getUUID(), a.server.getTickCount());
        e.setReason(Component.literal("경기장 배틀 준비 화면에서 형식과 순서를 골라 주세요.").withStyle(ChatFormatting.YELLOW));
        send(a.server);
        return true;
    }

    // ── 경기장 배틀 신청 명령: /경기장신청 닉네임 → 상대가 [수락]을 누르면 둘 다 준비 화면 (코블몬 R 신청도 같은 화면으로) ──
    static final Map<UUID, UUID> INVITE = new HashMap<>();      // 받은 사람 → 신청한 사람
    static final Map<UUID, Integer> INVITE_UNTIL = new HashMap<>();

    static int challenge(ServerPlayer me, String name) {
        ServerPlayer other = Nicknames.find(me.server, name);
        String why = other == null ? "접속 중인 플레이어가 아니에요: " + name : other == me ? "자기 자신에게는 신청할 수 없어요."
                : !inside(me) || !inside(other) ? "두 사람 모두 배틀 경기장 안에 있어야 해요 (G 메뉴 → 워프 → 경기장)."
                : cur != null ? "경기장에서 다른 배틀(준비 포함)이 진행 중이에요." : null;
        if (why != null) { me.sendSystemMessage(Component.literal(why).withStyle(ChatFormatting.RED)); return 0; }
        INVITE.put(other.getUUID(), me.getUUID());
        INVITE_UNTIL.put(other.getUUID(), me.server.getTickCount() + 600);
        other.sendSystemMessage(Component.literal("[경기장] " + Nicknames.nick(me) + "님이 배틀을 신청했어요 ").withStyle(ChatFormatting.GOLD)
                .append(Teleport.button("[수락]", ChatFormatting.GREEN, "/경기장수락")).append(Component.literal(" (30초)").withStyle(ChatFormatting.GRAY)));
        me.sendSystemMessage(Component.literal("[경기장] " + Nicknames.nick(other) + "님에게 배틀을 신청했어요. (30초 안에 수락하면 준비 화면)").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    static int accept(ServerPlayer me) {
        UUID from = INVITE.remove(me.getUUID());
        Integer until = INVITE_UNTIL.remove(me.getUUID());
        ServerPlayer a = from == null ? null : me.server.getPlayerList().getPlayer(from);
        String why = a == null || until < me.server.getTickCount() ? "받은 경기장 배틀 신청이 없거나 30초가 지났어요."
                : !inside(me) || !inside(a) ? "두 사람 모두 배틀 경기장 안에 있어야 해요." : cur != null ? "경기장에서 다른 배틀이 진행 중이에요." : null;
        if (why != null) { me.sendSystemMessage(Component.literal(why).withStyle(ChatFormatting.RED)); return 0; }
        cur = new Session(a.getUUID(), me.getUUID(), me.server.getTickCount());
        send(me.server);
        return 1;
    }

    /** 준비 화면 버튼: six:1|0 (신청자만), order:uuid,uuid,..., ready:1|0, cancel */
    static void action(ServerPlayer p, String act) {
        var s = cur;
        if (s == null || s.battle != null || !(p.getUUID().equals(s.a) || p.getUUID().equals(s.b))) return;
        if (act.equals("cancel")) { cancel(p.server, Nicknames.nick(p) + "님이 경기장 배틀 준비를 취소했어요."); return; }
        if (act.startsWith("six:") && s.isA(p)) {
            s.six = act.endsWith("1");
            s.picked = true;
            s.readyA = s.readyB = false;
            for (var o : List.of(s.orderA, s.orderB)) while (o.size() > s.need()) o.remove(o.size() - 1);
        } else if (!s.picked) {
            return;   // 형식을 고르기 전엔 포켓몬·확정을 받지 않음
        } else if (act.startsWith("order:")) {
            var party = PlayerExtensionsKt.party(p);
            var o = s.order(p);
            o.clear();
            for (String id : act.substring(6).split(",")) {
                try {
                    UUID u = UUID.fromString(id);
                    if (party.get(u) != null && !o.contains(u) && o.size() < s.need()) o.add(u);
                } catch (IllegalArgumentException ignored) { }
            }
            if (s.isA(p)) s.readyA = false; else s.readyB = false;
        } else if (act.startsWith("ready:")) {
            boolean r = act.endsWith("1") && valid(s, p);
            if (s.isA(p)) s.readyA = r; else s.readyB = r;
        }
        if (s.readyA && s.readyB) start(p.server); else send(p.server);
    }

    /** 고른 수: 6:6은 파티 전부(6마리가 안 되면 있는 만큼), 6:3은 3마리(3마리가 안 되면 있는 만큼). */
    static boolean valid(Session s, ServerPlayer p) {
        int have = 0;
        for (var mon : PlayerExtensionsKt.party(p)) if (mon != null) have++;
        return !s.order(p).isEmpty() && s.order(p).size() == Math.min(s.need(), have);
    }

    static void send(MinecraftServer server) {
        var s = cur;
        if (s == null) return;
        ServerPlayer a = server.getPlayerList().getPlayer(s.a), b = server.getPlayerList().getPlayer(s.b);
        if (a == null || b == null) { cancel(server, "상대가 나가서 경기장 배틀 준비를 취소했어요."); return; }
        for (ServerPlayer p : List.of(a, b)) {
            ServerPlayer o = p == a ? b : a;
            var j = new JsonObject();
            j.addProperty("me", Nicknames.nick(p));
            j.addProperty("opp", Nicknames.nick(o));
            j.addProperty("oppId", o.getUUID().toString());   // 상대 얼굴(스킨)
            j.addProperty("host", p == a);
            j.addProperty("six", s.six);
            j.addProperty("picked", s.picked);
            j.addProperty("need", s.need());
            j.addProperty("ready", p == a ? s.readyA : s.readyB);
            j.addProperty("oppReady", p == a ? s.readyB : s.readyA);
            j.addProperty("left", Math.max(0, (s.until - server.getTickCount()) / 20));
            j.add("mine", team(p, true));
            j.add("theirs", team(o, false));
            var order = new JsonArray();
            s.order(p).forEach(u -> order.add(u.toString()));
            j.add("order", order);
            ServerPlayNetworking.send(p, new Net.ArenaOpen(j.toString()));
        }
    }

    static JsonArray team(ServerPlayer p, boolean ids) {
        var arr = new JsonArray();
        for (Pokemon mon : PlayerExtensionsKt.party(p)) {
            if (mon == null) continue;
            var o = new JsonObject();
            if (ids) o.addProperty("id", mon.getUuid().toString());
            // 이름: 별명이 있으면 그대로, 없으면 종 번역 키 (서버에서 글로 바꾸면 영어가 되므로 클라이언트가 한국어로)
            if (mon.getNickname() != null) o.addProperty("name", mon.getNickname().getString());
            else o.addProperty("key", "cobblemon.species." + mon.getSpecies().getResourceIdentifier().getPath() + ".name");
            o.addProperty("species", mon.getSpecies().getResourceIdentifier().toString());
            var asp = new JsonArray();   // 모습(이로치·폼) — 준비 화면 칸에 모델로 그림
            mon.getAspects().forEach(asp::add);
            o.add("aspects", asp);
            o.addProperty("lv", mon.getLevel());
            arr.add(o);
        }
        return arr;
    }

    static void cancel(MinecraftServer server, String why) {
        var s = cur;
        cur = null;
        if (s == null) return;
        for (UUID id : List.of(s.a, s.b)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            ServerPlayNetworking.send(p, new Net.ArenaOpen(""));   // 빈 글 = 준비 화면 닫기
            p.sendSystemMessage(Component.literal(why).withStyle(ChatFormatting.YELLOW));
        }
    }

    static void start(MinecraftServer server) {
        var s = cur;
        ServerPlayer a = server.getPlayerList().getPlayer(s.a), b = server.getPlayerList().getPlayer(s.b);
        if (a == null || b == null || !inside(a) || !inside(b)) { cancel(server, "두 사람 모두 경기장 안에 있어야 시작할 수 있어요."); return; }
        var c = cfg(server);
        ServerLevel town = (ServerLevel) a.level();
        for (var pe : List.of(Map.entry(a, c.getCompound("a")), Map.entry(b, c.getCompound("b")))) {
            var t = pe.getValue();
            pe.getKey().teleportTo(town, t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getFloat("yaw"), 0);
            ServerPlayNetworking.send(pe.getKey(), new Net.ArenaOpen(""));
        }
        Map<ServerPlayer, PartyStore> stores = new HashMap<>();
        for (ServerPlayer p : List.of(a, b)) {
            var store = new PlayerPartyStore(p.getUUID());
            int i = 0;
            for (UUID id : s.order(p)) store.set(i++, PlayerExtensionsKt.party(p).get(id).clone(true, server.registryAccess()));
            stores.put(p, store);
            snapshotTera(s, p);
        }
        var base = BattleFormat.Companion.getGEN_9_SINGLES();
        var format = base.copy(base.getMod(), base.getBattleType(), base.getRuleSet(), base.getGen(), 50);   // 모든 포켓몬 레벨 50
        starting = true;
        try {
            var result = BattleBuilder.INSTANCE.pvp1v1(a, b, null, null, format, true, true, stores::get);
            if (result instanceof SuccessfulBattleStart ok) {
                s.battle = ok.getBattle().getBattleId();
                for (ServerPlayer p : List.of(a, b))
                    p.sendSystemMessage(Component.literal("[경기장] " + Nicknames.nick(a) + " vs " + Nicknames.nick(b) + " · " + (s.six ? "6:6" : "6:3")
                            + " · 레벨 50 (끝나면 원래대로)").withStyle(ChatFormatting.GOLD));
            } else {
                cancel(server, "경기장 배틀을 시작하지 못했어요 (기절하지 않은 포켓몬이 있는지 확인해 주세요).");
            }
        } finally {
            starting = false;
        }
    }

    /** 테라스탈 오브는 쓰면 닳음(Mega Showdown) → 경기장 배틀 시작 때 값을 기억했다가 끝나면 되돌림. */
    static void snapshotTera(Session s, ServerPlayer p) {
        var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, ResourceLocation.fromNamespaceAndPath("mega_showdown", "tera_orb"));
        for (ItemStack st : p.getInventory().items) if (!st.isEmpty() && st.is(tag)) s.tera.put(st, st.getDamageValue());
        try {   // 장신구 칸 (Mega Showdown이 찾는 것과 같은 방법)
            var st = (ItemStack) Class.forName("com.github.yajatkaul.mega_showdown.utils.AccessoriesUtils")
                    .getMethod("findFirstItemWithTag", net.minecraft.world.entity.LivingEntity.class, net.minecraft.tags.TagKey.class).invoke(null, p, tag);
            if (st != null && !st.isEmpty()) s.tera.put(st, st.getDamageValue());
        } catch (ReflectiveOperationException | LinkageError ex) {
            PokeServer.LOG.warn("테라스탈 오브 찾기 실패: {}", ex.toString());
        }
    }

    /** 1초마다: 준비 시간 초과, 배틀이 끝났으면 정리(테라스탈 오브 되돌리기). */
    static void tick(MinecraftServer server) {
        var s = cur;
        if (s == null) return;
        if (s.battle == null) {
            if (server.getTickCount() > s.until) cancel(server, "준비 시간(3분)이 지나 경기장 배틀을 취소했어요.");
            else if (server.getTickCount() % 100 == 0) send(server);   // 남은 시간 갱신
            return;
        }
        PokemonBattle b = BattleRegistry.getBattle(s.battle);
        if (b != null && !b.getEnded()) return;
        s.tera.forEach((st, dmg) -> st.setDamageValue(dmg));
        cur = null;
    }

    // ── 5. 플레이어 배틀 턴 시간 제한 (경기장 밖 포함) ──
    static final int TURN_SECONDS = 60;
    static final Map<UUID, Integer> DEADLINE = new HashMap<>();   // 플레이어 → 고를 시간이 끝나는 틱

    /** 1초마다: 플레이어끼리 배틀에서 내가 고를 차례면 남은 초를 보내고, 다 지나면 첫 번째로 가능한 행동(쇼다운 default)을 대신 고름. */
    static void turnTimer(MinecraftServer server) {
        int now = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PokemonBattle b = BattleRegistry.getBattleByParticipatingPlayer(p);
            BattleActor me = null;
            if (b != null && b.isPvP() && !b.getEnded())
                for (BattleActor actor : b.getActors()) if (actor.getPlayerUUIDs().iterator().hasNext() && actor.getPlayerUUIDs().iterator().next().equals(p.getUUID())) me = actor;
            if (me == null || !me.getMustChoose() || me.getRequest() == null) {
                if (DEADLINE.remove(p.getUUID()) != null) ServerPlayNetworking.send(p, new Net.BattleTimer(-1));
                continue;
            }
            int end = DEADLINE.computeIfAbsent(p.getUUID(), k -> now + TURN_SECONDS * 20);
            int left = (end - now + 19) / 20;
            if (left > 0) { ServerPlayNetworking.send(p, new Net.BattleTimer(left)); continue; }
            DEADLINE.remove(p.getUUID());
            ServerPlayNetworking.send(p, new Net.BattleTimer(-1));
            p.sendSystemMessage(Component.literal("[배틀] 시간(" + TURN_SECONDS + "초)이 지나 자동으로 골랐어요.").withStyle(ChatFormatting.YELLOW));
            me.setActionResponses(Collections.nCopies(Math.max(1, me.getActivePokemon().size()), new DefaultActionResponse()));
        }
    }
}
