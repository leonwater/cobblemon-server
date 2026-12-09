# 자동 생성: tools/build_league.py
# 처음 이긴 세대 수 → poke.gen, 3·6·9가 되면 그 단계 보상 (단계마다 한 번)
scoreboard players set @s poke.gen 0
execute if entity @s[tag=poke.genwin1] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin2] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin3] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin4] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin5] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin6] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin7] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin8] run scoreboard players add @s poke.gen 1
execute if entity @s[tag=poke.genwin9] run scoreboard players add @s poke.gen 1
tellraw @s [{"text":"[세대 트레이너] ","color":"gold"},{"text":"이긴 세대 ","color":"white"},{"score":{"name":"@s","objective":"poke.gen"},"color":"aqua"},{"text":" / 9","color":"white"}]
execute if score @s poke.gen matches 3.. unless entity @s[tag=poke.genr3] run function poke:gen/reward/3
execute if score @s poke.gen matches 6.. unless entity @s[tag=poke.genr6] run function poke:gen/reward/6
execute if score @s poke.gen matches 9.. unless entity @s[tag=poke.genr9] run function poke:gen/reward/9
