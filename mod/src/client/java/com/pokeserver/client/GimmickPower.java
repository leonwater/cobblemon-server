package com.pokeserver.client;

import com.cobblemon.mod.common.api.moves.MoveTemplate;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;

/** 4.11.0 Z기술·다이맥스 기술의 실제 위력. 데이터의 Z기술(필살의 전력돌격 등)은 위력 1, 다이맥스 기술은 10으로 적혀 있고
 *  실제 위력은 원래 기술에서 정해져서, 기술 설명 창에 1·10처럼 잘못 보였음. 쇼다운 규칙 그대로:
 *  원래 기술에 zMove/maxMove 위력이 적혀 있으면 그 값, 없으면 원래 위력 구간표(Z·다이맥스 따로) (showdown/data/moves.js, 클라이언트에도 있음). */
public final class GimmickPower {
    private static Map<String, int[]> table;   // 기술 id → {Z 위력, 다이맥스 위력} (0 = 적힌 값 없음)

    /** 원래 기술 base로 쓴 gimmick(Z·다이맥스) 기술의 위력. 고칠 게 없으면 -1. */
    public static double of(MoveTemplate base, MoveTemplate gimmick) {
        if (base == null || gimmick == null || base == gimmick || base.getPower() <= 0) return -1;
        int[] fixed = load().getOrDefault(base.getName(), new int[2]);
        if (gimmick.getPower() == 1) return fixed[0] > 0 ? fixed[0] : zFormula(base.getPower());       // 타입별 Z기술 (전용 Z기술은 위력이 따로 적혀 있음)
        if (gimmick.getPower() == 10) return fixed[1] > 0 ? fixed[1] : maxFormula(base.getPower(), base.getElementalType().getName());   // 다이맥스 기술
        return -1;
    }

    static int zFormula(double bp) {
        return bp >= 140 ? 200 : bp >= 130 ? 195 : bp >= 120 ? 190 : bp >= 110 ? 185 : bp >= 100 ? 180
                : bp >= 90 ? 175 : bp >= 80 ? 160 : bp >= 70 ? 140 : bp >= 60 ? 120 : 100;
    }

    /** 쇼다운 다이맥스 위력: 격투·독 타입은 낮은 표. */
    static int maxFormula(double bp, String type) {
        boolean low = type.equals("fighting") || type.equals("poison");
        if (bp >= 150) return low ? 100 : 150;
        if (bp >= 110) return low ? 95 : 140;
        if (bp >= 75) return low ? 90 : 130;
        if (bp >= 65) return low ? 85 : 120;
        if (bp >= 55) return low ? 80 : 110;
        if (bp >= 45) return low ? 75 : 100;
        return low ? 70 : 90;
    }

    private static synchronized Map<String, int[]> load() {
        if (table != null) return table;
        table = new HashMap<>();
        try {
            String js = Files.readString(FabricLoader.getInstance().getGameDir().resolve("showdown/data/moves.js"));
            Matcher m = Pattern.compile("(?m)^  ([a-z0-9]+): \\{").matcher(js);
            Pattern z = Pattern.compile("zMove: \\{ basePower: (\\d+)"), max = Pattern.compile("maxMove: \\{ basePower: (\\d+)");
            int start = -1; String id = null;
            while (true) {
                boolean found = m.find();
                if (id != null) {
                    String block = js.substring(start, found ? m.start() : js.length());
                    Matcher a = z.matcher(block), b = max.matcher(block);
                    table.put(id, new int[]{a.find() ? Integer.parseInt(a.group(1)) : 0, b.find() ? Integer.parseInt(b.group(1)) : 0});
                }
                if (!found) break;
                id = m.group(1); start = m.end();
            }
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger("pokeserver").warn("Z·다이맥스 위력표를 못 읽음 (Z는 구간표로): {}", e.toString());
        }
        return table;
    }
}
