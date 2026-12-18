package com.pokeserver;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.loader.api.FabricLoader;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PokeServer implements ModInitializer {
    /** 전설 자동 출현 간격(1시간)과 다음 출현 틱 (4.15.1: 마지막 출현·명령 1시간 뒤, -1 = 서버 켠 뒤 처음). Cobblemon 없는 시험 서버에서도 읽히게 여기 둠.
     *  4.17.0 매시간 LEGEND_CHANCE 확률, LEGEND_PITY번 연속 안 나오면 다음엔 꼭 (legendMiss는 서버를 다시 켜면 0부터) */
    static final int LEGEND_TICKS = Integer.getInteger("pokeserver.legendticks", 72000);   // 시험 때 -Dpokeserver.legendticks=200
    static final double LEGEND_CHANCE = 0.7;   // 4.29.4 50% → 70%
    /** 오래 보면 1시간에 전설이 나올 확률(%): 한 번 나온 뒤 다음이 나올 때까지 평균 시간의 역수 (LEGEND_PITY=2 기준 c + 2(1-c)c + 3(1-c)²). */
    static double legendRate() { double c = LEGEND_CHANCE, m = 1 - c; return 100 / (c + 2 * m * c + 3 * m * m); }
    static final String LEGEND_PCT = (int) Math.round(LEGEND_CHANCE * 100) + "%";
    static final int LEGEND_PITY = 2;
    static int nextLegend = -1, legendMiss = 0;

    public static final String ID = "pokeserver";
    public static final Logger LOG = LoggerFactory.getLogger(ID);

    /** 4.28.8 서버가 10초 넘게 멈추면 멈춘 코드 위치를 로그에 남김 (20초마다 다시). 마인크래프트 자체 감시는 60초에야 끄므로 그 전에 끄면 원인이 안 남음 */
    static void hangLog(net.minecraft.server.MinecraftServer server) {
        Thread main = Thread.currentThread();   // SERVER_STARTED는 서버 스레드에서 불림
        Thread t = new Thread(() -> {
            int last = -1; long since = 0, next = 10;
            while (server.isRunning()) {
                try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                int now = server.getTickCount();
                if (now != last) { last = now; since = System.currentTimeMillis(); next = 10; continue; }
                long sec = (System.currentTimeMillis() - since) / 1000;
                if (sec < next) continue;
                next += 20;
                Throwable where = new Throwable("멈춘 곳");
                where.setStackTrace(main.getStackTrace());
                LOG.warn("서버가 {}초째 멈춤", sec, where);
            }
        }, "pokeserver-hang-log");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onInitialize() {
        Reset.run();   // 월드를 열기 전에 (데이터팩·월드 로딩보다 먼저 실행됨)
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) { PickTicket.init(); Casino.init(); }   // 4.30.2 선택권 우클릭·채팅 도감번호
        PayloadTypeRegistry.playS2C().register(Net.ClaimPopup.TYPE, Net.ClaimPopup.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.ClaimConfirm.TYPE, Net.ClaimConfirm.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.ShopOpen.TYPE, Net.ShopOpen.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.Balance.TYPE, Net.Balance.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.Names.TYPE, Net.Names.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.TitlesOpen.TYPE, Net.TitlesOpen.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.Hud.TYPE, Net.Hud.CODEC);
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((h, s, server) -> {
            // 13. 초기화 뒤 맵을 짓는 동안(poke:state ready 0)은 운영자 말고는 못 들어옴 (짓기가 끝나면 ready 1)
            var state = server.getCommandStorage().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("poke", "state"));
            if (state.contains("ready") && state.getInt("ready") == 0 && !server.getPlayerList().isOp(h.player.getGameProfile())) {
                h.disconnect(net.minecraft.network.chat.Component.literal("서버를 준비하고 있어요 (초기화 뒤 맵을 짓는 중).\n1~2분 뒤 다시 접속해 주세요."));
                return;
            }
            Nicknames.join();
            ModCheck.joined(h.player);
            // 4.12.0 목장(알 낳는 곳)·PC 조합법을 레시피북에 열어 둠: 재료(PC·호퍼·판자·밀)를 다 모으기 전엔 안 떠서 "못 만든다"고 했음
            h.player.awardRecipesByKey(java.util.List.of(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemon", "pc"),
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemon", "pasture")));
        });
        // 4.10.0 차원을 옮기면 떨어지던 거리를 지움: 마인크래프트 tp는 낙하 거리를 그대로 두고 도착하자마자 땅에 닿은 걸로 쳐서,
        // 떨어지는 중(점프 포함)에 워프하면 도착지에서 낙하 피해로 죽고 광장에서 부활했음 ("농장으로 갔는데 광장" 버그)
        net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((p, from, to) -> p.resetFallDistance());
        // 4.8.0 야생·지옥·엔더·농장에서 죽고 부활하면 그곳 마지막 위치를 지움 → 다음 워프는 처음 자리 (죽은 자리 근처로 다시 가 또 죽던 것)
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            var d = old.level().dimension().location();
            if (!alive && d.getNamespace().equals("poke") && java.util.Set.of("wild", "nether", "end", "farm").contains(d.getPath()))
                Menu.run(now, "function poke:warp/forget {key:\"" + d.getPath() + "\"}");
        });
        PayloadTypeRegistry.playC2S().register(Net.ShopTrade.TYPE, Net.ShopTrade.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.BattleSpeed.TYPE, Net.BattleSpeed.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.BattleQuit.TYPE, Net.BattleQuit.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.MenuOpen.TYPE, Net.MenuOpen.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.MenuAction.TYPE, Net.MenuAction.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.Mods.TYPE, Net.Mods.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.ArenaOpen.TYPE, Net.ArenaOpen.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.ArenaAction.TYPE, Net.ArenaAction.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.BattleTimer.TYPE, Net.BattleTimer.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Net.Mods.TYPE, (m, ctx) -> ctx.player().server.execute(() -> ModCheck.report(ctx.player(), m.ids())));
        PayloadTypeRegistry.playS2C().register(Net.GymOpen.TYPE, Net.GymOpen.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.GenOpen.TYPE, Net.GenOpen.CODEC);
        PayloadTypeRegistry.playC2S().register(Net.GymPick.TYPE, Net.GymPick.CODEC);
        PayloadTypeRegistry.playS2C().register(Net.TutorialOpen.TYPE, Net.TutorialOpen.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Net.GymPick.TYPE,
                (m, ctx) -> ctx.player().server.execute(() -> Gym.pick(ctx.player(), m.n())));
        ServerPlayNetworking.registerGlobalReceiver(Net.MenuAction.TYPE,
                (m, ctx) -> ctx.player().server.execute(() -> Menu.action(ctx.player(), m.action())));
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) {
            CobblemonHooks.register();
            // 배틀 중에야 불러오는 클래스에 붙인 믹스인(MoveMemory·ImmuneMemory·TrainerZMove)이 어긋나면 배틀 도중이 아니라 서버를 켤 때 바로 드러나게
            for (String c : new String[]{"com.cobblemon.mod.common.battles.interpreter.instructions.MoveInstruction",
                    "com.cobblemon.mod.common.battles.interpreter.instructions.ImmuneInstruction", "com.gitlab.srcmc.rctapi.api.ai.RCTBattleAI"}) {
                try { Class.forName(c); } catch (ClassNotFoundException ignored) {}   // RCT가 없는 시험 서버
            }
            ServerPlayNetworking.registerGlobalReceiver(Net.BattleSpeed.TYPE, (m, ctx) -> ctx.player().server.execute(() -> CobblemonHooks.setSpeed(ctx.player(), m.speed())));
            ServerPlayNetworking.registerGlobalReceiver(Net.BattleQuit.TYPE, (m, ctx) -> ctx.player().server.execute(() -> CobblemonHooks.quitBattle(ctx.player())));
            ServerPlayNetworking.registerGlobalReceiver(Net.ArenaAction.TYPE, (m, ctx) -> ctx.player().server.execute(() -> Arena.action(ctx.player(), m.action())));
        }
        ServerPlayNetworking.registerGlobalReceiver(Net.ClaimConfirm.TYPE,
                (payload, ctx) -> ctx.player().server.execute(() -> Farms.claim(ctx.player(), payload.plot())));
        ServerPlayNetworking.registerGlobalReceiver(Net.ShopTrade.TYPE, (t, ctx) -> ctx.player().server.execute(
                () -> Shop.trade(ctx.player(), t.sell(), t.category(), t.item(), t.qty())));

        // 4.19.0 야생 바이옴을 지형에 맞춤 (청크를 처음 불러올 때 한 번)
        BiomeFix.init();
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Farms.load(); Shop.load(); Menu.load(); Gym.load(); ModCheck.load(); Plaza.start(server);
            hangLog(server);
            // 3. 렉 줄이기: server.properties가 기본값(10)이면 보이는 거리 8·처리 거리 6 (직접 바꿔 두었으면 그대로)
            if (server instanceof net.minecraft.server.dedicated.DedicatedServer ds) {
                var props = ds.getProperties();
                if (props.viewDistance == 10) server.getPlayerList().setViewDistance(8);
                if (props.simulationDistance == 10) server.getPlayerList().setSimulationDistance(6);
            }
        });
        ServerTickEvents.END_WORLD_TICK.register(level -> { if (Farms.isFarm(level)) Farms.tickEmpty(level); });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Plaza.tick(server);
            BiomeFix.tick(server);
            ItemCleaner.tick(server);
            // 데이터팩 warp/save_here가 봄: 광장 안이면 G 메뉴 "야생" 위치로 저장 안 함. 매 틱 갱신 → 광장에 도착한 바로 다음 틱부터 막힘 (거리 계산만이라 가벼움)
            for (var p : server.getPlayerList().getPlayers())
                if (Plaza.protects(p.level(), p.blockPosition())) p.addTag("poke.in_plaza"); else p.removeTag("poke.in_plaza");
            // 데이터팩 league/pads가 봄: 배틀 중이면 포기 발판이 안 먹음
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) { CobblemonHooks.tagBattling(server); CobblemonHooks.ACTION_SPEED.set(1); /* 안전장치: 연출 중 예외로 못 되돌려도 다음 틱엔 1배 */ if (server.getTickCount() % 2 == 0) CobblemonHooks.holdBattlePokemon(server); }
            if (server.getTickCount() % 100 == 0) { Farms.refreshLabels(server); Farms.forceLoad(server); }   // 농장 짓기(build/farm_run)가 forceload remove all을 하므로 다시 걺
            if (server.getTickCount() % 200 == 0 && FabricLoader.getInstance().isModLoaded("cobblemon"))   // 4.10.0 배지 받은 뒤 RCT 기록 맞추기 (10초마다)
                for (ServerPlayer p : server.getPlayerList().getPlayers()) { CobblemonHooks.syncRctBadges(p); com.cobblemon.mod.common.Cobblemon.INSTANCE.getStorage().getParty(p).forEach(CobblemonHooks::fixExperience); }
            if (server.getTickCount() % 20 == 0)   // 4.18.0 데이터팩 gym/try가 봄: 운영자는 순서·재도전 검사 없이 입장 (운영자 여부는 거의 안 바뀌어 1초마다)
                for (var p : server.getPlayerList().getPlayers()) if (Titles.op(p) == 1) p.addTag("poke.op"); else p.removeTag("poke.op");
            if (server.getTickCount() % 20 == 0) { Teleport.tick(server); ModCheck.tick(server); Nicknames.tick(server); Plaza.modes(server); Gym.unstick(server); }
            if (server.getTickCount() % 200 == 0 && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) CobblemonHooks.reapply(server);
            if (server.getTickCount() % 20 == 0 && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) { Arena.tick(server); Arena.turnTimer(server); CobblemonHooks.starterLocks(server); CobblemonHooks.countWild(server); CobblemonHooks.gimmickGear(server); CobblemonHooks.closeStuck(); }
            if (ServerData.get(server).legendsOn && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) CobblemonHooks.legendTick(server);
        });
        // 상인(poke.merchant) → 상점, 체육관 안내원(poke.gymguide) → 도전 목록, 세대 트레이너 안내원(poke.genguide) → 세대 목록, 오박사(poke.tutor) → 튜토리얼 설명 창 (Cobblemon NPC 스크립트 대신 직접 처리)
        net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            var tags = entity.getTags();
            boolean merchant = tags.contains("poke.merchant_poke") || tags.contains("poke.merchant_mc") || tags.contains("poke.merchant_casino") || tags.contains("poke.merchant_prize");
            if (level.isClientSide() || !(merchant || tags.contains("poke.gymguide") || tags.contains("poke.genguide") || tags.contains("poke.tutor")))
                return net.minecraft.world.InteractionResult.PASS;
            if (hit == null && hand == net.minecraft.world.InteractionHand.MAIN_HAND) {   // 우클릭 한 번에 한 번만
                if (merchant) Shop.open((ServerPlayer) player, tags.contains("poke.merchant_poke") ? "poke" : tags.contains("poke.merchant_casino") ? "casino"   // 4.30.0 카지노 환전소·경품 교환소
                        : tags.contains("poke.merchant_prize") ? Shop.COIN : "mc");
                else if (tags.contains("poke.tutor")) ServerPlayNetworking.send((ServerPlayer) player, Net.TutorialOpen.of((ServerPlayer) player));
                else if (tags.contains("poke.genguide")) Gym.openGens((ServerPlayer) player);
                else Gym.open((ServerPlayer) player);
            }
            return net.minecraft.world.InteractionResult.SUCCESS;   // 땅 보호 알림이 뜨지 않게 우리 NPC는 여기서 끝냄
        });
        Protection.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, env) -> {
            dispatcher.register(admin());
            Teleport.register(dispatcher);
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) { CobblemonHooks.registerSpectate(dispatcher); CobblemonHooks.registerSpawnInfo(dispatcher); MiracleTrade.register(dispatcher); Casino.register(dispatcher); PickTicket.register(dispatcher); }
            // 4·5. 명령어는 한국어·영어 둘 다 (같은 일)
            for (String name : new String[]{"money", "돈"}) dispatcher.register(Commands.literal(name).executes(PokeServer::balance));
            for (String name : new String[]{"spawn", "광장"}) dispatcher.register(Commands.literal(name).executes(c -> {
                Menu.run(c.getSource().getPlayerOrException(), "function poke:home"); return 1; }));
            for (String name : new String[]{"menu", "메뉴"}) dispatcher.register(Commands.literal(name).executes(c -> {
                Menu.action(c.getSource().getPlayerOrException(), "open"); return 1; }));
            for (String name : new String[]{"commands", "명령어"}) dispatcher.register(Commands.literal(name).executes(c -> {
                for (String line : HELP) c.getSource().sendSystemMessage(Component.literal(line).withStyle(line.startsWith("──") ? ChatFormatting.GOLD : ChatFormatting.WHITE));
                return 1; }));
            // 8. 초기화 (운영자만): /초기화 → 월드(맵)까지 전부 새로 (서버를 끄고 다음 시작 때), /초기화 닉네임 → 그 사람만
            for (String name : new String[]{"초기화", "reset"}) dispatcher.register(Commands.literal(name).requires(s -> s.hasPermission(2))
                    .executes(c -> { c.getSource().sendSuccess(() -> Component.literal("전체 초기화: 서버를 끄고, 다음에 켤 때 월드를 새로 시작합니다").withStyle(ChatFormatting.RED), true);
                        Menu.wipeAll(c.getSource().getServer()); return 1; })
                    .then(Commands.argument("player", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).suggests(Nicknames::suggest).executes(c -> {
                        String who = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "player");
                        ServerPlayer t = Nicknames.find(c.getSource().getServer(), who);
                        if (t == null) { c.getSource().sendFailure(Component.literal("접속 중인 플레이어가 아니에요: " + who)); return 0; }
                        Menu.wipe(t);
                        c.getSource().sendSuccess(() -> Component.literal("초기화: " + Nicknames.nick(t)).withStyle(ChatFormatting.RED), true);
                        return 1;
                    })));
            // /닉네임변경 대상 새닉네임 (운영자만): 한글은 따옴표 없이 못 쓰는 인자가 많아 "대상 새닉" 한 줄로 받아 띄어쓰기로 나눔 (닉네임엔 띄어쓰기가 없음)
            for (String name : new String[]{"setnick", "닉네임변경"}) dispatcher.register(Commands.literal(name).requires(s -> s.hasPermission(2))
                    .then(Commands.argument("player_and_nick", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).suggests(Nicknames::suggest).executes(c -> {
                        String[] w = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "player_and_nick").trim().split("\\s+");
                        if (w.length != 2) { c.getSource().sendFailure(Component.literal("사용법: /닉네임변경 대상 새닉네임")); return 0; }
                        ServerPlayer t = Nicknames.find(c.getSource().getServer(), w[0]);
                        if (t == null) { c.getSource().sendFailure(Component.literal("접속 중인 플레이어가 아니에요: " + w[0])); return 0; }
                        String old = Nicknames.nick(t), why = Nicknames.set(t, w[1]);
                        if (why != null) { c.getSource().sendFailure(Component.literal(why)); return 0; }
                        c.getSource().sendSuccess(() -> Component.literal("닉네임 변경: " + old + " → " + w[1]).withStyle(ChatFormatting.GREEN), true);
                        t.sendSystemMessage(Component.literal("운영자가 닉네임을 " + w[1] + "(으)로 바꿨어요.").withStyle(ChatFormatting.YELLOW));
                        return 1;
                    })));
            // 1. /공지 /announce 내용: 운영자(OP)만, 서버 전체 채팅에 공지
            // 4.0.0 배틀 경기장: /경기장신청 닉네임 (/arena), 받은 사람은 [수락] 버튼 (/경기장수락, /arenaaccept)
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) {
                for (String name : new String[]{"경기장신청", "arena"}) dispatcher.register(Commands.literal(name)
                        .then(Commands.argument("player", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).suggests(Nicknames::suggest)
                                .executes(c -> Arena.challenge(c.getSource().getPlayerOrException(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "player")))));
                for (String name : new String[]{"경기장수락", "arenaaccept"}) dispatcher.register(Commands.literal(name)
                        .executes(c -> Arena.accept(c.getSource().getPlayerOrException())));
            }
            for (String name : new String[]{"announce", "공지"}) dispatcher.register(Commands.literal(name).requires(s -> s.hasPermission(2))
                    .then(Commands.argument("message", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(c -> {
                        String msg = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "message");
                        c.getSource().getServer().getPlayerList().broadcastSystemMessage(Component.literal("[공지] ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                                .append(Component.literal(msg).withStyle(ChatFormatting.YELLOW)), false);
                        return 1;
                    })));
            // /송금 닉네임 금액 (닉네임은 한글도 되게 한 덩어리로 받아 마지막 칸을 금액으로)
            for (String name : new String[]{"pay", "송금"}) dispatcher.register(Commands.literal(name)
                    .then(Commands.argument("args", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).suggests(Nicknames::suggest).executes(PokeServer::pay)));
        });
        // 7. 칭호 "나무열매 명인": 다 자란 작물 수확 수
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, be) -> {
            if (state.getBlock() instanceof net.minecraft.world.level.block.CropBlock c && c.isMaxAge(state) && player instanceof net.minecraft.server.level.ServerPlayer sp)
                Titles.add(sp, "harvest", 1);
        });
        LOG.info("pokeserver loaded");
    }

    /** /명령어 (/commands) 와 G 메뉴 "명령어" 버튼이 보여 주는 목록. */
    static final String[] HELP = {"── 명령어 (한국어 / English) ──", "G 키: 메인 메뉴  ·  /메뉴 /menu",
            "/돈 /money: 잔액", "/송금 /pay 닉네임 금액: 돈 보내기", "/미라클교환 /miracle: 파티 포켓몬 하나를 같은 레벨의 무작위 포켓몬으로 (운영자가 준 횟수만큼)", "/이로치변경: 이로치 변경권으로 파티 포켓몬을 색이 다른 모습으로 (변경권은 카지노 경품)",
            "/가기 /tp 닉네임: 그 사람에게 이동 (상대 동의)", "/부르기 /tpa 닉네임: 내 쪽으로 부르기 (상대 동의)", "/관전 /spectate 닉네임: 그 사람의 배틀 관전", "/출현 /spawninfo 포켓몬: 나오는 곳·조건·확률 (예: /출현 리자몽)", "/checkspawn 등급: 지금 자리에서 나올 포켓몬·확률 (common·uncommon·rare·ultra-rare)",
            "/수락 /accept · /거절 /deny: 텔레포트 요청에 대답", "/광장 /spawn: 광장으로", "/명령어 /commands: 이 목록",
            "R 키: 포켓몬 꺼내기 · M 키: 상태창 · ↑↓: 파티 선택"};

    static int balance(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        long n = Money.get(p);
        c.getSource().sendSuccess(() -> Component.literal("잔액: " + Money.fmt(n)).withStyle(ChatFormatting.GOLD), false);
        return (int) Math.min(n, Integer.MAX_VALUE);
    }

    static int pay(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer from = c.getSource().getPlayerOrException();
        String args = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "args").trim();
        int sp = args.lastIndexOf(' ');
        long amount;
        try { amount = sp < 0 ? -1 : Long.parseLong(args.substring(sp + 1).replace(",", "")); } catch (NumberFormatException e) { amount = -1; }
        ServerPlayer to = sp < 0 ? null : Nicknames.find(from.server, args.substring(0, sp));
        if (to == null || amount < 1) { from.sendSystemMessage(Component.literal("사용법: /송금 닉네임 금액 (접속 중인 사람에게만)").withStyle(ChatFormatting.RED)); return 0; }
        if (from == to) { from.sendSystemMessage(Component.literal("자기 자신에게는 보낼 수 없습니다.").withStyle(ChatFormatting.RED)); return 0; }
        if (!Money.take(from, amount)) { from.sendSystemMessage(Component.literal("잔액이 부족합니다.").withStyle(ChatFormatting.RED)); return 0; }
        Money.add(from.server, to.getUUID(), amount);
        // 4.29.4 송금 내역: 보낸 사람·받은 사람 각자에게 시각·상대·금액·남은 잔액, 서버 로그에도
        String time = java.time.LocalTime.now(java.time.ZoneId.of("Asia/Seoul")).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        from.sendSystemMessage(Component.literal("[송금 내역 " + time + "] ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(Nicknames.nick(to) + "님에게 " + Money.fmt(amount) + " 보냄").withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" · 남은 잔액 " + Money.fmt(Money.get(from))).withStyle(ChatFormatting.GRAY)));
        to.sendSystemMessage(Component.literal("[송금 내역 " + time + "] ").withStyle(ChatFormatting.GOLD)
                .append(Component.literal(Nicknames.nick(from) + "님에게서 " + Money.fmt(amount) + " 받음").withStyle(ChatFormatting.GREEN))
                .append(Component.literal(" · 잔액 " + Money.fmt(Money.get(to))).withStyle(ChatFormatting.GRAY)));
        LOG.info("송금: {} → {} {}", from.getGameProfile().getName(), to.getGameProfile().getName(), Money.fmt(amount));
        return 1;
    }

    static LiteralArgumentBuilder<CommandSourceStack> admin() {
        var money = Commands.literal("money");
        for (String op : new String[]{"give", "take", "set"}) {
            money.then(Commands.literal(op).then(Commands.argument("targets", EntityArgument.players())
                    .then(Commands.argument("amount", LongArgumentType.longArg(0)).executes(c -> {
                        long n = LongArgumentType.getLong(c, "amount");
                        var targets = EntityArgument.getPlayers(c, "targets");
                        for (ServerPlayer p : targets) {
                            switch (op) {
                                case "give" -> { Money.add(p.server, p.getUUID(), n); Titles.add(p, "earned", n); }
                                case "take" -> Money.add(p.server, p.getUUID(), -Math.min(n, Money.get(p)));
                                default -> Money.set(p.server, p.getUUID(), n);
                            }
                            ServerPlayNetworking.send(p, new Net.Balance(Money.get(p)));
                        }
                        c.getSource().sendSuccess(() -> Component.literal("잔액 변경(" + op + " " + n + "): " + targets.size() + "명"), true);
                        return targets.size();
                    }))));
        }
        return Commands.literal(ID).requires(s -> s.hasPermission(2))
                .then(money)
                .then(Commands.literal("shop").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(Shop::open);
                    return targets.size();
                })))
                // 7. NPC 스킨: /pokeserver npc skin poke.nurse <플레이어이름|이미지URL|reset>
                .then(Commands.literal("npc").then(Commands.literal("skin")
                        .then(Commands.argument("tag", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .then(Commands.argument("skin", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(c -> {
                                    if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) return 0;
                                    String tag = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "tag");
                                    String skin = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "skin");
                                    int n = CobblemonHooks.setSkin(c.getSource().getServer(), tag, skin);
                                    c.getSource().sendSuccess(() -> Component.literal("NPC 스킨 " + (skin.equals("reset") ? "기본으로" : "→ " + skin) + ": " + n + "명 (저장됨)"), true);
                                    return n;
                                })))))
                .then(Commands.literal("endspot").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {   // 4.5.0 엔더 월드 첫 도착 (데이터팩 warp/first_end)
                    var end = c.getSource().getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("poke", "end")));
                    if (end == null) return 0;
                    var spot = Teleport.endSpot(end);
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(p -> p.teleportTo(end, spot.x, spot.y, spot.z, p.getYRot(), 0));
                    return targets.size();
                })))
                .then(Commands.literal("tutorial").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(p -> ServerPlayNetworking.send(p, Net.TutorialOpen.of(p)));
                    return targets.size();
                })))
                .then(Commands.literal("biomefix").executes(c -> BiomeFix.report(c.getSource()))
                        .then(Commands.literal("sim").then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(256, 40000)).executes(c -> BiomeFix.sim(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "radius")))))   // 4.19.0 야생 바이옴 맞추기 보고 · off(원래대로) · on
                        .then(Commands.literal("off").executes(c -> BiomeFix.setOff(c.getSource(), true)))
                        .then(Commands.literal("on").executes(c -> BiomeFix.setOff(c.getSource(), false))))
                .then(Commands.literal("spawnchance").then(Commands.argument("species", StringArgumentType.word())   // 4.18.6 지금 선 자리에서 한 종의 출현 확률
                        .suggests((c, b) -> FabricLoader.getInstance().isModLoaded("cobblemon") ? CobblemonHooks.suggestSpecies(b) : b.buildFuture())
                        .executes(c -> FabricLoader.getInstance().isModLoaded("cobblemon")
                                ? CobblemonHooks.spawnChance(c.getSource(), StringArgumentType.getString(c, "species")) : 0)))
                .then(Commands.literal("legend").executes(c -> {   // 1. 전설 자동 출현 켜기: 명령 친 때부터 1시간 뒤 첫 출현, 이후 1시간마다 (4.15.1, 처음엔 꺼져 있음)
                    var server = c.getSource().getServer();
                    var data = ServerData.get(server);
                    data.legendsOn = true;
                    data.setDirty();
                    nextLegend = server.getTickCount() + LEGEND_TICKS;   // 다시 치면 타이머도 지금부터 다시
                    c.getSource().sendSuccess(() -> Component.literal("전설 자동 출현 켬: 1시간 뒤 첫 시도, 이후 1시간마다 " + LEGEND_PCT + " 확률 (2번 연속 안 나오면 다음엔 꼭)"), true);
                    return 1;
                }).then(Commands.literal("now").executes(c -> {   // 4.16.0 지금 바로 한 마리 + 자동 출현 켜고 이때부터 1시간마다 (연달아 안 나오게)
                    var server = c.getSource().getServer();
                    String s = FabricLoader.getInstance().isModLoaded("cobblemon") ? CobblemonHooks.spawnLegend(server) : null;
                    if (s != null) legendMiss = 0;
                    var data = ServerData.get(server);
                    data.legendsOn = true;
                    data.setDirty();
                    nextLegend = server.getTickCount() + LEGEND_TICKS;
                    c.getSource().sendSuccess(() -> Component.literal((s == null ? "전설 출현 실패: 야생(초보 구역 밖)·지옥·엔더에 있는 사람이 없음" : "전설 출현: " + s)
                            + " (다음 자동 출현은 1시간 뒤, 이후 1시간마다)"), true);
                    return s == null ? 0 : 1;
                })).then(Commands.literal("reserve").then(Commands.argument("minutes", IntegerArgumentType.integer(1, 1440)).executes(c -> {   // 4.23.0 다음 시도만 N분 뒤로 (4.28.13부터 꼭 나오지 않고 평소 확률), 그 뒤로는 다시 1시간마다
                    var server = c.getSource().getServer();
                    int min = IntegerArgumentType.getInteger(c, "minutes");
                    var data = ServerData.get(server);
                    data.legendsOn = true;
                    data.setDirty();
                    nextLegend = server.getTickCount() + min * 1200;
                    c.getSource().sendSuccess(() -> Component.literal("전설 출현 시간 변경: " + min + "분 뒤에 시도 (평소처럼 " + LEGEND_PCT + " 확률, 2번 연속 안 나왔으면 꼭). 그 뒤로는 1시간마다"), true);
                    return 1;
                }))).then(Commands.literal("time").executes(c -> {   // 4.16.0 다음 자동 출현까지 남은 시간
                    var server = c.getSource().getServer();
                    if (!ServerData.get(server).legendsOn) { c.getSource().sendSuccess(() -> Component.literal("전설 자동 출현 꺼짐 (켜려면 /pokeserver legend)"), false); return 0; }
                    int left = Math.max(0, (nextLegend < 0 ? LEGEND_TICKS : nextLegend - server.getTickCount()) / 20);
                    c.getSource().sendSuccess(() -> Component.literal(String.format("다음 전설 출현 시도까지 %d분 %d초 (%s 확률, 지금 %d번 연속 안 나옴, 2번이면 다음엔 꼭. 서버가 느리면 조금 늦어질 수 있음)", left / 60, left % 60, LEGEND_PCT, legendMiss)
                            + "\n최근 나온 전설(덜 나옴): " + (ServerData.get(server).recentLegends.isEmpty() ? "없음" : String.join(", ", ServerData.get(server).recentLegends))), false);
                    return left;
                })).then(Commands.literal("stop").executes(c -> {   // 자동 출현 다시 끄기
                    var data = ServerData.get(c.getSource().getServer());
                    data.legendsOn = false;
                    data.setDirty();
                    c.getSource().sendSuccess(() -> Component.literal("전설 자동 출현 끔 (다시 켜려면 /pokeserver legend)"), true);
                    return 1;
                })))
                .then(Commands.literal("reset").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(Menu::wipe);
                    c.getSource().sendSuccess(() -> Component.literal("전체 초기화: " + targets.size() + "명"), true);
                    return targets.size();
                })))
                .then(Commands.literal("menu").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(p -> Menu.action(p, "open"));
                    return targets.size();
                })))
                .then(Commands.literal("clearitems").executes(c -> {   // 바닥 아이템 지금 정리 (원래 10분마다 자동)
                    int n = ItemCleaner.clear(c.getSource().getServer());
                    c.getSource().sendSuccess(() -> Component.literal("바닥 아이템 " + n + "개 정리"), true);
                    return n;
                }))
                .then(Commands.literal("reload").executes(c -> {
                    Farms.load(); Shop.load(); Menu.load(); ModCheck.load();
                    c.getSource().sendSuccess(() -> Component.literal("농장·상점·메뉴 설정을 다시 불러왔습니다."), true);
                    return 1;
                }))
                .then(Commands.literal("deed").then(Commands.argument("targets", EntityArgument.players()).executes(c -> {
                    var targets = EntityArgument.getPlayers(c, "targets");
                    targets.forEach(p -> p.getInventory().placeItemBackInInventory(Farms.deed()));
                    c.getSource().sendSuccess(() -> Component.literal("땅 문서 지급: " + targets.size() + "명"), true);
                    return targets.size();
                })))
                // 땅 주인 정하기 (문서·거리·값 없이 바로): /pokeserver farm give 번호 닉네임
                .then(Commands.literal("farm").then(Commands.literal("give").then(Commands.argument("plot", IntegerArgumentType.integer(1))
                        .then(Commands.argument("target", EntityArgument.player()).executes(c -> {
                            int n = IntegerArgumentType.getInteger(c, "plot");
                            ServerPlayer t = EntityArgument.getPlayer(c, "target");
                            if (Farms.PLOTS.stream().noneMatch(p -> p.id() == n)) { c.getSource().sendFailure(Component.literal("없는 땅 번호: " + n)); return 0; }
                            ServerData.get(c.getSource().getServer()).plotOwners.put(n, new ServerData.Owner(t.getUUID(), t.getGameProfile().getName()));
                            ServerData.get(c.getSource().getServer()).setDirty();
                            Farms.refreshLabels(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> Component.literal("농장 " + n + " 주인 → " + Nicknames.nick(t)), true);
                            return 1;
                        })))))
                // 4.11.0 상점 가격 바꾸기 (월드 데이터에 저장, 서버를 다시 켜도 유지): price buy|sell <금액> <물품 id> / reset <물품 id> / list
                .then(Commands.literal("price")
                        .then(priceCmd("buy", 0)).then(priceCmd("sell", 1))
                        .then(Commands.literal("reset").then(Commands.argument("item", StringArgumentType.greedyString()).suggests(PokeServer::shopItems).executes(c -> {
                            String item = StringArgumentType.getString(c, "item");
                            var data = ServerData.get(c.getSource().getServer());
                            boolean had = data.shopPrices.remove(item) != null;
                            data.setDirty();
                            Shop.export(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> Component.literal(item + (had ? " 가격을 원래대로 (shop.json)" : ": 바꾼 가격이 없음")), true);
                            return 1;
                        })))
                        .then(Commands.literal("list").executes(c -> {
                            var server = c.getSource().getServer();
                            var data = ServerData.get(server);
                            var sb = new StringBuilder("바꾼 상점 가격 " + data.shopPrices.size() + "개 (전체 목록 파일: config/pokeserver/shop_changes.json)");
                            data.shopPrices.forEach((k, v) -> { var o = Shop.find(server, k);
                                sb.append("\n").append(k).append(": 구매 ").append(v[0] >= 0 ? Money.fmt(v[0]) : "원래").append(o != null && v[0] >= 0 ? " (원래 " + Money.fmt(o.buy()) + ")" : "")
                                  .append(" · 판매 ").append(v[1] >= 0 ? Money.fmt(v[1]) : "원래").append(o != null && v[1] >= 0 ? " (원래 " + Money.fmt(o.sell()) + ")" : "");
                                // 4.18.0 코드(shop.json)와 어긋난 것 표시: 업데이트로 물품이 빠졌거나 원래 가격이 바뀜
                                if (o == null) sb.append("\n  ⚠ 업데이트로 상점에서 빠진 물품 → price reset 으로 지우기");
                                else if (v[2] >= 0 && (o.buy() != v[2] || o.sell() != v[3])) sb.append("\n  ⚠ 업데이트로 원래 가격이 바뀜 (바꿀 때 구매 " + Money.fmt(v[2]) + "·판매 " + Money.fmt(v[3])
                                        + " → 지금 " + Money.fmt(o.buy()) + "·" + Money.fmt(o.sell()) + "): 바꾼 값을 그대로 쓸지 확인");
                                else if (!Shop.fair(v[0] >= 0 ? v[0] : o.buy(), v[1] >= 0 ? v[1] : o.sell())) sb.append("\n  ⚠ 판매가가 구매가 이상 (사서 되팔면 이득) → 고치기");
                            });
                            c.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
                            return 1;
                        })))
                // 4.18.0 상점에 물품 넣기 (월드 데이터에 저장): shop add <물품 id> <구매가> <판매가> <배지 0~9, 9 = 사천왕 클리어> <분류> / remove <물품 id> / list
                .then(Commands.literal("shop")
                        .then(Commands.literal("add").then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggestResource(net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet(), b))
                                .then(Commands.argument("buy", LongArgumentType.longArg(0)).then(Commands.argument("sell", LongArgumentType.longArg(0))
                                .then(Commands.argument("badges", IntegerArgumentType.integer(0, 9)).then(Commands.argument("category", StringArgumentType.greedyString())
                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(Shop.data.categories().stream().filter(x -> !Shop.COIN.equals(x.shop())).map(Shop.Category::name), b))
                                        .executes(PokeServer::shopAdd)))))))
                        .then(Commands.literal("remove").then(Commands.argument("item", StringArgumentType.greedyString())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(ServerData.get(c.getSource().getServer()).shopAdded.keySet(), b)).executes(c -> {
                                    String item = StringArgumentType.getString(c, "item");
                                    var data = ServerData.get(c.getSource().getServer());
                                    boolean had = data.shopAdded.remove(item) != null;
                                    data.setDirty();
                                    Shop.export(c.getSource().getServer());
                                    c.getSource().sendSuccess(() -> Component.literal(item + (had ? " 상점에서 뺌" : ": 명령으로 넣은 물품이 아님 (shop.json 물품은 price buy|sell 0 으로 막기)")), true);
                                    return had ? 1 : 0;
                                })))
                        .then(Commands.literal("list").executes(c -> {
                            var data = ServerData.get(c.getSource().getServer());
                            var sb = new StringBuilder("명령으로 넣은 상점 물품 " + data.shopAdded.size() + "개");
                            data.shopAdded.forEach((k, a) -> sb.append("\n").append(k).append(": ").append(a.cat()).append(" · 구매 ").append(Money.fmt(a.buy()))
                                    .append(" · 판매 ").append(Money.fmt(a.sell())).append(a.badges() >= 9 ? " · 사천왕 클리어" : a.badges() > 0 ? " · 배지 " + a.badges() : "")
                                    .append(Shop.original(k) != null ? "\n  ⚠ 업데이트로 상점(shop.json)에 들어감 → shop remove 로 지우기" : Shop.data.categories().stream().noneMatch(x -> x.name().equals(a.cat())) ? "\n  ⚠ 분류가 없어져 안 보임 → 다시 넣기" : ""));
                            c.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
                            return 1;
                        })))
                // 4.18.0 운영자가 칭호를 만들어 줌 (한 사람에 하나, 바로 붙음): title give <플레이어> <이름> (&6 같은 색 코드 가능) / take <플레이어>
                .then(Commands.literal("title")
                        .then(Commands.literal("give").then(Commands.argument("target", EntityArgument.player()).then(Commands.argument("name", StringArgumentType.greedyString()).executes(c -> {
                            ServerPlayer t = EntityArgument.getPlayer(c, "target");
                            String shown = Titles.give(t, StringArgumentType.getString(c, "name"));
                            if (shown == null) { c.getSource().sendFailure(Component.literal("칭호 이름을 1~16자로 적어 주세요.")); return 0; }
                            c.getSource().sendSuccess(() -> Component.literal(Nicknames.nick(t) + "에게 칭호 " + shown + "§r 를 줬습니다."), true);
                            return 1;
                        }))))
                        .then(Commands.literal("take").then(Commands.argument("target", EntityArgument.player()).executes(c -> {
                            ServerPlayer t = EntityArgument.getPlayer(c, "target");
                            boolean had = Titles.take(t);
                            c.getSource().sendSuccess(() -> Component.literal(Nicknames.nick(t) + (had ? " 운영자 칭호를 지웠습니다." : ": 운영자가 준 칭호가 없음")), true);
                            return had ? 1 : 0;
                        }))))
                // 4.10.0 레벨 제한 올려 주기: RCT 값보다 낮지 않게 (0이면 해제). 관장 진행·배지는 그대로
                .then(Commands.literal("levelcap").then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("level", IntegerArgumentType.integer(0, 100)).executes(c -> {
                            int lv = IntegerArgumentType.getInteger(c, "level");
                            var data = ServerData.get(c.getSource().getServer());
                            for (ServerPlayer t : EntityArgument.getPlayers(c, "targets")) {
                                if (lv == 0) data.capFloor.remove(t.getUUID()); else data.capFloor.put(t.getUUID(), lv);
                                int now = FabricLoader.getInstance().isModLoaded("cobblemon") ? CobblemonHooks.levelCap(t) : lv;
                                c.getSource().sendSuccess(() -> Component.literal(Nicknames.nick(t) + " 레벨 제한: " + (lv == 0 ? "운영자 설정 해제" : "최소 Lv. " + lv) + " → 지금 Lv. " + now), true);
                            }
                            data.setDirty();
                            return 1;
                        }))))
                // 4.30.0 카지노 열기·닫기 (G 메뉴 → 워프 → 카지노). 닫으면 안에 있던 사람은 광장으로
                .then(Commands.literal("casino").executes(c -> {
                    var d = ServerData.get(c.getSource().getServer());
                    c.getSource().sendSuccess(() -> Component.literal("카지노 지금 " + (d.casinoOpen ? "열림" : "닫힘") + " · 블랙잭·더비 판돈 " + Casino.MIN_BET + "~" + d.casinoMaxBet
                            + "코인 · /pokeserver casino open (열기) · close (닫기) · maxbet 코인 (판돈 상한)"), false);
                    return 1;
                }).then(Commands.literal("open").executes(c -> Casino.set(c.getSource(), true)))
                        .then(Commands.literal("close").executes(c -> Casino.set(c.getSource(), false)))
                        // 4.30.0 블랙잭·더비 한 번에 거는 코인 상한 (최소는 모드가 정한 10코인)
                        .then(Commands.literal("maxbet").then(Commands.argument("coins", LongArgumentType.longArg(Casino.MIN_BET, 1_000_000)).executes(c -> {
                            long n = LongArgumentType.getLong(c, "coins");
                            var d = ServerData.get(c.getSource().getServer());
                            d.casinoMaxBet = n;
                            d.setDirty();
                            c.getSource().sendSuccess(() -> Component.literal("블랙잭·더비 판돈: " + Casino.MIN_BET + "~" + n + "코인"), true);
                            return 1;
                        })))
                        // 4.30.4 경품 교환소 편집: add 물품id 코인 배지 분류 · price 코인 물품id (0 = 안 팜) · remove 물품id · list
                        .then(Commands.literal("shop")
                                .then(Commands.literal("add").then(Commands.argument("item", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.stream.Stream.concat(
                                                java.util.stream.Stream.of("pokeserver:shiny_ticket", "pokeserver:miracle"), net.minecraft.core.registries.BuiltInRegistries.ITEM.keySet().stream().map(Object::toString)), b))
                                        .then(Commands.argument("coins", LongArgumentType.longArg(1, 10_000_000)).then(Commands.argument("badges", IntegerArgumentType.integer(0, 9))
                                        .then(Commands.argument("category", StringArgumentType.greedyString())
                                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(Shop.casinoCats(), b))
                                                .executes(c -> Shop.casinoAdd(c.getSource(), net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "item").toString(),
                                                        LongArgumentType.getLong(c, "coins"), IntegerArgumentType.getInteger(c, "badges"), StringArgumentType.getString(c, "category").trim())))))))
                                .then(Commands.literal("price").then(Commands.argument("coins", LongArgumentType.longArg(0, 10_000_000))
                                        .then(Commands.argument("item", StringArgumentType.greedyString())
                                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(Shop.casinoIds(c.getSource().getServer()), b))
                                                .executes(c -> Shop.casinoPrice(c.getSource(), LongArgumentType.getLong(c, "coins"), StringArgumentType.getString(c, "item").trim())))))
                                .then(Commands.literal("remove").then(Commands.argument("item", StringArgumentType.greedyString())
                                        .suggests((c, b) -> { var d = ServerData.get(c.getSource().getServer()); return net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                java.util.stream.Stream.concat(d.casinoAdded.keySet().stream(), d.casinoPrices.keySet().stream()), b); })
                                        .executes(c -> Shop.casinoRemove(c.getSource(), StringArgumentType.getString(c, "item").trim()))))
                                .then(Commands.literal("list").executes(c -> Shop.casinoList(c.getSource())))))
                // 4.29.3 미라클 교환 횟수는 운영자가 줌: /pokeserver miracle give 횟수 이름 (이름이 모두·all이면 서버에 온 모든 사람)
                .then(Commands.literal("miracle").executes(c -> {
                    c.getSource().sendSuccess(() -> Component.literal("미라클 교환 횟수 주기: /pokeserver miracle give 횟수 이름 (빼려면 음수, 모두에게는 이름 대신 모두)"), false);
                    return 1;
                }).then(Commands.literal("give").then(Commands.argument("count", IntegerArgumentType.integer(-100, 100))
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .suggests((c, b) -> { var l = new java.util.ArrayList<>(PlayerInfo.suggestions(c.getSource().getServer())); l.add("모두"); return net.minecraft.commands.SharedSuggestionProvider.suggest(l, b); })
                                .executes(c -> MiracleTrade.give(c.getSource(), IntegerArgumentType.getInteger(c, "count"), StringArgumentType.getString(c, "target")))))))
                // 4.30.1 포켓몬 선택권: give 개수 이름 (보상으로 줌) · use 이름 포켓몬 (건네받은 선택권 1장을 쓰고 그 사람에게 줌)
                .then(Commands.literal("pickticket").executes(c -> {
                    c.getSource().sendSuccess(() -> Component.literal("포켓몬 선택권: /pokeserver pickticket give 개수 이름 (주기). 받은 사람이 우클릭 → 채팅에 도감번호 → 버튼으로 받음 (전설·환상·울트라비스트·패러독스 제외·첫 진화 단계·Lv1)"), false);
                    return 1;
                }).then(Commands.literal("give").then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                        .then(Commands.argument("target", StringArgumentType.greedyString())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(PlayerInfo.suggestions(c.getSource().getServer()), b))
                                .executes(c -> PickTicket.give(c.getSource(), IntegerArgumentType.getInteger(c, "count"), StringArgumentType.getString(c, "target")))))))
                // 한 사람 정보 보기: 돈·배지·땅·포켓몬·칭호 (4.28.12 접속 안 한 사람도, MC 이름·닉네임)
                .then(Commands.literal("info").then(Commands.argument("target", StringArgumentType.greedyString())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(PlayerInfo.suggestions(c.getSource().getServer()), b))
                        .executes(c -> PlayerInfo.show(c.getSource(), StringArgumentType.getString(c, "target")))))
                .then(Commands.literal("unclaim").then(Commands.argument("plot", IntegerArgumentType.integer(1)).executes(c -> {
                    int n = IntegerArgumentType.getInteger(c, "plot");
                    var data = ServerData.get(c.getSource().getServer());
                    boolean had = data.plotOwners.remove(n) != null;
                    data.setDirty();
                    Farms.refreshLabels(c.getSource().getServer());
                    c.getSource().sendSuccess(() -> Component.literal("농장 " + n + (had ? " 주인 해제" : ": 주인 없음")), true);
                    return had ? 1 : 0;
                })));
    }

    /** 4.11.0 /pokeserver price buy|sell <금액> <물품 id> (0 = 그 거래를 막음). which: 0 구매가, 1 판매가. */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> priceCmd(String name, int which) {
        return Commands.literal(name).then(Commands.argument("amount", LongArgumentType.longArg(0))
                .then(Commands.argument("item", StringArgumentType.greedyString()).suggests(PokeServer::shopItems).executes(c -> {
                    String item = StringArgumentType.getString(c, "item");
                    long n = LongArgumentType.getLong(c, "amount");
                    var server = c.getSource().getServer();
                    var o = Shop.find(server, item);
                    if (o == null) { c.getSource().sendFailure(Component.literal("상점에 없는 물품: " + item + " (탭으로 고르기)")); return 0; }
                    var data = ServerData.get(server);
                    long[] v = data.shopPrices.getOrDefault(item, new long[]{-1, -1, -1, -1}).clone();
                    v[which] = n == (which == 0 ? o.buy() : o.sell()) ? -1 : n;   // 원래 값과 같으면 바꾼 것 없음
                    long buy = v[0] >= 0 ? v[0] : o.buy(), sell = v[1] >= 0 ? v[1] : o.sell();
                    // 4.18.0 tools/build_shop.py와 같은 규칙: 판매가 ≥ 구매가면 사서 되팔아 돈이 불어남
                    if (!Shop.fair(buy, sell)) { c.getSource().sendFailure(Component.literal("판매가(" + Money.fmt(sell) + ")가 구매가(" + Money.fmt(buy) + ") 이상이면 사서 되팔아 돈을 벌 수 있어요. 판매가를 먼저 낮추거나 구매가를 0으로 막아 주세요.")); return 0; }
                    v[2] = o.buy(); v[3] = o.sell();   // 바꿀 때의 원래 가격: 업데이트로 원래 가격이 바뀌면 price list가 알려 줌
                    if (v[0] < 0 && v[1] < 0) data.shopPrices.remove(item); else data.shopPrices.put(item, v);
                    data.setDirty();
                    Shop.export(server);
                    c.getSource().sendSuccess(() -> Component.literal(item + (which == 0 ? " 구매가 " : " 판매가 ") + Money.fmt(n)
                            + " (원래 " + Money.fmt(which == 0 ? o.buy() : o.sell()) + ")" + (n == 0 ? " → " + (which == 0 ? "살 수 없음" : "팔 수 없음") : "")), true);
                    return 1;
                })));
    }

    /** 4.18.0 /pokeserver shop add: 없는 아이템·이미 있는 물품·없는 분류·되팔아 이득인 가격은 거절. */
    private static int shopAdd(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c) {
        var server = c.getSource().getServer();
        String item = net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "item").toString(), cat = StringArgumentType.getString(c, "category").trim();
        long buy = LongArgumentType.getLong(c, "buy"), sell = LongArgumentType.getLong(c, "sell");
        int badges = IntegerArgumentType.getInteger(c, "badges");
        String why = Shop.stack(item).isEmpty() ? "없는 아이템: " + item
                : Shop.original(item) != null ? "이미 상점에 있는 물품이에요. 가격은 /pokeserver price buy|sell 로 바꿔 주세요."
                : Shop.casinoCats().contains(cat) ? "카지노 경품은 /pokeserver casino shop add 로 넣어 주세요 (값이 코인)."
                : Shop.data.categories().stream().noneMatch(x -> x.name().equals(cat)) ? "없는 분류: " + cat + " (탭으로 고르기)"
                : buy == 0 && sell == 0 ? "구매가·판매가가 모두 0이면 상점에 보이지 않아요."
                : !Shop.fair(buy, sell) ? "판매가가 구매가 이상이면 사서 되팔아 돈을 벌 수 있어요." : null;
        if (why != null) { c.getSource().sendFailure(Component.literal(why)); return 0; }
        var data = ServerData.get(server);
        data.shopAdded.put(item, new ServerData.Added(cat, buy, sell, badges));
        data.shopPrices.remove(item);   // 예전에 바꾼 가격이 남아 덮어쓰지 않게
        data.setDirty();
        Shop.export(server);
        c.getSource().sendSuccess(() -> Component.literal(cat + " 분류에 " + item + " 넣음: 구매 " + Money.fmt(buy) + " · 판매 " + Money.fmt(sell)
                + (badges >= 9 ? " · 사천왕 클리어 뒤" : badges > 0 ? " · 배지 " + badges + "개" : "") + " (상점을 다시 열면 보임)"), true);
        return 1;
    }

    private static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> shopItems(
            com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        return net.minecraft.commands.SharedSuggestionProvider.suggest(Shop.itemIds(c.getSource().getServer()), b);
    }
}
