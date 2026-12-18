"""상점 목록 생성기 → pack/config/pokeserver/shop.json.  사용: python3 tools/build_shop.py

- 포켓몬 물품(Cobblemon·Mega Showdown)만 배지로 해금. 키우는 순서대로: 잡기·회복·기본 성장은 낮은 배지,
  실전용 희귀 물품(지닌 도구 상위·성격·개체값)은 높은 배지. 마인크래프트 물품(건축·농장·광물·도구)은 처음부터.
- 특수 기믹 물품은 그 기믹을 배틀에서 쓸 수 있게 되는 배지에 맞춰 풀림: Z크리스탈 2 (Z링), 메가스톤 4, 다이맥스 6, 테라 조각 8.
- 판매: 배지 해금 없이 전부 팔 수 있음. 판매가 = 구매가 ÷ 4 (사서 바로 되팔아 이득 보는 일 없음). 구매 0원 = 판매만.\n- 코블몬에서 얻을 수 있는 물품은 상점 목록에 없더라도 모두 '판매만'으로 들어감 (obtainable_missing·sell_rule, 새 분류 '기타').
- 가격 근거: 몬스터볼·회복약·진화의 돌·비타민은 원작(스칼렛·바이올렛) 상점 가격, 원작에서 BP 교환인 실전 도구는 희귀도에 맞춰 정함.
- 검사: 아이템 id가 실제로 있는지(모드 jar·마인크래프트 jar 언어 파일), 조합 재료보다 완성품이 싸지 않은지.
"""
import io, json, re, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
C, M, MS = 'cobblemon:', 'minecraft:', 'mega_showdown:'


