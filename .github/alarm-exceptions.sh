set -eu
scenario=${1:?scenario required}
trap 'adb shell dumpsys alarm | grep -F com.example.mci_project | tail -35 || true; adb shell cmd notification list; adb shell dumpsys notification --noredact | grep -E "restart-test|com.example.mci_project" | tail -40 || true; adb shell dumpsys package com.example.mci_project | grep POST_NOTIFICATIONS || true; adb shell run-as com.example.mci_project cat shared_prefs/life_guide.xml || true; adb logcat -d -s AndroidRuntime AlarmManager ActivityManager | grep -E "mci_project|FATAL" | tail -45 || true' ERR
pkg=com.example.mci_project
runner="$pkg.test/androidx.test.runner.AndroidJUnitRunner"
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
adb shell appops set "$pkg" SCHEDULE_EXACT_ALARM allow
run_test() {
  adb shell am instrument -w -r "$@" "$runner" | tee /tmp/alarm-test.txt
  grep -qx 'INSTRUMENTATION_STATUS_CODE: 0' <(tr -d '\r' </tmp/alarm-test.txt)
}
adb shell pm revoke "$pkg" android.permission.POST_NOTIFICATIONS
run_test -e class "$pkg.AlarmExceptionTest#deniedPermissionBlocksNotification"
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
# 사용자가 알림을 허용한 상태를 설정하고 Android가 설정을 저장할 시간을 준다.
adb shell pm set-permission-flags "$pkg" android.permission.POST_NOTIFICATIONS user-set
sleep 30
# 분 단위 일정이므로, 재부팅할 시간을 남기고 예약한다.
due=$(( ($(adb shell date +%s | tr -d '\r') / 60 + 4) * 60 ))
run_test -e due "$((due * 1000))" -e class "$pkg.AlarmExceptionTest#prepareScheduleForRestart"
adb shell am start -W -n "$pkg/.MainActivity"
adb shell input keyevent KEYCODE_BACK
adb shell run-as "$pkg" cat shared_prefs/life_guide.xml | grep restart-test
if [[ "$scenario" != close ]]; then
  adb reboot
  timeout 120 adb wait-for-device
  for attempt in {1..120}; do
    if [[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]; then break; fi
    sleep 1
  done
  adb shell input keyevent 82
  adb shell dumpsys package "$pkg" | grep -F "android.permission.POST_NOTIFICATIONS: granted=true"
fi
# 일반 종료 뒤 백그라운드 프로세스도 없어진 상태에서 예약 알림을 기다린다.
if [[ "$scenario" != reboot ]]; then
  adb shell am start -W -n "$pkg/.MainActivity"
  adb shell input keyevent KEYCODE_BACK
  sleep 3
  adb shell am kill "$pkg"
  sleep 2
  test -z "$(adb shell pidof "$pkg" || true)"
fi
adb shell dumpsys alarm | grep -F REMINDER_FIRE || true
now=$(adb shell date +%s | tr -d '\r')
test "$now" -lt "$due"
while [[ $(adb shell date +%s | tr -d '\r') -lt "$due" ]]; do sleep 2; done
for attempt in {1..25}; do
  if adb shell cmd notification list | grep -F 'device:restart-test'; then break; fi
  sleep 1
done
adb shell cmd notification list | grep -F 'device:restart-test'
