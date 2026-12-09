# 자동 생성: tools/build_league.py
# 2세대 트레이너 도전 (세대 트레이너 안내원 화면에서 고름): 사천왕 클리어·대기 시간·혼자만 확인 후 경기장으로
execute if score @s poke.gym matches 1.. run return 0
execute unless entity @s[tag=poke.e4clear] unless entity @s[tag=poke.op] run return run function poke:gym/deny/12 {msg:"사천왕을 클리어해야 세대 트레이너에게 도전할 수 있어요."}
execute store result score #now poke.gymcd run time query gametime
execute if score @s poke.gymcd > #now poke.gymcd run return run function poke:gym/deny/12 {msg:"배틀에 진 뒤 1분 동안은 다시 도전할 수 없어요."}
execute if entity @a[scores={poke.gym=12}] run return run function poke:gym/deny/12 {msg:"다른 도전자가 2세대 트레이너와 싸우는 중이에요. 잠시 후 다시 와 주세요."}
scoreboard players set @s poke.gym 12
execute in poke:town run tp @s 4165.5 -59 -13.5 0 0
title @s title {"text":"2세대 트레이너","color":"gold"}
title @s subtitle {"text":"골드 · 모두 Lv.100","color":"white"}
tellraw @s {"text":"트레이너를 우클릭하면 배틀이 시작돼요. 세대 트레이너 배틀은 경험치·노력치가 없어요. 포기하려면 맞은편 주황 발판을 밟으세요.","color":"gray"}
