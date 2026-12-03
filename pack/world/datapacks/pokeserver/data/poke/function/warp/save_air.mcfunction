# 4.18.0 야생에서 땅을 안 딛고(포켓몬 타고 날기·헤엄·겉날개·점프) 워프하면 바로 아래 땅(물이면 물 위)을 마지막 위치로 (warp/go가 부름)
# 예전엔 공중 위치를 저장 안 해서, 광장에서 날아올라 멀리 간 뒤 농장에 갔다 오면 저장된 곳이 없어 광장 근처로 갔음
execute store result storage poke:tmp p.id int 1 run scoreboard players get @s poke.id
data modify storage poke:tmp p.key set value "wild"
execute at @s positioned over motion_blocking_no_leaves summon minecraft:marker run tag @s add poke.airpos
data modify storage poke:tmp p.x set from entity @e[type=minecraft:marker,tag=poke.airpos,limit=1] Pos[0]
data modify storage poke:tmp p.y set from entity @e[type=minecraft:marker,tag=poke.airpos,limit=1] Pos[1]
data modify storage poke:tmp p.z set from entity @e[type=minecraft:marker,tag=poke.airpos,limit=1] Pos[2]
data modify storage poke:tmp p.yaw set from entity @s Rotation[0]
kill @e[type=minecraft:marker,tag=poke.airpos]
function poke:warp/save_m with storage poke:tmp p
