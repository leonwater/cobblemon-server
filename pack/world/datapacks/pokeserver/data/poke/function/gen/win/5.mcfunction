# 자동 생성: tools/build_league.py
execute if entity @s[tag=poke.genwin5] run tellraw @s {"text":"5세대 트레이너 투지를 다시 이겼어요! (이미 이긴 세대라 보상 단계에는 안 들어가요)","color":"gray"}
execute unless entity @s[tag=poke.genwin5] run tellraw @a [{"text":"[세대 트레이너] ","color":"gold"},{"selector":"@s"},{"text":"님이 5세대 주인공 투지를 이겼습니다!","color":"yellow"}]
tag @s add poke.genwin5
function poke:gen/count
title @s title {"text":"5세대 승리!","color":"gold"}
function poke:gym/leave
