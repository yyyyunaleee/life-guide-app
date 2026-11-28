set -eu
adb shell svc wifi disable
adb shell svc data disable
trap 'adb shell svc wifi enable; adb shell svc data enable' EXIT
for attempt in {1..20}; do
  if adb shell dumpsys connectivity | grep -q 'Active default network: none'; then break; fi
  sleep 1
done
adb shell dumpsys connectivity | grep 'Active default network: none'
pkg=com.example.mci_project
adb shell am instrument -w -r -e class "$pkg.ScheduledAlarmDeliveryTest" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/offline-alarm.txt
test "$(tr -d '\r' </tmp/offline-alarm.txt | grep -cx 'INSTRUMENTATION_STATUS_CODE: 0')" = 1
