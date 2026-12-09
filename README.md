# ✈️ TravelMate — 여행 AI 에이전트 앱

> 대화만으로 **여행 일정 → 항공권 검색 → 예약·결제 → 숙소 → 길찾기**까지 해 주는 안드로이드 여행 AI 에이전트

TravelMate는 한국에서 출발하는 해외여행을 돕는 안드로이드 앱입니다.
사용자가 "후쿠오카 3박 4일, 맛집 위주로 일정 짜 줘"처럼 말하면, AI(Gemini)가 **스스로 필요한 도구를 골라 실행**합니다.
일정을 만들어 저장하고, 실제 항공권 API로 항공편을 찾고, 예약과 테스트 결제까지 진행합니다.

> ⚠️ 이 프로젝트는 대학교 과제용입니다. 결제·항공권 발권은 모두 **테스트 모드**로, 실제 돈이 나가거나 실제 비행기표가 발급되지 않습니다.

---

## 🎬 시연 영상

<a href="docs/TravelMate_시연영상.mp4"><img src="docs/images/video_poster.png" width="240" alt="시연 영상 보기"></a>

**[▶ 시연 영상 보기 (3분 20초)](docs/TravelMate_시연영상.mp4)** — 여행 만들기 → AI 일정 → 항공권 검색 → 예약·발권 → 숙소 → 대중교통 → 지도 길찾기

> 에뮬레이터에서 녹화했고, AI 답변을 기다리는 시간은 잘라 냈습니다. 자동 조작으로 녹화해서 AI에게 보낸 질문은 영어지만, 앱은 한국어로 답합니다.

---

## 📱 화면

| 여행 목록 | AI 대화 | 일정 |
|:---:|:---:|:---:|
| <img src="docs/images/01_trip_list.png" width="220"> | <img src="docs/images/02_ai_chat.png" width="220"> | <img src="docs/images/03_itinerary.png" width="220"> |

| 예약 (발권 완료) | 토스 테스트 결제창 | 일정에서 바로 길찾기 |
|:---:|:---:|:---:|
| <img src="docs/images/04_bookings.png" width="220"> | <img src="docs/images/05_toss_payment.png" width="220"> | <img src="docs/images/06_directions.png" width="220"> |

---

## ✨ 주요 기능

| 기능 | 설명 | 사용한 서비스 |
|---|---|---|
| 🔐 로그인 | 이메일 회원가입·로그인, 사용자별 데이터 분리 | Firebase Authentication |
| 🗂️ 여행 관리 | 여행 추가·삭제, 대화·일정·예약 실시간 저장 | Cloud Firestore |
| 🤖 AI 일정 만들기 | 대화로 날짜별 일정을 만들고 수정, 자동 저장 | Gemini (Firebase AI Logic) |
| ✈️ 항공권 검색 | 실제 항공권 API로 검색, **원화 환산** 표시 | Duffel (테스트 모드), 환율 API |
| 🎫 예약·발권 | 항공편 선택 → 탑승객 입력 → 테스트 결제 → 발권 | Duffel Orders, 토스페이먼츠 (테스트) |
| 🏨 숙소 | 목적지 근처 **실제 숙소** 검색 + 모의 예약 | OpenStreetMap (Nominatim) |
| 🚇 대중교통 | 한국 안 실시간 대중교통 경로 (예: 집 → 인천공항) | ODsay |
| 🗺️ 길찾기 | 일정의 장소를 누르면 앞 장소에서 출발하는 길찾기 | Google 지도 (링크) |

### AI 에이전트가 쓰는 도구 (Function Calling)

AI는 단순히 답만 하지 않고, 필요할 때 아래 도구를 **스스로 골라 호출**합니다. 결과를 보고 다시 판단합니다(tool use 루프).

| 도구 | 하는 일 |
|---|---|
| `save_itinerary` | 날짜별 일정을 Firestore에 저장 |
| `search_flights` | 항공편 검색 (가격이 싼 순서로 3개, 원화 환산) |
| `select_flight` | 고른 항공편의 최신 가격을 확인하고 '결제 대기' 예약 생성 |
| `search_hotels` | 지역 근처 실제 숙소 검색 |
| `select_hotel` | 고른 숙소로 '결제 대기' 모의 예약 생성 |
| `search_transit_korea` | 한국 안 대중교통 경로 검색 |

---

## 🏗️ 구조

