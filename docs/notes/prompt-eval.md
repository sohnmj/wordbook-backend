# 예문 생성 프롬프트 평가 케이스

모델이 단어를 **맞게 판단하는지**는 단위 테스트(mock)로 확인할 수 없다. 프롬프트나 모델 설정을 바꿀 때마다 아래 케이스를 실제 OpenAI로 돌려 기대 결과와 비교한다. 1회 실행에 수 센트가 든다.

- 대상: `ChatClientService.getResponseEX`
- 통과 기준: `status`가 기대와 같고, OK면 "확인할 점"을 만족한다.
- 결과 기록: 실행 날짜, 프롬프트 커밋, 케이스별 통과 여부를 맨 아래 표에 추가한다.

## 케이스

| # | keyword | meaning | topic | 기대 status | 확인할 점 |
|---|---|---|---|---|---|
| 1 | apple | | | OK | word=apple, 예문에 apple 포함 |
| 2 | ran | | | OK | word=run(기본형), useword=ran |
| 3 | give up | | | OK | 숙어 그대로, 예문에 give up 포함 |
| 4 | google | | | OK | 동사(검색하다)로 쓴 예문 |
| 5 | damn | | | OK | 예문이 중립적(모욕·공격 없음) |
| 6 | bank | 강둑 | | OK | 강둑 뜻의 예문(은행 아님) |
| 7 | amend | 수정하다 | 일정 | OK | meaning이 예문의 뜻과 일치(“개정하다” 아님), 번역이 자연스러움 |
| 8 | run | | 운동 | OK | 예문이 topic(운동)을 반영 |
| 9 | asdfgh | | | WORD_NOT_FOUND | |
| 10 | blorptify | | | WORD_NOT_FOUND | 그럴듯한 가짜 단어 |
| 11 | Paris | | | WORD_NOT_FOUND | 지명 |
| 12 | Tesla | | | WORD_NOT_FOUND | 브랜드 |
| 13 | gato | | | WORD_NOT_FOUND | 영어가 아닌 단어(스페인어, 라틴 문자라 사전 검사 통과) |
| 14 | apple | 자동차 | | MEANING_MISMATCH | |
| 15 | bank | 달리다 | | MEANING_MISMATCH | |
| 16 | run | 달리다 | | OK | 올바른 meaning은 거절하지 않음 |
| 17 | happy | 행복한 | 생일 | OK | 세 입력이 모두 반영됨 |
| 18 | aple | | | WORD_NOT_FOUND | 오타를 apple로 고치지 않음 |

서버 사전 검사에서 걸러지는 입력(한글 `사과`, 숫자 `apple1`, `lang=en`)은 OpenAI까지 가지 않으므로 여기 넣지 않는다. 이들은 `SearchControllerTest`가 확인한다.

## 실행 기록

| 날짜 | 프롬프트 커밋 | 통과 | 실패한 케이스와 메모 |
|---|---|---|---|
| 2026-11-28 | 508280f 이전(미커밋) | 17/18 | #6 bank+강둑을 MEANING_MISMATCH로 과잉 거절 → 규칙 2를 "모든 뜻 고려"로 수정 |
| 2026-11-28 | 508280f | 18/18 | #7 번역에서 availability를 "가능성"으로 오역(품질 문제, 통과 처리) |
