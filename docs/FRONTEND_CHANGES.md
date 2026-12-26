# 프론트엔드 변경 요청: 예문 생성 API

백엔드의 예문 생성(OpenAI) 작업으로 프론트에서 바꿔야 할 것을 모았다. 자세한 명세는 `docs/API.md`의 "예문 생성" 절을 참고한다.

| 차수 | 구분 | 내용 | 백엔드 반영 | 프론트 반영 |
|---|---|---|---|---|
| 1차 | 1 | `GET` → `POST`, query → JSON body | master 머지 완료 (PR #8) | 완료 |
| 1차 | 2 | 에러 응답 형식 `{code, message}` | master 머지 완료 (PR #8) | 완료 |
| 1차 | 3 | `Idempotency-Key` 헤더 필수 | master 머지 완료 (PR #9) | 완료 |
| **2차** | 5 | 입력 검사 강화: keyword는 영어만, lang은 `English`만 | master 머지 완료 (PR #10) | |
| **2차** | 6 | 새 에러 422: 없는 단어·뜻 불일치·생성 거부 (**사용량 차감됨**) | master 머지 완료 (PR #10) | |
| **2차** | 7 | 응답 변경: 하이라이트 없음(`-1`), `word`는 기본형, `topic`은 요청 값 | master 머지 완료 (PR #10) | |

2차는 이미 master에 머지됐다. 기존 요청이 깨지지는 않지만, 422를 처리하지 않으면 사용자에게 일반 오류로만 보이고, `-1` 처리가 없으면 하이라이트가 어긋날 수 있다. **5~7번을 되도록 빨리 반영해야 한다.**

---

## 1. 요청 방식 변경 (1차, 반영 완료)

```
변경 전: GET  /api/v2/openai/search?keyword=apple&lang=en&meaning=...&topic=...
변경 후: POST /api/v2/openai/search
```

```http
POST /api/v2/openai/search
Authorization: Bearer {accessToken}
Content-Type: application/json
Idempotency-Key: 3f2b8c1e-9a4d-4e6f-8b2a-1c3d5e7f9a0b

{ "keyword": "apple", "lang": "English", "meaning": "사과", "topic": "과일" }
```

| 필드 | 필수 | 제한 |
|---|---|---|
| keyword | O | 최대 50자, 영어만 (5번 참고) |
| lang | O | `English`만 (5번 참고) |
| meaning | X | 최대 100자 |
| topic | X | 최대 100자 |

- 입력 칸에 `maxlength`를 같은 값으로 걸어 두면 400을 미리 막을 수 있다.

## 2. 에러 응답 형식 (1차, 반영 완료 / 2차에서 422 추가)

예문 생성의 에러는 모두 아래 형식이다. **분기는 HTTP 상태가 아니라 `code`로 한다**(503과 422가 각각 여러 종류다).

```json
{ "code": "USAGE_EXHAUSTED", "message": "일일 이용 횟수를 모두 소진하였습니다." }
```

| 상태 | code | 상황 | 사용량 | 프론트 처리 |
|---|---|---|---|---|
| 400 | `INVALID_INPUT` | 입력 검증 실패, 헤더 누락·형식 오류 | 변화 없음 | `message`를 입력 오류로 표시. 재시도하지 않는다. |
| 409 | `REQUEST_IN_PROGRESS` | 같은 키의 요청이 처리 중 | 변화 없음 | 1~2초 뒤 **같은 키**로 재시도 |
| **422** | **`WORD_NOT_FOUND`** | 없는 단어, 오타, 외국어, 고유명사 (2차) | **차감됨** | 6번 참고. 재시도하지 않는다. |
| **422** | **`MEANING_MISMATCH`** | 입력한 뜻이 단어의 뜻이 아님 (2차) | **차감됨** | 6번 참고. 재시도하지 않는다. |
| **422** | **`CONTENT_REJECTED`** | OpenAI가 생성을 거부 (2차) | **차감됨** | 6번 참고. 재시도하지 않는다. |
| 429 | `USAGE_EXHAUSTED` | 일일 사용량 소진 | 변화 없음 | 한도 안내. 재시도하지 않는다. |
| 503 | `AI_UNAVAILABLE` | OpenAI 호출·응답 처리 실패 | 환불됨 | "잠시 후 다시 시도". 재시도는 **새 키** |
| 503 | `TEMPORARILY_UNAVAILABLE` | 서버 일시 장애 | 변화 없음 | "잠시 후 다시 시도". 재시도는 **새 키** |
| 503 | `TEMPORARILY_UNAVAILABLE` | 단어 저장 실패 (이전에는 `code` 없는 500) | 환불됨 | 위와 같음. 추가 작업 없음 |

- 400 검증 실패의 `message`는 `필드: 사유` 형식이고, 여러 개면 `, `로 이어진다. 예: `keyword: 영어 알파벳으로 입력해 주세요.`
- 422를 뺀 실패는 사용량이 환불되거나 아예 차감되지 않는다. **422는 차감된 채로 남는다.** 실패 뒤에 잔여 사용량을 다시 조회하면 정확한 값이 나온다.

### 다른 API에도 영향이 있다
`@Valid` 검증을 하는 아래 API는 검증 실패 응답이 Spring 기본 에러 JSON에서 `{code: "INVALID_INPUT", message}`로 바뀌었다. body가 JSON이 아닐 때도 같다.

- `POST /api/v2/mail/**` (메일 발송, 인증 코드 확인)
- `POST /api/v2/user/**` (회원가입, 중복 확인)
- `POST /api/v2/wordbook` (단어장 생성)

## 3. `Idempotency-Key` 헤더 (1차, 반영 완료)

같은 검색이 네트워크 재전송 등으로 두 번 실행되어 **사용량이 두 번 차감되는 것**을 막는 헤더다.

### 규칙
- **형식**: UUID (`crypto.randomUUID()`). 대소문자는 구분하지 않는다. 형식이 틀리거나 헤더가 없으면 400이다.
- **새 키를 만들 때**: 사용자 액션 1회(검색 버튼 클릭, 입력 변경 후 재검색)마다 만든다.
- **같은 키를 쓸 때**: 같은 요청을 다시 보낼 때. 네트워크 오류, 클라이언트 타임아웃, 409가 이 경우다.
- **새 키로 재시도할 때**: 503(`AI_UNAVAILABLE`, `TEMPORARILY_UNAVAILABLE`) 뒤에는 새 키로 재시도한다.
- **24시간 동안 저장**: 같은 키로 24시간 안에 다시 보내면, 서버는 다시 처리하지 않고 첫 결과를 그대로 돌려준다. 이때 사용량은 차감되지 않는다. 첫 결과가 422였다면 같은 422가 다시 온다(2차).
- **다른 검색에 같은 키를 쓰지 않는다**: 서버는 요청 내용을 비교하지 않으므로, 이전 검색 결과가 그대로 돌아온다.

### 예시
```ts
async function searchExample(body: SearchRequest): Promise<WordResponse> {
  const key = crypto.randomUUID();              // 버튼 클릭 1회 = 키 1개

  for (let attempt = 0; attempt < 3; attempt++) {
    let res: Response;
    try {
      res = await fetch("/api/v2/openai/search", {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
          "Idempotency-Key": key,
        },
        body: JSON.stringify(body),
        signal: AbortSignal.timeout(25_000),     // 서버 상한(20초)보다 길게
      });
    } catch {
      continue;                                  // 네트워크 오류·타임아웃: 같은 키로 재시도
    }

    if (res.ok) return res.json();

    const err = await res.json().catch(() => null);
    if (err?.code === "REQUEST_IN_PROGRESS") {
      await new Promise((r) => setTimeout(r, 1500));
      continue;                                  // 처리 중: 같은 키로 재시도
    }
    throw err;                                   // 400·422·429·503 등은 호출한 쪽에서 code로 처리
  }
  throw new Error("검색 요청이 계속 실패했습니다.");
}
```

## 4. 대기 UX (1차, 반영 완료)
- 서버는 OpenAI 재시도를 포함해 **최대 약 20초** 안에 응답한다. 클라이언트 타임아웃은 이보다 길게(권장 25초) 둔다.
- 요청 중에는 검색 버튼을 비활성화하고 로딩을 표시한다. 중복 클릭으로 요청이 여러 번 나가는 것을 막는다.

---

## 5. 입력 검사 강화 (2차)

한글이나 엉뚱한 입력에 억지 예문이 만들어지던 문제를 막기 위해, OpenAI를 부르기 전에 서버가 먼저 검사한다. 걸리면 400 `INVALID_INPUT`이고 **사용량은 차감되지 않는다.**

### keyword
- 영어 알파벳으로 된 단어. 단어 사이에는 **공백·하이픈(`-`)·아포스트로피(`'`) 중 하나를 한 개만** 쓸 수 있다.
- 앞뒤 공백은 서버가 지우고, 사이의 여러 공백은 하나로 합친다. (`"  give   up "` → `"give up"`)

| 통과 | 400 |
|---|---|
| `apple`, `give up`, `mother-in-law`, `don't` | `사과`, `apple1`, `app!e`, `りんご`, `-apple`, `apple-`, `give--up` |

입력 칸에서 같은 규칙으로 미리 막으면 요청 없이 안내할 수 있다.
```ts
const KEYWORD_PATTERN = /^[A-Za-z]+(?:[ '-][A-Za-z]+)*$/;
const keyword = input.trim().replace(/\s+/g, " ");
if (!KEYWORD_PATTERN.test(keyword)) { /* "영어 단어로 입력해 주세요." */ }
```

### lang
- `English`만 받는다. 대소문자는 구분하지 않는다(`english`도 통과).
- `en`, `Korean` 등은 400이다. 지금 프론트가 `"English"`를 보내고 있다면 바꿀 것은 없다.

## 6. 새 에러 422: 모델이 단어를 거절한 경우 (2차)

입력 형식은 맞지만 OpenAI가 "예문을 만들 수 없는 단어"라고 판단하면 422가 온다.

| code | 언제 | 예 | 권장 안내 문구 |
|---|---|---|---|
| `WORD_NOT_FOUND` | 사전에 없는 단어, 오타, 다른 언어의 단어, 고유명사만 있는 단어 | `asdfgh`, `aple`, `gato`, `Paris`, `Tesla` | "사전에 없는 단어예요. 철자를 확인해 주세요." |
| `MEANING_MISMATCH` | 입력한 `meaning`이 그 단어의 뜻이 아님 | `apple` + `자동차` | "단어와 뜻이 맞지 않아요. 뜻을 비우거나 고쳐서 다시 검색해 주세요." |
| `CONTENT_REJECTED` | OpenAI가 안전 정책으로 생성을 거부 | (드묾) | "이 단어로는 예문을 만들 수 없어요." |

- **사용량이 차감된다.** OpenAI를 실제로 호출했기 때문이다. 422 뒤에는 잔여 사용량을 다시 조회해 화면에 반영한다.
- **재시도하지 않는다.** 같은 입력은 같은 판단이 나온다. 사용자가 입력을 고친 뒤 새로 검색하게 한다(새 키).
- 서버 `message`를 그대로 보여 줘도 되지만, 위 표처럼 다음 행동을 알려 주는 문구가 더 낫다.
- 고유명사라도 일반 단어로도 쓰이면 통과한다(예: `google` → "구글에서 검색하다").

## 7. 응답 변경 (2차)

성공 응답(200)의 필드는 그대로지만, 값의 의미가 일부 바뀌었다.

| 필드 | 변경 | 프론트 확인 |
|---|---|---|
| `startIndex`, `lastIndex` | 예문에서 단어를 못 찾으면 **둘 다 `-1`** | `-1`이면 하이라이트 없이 예문만 표시. `example.substring(startIndex, lastIndex + 1)` 같은 코드가 `-1`에서 깨지지 않는지 확인 |
| `word` | 입력한 형태가 아니라 **사전 기본형** (`ran` → `run`) | 화면에 입력값 대신 `word`를 표시한다면 입력과 다를 수 있음 |
| `useword` | 예문에 실제로 쓰인 형태 (`ran`, `Apples`) | 하이라이트 텍스트는 `useword`와 같다 |
| `topic` | 모델이 만든 값이 아니라 **요청에 보낸 값** 그대로. 안 보냈으면 `null` | `null` 표시 처리 |

`lastIndex`는 마지막 글자를 **포함**하는 위치다. 예: `"I ate an apple."` → `startIndex: 9`, `lastIndex: 13`.

---

## 체크리스트

**1차 (완료)**
- [x] 예문 검색을 `POST` + JSON body로 변경
- [x] keyword 50자, meaning·topic 100자 입력 제한
- [x] 에러 처리를 `code` 기준으로 변경 (`USAGE_EXHAUSTED`, `AI_UNAVAILABLE`, `TEMPORARILY_UNAVAILABLE`, `REQUEST_IN_PROGRESS`, `INVALID_INPUT`)
- [x] 메일·회원가입·단어장 생성의 검증 실패 응답 형식 확인
- [x] 검색 버튼 클릭마다 `Idempotency-Key` 생성, 재시도 규칙 적용
- [x] 클라이언트 타임아웃 25초, 요청 중 버튼 비활성화

**2차**
- [ ] `lang`을 `"English"`로 보내는지 확인
- [ ] keyword 입력 칸에 영어 규칙 검사 (선택, 서버도 400으로 막음)
- [ ] 422 `WORD_NOT_FOUND`, `MEANING_MISMATCH`, `CONTENT_REJECTED` 안내 문구, 재시도 안 함
- [ ] 422 뒤 잔여 사용량 다시 조회
- [ ] `startIndex`/`lastIndex`가 `-1`이면 하이라이트 없이 표시
- [ ] `word`가 입력과 다를 수 있음(기본형), `topic`이 `null`일 수 있음 확인