def e(item, buy, badges=0, sell=None, daily=None):
    """daily: 매일 그중 몇 개만 살 수 있는 묶음 ('tm' 기술머신, 'gimmick' 특수 기믹 물품) — 판매는 늘 가능 (Shop.java가 날마다 고름)."""
    return {'item': item, 'buy': buy, 'sell': buy // 4 if sell is None else sell, **({'badges': badges} if badges else {}), **({'daily': daily} if daily else {})}


# 야생에서 얻을 수 있는 귀중품(메가스톤·Z크리스탈·다이버섯·진화의 돌)은 파는 값을 구매가의 1/20로 (평소 1/4). 야생에서 주워 팔아 큰돈 버는 것 막기
WILD_SELL = 20


def wild(item, buy, badges=0, daily=None):
    return e(item, buy, badges, sell=buy // WILD_SELL, daily=daily)


# 손으로 하는 작물 판매가: 4.14.0 2배 → 4.14.2 밀·당근·감자·비트 8원 (낚시 1시간과 밀 농사 1시간이 비슷하게)
CROP_SELL = {M + 'wheat': 8, M + 'carrot': 8, M + 'potato': 8, M + 'beetroot': 8, M + 'apple': 10, M + 'sweet_berries': 6}


def crop(item, buy):
    """작물: 판매가 = CROP_SELL."""
    return e(item, buy, sell=CROP_SELL[item])


def berry(item, buy, badges=0):
    """4.14.0 열매: 판매가 = 구매가 ÷ 8 (나무 한 그루가 25~30분마다 다시 열려, ÷ 4면 농사 수입이 작물의 수십 배였음)."""
    return e(item, buy, badges, sell=buy // 8)


def sell_only(item, sell):
    return {'item': item, 'buy': 0, 'sell': sell}


def ms_items():
    """Mega Showdown jar에서 메가스톤·Z크리스탈·테라 조각 목록."""
    jar = next((ROOT / 'tools/.jarcache').glob('mega_showdown-*.jar'))
    with zipfile.ZipFile(jar) as z:
        en = json.loads(z.read('assets/mega_showdown/lang/en_us.json'))
        zc = json.loads(z.read('data/mega_showdown/tags/item/z_crystal.json'))['values']
    ids = [k.split('.')[2] for k in en if k.startswith('item.mega_showdown.') and k.count('.') == 2]
    megas = sorted(i for i in ids if i.endswith('ite') or i[:-1].endswith('ite_') and i[-1] in 'xyz')   # 리자몽나이트 X·Y처럼 _x·_y로 끝나는 것도 (예전엔 빠졌음)
    return megas, [z.split(':')[1] for z in zc], sorted(i for i in ids if i.endswith('_tera_shard'))


TYPES = ['normal', 'fire', 'water', 'electric', 'grass', 'ice', 'fighting', 'poison', 'ground', 'flying', 'psychic', 'bug', 'rock',
         'ghost', 'dragon', 'dark', 'steel', 'fairy']
TYPE_Z = {'normalium_z', 'firium_z', 'waterium_z', 'electrium_z', 'grassium_z', 'icium_z', 'fightinium_z', 'poisonium_z', 'groundium_z',
          'flyinium_z', 'psychium_z', 'buginium_z', 'rockium_z', 'ghostium_z', 'dragonium_z', 'darkinium_z', 'steelium_z', 'fairium_z'}
LEGEND_MEGA = {'mewtwonite_x', 'mewtwonite_y', 'latiasite', 'latiosite', 'diancite', 'zygardite', 'darkranite', 'heatranite', 'magearnite', 'zeraorite'}


def categories():
    megas, zs, shards = ms_items()
    cats = base_categories(megas, zs, shards)
    have = {x['item'] for _, _, xs in cats for x in xs}
    extra = {}
    for i in obtainable_missing(have):
        cat, price = sell_rule(i)
        extra.setdefault(cat, []).append(sell_only(C + i, price))
    by = {n: xs for n, _, xs in cats}
    for cat, xs in extra.items():
        if cat in by: by[cat].extend(xs)                         # 기존 분류는 끝에 붙임 (앞쪽 순서가 안 바뀌게)
    cats = cats + [build_category()]   # '기타'(판매만 되는 코블몬 물품)는 2.6.0에서 뺌: 배지 8개여도 살 게 없는 분류
    cap_crafted(cats)
    round_prices(cats)
    return cats


COLORS = ['white', 'light_gray', 'gray', 'black', 'brown', 'red', 'orange', 'yellow', 'lime', 'green', 'cyan', 'light_blue', 'blue',
          'purple', 'magenta', 'pink']
WOODS = ['oak', 'spruce', 'birch', 'jungle', 'acacia', 'dark_oak', 'mangrove', 'cherry']


def build_category():
    """건축 블록 (생활 상인). 값은 재료 값 이상: 판자 = 원목 20 ÷ 4, 사암 = 모래 4개, 색 블록 = 기본 블록 + 염료 몫."""
    return ('건축', M + 'oak_planks', [
        *[e(M + w + '_log', 20) for w in WOODS],
        e(M + 'stone', 5), e(M + 'cobblestone', 3), e(M + 'smooth_stone', 8), e(M + 'stone_bricks', 8), e(M + 'deepslate', 5),
        e(M + 'sand', 3), e(M + 'gravel', 3), e(M + 'dirt', 2), e(M + 'grass_block', 5), e(M + 'clay_ball', 5), e(M + 'glass', 10),
        e(M + 'bricks', 20), e(M + 'white_concrete', 15), e(M + 'terracotta', 12), e(M + 'white_wool', 15), e(M + 'quartz_block', 200),
        *[e(M + w + '_planks', 5) for w in WOODS], e(M + 'bamboo_planks', 5),
        *[e(M + s, 6) for s in ('andesite', 'diorite', 'granite', 'polished_andesite', 'polished_diorite', 'polished_granite',
                                'cobbled_deepslate', 'polished_deepslate', 'deepslate_bricks', 'deepslate_tiles', 'tuff', 'polished_tuff',
                                'tuff_bricks', 'calcite')],
        *[e(M + s, 10) for s in ('mossy_cobblestone', 'mossy_stone_bricks', 'cracked_stone_bricks', 'chiseled_stone_bricks')],
        e(M + 'red_sand', 3), *[e(M + s, 15) for s in ('sandstone', 'cut_sandstone', 'smooth_sandstone', 'red_sandstone',
                                                         'cut_red_sandstone', 'smooth_red_sandstone')],
        e(M + 'packed_mud', 8), e(M + 'mud_bricks', 8), e(M + 'moss_block', 10), e(M + 'snow_block', 5), e(M + 'hay_block', 200, sell=80),   # 4.14.2 밀 9개(72원)보다 비싸게
        e(M + 'glass_pane', 4),
        *[e(M + s, 200) for s in ('quartz_bricks', 'quartz_pillar', 'smooth_quartz', 'chiseled_quartz_block')],
        e(M + 'prismarine', 30), e(M + 'prismarine_bricks', 60), e(M + 'dark_prismarine', 60),
        e(M + 'copper_block', 300, sell=50), e(M + 'cut_copper', 300, sell=20),   # 4.14.2 구리 블록 1개 → 깎인 구리 4개라 낮게   # 4.14.0 구리 5원 × 9 + 조금
        *[e(M + c + '_concrete', 15) for c in COLORS if c != 'white'],
        *[e(M + c + '_wool', 15) for c in COLORS if c != 'white'],
        *[e(M + c + '_terracotta', 15) for c in COLORS],
        *[e(M + c + '_stained_glass', 15) for c in COLORS]])


TM_SELL = 2000     # 기술머신 판매가 (구매가의 1/5)
TM_PRICE = 10000   # 기술머신 1장 (배지 없이). 원작 상점 기술머신 값(썬·문 포켓몬센터 10,000~30,000)의 기본값, 몬스터볼 200원 기준을 원작과 같게 맞춘 이 서버 물가에 그대로


def tm_moves():
    """코블몬 기술머신이 있는 기술 이름 (data/cobblemon/tms/*.json)."""
    jar = next((ROOT / 'tools/.jarcache').glob('Cobblemon-*.jar'))
    with zipfile.ZipFile(jar) as z:
        return sorted(f.split('/')[-1][:-5] for f in z.namelist() if f.startswith('data/cobblemon/tms/') and f.endswith('.json'))



def move_power():
    """4.30.2 기술 이름 → (분류, 위력) (코블몬 안 쇼다운 data/moves.js). 변화기는 ('Status', 0), 위력이 상황마다 바뀌는 기술은 위력 0."""
    jar = next((ROOT / 'tools/.jarcache').glob('Cobblemon-*.jar'))
    with zipfile.ZipFile(jar) as z, zipfile.ZipFile(io.BytesIO(z.read('data/cobblemon/showdown.zip'))) as sd:
        txt = sd.read('data/moves.js').decode()
    out = {}
    for m in re.finditer(r'\n  (\w+): \{\n(.*?)\n  \}', txt, re.S):
        bp, cat = re.search(r'\n    basePower: (\d+)', m.group(2)), re.search(r'\n    category: "(\w+)"', m.group(2))
        out[m.group(1)] = (cat.group(1) if cat else 'Status', int(bp.group(1)) if bp else 0)
    return out


# 카지노 기술머신 값 (코인, 1코인 = 100원): 위력 등급별. 변화기·위력이 바뀌는 기술은 2등급
TM_TIERS = [(120, 1000), (100, 700), (80, 500), (60, 400), (1, 300)]   # (이 위력 이상, 코인) — 가장 낮은 것 3만 원


def tm_coin(move, power):
    cat, bp = power[move]
    if cat == 'Status' or bp == 0:
        return 400
    return next(c for lo, c in TM_TIERS if bp >= lo)

# 4. 농장 물품으로 만든 것 (판매만): 결과 1개(쿠키는 8개 중 1개)를 만드는 재료. 우유·그릇처럼 값이 없는 재료도 종류에는 셈
CRAFTED = {
    M + 'bread': {M + 'wheat': 3}, M + 'cookie': {M + 'wheat': 2 / 8, M + 'cocoa_beans': 1 / 8},
    M + 'cake': {M + 'wheat': 3, M + 'sugar': 2, M + 'egg': 1, M + 'milk_bucket': 3}, M + 'pumpkin_pie': {M + 'pumpkin': 1, M + 'sugar': 1, M + 'egg': 1},
    M + 'sugar': {M + 'sugar_cane': 1}, M + 'baked_potato': {M + 'potato': 1}, M + 'beetroot_soup': {M + 'beetroot': 6, M + 'bowl': 1},
    M + 'golden_carrot': {M + 'carrot': 1, M + 'gold_nugget': 8}, M + 'golden_apple': {M + 'apple': 1, M + 'gold_ingot': 8},
    M + 'melon': {M + 'melon_slice': 9},
}
# 판매가 = 재료 판매가 합 × (1.1 + 0.15 × (재료 종류 - 1)), 올림: 재료 1종 +10%, 2종 +25%, 3종 +40%, 4종 +55%
#   (재료가 단순하면 그냥 파는 것과 큰 차이 없고, 여러 가지를 모아 만들수록 더 받음)
# 4.14.0 작물 판매가 2배 (구매가 ÷ 4 × CROP_X): 열매 농사와 차이를 줄임
CROP_X = 2
# 값은 상점 줄의 판매가와 같아야 함 (crop(): 구매가 ÷ 4 × CROP_X를 10원 단위 반올림, 사과 14 → 10)
# 4.14.1 옵저버·피스톤으로 24시간 자동 농장이 되는 사탕수수·호박·수박·코코아는 올리지 않음 (구매가 ÷ 4 그대로)
BASE_SELL = {M + 'wheat': 8, M + 'cocoa_beans': 5, M + 'egg': 2, M + 'pumpkin': 15, M + 'sugar_cane': 7,
             M + 'potato': 8, M + 'beetroot': 8, M + 'carrot': 8, M + 'gold_nugget': 60 / 9, M + 'apple': 10,
             M + 'gold_ingot': 60, M + 'melon_slice': 2}


def crafted_sell():
    import math
    sell = dict(BASE_SELL)
    out = {}
    for item in (M + 'sugar',) + tuple(k for k in CRAFTED if k != M + 'sugar'):   # 설탕 값이 케이크·파이 재료라 먼저
        mats = CRAFTED[item]
        cost = sum(sell.get(m, 0) * n for m, n in mats.items())
        out[item] = sell[item] = math.ceil(cost * (1.1 + 0.15 * (len(mats) - 1)))
    return {k[len(M):]: v for k, v in out.items()}


CRAFTED_SELL = crafted_sell()
# 5. 광물 블록 판매가: 재료 9개 판매가 합 + 약 10%
MINERAL_BLOCKS = {'coal_block': 70, 'iron_block': 300, 'gold_block': 600, 'redstone_block': 70, 'lapis_block': 110, 'emerald_block': 1000,
                  'diamond_block': 3000, 'netherite_block': 50000, 'amethyst_block': 45}
MINERAL_OF = {'coal_block': ('coal', 9), 'iron_block': ('iron_ingot', 9), 'gold_block': ('gold_ingot', 9), 'redstone_block': ('redstone', 9),
              'lapis_block': ('lapis_lazuli', 9), 'emerald_block': ('emerald', 9), 'diamond_block': ('diamond', 9),
              'netherite_block': ('netherite_ingot', 9), 'amethyst_block': ('amethyst_shard', 4)}


def base_categories(megas, zs, shards):
    return [
        ('볼', C + 'poke_ball', [   # ── 코블몬 상인 ──
            e(C + 'poke_ball', 200), e(C + 'premier_ball', 300), e(C + 'heal_ball', 300),
            e(C + 'great_ball', 600, 1), e(C + 'nest_ball', 1000, 1), e(C + 'net_ball', 1000, 1),
            e(C + 'dive_ball', 1000, 2), e(C + 'repeat_ball', 1000, 2), e(C + 'ultra_ball', 800, 3), e(C + 'dusk_ball', 1000, 3),
            e(C + 'luxury_ball', 1000, 4), *[e(C + b, 1000, 5) for b in ('level_ball', 'lure_ball', 'heavy_ball', 'moon_ball', 'love_ball', 'friend_ball', 'fast_ball')],
            e(C + 'timer_ball', 1500, 8), e(C + 'quick_ball', 1500, 8),
            e(C + 'master_ball', 3000000, 9, sell=0),   # 4.23.0 사천왕 클리어 뒤에만 삼, 되팔 수 없음 (사천왕 보상으로도 1개)
            e(C + 'poke_rod', 500), e(C + 'pokerod_smithing_template', 2000, sell=200)]),   # 포켓몬은 코블몬 낚싯대로만 낚임. 형판 + 낚싯대 + 볼 → 그 볼 낚싯대
        ('회복', C + 'potion', [
            e(C + 'potion', 200), e(C + 'antidote', 100), e(C + 'awakening', 100), e(C + 'ice_heal', 100),
            e(C + 'paralyze_heal', 300), e(C + 'burn_heal', 300), e(C + 'super_potion', 700, 1),
            e(C + 'revive', 2000, 2), e(C + 'full_heal', 400, 2), e(C + 'hyper_potion', 1500, 3), e(C + 'ether', 1200, 3),
            e(C + 'elixir', 3000, 4), e(C + 'max_potion', 2500, 5), e(C + 'max_ether', 2000, 5), e(C + 'full_restore', 3000, 6),
            e(C + 'max_revive', 4000, 7), e(C + 'max_elixir', 4500, 7)]),
        ('성장', C + 'exp_candy_m', [
            e(C + 'exp_candy_xs', 300), e(C + 'exp_candy_s', 800), e(C + 'everstone', 1000), e(C + 'exp_candy_m', 1500, 1), e(C + 'exp_share', 8000, 1),
            *[wild(C + s, 3000, 1) for s in ('fire_stone', 'water_stone', 'thunder_stone', 'leaf_stone')],
            wild(C + 'moon_stone', 3000, 2), e(C + 'blank_tm', 1000, 2), e(C + 'tm_machine', 5000, 2),
            *[wild(C + s, 3000, 3) for s in ('sun_stone', 'shiny_stone', 'dusk_stone', 'dawn_stone', 'ice_stone')],
            e(C + 'exp_candy_l', 3000, 3), e(C + 'lucky_egg', 10000, 4),
            *[e(C + s, 5000, 4) for s in ('link_cable', 'metal_coat', 'kings_rock', 'dragon_scale', 'upgrade', 'dubious_disc', 'protector',
                                          'electirizer', 'magmarizer', 'reaper_cloth', 'prism_scale', 'razor_claw', 'razor_fang',
                                          'deep_sea_tooth', 'deep_sea_scale', 'sachet', 'whipped_dream', 'metal_alloy')],
            e(C + 'exp_candy_xl', 6000, 5), e(C + 'rare_candy', 12000, 6), e(C + 'pp_up', 9800, 3), e(C + 'pp_max', 20000, 7)]),
        ('기술머신', C + 'technical_machine', [   # 7. 코블몬 기술머신 전부 중 마인크래프트 하루마다 10개만 (4.26.0, 덜 뜬 것일수록 잘 뜸), 배지 없이. 팔기는 언제나 (기술까지 같은 것만, Shop.matches)
            e(C + 'technical_machine#' + m, TM_PRICE, sell=TM_SELL, daily='tm') for m in tm_moves()]),
        ('도구', C + 'leftovers', [
            # 배지 1: 배틀용 열매 (지니면 알아서 먹음)
            *[berry(C + b + '_berry', 200, 1) for b in ('oran', 'cheri', 'chesto', 'pecha', 'rawst', 'aspear', 'persim')],
            berry(C + 'sitrus_berry', 500, 2), berry(C + 'lum_berry', 800, 3), berry(C + 'leppa_berry', 500, 3),
            # 배지 2: 타입 강화 도구 (원작 상점 판매), 3~4: 날씨 바위·허브 등 보조, 5: 실전 기본, 6: 구애 시리즈·생명의구슬
            *[e(C + i, 3000, 2) for i in ('charcoal_stick', 'mystic_water', 'magnet', 'miracle_seed', 'never_melt_ice', 'black_belt',
                                          'poison_barb', 'soft_sand', 'sharp_beak', 'twisted_spoon', 'silver_powder', 'hard_stone',
                                          'spell_tag', 'dragon_fang', 'black_glasses', 'silk_scarf', 'fairy_feather')],
            e(C + 'quick_claw', 4000, 3), e(C + 'scope_lens', 4000, 3), e(C + 'shell_bell', 4000, 3), e(C + 'white_herb', 4000, 3),
            e(C + 'mental_herb', 4000, 3), e(C + 'power_herb', 4000, 3), e(C + 'wide_lens', 4000, 3), e(C + 'zoom_lens', 4000, 3),
            *[e(C + i, 8000, 4) for i in ('heat_rock', 'damp_rock', 'icy_rock', 'smooth_rock', 'light_clay', 'focus_band', 'muscle_band',
                                          'wise_glasses', 'expert_belt', 'toxic_orb', 'flame_orb', 'binding_band', 'grip_claw', 'eject_button',
                                          'red_card', 'throat_spray', 'blunder_policy', 'room_service', 'terrain_extender', 'loaded_dice')],
            *[e(C + i, 15000, 5) for i in ('leftovers', 'black_sludge', 'rocky_helmet', 'focus_sash', 'eviolite', 'assault_vest',
                                           'heavy_duty_boots', 'weakness_policy', 'covert_cloak', 'clear_amulet', 'safety_goggles',
                                           'protective_pads', 'utility_umbrella', 'punching_glove', 'air_balloon')],
            *[e(C + i, 25000, 6) for i in ('choice_band', 'choice_specs', 'choice_scarf', 'life_orb')],
            *[e(C + t + '_gem', 1500, 2, sell=20) for t in TYPES]]),   # 타입 주얼 (포켓몬 지닌 도구). 4.22.1 배지 2부터 1,500원
        ('능력치', C + 'modest_mint', [
            # 노력치: 날개(+1) 배지 2, 비타민(+10)·내리는 열매(-10) 배지 3, 경단(+10)·리셋 경단 배지 4
            *[e(C + f + '_feather', 300, 2) for f in ('health', 'muscle', 'resist', 'genius', 'clever', 'swift')],
            *[e(C + v, 10000, 3) for v in ('hp_up', 'protein', 'iron', 'calcium', 'zinc', 'carbos')],
            *[berry(C + b + '_berry', 1000, 3) for b in ('pomeg', 'kelpsy', 'qualot', 'hondew', 'grepa', 'tamato')],
            *[e(C + f + '_mochi', 5000, 4) for f in ('health', 'muscle', 'resist', 'genius', 'clever', 'swift')], e(C + 'fresh_start_mochi', 8000, 4),
            *[e(C + p, 3000, 4) for p in ('power_weight', 'power_bracer', 'power_belt', 'power_lens', 'power_band', 'power_anklet')],
            e(C + 'ability_capsule', 10000, 5),
            *[e(C + n + '_mint', 20000, 6, sell=100) for n in ('lonely', 'adamant', 'naughty', 'brave', 'bold', 'impish', 'lax', 'relaxed', 'modest',
                                                     'mild', 'rash', 'quiet', 'calm', 'gentle', 'careful', 'sassy', 'timid', 'hasty', 'jolly',
                                                     'naive', 'serious')],
            # 개체값 사탕 (Cobblemon 1.8 하이퍼 트레이닝: 그 능력 개체값 +1 / 내림 사탕은 -1)
            *[e(C + c + '_candy', 5000, 7) for c in ('health', 'mighty', 'tough', 'smart', 'courage', 'quick')],
            *[e(C + c + '_candy', 1000, 7) for c in ('sickly', 'weak', 'brittle', 'numb', 'coward', 'slow')],
            e(C + 'ability_patch', 50000, 8),
            # 4.13.0 왕관 (Only Bottle Caps): 개체값 사탕(+1, 5,000원)으로 평균 16칸 올리는 값(약 80,000원)보다 싸게, 특성패치(50,000원)보다 조금 아래.
            # 금왕관은 은왕관 6개(6칸 모두 31) 값의 2/3. 4.14.0 파는 값 은 3,000·금 12,000: 낚시 보물(은 약 70번·금 약 270번에 1개)이 뜨면 확실한 보상,
            # 낚시 1시간이 밀 농사 1시간과 비슷 (금은 은보다 약 4배 드물어 값도 4배)
            *[e('obc:bottle_cap_' + s, 40000, 8, sell=3000) for s in ('hp', 'attack', 'defence', 'special_attack', 'special_defence', 'speed')],
            e('obc:bottle_cap_gold', 160000, 8, sell=12000),
            sell_only('obc:bottle_cap', 3000)]),   # 낚시로 나오는 은왕관 (민트 잎 8개로 능력치 왕관이 됨)
        ('기믹', MS + 'mega_bracelet', [   # 4.25.0 늘 4배 값에 삼, 지금 값의 하루 5개는 '오늘의 상점'으로 (today_shop)
            *[wild(MS + z, 10000 if z in TYPE_Z else 15000, 2, daily='gimmick') for z in zs],
            *[wild(MS + m, 50000 if m in LEGEND_MEGA else 30000, 4, daily='gimmick') for m in megas],
            e(MS + 'dynamax_candy', 3000, 6, daily='gimmick'), wild(MS + 'max_mushroom', 10000, 6),   # 4.18.5 다이버섯은 하루 목록과 상관없이 늘 삼
            *[e(MS + s, 500, 8, daily='gimmick') for s in shards]]),
        # 4.18.0 전설 도구 (폼 체인지·전용 도구): 사천왕을 모두 이긴 뒤에만 삼 (badges 9 = 사천왕 클리어, Shop.level). 파는 값은 야생 물품처럼 1/20
        ('전설', MS + 'red_orb', [
            *[wild(MS + t + '_plate', 30000, 9) for t in ('flame', 'splash', 'zap', 'meadow', 'icicle', 'fist', 'toxic', 'earth', 'sky',
                                                         'mind', 'insect', 'stone', 'spooky', 'draco', 'dread', 'iron', 'pixie', 'legend')],
            *[wild(MS + t + '_memory', 20000, 9) for t in TYPES if t != 'normal'],
            *[wild(MS + d + '_drive', 20000, 9) for d in ('burn', 'chill', 'douse', 'shock')],
            *[wild(MS + o, 50000, 9) for o in ('adamant_orb', 'lustrous_orb', 'griseous_orb', 'hearthflame_mask', 'wellspring_mask', 'cornerstone_mask')],
            *[wild(MS + o, 100000, 9) for o in ('red_orb', 'blue_orb', 'adamant_crystal', 'lustrous_globe', 'griseous_core', 'rusted_sword',
                                                'rusted_shield', 'prison_bottle', 'reveal_glass', 'dna_splicer', 'n_solarizer', 'n_lunarizer', 'reins_of_unity')],
            # 4.18.3 지가르데: 큐브에 셀·코어를 모아 지가르데 머신에 넣으면 지가르데 조립 (셀 9+코어 1 = 10%, 셀 49+코어 1 = 50%, 셀 95+코어 5 = 스웜체인지)
            # → 10% 한 마리 = 9×5,000 + 50,000 = 95,000원 (큰금강옥 등 상위 전설 도구 100,000원과 비슷). 큐브는 네더라이트(20,000원)로 만들어 그보다 조금 비싸게
            wild(MS + 'zygarde_cell', 5000, 9), wild(MS + 'zygarde_core', 50000, 9), e(MS + 'zygarde_cube', 25000, 9)]),

        ('작물', M + 'wheat', [   # ── 마인크래프트 상인 ── (판매 분류: 작물 / 광물 / 건축 / 잡화)
            # 씨앗은 사기만 (판매 목록에서 뺌, 당근·감자처럼 작물 자체가 심는 것은 그대로)
            e('pokeserver:farm_deed', 50000, sell=0), e(M + 'wheat_seeds', 10, sell=0), crop(M + 'carrot', 20), crop(M + 'potato', 20),
            e(M + 'beetroot_seeds', 10, sell=0), e(M + 'pumpkin_seeds', 30, sell=0), e(M + 'melon_seeds', 30, sell=0), e(M + 'sugar_cane', 30), e(M + 'bone_meal', 15),
            crop(M + 'wheat', 20), e(M + 'pumpkin', 60), e(M + 'melon_slice', 10), crop(M + 'beetroot', 20), crop(M + 'apple', 30),
            e(M + 'cocoa_beans', 20), crop(M + 'sweet_berries', 15),
            # 4. 농장 물품으로 만든 것 (판매만): 재료를 그냥 파는 것보다 비싸게, 재료를 사서 만들어 팔면 손해 (CRAFTED 검사)
            *[sell_only(M + i, p) for i, p in CRAFTED_SELL.items()],
            *[sell_only(C + c + '_apricorn', 8) for c in ('red', 'yellow', 'green', 'blue', 'pink', 'black', 'white')],
            sell_only(M + 'egg', 2), sell_only(M + 'honeycomb', 10), sell_only(M + 'honey_bottle', 15)]),
        ('광물', M + 'diamond', [
            e(M + 'coal', 30), e(M + 'copper_ingot', 25, sell=5), e(M + 'iron_ingot', 120), e(M + 'gold_ingot', 240), e(M + 'redstone', 30),
            e(M + 'lapis_lazuli', 45), e(M + 'quartz', 45), e(M + 'emerald', 400), e(M + 'diamond', 1200), e(M + 'netherite_ingot', 20000),
            sell_only(M + 'amethyst_shard', 10),   # 광물 원석(raw_*)은 판매 안 함 (녹여서 주괴로)
            sell_only(M + 'iron_nugget', 3), sell_only(M + 'gold_nugget', 6), sell_only(M + 'obsidian', 20), sell_only(M + 'flint', 2),
            # 5. 광물 블록 (판매만): 재료 9개(자수정은 4개)를 따로 파는 것보다 조금 비싸게
            *[sell_only(M + b, p) for b, p in MINERAL_BLOCKS.items()]]),
        ('잡화', M + 'bucket', [   # 도구는 사기만 (판매 목록에서 뺌). 철 곡괭이는 튜토리얼 기본 물품이라 철 도구(곡괭이·도끼·삽·괭이)는 상점에 없음
            *[e(M + i, p, sell=0) for i, p in (('shears', 300), ('fishing_rod', 150), ('bucket', 400))],
            # 4.18.7 셜커 상자: 인벤토리를 늘리는 유일한 방법 (셜커·엔더맨·블레이즈를 막아 껍데기·엔더 상자를 못 만듦). 관장 1~2번 상금쯤, 배지 없이 누구나
            e(M + 'shulker_box', 10000),
            # 4.18.7 위더 장미: 영원의 꽃 플라엣테 출현 조건(근처에 심기)·시든 왕관 재료. 위더 스켈레톤을 막아 다른 길이 없음. 플라엣테(Lv 40~60)를 잡을 때쯤인 배지 4개
            e(M + 'wither_rose', 4000, 4),
            # 4.24.0 블레이즈 가루: 화염구슬·마그마부스터 등 재료. 블레이즈를 막아 막대(판매만)로밖에 못 얻음. 판매가는 재료 값(MAT_VALUE)과 같게
            e(M + 'blaze_powder', 100, sell=20),
            # 7. 나무·돌·석탄 같은 기본 재료로 바로 만드는 생활용 설치물(문·사다리·제작대·화로·횃불·랜턴·상자·책장)은 상점에서 뺌
            *[sell_only(M + i, p) for i, p in (('rotten_flesh', 2), ('bone', 5), ('string', 5), ('spider_eye', 5), ('gunpowder', 10),
                                               ('ender_pearl', 30), ('slime_ball', 10), ('leather', 10), ('feather', 3), ('ink_sac', 5),
                                               ('blaze_rod', 30), ('ghast_tear', 50), ('phantom_membrane', 20), ('prismarine_shard', 5),
                                               ('rabbit_hide', 3), ('arrow', 1))],
            *[sell_only(M + i, p) for i, p in (('beef', 6), ('porkchop', 6), ('chicken', 5), ('mutton', 5))]]),
        ('낚시', M + 'cod', [   # 3.4.0: 낚싯대로 낚은 물고기 (판매만)
            # 4.14.0 2배 (10원 단위): 날것 10·20·20·20, 구운 것은 날것보다 한 단위 위
            *[sell_only(M + i, p) for i, p in (('cod', 10), ('salmon', 20), ('tropical_fish', 20), ('pufferfish', 20),
                                               ('cooked_cod', 20), ('cooked_salmon', 30))]]),   # 4.8.0 구운 생선도 (바닐라 물고기는 날것 4종 + 구운 것 2종이 전부)
    ]


# ── 판매만: 코블몬에서 얻을 수 있는데 위 목록에 없는 물품 전부 (배지 해금 없음, 구매 불가) ──
# 얻는 길 = 코블몬 jar의 조합법 결과·전리품 표·포켓몬 드롭에 나오는 것. 아래 NOT_OBTAINABLE은 이벤트·크리에이티브 전용이라 뺌.
NOT_OBTAINABLE = {'cherish_ball', 'ancient_origin_ball', 'npc_editor', 'habitat_block', 'gimmighoul_chest', 'lectern'}
HELD = {'ability_shield', 'absorb_bulb', 'big_root', 'bright_powder', 'cell_battery', 'cleanse_tag', 'destiny_knot', 'eject_pack',
        'float_stone', 'iron_ball', 'lagging_tail', 'light_ball', 'luminous_moss', 'metal_powder', 'metronome', 'mirror_herb',
        'quick_powder', 'shed_shell', 'smoke_ball', 'soothe_bell', 'sticky_barb', 'electric_seed', 'grassy_seed', 'misty_seed',
        'psychic_seed', 'oval_stone', 'black_augurite', 'galarica_cuff', 'galarica_wreath', 'auspicious_armor', 'malicious_armor',
        'scroll_of_darkness', 'scroll_of_waters', 'sweet_apple', 'tart_apple', 'syrupy_apple', 'shell_helmet',
        'masterpiece_teacup', 'unremarkable_teacup', 'cracked_pot', 'chipped_pot'}
RARE_BERRY = {'enigma', 'micle', 'custap', 'jaboca', 'rowap', 'kee', 'maranga', 'starf', 'lansat', 'liechi', 'ganlon', 'salac', 'petaya', 'apicot'}


def obtainable_missing(have):
    """코블몬 물품 중 상점에 없고 생존에서 얻을 수 있는 것 (id 목록)."""
    import re
    jar = next((ROOT / 'tools/.jarcache').glob('Cobblemon-*.jar'))
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        en = json.loads(z.read('assets/cobblemon/lang/en_us.json'))
        models = {f.split('/')[-1][:-5] for f in names if f.startswith('assets/cobblemon/models/item/')}
        ids = sorted({k.split('.')[2] for k in en if re.match(r'^(item|block)\.cobblemon\.[a-z0-9_]+$', k)} & models)
    return [i for i in ids if C + i not in have and i not in NOT_OBTAINABLE]


def sell_rule(i):
    """(분류, 판매가). 원칙: 같은 계열의 상점 판매가(구매가÷4)에 맞추고, 상점에서 살 수 있는 재료로 만드는 것은 재료값보다 싸게."""
    if i in HELD: return '도구', 1000                            # 쇠구슬·전기구슬처럼 이름이 _ball이어도 지닌 도구
    if i.endswith('_ball'): return '볼', 50 if i.startswith('ancient_') else 200
    if i.startswith(('x_', 'dire_hit', 'guard_spec')) or i in ('heal_powder', 'energy_root', 'revival_herb', 'remedy', 'fine_remedy',
                                                               'superb_remedy', 'medicinal_brew', 'berry_juice', 'moomoo_milk'):
        return '회복', 100
    if i.endswith('_berry'): return '도구', 50 if i[:-6] in RARE_BERRY else 15   # 4.14.0 열매 판매가 절반, 4.14.2 가장 싼 열매 41종은 15원
    stone = next((st for st in ('fire', 'water', 'thunder', 'leaf', 'moon', 'sun', 'shiny', 'dusk', 'dawn', 'ice') if f'{st}_stone' in i), None)
    if stone and i.endswith('_ore'): return '성장', 3000 // WILD_SELL     # 캐면 돌 1개
    if stone and i.endswith('_block'): return '성장', 9 * 3000 // WILD_SELL   # 진화의 돌 9개
    if i.endswith('_mint_leaf'): return '성장', 20                 # 야생에 저절로 나고 농장에서 씨앗째 계속 자람 (흔한 열매와 같은 값)
    if 'fossil' in i and i != 'fossil_analyzer': return '기타', 300
    if i == 'relic_coin': return '기타', 100
    if i == 'relic_coin_pouch': return '기타', 900
    if i == 'relic_coin_sack': return '기타', 8100
    if i.endswith('_gem_block'): return '기타', 180              # 타입 보석 9개 (보석 판매가 20 × 9)
    if i.endswith(('_gem_cluster', '_gem_bud')) or 'tumblestone_cluster' in i: return '기타', 40
    if i.endswith(('_sherd', '_plaque', '_smithing_template')) or i.startswith('pokedex_'): return '기타', 50
    if i in ('pc', 'healing_machine', 'monitor', 'damaged_monitor', 'display_case', 'fossil_analyzer', 'restoration_tank', 'pasture',
             'disc_shelf', 'technical_machine', 'ring_target') or i.startswith(('campfire_pot_', 'gilded_chest')) \
            or i.endswith('_gilded_chest'):
        return '기타', 50
    if i.endswith(('_seed', '_seeds')) or 'mulch' in i or i.startswith(('apricorn_', 'saccharine_', 'stripped_')) \
            or 'tumblestone' in i or i.startswith('tatami'):
        return '기타', 5
    return '기타', 10                                            # 요리·사탕·차·식물 등 (상점 재료로 만들 수 있어도 손해 안 보게 낮게)


# 조합 재료 (상점에 있는 것만): 완성품 구매가 ≥ 재료 구매가 합
RECIPES = {
    M + 'bucket': {M + 'iron_ingot': 3}, M + 'shears': {M + 'iron_ingot': 2},
    M + 'quartz_block': {M + 'quartz': 4},
    M + 'smooth_stone': {M + 'stone': 1}, M + 'stone': {M + 'cobblestone': 1}, M + 'stone_bricks': {M + 'stone': 1},
    M + 'bricks': {M + 'clay_ball': 4}, M + 'glass': {M + 'sand': 1},
    M + 'oak_planks': {M + 'oak_log': 0.25}, M + 'sandstone': {M + 'sand': 4}, M + 'red_sandstone': {M + 'red_sand': 4},
    M + 'glass_pane': {M + 'glass': 6 / 16}, M + 'hay_block': {M + 'wheat': 9}, M + 'copper_block': {M + 'copper_ingot': 9},
    M + 'quartz_bricks': {M + 'quartz_block': 1}, M + 'red_stained_glass': {M + 'glass': 1}, M + 'red_terracotta': {M + 'terracotta': 1},
    M + 'mossy_cobblestone': {M + 'cobblestone': 1}, M + 'cracked_stone_bricks': {M + 'stone_bricks': 1},
    C + 'poke_rod': {M + 'fishing_rod': 1, C + 'poke_ball': 1},
}


# 4.14.0 제작품 판매가 상한 = 재료 값 합 × CRAFT_X (코블몬·Mega Showdown 조합법). 판매가를 일괄 "구매가 ÷ 4"로 정해서,
# 싼 재료로 만들어 비싸게 파는 길이 있었음 (예: 딱딱한돌 750원, 엘릭서 750원). 재료 값 = 상점 판매가, 상점에 없으면 아래 입수 난이도 값.
CRAFT_X = 3
# 상점에서 안 파는 재료의 값 (이 서버 기준 입수 난이도). 몬스터·동물이 없어 몹 전리품은 포켓몬 전리품으로만, 위더·드래곤 없음
MAT_VALUE = {
    M + 'glass_bottle': 2, M + 'potion': 2, M + 'bowl': 1, M + 'stick': 1, M + 'charcoal': 5, M + 'dried_kelp': 2, M + 'glow_lichen': 2,
    M + 'pink_petals': 2, M + 'glow_berries': 3, M + 'wheat_seeds': 1, M + 'oak_button': 1, M + 'red_dye': 3, M + 'chiseled_sandstone': 15,
    M + 'dripstone_block': 5, M + 'ice': 5, M + 'packed_ice': 20, M + 'blue_ice': 60, M + 'magma_block': 10, M + 'sculk': 10,
    M + 'tinted_glass': 45, M + 'sea_lantern': 50, M + 'note_block': 10, M + 'redstone_lamp': 40, M + 'piston': 40,
    M + 'iron_trapdoor': 120, M + 'minecart': 150, M + 'shield': 40, M + 'iron_helmet': 150, M + 'golden_helmet': 300,
    M + 'leather_boots': 40, M + 'leather_chestplate': 80, M + 'glowstone_dust': 10, M + 'brick': 5, M + 'milk_bucket': 50,
    # 몹 전리품 (포켓몬에게서만): 상점 판매가보다 얻기 어려움
    M + 'blaze_powder': 20, M + 'fermented_spider_eye': 15, M + 'rabbit_foot': 50, M + 'turtle_scute': 50, M + 'armadillo_scute': 50,
    M + 'glow_ink_sac': 30, M + 'nautilus_shell': 100, M + 'shulker_shell': 300, M + 'echo_shard': 200, M + 'dragon_breath': 1000,
    M + 'nether_star': 20000,
    # 코블몬 재료 (야생에서 캐거나 줍는 것)
    C + 'tumblestone': 10, C + 'sky_tumblestone': 10, C + 'black_tumblestone': 10, C + 'pep_up_flower': 10, C + 'galarica_nuts': 20,
    C + 'hearty_grains': 5, C + 'vivichoke': 10, C + 'medicinal_leek': 5,
}
# 공용 태그 → 대표 물품 (태그 안에서 가장 싼 것)
TAG_ITEM = {
    'c:ingots/iron': M + 'iron_ingot', 'c:ingots/gold': M + 'gold_ingot', 'c:ingots/copper': M + 'copper_ingot', 'c:ingots/netherite': M + 'netherite_ingot',
    'minecraft:wool': M + 'white_wool', 'c:concretes': M + 'white_concrete', 'c:strings': M + 'string', 'c:gems/diamond': M + 'diamond',
    'c:gems/amethyst': M + 'amethyst_shard', 'c:gems/quartz': M + 'quartz', 'c:gems/lapis': M + 'lapis_lazuli', 'c:gems/prismarine': M + 'prismarine_shard',
    'c:dusts/redstone': M + 'redstone', 'c:dusts/glowstone': M + 'glowstone_dust', 'c:leathers': M + 'leather', 'c:slime_balls': M + 'slime_ball',
    'c:bones': M + 'bone', 'c:feathers': M + 'feather', 'c:rods/blaze': M + 'blaze_rod', 'c:gunpowders': M + 'gunpowder', 'c:nuggets/gold': M + 'gold_nugget',
    'c:nuggets/iron': M + 'iron_nugget', 'c:seeds': M + 'wheat_seeds', 'c:raw_materials/gold': M + 'gold_ingot', 'c:bricks/normal': M + 'brick',
    'c:drinks/milk': M + 'milk_bucket', 'c:storage_blocks/iron': M + 'iron_block', 'c:dyes/red': M + 'red_dye', 'c:buckets/empty': M + 'bucket',
    'c:fertilizers': M + 'bone_meal', 'c:tools/shield': M + 'shield', 'minecraft:buttons': M + 'oak_button',
}


def today_shop(cats):
    """4.25.0 daily='gimmick' 물품: '기믹'에서는 늘 4배 값에 삼 (판매가 그대로), 지금 값으로는 '오늘의 상점'에서 하루 5개만 (팔기는 '기믹'에서).
    check() 뒤에 부름: 같은 물품이 두 분류에 있어 check의 중복·판매가 계산에서 빼야 함."""
    i = next(k for k, (n, _, _) in enumerate(cats) if n == '기믹')
    xs = cats[i][2]
    today = [{**x, 'sell': 0} for x in xs if x.get('daily') == 'gimmick']
    cats[i] = ('기믹', cats[i][1], [{k: v for k, v in x.items() if k != 'daily'} | {'buy': x['buy'] * 4} if x.get('daily') == 'gimmick' else x for x in xs])
    cats.insert(0, ('오늘의 상점', M + 'clock', today))   # 포켓몬 상점을 열면 처음 보이는 분류


def cap_crafted(cats):
    """만들 수 있는 코블몬·Mega Showdown 물품의 판매가를 (가장 싼 조합법의 재료 값 × CRAFT_X)로 낮춤. 재료 값을 알 수 없으면 그대로."""
    items = [x for _, _, xs in cats for x in xs]
    sell = {x['item']: x['sell'] for x in items}
    off = {p.parent.name + ':' + p.stem for p in (ROOT / 'pack/world/datapacks/pokeserver/data').glob('*/recipe/*.json')}   # 우리 데이터팩이 막거나 바꾼 조합법
    tags, recipes = {}, []
    for jar in [next((ROOT / 'tools/.jarcache').glob('Cobblemon-*.jar')), next((ROOT / 'tools/.jarcache').glob('mega_showdown-*.jar'))]:
        with zipfile.ZipFile(jar) as z:
            for n in z.namelist():
                if not n.endswith('.json') or not n.startswith('data/'):
                    continue
                ns, kind = n.split('/')[1], n.split('/')[2]
                if kind == 'tags' and n.split('/')[3] == 'item':
                    tags[ns + ':' + n.split('/item/', 1)[1][:-5]] = [v if isinstance(v, str) else v['id'] for v in json.loads(z.read(n))['values']]
                elif kind == 'recipe' and ns + ':' + n.split('/')[-1][:-5] not in off:
                    recipes.append(json.loads(z.read(n)))

    def value(x):   # 재료 값, 모르면 None
        if isinstance(x, list):
            vs = [v for v in map(value, x) if v is not None]
            return min(vs) if vs else None
        if isinstance(x, dict):
            return value('#' + x['tag']) if 'tag' in x else value(x.get('item') or x.get('id'))
        if not isinstance(x, str):
            return None
        if x.startswith('#'):
            t = x[1:]
            return value(TAG_ITEM[t]) if t in TAG_ITEM else value(tags[t]) if t in tags else None
        if sell.get(x):
            return sell[x]
        return MAT_VALUE.get(x)

    CAPPED.clear()
    for _ in range(10):   # 낮춘 값이 다른 조합법의 재료 값이 되므로 (포인트업 → 비타민) 더 안 바뀔 때까지
        if not cap_once(items, sell, recipes, value):
            break


def cap_once(items, sell, recipes, value):
    cost = {}
    for d in recipes:
        r = d.get('result')
        out = (r.get('id') or r.get('item')) if isinstance(r, dict) else r
        if not isinstance(out, str) or not sell.get(out):
            continue
        ins = d.get('ingredients') or ([d['key'][ch] for row in d['pattern'] for ch in row if ch != ' '] if 'key' in d else None) \
            or ([d['bottle'], d['input']] if 'bottle' in d else None) or ([d['ingredient']] if 'ingredient' in d else [])
        vs = [value(i) for i in ins]
        if not ins or any(v is None for v in vs):
            continue
        c = sum(vs) / (r.get('count', 1) if isinstance(r, dict) else 1)
        cost[out] = min(cost.get(out, c), c)
    changed = False
    for x in items:
        if x['item'] in cost and x['sell'] > max(1, int(cost[x['item']] * CRAFT_X)):
            CAPPED[x['item']] = (CAPPED.get(x['item'], (x['sell'],))[0], max(1, int(cost[x['item']] * CRAFT_X)))
            x['sell'] = sell[x['item']] = CAPPED[x['item']][1]
            changed = True
    return changed



def tidy(v):
    """4.14.0 가격 자리 맞추기: 1,000원 이상 100원 단위, 10~999원 10원 단위 (반올림), 10원 미만은 그대로."""
    return v if v < 10 else int(v / 10 + 0.5) * 10 if v < 1000 else int(v / 100 + 0.5) * 100


# 4.14.1 자동 농장 작물은 어제(4.13.0) 값 그대로 (호박 15원도 반올림 안 함)
NO_TIDY = {M + 'sugar_cane', M + 'pumpkin', M + 'melon_slice', M + 'cocoa_beans'}


def round_prices(cats):
    for _, _, xs in cats:
        for x in xs:
            if x['item'] in NO_TIDY or x['item'].endswith('_berry') and x['buy'] == 0 and x['sell'] == 15:   # 4.14.2 가장 싼 열매 15원은 그대로
                continue
            x['buy'], x['sell'] = tidy(x['buy']), tidy(x['sell'])
            if x['item'] in CRAFTED and x['sell'] >= 10:   # 농장 가공품은 재료를 그냥 판 값보다 비싸야 해서 올림
                x['sell'] = -(-x['sell'] // 10) * 10 if x['sell'] < 1000 else -(-x['sell'] // 100) * 100
                mats = sum(BASE_SELL.get(m, 0) * n for m, n in CRAFTED[x['item']].items())
                while x['sell'] <= mats: x['sell'] += 10
            if x['buy'] and x['sell'] >= x['buy']:   # 반올림으로 사고팔기 값이 같아지면 판매가를 한 단위 내림
                x['sell'] = x['buy'] - (100 if x['buy'] > 1000 else 10 if x['buy'] > 10 else 1)


CAPPED = {}   # 물품 → (원래 판매가, 낮춘 판매가): 확인용 출력

def check(cats):
    known = set()
    for jar in list((ROOT / 'tools/.jarcache').glob('*.jar')) + [Path('/tmp/pokeserver-shots/client/client-1.21.1.jar')]:
        if not jar.exists():
            continue
        with zipfile.ZipFile(jar) as z:
            for f in z.namelist():
                if f.endswith('/lang/en_us.json') and f.count('/') == 3:
                    ns = f.split('/')[1]
                    for k in json.loads(z.read(f)):
                        p = k.split('.')
                        if len(p) == 3 and p[0] in ('item', 'block'):
                            known.add(f'{ns}:{p[2]}')
    items = [x for _, _, xs in cats for x in xs]
    ids = [x['item'] for x in items]
    assert len(ids) == len(set(ids)), f'같은 물품 두 번: {sorted({i for i in ids if ids.count(i) > 1})}'
    if any(k.startswith('minecraft:') for k in known):
        bad = sorted(i for i in ids if i.split('#')[0] not in known and not i.startswith('pokeserver:'))
        assert not bad, f'없는 물품: {bad}'
    price = {x['item']: x['buy'] for x in items if x['buy']}
    for x in items:
        assert x['buy'] == 0 or x['sell'] < x['buy'], f"되팔아 이득: {x['item']}"
    for out, mats in RECIPES.items():
        cost = sum(price[m] * n for m, n in mats.items())
        assert price[out] >= cost, f'{out} {price[out]}원 < 재료 {cost:.0f}원'
    sell = {x['item']: x['sell'] for x in items}
    sell[M + 'gold_nugget'] = sell[M + 'gold_ingot'] / 9
    for out, mats in CRAFTED.items():   # 만든 것 > 재료를 그냥 판 값, 재료를 사서 만들어 팔면 손해
        assert sell[out] > sum(sell.get(m, 0) * n for m, n in mats.items()), f'{out} 판매가가 재료 판매가보다 쌈'
    for m, v in BASE_SELL.items():   # 계산에 쓴 재료 값 = 실제 상점 판매가
        assert m == M + 'gold_nugget' or sell[m] == v, f'{m} 판매가 {sell[m]} ≠ {v}'
        if all(m in price for m in mats):
            assert sell[out] < sum(price[m] * n for m, n in mats.items()), f'{out} 사서 만들면 이득'
    for b, (m, n) in MINERAL_OF.items():
        assert sell[M + m] * n < sell[M + b] < price.get(M + m, 10 ** 9) * n, f'{b} 판매가 {sell[M + b]} (재료 {sell[M + m]}×{n})'


# 4.30.0 카지노 (Shop.java: shop "casino" = 환전소(돈), "prize" = 경품 교환소(아케이드 코인, 팔기 없음, 산 물건은 상점에 못 팖))
COIN = 100        # 코인 1개 = 100원 (환전소에서 삼)
SELL_COIN = 80    # 4.30.0 코인을 돈으로 되팔 때 1코인 값
MARKUP = 120      # 4.30.2 카지노 경품은 일반 상점(1코인 = 100원으로 쳐서)보다 20% 비싸게
MG = 'cobblemonminigames:'


def casino(cats):
    by = {n: xs for n, _, xs in cats}
    tms = by['기술머신']
    # 4.30.0 코인 → 돈: 1코인 = SELL_COIN원 (사는 값 100원보다 낮게: 게임 상금으로 돈을 찍어 내지 않게)
    ex = [{'item': f'pokeserver:coins#{n}', 'buy': n * COIN, 'sell': n * SELL_COIN} for n in (10, 100, 1000)] + [
        {'item': MG + 'arcade_coin_case', 'buy': 5000, 'sell': 0}]   # 코인 케이스: 게임 상금이 먼저 들어가고 인벤토리 칸을 안 씀
    rare = [{'item': 'pokeserver:shiny_ticket', 'buy': 5000, 'sell': 0},                         # 이로치 변경권 = 50만 원어치
            {'item': C + 'master_ball', 'buy': 30000, 'sell': 0, 'badges': 9},
            # 아래 값은 돈 상점 값(1코인 = 100원) 기준, 마지막에 MARKUP만큼 비싸게
            {'item': 'obc:bottle_cap_gold', 'buy': 1600, 'sell': 0, 'badges': 8},
            {'item': 'obc:bottle_cap', 'buy': 100, 'sell': 0, 'badges': 8},   # 은왕관: 능력치 왕관(4만 원)의 재료라 그보다 싸게
            {'item': C + 'ability_patch', 'buy': 500, 'sell': 0, 'badges': 8},
            {'item': C + 'ability_capsule', 'buy': 100, 'sell': 0, 'badges': 5},
            {'item': C + 'rare_candy', 'buy': 120, 'sell': 0, 'badges': 6}]
    rare.insert(1, {'item': 'pokeserver:miracle', 'buy': 1000, 'sell': 0})   # 4.30.4 미라클 교환 +1회 = 10만 원어치 (전설 약 3% → 전설 하나에 평균 약 340만 원어치, 마스터볼 값쯤)
    rare.insert(1, {'item': 'pokeserver:title#casino_coin', 'buy': 10000, 'sell': 0})      # 4.30.0 카지노 칭호 (사면 바로 칭호가 생김)
    rare.insert(2, {'item': 'pokeserver:title#casino_high', 'buy': 50000, 'sell': 0})
    rare.insert(3, {'item': 'pokeserver:title#casino_owner', 'buy': 200000, 'sell': 0})
    # 4.30.0 일반 상점엔 없는 볼: 고대 볼(히스이)·울트라볼
    balls = [{'item': C + 'ancient_' + n + '_ball', 'buy': c, 'sell': 0} for n, c in (
        ('poke', 3), ('great', 6), ('ultra', 10), ('heavy', 8), ('leaden', 12), ('gigaton', 16), ('feather', 8), ('wing', 12), ('jet', 16))]
    balls.append({'item': C + 'beast_ball', 'buy': 100, 'sell': 0, 'badges': 6})   # 4.30.2 울트라비스트가 거의 없어 모으는 용도
    # 배틀 도구·육성 도구: 일반 상점 값 기준 (4.30.2 80% → 120%: 돈 → 코인 → 경품으로 싸게 사는 길을 막고 카지노가 더 비싸게, 배지 조건은 같음)
    def coin(x): return {'item': x['item'], 'buy': max(1, x['buy'] // COIN), 'sell': 0, **({'badges': x['badges']} if x.get('badges') else {})}
    battle = [coin(x) for x in by['도구'] if x['item'].split(':')[1] in (
        'choice_band', 'choice_scarf', 'choice_specs', 'heavy_duty_boots', 'life_orb', 'focus_sash', 'air_balloon', 'leftovers',
        'assault_vest', 'rocky_helmet', 'weakness_policy', 'eviolite')]
    grow = [coin(x) for x in by['성장'] if x['item'].split(':')[1] in ('exp_candy_l', 'exp_candy_xl', 'link_cable')]
    grow += [coin(x) for x in by['능력치'] if x['item'].endswith('_mint')]
    assert len(battle) == 12 and len(grow) > 3, (len(battle), len(grow))
    for x in [y for y in rare if '#casino_' not in y['item'] and y['item'] != 'pokeserver:miracle'] + balls + battle + grow:   # 4.30.2 칭호(이미 비쌈)만 빼고 모두 일반 상점보다 비싸게
        x['buy'] = -(-x['buy'] * MARKUP // 100)
    power = move_power()   # 4.30.2 기술머신 전부 늘, 값은 위력 등급별 3만~10만 원 (돈 상점은 하루 10개만 10,000원)
    tm = [{'item': x['item'], 'buy': tm_coin(x['item'].split('#')[1], power), 'sell': 0} for x in tms]
    return [{'name': '환전', 'icon': MG + 'arcade_coin', 'shop': 'casino', 'items': ex},
            {'name': '희귀 경품', 'icon': 'pokeserver:shiny_ticket', 'shop': 'prize', 'items': rare},
            {'name': '볼 경품', 'icon': C + 'ancient_ultra_ball', 'shop': 'prize', 'items': balls},
            {'name': '배틀 도구 경품', 'icon': C + 'life_orb', 'shop': 'prize', 'items': battle},
            {'name': '육성 경품', 'icon': C + 'adamant_mint', 'shop': 'prize', 'items': grow},
            {'name': '기술머신 경품', 'icon': C + 'technical_machine', 'shop': 'prize', 'items': tm}]


if __name__ == '__main__':
    cats = categories()
    check(cats)
    today_shop(cats)
    POKE = {'볼', '회복', '성장', '도구', '능력치', '기믹', '오늘의 상점', '기술머신', '전설'}   # 코블몬 상인(포켓몬 상점)
    MC = {'작물', '광물', '잡화', '낚시', '건축'}                                 # 마인크래프트 상인(생활 상점)
    assert {n for n, _, _ in cats} == POKE | MC and not POKE & MC, f'분류가 어느 상점인지 정해야 함: {[n for n, _, _ in cats]}'
    assert all(len(n.split()) == 1 or n == '오늘의 상점' for n, _, _ in cats), '분류 이름은 한 단어'
    out = {'categories': [{'name': n, 'icon': i, 'shop': 'poke' if n in POKE else 'mc', 'items': xs} for n, i, xs in cats]}
    out['categories'] += casino(cats)
    (ROOT / 'pack/config/pokeserver/shop.json').write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding='utf-8')
    print({n: len(xs) for n, _, xs in cats})
