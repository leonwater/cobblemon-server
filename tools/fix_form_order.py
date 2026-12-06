#!/usr/bin/env python3
"""폼 모습이 다른 모드 연결 설정(resolver)에 덮이는 것 고치기 (4.23.0, 예: 메가 플라엣테가 legends 모드 꽃 모습으로 보이던 것).

코블몬 규칙 (1.8.4 VaryingModelRepository·VaryingRenderableResolver):
  resolver 파일을 경로 알파벳순으로 읽고 order로 안정 정렬 → 모델·텍스처·poser를 각각 "맨 뒤에서부터 조건이 맞는 첫 변형"으로 고름.
  그래서 다른 모드의 더 넓은 조건 변형(예: [flower-eternal])이 같은/높은 order에서 뒤에 오면 좁은 폼 변형(예: [flower-eternal, mega])을 덮음.
고치는 법: 덮인 폼이 있는 종마다, 그 폼을 만든 모드의 그 폼 변형(폼 조건을 포함하는 변형들: 빛나는 텍스처 등)을
  order 100 resolver(<폴더>/100_pokeserver_forms.json)로 다시 씀. 같은 조건을 다른 모드가 다시 정의한 것(일부러 바꾼 모습)은 건드리지 않음.
사용: python3 tools/fix_form_order.py [모드 jar 폴더]   (기본: 시험 클라이언트 mods, pokeserver jar는 빼고 우리 src 자원을 씀)
tools/fix_models.py(order 99)를 다시 돌린 뒤에는 이것도 다시 돌릴 것.
"""
import json, re, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / 'mod/src/main/resources'
OUT = SRC / 'assets/cobblemon/bedrock/pokemon/resolvers'
NAME = '100_pokeserver_forms.json'
PROPS = ('model', 'texture', 'poser')
RES = re.compile(r'assets/([^/]+)/bedrock/pokemon/resolvers/(.+\.json)$')


def load(mods):
    """→ resolvers {경로: (출처, json)}, files(모든 자원 경로), models, posers"""
    resolvers, files, models, posers, dup = {}, set(), set(), set(), set()
    srcs = [(j.name, zipfile.ZipFile(j)) for j in sorted(Path(mods).glob('*.jar')) if not j.name.startswith('pokeserver')]
    for name, z in srcs:
        for n in z.namelist():
            files.add(n)
            if RES.match(n):
                try: d = json.loads(z.read(n))
                except Exception: continue
                if n in resolvers: dup.add(n)   # 같은 경로는 한쪽만 읽혀 어느 쪽인지 모름 → fix_models.py(order 99)가 다룸
                resolvers[n] = (name, d)
    for f in SRC.rglob('*'):
        n = f.relative_to(SRC).as_posix()
        files.add(n)
        if RES.match(n) and f.name != NAME: resolvers[n] = ('pokeserver', json.loads(f.read_text(encoding='utf-8')))
    for n in files:
        m = re.match(r'assets/([^/]+)/bedrock/pokemon/(models|posers)/(?:.*/)?([^/]+)\.json$', n)
        if m: (models if m.group(2) == 'models' else posers).add(f'{m.group(1)}:{m.group(3)}')
    return resolvers, files, models, posers, dup


def variations(resolvers, species, extra=()):
    """코블몬과 같은 순서의 (출처, 경로, 변형) 목록"""
    files = sorted([(p, s, d) for p, (s, d) in resolvers.items() if d.get('species') == species] + list(extra))
    files.sort(key=lambda f: f[2].get('order', 0))   # 안정 정렬: 같은 order는 경로순 유지
    return [(s, p, v) for p, s, d in files for v in d.get('variations', [])]


def pick(vs, aspects, prop):
    for s, p, v in reversed(vs):
        if set(v.get('aspects', [])) <= aspects and v.get(prop) is not None:
            return s, v
    return None, None


def main(mods):
    for old in OUT.glob('*/' + NAME): old.unlink()
    for old in OUT.glob('0670_floette/4_pokeserver_floette_mega.json'): old.unlink()   # 예전 수동 보정 (이 도구로 합침)
    resolvers, files, models, posers, dup = load(mods)
    def ok(v):
        tex = v.get('texture')
        return (v.get('model') is None or v['model'] in models) and (v.get('poser') is None or v['poser'] in posers) \
            and (not isinstance(tex, str) or 'assets/{}/{}'.format(*tex.split(':', 1)) in files)
    fixed = {}
    for sp in sorted({d.get('species') for _, d in resolvers.values()} - {None}):
        vs = variations(resolvers, sp)
        for src, path, v in vs:
            a = set(v.get('aspects', []))
            if not a or v.get('model') is None or src == 'pokeserver' or path in dup: continue
            own = [x for x in vs if x[0] == src]
            for prop in PROPS:
                _, want = pick(own, a, prop)
                win_src, got = pick(vs, a, prop)
                # 덮은 쪽이 다른 출처이고 조건이 더 넓을 때만 (같은 조건이면 일부러 바꾼 모습)
                if want is None or got is want or win_src == src or set(got.get('aspects', [])) >= a: continue
                if want.get(prop) == got.get(prop): continue
                fixed.setdefault(sp, {'folder': path.split('/')[-2], 'src': src, 'forms': set(), 'why': []})
                fixed[sp]['forms'].add(frozenset(a))
                fixed[sp]['why'].append(f'{sorted(a)} {prop}: {want[prop]} ← {win_src} {sorted(got.get("aspects", []))}')
    for sp, f in fixed.items():
        own = [x for x in variations(resolvers, sp) if x[0] == f['src']]
        out = []
        for _, _, v in own:   # 폼 조건을 포함하는 변형마다, 그 모드가 의도한 모델·텍스처·poser를 다 채워 씀
            a = set(v.get('aspects', []))
            if not any(form <= a for form in f['forms']): continue
            v = dict(v, **{k: w[k] for k in PROPS if (w := pick(own, a, k)[1])})
            if ok(v): out.append(v)
        d = OUT / f['folder']; d.mkdir(parents=True, exist_ok=True)
        f['file'] = {'species': sp, 'order': 100, 'variations': out}
        (d / NAME).write_text(json.dumps(f['file'], ensure_ascii=False, indent=1) + '\n', encoding='utf-8')
    # 검사: 고친 뒤에는 덮인 폼이 없고, 고친 폼 말고 다른 상태의 결과는 그대로인지
    for sp, f in fixed.items():
        extra = [(f'{f["folder"]}/{NAME}', 'pokeserver', f['file'])]
        before, after = variations(resolvers, sp), variations(resolvers, sp, extra)
        for src, _, v in before:
            a = set(v.get('aspects', []))
            for prop in PROPS:
                b, n = pick(before, a, prop)[1], pick(after, a, prop)[1]
                bv, nv = b and b.get(prop), n and n.get(prop)
                if bv != nv and not any(form <= a for form in f['forms']):
                    sys.exit(f'다른 상태가 바뀜: {sp} {sorted(a)} {prop} {bv} → {nv}')
                if any(form <= a for form in f['forms']) and src == f['src']:
                    want = pick([x for x in before if x[0] == src], a, prop)[1]
                    assert not want or nv == want.get(prop), f'못 고침: {sp} {sorted(a)} {prop}'
        print(sp, f'({f["src"]})'); [print('   ', w) for w in f['why']]
    print(f'고친 종 {len(fixed)}개')


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '/tmp/pokeserver-shots/client/game/mods')
