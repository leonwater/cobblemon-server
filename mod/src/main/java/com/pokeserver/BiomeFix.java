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

/** 4.19.0 야생 바이옴을 지형에 맞춤: 야생은 바이옴을 256칸 바둑판으로 깔아서 땅인데 바다 바이옴·넓은 바다인데 땅 바이옴인 곳이 있음.
 *  청크가 처음 불러와질 때(새로 생길 때·예전 청크를 처음 불러올 때) 한 번만, 4x4칸마다 보고 그 부분만 온도가 비슷한 바이옴으로 바꿈 (/fillbiome과 같은 방식, 블록은 그대로).
 *  땅 = 물 없이 해수면 위, 바다 = 해수면에서 물 깊이 8칸 이상 (작은 연못·강은 그대로). 고친 청크는 표시(DONE)를 저장해 다시 안 봄 → 나중에 판 연못 등으로 바뀌지 않음. */
public final class BiomeFix {
    private BiomeFix() {}

    /** 2 = 4.20.0 땅·땅, 바다·바다(높이·깊이)까지 맞춤. 1(4.19.0)로 고친 청크는 원래대로 되돌린 뒤 다시 맞춤. */
    static final int VERSION = 2, DEEP = 8, SHALLOW_MAX = 18, DEEP_MIN = 26, WATER_CAP = 40, LOW = 100, HIGH = 120, SHORE = 10;
    static final AttachmentType<Integer> DONE = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix"), Codec.INT);
    /** 바꾸기 전(원래) 바이옴 (되돌리기용): 바꾼 4x4칸마다 "칸번호:시작qy:바이옴*개수,바이옴*개수..." (아래에서 위로) */
    static final AttachmentType<List<String>> ORIG = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix_orig"), Codec.STRING.listOf());

