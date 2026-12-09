# pokeserver — Cobblemon 서버

Minecraft 1.21.1 · Fabric 0.20.1 · Cobblemon 1.8.4

문서: [작업 규칙](docs/작업규칙.md) · [서버 안내](docs/서버안내.md) · [UI 정리](docs/UI정리.md) · [명령어](docs/명령어.md) · [서버 여는 법](docs/서버_여는법.md)

## 폴더 구조

| 폴더 | 내용 |
|---|---|
| `pack/` | 모드 목록 + 데이터팩 (packwiz). 서버·클라이언트가 실행할 때 여기서 자동으로 받아감 |
| `pack/world/datapacks/pokeserver/` | 튜토리얼·마을·NPC, 서버 규칙, 워프, 체육관 1인 제한 |
| `pack/config/` | 모드 설정 (상점 목록, 농장 땅, 메뉴 공지, 폭발 방지, 포켓몬 스폰 차원) |
| `mod/` | 전용 모드 (땅·상점·메뉴·배틀 제한·NPC 스킨·어두운 UI). 수정 후 `mod/install.sh` → 모드팩에 반영 |
| `tools/` | 마을·농장 생성기 `build_world.py`, 체육관 리그 `build_league.py`, 상점 `build_shop.py`·해금표 `shop_table.py`, NPC 스킨 `make_skins.py`, UI 색 `make_ui.py`, 야생 스폰 계산 `spawn_levels.py`, 실제 화면 확인 `shots.sh` |
| `server/` | 서버 실행 파일 (`start.bat`, `update.bat`) |
| `tests/` | 자동 테스트: 데이터팩(`run.sh`), 모드(`mod-test.sh`) |

## 서버 켜기 (Windows, 설치 없이 폴더 하나로)

Docker·설치 프로그램 없이 **폴더 하나**로 돌아갑니다. 지우고 싶으면 폴더만 삭제하면 끝.

### 1. 폴더 만들기
`C:\pokeserver` 처럼 **한글·공백 없는 경로**로 만듭니다.

### 2. 파일 4개 넣기

| 파일 | 받는 곳 | 고를 것 |
|---|---|---|
| Java 21 (설치 안 하는 zip) | https://adoptium.net/temurin/releases/?os=windows&arch=x64&package=jdk&version=21 | **.zip** (`.msi` 아님) → 압축 풀어서 `jdk-21...` 폴더째로 넣기 |
| Fabric 서버 | https://fabricmc.net/use/server/ | Minecraft **1.21.1**, Loader **0.20.1** → Executable Server (.jar) |
| packwiz-installer-bootstrap.jar | https://github.com/packwiz/packwiz-installer-bootstrap/releases | 최신 릴리스의 `packwiz-installer-bootstrap.jar` |
| start.bat, update.bat | https://github.com/leonwater/cobblemon-server/tree/main/server | 파일 클릭 → 오른쪽 위 다운로드 버튼(Download raw file) |

다 넣으면 이렇게 됩니다:

```
C:\pokeserver\
  jdk-21.0.x+y\            ← Java (폴더째)
  fabric-server-mc.1.21.1-loader.0.20.1-launcher....jar
  packwiz-installer-bootstrap.jar
  start.bat
  update.bat
```

