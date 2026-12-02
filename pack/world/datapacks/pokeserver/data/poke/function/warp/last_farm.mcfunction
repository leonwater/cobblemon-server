$execute in poke:farm run tp @s $(x) $(y) $(z) $(yaw) 0
# 4.10.0 저장된 자리가 "광장으로" 발판 위·바로 옆이면 그 자리는 지우고 입구로 (그 자리로 갈 때마다 광장으로 튕길 수 있음)
execute in poke:farm positioned -2 -60 -9 if entity @s[dx=4,dy=3,dz=4] run function poke:warp/farm_reset