```mermaid
flowchart LR
    U[사용자] --> APP[안드로이드 앱<br/>Kotlin · Jetpack Compose]
    APP --> AUTH[Firebase Auth<br/>로그인]
    APP --> DB[(Cloud Firestore<br/>여행·대화·일정·예약)]
    APP --> AI[Gemini<br/>Firebase AI Logic]
    AI -. 도구 호출 .-> APP
    APP --> DUFFEL[Duffel<br/>항공권 검색·발권]
    APP --> TOSS[토스페이먼츠<br/>테스트 결제]
    APP --> ODSAY[ODsay<br/>한국 대중교통]
    APP --> OSM[OpenStreetMap<br/>숙소 검색]
    APP --> FX[환율 API]
    APP --> MAPS[Google 지도<br/>길찾기 링크]
```

### 예약 흐름

```mermaid
sequenceDiagram
    actor 사용자
    participant AI as Gemini
    participant 앱
    participant Duffel
    participant 토스 as 토스페이먼츠
    사용자->>AI: "인천에서 후쿠오카 가는 항공편 찾아 줘"
    AI->>앱: search_flights 호출
    앱->>Duffel: 항공편 검색
    Duffel-->>AI: 항공편 목록 (원화 환산)
    사용자->>AI: "1번으로 예약해 줘"
    AI->>앱: select_flight 호출 → '결제 대기' 예약
    사용자->>앱: 탑승객 정보 입력 → 결제
    앱->>토스: 결제창 → 결제 승인
    앱->>Duffel: 발권 (주문 생성)
    alt 발권 실패
        앱->>토스: 결제 자동 취소 (환불)
    end
    앱-->>사용자: 예약번호 · 전자항공권
```

### 폴더 구조

```
app/src/main/java/com/cookandroid/travelmate/
├── MainActivity.kt              # 화면 전환 (로그인 → 여행 목록 → 여행 상세 → 결제)
├── agent/
│   └── TravelAgent.kt           # AI 에이전트: 도구 정의, tool use 루프, 재시도·모델 전환
├── data/
│   ├── AuthRepository.kt        # Firebase 로그인
│   ├── TripRepository.kt        # Firestore 저장 (여행·대화·일정·예약)
│   ├── TravelApi.kt             # Duffel 항공권 검색·발권, 환율
│   ├── PaymentApi.kt            # 토스페이먼츠 결제 승인·취소
│   ├── TransitApi.kt            # ODsay 대중교통 길찾기
│   └── HotelApi.kt              # OpenStreetMap 숙소 검색
└── ui/
    ├── auth/                    # 로그인 화면
    ├── trips/                   # 여행 목록 화면
    ├── tripdetail/              # AI 대화 · 일정 · 예약 탭
    └── booking/                 # 예약 목록, 탑승객 입력, 토스 결제창(WebView)
```

---

## 🛠️ 기술 스택

- **언어·UI:** Kotlin, Jetpack Compose (Material 3)
- **구조:** MVVM (ViewModel + StateFlow), Kotlin Coroutines
- **백엔드:** Firebase Authentication, Cloud Firestore, Firebase AI Logic (Gemini Developer API), App Check
- **AI 모델:** `gemini-3.5-flash-lite` (기본, 빠름) / `gemini-3.8-flash` (예비)
- **외부 API:** Duffel, 토스페이먼츠, ODsay, OpenStreetMap Nominatim, Frankfurter 환율
- **빌드:** AGP 9.5, Kotlin 2.4, Firebase BoM 35.2, minSdk 26 / targetSdk 37

---

## 🚀 실행 방법

### 1. 준비물
- Android Studio (최신 버전), Google Play가 들어 있는 에뮬레이터 또는 안드로이드 폰
- 아래 서비스의 **무료 테스트 계정** (모두 카드 등록 없이 가능)

