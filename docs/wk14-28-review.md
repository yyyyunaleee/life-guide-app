# 복약 기록 문구 점검

송채영 저장소의 master 브랜치 4299e80 기준으로 확인함.

- 어르신이 ‘약 먹었어요’를 누르면 앱은 버튼을 누른 시각을 저장함. 직접 복용 여부를 관찰하는 기능은 없음.
- 어르신 화면(ElderMedActivity.java)의 ‘아직 안 먹었어요’는 기록이 없는 상태와 미복용을 혼동하게 함. 통합 시 ‘아직 복용 확인 기록이 없어요’로 표시할 것을 제안함.
- 어르신 화면과 가족 목록(MedListActivity.java)의 ‘○시에 먹었어요’는 버튼을 누른 시각을 복용 시각으로 읽을 수 있음. ‘○시에 복용했다고 표시했어요’로 바꾸고 두 화면에서 확인할 예정임.

[어르신 화면](https://github.com/chaeyeong123/gyeote_2/blob/4299e804c3c200a7e2080767b82fe81462c7051e/app/src/main/java/com/baz/gyeote/med/ElderMedActivity.java) · [가족 목록](https://github.com/chaeyeong123/gyeote_2/blob/4299e804c3c200a7e2080767b82fe81462c7051e/app/src/main/java/com/baz/gyeote/med/MedListActivity.java)