    /** 바다·강 바이옴 (땅이면 지면 블록으로 고름) */
    static final java.util.Set<String> WATERY = java.util.Set.of("ocean", "deep_ocean", "cold_ocean", "deep_cold_ocean", "lukewarm_ocean", "deep_lukewarm_ocean",
            "warm_ocean", "frozen_ocean", "deep_frozen_ocean", "river", "frozen_river");
    /** 동굴 바이옴: 지표면에선 지면 블록으로 고름 (땅속은 그대로) */
    static final java.util.Set<String> CAVE = java.util.Set.of("deep_dark", "dripstone_caves", "lush_caves");
    /** 해변류: 바다에서 SHORE칸 넘게 높으면 지면 블록으로 고름 */
    static final java.util.Set<String> SHORES = java.util.Set.of("beach", "snowy_beach", "stony_shore");
    /** 낮은 땅 바이옴인데 산(HIGH 이상) → 같은 계열의 산 바이옴. 숲·타이가·정글·사막·늪은 언덕에도 나오는 바이옴이라 그대로. */
    static final Map<String, String[]> UP = Map.of(
            "plains", new String[]{"meadow"}, "sunflower_plains", new String[]{"meadow"},
            "snowy_plains", new String[]{"snowy_slopes"}, "ice_spikes", new String[]{"snowy_slopes"}, "snowy_taiga", new String[]{"grove"},
            "savanna", new String[]{"savanna_plateau"}, "badlands", new String[]{"wooded_badlands"});
    /** 산 바이옴인데 낮은 땅(LOW 미만) → 같은 계열의 낮은 땅 바이옴 */
    static final Map<String, String[]> DOWN = Map.of(
            "meadow", new String[]{"plains"}, "snowy_slopes", new String[]{"snowy_plains"}, "grove", new String[]{"snowy_taiga"},
            "frozen_peaks", new String[]{"snowy_plains"}, "jagged_peaks", new String[]{"snowy_plains"}, "stony_peaks", new String[]{"windswept_hills"},
            "savanna_plateau", new String[]{"savanna"}, "windswept_savanna", new String[]{"savanna"}, "wooded_badlands", new String[]{"badlands"});
    /** 바다 깊이 맞춤 */
    static final Map<String, String> TO_DEEP = Map.of("ocean", "deep_ocean", "cold_ocean", "deep_cold_ocean", "lukewarm_ocean", "deep_lukewarm_ocean", "frozen_ocean", "deep_frozen_ocean");
    static final Map<String, String> TO_SHALLOW = Map.of("deep_ocean", "ocean", "deep_cold_ocean", "cold_ocean", "deep_lukewarm_ocean", "lukewarm_ocean", "deep_frozen_ocean", "frozen_ocean");
    /** 넓은 바다인데 땅·동굴·강 바이옴 → 바다 [얕은, 깊은]. 목록에 없으면 보통 바다. */
    static final String[] FROZEN = {"frozen_ocean", "deep_frozen_ocean"}, COLD = {"cold_ocean", "deep_cold_ocean"},
            WARM = {"warm_ocean", "warm_ocean"}, LUKEWARM = {"lukewarm_ocean", "deep_lukewarm_ocean"}, NORMAL = {"ocean", "deep_ocean"};
    static final Map<String, String[]> TO_SEA = new HashMap<>();
    static {
        for (String b : new String[]{"snowy_plains", "ice_spikes", "snowy_taiga", "snowy_slopes", "frozen_peaks", "jagged_peaks", "grove", "snowy_beach", "frozen_river"}) TO_SEA.put(b, FROZEN);
        for (String b : new String[]{"taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "stony_shore", "stony_peaks"}) TO_SEA.put(b, COLD);
        for (String b : new String[]{"desert", "badlands", "eroded_badlands", "wooded_badlands", "savanna", "savanna_plateau", "windswept_savanna"}) TO_SEA.put(b, WARM);
        for (String b : new String[]{"jungle", "sparse_jungle", "bamboo_jungle", "mangrove_swamp", "beach"}) TO_SEA.put(b, LUKEWARM);
    }

    /** 바다·강·동굴 칸의 땅, 높은 해변: 실제 지면 블록과 높이로 후보 (앞에서부터, 눈 안전장치를 통과하는 첫 번째) */
    static String[] bySurface(BlockState g, int ground, int sea) {
        boolean high = ground >= (LOW + HIGH) / 2, shore = ground <= sea + 4;
        if (g.is(Blocks.MYCELIUM)) return new String[]{"mushroom_fields"};
        if (g.is(Blocks.MUD) || g.is(Blocks.MUDDY_MANGROVE_ROOTS)) return new String[]{"mangrove_swamp", "swamp"};
        if (g.is(Blocks.RED_SAND) || g.is(net.minecraft.tags.BlockTags.TERRACOTTA)) return high ? new String[]{"wooded_badlands", "badlands"} : new String[]{"badlands"};
        if (g.is(Blocks.SNOW_BLOCK) || g.is(Blocks.POWDER_SNOW)) return high ? new String[]{"snowy_slopes", "frozen_peaks"} : new String[]{"snowy_plains", "snowy_beach"};
        if (g.is(net.minecraft.tags.BlockTags.SAND) || g.is(Blocks.SANDSTONE)) return shore ? new String[]{"beach", "snowy_beach", "desert"} : new String[]{"desert", "snowy_plains"};
        if (g.is(Blocks.STONE) || g.is(Blocks.GRAVEL) || g.is(Blocks.ANDESITE) || g.is(Blocks.GRANITE) || g.is(Blocks.DIORITE) || g.is(Blocks.CALCITE)
                || g.is(Blocks.TUFF) || g.is(Blocks.DEEPSLATE) || g.is(Blocks.COBBLESTONE))
            return high ? new String[]{"stony_peaks", "windswept_gravelly_hills", "frozen_peaks"} : shore ? new String[]{"stony_shore", "snowy_beach"} : new String[]{"windswept_hills", "snowy_slopes"};
        return high ? new String[]{"meadow", "windswept_hills", "snowy_slopes"} : new String[]{"plains", "snowy_plains", "taiga"};   // 풀·흙 등
    }

    /** 눈 안전장치: 이 자리(높이 반영 기온)에서 눈이 쌓이는지·물이 어는지가 두 바이옴에서 같은가. 다르면 그 후보는 안 씀 (블록이 바뀌면 안 되니). */
    static boolean sameSnow(Biome a, Biome b, BlockPos p) {
        for (int dy : new int[]{-4, 0, 4, 12}) {
            var q = p.above(dy);
            boolean ca = a.coldEnoughToSnow(q), cb = b.coldEnoughToSnow(q);
            if (ca != cb || (ca && a.hasPrecipitation() != b.hasPrecipitation())) return false;
        }
        return true;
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

    /** 지면 찾을 때 건너뛰는 것: 덮인 눈·얼음, 나무 기둥, 큰 버섯, 대나무, 선인장 */
    static boolean skip(BlockState s) {
        return s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE) || s.is(Blocks.FROSTED_ICE) || s.is(Blocks.SNOW)
                || s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK)
                || s.is(Blocks.BAMBOO) || s.is(Blocks.CACTUS);
    }

    /** @return 바꾼 칸의 원래 바이옴 기록 (ORIG 형식), 바꾼 칸이 없으면 null */
    static List<String> fix(ServerLevel level, LevelChunk chunk) {
        int sea = level.getSeaLevel(), min = chunk.getMinBuildHeight();
        var reg = level.registryAccess().registryOrThrow(Registries.BIOME);
        int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
        @SuppressWarnings("unchecked") Holder<Biome>[] target = new Holder[16];
        int[] fromQy = new int[16];
        boolean any = false;
        var m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 4; i++) for (int j = 0; j < 4; j++) {
            int x = bx + i * 4 + 2, z = bz + j * 4 + 2;
            // 진짜 지면: 잎 빼고, 나무 기둥·큰 버섯·대나무·선인장도 빼고, 위에 덮인 눈·얼음도 빼고
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            while (y > min && skip(chunk.getBlockState(m.set(x, y, z)))) y--;
            int waterTop = y, water = 0;
            while (y > min && water < WATER_CAP && chunk.getBlockState(m.set(x, y, z)).getFluidState().is(FluidTags.WATER)) { water++; y--; }
            int ground = y;   // 물이 있으면 물 바닥
            boolean land = water == 0 && ground >= sea, ocean = water >= DEEP && waterTop >= sea - 3 && waterTop <= sea;
            var curH = chunk.getNoiseBiome(x >> 2, Math.min(Math.max(ground, waterTop), sea) >> 2, z >> 2);
            var cur = curH.unwrapKey().map(k -> k.location().getPath()).orElse("");
            String cat = land ? "L:" : water > 0 ? "W:" : "O:";
            String[] cand = null;
            if (land) {
                if (WATERY.contains(cur) || CAVE.contains(cur) || SHORES.contains(cur) && ground >= sea + SHORE) cand = bySurface(chunk.getBlockState(m.set(x, ground, z)), ground, sea);
                else if (ground >= HIGH) cand = UP.get(cur);
                else if (ground < LOW) cand = DOWN.get(cur);
            } else if (ocean) {
                boolean deep = water >= DEEP_MIN, shallow = water < SHALLOW_MAX;
                if (TO_DEEP.containsKey(cur) || TO_SHALLOW.containsKey(cur) || cur.equals("warm_ocean")) {
                    String t = deep ? TO_DEEP.get(cur) : shallow ? TO_SHALLOW.get(cur) : null;
                    if (t != null) cand = new String[]{t};
                } else if (!cur.isEmpty()) cand = new String[]{TO_SEA.getOrDefault(cur.equals("river") ? "" : cur, NORMAL)[deep ? 1 : 0]};
            }
            Holder<Biome> to = null;
            if (cand != null) for (String c : cand) {
                var h = reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(c)));
                if (h.isPresent() && !c.equals(cur) && sameSnow(curH.value(), h.get().value(), m.set(x, land ? ground + 1 : waterTop + 1, z))) { to = h.get(); break; }
            }
            BEFORE.merge(cat + cur, 1, Integer::sum);
            AFTER.merge(cat + (to == null ? cur : to.unwrapKey().get().location().getPath()), 1, Integer::sum);
            if (to != null && CAVE.contains(cur)) AFTER.merge("U:" + cur, 1, Integer::sum);   // 동굴 바이옴은 땅속(겉면 16칸 아래)에 그대로 남음
            if (to == null) continue;
            target[i * 4 + j] = to;
            fromQy[i * 4 + j] = (ground - (land ? 16 : 8)) >> 2;   // 땅속 깊은 곳(동굴 바이옴)은 그대로
            any = true;
            if (LOG.size() < LOG_MAX) LOG.add(new Change(x, z, cur, to.unwrapKey().get().location().getPath()));
        }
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
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) lines.addAll(CobblemonHooks.biomeFixSpecies(src.getServer(), BEFORE, AFTER));
        try { java.nio.file.Files.write(src.getServer().getServerDirectory().resolve("biomefix_report.txt"), lines); } catch (java.io.IOException e) { PokeServer.LOG.warn("biomefix 보고서 저장 실패", e); }
        String stat = String.format("바이옴 맞추기 %s: 청크 %d개 검사, %d개 고침, %d개 되돌림, 4x4칸 %d곳, 덩어리 %d개. 청크당 평균 %.1fµs·최대 %.1fµs",
                ServerData.get(src.getServer()).biomeFixOff ? "꺼짐" : "켜짐", calls, changedChunks, restored, LOG.size(), groups.size(), calls == 0 ? 0 : nanos / 1000.0 / calls, maxNanos / 1000.0);
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(stat), false);
        for (int i = groups.size(); i < lines.size(); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        for (int i = 0; i < Math.min(15, groups.size()); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        return groups.size();
    }
}
