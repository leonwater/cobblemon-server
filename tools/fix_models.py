#!/usr/bin/env python3
"""포켓몬 모델 고치기: 모드 jar들의 resolver가 가리키는 모델·텍스처·poser 파일이 없는 경우를 찾아,
우리 모드에 order 99 보정 resolver(그 종의 전체 변형 목록 + 고친 참조)를 만든다.

사용: python3 tools/fix_models.py <모드 jar 폴더>   (예: /tmp/pokeserver-shots/client/game-prod/mods)
(예전 tools/ccc_fix.py의 아르세우스·우라오스 텍스처 경로 보정도 여기로 합침)
- 같은 경로의 resolver가 여러 jar에 있으면(CCC·Mega Showdown 등) 한쪽만 로드되는데 어느 쪽인지 장담 못 함
  → 참조가 다 맞는 쪽을 골라 전체 목록을 order 99로 다시 씀 (99는 원래 것들 뒤에 적용되어, 어느 쪽이 이겨도 결과가 같음).
- 고치는 법: 없는 모델 → 그 종의 기본([]) 모델, 없는 텍스처(층 포함) → 같은 파일 이름의 실제 경로 → 없으면 기본 텍스처(빛나는 것은 기본 빛나는 텍스처),
  없는 poser → 기본 poser (뼈 이름이 다르면 POSERS에 직접 쓴 것).
"""
import json, re, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / 'mod/src/main/resources/assets/cobblemon/bedrock/pokemon'

# 뼈 이름이 기본 모델과 달라 기본 poser를 못 쓰는 것: 직접 쓴 poser (애니메이션 파일이 없어 고개·걷기만)
POSERS = {
    'cobblemon:growlithe_hisuian': ('0058_growlithe', {
        'head': 'head', 'rootBone': 'growlithe',
        'portraitScale': 2.1, 'portraitTranslation': [-0.53, -0.33, 0], 'profileScale': 0.9, 'profileTranslation': [0, 0.4, 0],
        'poses': {
            'standing': {'poseName': 'standing', 'poseTypes': ['STAND', 'NONE', 'FLOAT', 'PORTRAIT', 'PROFILE', 'SLEEP'],
                         'animations': ["q.look('head')"]},
            'walking': {'poseName': 'walking', 'poseTypes': ['WALK', 'SWIM'],
                        'animations': ["q.look('head')", "q.quadruped_walk(0.66, 1.4, 'left_shoulder', 'right_shoulder', 'left_thigh', 'right_thigh')"]},
        }}),
}


# 같은 경로 자원이 여러 모드에 있을 때 게임에서 이기는 순서 (앞이 이김). Fabric은 모드 id 알파벳순으로 쌓아 뒤가 이김
# (서버 /datapack list: cobblemon → mega_showdown → modcccwlegends → (pokeserver)). 4.28.11 CCC > 메가쇼다운으로 바로잡음 (후파가 메가쇼다운 모델에 CCC 텍스처로 깨졌음)
PRIORITY = ('modcccwlegends', 'mega_showdown', 'Cobblemon')


def rank(jar):
    return next((i for i, k in enumerate(PRIORITY) if jar.startswith(k)), len(PRIORITY))


