# 4.8.0 그곳 마지막 위치 지우기 (죽고 부활할 때 모드가 부름: PokeServer AFTER_RESPAWN).  function poke:warp/forget {key:"nether"}
execute store result storage poke:tmp f.id int 1 run scoreboard players get @s poke.id
$data modify storage poke:tmp f.key set value "$(key)"
function poke:warp/forget_m with storage poke:tmp f
