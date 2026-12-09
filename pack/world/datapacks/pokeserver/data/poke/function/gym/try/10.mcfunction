# 자동 생성: tools/build_league.py
# 사천왕 재도전: 사천왕을 클리어한 사람만, 처음 도전자와 다른 본부(복사본)에서 한 번에 한 명
execute if score @s poke.gym matches 1.. run return 0
execute unless entity @s[tag=poke.e4clear] run return run function poke:gym/deny/10 {msg:"사천왕을 클리어해야 재도전할 수 있어요."}
execute store result score #now poke.gymcd run time query gametime
execute if score @s poke.gymcd > #now poke.gymcd run return run function poke:gym/deny/10 {msg:"관장에게 진 뒤 1분 동안은 다시 도전할 수 없어요."}
execute if entity @a[scores={poke.gym=10}] run return run function poke:gym/deny/10 {msg:"다른 사람이 사천왕 재도전 중이에요. 잠시 후 다시 와 주세요."}
scoreboard players set @s poke.gym 10
scoreboard players set @s poke.e4 0
execute in poke:town run tp @s 3616.5 -59 -34.5 -90 0
title @s title {"text":"사천왕 재도전","color":"gold"}
title @s subtitle {"text":"첫 번째: 성호 (호연 챔피언)","color":"white"}
tellraw @s {"text":"처음과 같은 사천왕 4명을 다시 연속으로 이겨 보세요. 재도전은 보상이 없어요. 한 번이라도 지면 처음부터!","color":"gray"}
