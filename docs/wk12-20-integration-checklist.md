# wk12 / 20 / 음성 안내 및 가족 원격 일정 연동 검증

## 현재 코드에서 확인한 사항

- `MainActivity.java`: 단계별 화면에서 `다시 듣기` 버튼으로 한국어 TTS 재생. 다음·이전 단계 이동 시 자동 음성 재생은 아직 없음.
- `FirebaseLifeSchedules.java`: 어르신 UID를 기준으로 `lifeGuideUsers/{elderUid}/schedules`의 Firestore 실시간 구독·저장·삭제.
- `MainActivity.java`: 어르신 계정에서 서버 변경을 수신하면 로컬 일정 및 예약 알림을 갱신.
- `life-guide.firestore.rules`: 어르신 동의로 `scheduleEditors/{familyUid}`에 `active: true`가 설정된 가족만 일정 읽기/쓰기 허용.
- `LIFE_GUIDE_FIREBASE.md`: 팀 로그인·가족 연결 코드와 합쳐야 하는 설정 및 호출 예시.

## 팀 통합 전에 확인해야 할 항목

1. Firebase 프로젝트와 applicationId 및 google-services 설정 합의. Firebase Authentication에 같은 프로젝트로 로그인해야 함.
2. 정아인 담당 가입·역할 선택(5번), 가족 연결 요청·수락(6번), 공유 권한(7번)이 구현되어야 양쪽 계정 연결 테스트 가능.
3. 가족 연결이 동의된 뒤 어르신 계정의 UID를 가족 화면에서 확보. 현재 프로젝트의 `MainActivity` 호출 시 `FirebaseLifeSchedules.ELDER_UID` 인텐트 extra에 이 UID 전달.
4. 어르신 계정만 동의 문서 `lifeGuideUsers/{elderUid}/scheduleEditors/{familyUid}`에 `{active: true}` 생성/삭제하도록 구현. 조원들의 Firestore 규칙과 본 프로젝트 규칙을 **병합**해야 하며 규칙 파일을 덮어쓰지 않기.
5. 가족 기기에서 일정 추가·수정·삭제 후, 실행 중인 어르신 기기에서 최신 데이터 반영과 예약 알림 갱신 확인.
6. 미연결 가족은 읽기·수정 거부, 연결 해제 후 접근 차단, 네트워크 단절 시 오류 안내 확인.
7. 앱이 종료된 동안 서버에서 수정한 일정을 즉시 기기에 전달하려면 별도 서버 푸시/백그라운드 동기화 설계가 필요. 현재 Firestore 구독은 앱이 실행되어 있는 상황을 기준으로 확인.

## 실제 기기 검증 기록란

| 항목 | 기대 결과 | 확인 |
| --- | --- | --- |
| 어르신 기기 '다시 듣기' | 현재 단계 한국어 음성 재생 | 미실시 |
| 가족이 일정 제목/시간 수정 | 어르신 실행 중 화면에 변경 반영 | 팀 통합 대기 |
| 가족이 일정 시간 수정 | 어르신 기기의 예약 알림 재설정 | 팀 통합 대기 |
| 가족이 일정 삭제 | 어르신 화면과 예약 알림에서 제거 | 팀 통합 대기 |
| 미연결 가족 접근 | Firestore 보안 규칙이 차단 | 팀 통합 대기 |
| 가족 연결 해제 | 이후 수정·조회 거부 | 팀 통합 대기 |

> 이 문서는 통합 준비 및 코드 점검 결과다. 기기 간 동기화 성공이나 검증 완료를 의미하지 않는다.
