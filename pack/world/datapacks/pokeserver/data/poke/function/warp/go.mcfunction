# 농장·야생: 마지막 위치로, 처음이면 기본 위치(농장 입구·광장)로.  function poke:warp/go {key:"farm"} / {key:"wild"}
function poke:warp/save_here
execute if dimension poke:wild unless predicate poke:on_ground unless entity @s[tag=poke.in_plaza] unless entity @e[type=minecraft:marker,tag=poke.plaza,distance=..72] run function poke:warp/save_air
# 체육관 도전 중 떠나면 잠금 해제 (warp/fixed와 같게)
function poke:gym/release
execute store result storage poke:tmp g.id int 1 run scoreboard players get @s poke.id
$data modify storage poke:tmp g.key set value "$(key)"
function poke:warp/go_m with storage poke:tmp g