def main(mods):
    files, models, posers, kotlin, bones = set(), set(), set(), set(), {}
    src = {}   # 자원 경로 → {jar: 내용 해시} (엇갈림 검사용)
    model_path, poser_path = {}, {}   # 모델·poser id → 경로들 (Cobblemon은 폴더 상관없이 파일 이름으로 찾음)
    resolvers = {}   # 경로 → [(jar, json)]
    for j in sorted(Path(mods).glob('*.jar')):
        if j.name.startswith('pokeserver'): continue   # 우리가 만든 보정은 빼고 원래 상태를 봄
        z = zipfile.ZipFile(j)
        for n in z.namelist():
            files.add(n)
            if n.startswith('assets/') and not n.endswith('/'):
                src.setdefault(n, {})[j.name] = z
            m = re.match(r'assets/([^/]+)/bedrock/pokemon/models/(?:.*/)?([^/]+)\.json$', n)
            if m:
                models.add(f'{m.group(1)}:{m.group(2)}')
                model_path.setdefault(f'{m.group(1)}:{m.group(2)}', set()).add(n)
                try:
                    g = json.loads(z.read(n))['minecraft:geometry'][0]
                    bones[f'{m.group(1)}:{m.group(2)}'] = {b['name'] for b in g.get('bones', [])}
                except Exception: pass
            m = re.match(r'assets/([^/]+)/bedrock/pokemon/posers/(?:.*/)?([^/]+)\.json$', n)
            if m: posers.add(f'{m.group(1)}:{m.group(2)}'); poser_path.setdefault(f'{m.group(1)}:{m.group(2)}', set()).add(n)
            m = re.match(r'com/cobblemon/mod/common/client/render/models/blockbench/pokemon/gen\d+/(\w+)Model\.class$', n)
            if m: kotlin.add(m.group(1).lower())
            if re.match(r'assets/[^/]+/bedrock/pokemon/resolvers/.+\.json$', n):
                resolvers.setdefault(n, []).append((j.name, json.loads(z.read(n))))
            # 음수 baseScale = 땅속에 뒤집혀 나옴 (4.28.8 CCC 디아루가 -0.7) → 데이터팩에 같은 경로로 양수 종 파일을 둬야 함
            if re.match(r'data/cobblemon/species/.+\.json$', n):
                sp = json.loads(z.read(n))
                ours = ROOT / 'pack/world/datapacks/pokeserver' / n
                if any(f.get('baseScale', 1) < 0 for f in [sp] + sp.get('forms', [])) and not ours.exists():
                    print(f'음수 baseScale: {j.name} {n} → {ours.relative_to(ROOT)}에 양수로 고친 파일 필요')
    posers |= set(POSERS)

    def tex_ok(t): ns, p = t.split(':', 1); return f'assets/{ns}/{p}' in files
    def poser_ok(p): return p in posers or p.split(':')[1].replace('-', '').replace('_', '') in kotlin
    by_name = {}   # 텍스처 파일 이름 → 실제 경로 (CCC는 textures/pokemon/<이름>/를 가리키는데 실제는 <번호_이름>/에 있는 경우: 아르세우스·우라오스)
    for f in sorted(files):
        m = re.match(r'assets/cobblemon/(textures/pokemon/.+/([^/]+\.png))$', f)
        if m: by_name.setdefault(m.group(2), 'cobblemon:' + m.group(1))

    def broken(v):
        bad = [k for k, ok in (('model', lambda x: x in models), ('texture', tex_ok), ('poser', poser_ok))
               if isinstance(v.get(k), str) and not ok(v[k])]
        return bad + [f'layer{i}' for i, l in enumerate(v.get('layers', [])) if isinstance(l.get('texture'), str) and not tex_ok(l['texture'])]

    # 엇갈림 검사 (4.28.11): 같은 경로 자원은 PRIORITY가 앞인 모드 것이 쓰여, 모델과 짝이 안 맞는 그림·poser가 붙을 수 있음.
    # ① 그림 크기가 모델의 texture_width/height 비율과 다름 ② 그림을 이긴 모드(Y)에도 같은 경로 모델이 있는데 다른 모드 모델이 이김 = Y의 모델용 그림
    #   (4.28.11 테오키스: 모델은 CCC 것, 빛 층·초록 코어는 메가쇼다운 모델용이라 어긋남)
    def read(path, jar=None):
        zs = src.get(path)
        return zs[jar or min(zs, key=rank)].read(path) if zs and (jar is None or jar in zs) else None
    tex_files = [f for f in src if '/textures/' in f and f.endswith('.png')]
    def uvs(raw):   # 텍스처 좌표 모양: 크기·상자 UV가 같으면 같은 그림을 써도 맞음 (CCC가 모델만 손본 경우)
        g = json.loads(raw)['minecraft:geometry'][0]
        return (g['description'].get('texture_width'), g['description'].get('texture_height'),
                sorted(json.dumps([c.get('size'), c.get('uv')], sort_keys=True) for b in g.get('bones', []) for c in b.get('cubes', [])))
    def mismatch(v):
        out = []
        mp = sorted((p for p in model_path.get(v.get('model') or '', ()) if p in src), key=lambda p: rank(min(src[p], key=rank)))
        if not mp: return out
        mw = min(src[mp[0]], key=rank)
        g = json.loads(read(mp[0]))['minecraft:geometry'][0]
        tw, th = g['description'].get('texture_width'), g['description'].get('texture_height')
        names = {b['name'] for b in g.get('bones', [])}
        refs = [('texture', v.get('texture'))] + [(f'layer{i}', l.get('texture')) for i, l in enumerate(v.get('layers', []))]
        for k, t in refs:
            if not (isinstance(t, str) and ':' in t and tw and th): continue
            png = read('assets/{}/{}'.format(*t.split(':', 1)))
            if not png or png[12:16] != b'IHDR': continue
            w, h = int.from_bytes(png[16:20], 'big'), int.from_bytes(png[20:24], 'big')
            if w * h == 1: continue   # 1x1 빈 그림(층 숨기기)
            if w * th != h * tw: out.append(f'{k} {t.split("/")[-1]} {w}x{h} ≠ 모델 {tw}x{th}'); continue
            tp = 'assets/{}/{}'.format(*t.split(':', 1)); tj = min(src[tp], key=rank)
            own = any(f.startswith(tp.rsplit('/', 1)[0] + '/') and mw in src[f] for f in tex_files)   # 모델 모드가 그 폴더에 그림을 안 넣었으면 원래 그림을 쓰는 설계 (메가쇼다운 메테노)
            if tj != mw and own and read(mp[0], tj) not in (None, read(mp[0])) and uvs(read(mp[0], tj)) != uvs(read(mp[0])): out.append(f'{k} {t.split("/")[-1]}: {tj.split("-")[0]} 모델용인데 모델은 {mw.split("-")[0]} 것')
        return out
    # 종별로: 경로마다 참조가 다 맞는 쪽(없으면 덜 깨진 쪽)을 골라 order 순으로
    species = {}
    for path, vers in resolvers.items():
        # 덜 깨진 쪽, 같으면 변형이 많은 쪽 (Mega Showdown이 메가·거다이 변형을 더 넣은 경우).
        # 단 서로 다른 모델 파일을 가리키면 게임이 실제로 읽는 쪽(PRIORITY): 같은 경로 텍스처도 그 모드 것이 쓰여야 모델과 짝이 맞음
        # (4.23.1 라티아스: 변형 수로 코블몬 것(latias.geo)을 골라 Mega Showdown의 latias.png(latias2.geo용)가 입혀져 깨졌음)
        differ = len({frozenset(v['model'] for v in d.get('variations', []) if v.get('model')) for _, d in vers}) > 1
        def wrong(d):   # 그 resolver를 쓰면 생기는 엇갈림 수 (모델 없는 변형은 앞 변형의 모델로)
            n, model = 0, None
            for v in d.get('variations', []):
                model = v.get('model') or model
                n += len(mismatch({**v, 'model': model}))
            return n
        best = min(vers, key=lambda jv: (sum(len(broken(v)) for v in jv[1].get('variations', [])), wrong(jv[1]),
                                         rank(jv[0]) if differ else -len(jv[1].get('variations', []))))[1]
        bad_any = any(broken(v) for _, d in vers for v in d.get('variations', [])) \
            or len({json.dumps(d.get('variations', []), sort_keys=True) for _, d in vers}) > 1   # 같은 경로인데 내용이 다르면 어느 쪽이 이길지 몰라 다시 씀
        sp = best['species']
        folder = path.split('/')[-2]
        species.setdefault(sp, {'folder': folder, 'files': [], 'bad': False})
        species[sp]['files'].append((best.get('order', 0), path, best))
        species[sp]['bad'] |= bad_any

    for old_fix in list(OUT.glob('resolvers/*/99_pokeserver_fix.json')) + list(OUT.glob('resolvers/*/zz_pokeserver_fix_*.json')):
        old_fix.unlink()   # 우리가 만든 보정만 지움 (같은 폴더의 다른 자원은 그대로)
    fixed = []
    def look_model(vs, aspects):   # 그 모습에서 최종으로 쓰이는 모델 (맞는 변형을 order 순으로 덮어씀)
        m = None
        for x in vs:
            if set(x.get('aspects', [])) <= set(aspects) and x.get('model'): m = x['model']
        return m
    def final_look(vs, aspects):   # 그 모습의 최종 모델·그림·층
        f = {}
        for x in vs:
            if set(x.get('aspects', [])) <= set(aspects): f.update({k: y for k, y in x.items() if k in ('model', 'texture', 'layers') and y is not None})
        return f
    def model_jar(model):
        mp = sorted((p for p in model_path.get(model or '', ()) if p in src), key=lambda p: rank(min(src[p], key=rank)))
        return min(src[mp[0]], key=rank) if mp else None
    for sp, s in sorted(species.items()):
        variations = [v for _, _, d in sorted(s['files'], key=lambda f: (f[0], f[1])) for v in d.get('variations', [])]
        if not s['bad'] and not any(mismatch({**v, 'model': look_model(variations, v.get('aspects', []))}) or mismatch(final_look(variations, v.get('aspects', [])))
                                    for v in variations): continue
        base = next((v for v in variations if not v.get('aspects')), {})
        shiny = next((v for v in variations if v.get('aspects') == ['shiny']), {})
        out, notes = [], []
        for v in variations:
            v = json.loads(json.dumps(v))
            for k in broken(v):
                old = v[k]
                if k == 'model': v[k] = base.get('model')
                elif k == 'poser': v[k] = base.get('poser')
                elif k.startswith('layer'):
                    layer = v['layers'][int(k[5:])]; old = layer['texture']
                    layer['texture'] = by_name.get(old.split('/')[-1], old)
                    notes.append(f'{v.get("aspects", [])} {k}: {old} → {layer["texture"]}'); continue
                else:
                    v[k] = by_name.get(old.split('/')[-1]) or \
                        ((shiny if 'shiny' in v.get('aspects', []) else base).get('texture') or base.get('texture'))
                notes.append(f'{v.get("aspects", [])} {k}: {old} → {v[k]}')
            if broken(v): sys.exit(f'고칠 수 없음 {sp} {v.get("aspects")}: {broken(v)}')
            out.append(v)
        # 4.28.11 엇갈린 그림(다른 모드 모델용): 모델을 이긴 모드에 같은 모습 변형이 있으면 그 그림, 없으면 덮어쓰기를 빼서 기본 모습으로 (깨진 모습보다 나음)
        for v in out:
            model = look_model(out, v.get('aspects', []))
            bad_keys = {m.split()[0] for m in mismatch({**v, 'model': model})}
            if not bad_keys: continue
            mj = model_jar(model)
            alt = json.loads(json.dumps(next((x for path, vers in resolvers.items() for jar, d in vers if jar == mj and d['species'] == sp
                        for x in d.get('variations', []) if set(x.get('aspects', [])) == set(v.get('aspects', []))), {})))
            def real(t): return t if not isinstance(t, str) or tex_ok(t) else by_name.get(t.split('/')[-1])   # 다른 모드 변형도 경로가 틀린 게 있음 (CCC 우라오스 urshifurs/)
            if isinstance(alt.get('texture'), str): alt['texture'] = real(alt['texture'])
            if alt.get('layers') is not None:
                for l in alt['layers']: l['texture'] = real(l.get('texture'))
                if any(l.get('texture') is None for l in alt['layers']): alt.pop('layers')
            if 'texture' in bad_keys:
                old = v.pop('texture')
                if alt.get('texture') and not mismatch({'model': model, 'texture': alt['texture']}): v['texture'] = alt['texture']
                notes.append(f'{v.get("aspects", [])} texture: {old} → {v.get("texture", "(뺌, 기본 그림)")}')
            if any(k.startswith('layer') for k in bad_keys):
                old = [l.get('texture') for l in v.get('layers', [])]
                ok_alt = alt.get('layers') is not None and not mismatch({'model': model, 'layers': alt['layers']})
                v['layers'] = alt['layers'] if ok_alt else [l for i, l in enumerate(v.get('layers', [])) if f'layer{i}' not in bad_keys]
                notes.append(f'{v.get("aspects", [])} layers: {old} → {[l.get("texture") for l in v["layers"]]}')
        for v in out:   # 이어받은 층이 바뀐 모델과 안 맞으면(기본 모습 빛 층이 메가·거다이 모델에) 그 변형에 맞는 층만 직접 적음
            f = final_look(out, v.get('aspects', []))
            bad_layers = {m.split()[0] for m in mismatch(f) if m.startswith('layer')}
            if bad_layers and 'layers' not in v and v.get('model'):
                v['layers'] = [l for i, l in enumerate(f.get('layers', [])) if f'layer{i}' not in bad_layers]
                notes.append(f'{v.get("aspects", [])} 이어받은 층 정리 → {[l.get("texture") for l in v["layers"]]}')
        # poser를 바꾼 경우 그 poser의 뼈가 모델에 있는지 (기본 poser는 기본 모델 뼈를 씀)
        d = OUT / 'resolvers' / s['folder']
        d.mkdir(parents=True, exist_ok=True)
        (d / '99_pokeserver_fix.json').write_text(json.dumps({'order': 99, 'species': sp, 'variations': out}, ensure_ascii=False, indent=1), encoding='utf-8')
        fixed.append((sp, notes))
    for name, (folder, body) in POSERS.items():
        d = OUT / 'posers' / folder; d.mkdir(parents=True, exist_ok=True)
        (d / (name.split(':')[1] + '.json')).write_text(json.dumps(body, indent=1), encoding='utf-8')
        # 직접 쓴 poser의 뼈(고개·뿌리·걷기 다리)가 모델에 다 있어야 함
        need = {body['head'], body['rootBone']} | set(re.findall(r"'(\w+)'", json.dumps(body['poses'])))
        miss = need - bones.get(name + '.geo', set())
        assert not miss, f'{name}: 모델에 없는 뼈 {miss}'
    for sp, notes in fixed:
        if notes: print(sp); [print('   ', n) for n in notes]
    # 게임이 실제로 쓰는 resolver: 경로마다 이기는 모드 것 + 우리 보정(order 99). 모습(aspect 조합)마다 맞는 변형을 order 순으로 덮어써 최종 결과를 검사
    eff = {}
    for path, vers in resolvers.items():
        d = min(vers, key=lambda jv: rank(jv[0]))[1]
        eff.setdefault(d['species'], []).append((d.get('order', 0), path, d.get('variations', [])))
    for f in OUT.glob('resolvers/*/99_pokeserver_fix.json'):
        d = json.loads(f.read_text(encoding='utf-8')); eff.setdefault(d['species'], []).append((99, str(f), d['variations']))
    bad = set()
    for sp, rs in sorted(eff.items()):
        vs = [v for _, _, vv in sorted(rs, key=lambda r: (r[0], r[1])) for v in vv]
        looks = {frozenset(v.get('aspects', [])) for v in vs}
        looks |= {l | {'shiny'} for l in looks}
        for look in sorted(looks, key=sorted):
            final = {}
            for v in vs:
                if set(v.get('aspects', [])) <= look:
                    final.update({k: x for k, x in v.items() if k in ('model', 'texture', 'layers', 'poser') and x is not None})
            for m in mismatch(final): bad.add((sp, tuple(sorted(look)), m))
    for sp, look, m in sorted(bad): print('엇갈림', sp, list(look), m)
    print(f'보정 resolver {len(fixed)}개, 직접 쓴 poser {len(POSERS)}개')


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '/tmp/pokeserver-shots/client/game-prod/mods')
