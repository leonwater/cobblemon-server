package com.pokeserver;

import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** 야생 바이옴을 지형에 맞춤 (4.19.0, 4.21.0에서 마인크래프트 기후값 기준으로): 야생은 바이옴을 256칸 바둑판으로 깔아서 지형(바닐라 오버월드 지형 그대로)과 안 맞는 곳이 있음.
 *  청크가 처음 불러와질 때 한 번만, 4x4칸마다 바닐라가 그 자리에 고를 바이옴의 지형 종류(깊은 바다·바다·강·해안·산·땅)를 보고,
 *  칸 바이옴과 종류가 다르면 같은 계열(온도)에서 맞는 바이옴으로 바꿈 (/fillbiome과 같은 방식, 블록은 그대로). 블록을 안 보니 건축물·얼음·연못과 상관없음. */
public final class BiomeFix {
    private BiomeFix() {}

    /** 3 = 4.21.0 마인크래프트 기후값으로 판단. 1·2(4.19.0·4.20.0)로 고친 청크는 원래대로 되돌린 뒤 다시 맞춤. */
    static final int VERSION = 4;
    static final AttachmentType<Integer> DONE = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix"), Codec.INT);
    /** 바꾸기 전(원래) 바이옴 (되돌리기용): 바꾼 4x4칸마다 "칸번호:시작qy:바이옴*개수,바이옴*개수..." (아래에서 위로) */
    static final AttachmentType<List<String>> ORIG = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix_orig"), Codec.STRING.listOf());

    /** 동굴 바이옴: 땅 위에 있어도 그대로 (그 블록·포켓몬 그대로). 넓은 바다 위일 때만 바다로 */
    static final java.util.Set<String> CAVE = java.util.Set.of("deep_dark", "dripstone_caves", "lush_caves");

    /** 지형 종류. 야생 지형은 바닐라 오버월드 지형 생성 그대로라, 바닐라가 이 자리에 고를 바이옴의 종류가 곧 실제 지형 */
    enum Shape { DEEP, OCEAN, RIVER, COAST, PEAK, SLOPE, LAND }
    static Shape shape(String b) {
        return switch (b) {
            case "deep_ocean", "deep_cold_ocean", "deep_lukewarm_ocean", "deep_frozen_ocean" -> Shape.DEEP;
            case "ocean", "cold_ocean", "lukewarm_ocean", "warm_ocean", "frozen_ocean" -> Shape.OCEAN;
            case "river", "frozen_river" -> Shape.RIVER;
            case "beach", "snowy_beach", "stony_shore" -> Shape.COAST;
            case "jagged_peaks", "frozen_peaks", "stony_peaks" -> Shape.PEAK;
            case "snowy_slopes", "grove", "meadow", "cherry_grove" -> Shape.SLOPE;
            default -> Shape.LAND;
        };
    }
    /** 칸 바이옴의 계열(온도): 0 얼음, 1 추움, 2 보통, 3 더움·건조, 4 더움·습함 */
    static int family(String b) {
        return switch (b) {
            case "snowy_plains", "ice_spikes", "snowy_taiga", "snowy_slopes", "frozen_peaks", "jagged_peaks", "grove", "snowy_beach", "frozen_river", "frozen_ocean", "deep_frozen_ocean" -> 0;
            case "taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "stony_shore", "stony_peaks", "cold_ocean", "deep_cold_ocean" -> 1;
            case "desert", "badlands", "eroded_badlands", "wooded_badlands", "savanna", "savanna_plateau", "windswept_savanna", "warm_ocean" -> 3;
            case "jungle", "sparse_jungle", "bamboo_jungle", "mangrove_swamp", "lukewarm_ocean", "deep_lukewarm_ocean" -> 4;
            default -> 2;
        };
    }
    /** 계열별 [깊은 바다, 바다, 강, 해안, 평지(물·해안 칸이 땅일 때), 비탈, 봉우리]. 더운 바다·해변은 모래 지면이라 땅이면 사막 */
    static final String[][] BY_FAMILY = {
            {"deep_frozen_ocean", "frozen_ocean", "frozen_river", "snowy_beach", "snowy_plains", "snowy_slopes", "frozen_peaks"},
            {"deep_cold_ocean", "cold_ocean", "river", "beach", "plains", "windswept_hills", "stony_peaks"},
            {"deep_ocean", "ocean", "river", "beach", "plains", "meadow", "stony_peaks"},
            {"deep_lukewarm_ocean", "warm_ocean", "river", "beach", "desert", "savanna_plateau", "stony_peaks"},
            {"deep_lukewarm_ocean", "lukewarm_ocean", "river", "beach", "plains", "meadow", "stony_peaks"}};
    /** 해안 칸이 안쪽 땅일 때 (지면: 해변 모래, 돌 해안 돌) */
    static final Map<String, String> INLAND = Map.of("beach", "desert", "snowy_beach", "snowy_plains", "stony_shore", "windswept_hills");
    /** 평지 바이옴인데 산 → 같은 계열의 산 바이옴. 숲·타이가·정글·사막·늪 등은 산에도 나오는 바이옴이라 그대로 */
    static final Map<String, String> UP = Map.of("plains", "meadow", "sunflower_plains", "meadow", "snowy_plains", "snowy_slopes", "ice_spikes", "snowy_slopes",
            "snowy_taiga", "grove", "savanna", "savanna_plateau", "badlands", "wooded_badlands");
    /** 산 바이옴인데 산이 아님 → 같은 계열의 낮은 땅 바이옴 */
    static final Map<String, String> DOWN = Map.of("meadow", "plains", "snowy_slopes", "snowy_plains", "grove", "snowy_taiga", "frozen_peaks", "snowy_plains",
            "jagged_peaks", "snowy_plains", "stony_peaks", "windswept_hills", "savanna_plateau", "savanna", "windswept_savanna", "savanna", "wooded_badlands", "badlands");

