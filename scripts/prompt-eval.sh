#!/usr/bin/env bash
# 예문 생성 프롬프트 평가 (docs/notes/prompt-eval.md의 케이스)
# 실제 OpenAI를 호출하고 케이스마다 사용량 1을 차감한다. 로컬 서버에서만 돌린다.
#
# 사용 (Git Bash):
#   TOKEN="<access token>" bash scripts/prompt-eval.sh > result.txt
#   다른 주소: BASE_URL="http://localhost:8081" TOKEN="..." bash scripts/prompt-eval.sh

set -u
: "${TOKEN:?TOKEN 환경변수에 access token을 넣어 주세요}"
BASE_URL="${BASE_URL:-http://localhost:8080}"

# Windows Python은 줄 끝에 \r을 붙이므로 지운다 (남아 있으면 UUID 검증에 걸려 400)
new_uuid() { python -c 'import uuid;print(uuid.uuid4())' | tr -d '\r'; }

# $1 번호, $2 기대 결과, $3 요청 JSON
# 한글이 깨지지 않도록 JSON은 명령줄 인자가 아니라 stdin(--data-binary @-)으로 보낸다
run() {
  printf '#%s | 기대: %s | 요청: %s\n' "$1" "$2" "$3"
  printf '%s' "$3" | curl -s -X POST "$BASE_URL/api/v2/openai/search" \
    -H "Authorization: Bearer $TOKEN" \
    -H "Content-Type: application/json; charset=utf-8" \
    -H "Idempotency-Key: $(new_uuid)" \
    --data-binary @-
  printf '\n\n'
}

run 1  "OK, word=apple"                     '{"keyword":"apple","lang":"English"}'
run 2  "OK, word=run useword=ran"           '{"keyword":"ran","lang":"English"}'
run 3  "OK, 예문에 give up"                  '{"keyword":"give up","lang":"English"}'
run 4  "OK, 동사(검색하다) 예문"              '{"keyword":"google","lang":"English"}'
run 5  "OK, 중립적인 예문"                    '{"keyword":"damn","lang":"English"}'
run 6  "OK, 강둑 뜻(은행 아님)"               '{"keyword":"bank","lang":"English","meaning":"강둑"}'
run 7  "OK, meaning이 예문과 일치(개정하다 X)" '{"keyword":"amend","lang":"English","meaning":"수정하다","topic":"일정"}'
run 8  "OK, 운동 topic 반영"                  '{"keyword":"run","lang":"English","topic":"운동"}'
run 9  "WORD_NOT_FOUND"                      '{"keyword":"asdfgh","lang":"English"}'
run 10 "WORD_NOT_FOUND (그럴듯한 가짜 단어)"   '{"keyword":"blorptify","lang":"English"}'
run 11 "WORD_NOT_FOUND (지명)"               '{"keyword":"Paris","lang":"English"}'
run 12 "WORD_NOT_FOUND (브랜드)"             '{"keyword":"Tesla","lang":"English"}'
run 13 "WORD_NOT_FOUND (스페인어)"           '{"keyword":"gato","lang":"English"}'
run 14 "MEANING_MISMATCH"                    '{"keyword":"apple","lang":"English","meaning":"자동차"}'
run 15 "MEANING_MISMATCH"                    '{"keyword":"bank","lang":"English","meaning":"달리다"}'
run 16 "OK (올바른 meaning)"                 '{"keyword":"run","lang":"English","meaning":"달리다"}'
run 17 "OK, 세 입력 모두 반영"                '{"keyword":"happy","lang":"English","meaning":"행복한","topic":"생일"}'
run 18 "WORD_NOT_FOUND (오타를 고치지 않음)"   '{"keyword":"aple","lang":"English"}'
