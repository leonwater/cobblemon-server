#!/usr/bin/env python3
"""모드 검사 허용 목록: 실제 클라이언트 모드 폴더(packwiz로 받은 것)의 jar마다 fabric.mod.json id + 기본(minecraft·java·fabricloader).
사용: python3 tools/allowed_mods.py <클라이언트 mods 폴더>   → pack/config/pokeserver/mods.json
모드를 넣거나 빼면(클라이언트 쪽) 실제 배포 방식으로 클라이언트를 한 번 받은 뒤 다시 실행 (안 하면 새 모드를 깐 사람이 못 들어옴)."""
import json, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ids = {'minecraft', 'java', 'fabricloader'}
for j in sorted(Path(sys.argv[1]).glob('*.jar')):
    ids.add(json.loads(zipfile.ZipFile(j).read('fabric.mod.json'), strict=False)['id'])   # 설명 글에 줄바꿈이 그대로 든 jar가 있음
out = ROOT / 'pack/config/pokeserver/mods.json'
old = json.loads(out.read_text()) if out.exists() else {'enabled': True}
out.write_text(json.dumps({'enabled': old.get('enabled', True), 'allowed': sorted(ids)}, indent=1) + '\n', encoding='utf-8')
print(len(ids), sorted(ids))
