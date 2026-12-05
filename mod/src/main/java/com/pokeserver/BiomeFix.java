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

    static final int VERSION = 1, DEEP = 8, DEEP_OCEAN = 25;
    static final AttachmentType<Integer> DONE = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix"), Codec.INT);
    /** 바꾸기 전 바이옴 (되돌리기용): 바꾼 4x4칸마다 "칸번호:시작qy:바이옴*개수,바이옴*개수..." (아래에서 위로) */
    static final AttachmentType<List<String>> ORIG = AttachmentRegistry.createPersistent(ResourceLocation.fromNamespaceAndPath("pokeserver", "biomefix_orig"), Codec.STRING.listOf());

    /** 땅인데 바다·강 바이옴 → 땅 바이옴 (온도를 맞춰 눈·비가 새로 생기지 않게). */
    static final Map<String, String> TO_LAND = Map.ofEntries(
            Map.entry("frozen_ocean", "snowy_plains"), Map.entry("deep_frozen_ocean", "snowy_plains"), Map.entry("frozen_river", "snowy_plains"),
            Map.entry("cold_ocean", "taiga"), Map.entry("deep_cold_ocean", "taiga"),
            Map.entry("ocean", "plains"), Map.entry("deep_ocean", "plains"), Map.entry("river", "plains"),
            Map.entry("lukewarm_ocean", "beach"), Map.entry("deep_lukewarm_ocean", "beach"), Map.entry("warm_ocean", "beach"));
    /** 넓은 바다인데 땅 바이옴 → 바다 바이옴 [얕은, 깊은]. 목록에 없는 땅 바이옴은 보통 바다. */
    static final String[] FROZEN = {"frozen_ocean", "deep_frozen_ocean"}, COLD = {"cold_ocean", "deep_cold_ocean"},
            WARM = {"warm_ocean", "warm_ocean"}, LUKEWARM = {"lukewarm_ocean", "deep_lukewarm_ocean"}, NORMAL = {"ocean", "deep_ocean"};
    static final Map<String, String[]> TO_SEA = new HashMap<>();
    static {
        for (String b : new String[]{"snowy_plains", "ice_spikes", "snowy_taiga", "snowy_slopes", "frozen_peaks", "jagged_peaks", "grove", "snowy_beach"}) TO_SEA.put(b, FROZEN);
        for (String b : new String[]{"taiga", "old_growth_pine_taiga", "old_growth_spruce_taiga", "windswept_hills", "windswept_gravelly_hills", "windswept_forest", "stony_shore", "stony_peaks"}) TO_SEA.put(b, COLD);
        for (String b : new String[]{"desert", "badlands", "eroded_badlands", "wooded_badlands", "savanna", "savanna_plateau", "windswept_savanna"}) TO_SEA.put(b, WARM);
        for (String b : new String[]{"jungle", "sparse_jungle", "bamboo_jungle", "mangrove_swamp", "beach"}) TO_SEA.put(b, LUKEWARM);
    }

    /** 바꾼 4x4칸 기록 (운영자 보고용, 서버를 끄면 사라짐): x, z, 원래, 바뀐 바이옴. */
    record Change(int x, int z, String from, String to) {}
    static final List<Change> LOG = new ArrayList<>();
    static final int LOG_MAX = 200_000;
    static long calls, changedChunks, restored, nanos, maxNanos;
    /** 검사한 청크의 4x4칸마다 고친 뒤 지표 바이옴 (바이옴이 아예 사라진 게 없는지 보기용) */
    static final Map<String, Integer> SURFACE = new HashMap<>();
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

    static boolean cover(BlockState s) {
        return s.is(Blocks.ICE) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE) || s.is(Blocks.FROSTED_ICE) || s.is(Blocks.SNOW);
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
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), y = top;
            while (y > min && cover(chunk.getBlockState(m.set(x, y, z)))) y--;
            int waterTop = y, water = 0;
            while (y > min && water < DEEP_OCEAN && chunk.getBlockState(m.set(x, y, z)).getFluidState().is(FluidTags.WATER)) { water++; y--; }
            boolean land = water == 0 && top >= sea, ocean = water >= DEEP && waterTop >= sea - 3 && waterTop <= sea;
            var cur = chunk.getNoiseBiome(x >> 2, Math.min(top, sea) >> 2, z >> 2).unwrapKey().map(k -> k.location().getPath()).orElse("");
            if (!land && !ocean) { SURFACE.merge(cur, 1, Integer::sum); continue; }
            // 바다: 이미 바다·강 바이옴이면 그대로, 땅 바이옴이면 온도에 맞는 바다 (목록에 없으면 보통 바다)
            String to = land ? TO_LAND.get(cur) : cur.isEmpty() || TO_LAND.containsKey(cur) ? null : TO_SEA.getOrDefault(cur, NORMAL)[water >= DEEP_OCEAN ? 1 : 0];
            var h = to == null || to.equals(cur) ? java.util.Optional.<Holder.Reference<Biome>>empty() : reg.getHolder(ResourceKey.create(Registries.BIOME, ResourceLocation.withDefaultNamespace(to)));
            SURFACE.merge(h.isPresent() ? to : cur, 1, Integer::sum);
            if (h.isEmpty()) continue;
            target[i * 4 + j] = h.get();
            fromQy[i * 4 + j] = ((land ? top : y) - (land ? 16 : 8)) >> 2;   // 땅속 깊은 곳(동굴 바이옴)은 그대로
            any = true;
            if (LOG.size() < LOG_MAX) LOG.add(new Change(x, z, cur, to));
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
        var biomes = new java.util.ArrayList<>(SURFACE.entrySet());
        biomes.sort((a, b) -> b.getValue() - a.getValue());
        lines.add("");
        lines.add("고친 뒤 지표 바이옴 (4x4칸 수): " + biomes.stream().map(e -> e.getKey() + " " + e.getValue()).collect(java.util.stream.Collectors.joining(", ")));
        var wild = Plaza.wild(src.getServer());
        if (wild != null) {
            var missing = wild.getChunkSource().getGenerator().getBiomeSource().possibleBiomes().stream()
                    .map(b -> b.unwrapKey().map(k -> k.location().getPath()).orElse("?")).filter(b -> !SURFACE.containsKey(b)).toList();
            lines.add("검사한 곳 지표에 없는 바이옴 (동굴 바이옴은 땅속에 있음): " + missing);
        }
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("cobblemon")) {   // 얼어붙은 바다는 얼음판·빙산 위(땅 위 출현 자리)가 그대로 남음 (얼음 덮인 바다는 안 바꿈)
            var noGround = new java.util.HashSet<>(TO_LAND.keySet());
            noGround.removeAll(java.util.List.of(FROZEN));
            lines.addAll(CobblemonHooks.biomeFixLost(src.getServer(), noGround));
        }
        try { java.nio.file.Files.write(src.getServer().getServerDirectory().resolve("biomefix_report.txt"), lines); } catch (java.io.IOException e) { PokeServer.LOG.warn("biomefix 보고서 저장 실패", e); }
        String stat = String.format("바이옴 맞추기 %s: 청크 %d개 검사, %d개 고침, %d개 되돌림, 4x4칸 %d곳, 덩어리 %d개. 청크당 평균 %.1fµs·최대 %.1fµs",
                ServerData.get(src.getServer()).biomeFixOff ? "꺼짐" : "켜짐", calls, changedChunks, restored, LOG.size(), groups.size(), calls == 0 ? 0 : nanos / 1000.0 / calls, maxNanos / 1000.0);
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(stat), false);
        for (int i = groups.size(); i < lines.size(); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        for (int i = 0; i < Math.min(15, groups.size()); i++) { String l = lines.get(i); src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(l), false); }
        return groups.size();
    }
}