    /** 바닐라의 높은 땅(고원·바람 부는 언덕): 산은 아니지만 낮은 땅도 아님 → 산 바이옴을 평지로 내리지 않음 */
    static final java.util.Set<String> HIGHLAND = java.util.Set.of("windswept_hills", "windswept_gravelly_hills", "windswept_forest", "windswept_savanna",
            "savanna_plateau", "wooded_badlands", "eroded_badlands", "badlands");

    /** 칸 바이옴(cur)과 바닐라가 고를 바이옴(v)의 지형 종류를 비교해, 다르면 같은 계열에서 맞는 바이옴. 같으면 null(그대로: 드문 바이옴도 맞는 지형에선 그대로) */
    static String decide(String cur, String v) {
        Shape c = shape(cur), k = shape(v);
        boolean water = c == Shape.DEEP || c == Shape.OCEAN || c == Shape.RIVER;
        String[] t = BY_FAMILY[family(cur)];
        return switch (k) {
            case DEEP -> c == Shape.DEEP ? null : t[0];
            case OCEAN -> c == Shape.OCEAN ? null : t[1];
            case RIVER -> c == Shape.RIVER ? null : t[2];
            case COAST -> water ? (v.equals("stony_shore") ? "stony_shore" : t[3]) : DOWN.get(cur);
            case PEAK, SLOPE -> water || c == Shape.COAST ? t[k == Shape.PEAK ? 6 : 5] : UP.get(cur);
            case LAND -> water ? t[4] : c == Shape.COAST ? INLAND.get(cur) : HIGHLAND.contains(v) ? null : DOWN.get(cur);
        };
    }

    /** 눈 안전장치(한 방향): 새 바이옴이 원래보다 추워서 눈이 쌓이거나 물이 얼게 되면 안 씀 (블록이 바뀌니).
     *  더 따뜻해지는 건 괜찮음: 얼음·눈은 블록 빛으로만 녹아 바이옴이 바뀌어도 그대로. */
    static boolean colder(Biome from, Biome to, BlockPos p) {
        for (int dy : new int[]{-4, 0, 4, 12}) {
            var q = p.above(dy);
            if (to.coldEnoughToSnow(q) && !from.coldEnoughToSnow(q)) return true;
        }
        return false;
    }