### 2. Firebase 설정
1. [Firebase 콘솔](https://console.firebase.google.com)에서 프로젝트를 만들고 안드로이드 앱(`com.cookandroid.travelmate`)을 등록합니다.
2. `google-services.json`을 내려받아 `app/` 폴더에 넣습니다. (보안을 위해 이 저장소에는 포함하지 않았습니다.)
3. **Authentication** → 이메일/비밀번호 로그인을 켭니다.
4. **Firestore**를 만들고 아래 규칙을 게시합니다.
   ```
   rules_version = '2';
   service cloud.firestore {
     match /databases/{database}/documents {
       match /users/{uid}/{document=**} {
         allow read, write: if request.auth != null && request.auth.uid == uid;
       }
     }
   }
   ```
5. **AI Logic** → 시작하기 → *Gemini Developer API*를 선택합니다.
6. **App Check** → 앱을 Play Integrity로 등록하고, Logcat의 `debug token`을 디버그 토큰으로 등록합니다.

### 3. 테스트 키 넣기
프로젝트 루트의 `local.properties`(깃에 올라가지 않는 파일)에 아래를 추가합니다.

```properties
DUFFEL_TEST_TOKEN=duffel_test_...      # https://dashboard.duffel.com (Test mode → Access tokens)
ODSAY_API_KEY=...                      # https://lab.odsay.com
TOSS_CLIENT_KEY=test_ck_...            # https://developers.tosspayments.com (API 개별 연동 키)
TOSS_SECRET_KEY=test_sk_...
```

> 실수로 실제(live) 키를 넣으면 **빌드가 멈추도록** 막아 두었습니다. (`duffel_test_`, `test_ck_`, `test_sk_`만 허용)

### 4. 실행
Android Studio에서 **Sync Now** 후 ▶ 실행 → 회원가입 → 여행 추가 → 여행 카드를 눌러 AI와 대화합니다.

**예시 질문**
- "맛집 위주로 여유롭게 일정 짜 줘"
- "인천에서 후쿠오카 가는 항공편 어른 4명으로 찾아 줘" → "1번으로 예약해 줘"
- "하카타역 근처 숙소 찾아 줘" → "1번으로 예약해 줘"
- "서울역에서 인천공항 가는 길 알려 줘"

> 💡 에뮬레이터에는 카드사·백신 앱이 없어 토스 결제창을 끝까지 진행할 수 없습니다. 개발용 빌드에서는 탑승객 화면의 **"결제창 건너뛰고 발권 (개발용)"** 버튼으로 발권 흐름을 확인할 수 있습니다. 실제 휴대폰에서는 결제창을 끝까지 진행할 수 있습니다.

---

## 🧩 신경 쓴 부분

- **결제-발권 정합성:** 결제 승인 후 발권이 실패하면 **결제를 자동으로 취소(환불)** 합니다. 결제창이 돌려준 금액·주문번호가 요청과 다르면 진행하지 않습니다.
- **AI 안정성:** 무료 Gemini 서버가 바쁘거나(503) 시간 초과·사용량 초과가 나면 **자동 재시도 후 다른 모델로 전환**합니다. 같은 재시도에서 항공권을 중복 검색하지 않도록 도구 결과를 재사용합니다.
- **AI 정직성:** 도구가 실패하면 지어내지 않고 실제 오류를 알리도록 지시했습니다. 테스트 데이터·예상가·모의 예약임을 항상 밝힙니다.
- **입력 검사:** 지난 날짜, 만료된 항공편, 영문 이름 형식, 잘못된 키 형식을 미리 막습니다.
- **비용 0원:** 모든 기능을 카드 등록 없이 무료 구간·테스트 모드로 구현했습니다.

---

## ⚠️ 한계와 향후 과제

| 한계 | 이유 | 실서비스라면 |
|---|---|---|
| 테스트 키가 앱 안에 있음 | 서버(Cloud Functions)는 카드 등록(Blaze 요금제)이 필요해 제외 | 키를 서버로 옮기고, 결제 승인도 서버에서 처리 |
| 숙소는 모의 예약 | Duffel 숙소 API는 별도 승인이 필요 | 숙소 예약 API(Hotelbeds 등) 연동 |
| 숙소 가격은 AI 예상가 | OpenStreetMap에는 가격 정보가 없음 | 실제 요금 API 연동 |
| 해외 대중교통은 실시간 아님 | 무료로 쓸 수 있는 해외 교통 API가 없음 | Google Routes API 등 연동 |
| AI 응답 속도·사용량 제한 | Gemini 무료 구간 사용 | 유료 요금제·서버 캐싱 |
| 오프라인 저장(Room) 미구현 | 시간 관계상 제외 | 일정 오프라인 캐시 추가 |
| 예약 취소 기능 없음 | 범위 밖 | Duffel 주문 취소 API 연동 (테스트로 동작 확인함) |

---

## 📄 발표 자료

- [발표자료 (PPTX)](docs/TravelMate_발표자료.pptx)
- [발표 대본 · 시연 영상 시나리오](docs/발표대본.md)