### 3. 처음 실행
1. `start.bat` 더블클릭 → 모드·데이터팩을 받은 뒤 서버가 켜지다가 **EULA 안내와 함께 멈춥니다** (정상).
2. 폴더에 생긴 `eula.txt`를 메모장으로 열어 `eula=false` → `eula=true`로 저장
   ([Minecraft EULA](https://aka.ms/MinecraftEULA)에 동의한다는 뜻입니다).
3. `start.bat` 다시 더블클릭 → `Done (...)! For help, type "help"`가 나오면 켜진 것.
4. **Windows 방화벽 창이 뜨면 "취소"** — 혼자 테스트할 땐 필요 없습니다.
5. 서버 창에 `op 내닉네임` 입력 → 관리자 권한.

### 4. 접속
마인크래프트(아래 클라이언트 설정) → 멀티플레이 → 서버 주소 `localhost`

### 5. 끄기
서버 창에 `stop` 입력. (창을 X로 닫으면 월드 저장이 덜 될 수 있음)

## 수정사항 반영

| 바뀐 것 | 할 일 |
|---|---|
| 모든 업데이트 (권장) | 서버 창에 `stop` → `start.bat` 더블클릭 (켜기 전에 최신을 자동으로 받음) |
| 데이터팩만 (튜토리얼·체육관 등) | `update.bat` 더블클릭 → 서버 창에 `reload` (접속 유지) |
| `start.bat` 자체 | `server/` 폴더에서 다시 내려받기 |

## 클라이언트 (플레이하는 PC)

### 0. 인스턴스 확인
[Prism Launcher](https://prismlauncher.org/)에서 인스턴스 **오른쪽 클릭 → Edit(편집) → Version(버전)**
- `Minecraft 1.21.1`과 `Fabric Loader`가 둘 다 있으면 통과
- Fabric이 없으면 오른쪽 **Install Fabric** 클릭

### 1. 파일 하나 받기
https://github.com/packwiz/packwiz-installer-bootstrap/releases → 최신 릴리스의 **`packwiz-installer-bootstrap.jar`**

### 2. 그 파일을 `minecraft` 폴더에 넣기
1. 인스턴스 **오른쪽 클릭 → Folder(폴더)** → 탐색기가 열림
2. 보이는 폴더들 중 **`minecraft`** 안으로 들어가기 (`.minecraft`일 수도 있음)
   - 없으면 게임을 한 번 실행했다 끄면 생김
3. 받은 파일을 **여기**에 넣기 (`instance.cfg`가 보이는 곳이 아니라 그 **안쪽** `minecraft` 폴더)
4. 파일 이름이 정확히 `packwiz-installer-bootstrap.jar`인지 확인
   - 두 번 받으면 `packwiz-installer-bootstrap (1).jar`처럼 바뀜 → 이름 고치기

### 3. 실행 전 명령 넣기
1. 인스턴스 **오른쪽 클릭 → Edit → Settings(설정)**
2. **Custom commands(사용자 지정 명령)** 체크
3. **Pre-launch command(실행 전 명령)** 칸에 아래 한 줄을 그대로 붙여넣기
   ```
   "$INST_JAVA" -jar "$INST_MC_DIR/packwiz-installer-bootstrap.jar" --bootstrap-main-jar "$INST_MC_DIR/packwiz-installer.jar" https://raw.githubusercontent.com/leonwater/cobblemon-server/main/pack/pack.toml
   ```
4. 창 닫기 (자동 저장)

### 4. 실행
1. 오른쪽 위 **Accounts(계정) → Add Microsoft**로 로그인 (처음 한 번)
2. 인스턴스 더블클릭 → 작은 다운로드 창이 잠깐 뜬 뒤 게임이 켜짐
3. 타이틀 화면 **Mods**에 **Cobblemon**이 있으면 성공
4. 이후엔 실행할 때마다 서버와 모드가 자동으로 맞춰짐

### 5. 서버 접속
서버(`start.bat`)를 켜둔 상태에서 **멀티플레이 → 서버 추가 → 주소 `localhost`**

### 막힐 때

| 증상 | 해결 |
|---|---|
| `Unable to access jarfile ...` | 탐색기 주소창에 `%APPDATA%\PrismLauncher\instances\인스턴스이름\minecraft` → **보기 → 파일 확장명** 켜고 확인: `.jar.jar`·`(1)` 붙었으면 이름 고치기 / `.crdownload`거나 없으면 브라우저 `Ctrl+J`에서 **유지** 후 다시 넣기 / 한 칸 위 폴더에 있으면 `minecraft` 안으로 옮기기 |
| 게임이 느리거나 꺼짐 | Edit → Settings → Java → 최대 메모리 4096MB 정도로 |
| Java 오류 | 같은 Java 화면에서 Java 21 자동 감지/다운로드 |
| 인스턴스에 `world/datapacks` 폴더가 생김 | 서버용 파일이라 게임엔 영향 없음 |

## 게임 흐름

1. 첫 접속 → **오박사 연구소**(튜토리얼 방). **오박사** 우클릭 → 실제 게임 화면 사진이 든 설명 11쪽(←/→, 도감 사용법, 마지막 쪽 **닉네임 입력**). **준비 완료!** → 보상 + **스타팅 포켓몬 고르기**(1~9세대 중 무작위 한 세대의 3마리, 피카츄·이브이 없음). 창을 닫았으면 G 메뉴 → 내 파티로 다시 열림. 사진은 `mod/src/main/resources/assets/pokeserver/textures/gui/tutorial/`
2. 기본 물품(3,000원·러닝 슈즈·몬스터볼 10개·**농장 땅 문서 1장**·**포켓몬 도감**)은 **처음 한 번만**. 튜토리얼을 끝내면 **바로 광장 마을**로 이동, 2초 뒤 스타팅 고르기 창. 닉네임은 첫 튜토리얼에서만 정함 (다시 하면 보여 주기만)
3. **광장 마을은 야생 안**(첫 스폰 자리, 꽃 숲). 서버를 처음 켤 때 모드(`Plaza.java`)가 꽃 숲 칸 중 땅이 넓고 평평한 곳을 노이즈 높이로 골라 반지름 72칸을 고르고(둘레 28칸은 자연 지형과 완만하게 이음), 데이터팩 `build/plaza/*`(생성기 `tools/plaza.py`, 광장 기준 상대 좌표)가 지음
   - 가운데 분수 + 몬스터볼 조형물, 동쪽 **포켓몬센터**·서쪽 **프렌들리 숍**(원작풍 흰 벽·계단 지붕·대형 몬스터볼 간판), **포켓몬 상식 건물 6채**(식당풍·청록 지붕 집·이끼 지붕 집·**따라큐 모양**·체육관풍) — 안의 NPC 우클릭 → 설명(`tools/tips.py`). 굽은 흙길, 나무·꽃·연못·밭·바위·가로등
   - 반지름 72칸: 블록 수정 금지·포켓몬 스폰 금지. 그 밖 200칸까지 저레벨(≤15). 둘레 벽 없음
   - **체육관**(따로 떨어진 섬, `poke:town`): 넓은 계단 위 흰 벽·파란 창 띠·빨강 흰 기둥·겹친 황토색 지붕·노란 차양 건물. 경기장은 타입마다 팔레트·바닥 상징·관중석. 예전 회의장·상점가 섬은 지워짐
4. **G 키 메인 메뉴** (왼쪽 분류 포켓몬[내 파티·PC·도감] · 간편 메뉴[튜토리얼·칭호·기본 명령어·휴지통] · 워프[광장·농장·체육관·경기장] · 탐험[야생·지옥·엔더 월드], 왼쪽 아래 작은 버튼 명령어·휴지통, 오른쪽 내 정보 카드[잡은/마주친 포켓몬·잔액·배지·레벨 제한]·공지사항). **튜토리얼을 끝내기 전엔 워프·탐험·`/광장` 잠금**. 워프: 광장·체육관은 항상 같은 자리, 농장·야생·지옥·엔더 월드는 **마지막으로 있던 곳**. 지옥(`poke:nether`)·엔더 월드(`poke:end`, 드래곤 없는 차원 타입 `poke:end`, 첫 방문은 `Teleport.endSpot` 바깥 섬)는 4.5.0 데이터팩 차원 — 블록 자유, 포켓몬 출현(`CobblemonHooks.spawnDim`), 4.7.0 레벨 하한 지옥 35·엔더 50(`minLevel`), 차원문은 막음(`mixin/PortalMixin`, G 메뉴로만). 4.8.0 야생·지옥·엔더·농장에서 죽고 부활하면 그곳 마지막 위치를 지움(`PokeServer` AFTER_RESPAWN → `warp/forget`) → 다음 워프는 처음 자리. 4.18.0 위치 저장은 땅을 딛거나 땅 위의 탈것에 탔을 때(`predicate/on_ground`), 야생에서 공중(날기·헤엄·겉날개)에서 워프하면 바로 아래 땅(`warp/save_air`)
5. **야생** (서버를 처음 켜면 ① 광장 지형 다듬기(틱마다 15ms만) → ② 광장 건물 → ③ Chunky로 첫 스폰 둘레 미리 만들기 순서로 하나씩 해서 느린 PC에서도 멈추지 않음. 처음 몇 분은 조금 느릴 수 있음): 끝없는 맵, 모든 바이옴이 256×256 칸으로 같은 넓이씩 반복. 첫 방문은 **모두 같은 자리**(포켓몬 평균 레벨이 가장 낮은 꽃 숲), 그 주변 200칸은 **15레벨 이하**만 나옴
6. **포켓몬은 야생에서만** 나옴. 야생·플레이어 배틀은 **야생(광장 마을 포함)**에서만 (NPC·체육관 배틀은 어디서나). **1시간마다 50% 확률**(2번 연속 안 나오면 다음엔 꼭, 안 나와도 공지. 서버가 켜져 있는 동안, 그 시각에 야생·지옥·엔더에 아무도 없으면 안 나옴) 야생·지옥·엔더의 무작위 플레이어 근처(초보 구역엔 안 나옴)에 **그 차원 바이옴에 출현 설정이 있는 전설·환상 1마리** (4.18.2: 어느 차원에도 안 맞는 종은 야생, 배틀 전용 폼 제외) (`/pokeserver legend`를 친 때부터 1시간마다. 상위 전설·환상은 드물게: 등급 가중치 1·2·6). 내 파티 최고 레벨보다 5레벨 넘게 높은 포켓몬은 1레벨당 포획률 5%씩 낮아짐 (최저 10%)
7. **블록은 야생에서만 자유롭게** 캐고 놓을 수 있음. **농장**(25칸)은 상점에서 산 **땅 문서**로 등록한 **내 땅만** (길·빈 땅·남의 땅은 불가, 관리자도 크리에이티브일 때만). 땅 문서는 한 사람이 살수록 비싸짐 (기본가 × (산 개수 + 1), 사람마다 따로)
8. **포켓몬센터**: 회복 장치, PC(G 키 메뉴의 PC로도 열림), 교환은 Cobblemon 기본 방식(상대를 바라보고 R키 → 교환)
9. **상점** (`tools/build_shop.py`가 만듦): 상인 둘 — 포켓몬 상점(`poke.merchant_poke`, 분류 shop=poke)·생활 상점(`poke.merchant_mc`, shop=mc), 분류 이름은 한 단어. 포켓몬 물품만 배지로 해금 (키우는 순서: 볼·회복·기본 성장은 낮은 배지, 실전 지닌 도구·성격·개체값 사탕은 높은 배지). 특수 기믹 물품은 그 기믹이 풀리는 배지에 (Z크리스탈 2, 메가스톤 4, 다이맥스 6, 테라 조각 8). 4.18.0 전설 도구(분류 '전설': 플레이트·메모리·드라이브·구슬·가면 등, 4.18.3 지가르데 셀·코어·큐브)는 사천왕 클리어 뒤 (`badges: 9`). 운영자는 모든 상품·모든 체육관(데이터팩 `poke.op` 태그)·칭호 만들기(`/pokeserver title give`)·상점 물품 넣기(`/pokeserver shop add`). 마인크래프트 물품은 처음부터. 거의 모든 물품 판매 가능 (판매가 = 구매가 ÷ 4, 구매 0원 = 판매만). 4.14.0: 작물·물고기 판매 2배(`CROP_X`, 4.14.1부터 자동 농장 작물 사탕수수·호박·수박·코코아는 제외 `NO_TIDY`), 열매 판매 = 구매가 ÷ 8(`berry()`), 코블몬·Mega Showdown 제작품 판매가 ≤ 재료 값 × 3(`cap_crafted`, 상점에 없는 재료는 `MAT_VALUE` 입수 난이도 값, 연쇄 계산), 마지막에 10·100원 단위로(`tidy`). 생성기가 아이템 id·재료보다 싼 완성품·되팔기 이득을 검사
10. **모든 포켓몬 모델**: Cobblemon에 모델이 없던 120종(전설·환상·울트라비스트·패러독스 등)은 **Complete Cobblemon Collection**, 메가진화·거다이맥스·Z기술·테라스탈은 **Mega Showdown**(메가스톤은 제작·야생 유적). 전설류는 야생에서 아주 드물게 50~70레벨로 나오고, 첫 스폰 근처(15레벨 구역)엔 안 나옴. 애드온 오류(없는 poser·텍스처 경로, 같은 경로 resolver 충돌)는 `tools/fix_models.py`가 보정
11. **글 강조**: 튜토리얼·팁 NPC 대화의 중요한 말은 노란색 (`§e…§r`)
12. **접속 시간 초과 60초** (4.17.1, `KeepAliveMixin`·`ReadTimeoutMixin`): 바닐라는 확인 신호 15~30초·읽기 30초라, 접속 직후 지형을 불러오며 잠깐 멈추는 사람이 "Timed out"으로 튕겼음

화폐: `/money`(`/돈`) 잔액, `/pay 닉네임 금액`(`/송금`) 보내기

명령어는 한국어·영어 둘 다: `/가기`(`/tp`, OP는 바닐라 바로 이동) · `/부르기`(`/tpa`) · `/수락`(`/accept`) · `/거절`(`/deny`) · `/광장`(`/spawn`) · `/메뉴`(`/menu`) · `/명령어`(`/commands`). 일반 사용자 텔레포트는 상대 채팅의 **[예]/[아니요]**, 10초 지나면 취소. OP는 바로. 전체: [`docs/명령어.md`](docs/명령어.md)

닉네임·칭호: 튜토리얼 마지막 쪽에서 닉네임 입력 → 채팅·머리 위·탭 목록에 `[칭호] 닉네임` (칭호 18가지, G 메뉴에서 고름: `Titles.java`). 10분마다 바닥 아이템 자동 정리(`ItemCleaner.java`, 지금 정리: `/pokeserver clearitems`, 지우기 30초 전 채팅 알림). 운영자 공지: `/공지 내용` (`/announce`). 오른쪽 가운데 정보창(위치·소지금·배지 / 시간·바이옴·좌표). 배틀 화면은 참고 사진 크기(GUI 2.5배)·어두운 납작한 디자인. 체육관에서 지면 5분 뒤 재도전

서버 규칙: 포켓몬 외 몬스터·동물 없음 · 배고픔 없음 · 죽어도 아이템 유지 · 폭발로 블록 안 부서짐

## 수정하는 곳

| 바꿀 것 | 방법 |
|---|---|
| 섬 둘레 지형 (절벽·아치·기둥·언덕) | `tools/terrain.py` (높이·블록), 섬 크기는 `tools/build_world.py`의 `*_PLAY` → 실행 → `build` 숫자 +1 |
| 체육관·튜토리얼·농장 모양과 위치 | `tools/build_world.py` 수정 → 실행 → `load.mcfunction`의 `build:N`(농장은 `farm:3`) 숫자 +1 |
| 광장 마을 건물·조경 | `tools/plaza.py` 수정 → `tools/build_world.py` 실행 → `Plaza.java`의 `BUILD_VERSION` +1 (모드 다시 빌드) |
| 튜토리얼·농장 도착 위치 | `pack/world/datapacks/pokeserver/data/poke/function/config.mcfunction` |
| 월드 초기화 | 게임 안에서 `/초기화` (운영자), 또는 `pack/config/pokeserver/reset.json`의 `season` +1 → 다음 서버 시작 때 새 월드 (이전 월드는 서버 폴더의 `world-backup-...`에 보관, 지우지 않음) |
| 기본 물품 | `.../function/kit.mcfunction`(러닝 슈즈), `.../function/mod/kit.mcfunction`(돈·몬스터볼) |
| 안내원·간호사 대화 | `.../data/poke/dialogues/tutorial.json`, `nurse.json` |
| 상점 분류·상품·가격 | `tools/build_shop.py` 수정 → 실행 → `pack/config/pokeserver/shop.json` (`buy`/`sell`이 0이면 그 탭에 안 나옴). 실행 중엔 `/pokeserver reload` |
| 메인 메뉴 공지사항 | `pack/config/pokeserver/menu.json` |

## NPC

NPC는 Cobblemon NPC 하나로 통일합니다 (대화·회복·배틀 파티를 모두 지원). 사람 크기 모델에 기본 스킨이 입혀져 있고, 게임 안에서 바꿀 수 있습니다.

| 하고 싶은 것 | 방법 (관리자) |
|---|---|
| NPC 스킨을 다른 플레이어 스킨으로 | `/pokeserver npc skin poke.nurse 플레이어이름` (태그: `poke.tutor`·`poke.nurse`·`poke.merchant`·`poke.gymguide`) |
| 스킨 이미지 주소로 | `/pokeserver npc skin poke.nurse https://.../skin.png` |
| 기본 스킨으로 되돌리기 | `/pokeserver npc skin poke.nurse reset` |
| 이름·파티 등 세부 편집 | NPC를 바라보고 `/npcedit` (Cobblemon 편집기) |

바꾼 스킨은 월드에 저장되어 마을을 다시 지어도 유지됩니다. 기본 스킨 그림은 `tools/make_skins.py`.

## 체육관 리그 (RCT 모드)

**체육관 섬**의 포켓몬 체육관 건물 안 **체육관 안내원**을 우클릭 → 도전 목록. 목록엔 **클리어한 곳(하늘색 테두리 + CLEARED 도장)**과 **지금 도전할 수 있는 곳(초록)**만 보이고 (다른 사람이 싸우는 중이면 주황으로 이름 표시, 누르면 알림), 아직 못 가는 체육관·사천왕은 안 보임. 고르면 그 관장의 경기장(닫힌 방)으로 순간이동.

- 배지 체육관 8곳: 앞 배지를 모두 모아야 다음 도전, 이긴 체육관은 다시 도전 불가
- 관장마다 **도전자 한 명만** (경기장엔 관장만 있음). 지거나 나가기(주황 발판)·로그아웃·사망 시 로비로 나오고 자리가 비워짐
- 배틀 중 포기(도망)는 RCT에 "그 관장과 배틀 중" 기록을 남김 → 다음 승리(야생 등) 때 RCT가 관장을 이긴 것으로 처리해 관장 대사만 뜨고 RCT 진행(레벨 제한)이 오름. 3.3.0부터 트레이너 배틀이 아닌 배틀이 시작될 때 그 기록을 지움 (`CobblemonHooks.clearRctBattle`)
- RCT 기본 전리품(관장 그룹: 특성패치·특성캡슐·변함없는돌·행복의알 중 하나가 관장 발밑에 떨어짐)은 3.4.0부터 끔: `build_league.py`가 트레이너마다 빈 `rctmod/loot_table/trainers/single/<ID>.json`을 씀
- 포켓몬 모델 보정(3.5.0): `tools/fix_models.py`가 `mod/src/main/resources/assets/cobblemon/bedrock/pokemon/`에 order 99 resolver 51종 + 히스이 가디 poser를 만듦 (없던 poser 때문에 히스이 가디가 안 보였음, 아르세우스·우라오스 등은 CCC와 Mega Showdown이 같은 경로에 다른 내용을 넣어 어느 쪽이 로드되느냐에 따라 텍스처가 깨지거나 폼이 빠질 수 있었음)
- 배틀 경기장(4.0.0): `Arena.java` — 경기장(storage `poke:config pvp`, `tools/build_world.py` pvp_geom) 안 플레이어 배틀 신청은 BATTLE_STARTED_PRE에서 막고 준비 화면(`ArenaScreen`: 4.2.0 VS 대전 화면, 포켓몬 칸은 Cobblemon `drawProfilePokemon`으로 PC 칸처럼 모델), 시작은 코블몬 `BattleBuilder.pvp1v1`(복제 파티·형식 adjustLevel 50·고른 순서의 임시 파티). 테라스탈 오브는 시작 때 손상값을 기억했다가 끝나면 되돌림. 턴 시간은 `Arena.turnTimer`(60초, 지나면 쇼다운 default)
- 기믹 도구 확인(4.1.0): Mega Showdown은 턴마다 `GimmickTurnCheck.check`로 플레이어의 Cobblemon keyItems에 도구를 넣고 빼는데(장신구 칸만 봄, 손은 안 봄), Cobblemon이 새 플레이어들에게 **같은 keyItems 집합**을 줘서 플레이어끼리 배틀이면 마지막 사람 결과가 모두에게 적용됨 → `CobblemonHooks` BATTLE_STARTED_PRE에서 플레이어마다 집합을 새로 만들어 줌
- 농장 시간: 1.21.1은 플레이어 128칸 안 청크만 작물이 자람 → 땅 청크를 강제 로드(5초마다 다시 검, 농장 짓기가 `forceload remove all`을 하므로)하고, 근처에 사람이 없는 청크는 `Farms.tickEmpty`가 직접 무작위 틱
- **레벨 제한**: 다음 상대 에이스 레벨 + 5 (RCT `relativeLevelCap = 5`). 처음 20 → 배지마다 10씩 (30·…·90), 배지 8개 뒤 95, 레드 앞 100
- **순서** = 같은 레벨 기준 약한 쪽부터 (원작 최종 팀 종족값 평균, `ORIGINAL`·`strength()`가 검사): 웅 → 초련 → 강연 → 독수 → 마티스 → 비주기 → 민화 → 이슬
- **사천왕** = 역대 챔피언 4명 (성호 → 난천 → 단델 → 최종 보스 레드, 레드만 순서 고정), 에이스 90·90·90·95. 4명을 한 번에 이겨야 클리어. 4.28.0 클리어한 사람은 **세대 트레이너**(1~9세대 주인공, Lv.100, 세대마다 경기장 x 4100~, `poke.gym` 11~19, 3·6·9명 보상, 오른쪽 안내원 `GenScreen`)와도 싸움. 4.27.0 클리어한 사람은 같은 팀으로 **재도전**: 따로 된 재도전 본부(`build_world.E4R`, 점수 `poke.gym` 10, 트레이너 `<id>_re`)라 처음 도전자와 안 겹침, 보상·경험치·노력치 없음. 팀 v3: 원작 대표 포켓몬, 모든 포켓몬이 도구, 관장 Z 3번째부터·메가 5번째부터·다이맥스 7번째부터, 사천왕 1~3은 기믹 3가지(서로 다른 조합)·레드는 4가지, 한 포켓몬은 기믹 하나, 리그 전체에서 (포켓몬, 기믹) 중복 없음 (`docs/관장팀.md`)
- **Z기술 AI**: Z 버전이 있는 공격 기술이 1배 이상이면 점수를 크게 올려 거의 매번 Z (반감·무효 제외, `TrainerZMoveMixin`)
- **경기장**: 타입 색 팔각형 필드 + 가운데 몬스터볼 + 포인트 색 점. 배틀이 시작되면 도전자를 필드 끝 자리로 (`gym/place`, 모드 `BATTLE_STARTED_PRE`), 배틀 중 내 포켓몬은 1초마다 도전자 앞 7칸 필드로 (`holdGymPokemon`)
- **선봉**: 선봉은 무작위(설치기 스텔스록·압정뿌리기·독압정·끈적끈적네트 보유는 확률 4배), 전설·환상·울트라비스트와 에이스(★, 마지막·가장 높은 레벨)는 제외 (`TrainerLeadMixin`)
- **기믹 도구**: 2·4·6·8번째 관장 보상 = Z링·메가링·다이맥스밴드·테라스탈 오브. 배틀 잠금은 메가 배지 4개·다이맥스 6개·테라 8개 (Z 제한 없음, `CobblemonHooks.gimmickLocked`). Z크리스탈은 야생 배틀 승리 시 5% (`wildZCrystal`)
- **다이맥스**: 원래 파워 스팟 근처에서만 되지만, 체육관·사천왕 도전 중 배틀과 플레이어 배틀에서는 어디서나 됨 (`DynamaxSpotMixin`)
- **클리어 공지**: 체육관·사천왕(한 명씩)·챔피언이 되면 서버 전체 채팅에 공지
- **팀·AI 행동**: `docs/관장팀.md` 한 곳 (관장·사천왕에 관한 최신 정보만, `tools/teamdoc.py`가 만듦)
- **상금**: 관장을 이기면 레벨 제한 × 200원 (1번 4,000원 ~ 8번 18,000원) + 경험사탕 5개 + 그 타입 기술머신, 사천왕 클리어 30,000원 + 이상한사탕 10개 + 특성패치. 돈은 이 상금, 처음 받는 5,000원, 물건 판매(야생 채집·낚시·광질·구조물 파밍, 농장)로 법니다

| 바꿀 것 | 방법 |
|---|---|
| 관장 이름·포켓몬·기술·레벨·대사 | `tools/build_league.py` 수정 → 실행 → `reload`. `COBBLEMON_SPECIES=<Cobblemon 종 데이터 폴더>`를 주면 기술을 배울 수 있는지·레벨 규칙도 검사. 팀 기술·성격·노력치는 Smogon 실전 세트(pkmn/smogon data/sets), 개체값은 모두 31 |
| 관장 팀 문서 (`docs/관장팀.md`) | `python3 tools/teamdoc.py` (팀을 바꾸면 다시 실행) |
| 문서 사이트 (아티팩트 2개) | `python3 tools/docsite.py <출력.html> play` / `... dev`, 사진은 `docs/ui` → 출력 옆 `ui/` |
| 관장 다시 배치 | `/data modify storage poke:state leaders set value 0` (다음 틱에 다시 소환) |

## 관리자 명령

전체 목록(일반·OP 구분): [`docs/명령어.md`](docs/명령어.md)


- 관리자: `/pokeserver money give|take|set <플레이어> <금액>`, `/pokeserver deed <플레이어>` 땅 문서, `/pokeserver unclaim <번호>` 땅 주인 해제, `/pokeserver reload` 설정 다시 읽기
- 글꼴(4.9.0): 마인크래프트 기본 글꼴. 4.3.0~4.8.2의 Pretendard(TTF)는 Windows에서 로딩이 멈춰 되돌림 (`docs/UI정리.md`). 우리 화면·월드 글자 표시는 `pokeserver:galmuri` = `minecraft:default` 참조, 4.15.0부터 이 글꼴만 1.25배 (`FontScaleMixin`, `Theme.SCALE`). `pretendard.ttf`는 자원 jar 1.2.0에 남아 있지만 안 씀 (다음 자원 jar 때 지움)
- 관리자: `/function poke:admin/reset_me` 튜토리얼만 다시(보상은 다시 안 줌), `/function poke:admin/rebuild` 마을·NPC 다시 짓기
- **초기화**: OP만 `/초기화` = 맵까지 전부 (`Menu.wipeAll`이 서버 폴더에 `pokeserver-wipe.txt`를 남기고 서버를 끔 → 다음 시작 때 `Reset`이 월드를 `world-backup-...`으로 옮김, `start.bat`은 이 파일이 있으면 바로 다시 켬), `/초기화 닉네임` = 그 사람만 (도감 포함). 관리자 `/pokeserver reset <플레이어>`. 인벤토리·엔더 상자·돈·농장 땅·포켓몬(파티·PC)·스타팅 선택·배지·레벨 제한 진행을 모두 지우고 첫 튜토리얼부터 (기본 물품도 다시 받음). 도감 기록은 남음

## 친구와 같이 하기 (playit.gg 터널)

집 IP를 드러내거나 공유기 설정(포트포워딩)을 바꾸지 않고, 무료 터널 프로그램 **playit.gg**로 친구가 들어옵니다.
서버 설정(`server-ip=127.0.0.1`)은 그대로 둡니다 — playit이 이 PC 안에서 서버에 연결하기 때문.

**서버 PC (한 번만)**
1. https://playit.gg 가입 → **Download** → Windows용 설치 → 실행해서 로그인
2. playit 웹 화면 **Tunnels → Add Tunnel** → 종류 **Minecraft Java**, Local Address `127.0.0.1`, Local Port `25565` → 만들기
3. 받은 주소(예: `xxxx.joinmc.link`)를 친구에게 알려 줌. 서버를 켤 때 playit 프로그램도 켜져 있어야 함
4. 서버 콘솔에서 아무나 못 들어오게 화이트리스트:
   ```
   whitelist on
   whitelist add 내마인크래프트아이디
   whitelist add 친구마인크래프트아이디
   ```

**친구 PC**
1. 위 **클라이언트** 설치를 그대로 (Prism Launcher + packwiz 한 줄) → 모드·데이터팩이 서버와 자동으로 같아짐
2. 멀티플레이 → 서버 추가 → 주소에 playit 주소
3. 정품 계정이어야 접속됨 (서버가 정품 확인을 함)

## 모드 추가 (관리용)

```bash
cd pack && packwiz modrinth add <모드 이름> && packwiz refresh
```

- 클라이언트에도 까는 모드면 실제 클라이언트 mods 폴더로 `python3 tools/allowed_mods.py <폴더>`를 다시 돌려 `pack/config/pokeserver/mods.json`을 갱신 (안 하면 접속이 막힘).
- 다른 모드의 한국어(없거나 틀린 것)는 `mod/src/main/resources/assets/<모드id>/lang/ko_kr.json`에 넣으면 덮어씀 (지금: 확장 배틀 UI, Mega Showdown 이름 고침, Cobbreeding 4.12.0).
- 4.12.0 Cobbreeding(+Cloth Config): 목장 블록에서 포켓몬 알. 설정은 서버가 처음 켤 때 만드는 `config/cobbreeding/main.json` 기본값.
- 4.13.0 Only Bottle Caps(`obc`, 설정 라이브러리는 jar 안에 들어 있음): 은·금왕관. 낚시 보물 확률·교배 상속은 모드 기본값 그대로 (교배 상속 꺼짐).

## 테스트

`tests/all.sh` 하나로 두 테스트를 동시에 돌립니다 (약 1분 20초). 데이터팩이 바뀌지 않았으면 지어 둔 월드를 재사용합니다.

`tests/run.sh`는 데이터팩 테스트 전에 `tools/check_holes.py`로 건물 벽·바닥·지붕 빈칸도 검사합니다.

```bash
tests/run.sh
```

```bash
tests/mod-test.sh
```

- **농장 높이 제한**: 땅 y -65 ~ -49 (`Farms.MIN_Y/MAX_Y`). **오른쪽 위 알림 끔**: `ToastMixin` (채팅은 그대로).
- **새 월드 준비 중 접속**: 짓기 시작 때 `poke:state ready 0` → 처음 들어온 사람은 관전 모드로 대기(`join/wait`), 다 지으면 튜토리얼 방으로. 광장 지형 다듬기는 청크를 강제 로드로 다른 스레드에서 만들고 다 불러온 뒤 작업 (예전엔 메인 스레드에서 만들며 기다려 감시 장치가 서버를 끔).