    /** 바꾼 4x4칸 기록 (운영자 보고용, 서버를 끄면 사라짐): x, z, 원래, 바뀐 바이옴. */
    record Change(int x, int z, String from, String to) {}
    static final List<Change> LOG = new ArrayList<>();
    static final int LOG_MAX = 200_000;
    static long calls, changedChunks, restored, nanos, maxNanos;
    /** 검사한 4x4칸 수: "L:바이옴"(땅)·"W:바이옴"(물)·"U:바이옴"(겉면만 바뀐 칸의 땅속 동굴) → 칸 수, 고치기 전(BEFORE)과 뒤(AFTER). 출현 가능 넓이 비교용 */
    static final Map<String, Integer> BEFORE = new HashMap<>(), AFTER = new HashMap<>();
    static final List<LevelChunk> RESEND = new ArrayList<>();

    /** 처음에 불러야 함: 표시(DONE) 종류가 청크를 디스크에서 읽기 전에 등록돼 있어야 저장된 표시가 사라지지 않음. */
    static void init() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_LOAD.register(BiomeFix::onLoad);
    }

    static void onLoad(ServerLevel level, LevelChunk chunk) {
        if (!level.dimension().location().toString().equals(Plaza.DIM)) return;
        Integer done = chunk.getAttached(DONE);
        if (ServerData.get(level.getServer()).biomeFixOff) {   // 꺼짐: 고쳤던 청크면 원래대로, 표시를 지움 (다시 켜면 그때 지형을 보고 새로 고침)
            if (done == null) return;
            if (restore(level, chunk)) { restored++; RESEND.add(chunk); }
            chunk.removeAttached(DONE);
            chunk.removeAttached(ORIG);
            chunk.setUnsaved(true);
            return;
        }
        if (done != null && done >= VERSION) return;
        long t0 = System.nanoTime();
        if (done != null) { restore(level, chunk); chunk.removeAttached(ORIG); }   // 예전 판(4.19.0)으로 고친 청크: 원래대로 되돌린 뒤 다시 (기록은 늘 원래 바이옴)
        var orig = fix(level, chunk);
        if (orig != null) { changedChunks++; RESEND.add(chunk); chunk.setAttached(ORIG, orig); }
        chunk.setAttached(DONE, VERSION);
        chunk.setUnsaved(true);
        long dt = System.nanoTime() - t0;
        calls++; nanos += dt; maxNanos = Math.max(maxNanos, dt);
    }

    /** /pokeserver biomefix on|off: 저장하고, 지금 불러와 있는 야생 청크(사람 주변)에 바로 적용. */
    static int setOff(net.minecraft.commands.CommandSourceStack src, boolean off) {
        var server = src.getServer();
        var data = ServerData.get(server);
        data.biomeFixOff = off;
        data.setDirty();
        var level = Plaza.wild(server);
        int n = 0;
        if (level != null) {
            int r = server.getPlayerList().getViewDistance() + 1;
            var seen = new java.util.HashSet<Long>();
            for (var p : level.players()) {
                var cp = p.chunkPosition();
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    var c = level.getChunkSource().getChunkNow(cp.x + dx, cp.z + dz);
                    if (c != null && seen.add(c.getPos().toLong())) { onLoad(level, c); n++; }
                }
            }
            for (long k : level.getForcedChunks()) {   // forceload로 늘 불러와 있는 청크 (광장 등)
                var c = level.getChunkSource().getChunkNow(net.minecraft.world.level.ChunkPos.getX(k), net.minecraft.world.level.ChunkPos.getZ(k));
                if (c != null && seen.add(k)) { onLoad(level, c); n++; }
            }
        }
        int checked = n;
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(off
                ? "바이옴 맞추기 끔: 고쳤던 곳은 불러올 때마다 원래 바이옴으로 돌아감 (지금 불러온 청크 " + checked + "개 바로 처리, 블록·상자는 그대로)"
                : "바이옴 맞추기 켬: 처음 불러오는 청크부터 다시 맞춤 (지금 불러온 청크 " + checked + "개 바로 처리)"), true);
        return 1;
    }

    /** 저장해 둔 원래 바이옴으로 되돌림. @return 되돌린 칸이 있으면 true */
    static boolean restore(ServerLevel level, LevelChunk chunk) {
        var orig = chunk.getAttached(ORIG);
        if (orig == null || orig.isEmpty()) return false;
        var reg = level.registryAccess().registryOrThrow(Registries.BIOME);
        @SuppressWarnings("unchecked") List<Holder<Biome>>[] col = new List[16];
        int[] fromQy = new int[16];
        for (String e : orig) {
            String[] a = e.split(":", 3);
            int k = Integer.parseInt(a[0]);
            fromQy[k] = Integer.parseInt(a[1]);
            col[k] = new ArrayList<>();
            for (String run : a[2].split(",")) {
                int star = run.lastIndexOf('*');
                var h = reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.parse(run.substring(0, star))));
                if (h.isEmpty()) { PokeServer.LOG.warn("바이옴 되돌리기: 모르는 바이옴 {} ({})", run, chunk.getPos()); return false; }
                for (int i = Integer.parseInt(run.substring(star + 1)); i > 0; i--) col[k].add(h.get());
            }
        }
        int qx0 = chunk.getPos().getMinBlockX() >> 2, qz0 = chunk.getPos().getMinBlockZ() >> 2;
        chunk.fillBiomesFromNoise((qx, qy, qz, sampler) -> {
            int k = (qx - qx0) * 4 + (qz - qz0), i = qy - fromQy[k];
            return col[k] != null && i >= 0 && i < col[k].size() ? col[k].get(i) : chunk.getNoiseBiome(qx, qy, qz);
        }, level.getChunkSource().randomState().sampler());
        return true;
    }

    /** 틱 끝에: 바뀐 청크를 보고 있는 사람에게 바이옴을 다시 보냄 (/fillbiome과 같음). */
    static void tick(net.minecraft.server.MinecraftServer server) {
        if (RESEND.isEmpty()) return;
        var level = Plaza.wild(server);
        if (level != null) {
            List<ChunkAccess> live = new ArrayList<>();
            for (var c : RESEND) if (level.getChunkSource().getChunkNow(c.getPos().x, c.getPos().z) == c) live.add(c);
            if (!live.isEmpty()) level.getChunkSource().chunkMap.resendBiomesForChunks(live);
        }
        RESEND.clear();
    }

    /** 실제 물 확인용(보고서 일치율): 덮인 눈·얼음은 건너뜀 */
    static boolean skip(BlockState s) {
        return s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE) || s.is(Blocks.FROSTED_ICE) || s.is(Blocks.SNOW);
    }

    /** 바닐라 판단과 실제 지형(가운데 기둥 물 깊이)의 일치 수: "바닐라종류/실제" → 칸 수 */
    static final Map<String, Integer> AGREE = new HashMap<>();
    /** 홀로 다른 4x4칸(같은 청크 안 이웃 모두와 다름) 수: 고치기 전, 뒤 */
    static long isoBefore, isoAfter;

    /** @return 바꾼 칸의 원래 바이옴 기록 (ORIG 형식), 바꾼 칸이 없으면 null */
    static List<String> fix(ServerLevel level, LevelChunk chunk) {
        int sea = level.getSeaLevel(), min = chunk.getMinBuildHeight();
        var reg = level.registryAccess().registryOrThrow(Registries.BIOME);
        var params = level.registryAccess().registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists.OVERWORLD).value().parameters();
        var climate = level.getChunkSource().randomState().sampler();
        int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
        @SuppressWarnings("unchecked") Holder<Biome>[] target = new Holder[16], curH = new Holder[16];
        int[] fromQy = new int[16], floor = new int[16], water = new int[16];
        String[] v = new String[16], before = new String[16], after = new String[16];
        var m = new BlockPos.MutableBlockPos();
        int lakeCols = 0;
        for (int k = 0; k < 16; k++) {
            int x = bx + (k / 4) * 4 + 2, z = bz + (k % 4) * 4 + 2;
            v[k] = vanilla(params, climate, x, z, sea);
            curH[k] = chunk.getNoiseBiome(x >> 2, sea >> 2, z >> 2);
            before[k] = curH[k].unwrapKey().map(r -> r.location().getPath()).orElse("");
            floor[k] = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z);
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);   // 실제 물 깊이 (덮인 얼음·눈 아래)
            while (y > min && skip(chunk.getBlockState(m.set(x, y, z)))) y--;
            while (y > min && water[k] < 40 && chunk.getBlockState(m.set(x, y, z)).getFluidState().is(FluidTags.WATER)) { water[k]++; y--; }
            if (water[k] >= LAKE_DEPTH) lakeCols++;
            Shape vs = shape(v[k]);
            String vk = vs == Shape.PEAK || vs == Shape.SLOPE ? "산" : vs == Shape.DEEP ? "깊은바다" : vs == Shape.OCEAN ? "바다" : vs == Shape.RIVER ? "강" : vs == Shape.COAST ? "해안" : "땅";
            AGREE.merge(vk + "/" + (water[k] == 0 ? "땅" : water[k] < 8 ? "얕은물" : water[k] < 26 ? "물" : "깊은물"), 1, Integer::sum);
        }
        for (int k = 0; k < 16; k++) {
            if (before[k].isEmpty()) { after[k] = before[k]; continue; }
            String vv = v[k];
            // 호수(청크 대부분이 물이거나 깊이 8칸 이상): 바닐라는 땅 바이옴으로 부르지만 강으로. 작은 연못은 그대로 둘레 바이옴 (혼자 깊은 웅덩이는 아래 다듬기에서 둘레를 따름)
            if (lake(lakeCols, water[k]) && !isWater(shape(vv))) vv = "river";
            String toName;
            if (CAVE.contains(before[k])) {   // 동굴 바이옴은 마른 땅 위로 드러나면 그대로, 물 위면 바닐라 물 모양대로 (바다·강·해변)
                Shape s = water[k] == 0 ? Shape.LAND : shape(vv);
                int slot = s == Shape.DEEP ? 0 : s == Shape.OCEAN ? 1 : s == Shape.RIVER ? 2 : s == Shape.COAST ? 3 : -1;
                toName = slot < 0 ? null : BY_FAMILY[family(before[k])][slot];
            } else toName = decide(before[k], vv);
            target[k] = toName == null ? null : pick(reg, curH[k], before[k], toName, m.set(bx + (k / 4) * 4 + 2, Math.max(floor[k], sea) + 1, bz + (k % 4) * 4 + 2));
            after[k] = target[k] == null ? before[k] : target[k].unwrapKey().get().location().getPath();
        }
        // 이웃(같은 청크 안 상하좌우)이 모두 같은데 혼자 다른 칸은 이웃을 따름: 1~2블록마다 바뀌는 곳 줄이기
        String[] smooth = after.clone();
        for (int k = 0; k < 16; k++) {
            String same = null; boolean uniform = true;
            for (int n : neighbors(k)) { if (same == null) same = after[n]; else if (!same.equals(after[n])) uniform = false; }
            if (!uniform || same.equals(after[k]) || CAVE.contains(before[k]) && water[k] == 0) continue;
            if (same.equals(before[k])) { target[k] = null; smooth[k] = same; continue; }
            var h = reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(same)));
            if (h.isPresent() && (frozenLand(before[k], same) || !colder(curH[k].value(), h.get().value(), m.set(bx + (k / 4) * 4 + 2, Math.max(floor[k], sea) + 1, bz + (k % 4) * 4 + 2)))) { target[k] = h.get(); smooth[k] = same; }
        }
        after = smooth;
        boolean any = false;
        for (int k = 0; k < 16; k++) {
            String cat = isWater(shape(v[k])) || lake(lakeCols, water[k]) ? "W:" : "L:";
            BEFORE.merge(cat + before[k], 1, Integer::sum);
            AFTER.merge(cat + after[k], 1, Integer::sum);
            if (target[k] == null) continue;
            if (CAVE.contains(before[k])) AFTER.merge("U:" + before[k], 1, Integer::sum);   // 동굴 바이옴은 땅속(겉면 16칸 아래)에 그대로 남음
            fromQy[k] = (Math.min(floor[k], sea) - 16) >> 2;   // 해수면에 맞춰 잘라 높은 건축물과 상관없게. 땅속 깊은 곳(동굴 바이옴)은 그대로
            any = true;
            if (LOG.size() < LOG_MAX) LOG.add(new Change(bx + (k / 4) * 4 + 2, bz + (k % 4) * 4 + 2, before[k], after[k]));
        }
        isoBefore += isolated(before);
        isoAfter += isolated(after);
        if (!any) return null;
        int qx0 = bx >> 2, qz0 = bz >> 2, qyMax = (chunk.getMaxBuildHeight() >> 2) - 1;
        List<String> orig = new ArrayList<>();
        for (int k = 0; k < 16; k++) {
            if (target[k] == null) continue;
            fromQy[k] = Math.max(fromQy[k], min >> 2);
            var sb = new StringBuilder().append(k).append(':').append(fromQy[k]).append(':');
            String last = null; int cnt = 0;
            for (int qy = fromQy[k]; qy <= qyMax; qy++) {
                String b = chunk.getNoiseBiome(qx0 + k / 4, qy, qz0 + k % 4).unwrapKey().map(x -> x.location().toString()).orElse("minecraft:plains");
                if (b.equals(last)) { cnt++; continue; }
                if (last != null) sb.append(last).append('*').append(cnt).append(',');
                last = b; cnt = 1;
            }
            orig.add(sb.append(last).append('*').append(cnt).toString());
        }
        chunk.fillBiomesFromNoise((qx, qy, qz, sampler) -> {
            int k = (qx - qx0) * 4 + (qz - qz0);
            return target[k] != null && qy >= fromQy[k] ? target[k] : chunk.getNoiseBiome(qx, qy, qz);
        }, level.getChunkSource().randomState().sampler());
        return orig;
    }

    /** 얼어붙은 계열끼리 땅으로 (얼어붙은 바다 → 눈 덮인 평원 등): 눈 안전장치 예외. 빙산이 있는 땅이 평원으로 뜨지 않게. 눈이 안 오던 자리엔 눈이 쌓이기 시작함 */
    static boolean frozenLand(String cur, String to) { return family(cur) == 0 && family(to) == 0 && !isWater(shape(to)); }

    static final int LAKE_DEPTH = 3, LAKE_COLS = 12;
    static boolean lake(int lakeCols, int water) { return water >= 8 || lakeCols >= LAKE_COLS && water >= LAKE_DEPTH; }
    static boolean isWater(Shape s) { return s == Shape.DEEP || s == Shape.OCEAN || s == Shape.RIVER; }

    /** 바닐라 오버월드가 이 자리(지표)에 고를 바이옴: 기후값(온도·습도·대륙성·침식·기복), 깊이는 지표(0). 블록을 안 보니 건축물·얼음·연못과 상관없음 */
    static String vanilla(net.minecraft.world.level.biome.Climate.ParameterList<Holder<Biome>> params, net.minecraft.world.level.biome.Climate.Sampler climate, int x, int z, int sea) {
        var p = climate.sample(x >> 2, sea >> 2, z >> 2);
        return params.findValue(new net.minecraft.world.level.biome.Climate.TargetPoint(p.temperature(), p.humidity(), p.continentalness(), p.erosion(), 0L, p.weirdness()))
                .unwrapKey().map(r -> r.location().getPath()).orElse("plains");
    }

    /** 바꿀 바이옴 (눈 안전장치 통과). 더 추워지면 같은 자리의 보통 계열로 (예: 눈 안 오는 깊고 얼어붙은 바다가 땅이면 평원). 안 되면 null */
    static Holder<Biome> pick(net.minecraft.core.Registry<Biome> reg, Holder<Biome> curH, String cur, String toName, BlockPos pos) {
        var h = reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(toName)));
        if (h.isPresent() && !frozenLand(cur, toName) && colder(curH.value(), h.get().value(), pos)) {
            if (family(cur) == 0 && family(toName) == 0 && shape(toName) != Shape.RIVER) return null;   // 얼어붙은 바다는 그대로 (바다가 얼기 시작하지 않게)
            int slot = java.util.Arrays.asList(BY_FAMILY[family(cur)]).indexOf(toName);
            h = slot < 0 ? java.util.Optional.empty() : reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(BY_FAMILY[2][slot])));
        }
        return h.isPresent() && !colder(curH.value(), h.get().value(), pos) ? h.get() : null;
    }

    static int[] neighbors(int k) {
        int i = k / 4, j = k % 4; var n = new java.util.ArrayList<Integer>();
        if (i > 0) n.add(k - 4); if (i < 3) n.add(k + 4); if (j > 0) n.add(k - 1); if (j < 3) n.add(k + 1);
        return n.stream().mapToInt(Integer::intValue).toArray();
    }

    /** 같은 청크 안 상하좌우 이웃 모두와 다른 칸 수 */
    static int isolated(String[] b) {
        int n = 0;
        for (int k = 0; k < 16; k++) {
            boolean alone = true;
            for (int x : neighbors(k)) if (b[x].equals(b[k])) alone = false;
            if (alone) n++;
        }
        return n;
    }

    /** /pokeserver biomefix: 지금까지 바꾼 곳을 덩어리(붙어 있는 청크)로 묶어 큰 순서로. 전체 목록은 서버 폴더 biomefix_report.txt. */
    static int report(net.minecraft.commands.CommandSourceStack src) {
        Map<Long, List<Change>> byChunk = new HashMap<>();
        for (var c : LOG) byChunk.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(c.x() >> 4, c.z() >> 4), k -> new ArrayList<>()).add(c);
        List<List<Change>> groups = new ArrayList<>();
        var seen = new java.util.HashSet<Long>();
        for (long start : byChunk.keySet()) {
            if (!seen.add(start)) continue;
            List<Change> g = new ArrayList<>();
            var todo = new java.util.ArrayDeque<Long>(List.of(start));
            while (!todo.isEmpty()) {
                long k = todo.poll();
                g.addAll(byChunk.get(k));
                int cx = net.minecraft.world.level.ChunkPos.getX(k), cz = net.minecraft.world.level.ChunkPos.getZ(k);
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    long n = net.minecraft.world.level.ChunkPos.asLong(cx + dx, cz + dz);
                    if (byChunk.containsKey(n) && seen.add(n)) todo.add(n);
                }
            }
            groups.add(g);
        }
        groups.sort((a, b) -> b.size() - a.size());
        List<String> lines = new ArrayList<>();
        for (var g : groups) {
            var kinds = new HashMap<String, Integer>();
            var sample = new HashMap<String, Change>();   // 종류마다 실제로 바뀐 칸 하나 (가 볼 좌표)
            int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z0 = Integer.MAX_VALUE, z1 = Integer.MIN_VALUE;
            for (var c : g) {
                kinds.merge(c.from() + "→" + c.to(), 1, Integer::sum);
                sample.putIfAbsent(c.from() + "→" + c.to(), c);
                x0 = Math.min(x0, c.x()); x1 = Math.max(x1, c.x()); z0 = Math.min(z0, c.z()); z1 = Math.max(z1, c.z());
            }
            String top = kinds.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3)
                    .map(e -> e.getKey() + " " + e.getValue() + "칸(예 " + sample.get(e.getKey()).x() + " " + sample.get(e.getKey()).z() + ")").collect(java.util.stream.Collectors.joining(", "));
            lines.add(String.format("x %d~%d, z %d~%d  (%d칸, 약 %d블록²)  %s", x0, x1, z0, z1, g.size(), g.size() * 16, top));
        }
        // 바이옴별 넓이 (같은 곳을 고치기 전·후): 땅+물 합. 바뀐 게 큰 순서로
        var names = new java.util.TreeSet<String>();
        for (var k : BEFORE.keySet()) names.add(k.substring(2));
        for (var k : AFTER.keySet()) names.add(k.substring(2));
        java.util.function.BiFunction<Map<String, Integer>, String, Integer> area = (t, b) -> t.getOrDefault("L:" + b, 0) + t.getOrDefault("W:" + b, 0) + t.getOrDefault("O:" + b, 0);
        lines.add("");
        lines.add("바이옴 넓이 (4x4칸, 고치기 전→후): " + names.stream().sorted((a, b) -> Math.abs(area.apply(AFTER, b) - area.apply(BEFORE, b)) - Math.abs(area.apply(AFTER, a) - area.apply(BEFORE, a)))
                .map(b -> b + " " + area.apply(BEFORE, b) + "→" + area.apply(AFTER, b)).collect(java.util.stream.Collectors.joining(", ")));
        lines.add("바닐라 판단/실제 물 깊이 (4x4칸): " + AGREE.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(e -> e.getKey() + " " + e.getValue()).collect(java.util.stream.Collectors.joining(", ")));
        lines.add("홀로 다른 4x4칸 (청크 안): 고치기 전 " + isoBefore + " → 뒤 " + isoAfter);
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) lines.addAll(CobblemonHooks.biomeFixSpecies(src.getServer(), BEFORE, AFTER));
        try { java.nio.file.Files.write(src.getServer().getServerDirectory().resolve("biomefix_report.txt"), lines); } catch (java.io.IOException e) { PokeServer.LOG.warn("biomefix 보고서 저장 실패", e); }
        String stat = String.format("바이옴 맞추기 %s: 청크 %d개 검사, %d개 고침, %d개 되돌림, 4x4칸 %d곳, 덩어리 %d개. 청크당 평균 %.1fµs·최대 %.1fµs",
                ServerData.get(src.getServer()).biomeFixOff ? "꺼짐" : "켜짐", calls, changedChunks, restored, LOG.size(), groups.size(), calls == 0 ? 0 : nanos / 1000.0 / calls, maxNanos / 1000.0);
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(stat), false);
        for (int i = groups.size(); i < lines.size(); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        for (int i = 0; i < Math.min(15, groups.size()); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        return groups.size();
    }
    /** /pokeserver biomefix sim <반경>: 청크를 짓지 않고 기후값만으로 넓은 범위(64블록 간격)를 계산해 바이옴 넓이·나올 수 있는 종 비교 (호수·다듬기 제외). biomefix_sim.txt */
    static int sim(net.minecraft.commands.CommandSourceStack src, int radius) {
        var level = Plaza.wild(src.getServer());
        if (level == null) return 0;
        int sea = level.getSeaLevel();
        var reg = level.registryAccess().registryOrThrow(Registries.BIOME);
        var params = level.registryAccess().registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getHolderOrThrow(net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists.OVERWORLD).value().parameters();
        var climate = level.getChunkSource().randomState().sampler();
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        Map<String, Integer> b = new HashMap<>(), a = new HashMap<>();
        var m = new BlockPos.MutableBlockPos();
        long t0 = System.nanoTime();
        for (int x = -radius; x <= radius; x += 64) for (int z = -radius; z <= radius; z += 64) {
            var curH = source.getNoiseBiome(x >> 2, sea >> 2, z >> 2, climate);
            String cur = curH.unwrapKey().map(r -> r.location().getPath()).orElse("");
            String v = vanilla(params, climate, x, z, sea), cat = isWater(shape(v)) ? "W:" : "L:";
            String toName = decide(cur, v);
            var to = toName == null ? null : pick(reg, curH, cur, toName, m.set(x, sea + 1, z));
            b.merge(cat + cur, 1, Integer::sum);
            a.merge(cat + (to == null ? cur : to.unwrapKey().get().location().getPath()), 1, Integer::sum);
        }
        List<String> lines = new ArrayList<>();
        lines.add(areaLine(b, a));
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) lines.addAll(CobblemonHooks.biomeFixSpecies(src.getServer(), b, a));
        try { java.nio.file.Files.write(src.getServer().getServerDirectory().resolve("biomefix_sim.txt"), lines); } catch (java.io.IOException e) { PokeServer.LOG.warn("biomefix sim 저장 실패", e); }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal("계산 " + ms + "ms, 반경 " + radius + ": " + String.join(" / ", lines.subList(1, lines.size()))), false);
        return 1;
    }

    static String areaLine(Map<String, Integer> before, Map<String, Integer> after) {
        var names = new java.util.TreeSet<String>();
        for (var k : before.keySet()) names.add(k.substring(2));
        for (var k : after.keySet()) names.add(k.substring(2));
        java.util.function.BiFunction<Map<String, Integer>, String, Integer> area = (t, n) -> t.getOrDefault("L:" + n, 0) + t.getOrDefault("W:" + n, 0) + t.getOrDefault("O:" + n, 0);
        return "바이옴 넓이 (고치기 전→후): " + names.stream().sorted((x, y) -> Math.abs(area.apply(after, y) - area.apply(before, y)) - Math.abs(area.apply(after, x) - area.apply(before, x)))
                .map(n -> n + " " + area.apply(before, n) + "→" + area.apply(after, n)).collect(java.util.stream.Collectors.joining(", "));
    }

}
