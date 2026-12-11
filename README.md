# TravelMate

한국 출발 해외여행을 대화로 준비하는 Android 앱입니다. 사용자가 자연어로 요청하면 LLM(Gemini)이 function calling으로 일정 저장, 항공권 검색·예약, 숙소 검색, 대중교통 경로 조회를 직접 실행합니다.

대학교 과제로 만들었으며, 결제·발권은 전부 테스트(sandbox) 환경입니다. 실제 결제나 발권은 일어나지 않습니다.

- 발표자료: [docs/TravelMate_발표자료.pptx](docs/TravelMate_발표자료.pptx)
- 발표 대본: [docs/발표대본.md](docs/발표대본.md)
- 시연 영상 (4:03): [docs/TravelMate_시연영상.mp4](docs/TravelMate_시연영상.mp4)

<a href="docs/TravelMate_시연영상.mp4"><img src="docs/images/video_poster.png" width="200" alt="시연 영상"></a>

> 시연 영상은 에뮬레이터를 스크립트로 조작해 녹화했습니다. adb 입력이 한글을 지원하지 않아 여행 이름·목적지는 영어로 입력했고, AI에게 보내는 질문은 빠른 요청 버튼으로 넣었습니다. 모델 응답 대기 구간은 편집으로 잘라냈습니다.

## Screenshots

| 여행 목록 | 대화 + 대시보드 | 일정 | 결제 확인 |
|:---:|:---:|:---:|:---:|
| <img src="docs/images/01_trip_list.png" width="180"> | <img src="docs/images/07_dashboard.png" width="180"> | <img src="docs/images/03_itinerary.png" width="180"> | <img src="docs/images/08_confirm.png" width="180"> |
| **토스 테스트 결제창** | **예약 완료** | **지도 길찾기** | |
| <img src="docs/images/05_toss_payment.png" width="180"> | <img src="docs/images/04_bookings.png" width="180"> | <img src="docs/images/06_directions.png" width="180"> | |

## 기능

- 이메일 로그인, 여행·대화·일정·예약을 사용자별로 Firestore에 저장
- 대화로 일정 생성·수정 → 날짜별 일정 탭에 반영
- 대화 화면 상단에 접고 펼치는 대시보드 (D-day, 일정·예약 현황, 최근 찾은 항공권·숙소 바로 예약)
- 항공권 검색 (Duffel test mode), 환율 적용해 원화로 표시
- 항공편 선택 → 탑승객 입력 → 결제 확인 창 → 토스페이먼츠 테스트 결제 → Duffel 발권
- 숙소 검색 (OpenStreetMap) + 앱 내 모의 예약
- 국내 대중교통 경로 (ODsay)
- 일정 항목에서 Google 지도 길찾기 (이전 장소 → 해당 장소)

## Agent 구조

`agent/TravelAgent.kt`가 Gemini에 tool 목록을 넘기고, 응답에 function call이 있으면 앱에서 실행한 뒤 결과를 다시 넘기는 루프를 돕니다 (한 요청당 최대 4회).

| Tool | 역할 |
|---|---|
| `save_itinerary` | 날짜별 일정을 Firestore에 저장 |
| `search_flights` | Duffel offer request, 가격순 상위 3개 + 원화 환산 |
| `select_flight` | offer 재조회로 가격·만료 확인 후 `pending_payment` 예약 생성 |
| `search_hotels` | Nominatim으로 지역 근처 숙소 검색 |
| `select_hotel` | 숙소 모의 예약 생성 |
| `search_transit_korea` | ODsay 대중교통 경로 |

이전 턴의 tool 결과는 대화 기록에 남지 않기 때문에, 마지막 항공권·숙소 검색 결과를 여행 문서에 저장하고 system prompt에 넣어 "1번으로 예약해 줘" 같은 후속 요청을 처리합니다.

```mermaid
flowchart LR
    App[Android App] --> Auth[Firebase Auth]
    App --> FS[(Firestore)]
    App --> Gemini[Gemini via Firebase AI Logic]
    Gemini -. function call .-> App
    App --> Duffel[Duffel]
    App --> Toss[Toss Payments]
    App --> ODsay[ODsay]
    App --> OSM[Nominatim]
    App --> FX[Frankfurter FX]
```

## 결제·발권 흐름

결제 승인 후 발권이 실패하면 고객 돈만 빠져나가는 상태가 되므로, 발권 실패 시 결제를 즉시 취소합니다.

```mermaid
sequenceDiagram
    participant U as User
    participant A as App
    participant T as Toss
    participant D as Duffel
    U->>A: 탑승객 입력, 결제
    A->>T: 결제창 (WebView)
    T-->>A: successUrl (paymentKey, orderId, amount)
    A->>A: orderId·amount 요청값과 비교
    A->>T: POST /v1/payments/confirm
    A->>D: GET offer (가격·만료 재확인)
    A->>D: POST /air/orders
    alt 발권 실패
        A->>T: POST /v1/payments/{key}/cancel
    end
```

