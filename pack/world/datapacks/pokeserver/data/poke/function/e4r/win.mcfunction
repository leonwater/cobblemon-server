# 자동 생성: tools/build_league.py
# 사천왕 재도전: 한 명을 이기면 다음 방, 네 명 모두 이기면 클리어
scoreboard players add @s poke.e4 1
execute if score @s poke.e4 matches 4.. run return run function poke:e4r/clear
execute if score @s poke.e4 matches 1 run execute in poke:town run tp @s 3616.5 -59 -12.5 -90 0
execute if score @s poke.e4 matches 1 run title @s subtitle {"text":"2번째: 난천 (신오 챔피언)","color":"white"}
execute if score @s poke.e4 matches 1 run title @s title {"text":"다음 방으로","color":"gold"}
execute if score @s poke.e4 matches 1 run tellraw @s [{"text":"[리그] ","color":"gold"},{"selector":"@s"},{"text":"님이 사천왕 재도전 1번째를 클리어하였습니다!","color":"yellow"}]
execute if score @s poke.e4 matches 2 run execute in poke:town run tp @s 3616.5 -59 9.5 -90 0
execute if score @s poke.e4 matches 2 run title @s subtitle {"text":"3번째: 단델 (가라르 챔피언)","color":"white"}
execute if score @s poke.e4 matches 2 run title @s title {"text":"다음 방으로","color":"gold"}
execute if score @s poke.e4 matches 2 run tellraw @s [{"text":"[리그] ","color":"gold"},{"selector":"@s"},{"text":"님이 사천왕 재도전 2번째를 클리어하였습니다!","color":"yellow"}]
execute if score @s poke.e4 matches 3 run execute in poke:town run tp @s 3616.5 -59 31.5 -90 0
execute if score @s poke.e4 matches 3 run title @s subtitle {"text":"4번째: 레드 (관동 전설의 챔피언)","color":"white"}
execute if score @s poke.e4 matches 3 run title @s title {"text":"다음 방으로","color":"gold"}
execute if score @s poke.e4 matches 3 run tellraw @s [{"text":"[리그] ","color":"gold"},{"selector":"@s"},{"text":"님이 사천왕 재도전 3번째를 클리어하였습니다!","color":"yellow"}]
