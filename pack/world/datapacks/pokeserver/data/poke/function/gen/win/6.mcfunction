# 자동 생성: tools/build_league.py
execute if entity @s[tag=poke.genwin6] run tellraw @s {"text":"6세대 트레이너 칼름을 다시 이겼어요! (이미 이긴 세대라 보상 단계에는 안 들어가요)","color":"gray"}
execute unless entity @s[tag=poke.genwin6] run tellraw @a [{"text":"[세대 트레이너] ","color":"gold"},{"selector":"@s"},{"text":"님이 6세대 주인공 칼름을 이겼습니다!","color":"yellow"}]
tag @s add poke.genwin6
function poke:gen/count
title @s title {"text":"6세대 승리!","color":"gold"}
function poke:gym/leave
