# 자동 생성: tools/build_league.py
tag @s add poke.genr9
function poke:mod/prize/300000
function poke:mod/reward/gen9
tellraw @s {"text":"세대 트레이너 9명 달성 보상: 경험사탕XL 30개, 금왕관 6개, 마스터볼 1개","color":"aqua"}
tellraw @a [{"text":"[세대 트레이너] ","color":"light_purple","bold":true},{"selector":"@s"},{"text":"님이 1~9세대 주인공을 모두 이겼습니다! 역대 최강의 트레이너에게 축하를 보내 주세요!","color":"gold"}]
