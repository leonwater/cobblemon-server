# 농장·야생에서 땅을 딛고 있을 때만 위치 저장 (공중에서 저장되면 떨어지므로)
# 4.18.0 포켓몬을 타고 땅 위를 달릴 때도 저장 (예전엔 탄 동안 저장이 안 돼 야생→농장→야생이 광장 근처로 감).
# 위치는 플레이어 자리(탄 포켓몬 등 위, 1~2칸 높이). 탄 것의 위치를 쓰면 안 됨: 몹 정리가 말 등을 -300으로 옮긴 그 틱에 저장돼 공허로 떨어졌음 (4.18.0 시험)
execute unless predicate poke:on_ground run return 0
# 농장의 "마을로" 발판 위는 저장 안 함 (저장되면 농장 오자마자 다시 마을로 튕김)
execute if dimension poke:farm positioned -2 -60 -9 if entity @s[dx=4,dy=3,dz=4] run return 0
execute if dimension poke:farm run function poke:warp/save {key:"farm"}
# 야생: G 메뉴 "야생"은 광장 밖에서 마지막으로 있던 자리로 (광장 안은 저장 안 함: 광장 버튼과 같아지지 않게. 태그는 모드가 1초마다 붙이고, 도착 직후 1초 안에도 막히게 광장 마커 거리도 봄)
execute if dimension poke:wild unless entity @s[tag=poke.in_plaza] unless entity @e[type=minecraft:marker,tag=poke.plaza,distance=..72] run function poke:warp/save {key:"wild"}
# 4.5.0 지옥·엔더 월드도 마지막 위치 (G 메뉴로 다시 가면 그 자리)
execute if dimension poke:nether run function poke:warp/save {key:"nether"}
execute if dimension poke:end run function poke:warp/save {key:"end"}