## 빌드

요구 사항: Android Studio (AGP 9.5, Kotlin 2.4), minSdk 26 / targetSdk 37.

### Firebase

1. Firebase 프로젝트에 Android 앱(`com.cookandroid.travelmate`) 등록, `google-services.json`을 `app/`에 둡니다. 이 파일은 저장소에 포함하지 않았습니다.
2. Authentication에서 이메일/비밀번호 로그인 활성화
3. Firestore 생성 후 규칙:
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
4. AI Logic → Gemini Developer API 활성화
5. App Check: Play Integrity 등록, 디버그 빌드는 Logcat의 debug token을 콘솔에 등록

### API 키

`local.properties`에 추가합니다 (git 제외 대상).

```properties
DUFFEL_TEST_TOKEN=duffel_test_...
ODSAY_API_KEY=...
TOSS_CLIENT_KEY=test_ck_...
TOSS_SECRET_KEY=test_sk_...
```

빌드 스크립트에서 접두사(`duffel_test_`, `test_ck_`, `test_sk_`)와 문자 집합을 검사해, live 키나 잘못 붙여넣은 값이 들어가면 빌드가 실패합니다.

## 디렉터리

```
app/src/main/java/com/cookandroid/travelmate/
├── MainActivity.kt          화면 전환
├── agent/TravelAgent.kt     tool 정의, function calling 루프, 재시도·모델 전환
├── data/
│   ├── AuthRepository.kt
│   ├── TripRepository.kt    Firestore (users/{uid}/trips/{id}/messages|bookings)
│   ├── TravelApi.kt         Duffel, 환율
│   ├── PaymentApi.kt        Toss confirm/cancel
│   ├── TransitApi.kt        ODsay, Geocoder
│   └── HotelApi.kt          Nominatim (1 req/s 제한 준수)
└── ui/
    ├── auth/  trips/  tripdetail/
    └── booking/             예약 탭, 탑승객 입력, 결제 WebView
```

## 구현 메모

- **모델 선택.** 무료 구간에서 `gemini-3.8-flash`가 40초 이상 걸리는 경우가 잦아 `gemini-3.5-flash-lite`를 기본으로 두고, 타임아웃(40초)·429·503이면 다른 모델로 넘깁니다. 무료 할당량은 모델별로 따로 잡힙니다. 재시도 시 같은 tool 호출은 캐시된 결과를 재사용해 항공권을 중복 검색하지 않습니다.
- **Tool 호출 누락.** flash-lite가 `save_itinerary`를 호출하지 않고 "저장했다"고만 답하거나 일정을 글로만 나열하는 경우가 있어, 저장 표현이 있거나 도구 호출 없이 시각(12:00 등)이 여러 개 적힌 답이면 한 번 더 호출을 요청합니다. 동행·관심사 중 하나라도 알면 되묻지 말고 바로 만들도록 system prompt도 조정했습니다.
- **도구 오류 노출.** 도구가 실패하면 모델이 "점검 중" 같은 말로 둘러대는 경향이 있어, `ok:false`와 오류 메시지를 그대로 전달하도록 system prompt에 명시했습니다.
- **좌표 변환.** Android Geocoder가 "인천공항"을 연안여객터미널로 잡는 문제가 있어 국내 주요 공항은 좌표를 고정했습니다.
- **결제 WebView.** 카드사 인증 페이지가 `window.open`과 서드파티 쿠키를 쓰기 때문에 `onCreateWindow` 팝업 처리, 쿠키 허용, mixed content 허용이 필요했습니다. 토스는 `.local` 도메인의 successUrl을 거부해 `example.com` 하위 주소를 쓰고, 해당 URL은 WebView에서 가로챕니다.
- **에뮬레이터 결제.** 카드사 앱·백신 앱이 없어 토스 결제창을 끝까지 진행할 수 없습니다. 디버그 빌드에만 결제를 생략하고 발권하는 버튼을 두었습니다.

## 한계

| 항목 | 현재 | 운영 환경이라면 |
|---|---|---|
| API 키 | 테스트 키를 BuildConfig로 앱에 포함 (서버는 유료 요금제 필요) | 서버(Cloud Functions 등)에서 보관, 결제 승인도 서버 처리 |
| 숙소 | 실제 숙소 정보 + LLM 추정 가격, 모의 예약 | 숙소 예약 API 연동 (Duffel Stays는 별도 승인 필요) |
| 해외 대중교통 | LLM 일반 지식으로 안내, 실시간 아님 | Google Routes API 등 |
| 오프라인 | 미지원 | Room 캐시 |
| 예약 취소 | 미구현 (Duffel 취소 API는 테스트로 확인) | 취소·환불 흐름 추가 |
| 테스트 | 자동화 테스트 없음 | 입력 검증, agent 루프 단위 테스트 |
