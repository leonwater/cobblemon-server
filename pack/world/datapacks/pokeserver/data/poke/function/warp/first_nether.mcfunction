# 4.5.0 지옥에 처음 가면: 가운데 근처의 안전한 땅 (천장 아래, 용암·불 위는 피함). 넓혀 가며 다시
execute in poke:nether run tp @s 0.5 64 0.5
execute in poke:nether store success score #ok poke.timer run spreadplayers 0 0 0 48 under 100 false @s
execute if score #ok poke.timer matches 0 in poke:nether store success score #ok poke.timer run spreadplayers 0 0 0 200 under 100 false @s
execute if score #ok poke.timer matches 0 in poke:nether run spreadplayers 0 0 0 600 under 120 false @s
