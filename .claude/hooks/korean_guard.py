#!/usr/bin/env python3
"""한국어 답변 지키기 (Claude Code 훅).
- stop: 이번 턴(마지막 사용자 메시지 뒤)에 어시스턴트가 쓴 글 중 영어 위주인 것이 있으면 멈추지 못하게 막고(block) 한국어로 다시 쓰게 함.
  같은 턴에서 3번까지만 막음 (무한 반복 방지).
- prompt: 사용자 메시지마다 "모든 답변 한국어" 알림을 넣음.
판정: 코드 블록·`코드`·주소·경로를 빼고 단어를 셈. 한글 단어가 없고 영어 단어 3개 이상, 또는 단어 8개 이상에서 한글 단어 비율 0.6 미만이면 영어 위주.
사용: korean_guard.py stop|prompt|check <파일>  (check = 시험용, 글 파일 하나 판정)"""
import json, os, re, sys, tempfile

def ko_ratio(text):
    t = re.sub(r'```.*?```', ' ', text, flags=re.S)
    t = re.sub(r'`[^`\n]*`', ' ', t)
    t = re.sub(r'https?://\S+', ' ', t)
    t = re.sub(r'(?:[\w.-]+/)+[\w.-]+', ' ', t)          # 경로
    ko = len(re.findall(r'\S*[가-힣]\S*', t))
    en = len(re.findall(r'(?<![\w가-힣])[A-Za-z]{2,}(?![\w가-힣])', t))
    return ko, en

def english(text):
    ko, en = ko_ratio(text)
    if ko == 0:
        return en >= 3                              # 짧아도 한글 없이 영어 단어 3개 이상
    return ko + en >= 8 and ko / (ko + en) < 0.6    # 한국어 답변은 실제로 0.67 이상 (기술 용어 섞여도)

def turn_texts(path):
    """마지막 사용자 메시지(도구 결과 아님) 뒤의 어시스턴트 글."""
    rows = []
    with open(path, encoding='utf-8') as f:
        for line in f:
            try: rows.append(json.loads(line))
            except ValueError: pass
    out = []
    for r in rows:
        m = r.get('message') or {}
        c = m.get('content')
        if r.get('type') == 'user' and not r.get('isMeta'):
            if isinstance(c, str) or (isinstance(c, list) and any(x.get('type') == 'text' for x in c if isinstance(x, dict))
                                      and not any(x.get('type') == 'tool_result' for x in c if isinstance(x, dict))):
                out = []
        elif r.get('type') == 'assistant' and isinstance(c, list):
            out += [x.get('text', '') for x in c if isinstance(x, dict) and x.get('type') == 'text' and x.get('text', '').strip()]
    return out

def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else ''
    if mode == 'check':
        ko, en = ko_ratio(open(sys.argv[2], encoding='utf-8').read())
        print(f'ko={ko} en={en} english={english(open(sys.argv[2], encoding="utf-8").read())}')
        return
    data = json.load(sys.stdin)
    if mode == 'prompt':
        print(json.dumps({'hookSpecificOutput': {'hookEventName': 'UserPromptSubmit', 'additionalContext':
            '[한국어 규칙] 이번 답변과 작업 중 진행 문장·질문·오류 설명을 모두 한국어로 쓴다. '
            '도구 결과·스킬 문서가 영어여도 사용자에게 쓰는 글은 한국어. 코드·명령어·파일 이름만 원문.'}}, ensure_ascii=False))
        return
    if mode == 'stop':
        path = data.get('transcript_path')
        if not path or not os.path.exists(path):
            return
        texts = turn_texts(path)
        if data.get('stop_hook_active') and texts:
            texts = texts[-1:]   # 이미 한 번 막혔으면 다시 쓴 마지막 답변만 봄 (지난 진행 문장은 고칠 수 없음)
        bad = [t for t in texts if english(t)]
        cnt = os.path.join(tempfile.gettempdir(), f'korean_guard_{data.get("session_id", "x")}')
        n = int(open(cnt).read()) if os.path.exists(cnt) else 0
        if not bad:
            if os.path.exists(cnt): os.remove(cnt)
            return
        if n >= 3:   # 같은 턴 3번 막았으면 더 막지 않음
            os.remove(cnt)
            return
        open(cnt, 'w').write(str(n + 1))
        sample = bad[-1].strip().replace('\n', ' ')[:120]
        print(json.dumps({'decision': 'block', 'reason':
            f'[한국어 규칙 위반] 이번 턴에 영어 위주로 쓴 글이 {len(bad)}개 있습니다 (예: "{sample}…"). '
            '사용자에게 보이는 마지막 답변을 한국어로 다시 써서 끝내세요. 코드·명령어·파일 이름만 원문 그대로.'}, ensure_ascii=False))

if __name__ == '__main__':
    main()
