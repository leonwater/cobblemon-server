package com.pokeserver;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.entity.npc.NPCEntity;
import com.cobblemon.mod.common.entity.npc.NPCPlayerModelType;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import kotlin.Unit;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;

/** Cobblemon이 있을 때만 불림 (테스트 서버엔 Cobblemon이 없음). */
public final class CobblemonHooks {
    private CobblemonHooks() {}

    static void register() {
        // 배틀 뒤 나와 있는 플레이어 포켓몬이 서버 종료(청크 저장) 중 목록을 바꿔 종료가 멈춤 → 저장 전에 먼저 거둠
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                var owned = new java.util.ArrayList<com.cobblemon.mod.common.entity.pokemon.PokemonEntity>();
                for (var en : level.getAllEntities())
                    if (en instanceof com.cobblemon.mod.common.entity.pokemon.PokemonEntity pe && pe.getOwnerUUID() != null) owned.add(pe);
                owned.forEach(net.minecraft.world.entity.Entity::discard);
            }
        });
        // 15. 포켓몬은 야생에서만 나옴. 5. 야생 첫 스폰 근처(반경 SAFE_RADIUS)는 15레벨 이하
        CobblemonEvents.ENTITY_SPAWN.subscribe(Priority.NORMAL, e -> {
            if (!(e.getEntity() instanceof com.cobblemon.mod.common.entity.pokemon.PokemonEntity pe)) return Unit.INSTANCE;
            var level = e.getSpawnablePosition().getWorld();
            if (!spawnDim(level) || Plaza.noSpawn(level, e.getSpawnablePosition().getPosition())) {   // 4.5.0 지옥·엔더 월드도
                e.cancel(); return Unit.INSTANCE;                         // 15. 광장 둘레(마을의 1.5배)엔 포켓몬이 안 나옴
            }
            // 10. 렉 방지: 야생 포켓몬 수 상한 (야생에 있는 사람 1명당 WILD_PER_PLAYER마리)
            if (WILD_COUNT.getOrDefault(level.dimension(), 0) >= wildCap(level)) { e.cancel(); return Unit.INSTANCE; }
            var mon = pe.getPokemon();
            // 전설·환상은 자연 출현(낚시 포함) 없음: 1시간마다 서버가 직접 소환하는 것만 (spawnLegend는 이 이벤트를 안 거침)
            if (mon.getSpecies().getLabels().contains("legendary") || mon.getSpecies().getLabels().contains("mythical")) { e.cancel(); return Unit.INSTANCE; }
            boolean near = level.dimension().location().toString().equals("poke:wild") && nearFirstSpawn(level.getServer(), e.getSpawnablePosition().getPosition());   // 첫 스폰 근처는 야생에만 (지옥·엔더의 같은 좌표 X)
            // 전설·환상·울트라비스트·패러독스(Complete Cobblemon Collection의 야생 출현)는 첫 스폰 근처에선 아예 안 나옴 (15레벨로 깎이면 너무 쉬움)
            if (near && mon.getSpecies().getLabels().stream().anyMatch(STRONG::contains)) { e.cancel(); return Unit.INSTANCE; }
            if (mon.getLevel() > SAFE_LEVEL && near) mon.setLevel(SAFE_LEVEL - 7 + level.getRandom().nextInt(8));   // 8~15
            // 첫 스폰 근처: 종족값 합 SAFE_BST 넘는 종, 그 레벨엔 아직 진화 못 했을 종(예: 30레벨 진화형이 15레벨)은 안 나옴
            if (near && (bst(mon.getForm()) > SAFE_BST || evolveLevel(mon.getForm()) > mon.getLevel())) { e.cancel(); return Unit.INSTANCE; }
            if (near) mon.initializeMoveset(true);
            // 4.7.0 지옥·엔더는 야생(평균 약 24)보다 높게: 이 아래면 하한~하한+9로 (지옥 35, 엔더 50 → 배지 2개·4개쯤)
            int min = minLevel(level);
            if (mon.getLevel() < min) { mon.setLevel(min + level.getRandom().nextInt(10)); mon.initializeMoveset(true); }
            WILD_COUNT.merge(level.dimension(), 1, Integer::sum);   // 실제로 나온 것만 셈 (취소된 스폰까지 세면 상한이 일찍 참)
            return Unit.INSTANCE;
        });
        // 6. 내 포켓몬보다 레벨이 많이 높은 포켓몬은 잡기 어려움: 5레벨 넘게 차이 나면 1레벨당 5%씩, 최저 10%
        CobblemonEvents.POKEMON_CATCH_RATE.subscribe(Priority.NORMAL, e -> {
            if (e.getThrower() instanceof net.minecraft.server.level.ServerPlayer p) {
                int target = e.getPokemonEntity().getPokemon().getLevel(), mine = partyMax(p);
                float f = catchFactor(target, mine);
                if (f < 1f) PokeServer.LOG.info("포획률 감소: {} Lv{} (내 최고 Lv{}) {} → {}", p.getGameProfile().getName(), target, mine, e.getCatchRate(), e.getCatchRate() * f);
                e.setCatchRate(e.getCatchRate() * f);
            }
            return Unit.INSTANCE;
        });
        // 레벨 제한(RCT): 제한에 닿으면 경험치·레벨이 더 안 오름 (넘칠 경험치는 제한 레벨까지만), 사탕도 못 씀 (안 닳게)
        // 4.12.0 맨 마지막(LOWEST)에 적용하고 음수는 0으로: RCT(allowOverLeveling=false일 때)가 자기 기록의 제한으로 "제한까지 남은 경험치"를 넣는데,
        // 포켓몬이 그 제한보다 높으면 음수가 되고 코블몬은 그대로 더해 경험치가 줄었음 (파티 창 경험치 막대가 위로 넘치던 것)
        CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.subscribe(Priority.LOWEST, e -> {
            var mon = e.getPokemon();
            fixExperience(mon);
            if (e.getSource() instanceof com.cobblemon.mod.common.api.pokemon.experience.BattleExperienceSource bs && REMATCH.contains(bs.getBattle())) { e.cancel(); return Unit.INSTANCE; }
            int cap = mon.getOwnerPlayer() == null ? 0 : levelCap(mon.getOwnerPlayer());
            if (cap > 0 && mon.getLevel() >= cap) e.cancel();
            // 4.23.0 레벨은 제한 아래인데 쌓인 경험치로는 제한보다 높은 레벨인 경우: 코블몬은 경험치 전체로 레벨을 다시 계산해 제한을 넘겨 한꺼번에 올림
            // → 레벨을 제한까지만 올리고 제한을 넘는 경험치는 버림 (제한에서 경험치가 멈추는 것과 같게)
            else if (cap > 0 && mon.getExperienceGroup().getLevel(mon.getExperience()) > cap) {
                mon.setExperienceAndUpdateLevel(mon.getExperienceGroup().getExperience(cap));
                e.cancel();
            }
            else e.setExperience(Math.max(0, cap > 0 ? Math.min(e.getExperience(), mon.getExperienceToLevel(cap)) : e.getExperience()));
            return Unit.INSTANCE;
        });
        // 4.27.1 사천왕 재도전 배틀은 노력치도 안 오름
        CobblemonEvents.EV_GAINED_EVENT_PRE.subscribe(Priority.NORMAL, e -> {
            if (e.getSource() instanceof com.cobblemon.mod.common.api.pokemon.stats.BattleEvSource bs && REMATCH.contains(bs.getBattle())) e.cancel();
            return Unit.INSTANCE;
        });
        CobblemonEvents.EXPERIENCE_CANDY_USE_PRE.subscribe(Priority.NORMAL, e -> {
            int cap = levelCap(e.getPlayer());
            if (cap > 0 && e.getPokemon().getLevel() >= cap) {
                e.cancel();
                e.getPlayer().displayClientMessage(Component.literal("레벨 제한(Lv." + cap + ")에 닿아 더 키울 수 없어요. 체육관을 이기면 제한이 올라가요.").withStyle(ChatFormatting.YELLOW), true);
            }
            return Unit.INSTANCE;
        });
        // 레벨 제한보다 높은 포켓몬은 못 잡음 (볼이 맞는 순간 막음)
        CobblemonEvents.THROWN_POKEBALL_HIT.subscribe(Priority.NORMAL, e -> {
            if (!(e.getPokeBall().getOwner() instanceof net.minecraft.server.level.ServerPlayer p)) return Unit.INSTANCE;
            int cap = levelCap(p), lv = e.getPokemon().getPokemon().getLevel();
            if (cap > 0 && lv > cap) {
                e.cancel();
                p.displayClientMessage(Component.literal("레벨 제한(Lv." + cap + ")보다 높은 포켓몬(Lv." + lv + ")은 잡을 수 없어요.").withStyle(ChatFormatting.RED), true);
            }
            return Unit.INSTANCE;
        });
        installStarters();
        PokeServer.LOG.info("배틀 제한 등록: 야생·플레이어 배틀은 야생(광장 포함)에서만");
        // 9. 야생·플레이어 배틀은 야생(광장 마을 포함)에서만. NPC(체육관 관장 등) 배틀은 어디서나.
        // 배틀 중인 플레이어는 무적 (몹·다른 플레이어·낙하 등 모든 피해)
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) ->
                !(victim instanceof net.minecraft.server.level.ServerPlayer p && inBattle(p)));
        CobblemonEvents.BATTLE_STARTED_PRE.subscribe(Priority.NORMAL, e -> {
            var b = e.getBattle();
            if (Arena.intercept(e)) return Unit.INSTANCE;   // 4.0.0 경기장 안 신청 → 준비 화면
            boolean arena = Arena.starting;                 // 준비를 마친 경기장 배틀: 마을이어도 되고, 레벨 50 복제라 레벨 제한 검사 안 함
            boolean outside = b.getPlayers().stream().anyMatch(p -> !battleArea(p));
            if (!arena && !b.isPvN() && outside) {
                e.setReason(Component.literal("배틀은 야생·광장에서만 할 수 있어요.").withStyle(ChatFormatting.RED));
                e.cancel();
            }
            // RCT는 "트레이너와 배틀 중"을 플레이어 UUID로 기억했다가 다음 승리 때 그 트레이너를 이긴 것으로 처리함.
            // 관장전을 중간에 포기하면 기록이 남아, 야생에서 이기거나 잡을 때 관장 대사만 뜨고 RCT 진행(레벨 제한)만 오름 → 트레이너 배틀이 아니면 지움
            if (!b.isPvN()) for (var p : b.getPlayers()) clearRctBattle(p.getUUID());
            // 4.0.1: Cobblemon이 새 플레이어들에게 같은 keyItems 집합을 나눠 줌 → Mega Showdown이 턴마다 플레이어별로 기믹 도구를 넣고 빼면
            // 플레이어끼리 배틀에서 마지막 사람 결과가 모두에게 적용됨 (오브를 낀 Dev도 상대 Ash 때문에 테라스탈 버튼이 안 뜸). 각자 따로 갖게
            for (var p : b.getPlayers()) {
                var d = com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager().getGenericData(p);
                d.setKeyItems(new java.util.LinkedHashSet<>(d.getKeyItems()));
            }
            // 체육관·사천왕: 도전자를 필드 끝 자리로 (포켓몬 위치는 holdBattlePokemon이 고정)
            if (b.isPvN()) for (var p : b.getPlayers()) if (inGym(p)) Menu.run(p, "function poke:gym/place");
            // 4.27.1 사천왕 재도전(poke.gym 10)·4.28.0 세대 트레이너(11~19) 배틀 표시: 경험치·노력치는 배틀이 끝날 때(도전 점수가 풀린 뒤) 주어져서 배틀로 구분
            if (b.isPvN() && b.getPlayers().stream().anyMatch(p -> gymNo(p) >= 10)) REMATCH.add(b);
            // 레벨 제한(RCT)을 넘은 포켓몬은 어떤 배틀에도 못 나감 (못 잡고 못 키우지만, 교환 등으로 들어온 경우 대비): 그 배틀 팀에서 빼고, 나갈 포켓몬이 없으면 배틀 취소
            if (!arena) for (var a : b.getActors()) if (a instanceof com.cobblemon.mod.common.battles.actor.PlayerBattleActor pa && pa.getEntity() != null) {
                int cap = levelCap(pa.getEntity());
                var over = pa.getPokemonList().stream().filter(bp -> cap > 0 && bp.getOriginalPokemon().getLevel() > cap).toList();
                if (over.isEmpty()) continue;
                pa.getPokemonList().removeAll(over);
                pa.getEntity().sendSystemMessage(Component.literal("레벨 제한(Lv." + cap + ")을 넘은 포켓몬은 배틀에 못 나가요: "
                        + over.stream().map(bp -> bp.getOriginalPokemon().getDisplayName(false).getString()).collect(java.util.stream.Collectors.joining(", "))).withStyle(ChatFormatting.YELLOW));
                if (pa.getPokemonList().stream().allMatch(bp -> bp.getOriginalPokemon().isFainted())) {
                    e.setReason(Component.literal("레벨 제한(Lv." + cap + ") 안의 포켓몬이 없어서 배틀할 수 없어요.").withStyle(ChatFormatting.RED));
                    e.cancel();
                    return Unit.INSTANCE;
                }
            }
            // 배틀 BGM (음악 볼륨, 배틀이 끝나면 코블몬이 끔): 체육관 관장(1~8번)은 28번, 그 밖(야생·트레이너·플레이어·사천왕)은 7번.
            // RCT 트레이너 배틀은 원래 곡이 비어 있어 아무것도 안 나옴 → 여기서 모든 플레이어 쪽에 곡을 정해 줌
            for (var a : b.getActors()) if (a instanceof com.cobblemon.mod.common.battles.actor.PlayerBattleActor pa && pa.getEntity() != null) {
                int g = gymNo(pa.getEntity());
                pa.setBattleTheme(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(PokeServer.ID, "bgm.bgm_" + (b.isPvN() && g >= 1 && g <= 8 ? 28 : 7)));
            }
            return Unit.INSTANCE;
        });
        // 체육관·사천왕: NPC 배틀이 끝나면 승패를 데이터팩에 알림 (체육관 안이 아니면 함수가 아무것도 안 함)
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL, e -> {
            if (e.getBattle().isPvP()) {   // 7. 칭호: 플레이어 배틀 승수·연승
                MinecraftServer server = null;
                for (var p : e.getBattle().getPlayers()) server = p.server;
                if (server != null) {
                    for (var a : e.getWinners()) for (UUID id : a.getPlayerUUIDs()) Titles.pvp(server, id, true);
                    for (var a : e.getLosers()) for (UUID id : a.getPlayerUUIDs()) Titles.pvp(server, id, false);
                }
            }
            if (e.getBattle().isPvW()) wildZCrystal(e);
            if (e.getBattle().isPvN()) {
                MinecraftServer server = null;
                for (var p : e.getBattle().getPlayers()) server = p.server;
                if (server != null) {
                    // 칭호 "퍼펙트": 관장전(1~8)을 내 포켓몬 하나도 기절하지 않고 이김 (도전 점수가 풀리기 전에 셈)
                    for (var a : e.getWinners()) for (UUID id : a.getPlayerUUIDs()) {
                        var p = server.getPlayerList().getPlayer(id);
                        if (p != null && Gym.score(p) >= 1 && Gym.score(p) <= 8 && a.getPokemonList().stream().allMatch(b -> b.getHealth() > 0)) Titles.add(p, "perfect", 1);
                    }
                    for (var a : e.getWinners()) for (UUID id : a.getPlayerUUIDs()) gymResult(server, id, "win");
                    for (var a : e.getLosers()) for (UUID id : a.getPlayerUUIDs()) gymResult(server, id, "lose");
                }
            }
            return Unit.INSTANCE;
        });
        // 7. 칭호: 전설·환상 포켓몬을 잡으면 기록
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL, e -> {
            var labels = e.getPokemon().getSpecies().getLabels();
            if (labels.contains("legendary") || labels.contains("mythical")) Titles.add(e.getPlayer(), "legend", 1);
            if (e.getPokemon().getShiny()) Titles.add(e.getPlayer(), "shiny", 1);
            return Unit.INSTANCE;
        });
        titleEvents();
        CobblemonEvents.BATTLE_FLED.subscribe(Priority.NORMAL, e -> {
            if (e.getBattle().isPvN()) gymResult(e.getPlayer().getEntity().server, e.getPlayer().getUuid(), "lose");
            return Unit.INSTANCE;
        });
    }

    /** /pokeserver info: 파티(칸 번호·이름·레벨)와 PC 마리 수. */
    /** 4.28.12 UUID로 (접속 안 해도: Cobblemon이 저장소를 불러옴. PlayerInfo.known으로 온 적 있는 사람만). */
    static String summary(net.minecraft.server.MinecraftServer server, UUID id) {
        var storage = com.cobblemon.mod.common.Cobblemon.INSTANCE.getStorage();
        var sb = new StringBuilder("\n파티:");
        int i = 0;
        for (var mon : storage.getParty(id, server.registryAccess())) {
            i++;
            if (mon != null) sb.append(' ').append(i).append('.').append(mon.getDisplayName(false).getString()).append(" Lv").append(mon.getLevel());
        }
        int pc = 0;
        for (var mon : storage.getPC(id, server.registryAccess())) if (mon != null) pc++;
        return sb.append(" · PC ").append(pc).append("마리").toString();
    }

    /** RCT가 남겨 둔 트레이너 배틀 기록 지우기 (RCT는 컴파일 경로에 없어 이름으로 찾음). */
    static void clearRctBattle(UUID id) {
        try {
            Object rct = Class.forName("com.gitlab.srcmc.rctmod.api.RCTMod").getMethod("getInstance").invoke(null);
            Object tm = rct.getClass().getMethod("getTrainerManager").invoke(rct);
            if ((boolean) tm.getClass().getMethod("removeBattle", UUID.class).invoke(tm, id)) PokeServer.LOG.info("남은 RCT 트레이너 배틀 기록 지움: {}", id);
        } catch (ReflectiveOperationException | LinkageError ex) {
            PokeServer.LOG.warn("RCT 배틀 기록 정리 실패: {}", ex.toString());
        }
    }

    /** 야생 (광장 마을도 야생 안에 있음), 4.5.0 지옥·엔더 월드. */
    static boolean battleArea(net.minecraft.server.level.ServerPlayer p) {
        return spawnDim(p.level());
    }

    static final int SAFE_LEVEL = 15, SAFE_RADIUS = 170, SAFE_BST = 300;

    static int bst(com.cobblemon.mod.common.pokemon.FormData f) {
        return f.getBaseStats().values().stream().mapToInt(Integer::intValue).sum();
    }

    /** 이 모습이 되려면 필요한 레벨 (레벨 진화만 셈, 앞 단계까지 거슬러 올라감). 진화형이 아니면 1. */
    static int evolveLevel(com.cobblemon.mod.common.pokemon.FormData f) {
        var pre = f.getPreEvolution();
        if (pre == null) return 1;
        int need = evolveLevel(pre.getForm());
        String me = f.getSpecies().getResourceIdentifier().getPath();
        for (var ev : pre.getForm().getEvolutions()) {
            String to = String.valueOf(ev.getResult().getSpecies()).toLowerCase();
            if (!to.substring(to.indexOf(':') + 1).equals(me)) continue;
            for (var r : ev.getRequirements())
                if (r instanceof com.cobblemon.mod.common.pokemon.requirements.LevelRequirement l) need = Math.max(need, l.getMinLevel());
        }
        return need;
    }
    static final Set<String> STRONG = Set.of("legendary", "mythical", "ultra_beast", "paradox");
    /** 스타팅 포켓몬 세대 (Cobblemon 기본 분류 이름). 피카츄·이브이(Special)와 히스이는 뺌. */
    static final java.util.List<String> GENS = java.util.List.of("kanto", "johto", "hoenn", "sinnoh", "unova", "kalos", "alola", "galar", "paldea");

    /** 4. 스타팅 포켓몬: 플레이어마다 세대 하나를 무작위로 정해(태그 poke.gen_<세대>로 기억) 그 세대 3마리만 보여 줌.
     *  고르기 검사(chooseStarter)도 같은 목록을 써서 다른 세대는 고를 수 없음. 튜토리얼을 끝내야 고를 수 있음. */
    /** 7. 스타팅 포켓몬: 레벨 5, 기술은 그 포켓몬이 처음 나온 원작(레드·블루 ~ 스칼렛·바이올렛)에서 레벨 5까지 배우는 것.
     *  출처: Pokémon Showdown 세대별 레벨업 기술 데이터 (Cobblemon 데이터는 여러 세대가 섞여 있어 따로 정함). */
    static final int STARTER_LEVEL = 5;
    static final java.util.Map<String, java.util.List<String>> STARTER_MOVES = java.util.Map.ofEntries(
            java.util.Map.entry("bulbasaur", java.util.List.of("growl", "tackle")),
            java.util.Map.entry("charmander", java.util.List.of("growl", "scratch")),
            java.util.Map.entry("squirtle", java.util.List.of("tackle", "tailwhip")),
            java.util.Map.entry("chikorita", java.util.List.of("growl", "tackle")),
            java.util.Map.entry("cyndaquil", java.util.List.of("leer", "tackle")),
            java.util.Map.entry("totodile", java.util.List.of("leer", "scratch")),
            java.util.Map.entry("treecko", java.util.List.of("leer", "pound")),
            java.util.Map.entry("torchic", java.util.List.of("growl", "scratch")),
            java.util.Map.entry("mudkip", java.util.List.of("growl", "tackle")),
            java.util.Map.entry("turtwig", java.util.List.of("tackle", "withdraw")),
            java.util.Map.entry("chimchar", java.util.List.of("leer", "scratch")),
            java.util.Map.entry("piplup", java.util.List.of("pound", "growl")),
            java.util.Map.entry("snivy", java.util.List.of("tackle", "leer")),
            java.util.Map.entry("tepig", java.util.List.of("tackle", "tailwhip")),
            java.util.Map.entry("oshawott", java.util.List.of("tackle", "tailwhip")),
            java.util.Map.entry("chespin", java.util.List.of("growl", "tackle", "vinewhip")),
            java.util.Map.entry("fennekin", java.util.List.of("scratch", "tailwhip", "ember")),
            java.util.Map.entry("froakie", java.util.List.of("growl", "pound", "bubble")),
            java.util.Map.entry("rowlet", java.util.List.of("leafage", "tackle", "growl")),
            java.util.Map.entry("litten", java.util.List.of("ember", "scratch", "growl")),
            java.util.Map.entry("popplio", java.util.List.of("pound", "watergun", "growl")),
            java.util.Map.entry("grookey", java.util.List.of("growl", "scratch")),
            java.util.Map.entry("scorbunny", java.util.List.of("growl", "tackle")),
            java.util.Map.entry("sobble", java.util.List.of("growl", "pound")),
            java.util.Map.entry("sprigatito", java.util.List.of("leafage", "scratch", "tailwhip")),
            java.util.Map.entry("fuecoco", java.util.List.of("ember", "leer", "tackle")),
            java.util.Map.entry("quaxly", java.util.List.of("growl", "pound", "watergun")));

    static com.cobblemon.mod.common.config.starter.StarterCategory starterLv5(com.cobblemon.mod.common.config.starter.StarterCategory c) {
        var list = new java.util.ArrayList<com.cobblemon.mod.common.api.pokemon.PokemonProperties>();
        for (var props : c.getPokemon()) {
            var q = props.copy();
            q.setLevel(STARTER_LEVEL);
            var moves = STARTER_MOVES.get(String.valueOf(q.getSpecies()).toLowerCase(java.util.Locale.ROOT));
            if (moves != null) q.setMoves(new java.util.ArrayList<>(moves));
            list.add(q);
        }
        return new com.cobblemon.mod.common.config.starter.StarterCategory(c.getName(), c.getOrder(), c.getDisplayName(), list, c.getRandomStarter());
    }

    static void installStarters() {
        com.cobblemon.mod.common.Cobblemon.INSTANCE.setStarterHandler(new com.cobblemon.mod.common.starter.CobblemonStarterHandler() {
            @Override
            public java.util.List<com.cobblemon.mod.common.config.starter.StarterCategory> getStarterList(net.minecraft.server.level.ServerPlayer p) {
                var all = super.getStarterList(p);
                var gens = all.stream().filter(c -> GENS.contains(c.getName().toLowerCase(java.util.Locale.ROOT))).toList();
                if (gens.isEmpty()) return all;
                String saved = p.getTags().stream().filter(t -> t.startsWith("poke.gen_")).map(t -> t.substring(9)).findFirst().orElse("");
                for (var c : gens) if (c.getName().toLowerCase(java.util.Locale.ROOT).equals(saved)) return java.util.List.of(starterLv5(c));
                var c = gens.get(p.getRandom().nextInt(gens.size()));
                p.getTags().removeIf(t -> t.startsWith("poke.gen_"));
                p.addTag("poke.gen_" + c.getName().toLowerCase(java.util.Locale.ROOT));
                return java.util.List.of(starterLv5(c));
            }

            @Override
            public void requestStarterChoice(net.minecraft.server.level.ServerPlayer p) {
                if (!p.getTags().contains("poke.tutorial_done")) {
                    p.displayClientMessage(Component.literal("오박사의 튜토리얼을 끝내면 스타팅 포켓몬을 고를 수 있어요.").withStyle(ChatFormatting.YELLOW), true);
                    return;
                }
                super.requestStarterChoice(p);
            }
        });
    }

    /** 튜토리얼 전에는 고르기를 잠가 "스타팅 포켓몬을 선택하세요" 안내가 뜨지 않게, 끝낸 뒤엔 풂. */
    static void starterLocks(MinecraftServer server) {
        STARTER_AT.entrySet().removeIf(e -> {
            if (server.getTickCount() < e.getValue()) return false;
            var p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) offerStarter(p);
            return true;
        });
        for (var p : server.getPlayerList().getPlayers()) {
            var data = com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager().getGenericData(p);
            boolean lock = !p.getTags().contains("poke.tutorial_done");
            if (!data.getStarterSelected() && data.getStarterLocked() != lock) {
                data.setStarterLocked(lock);
                data.sendToPlayer(p);
            }
        }
    }

    /** G 메뉴 PC: `pc` 명령을 권한 2로 대신 실행하면 창은 열려도 옮길 때 코블몬이 본인 권한을 다시 봐서 막힘 → 본인 전용 링크로 직접 엶. */
    static void openPc(net.minecraft.server.level.ServerPlayer p) {
        if (com.cobblemon.mod.common.util.PlayerExtensionsKt.isInBattle(p)) {
            p.displayClientMessage(net.minecraft.network.chat.Component.literal("배틀 중에는 PC를 열 수 없어요").withStyle(net.minecraft.ChatFormatting.RED), true);
            return;
        }
        var pc = com.cobblemon.mod.common.util.PlayerExtensionsKt.pc(p);
        com.cobblemon.mod.common.api.storage.pc.link.PCLinkManager.INSTANCE.addLink(new com.cobblemon.mod.common.api.storage.pc.link.PCLink(pc, p.getUUID()));
        new com.cobblemon.mod.common.net.messages.client.storage.pc.OpenPCPacket(pc).sendToPlayer(p);
    }

    /** 초기화: 파티·PC의 포켓몬·도감을 모두 지우고 스타팅 포켓몬을 다시 고를 수 있게 (세대도 새로 뽑음). */
    static void wipe(net.minecraft.server.level.ServerPlayer p) {
        com.cobblemon.mod.common.util.PlayerExtensionsKt.party(p).clearParty();
        var pc = com.cobblemon.mod.common.util.PlayerExtensionsKt.pc(p);
        var mons = new java.util.ArrayList<com.cobblemon.mod.common.pokemon.Pokemon>();
        pc.forEach(mons::add);
        mons.forEach(pc::remove);
        var data = com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager().getGenericData(p);
        data.setStarterSelected(false);
        data.setStarterUUID(null);
        data.setStarterPrompted(false);
        data.setStarterLocked(true);   // 튜토리얼을 다시 끝내면 starterLocks가 풂
        data.sendToPlayer(p);
        // 1. 도감 기록도 처음부터 (도감 칭호·보상이 다시 쌓이게)
        var mgr = com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager();
        var dex = mgr.getPokedexData(p);
        dex.getSpeciesRecords().clear();
        mgr.saveSingle(dex, com.cobblemon.mod.common.api.storage.player.PlayerInstancedDataStoreTypes.INSTANCE.getPOKEDEX());
        mgr.syncAllToPlayer(p);
        p.getTags().removeIf(t -> t.startsWith("poke.gen_"));
    }

    /** 튜토리얼을 끝냈고 아직 안 골랐으면 스타팅 포켓몬 선택 창을 엶. */
    /** 튜토리얼을 끝낸 사람: 이 틱이 지나면 스타팅 고르기 창을 띄움 (starterLocks가 1초마다 확인). */
    static final java.util.Map<UUID, Integer> STARTER_AT = new java.util.HashMap<>();

    static void offerStarter(net.minecraft.server.level.ServerPlayer p) {
        var data = com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager().getGenericData(p);
        if (data.getStarterSelected()) return;
        data.setStarterLocked(false);
        com.cobblemon.mod.common.Cobblemon.INSTANCE.getStarterHandler().requestStarterChoice(p);
    }

    /** 레벨 차이에 따른 포획률 배율. */
    static float catchFactor(int target, int mine) {
        int over = target - mine - 5;
        return over <= 0 ? 1f : Math.max(0.1f, 1f - over * 0.05f);
    }

    static int partyMax(net.minecraft.server.level.ServerPlayer p) {
        int max = 1;
        for (var mon : com.cobblemon.mod.common.util.PlayerExtensionsKt.party(p)) if (mon != null) max = Math.max(max, mon.getLevel());
        return max;
    }

    /** 데이터팩이 저장한 야생 첫 스폰(storage poke:state wildspawn) 근처인가. */
    /** 6. 1시간마다(서버가 켜져 있는 동안) LEGEND_CHANCE(4.29.4부터 70%) 확률(2번 연속 안 나오면 다음엔 꼭)로 야생·지옥·엔더의 무작위 플레이어 근처에, 그 차원에 맞는 전설·환상 포켓몬 하나 (종은 등급 가중치 legendWeight, 배틀 전용 폼 제외).
     *  초보 구역(첫 스폰 근처)엔 안 나옴. 그 시각에 셋 다 아무도 없으면 이번은 건너뛰고 다음 시각에. */
    static void legendTick(MinecraftServer server) {
        int now = server.getTickCount();
        if (PokeServer.nextLegend < 0) PokeServer.nextLegend = now + PokeServer.LEGEND_TICKS;
        if (now < PokeServer.nextLegend) return;
        PokeServer.nextLegend = now + PokeServer.LEGEND_TICKS;
        // 4.17.0 확률 + 보정: LEGEND_PITY번 연속 안 나왔으면 이번엔 꼭 시도. 안 나오면(확률 실패·야생에 사람 없음) 공지
        boolean roll = PokeServer.legendMiss >= PokeServer.LEGEND_PITY || server.overworld().getRandom().nextDouble() < PokeServer.LEGEND_CHANCE;
        if (roll && spawnLegend(server) != null) { PokeServer.legendMiss = 0; return; }
        PokeServer.legendMiss++;
        String why = roll ? "전설의 포켓몬이 나타나려 했지만 야생(초보 구역 밖)·지옥·엔더에 아무도 없었다..." : "이번 시간에는 전설의 포켓몬이 나타나지 않았다...";
        server.getPlayerList().broadcastSystemMessage(Component.literal("✦ " + why).withStyle(ChatFormatting.GRAY), false);
        PokeServer.LOG.info("전설 안 나옴: {} (연속 {}번)", roll ? "대상 없음" : "확률", PokeServer.legendMiss);
    }
    /** 4.18.2 차원(야생·지옥·엔더) → 그 차원에 나올 수 있는 종 → 그 차원 바이옴에 맞는 출현 설정들 (처음 소환 때 한 번 만듦). */
    static java.util.Map<String, java.util.Map<com.cobblemon.mod.common.pokemon.Species, java.util.List<com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail>>> legends;
    static final java.util.List<String> LEGEND_DIMS = java.util.List.of("poke:wild", "poke:nether", "poke:end");
    /** 4.18.2 배틀 전용 폼(지가르데 코어·퍼펙트 등)은 배틀이 안 걸리고 못 잡음. Cobblemon 1.8.4엔 battleOnly 값이 없어 종 데이터에서 뽑은 aspect로 거름 */
    static final Set<String> BATTLE_ONLY = Set.of("core-percent", "complete-percent", "mega", "mega_x", "mega_y", "primal", "eternamax", "ultra-fusion", "crowned", "active-mode", "terastal-form", "stellar-form");

    /** 4.17.0 전설 등급 가중치(종마다 한 번): 종족값 660 이상(그란돈·아르세우스 등) 1, 환상 2, 나머지 전설 6 */
    /** 4.28.10 최근 LEGEND_RECENT번 안에 나온 종은 뽑힐 가중치가 1/LEGEND_RECENT_CUT (같은 전설이 연달아 안 나오게). */
    static final int LEGEND_RECENT = 5, LEGEND_RECENT_CUT = 4;
    static int pickWeight(java.util.List<String> recent, com.cobblemon.mod.common.pokemon.Species sp) {
        return legendWeight(sp) * (recent.contains(sp.getResourceIdentifier().toString()) ? 1 : LEGEND_RECENT_CUT);
    }
    static int legendWeight(com.cobblemon.mod.common.pokemon.Species sp) {
        int bst = sp.getBaseStats().values().stream().mapToInt(Integer::intValue).sum();
        return bst >= 660 ? 1 : sp.getLabels().contains("mythical") ? 2 : 6;
    }

    /** 출현 설정의 바이옴 조건 중 하나가 이 바이옴에 맞나 (바이옴 조건이 없는 설정은 false: 야생에서 따로 넣음) */
    static boolean fitsBiome(com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail d, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome) {
        return d.getConditions().stream().anyMatch(c -> c.getBiomes() != null && c.getBiomes().stream().anyMatch(b -> b.fits(biome)));
    }

    /** 4.20.0 바이옴 맞추기 검사: 검사한 곳의 4x4칸 수(땅 "L:"·물 "W:"·기타 "O:", 고치기 전·후)로 종마다 나올 수 있는 넓이를 셈.
     *  땅 위(grounded)는 땅 칸, 물속·물 위·바다 바닥은 물 칸, 나머지는 모든 칸. 전설·환상은 1시간 소환이라 뺌. 넓이가 0이 되거나 크게 준 종을 알림. */
    static java.util.List<String> biomeFixSpecies(MinecraftServer server, java.util.Map<String, Integer> before, java.util.Map<String, Integer> after) {
        var reg = server.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        var holders = new java.util.HashMap<String, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>();
        for (var k : before.keySet()) holders.computeIfAbsent(k.substring(2), b -> reg.getHolder(net.minecraft.resources.ResourceLocation.withDefaultNamespace(b)).orElse(null));
        for (var k : after.keySet()) holders.computeIfAbsent(k.substring(2), b -> reg.getHolder(net.minecraft.resources.ResourceLocation.withDefaultNamespace(b)).orElse(null));
        var sb = new java.util.TreeMap<String, long[]>();   // 종 → {전, 후}
        for (var d : com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            var names = new java.util.ArrayList<String>();
            if (d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail pd) names.add(pd.getPokemon().getSpecies());
            else if (d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail hd) for (var m : hd.getHerdablePokemon()) names.add(m.getPokemon().getSpecies());
            else continue;
            boolean noBiome = d.getConditions().isEmpty() || d.getConditions().stream().anyMatch(c -> c.getBiomes() == null || c.getBiomes().isEmpty());
            String pt = d.getSpawnablePositionType().getName();
            String cats = pt.equals("grounded") ? "LWU" : pt.equals("submerged") || pt.equals("surface") || pt.equals("seafloor") ? "W" : "LWUO";   // 땅 위 종도 물 칸(얼음·섬)에 나옴
            long[] ab = new long[2];
            int i = 0;
            for (var t : java.util.List.of(before, after)) {
                for (var e : t.entrySet()) {
                    if (cats.indexOf(e.getKey().charAt(0)) < 0) continue;
                    var h = holders.get(e.getKey().substring(2));
                    if (h != null && d.getAnticonditions().stream().noneMatch(c -> c.getBiomes() != null && c.getBiomes().stream().anyMatch(x -> x.fits(h)))
                            && (noBiome || d.getConditions().stream().anyMatch(c -> c.getBiomes() != null && c.getBiomes().stream().anyMatch(x -> x.fits(h))))) ab[i] += e.getValue();
                }
                i++;
            }
            for (String n : names) {
                if (n == null) continue;
                var sp = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(n.contains(":") ? n.substring(n.indexOf(':') + 1) : n);
                if (sp == null || sp.getLabels().contains("legendary") || sp.getLabels().contains("mythical")) continue;
                sb.merge(sp.getName(), ab.clone(), (x, y) -> new long[]{x[0] + y[0], x[1] + y[1]});
            }
        }
        var lost = new java.util.ArrayList<String>(); var shrunk = new java.util.ArrayList<String>();
        int had = 0, has = 0;
        for (var e : sb.entrySet()) {
            long b = e.getValue()[0], a = e.getValue()[1];
            if (b > 0) had++;
            if (a > 0) has++;
            if (b > 0 && a == 0) lost.add(e.getKey());
            else if (b > 0 && a * 5 < b) shrunk.add(e.getKey() + "(" + (100 * a / b) + "%)");
        }
        return java.util.List.of(String.format("검사한 곳에서 나올 수 있는 종(전설 제외): 전 %d종 → 뒤 %d종", had, has),
                "나올 곳이 없어지는 종: " + (lost.isEmpty() ? "없음" : lost), "나올 넓이가 1/5 아래로 주는 종: " + (shrunk.isEmpty() ? "없음" : shrunk));
    }

    static void buildLegends(MinecraftServer server) {
        var bySpecies = new java.util.LinkedHashMap<com.cobblemon.mod.common.pokemon.Species, java.util.List<com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail>>();
        for (var d : com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            if (!(d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail pd) || pd.getPokemon().getSpecies() == null) continue;
            String name = pd.getPokemon().getSpecies();
            var sp = name.contains(":") ? com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByIdentifier(net.minecraft.resources.ResourceLocation.parse(name))
                    : com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(name);
            if (sp == null || !(sp.getLabels().contains("legendary") || sp.getLabels().contains("mythical"))) continue;
            if (pd.getPokemon().create().getForm().getAspects().stream().anyMatch(BATTLE_ONLY::contains)) { PokeServer.LOG.info("전설 출현에서 뺌(배틀 전용 폼): {}", pd.getPokemon().getOriginalString()); continue; }
            bySpecies.computeIfAbsent(sp, k -> new java.util.ArrayList<>()).add(pd);
        }
        legends = new java.util.HashMap<>();
        var placed = new HashSet<com.cobblemon.mod.common.pokemon.Species>();
        for (String dim : LEGEND_DIMS) {
            var level = server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse(dim)));
            var pool = new java.util.LinkedHashMap<com.cobblemon.mod.common.pokemon.Species, java.util.List<com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail>>();
            if (level != null) {
                var biomes = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
                bySpecies.forEach((sp, ds) -> {
                    var fit = ds.stream().filter(d -> biomes.stream().anyMatch(b -> fitsBiome(d, b))).toList();
                    if (!fit.isEmpty()) { pool.put(sp, fit); placed.add(sp); }
                });
            }
            legends.put(dim, pool);
        }
        // 어느 차원 바이옴에도 안 맞는 종(바이옴 조건 없음·모드 바이옴 전용)은 야생에서 (모든 전설이 나올 수 있게)
        bySpecies.forEach((sp, ds) -> { if (!placed.contains(sp)) legends.get("poke:wild").put(sp, ds); });
        legends.forEach((dim, pool) -> PokeServer.LOG.info("전설 출현 {}: {}종, 가중치 합 {}: {}", dim, pool.size(), pool.keySet().stream().mapToInt(CobblemonHooks::legendWeight).sum(),
                pool.keySet().stream().map(sp -> sp.getName() + "(" + legendWeight(sp) + ")").toList()));
    }

    static String spawnLegend(MinecraftServer server) {
        if (legends == null) buildLegends(server);
        var players = new java.util.ArrayList<>(server.getPlayerList().getPlayers().stream()
                .filter(p -> !p.isSpectator() && !legends.getOrDefault(p.level().dimension().location().toString(), java.util.Map.of()).isEmpty()
                        && !(p.level().dimension().location().toString().equals("poke:wild") && nearFirstSpawn(server, p.blockPosition()))).toList());
        if (players.isEmpty()) return null;
        {   // 야생(초보 구역 밖)·지옥·엔더에 있는 사람 모두 같은 확률로 한 명 (4.18.4 건너뛰기 없음)
            var p = players.get(server.overworld().getRandom().nextInt(players.size()));
            var level = p.serverLevel();
            boolean wild = level.dimension().location().toString().equals("poke:wild");
            var pool = legends.get(level.dimension().location().toString());
            var biome = level.getBiome(p.blockPosition());
            // 4.18.2 종은 등급 가중치로 그 차원 목록에서 (4.18.2 지옥·엔더 전용 전설은 그 차원에서만). 그 종 설정 중 지금 바이옴에 맞는 게 있으면 그것, 없으면 아무거나
            var recent = ServerData.get(server).recentLegends;
            int r = level.getRandom().nextInt(pool.keySet().stream().mapToInt(sp -> pickWeight(recent, sp)).sum());
            var all = pool.values().iterator().next();
            for (var e : pool.entrySet()) if ((r -= pickWeight(recent, e.getKey())) < 0) { all = e.getValue(); break; }
            var fit = all.stream().filter(d -> fitsBiome(d, biome)).toList();
            var same = fit.isEmpty() ? all : fit;
            var d = same.get(level.getRandom().nextInt(same.size()));
            var props = d.getPokemon().copy();
            var range = d.getLevelRange();
            if (props.getLevel() == null) props.setLevel(range != null ? range.getFirst() + level.getRandom().nextInt(range.getLast() - range.getFirst() + 1) : 70);
            var mon = props.createEntity(level);
            double a = level.getRandom().nextDouble() * Math.PI * 2;
            int x = (int) (p.getX() + Math.cos(a) * 16), z = (int) (p.getZ() + Math.sin(a) * 16);
            if (wild && nearFirstSpawn(server, new net.minecraft.core.BlockPos(x, 0, z))) {   // 6. 나올 자리가 초보 구역이면 첫 스폰 반대쪽으로 (그 사람은 구역 밖이라 16칸 더 밖은 항상 구역 밖)
                var s = server.getCommandStorage().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("poke", "state")).getCompound("wildspawn");
                a = Math.atan2(p.getZ() - s.getDouble("z"), p.getX() - s.getDouble("x"));
                x = (int) (p.getX() + Math.cos(a) * 16); z = (int) (p.getZ() + Math.sin(a) * 16);
            }
            // 지옥은 천장, 엔더는 허공이라 높이 지도 대신 플레이어 높이 근처에서 발 디딜 곳을 찾음 (없으면 플레이어 자리)
            int y = wild ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) : Integer.MIN_VALUE;
            if (y <= level.getMinBuildHeight()) y = groundNear(level, x, p.getBlockY(), z);   // 4.18.2 야생도 높이 지도가 아직 없으면(세계 바닥) 같은 방법으로
            if (y == Integer.MIN_VALUE) { x = p.getBlockX(); y = p.getBlockY(); z = p.getBlockZ(); }
            mon.moveTo(x + .5, y, z + .5, level.getRandom().nextFloat() * 360, 0);
            level.addFreshEntity(mon);
            String id = mon.getPokemon().getSpecies().getResourceIdentifier().toString();
            recent.remove(id); recent.add(0, id);
            while (recent.size() > LEGEND_RECENT) recent.remove(recent.size() - 1);
            ServerData.get(server).setDirty();
            var name = mon.getPokemon().getSpecies().getTranslatedName();
            server.getPlayerList().broadcastSystemMessage(Component.literal("✦ 전설의 포켓몬 ").withStyle(ChatFormatting.GOLD)
                    .append(name.copy().withStyle(ChatFormatting.YELLOW)).append(Component.literal(" 이(가) " + p.getGameProfile().getName() + " 근처에 나타났다!").withStyle(ChatFormatting.GOLD)), false);
            PokeServer.LOG.info("전설 출현: {} Lv{} → {} ({} {} {})", d.getPokemon().getSpecies(), mon.getPokemon().getLevel(), p.getGameProfile().getName(), x, y, z);
            return d.getPokemon().getSpecies();
        }
    }

    static java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestSpecies(com.mojang.brigadier.suggestion.SuggestionsBuilder b) {
        return net.minecraft.commands.SharedSuggestionProvider.suggest(com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getImplemented().stream()
                .map(sp -> sp.getResourceIdentifier().getPath()), b);
    }

    /** 4.18.6 /pokeserver spawnchance 종: 코블몬 /checkspawn과 같은 방법으로 지금 자리의 출현 설정별 확률을 그룹마다 구해
     *  (그룹 비율 × 그룹 안 비율)로 그 종의 확률을 보여 줌. 서버가 나중에 거르는 규칙(전설 자연 출현 없음·초보 구역·광장)은 아래 줄로 따로 알림. */
    static int spawnChance(net.minecraft.commands.CommandSourceStack src, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p = src.getPlayerOrException();
        var species = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getByName(id.toLowerCase(java.util.Locale.ROOT));
        if (species == null) { src.sendSuccess(() -> Component.literal("그런 포켓몬이 없어요: " + id).withStyle(ChatFormatting.RED), false); return 0; }
        var level = p.serverLevel();
        var cfg = com.cobblemon.mod.common.Cobblemon.INSTANCE.getConfig();
        var spawner = com.cobblemon.mod.common.util.PlayerExtensionsKt.getSpawner(p);
        int d = cfg.getSpawningZoneDiameter(), h = cfg.getSpawningZoneHeight();
        var input = new com.cobblemon.mod.common.api.spawning.spawner.SpawningZoneInput(new com.cobblemon.mod.common.api.spawning.SpawnCause(spawner, p), level,
                net.minecraft.util.Mth.ceil(p.getX() - d / 2f), net.minecraft.util.Mth.ceil(p.getY() - h / 2f), net.minecraft.util.Mth.ceil(p.getZ() - d / 2f), d, h, d);
        var zone = com.cobblemon.mod.common.Cobblemon.INSTANCE.getSpawningZoneGenerator().generate(spawner, input);
        var positions = com.cobblemon.mod.common.Cobblemon.INSTANCE.getAreaSpawnablePositionResolver().resolve(spawner,
                com.cobblemon.mod.common.api.spawning.position.calculators.SpawnablePositionCalculator.Companion.getPrioritizedAreaCalculators(), zone);
        var buckets = com.cobblemon.mod.common.api.spawning.BestSpawner.INSTANCE.getConfig().getWorldBuckets();
        float sum = 0; for (float w : buckets.values()) sum += w;
        var rows = new java.util.LinkedHashMap<String, Double>();   // "설정 (그룹)" → 전체 확률 %
        var herds = new java.util.LinkedHashMap<String, double[]>();   // 무리 출현: "무리 id (그룹)" → {무리가 나올 확률 %, 무리 한 마리가 이 종일 비율}
        for (var b : buckets.entrySet())
            for (var e : spawner.getSelector().getProbabilities(spawner, b.getKey(), positions).entrySet()) {
                double pct = (double) b.getValue() / sum * e.getValue();
                if (e.getKey() instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail pd && isSpecies(species, pd.getPokemon()))
                    rows.merge(pd.getPokemon().getOriginalString() + " (" + b.getKey() + ")", pct, Double::sum);
                else if (e.getKey() instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail hd) {
                    double all = 0, mine = 0;
                    for (var m : hd.getHerdablePokemon()) { all += m.getWeight(); if (isSpecies(species, m.getPokemon())) mine += m.getWeight(); }
                    if (mine > 0) herds.merge(hd.getId() + " (" + b.getKey() + ")", new double[]{pct, mine / all}, (x, y) -> new double[]{x[0] + y[0], x[1]});
                }
            }
        var name = species.getTranslatedName().copy().withStyle(ChatFormatting.YELLOW);
        var biome = level.getBiome(p.blockPosition()).unwrapKey().map(k -> k.location().toString()).orElse("?");
        src.sendSuccess(() -> Component.literal("── ").append(name).append(Component.literal(" 출현 확률 (지금 자리, 바이옴 " + biome + ")")), false);
        if (rows.isEmpty() && herds.isEmpty()) src.sendSuccess(() -> Component.literal("  여기서는 안 나옴 (바이옴·시간·날씨·높이·주변 블록 조건이 안 맞음)").withStyle(ChatFormatting.GRAY), false);
        for (var r : rows.entrySet()) src.sendSuccess(() -> Component.literal(String.format("  %s: %.4f%%", r.getKey(), r.getValue())), false);
        double total = rows.values().stream().mapToDouble(Double::doubleValue).sum();
        if (rows.size() > 1) src.sendSuccess(() -> Component.literal(String.format("  합계: %.4f%%", total)).withStyle(ChatFormatting.GOLD), false);
        for (var hr : herds.entrySet()) src.sendSuccess(() -> Component.literal(String.format("  무리 %s: 무리가 나올 확률 %.4f%%, 무리 한 마리가 이 종일 비율 %.0f%%", hr.getKey(), hr.getValue()[0], hr.getValue()[1] * 100)), false);
        // 서버 규칙 (ENTITY_SPAWN에서 거르는 것)
        var labels = species.getLabels();
        if (labels.contains("legendary") || labels.contains("mythical"))
            src.sendSuccess(() -> Component.literal("  ※ 전설·환상: 자연 출현은 서버가 막음. 1시간마다 자동 소환으로만 나옴").withStyle(ChatFormatting.RED), false);
        else if (level.dimension().location().toString().equals("poke:wild") && nearFirstSpawn(p.getServer(), p.blockPosition()))
            src.sendSuccess(() -> Component.literal("  ※ 초보 구역: 15레벨로 깎이고, 종족값 300 넘는 종·그 레벨에 아직 진화 못 했을 종은 안 나옴").withStyle(ChatFormatting.GRAY), false);
        src.sendSuccess(() -> Component.literal("  (한 번 출현할 때 이 포켓몬일 확률. 그룹 비율 × 그룹 안 비율, 코블몬 /checkspawn과 같은 계산)").withStyle(ChatFormatting.DARK_GRAY), false);
        return rows.isEmpty() && herds.isEmpty() ? 0 : 1;
    }

    /** 4.22.0 /출현 종 (/spawninfo): 누구나. 그 종이 나오는 곳(차원·바이옴)·조건·확률만 본인에게만 보여 줌 (다른 글 없음).
     *  확률은 바이옴마다 (그룹 비율 × 이 설정 가중치 ÷ 그 바이옴에 맞는 같은 그룹·같은 자리 종류 설정의 가중치 합)이라 시간·날씨·주변 블록은 뺀 대략값.
     *  전설·환상은 자연 출현을 막으니 1시간 소환 기준 (legendTick: LEGEND_CHANCE, 2번 연속 실패하면 다음엔 꼭 → 오래 보면 시간당 PokeServer.legendRate()). */
    static void registerSpawnInfo(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> d) {
        for (String name : new String[]{"출현", "spawninfo"}) d.register(net.minecraft.commands.Commands.literal(name)
                .then(net.minecraft.commands.Commands.argument("species", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .suggests((c, b) -> { koNames(); return net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.stream.Stream.concat(KO.keySet().stream(), FORMS.keySet().stream().filter(k -> !k.matches("[a-z0-9]+"))), b); })
                        .executes(c -> spawnInfo(c.getSource().getPlayerOrException(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "species")))));
    }

    static java.util.Map<String, String> KO;   // 한국어 이름(띄어쓰기 없이) → 종 id
    static java.util.Map<String, String[]> FORMS;   // 폼 이름(히스이조로아크, 조로아크히스이, zoroarkhisui) → {종 id, 폼 이름}
    /** 폼 한국어 이름. "종:폼"(플라베베 무리는 "flower:폼")이 먼저, 없으면 폼 이름만. 여기 없는 폼은 영어로 찾음 (zoroark hisui) */
    static final java.util.Map<String, String> FORM_KO = java.util.Map.ofEntries(java.util.Map.entry("Alola", "알로라"), java.util.Map.entry("Galar", "가라르"),
            java.util.Map.entry("Hisui", "히스이"), java.util.Map.entry("Paldea", "팔데아"), java.util.Map.entry("Paldea-Combat", "팔데아컴뱃종"), java.util.Map.entry("Paldea-Blaze", "팔데아블레이즈종"),
            java.util.Map.entry("Paldea-Aqua", "팔데아워터종"), java.util.Map.entry("Alola-Bias", "알로라 진화형"), java.util.Map.entry("Galar-Bias", "가라르 진화형"), java.util.Map.entry("Hisui-Bias", "히스이 진화형"),
            java.util.Map.entry("Eternal", "영원의꽃"), java.util.Map.entry("Bloodmoon", "붉은보름달"), java.util.Map.entry("Galar-Zen", "가라르달마모드"),
            java.util.Map.entry("flower:Yellow", "노란꽃"), java.util.Map.entry("flower:Orange", "주황꽃"), java.util.Map.entry("flower:Blue", "파란꽃"), java.util.Map.entry("flower:White", "하얀꽃"),
            java.util.Map.entry("squawkabilly:Blue", "파란깃털"), java.util.Map.entry("squawkabilly:Yellow", "노란깃털"), java.util.Map.entry("squawkabilly:White", "하얀깃털"));
    /** 4.30.2 그 모습(aspects: 알로라 등)으로 포켓몬 만들기. PokemonProperties.setAspects는 실제 포켓몬에 안 들어가서(일반 모습이 됨)
     *  "종 aspect… level=N" 문자열로 만들어 종 특성(지역 폼 등)을 켬. 그래도 모습이 다르면 그 aspect를 고정으로 넣음. */
    static com.cobblemon.mod.common.pokemon.Pokemon make(com.cobblemon.mod.common.pokemon.Species sp, java.util.Collection<String> aspects, int level) {
        var mon = com.cobblemon.mod.common.api.pokemon.PokemonProperties.Companion.parse(sp.getResourceIdentifier() + " " + String.join(" ", aspects) + " level=" + level).create();
        if (mon.getSpecies() != sp) {   // 다른 낱말로 읽힌 때를 대비해 종부터 다시
            var props = new com.cobblemon.mod.common.api.pokemon.PokemonProperties();
            props.setSpecies(sp.getResourceIdentifier().toString());
            props.setLevel(level);
            mon = props.create();
        }
        if (!mon.getForm().getAspects().containsAll(aspects)) mon.setForcedAspects(new java.util.HashSet<>(aspects));
        return mon;
    }
    static String formKo(com.cobblemon.mod.common.pokemon.Species sp, String form) {
        String n = sp.getName().toLowerCase(java.util.Locale.ROOT);
        return FORM_KO.getOrDefault((n.equals("flabebe") || n.equals("floette") || n.equals("florges") ? "flower" : n) + ":" + form, FORM_KO.getOrDefault(form, form));
    }
    static java.util.Map<String, String> koNames() {
        if (KO != null) return KO;
        var m = new java.util.TreeMap<String, String>();
        var forms = new java.util.TreeMap<String, String[]>();
        try {
            var path = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("cobblemon").flatMap(c -> c.findPath("assets/cobblemon/lang/ko_kr.json"));
            if (path.isPresent()) for (var e : com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path.get())).getAsJsonObject().entrySet()) {
                String k = e.getKey();
                if (!k.startsWith("cobblemon.species.") || !k.endsWith(".name")) continue;
                String id = k.substring(18, k.length() - 5);
                var sp = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getByName(id);
                if (sp == null) continue;
                String ko = e.getValue().getAsString().replace(" ", "");
                m.putIfAbsent(ko, id);
                for (var f : sp.getForms()) {
                    if (f.getName().endsWith("-Bias")) continue;   // 모습은 같고 진화만 다름: 따로 찾지 않고 결과에 표시만
                    String[] v = {id, f.getName()};
                    forms.putIfAbsent((id + f.getName()).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", ""), v);
                    String fk = formKo(sp, f.getName());
                    if (!fk.equals(f.getName())) { forms.putIfAbsent(fk.replace(" ", "") + ko, v); forms.putIfAbsent(ko + fk.replace(" ", ""), v); }
                }
            }
        } catch (Exception ex) { PokeServer.LOG.warn("포켓몬 한국어 이름 읽기 실패", ex); }
        FORMS = forms;
        return KO = m;
    }

    static final java.util.Map<String, String> DIM_KO = java.util.Map.of("poke:wild", "야생", "poke:nether", "지옥", "poke:end", "엔더");
    static final java.util.Map<String, String> TIME_KO = java.util.Map.of("day", "낮", "night", "밤", "dawn", "새벽", "dusk", "해질녘", "morning", "아침",
            "noon", "한낮", "afternoon", "오후", "midnight", "한밤", "twilight", "새벽·해질녘");
    static final java.util.Map<String, String> TYPE_KO = java.util.Map.of("grounded", "땅 위", "submerged", "물속", "surface", "물 위", "seafloor", "물 바닥", "fishing", "낚시", "lavafloor", "용암 바닥");
    static final java.util.Map<String, String> STRUCT_KO = java.util.Map.ofEntries(java.util.Map.entry("village", "마을"), java.util.Map.entry("ruined_portal", "폐허가 된 차원문"),
            java.util.Map.entry("stronghold", "요새"), java.util.Map.entry("mineshaft", "폐광"), java.util.Map.entry("ancient_city", "고대 도시"), java.util.Map.entry("shipwreck", "난파선"),
            java.util.Map.entry("ocean_ruin", "해저 폐허"), java.util.Map.entry("desert_pyramid", "사막 피라미드"), java.util.Map.entry("jungle_pyramid", "정글 사원"), java.util.Map.entry("igloo", "이글루"),
            java.util.Map.entry("pillager_outpost", "약탈자 전초기지"), java.util.Map.entry("mansion", "삼림 대저택"), java.util.Map.entry("trial_chambers", "시련의 회당"), java.util.Map.entry("trail_ruins", "오솔길 폐허"),
            java.util.Map.entry("bastion_remnant", "보루 잔해"), java.util.Map.entry("fortress", "네더 요새"), java.util.Map.entry("end_city", "엔드 시티"), java.util.Map.entry("swamp_hut", "늪지 오두막"),
            java.util.Map.entry("ocean_monument", "해저 유적"), java.util.Map.entry("monument", "해저 유적"), java.util.Map.entry("nether_fossil", "네더 화석"));
    static java.util.Map<String, java.util.List<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>> DIM_BIOMES;
    static java.util.Map<String, Double> WSUM;   // "그룹|자리 종류|바이옴" → 가중치 합

    static boolean fits(com.cobblemon.mod.common.api.spawning.detail.SpawnDetail d, com.cobblemon.mod.common.api.spawning.condition.SpawningCondition<?> c, net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b) {
        if (d.getAnticonditions().stream().anyMatch(a -> a.getBiomes() != null && a.getBiomes().stream().anyMatch(x -> x.fits(b)))) return false;
        return c == null || c.getBiomes() == null || c.getBiomes().isEmpty() || c.getBiomes().stream().anyMatch(x -> x.fits(b));
    }

    /** 출현 설정이 우리 차원(야생·지옥·엔더)에 나올 수 있나: 차원 조건이 있으면 그 안에 우리 차원이 있어야 함 */
    static boolean dimOk(com.cobblemon.mod.common.api.spawning.condition.SpawningCondition<?> c, String dim) {
        return c == null || c.getDimensions() == null || c.getDimensions().isEmpty() || c.getDimensions().stream().anyMatch(x -> x.toString().equals(dim));
    }

    static void spawnTables(MinecraftServer server) {
        if (WSUM != null) return;
        DIM_BIOMES = new java.util.LinkedHashMap<>();
        for (String dim : LEGEND_DIMS) {
            var level = server.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.parse(dim)));
            if (level != null) DIM_BIOMES.put(dim, level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                    .sorted(java.util.Comparator.comparing(h -> h.unwrapKey().map(k -> k.location().toString()).orElse(""))).toList());
        }
        var w = new java.util.HashMap<String, Double>();
        for (var d : com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            String type = d.getSpawnablePositionType().getName();
            var conds = d.getConditions().isEmpty() ? java.util.Collections.<com.cobblemon.mod.common.api.spawning.condition.SpawningCondition<?>>singletonList(null) : d.getConditions();
            for (var e : DIM_BIOMES.entrySet()) for (var b : e.getValue())
                if (conds.stream().anyMatch(c -> dimOk(c, e.getKey()) && fits(d, c, b)))
                    w.merge(d.getBucket() + "|" + type + "|" + b.unwrapKey().map(k -> k.location().toString()).orElse(""), (double) d.getWeight(), Double::sum);
        }
        WSUM = w;
    }

    static int spawnInfo(ServerPlayer p, String input) {
        String key = input.replace(" ", "").replace("영혼의꽃", "영원의꽃").replaceAll("(폼|모습|의모습)$", "");
        String id = koNames().getOrDefault(key, key.toLowerCase(java.util.Locale.ROOT)), form = null;
        var f = FORMS.get(FORMS.containsKey(key) ? key : key.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9가-힣]", ""));
        if (f != null) { id = f[0]; form = f[1]; }
        var sp = id.matches("[a-z0-9_.-]+") ? com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getByName(id) : null;   // 다른 글자는 id로 못 씀 (예외)
        if (sp == null) { p.sendSystemMessage(Component.literal("그런 포켓몬이 없어요: " + input).withStyle(ChatFormatting.RED)); return 0; }
        var lines = spawnLines(p.server, sp, form);
        lines.forEach(p::sendSystemMessage);
        return 1;
    }

    static Component label(String name) { return Component.literal(name + " ").withStyle(ChatFormatting.GOLD); }

    static String pct(double v) { return v >= 1 ? String.format("%.1f", v) : v <= 0 ? "0" : new java.math.BigDecimal(v).round(new java.math.MathContext(2)).stripTrailingZeros().toPlainString(); }   // 1% 아래는 유효숫자 두 자리

    /** form이 null이면 모든 폼, 아니면 그 폼만. 기본 폼이 아닌 출현은 조건 앞에 폼 이름을 붙임 */
    static java.util.List<Component> spawnLines(MinecraftServer server, com.cobblemon.mod.common.pokemon.Species sp, String form) {
        spawnTables(server);
        var out = new java.util.ArrayList<Component>();
        var labels = sp.getLabels();
        if (labels.contains("legendary") || labels.contains("mythical")) {
            if (legends == null) buildLegends(server);
            for (String dim : LEGEND_DIMS) {
                var pool = legends.getOrDefault(dim, java.util.Map.of());
                if (!pool.containsKey(sp)) continue;
                var recent = ServerData.get(server).recentLegends;
                double share = (double) pickWeight(recent, sp) / pool.keySet().stream().mapToInt(s -> pickWeight(recent, s)).sum();
                out.add(label("장소").copy().append(Component.literal(DIM_KO.get(dim) + " 어디든" + (dim.equals("poke:wild") ? " (초보 구역 밖)" : ""))));
                out.add(label("조건").copy().append(Component.literal("1시간마다, 야생·지옥·엔더에 있는 접속자 중 무작위 1명 근처 (그 사람이 " + DIM_KO.get(dim) + "에 있을 때)")));
                out.add(label("확률").copy().append(Component.literal("1시간마다 약 " + pct(PokeServer.legendRate() * share) + "% (전설 출현 약 " + Math.round(PokeServer.legendRate()) + "% × 이 종 " + pct(100 * share) + "%)" + (recent.contains(sp.getResourceIdentifier().toString()) ? ", 최근 " + LEGEND_RECENT + "번 안에 나와서 1/" + LEGEND_RECENT_CUT + "로 낮아짐" : ""))));
            }
            if (out.isEmpty()) out.add(label("장소").copy().append(Component.literal("없음")));
            return out;
        }
        var buckets = com.cobblemon.mod.common.api.spawning.BestSpawner.INSTANCE.getConfig().getWorldBuckets();
        float bsum = 0; for (float f : buckets.values()) bsum += f;
        boolean safeOut = bst(sp.getStandardForm()) > SAFE_BST || evolveLevel(sp.getStandardForm()) > SAFE_LEVEL;
        record Row(java.util.Map<String, java.util.List<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>> where, Component cond, java.util.Map<String, Double> prob) {}
        var rows = new java.util.LinkedHashMap<String, Row>();
        String std = sp.getStandardForm().getName();
        for (var d : com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools.WORLD_SPAWN_POOL.getDetails()) {
            var fracs = new java.util.LinkedHashMap<String, Double>();   // 폼 이름 → 이 출현에서 그 폼이 차지하는 몫
            if (d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail pd && isSpecies(sp, pd.getPokemon())) fracs.put(pd.getPokemon().create().getForm().getName(), 1.0);
            else if (d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail hd) {
                double all = 0;
                for (var m : hd.getHerdablePokemon()) { all += m.getWeight(); if (isSpecies(sp, m.getPokemon())) fracs.merge(m.getPokemon().create().getForm().getName(), (double) m.getWeight(), Double::sum); }
                for (var e : fracs.entrySet()) e.setValue(e.getValue() / all);
            }
            if (form != null) fracs.keySet().retainAll(java.util.Set.of(form));
            for (var fe : fracs.entrySet()) {
            double frac = fe.getValue();
            String type = d.getSpawnablePositionType().getName();
            double share = buckets.getOrDefault(d.getBucket(), 0f) / bsum;
            var conds = d.getConditions().isEmpty() ? java.util.Collections.<com.cobblemon.mod.common.api.spawning.condition.SpawningCondition<?>>singletonList(null) : d.getConditions();
            for (var c : conds) {
                var where = new java.util.LinkedHashMap<String, java.util.List<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>>>();
                var prob = new java.util.HashMap<String, Double>();
                for (var e : DIM_BIOMES.entrySet()) {
                    if (!dimOk(c, e.getKey())) continue;
                    var fit = e.getValue().stream().filter(b -> fits(d, c, b)).toList();
                    if (fit.isEmpty()) continue;
                    where.put(e.getKey(), fit);
                    for (var b : fit) {
                        String id = b.unwrapKey().map(k -> k.location().toString()).orElse("");
                        prob.put(id, 100 * share * d.getWeight() / WSUM.getOrDefault(d.getBucket() + "|" + type + "|" + id, (double) d.getWeight()) * frac);
                    }
                }
                if (where.isEmpty()) continue;
                var cond = fe.getKey().equals(std) ? condText(type, c, d) : Component.literal(formKo(sp, fe.getKey()) + " 폼 · ").append(condText(type, c, d));
                if (safeOut && where.containsKey("poke:wild")) cond.append(Component.literal(" · 야생은 초보 구역 밖"));
                String k = where.toString() + "|" + cond.getString();
                var row = rows.computeIfAbsent(k, x -> new Row(where, cond, new java.util.HashMap<>()));
                prob.forEach((b, v) -> row.prob().merge(b, v, Double::sum));
            }
            }
        }
        if (rows.isEmpty()) { out.add(label("장소").copy().append(Component.literal("없음"))); return out; }
        for (var r : rows.values()) {
            var loc = label("장소").copy();
            boolean first = true;
            for (var e : r.where().entrySet()) {
                if (!first) loc.append(Component.literal(" / "));
                first = false;
                loc.append(Component.literal(DIM_KO.get(e.getKey()) + ": ").withStyle(ChatFormatting.AQUA));
                for (int i = 0; i < e.getValue().size(); i++) {
                    if (i > 0) loc.append(Component.literal(", "));
                    var id = e.getValue().get(i).unwrapKey().get().location();
                    loc.append(Component.translatable("biome." + id.getNamespace() + "." + id.getPath()));
                }
            }
            out.add(loc);
            out.add(label("조건").copy().append(r.cond()));
            double lo = r.prob().values().stream().mapToDouble(Double::doubleValue).min().orElse(0), hi = r.prob().values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
            out.add(label("확률").copy().append(Component.literal("약 " + (pct(lo).equals(pct(hi)) ? pct(hi) : pct(lo) + "~" + pct(hi)) + "% (출현 1번당)")));
        }
        return out;
    }

    static Component regName(com.cobblemon.mod.common.api.conditional.RegistryLikeCondition<?> r, boolean block) {
        if (r instanceof com.cobblemon.mod.common.api.conditional.RegistryLikeIdentifierCondition<?> i)
            return block ? net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(i.getIdentifier()).getName() : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(i.getIdentifier()).getDescription();
        if (r instanceof com.cobblemon.mod.common.api.conditional.RegistryLikeTagCondition<?> t) return Component.literal("#" + t.getTag().location().getPath());
        return Component.literal(String.valueOf(r));
    }

    static String range(String what, Number lo, Number hi, Number min, Number max) {
        if (lo != null && min != null && lo.doubleValue() <= min.doubleValue()) lo = null;
        if (hi != null && max != null && hi.doubleValue() >= max.doubleValue()) hi = null;
        if (lo == null && hi == null) return null;
        String a = lo == null ? null : String.valueOf(lo.intValue()), b = hi == null ? null : String.valueOf(hi.intValue());
        return what + " " + (a != null && b != null ? a + "~" + b : a != null ? a + " 이상" : b + " 이하");
    }

    /** 자리 종류·시간·날씨·하늘·높이·밝기·구조물·주변 블록·물 깊이·낚시 조건을 한 줄로 */
    static net.minecraft.network.chat.MutableComponent condText(String type, com.cobblemon.mod.common.api.spawning.condition.SpawningCondition<?> c, com.cobblemon.mod.common.api.spawning.detail.SpawnDetail d) {
        var parts = new java.util.ArrayList<Component>();
        parts.add(Component.literal(TYPE_KO.getOrDefault(type, type)));
        if (c != null) {
            if (c.getTimeRange() != null) {
                String t = "특정 시간";
                for (var e : com.cobblemon.mod.common.api.spawning.TimeRange.Companion.getTimeRanges().entrySet()) if (e.getValue().equals(c.getTimeRange())) { t = TIME_KO.getOrDefault(e.getKey(), e.getKey()); break; }
                parts.add(Component.literal(t));
            }
            if (c.isRaining() != null) parts.add(Component.literal(c.isRaining() ? "비 올 때" : "비 안 올 때"));
            if (c.isThundering() != null) parts.add(Component.literal(c.isThundering() ? "천둥 칠 때" : "천둥 안 칠 때"));
            if (c.getCanSeeSky() != null) parts.add(Component.literal(c.getCanSeeSky() ? "하늘이 보이는 곳" : "하늘이 안 보이는 곳"));
            if (c.getMoonPhase() != null) parts.add(Component.literal("특정 달 모양"));
            if (Boolean.TRUE.equals(c.isSlimeChunk())) parts.add(Component.literal("슬라임 청크"));
            for (String r : new String[]{range("높이", c.getMinY(), c.getMaxY(), null, null), range("밝기", c.getMinLight(), c.getMaxLight(), 0, 15), c.getMinSkyLight() != null && c.getMinSkyLight() >= 8 && (c.getMaxSkyLight() == null || c.getMaxSkyLight() >= 15) ? "바깥" : range("하늘빛", c.getMinSkyLight(), c.getMaxSkyLight(), 0, 15)})
                if (r != null) parts.add(Component.literal(r));
            if (c.getStructures() != null && !c.getStructures().isEmpty())
                parts.add(Component.literal("구조물: " + String.join(", ", c.getStructures().stream().map(e -> e.map(id -> id.getPath(), tag -> tag.location().getPath())).map(n -> STRUCT_KO.getOrDefault(n.replaceAll("_(plains|desert|savanna|snowy|taiga|cold|warm|jungle|swamp|mountain|nether|ocean|standard)$", ""), n)).distinct().toList())));
            if (c instanceof com.cobblemon.mod.common.api.spawning.condition.AreaTypeSpawningCondition<?> a && a.getNeededNearbyBlocks() != null && !a.getNeededNearbyBlocks().isEmpty()) {
                var m = Component.literal("근처에 ");
                for (int i = 0; i < a.getNeededNearbyBlocks().size(); i++) { if (i > 0) m.append(Component.literal(" 또는 ")); m.append(regName(a.getNeededNearbyBlocks().get(i), true)); }
                parts.add(m);
            }
            if (c instanceof com.cobblemon.mod.common.api.spawning.condition.SubmergedTypeSpawningCondition<?> s) {
                String r = range("물 깊이", s.getMinDepth(), s.getMaxDepth(), null, null);
                if (r != null) parts.add(Component.literal(r));
                if (s.getFluid() != null) parts.add(Component.literal("액체: ").append(regName(s.getFluid(), false)));
            }
            if (c instanceof com.cobblemon.mod.common.api.spawning.condition.FishingSpawningCondition f) {
                if (f.getRod() != null) parts.add(Component.literal("낚싯대: ").append(regName(f.getRod(), false)));
                if (f.getBait() != null) parts.add(Component.literal("미끼: ").append(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(f.getBait()).getDescription()));
                String r = range("루어", f.getMinLureLevel(), f.getMaxLureLevel(), 0, null);
                if (r != null) parts.add(Component.literal(r));
                if (f.getNeededNearbyBlocks() != null && !f.getNeededNearbyBlocks().isEmpty()) {
                    var m = Component.literal("근처에 ");
                    for (int i = 0; i < f.getNeededNearbyBlocks().size(); i++) { if (i > 0) m.append(Component.literal(" 또는 ")); m.append(regName(f.getNeededNearbyBlocks().get(i), true)); }
                    parts.add(m);
                }
            }
        }
        var out = Component.literal("");
        for (int i = 0; i < parts.size(); i++) { if (i > 0) out.append(Component.literal(" · ")); out.append(parts.get(i)); }
        return out;
    }

    /** /checkspawn용: ENTITY_SPAWN 규칙(광장·차원, 전설·환상, 초보 구역)으로 안 나오는 출현을 빼고 남은 것끼리 원래 합계로 다시 나눔 */
    public static java.util.Map<com.cobblemon.mod.common.api.spawning.detail.SpawnDetail, Float> naturalOnly(java.util.Map<com.cobblemon.mod.common.api.spawning.detail.SpawnDetail, Float> all, ServerLevel level, net.minecraft.core.BlockPos pos) {
        var out = new java.util.LinkedHashMap<com.cobblemon.mod.common.api.spawning.detail.SpawnDetail, Float>();
        if (!spawnDim(level) || Plaza.noSpawn(level, pos)) return out;
        boolean near = level.dimension().location().toString().equals("poke:wild") && nearFirstSpawn(level.getServer(), pos);
        java.util.function.Predicate<com.cobblemon.mod.common.api.pokemon.PokemonProperties> ok = props -> {
            var form = props.create().getForm();
            var labels = form.getSpecies().getLabels();
            if (labels.contains("legendary") || labels.contains("mythical")) return false;
            return !near || labels.stream().noneMatch(STRONG::contains) && bst(form) <= SAFE_BST && evolveLevel(form) <= SAFE_LEVEL;
        };
        float before = 0, after = 0;
        for (var e : all.entrySet()) {
            before += e.getValue();
            var d = e.getKey();
            boolean keep = d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail pd ? ok.test(pd.getPokemon())
                    : !(d instanceof com.cobblemon.mod.common.api.spawning.detail.PokemonHerdSpawnDetail hd) || hd.getHerdablePokemon().stream().anyMatch(m -> ok.test(m.getPokemon()));
            if (keep) { out.put(d, e.getValue()); after += e.getValue(); }
        }
        if (after > 0) { float k = before / after; out.replaceAll((d, v) -> v * k); }
        return out;
    }

    static boolean isSpecies(com.cobblemon.mod.common.pokemon.Species species, com.cobblemon.mod.common.api.pokemon.PokemonProperties props) {
        return species.getName().equalsIgnoreCase(String.valueOf(props.getSpecies()).replaceFirst("^cobblemon:", ""));
    }

    /** (x, z)에서 y0 위 8칸 ~ 아래 24칸 중 발밑이 단단하고 두 칸이 비어 있는 높이, 없으면 Integer.MIN_VALUE. */
    static int groundNear(net.minecraft.server.level.ServerLevel level, int x, int y0, int z) {
        for (int y = y0 + 8; y > y0 - 24; y--) {
            var pos = new net.minecraft.core.BlockPos(x, y, z);
            if (level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir() && !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty()) return y;
        }
        return Integer.MIN_VALUE;
    }

    /** 메뉴 카드: 잡은 종, 마주친 종(잡은 것 포함), 전체 종. */
    static java.util.List<Integer> dex(net.minecraft.server.level.ServerPlayer p) { return dex(p.server, p.getUUID()); }
    static java.util.List<Integer> dex(net.minecraft.server.MinecraftServer server, UUID id) {
        int own = 0, seen = 0;
        for (var r : com.cobblemon.mod.common.Cobblemon.INSTANCE.getPlayerDataManager().getPokedexData(id).getSpeciesRecords().values()) {
            var k = r.getKnowledge();
            if (k == com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress.OWNED) own++;
            if (k != com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress.UNREGISTERED) seen++;
        }
        return java.util.List.of(own, seen, com.cobblemon.mod.common.api.pokemon.PokemonSpecies.INSTANCE.getImplemented().size());
    }

    /** 다이맥스 장소 제한(파워 스팟)을 푸는 배틀: 4.12.0부터 모든 배틀 (야생 포함). 배지 잠금은 GimmickLockMixin이 따로 봄. */
    public static boolean dynamaxAnywhere(net.minecraft.server.level.ServerPlayer p) {
        return inBattle(p);
    }

    static boolean inBattle(net.minecraft.server.level.ServerPlayer p) {
        return com.cobblemon.mod.common.battles.BattleRegistry.INSTANCE.getBattleByParticipatingPlayer(p) != null;
    }

    /** 체육관·사천왕 경기장 안 (poke.gym 1~9). */
    /** /관전 닉네임 (/spectate): 누구나 다른 사람의 배틀을 거리 상관없이 관전. 코블몬 기본(파티 포켓몬을 고른 채 배틀 중인 사람을 보고 R)은
     *  포켓몬이 없거나 닫힌 경기장 밖이면 못 써서 명령으로도 열어 줌. 조건 검사(자기 자신·배틀 중 아님·내가 배틀 중)는 코블몬이 함. */
    static void registerSpectate(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> d) {
        for (String name : new String[]{"관전", "spectate"}) d.register(net.minecraft.commands.Commands.literal(name)
                .then(net.minecraft.commands.Commands.argument("player", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).suggests(Nicknames::suggest).executes(c -> {
                    var me = c.getSource().getPlayerOrException();
                    var other = Nicknames.find(me.server, com.mojang.brigadier.arguments.StringArgumentType.getString(c, "player"));
                    if (other == null) { me.sendSystemMessage(Component.literal("접속 중인 사람의 닉네임을 적어 주세요.").withStyle(ChatFormatting.RED)); return 0; }
                    com.cobblemon.mod.common.net.serverhandling.battle.SpectateBattleHandler.INSTANCE.spectateBattle(other, me);   // (대상, 관전자) 순서
                    return 1;
                })));
    }

    /** 특수 기믹 도구는 그 도구를 주는 체육관을 깨야 낄 수 있음 (Z링 2, 메가링 4, 다이맥스 밴드 6, 테라스탈 오브 8 — 관장 보상과 같은 배지).
     *  액세서리 칸에 끼워 두면 1초 안에 가방으로 돌려줌. 손에 든 것은 배틀에서 gimmickLocked가 막음. Accessories 모드는 빌드 의존성이 아니라 리플렉션. */
    record Gear(net.minecraft.tags.TagKey<net.minecraft.world.item.Item> tag, int badges, String name) {}
    static final java.util.List<Gear> GEAR = java.util.List.of(
            gear("z_ring", 2, "Z링"), gear("mega_bracelet", 4, "메가링"), gear("dynamax_band", 6, "다이맥스 밴드"), gear("tera_orb", 8, "테라스탈 오브"));
    static Gear gear(String tag, int badges, String name) {
        return new Gear(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mega_showdown", tag)), badges, name);
    }
    private static java.lang.reflect.Method capOf, allEquipped, entryStack, entryRef, setStack;

    static void gimmickGear(MinecraftServer server) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("accessories")) return;
        try {
            if (capOf == null) {
                Class<?> cap = Class.forName("io.wispforest.accessories.api.AccessoriesCapability"), entry = Class.forName("io.wispforest.accessories.api.slot.SlotEntryReference");
                capOf = cap.getMethod("getOptionally", net.minecraft.world.entity.LivingEntity.class);
                allEquipped = cap.getMethod("getAllEquipped");
                entryStack = entry.getMethod("stack");
                entryRef = entry.getMethod("reference");
                setStack = Class.forName("io.wispforest.accessories.api.slot.SlotReference").getMethod("setStack", net.minecraft.world.item.ItemStack.class);
            }
            for (var p : server.getPlayerList().getPlayers()) {
                Object cap = ((java.util.Optional<?>) capOf.invoke(null, p)).orElse(null);
                if (cap == null) continue;
                int badges = Titles.op(p) == 1 ? 8 : Nicknames.badges(p);   // 4.25.0 운영자는 모든 도구를 낌
                for (Object e : (java.util.List<?>) allEquipped.invoke(cap)) {
                    var stack = (net.minecraft.world.item.ItemStack) entryStack.invoke(e);
                    Gear g = GEAR.stream().filter(x -> stack.is(x.tag())).findFirst().orElse(null);
                    if (g == null || badges >= g.badges()) continue;
                    var back = stack.copy();
                    if (!(boolean) setStack.invoke(entryRef.invoke(e), net.minecraft.world.item.ItemStack.EMPTY)) continue;
                    p.getInventory().placeItemBackInInventory(back);
                    p.displayClientMessage(Component.literal(g.name() + "은(는) 배지 " + g.badges() + "개(" + g.badges() + "번째 체육관)를 모아야 낄 수 있어요.").withStyle(ChatFormatting.RED), true);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            PokeServer.LOG.warn("기믹 도구 장착 검사 실패: {}", ex.toString());
        }
    }

    static boolean inGym(net.minecraft.server.level.ServerPlayer p) { return gymNo(p) > 0; }

    /** RCT 레벨 제한 (모드가 없거나 못 읽으면 0 = 제한 없음). RCT는 빌드 의존성이 아니라 리플렉션으로 읽음 (4.10.0부터 메뉴 표시도 이 값을 서버가 보냄). */
    static int levelCap(net.minecraft.server.level.ServerPlayer p) {
        try {
            Object mod = Class.forName("com.gitlab.srcmc.rctmod.api.RCTMod").getMethod("getInstance").invoke(null);
            Object tm = mod.getClass().getMethod("getTrainerManager").invoke(mod);
            Object data = tm.getClass().getMethod("getData", net.minecraft.world.entity.player.Player.class).invoke(tm, p);
            return (int) data.getClass().getMethod("getLevelCap").invoke(data);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return 0;
        }
    }

    /** 4.10.0 배지 순서대로의 관장 RCT 트레이너 id (tools/build_league.py GYMS 순서와 같아야 함). */
    static final String[] LEADERS = {"leader_brock_019e", "leader_lt_surge_01a0", "leader_blaine_01a3", "leader_koga_01a2",
            "leader_sabrina_01a4", "leader_giovanni_015e", "leader_erika_01a1", "leader_misty_019f"};
    /** 4.27.2 사천왕 RCT 트레이너 id (build_league.py ELITE 순서). */
    static final String[] ELITE = {"champion_steven_ps", "champion_cynthia_03a5", "champion_leon_ps", "trainer_red_0003"};

    /** 4.10.0 배지(poke.badgeN 태그)는 있는데 RCT에 그 관장을 이긴 기록이 없으면 채움 → 레벨 제한이 배지대로 오름.
     *  배지는 우리 모드가 주고 레벨 제한은 RCT 기록으로 정해져서, RCT 기록만 빠진 사람은 배지가 있어도 제한이 안 풀렸음. */
    static void syncRctBadges(ServerPlayer p) { syncRctBadges(p, 0); }

    /** upTo: 배지가 없어도 1~upTo번 관장은 이긴 걸로 기록 (4.18.0 운영자가 아무 체육관이나 들어갈 때). */
    static void syncRctBadges(ServerPlayer p, int upTo) {
        try {
            Object mod = Class.forName("com.gitlab.srcmc.rctmod.api.RCTMod").getMethod("getInstance").invoke(null);
            Object tm = mod.getClass().getMethod("getTrainerManager").invoke(mod);
            Object data = tm.getClass().getMethod("getData", net.minecraft.world.entity.player.Player.class).invoke(tm, p);
            var add = data.getClass().getMethod("addProgressDefeat", String.class);
            boolean changed = false;
            for (int i = 0; i < LEADERS.length; i++)
                if ((i < upTo || p.getTags().contains("poke.badge" + (i + 1))) && (boolean) add.invoke(data, LEADERS[i])) {
                    changed = true;
                    PokeServer.LOG.info("{}: 배지 {} 있는데 RCT 기록이 없어 채움 ({})", p.getGameProfile().getName(), i + 1, LEADERS[i]);
                }
            // 4.27.2 사천왕 클리어한 사람은 사천왕 4명도 이긴 기록 → 시리즈 완료라 레벨 제한 없음 (최대 레벨)
            if (p.getTags().contains("poke.e4clear")) for (String e : ELITE) if ((boolean) add.invoke(data, e)) changed = true;
            if (changed) data.getClass().getMethod("sync").invoke(data);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            PokeServer.LOG.warn("RCT 배지 기록 맞추기 실패: {}", ex.toString());
        }
    }

    /** 4.12.0 위 음수 경험치로 레벨 시작값보다 줄어든 경험치를 그 레벨 시작값으로 되돌림 (레벨은 그대로). */
    static void fixExperience(com.cobblemon.mod.common.pokemon.Pokemon mon) {
        int min = mon.getExperienceGroup().getExperience(mon.getLevel());
        if (mon.getLevel() > 1 && mon.getExperience() < min) mon.setExperienceAndUpdateLevel(min);
    }

    /** 지금 들어가 있는 경기장 번호 (1~8 체육관, 9 사천왕, 0 없음). */
    /** 서버의 모든 배틀 (Cobblemon은 목록 getter가 없음). */
    @SuppressWarnings("unchecked")
    public static java.util.Map<UUID, com.cobblemon.mod.common.api.battles.model.PokemonBattle> battles() {
        try {
            var f = com.cobblemon.mod.common.battles.BattleRegistry.class.getDeclaredField("battleMap");
            f.setAccessible(true);
            return (java.util.Map<UUID, com.cobblemon.mod.common.api.battles.model.PokemonBattle>) f.get(null);
        } catch (ReflectiveOperationException e) {
            PokeServer.LOG.warn("배틀 목록을 못 읽음", e);
            return java.util.Map.of();
        }
    }

    /** 1초마다: 끝났는데(ended) 목록에 남은 배틀을 닫음. Cobblemon은 end() 마지막에 목록에서 지우는데, 그 전에 오류가 나면
     *  배틀이 목록에 남아 아무와도 안 싸우는 사람이 "이미 배틀 중"으로 막힘. 정상 배틀은 end() 안에서 바로 지워지므로 5초 기다려 봄. */
    static final java.util.Map<UUID, Integer> ENDED = new java.util.HashMap<>();

    static void closeStuck() {
        var all = battles();
        ENDED.keySet().removeIf(id -> !all.containsKey(id));
        for (var b : java.util.List.copyOf(all.values())) {
            if (!b.getEnded() || ENDED.merge(b.getBattleId(), 1, Integer::sum) < 5) continue;
            ENDED.remove(b.getBattleId());
            PokeServer.LOG.warn("끝났는데 남은 배틀 정리: {} {}", b.getBattleId(), b.getPlayers().stream().map(p -> p.getGameProfile().getName()).toList());
            try { com.cobblemon.mod.common.battles.BattleRegistry.closeBattle(b); }
            catch (RuntimeException e) { all.remove(b.getBattleId()); PokeServer.LOG.warn("배틀 닫기 실패 → 목록에서만 지움", e); }
        }
    }

    static void tagBattling(MinecraftServer server) {
        for (var p : server.getPlayerList().getPlayers())
            if (inBattle(p)) p.addTag("poke.battling");
            else { p.removeTag("poke.battling"); if ((server.getTickCount() + p.getId()) % 20 == 0) clearStuckTera(p); }
    }

    /** 4.24.0 배틀 밖 파티에 남은 테라스탈 표식(Mega Showdown 'msd:tera_*'·'play_tera')을 지움. Mega Showdown은 배틀 끝에만 지워서 가끔 남는데,
     *  남으면 테라 셰이더로 그려져 그래픽 카드에 따라 분홍·검정 무늬로 보임 (보는 사람마다 다르게 보이던 찌르호크) */
    static void clearStuckTera(net.minecraft.server.level.ServerPlayer p) {
        for (var mon : com.cobblemon.mod.common.Cobblemon.INSTANCE.getStorage().getParty(p))
            for (String a : mon.getForcedAspects().stream().filter(a -> a.startsWith("msd:tera_") || a.equals("play_tera")).toList()) {
                com.cobblemon.mod.common.pokemon.properties.UnaspectPropertyType.INSTANCE.fromString(a).apply(mon);
                mon.getPersistentData().remove("is_tera");
                PokeServer.LOG.info("배틀 밖에 남은 테라 표식 지움: {} {} {}", p.getGameProfile().getName(), mon.getSpecies().getName(), a);
            }
    }

    /** 경험치·노력치를 안 주는 배틀: 사천왕 재도전·세대 트레이너 (끝난 배틀은 GC가 지움). */
    static final java.util.Set<com.cobblemon.mod.common.api.battles.model.PokemonBattle> REMATCH =
            java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    static int gymNo(net.minecraft.server.level.ServerPlayer p) {
        var sb = p.server.getScoreboard();
        var obj = sb.getObjective("poke.gym");
        var score = obj == null ? null : sb.getPlayerScoreInfo(p, obj);
        return score == null ? 0 : score.value();
    }

    /** 배틀 중 특수 기믹 잠금 (배틀 밖은 제한 없음): 메가 = 배지 4, 다이맥스·거다이맥스 = 배지 6, 테라스탈 = 배지 8, Z기술은 제한 없음.
     *  @param gimmick ShowdownMoveset.Gimmick 이름 */
    public static boolean gimmickLocked(net.minecraft.server.level.ServerPlayer p, String gimmick) {
        if (!inBattle(p) || Titles.op(p) == 1) return false;   // 4.25.0 운영자는 배지와 상관없이 모두
        int badges = Nicknames.badges(p);
        return switch (gimmick) {
            // 관장이 그 기믹을 처음 쓰기 바로 전 관장을 이기면 도구와 함께 풀림. Z기술은 제한 없음(Z링만 있으면 됨, 2번째 관장 보상)
            case "MEGA_EVOLUTION" -> badges < 4;
            case "DYNAMAX" -> badges < 6;
            case "TERASTALLIZATION" -> badges < 8;
            default -> false;
        };
    }

    static final int WILD_PER_PLAYER = 30, WILD_MIN = 30;
    /** 포켓몬이 나오는 차원별 주인 없는 포켓몬 수 (1초마다 다시 셈). 상한 = 그 차원에 있는 사람 × WILD_PER_PLAYER (최소 WILD_MIN). */
    static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Integer> WILD_COUNT = new java.util.HashMap<>();

    /** 포켓몬이 자연히 나오는 차원: 야생, 4.5.0 지옥·엔더 월드. */
    static int minLevel(net.minecraft.world.level.Level level) {
        String d = level.dimension().location().toString();
        return d.equals("poke:nether") ? 35 : d.equals("poke:end") ? 50 : 0;
    }

    static boolean spawnDim(net.minecraft.world.level.Level level) {
        String d = level.dimension().location().toString();
        return d.equals("poke:wild") || d.equals("poke:nether") || d.equals("poke:end");
    }

    static int wildCap(net.minecraft.world.level.Level level) {
        return Math.max(WILD_MIN, WILD_PER_PLAYER * level.players().size());
    }

    /** 1초마다: 야생에 있는 주인 없는 포켓몬 수와 상한을 다시 셈 (스폰 때마다 세면 느려서). */
    /** 배틀 중 포켓몬은 처음 나온 자리에 고정 (R로 배틀 화면을 닫고 걸어도 따라오지 않게). 자리는 배틀이 끝나거나 포켓몬이 들어가면 지움.
     *  3. 체육관·사천왕은 도전자 기준 사선: 내 포켓몬 = 앞 OWN_F·왼쪽 OWN_L, 상대 = 앞 FOE_F·오른쪽 FOE_R (원작처럼 양쪽이 다 보이게).
     *  방향은 배틀 첫 순간(gym/place 직후)의 도전자 방향으로 고정, 서로 마주 보게 돌림. */
    static final java.util.Map<UUID, net.minecraft.world.phys.Vec3> HOLD = new java.util.HashMap<>();
    static final java.util.Map<UUID, net.minecraft.world.phys.Vec3[]> GYM_SPOT = new java.util.HashMap<>();
    static final double OWN_F = 4, OWN_L = 2, FOE_F = 11, FOE_R = 1.5;

    /** 사선 자리: 몸 크기 s(폭·키 중 큰 값)만큼 더 멀리 (큰 포켓몬이 도전자 화면을 막지 않게). 내 포켓몬 앞 +s·옆 +s/2(최대 6), 상대 앞 +s/2·옆 +s/4. */
    static net.minecraft.world.phys.Vec3 battleSpot(net.minecraft.world.phys.Vec3[] g, boolean mine, double s) {
        double fx = g[1].x, fz = g[1].z;
        // 배틀 경기장(양 끝 40칸, 4.2.0)은 서로 자기 포켓몬만 놓으므로 더 멀리: 앞 6+1.2s(최대 16, 가운데에서 4칸 전)·옆 3+s/2(최대 8) (고래왕 8칸이 내 화면을 막지 않게)
        boolean pvp = g.length > 2;
        double fwd = pvp ? Math.min(16, 6 + 1.2 * s) : mine ? OWN_F + s : FOE_F + s / 2, side = pvp ? Math.min(8, 3 + s / 2) : mine ? Math.min(6, OWN_L + s / 2) : -(FOE_R + s / 4);   // 왼쪽 = (fz, -fx)
        return new net.minecraft.world.phys.Vec3(g[0].x + fx * fwd + fz * side, g[0].y, g[0].z + fz * fwd - fx * side);
    }

    static void holdBattlePokemon(MinecraftServer server) {
        java.util.Set<UUID> seen = new java.util.HashSet<>();
        for (var p : server.getPlayerList().getPlayers()) {
            var battle = com.cobblemon.mod.common.battles.BattleRegistry.INSTANCE.getBattleByParticipatingPlayer(p);
            if (battle == null) continue;
            seen.add(p.getUUID());
            net.minecraft.world.phys.Vec3[] gym = null;   // {도전자 처음 자리, 앞 방향(x,0,z)}
            if (inGym(p) && battle.isPvN() || Arena.isBattle(battle)) {   // 경기장: 양 끝에서 서로 자기 포켓몬을 앞·왼쪽 사선에 (체육관과 같은 배치)
                boolean pvp = Arena.isBattle(battle);
                gym = GYM_SPOT.computeIfAbsent(p.getUUID(), k -> {
                    var f = p.getForward();
                    double n = Math.hypot(f.x, f.z);
                    var pos = p.position();
                    var dir = new net.minecraft.world.phys.Vec3(f.x / n, 0, f.z / n);
                    return pvp ? new net.minecraft.world.phys.Vec3[]{pos, dir, dir} : new net.minecraft.world.phys.Vec3[]{pos, dir};   // 길이 3 = 배틀 경기장 표시
                });
            }
            for (var a : battle.getActors()) {
                var ids = a.getPlayerUUIDs().iterator();
                boolean mine = ids.hasNext() && ids.next().equals(p.getUUID());
                if (!mine && gym == null) continue;   // 상대(관장) 포켓몬은 체육관에서만 옮김
                if (!mine && a.getPlayerUUIDs().iterator().hasNext()) continue;
                for (var act : a.getActivePokemon()) {
                    var bp = act.getBattlePokemon();
                    if (bp == null) continue;
                    var en = bp.getEffectedPokemon().getEntity();   // RCT는 배틀용 복제본을 넘길 수 있어, 나와 있는 엔티티는 원본 쪽에
                    if (en == null) en = bp.getOriginalPokemon().getEntity();
                    if (en == null) continue;
                    seen.add(en.getUUID());
                    var spot = gym != null ? battleSpot(gym, mine, Math.max(en.getBbWidth(), en.getBbHeight())) : HOLD.get(en.getUUID());
                    if (spot == null) { var pos = en.position(); HOLD.put(en.getUUID(), pos); spot = pos; }
                    en.getNavigation().stop();
                    if (en.distanceToSqr(spot) > (gym != null ? 4 : 2.25)) en.teleportTo(spot.x, spot.y, spot.z);
                    if (gym != null) {   // 서로 마주 보게
                        var o = gym.length > 2 ? spot.add(gym[1].scale(10)) : battleSpot(gym, !mine, 0);   // 배틀 경기장: 맞은편 끝을 봄
                        float yaw = (float) (Math.toDegrees(Math.atan2(o.z - spot.z, o.x - spot.x)) - 90);
                        en.setYRot(yaw); en.setYHeadRot(yaw); en.setYBodyRot(yaw);
                        // 막 나오는 순간(내보내기 연출 중)의 순간이동은 클라이언트가 놓치기도 함 → 1초마다 위치를 다시 보냄
                        if (server.getTickCount() % 20 == 0 && en.level() instanceof net.minecraft.server.level.ServerLevel sl)
                            sl.getChunkSource().broadcast(en, new net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket(en));
                    }
                }
            }
        }
        HOLD.keySet().retainAll(seen);
        GYM_SPOT.keySet().retainAll(seen);
    }

    /** 5. 배틀 배속 (1·2·4배): 플레이어마다 고른 값. 배틀은 참가한 플레이어 중 가장 느린 값 (플레이어 배틀은 서로 맞춤). */
    static final java.util.Map<UUID, Integer> SPEED = new java.util.concurrent.ConcurrentHashMap<>();

    /** 기술 연출 키프레임이 도는 동안의 배속 (ActionSpeedMixin·DelaySpeedMixin). */
    public static final ThreadLocal<Integer> ACTION_SPEED = ThreadLocal.withInitial(() -> 1);

    /** 11. "도망·포기" 버튼: 확률·확인 창 없이 배틀을 바로 끝냄. 체육관·사천왕 배틀이면 진 것으로 (예전 기권과 같게: 로비로, 1분 재도전 대기). */
    static void quitBattle(ServerPlayer p) {
        var battle = com.cobblemon.mod.common.battles.BattleRegistry.INSTANCE.getBattleByParticipatingPlayer(p);
        if (battle == null) return;
        boolean gym = battle.isPvN() && Gym.score(p) > 0;
        battle.stop();
        if (gym) gymResult(p.server, p.getUUID(), "lose");
    }

    static void setSpeed(ServerPlayer p, int speed) {
        if (speed == 1 || speed == 2 || speed == 4) SPEED.put(p.getUUID(), speed);
    }

    public static int battleSpeed(com.cobblemon.mod.common.api.battles.model.PokemonBattle battle) {
        int s = Integer.MAX_VALUE;
        for (var a : battle.getActors()) for (var id : a.getPlayerUUIDs()) s = Math.min(s, SPEED.getOrDefault(id, 1));
        return s == Integer.MAX_VALUE ? 1 : s;
    }

    static void countWild(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            // 4.28.3 마을엔 포켓몬을 세워 두지 않음 → 배틀이 끝난 뒤 남은 트레이너 포켓몬(안 보이고 이름표만 뜸)을 지움. 플레이어가 꺼낸 포켓몬은 그대로
            if (level.dimension().location().toString().equals("poke:town"))
                level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(com.cobblemon.mod.common.entity.pokemon.PokemonEntity.class),
                        pe -> pe.getBattleId() == null && !(pe.getOwner() instanceof net.minecraft.world.entity.player.Player)).forEach(net.minecraft.world.entity.Entity::discard);
            if (!spawnDim(level)) continue;
            WILD_COUNT.put(level.dimension(), level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(com.cobblemon.mod.common.entity.pokemon.PokemonEntity.class),
                    pe -> pe.getOwnerUUID() == null).size());
        }
    }

    static boolean nearFirstSpawn(MinecraftServer server, net.minecraft.core.BlockPos pos) {
        var spawn = server.getCommandStorage().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("poke", "state")).getCompound("wildspawn");
        if (!spawn.contains("x")) return false;
        double dx = pos.getX() - spawn.getDouble("x"), dz = pos.getZ() - spawn.getDouble("z");
        return dx * dx + dz * dz <= SAFE_RADIUS * SAFE_RADIUS;
    }

    /** Z크리스탈은 야생에서: 야생 포켓몬을 배틀로 이기면 그 포켓몬 첫 번째 타입의 Z크리스탈을 Z_DROP 확률로 받음. */
    static final double Z_DROP = Double.parseDouble(System.getProperty("pokeserver.zdrop", "0.05"));   // 시험 때 -Dpokeserver.zdrop=1
    static final java.util.Map<String, String> Z_CRYSTAL = java.util.Map.ofEntries(
            java.util.Map.entry("normal", "normalium_z"), java.util.Map.entry("fire", "firium_z"), java.util.Map.entry("water", "waterium_z"),
            java.util.Map.entry("electric", "electrium_z"), java.util.Map.entry("grass", "grassium_z"), java.util.Map.entry("ice", "icium_z"),
            java.util.Map.entry("fighting", "fightinium_z"), java.util.Map.entry("poison", "poisonium_z"), java.util.Map.entry("ground", "groundium_z"),
            java.util.Map.entry("flying", "flyinium_z"), java.util.Map.entry("psychic", "psychium_z"), java.util.Map.entry("bug", "buginium_z"),
            java.util.Map.entry("rock", "rockium_z"), java.util.Map.entry("ghost", "ghostium_z"), java.util.Map.entry("dragon", "dragonium_z"),
            java.util.Map.entry("dark", "darkinium_z"), java.util.Map.entry("steel", "steelium_z"), java.util.Map.entry("fairy", "fairium_z"));

    private static void wildZCrystal(com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent e) {
        var players = new java.util.ArrayList<UUID>();
        for (var a : e.getWinners()) for (UUID id : a.getPlayerUUIDs()) players.add(id);
        if (players.isEmpty()) return;
        MinecraftServer server = null;
        for (var p : e.getBattle().getPlayers()) server = p.server;
        if (server == null) return;
        for (var a : e.getLosers()) for (var bp : a.getPokemonList()) {
            if (java.util.concurrent.ThreadLocalRandom.current().nextDouble() >= Z_DROP) continue;
            String id = Z_CRYSTAL.get(bp.getOriginalPokemon().getPrimaryType().getName().toLowerCase(java.util.Locale.ROOT));
            var item = id == null ? null : net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("mega_showdown", id)).orElse(null);
            var p = server.getPlayerList().getPlayer(players.get(0));
            if (item == null || p == null) continue;
            var stack = new net.minecraft.world.item.ItemStack(item);
            p.sendSystemMessage(Component.literal("야생 포켓몬이 ").withStyle(ChatFormatting.GOLD)
                    .append(stack.getHoverName()).append(Component.literal("을(를) 떨어뜨렸어요!").withStyle(ChatFormatting.GOLD)));
            if (!p.getInventory().add(stack)) p.drop(stack, false);
        }
    }

    /** 7. 칭호 기록: 야생 포켓몬·알파 쓰러뜨림, 낚시, 화석 복원, 레벨 100, 나무열매 수확, 메가진화·Z기술·테라스탈·다이맥스. */
    static void titleEvents() {
        CobblemonEvents.BATTLE_FAINTED.subscribe(Priority.NORMAL, e -> {
            var killed = e.getKilled();
            if (killed.getActor().getType() == com.cobblemon.mod.common.api.battles.model.actor.ActorType.WILD)
                for (var p : e.getBattle().getPlayers()) {
                    Titles.add(p, "wild", 1);
                    if (killed.getEffectedPokemon().isAlpha()) Titles.add(p, "alpha", 1);
                }
            return Unit.INSTANCE;
        });
        CobblemonEvents.BOBBER_SPAWN_POKEMON_POST.subscribe(Priority.NORMAL, e -> {
            if (e.getBobber().getPlayerOwner() instanceof net.minecraft.server.level.ServerPlayer p) Titles.add(p, "fish", 1);
            return Unit.INSTANCE;
        });
        CobblemonEvents.FOSSIL_REVIVED.subscribe(Priority.NORMAL, e -> {
            if (e.getPlayer() != null) Titles.add(e.getPlayer(), "fossil", 1);
            return Unit.INSTANCE;
        });
        CobblemonEvents.LEVEL_UP_EVENT.subscribe(Priority.NORMAL, e -> {
            if (e.getNewLevel() >= 100 && e.getPokemon().getOwnerPlayer() instanceof net.minecraft.server.level.ServerPlayer p) ServerData.get(p.server).stats(p.getUUID()).putLong("lv100", 1);
            return Unit.INSTANCE;
        });
        CobblemonEvents.BERRY_HARVEST.subscribe(Priority.NORMAL, e -> {
            Titles.add(e.getPlayer(), "harvest", 1);
            return Unit.INSTANCE;
        });
        CobblemonEvents.MEGA_EVOLUTION.subscribe(Priority.NORMAL, e -> { gimmick(e.getPokemon(), "mega"); return Unit.INSTANCE; });
        CobblemonEvents.ZPOWER_USED.subscribe(Priority.NORMAL, e -> { gimmick(e.getPokemon(), "zmove"); return Unit.INSTANCE; });
        CobblemonEvents.TERASTALLIZATION.subscribe(Priority.NORMAL, e -> { gimmick(e.getPokemon(), "tera"); return Unit.INSTANCE; });
        // 다이맥스는 Mega Showdown 이벤트 (컴파일 의존성이 없어 이름으로 찾아 등록)
        try {
            Class<?> cb = Class.forName("com.github.yajatkaul.mega_showdown.api.event.DynamaxStartCallback");
            Object listener = java.lang.reflect.Proxy.newProxyInstance(cb.getClassLoader(), new Class<?>[]{cb}, (proxy, m, args) -> {
                if (m.getName().equals("onDynamaxStart") && args != null && args.length > 1
                        && args[1] instanceof com.cobblemon.mod.common.battles.pokemon.BattlePokemon b) gimmick(b, "dmax");
                return m.getName().equals("hashCode") ? System.identityHashCode(proxy) : m.getName().equals("equals") ? proxy == args[0] : null;
            });
            Class.forName("dev.architectury.event.Event").getMethod("register", Object.class).invoke(cb.getField("EVENT").get(null), listener);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            PokeServer.LOG.warn("다이맥스 칭호 기록을 못 붙임: {}", ex.toString());
        }
    }

    /** 플레이어 쪽 포켓몬이 쓴 기믹만 셈. */
    private static void gimmick(com.cobblemon.mod.common.battles.pokemon.BattlePokemon b, String key) {
        if (b.getActor().getType() != com.cobblemon.mod.common.api.battles.model.actor.ActorType.PLAYER) return;
        for (var p : b.getActor().getBattle().getPlayers())
            for (UUID id : b.getActor().getPlayerUUIDs()) if (p.getUUID().equals(id)) Titles.add(p, key, 1);
    }

    /** 파티에서 가장 높은 레벨. */
    static int maxPartyLevel(net.minecraft.server.level.ServerPlayer p) {
        int max = 0;
        for (var mon : com.cobblemon.mod.common.Cobblemon.INSTANCE.getStorage().getParty(p)) if (mon != null) max = Math.max(max, mon.getLevel());
        return max;
    }

    private static void gymResult(MinecraftServer server, UUID id, String result) {
        var p = server.getPlayerList().getPlayer(id);
        if (p != null) Menu.run(p, "function poke:gym/" + result);
    }

    private static final Set<UUID> SKINNED = new HashSet<>();

    /** 태그가 붙은 NPC들의 스킨을 바꿈. value: 플레이어 이름, http(s) URL, reset. @return 바뀐 NPC 수 */
    static int setSkin(MinecraftServer server, String tag, String value) {
        var data = ServerData.get(server);
        if (value.equals("reset")) data.npcSkins.remove(tag); else data.npcSkins.put(tag, value);
        data.setDirty();
        int n = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (var e : level.getAllEntities()) {
                if (e instanceof NPCEntity npc && e.getTags().contains(tag)) { apply(npc, value); n++; }
            }
        }
        return n;
    }

    private static void apply(NPCEntity npc, String value) {
        SKINNED.add(npc.getUUID());
        if (value.equals("reset")) npc.unloadTexture();
        else if (value.startsWith("http://") || value.startsWith("https://")) npc.loadTexture(URI.create(value), NPCPlayerModelType.DEFAULT);
        else npc.loadTextureFromGameProfileName(value);
    }

    /** 마을을 다시 지어 새로 소환된 NPC에도 저장된 스킨을 다시 입힘 (주기적으로 호출). */
    static void reapply(MinecraftServer server) {
        var skins = ServerData.get(server).npcSkins;
        if (skins.isEmpty()) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (var e : level.getAllEntities()) {
                if (!(e instanceof NPCEntity npc) || SKINNED.contains(e.getUUID())) continue;
                for (String tag : e.getTags()) if (skins.containsKey(tag)) apply(npc, skins.get(tag));
            }
        }
    }
}
