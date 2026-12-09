"""상점 배지 해금표(마크다운) 만들기: pack/config/pokeserver/shop.json → 표준 출력.
사용: python3 tools/shop_table.py > <파일>.md   상점을 바꿀 때마다 돌려 '상점 배지 해금표' 문서의 표를 바꿈 (docs/작업규칙.md)
이름 = 마인크래프트·코블몬·메가쇼다운·우리 모드 한국어 (게임과 같게). 판매만 되는 물품은 해금이 없어 뺌."""
import json, zipfile
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = Path.home() / '.gradle/caches/fabric-loom/assets'   # 마인크래프트 한국어 (gradle runClient 한 번 하면 생김)
DAILY_N = {'tm': 10, 'gimmick': 5}   # Shop.java dailyN
EXTRA = {'pokeserver:farm_deed': '농장 땅 문서 (살수록 비싸짐)'}   # 번역 파일에 없는 우리 물품 (Farms.java가 이름을 붙임)


def names():
    idx = json.loads((ASSETS / 'indexes/1.21.1-17.json').read_text())['objects']['minecraft/lang/ko_kr.json']['hash']
    ko = json.loads((ASSETS / 'objects' / idx[:2] / idx).read_text(encoding='utf-8'))
    zips = [zipfile.ZipFile(j) for j in sorted((ROOT / 'tools/.jarcache').glob('*.jar'))]
    for ns in ('cobblemon', 'mega_showdown'):   # 그 파일이 있는 첫 jar (게임처럼 그 모드 자체 jar가 먼저)
        for z in zips:
            if f'assets/{ns}/lang/ko_kr.json' in z.namelist():
                ko.update(json.loads(z.read(f'assets/{ns}/lang/ko_kr.json'))); break
    for p in sorted((ROOT / 'mod/src/main/resources').glob('assets/*/lang/ko_kr.json')):   # 우리 모드가 고친 번역
        ko.update(json.loads(p.read_text(encoding='utf-8')))
    return ko


def name(ko, item):
    if '#' in item:   # 기술머신#기술
        return ko.get('cobblemon.move.' + item.split('#')[1], item.split('#')[1])
    if item in EXTRA: return EXTRA[item]
    ns, p = item.split(':')
    return ko.get(f'item.{ns}.{p}') or ko.get(f'block.{ns}.{p}') or item


def main():
    ko = names()
    shop = json.loads((ROOT / 'pack/config/pokeserver/shop.json').read_text(encoding='utf-8'))
    who = {'poke': '포켓몬 상점', 'mc': '생활 상점'}
    rows = ['| 상점 · 분류 | 배지 | 살 수 있는 상품 (개당 값) |', '| --- | --- | --- |']
    for c in shop['categories']:
        by = defaultdict(lambda: defaultdict(list))   # 배지 → 값 → 이름들
        daily = {}
        items = [e for e in c['items'] if e['buy'] > 0]
        for e in items:
            if e.get('daily'): daily[e.get('badges', 0)] = e['daily']
        for e in items:   # 하루 목록 줄에 섞인 '늘 파는' 상품은 따로 표시 (4.18.5 다이버섯)
            always = e.get('badges', 0) in daily and not e.get('daily')
            by[e.get('badges', 0)][e['buy']].append(name(ko, e['item']) + (' (하루 목록과 상관없이 늘 삼)' if always else ''))
        for i, b in enumerate(sorted(by)):
            cell = ' · '.join(f"**{v:,}원** {', '.join(n)}" for v, n in sorted(by[b].items()))
            if b in daily: cell = f'(이 분류는 하루마다 {DAILY_N[daily[b]]}개만 살 수 있음) ' + cell
            label = f"{who[c['shop']]} · {c['name']}" if i == 0 else ''
            rows.append(f"| {label} | {'사천왕 클리어' if b == 9 else f'{b}개'} | {cell} |")
    print('\n'.join(rows))


if __name__ == '__main__':
    main()
