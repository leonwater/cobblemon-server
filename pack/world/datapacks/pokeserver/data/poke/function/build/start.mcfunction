# 자동 생성: tools/build_world.py
data modify storage poke:state ready set value 0
schedule clear poke:build/run
schedule clear poke:build/finish
schedule clear poke:build/terrain/run_0
schedule clear poke:build/terrain/run_1
schedule clear poke:build/terrain/run_2
schedule clear poke:build/terrain/run_3
schedule clear poke:build/terrain/run_4
schedule clear poke:build/terrain/run_5
schedule clear poke:build/terrain/run_6
schedule clear poke:build/terrain/run_7
schedule clear poke:build/terrain/run_8
schedule clear poke:build/terrain/run_9
schedule clear poke:build/terrain/run_10
execute in poke:hub run forceload add -16 -16 16 16
execute in poke:town run forceload add 1904 -106 2096 88
execute in poke:town run forceload add 2990 -28 3390 22
execute in poke:town run forceload add 3490 -50 3560 69
execute in poke:town run forceload add 3590 -50 3660 69
execute in poke:town run forceload add 4090 -28 4540 22
execute in poke:town run forceload add 3996 -40 4064 40
execute in poke:town run forceload add 4996 -30 5054 30
execute in poke:town run forceload add -106 -162 106 74
execute in poke:town run forceload add 904 -98 1096 98
# 청크가 다 불러와질 때까지 3초 기다렸다가 짓기
schedule function poke:build/run 60t
