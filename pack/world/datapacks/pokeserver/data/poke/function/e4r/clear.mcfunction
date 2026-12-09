# 자동 생성: tools/build_league.py
execute in poke:town run tp @s 3616.5 -59 53.5 -90 0
title @s title {"text":"재도전 클리어!","color":"gold"}
title @s subtitle {"text":"다시 한번 정상에 섰습니다","color":"yellow"}
tellraw @a [{"text":"[리그] ","color":"gold"},{"selector":"@s"},{"text":"님이 사천왕 재도전을 클리어하였습니다! 축하합니다!","color":"gold"}]
function poke:gym/release
