set -euo pipefail
first=$(adb devices | awk '/emulator-.*device$/{print $1;exit}')
second=emulator-5556
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
manager=$(find "$ANDROID_HOME/cmdline-tools" -name avdmanager | head -1)
echo no | "$manager" create avd -n family --package 'system-images;android-30;default;x86_64'
"$ANDROID_HOME/emulator/emulator" -avd family -port 5556 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 1536 -partition-size 2048 >/tmp/family-boot.log 2>&1 &
trap 'tail -25 /tmp/family-boot.log; adb -s "$second" emu kill || true' EXIT
timeout 180 adb -s "$second" wait-for-device
for attempt in {1..180}; do
  if [[ $(adb -s "$second" shell getprop sys.boot_completed | tr -d '\r') == 1 ]]; then break; fi
  sleep 1
done
pkg=com.example.mci_project
for device in "$first" "$second"; do
  adb -s "$device" shell input keyevent 82
  adb -s "$device" reverse tcp:8080 tcp:8080
  adb -s "$device" reverse tcp:9099 tcp:9099
  adb -s "$device" install -r app/build/outputs/apk/debug/app-debug.apk
  adb -s "$device" install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
done
curl --fail -LsS --retry 3 https://github.com/espeak-ng/espeak-ng/releases/download/1.52.0/espeak-1.52.0-signed.apk -o /tmp/espeak.apk
adb -s "$first" install -r /tmp/espeak.apk
engine=$(adb -s "$first" shell pm list packages | grep -i espeak | cut -d: -f2 | tr -d '\r')
adb -s "$first" shell settings put secure tts_default_synth "$engine"
adb -s "$first" shell monkey -p "$engine" 1
sleep 4
adb -s "$first" shell input keyevent 3
create_user() {
  curl -fsS -H 'Content-Type: application/json' -d "{\"email\":\"$1@example.test\",\"password\":\"demo-only-123\",\"returnSecureToken\":true}" 'http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-test-key' | jq -er .localId
}
elder=$(create_user elder)
family=$(create_user family)
due=$(( ($(date +%s) / 60 + 3) * 60000 ))
run_test() {
  adb -s "$1" shell am instrument -w -r -e elder "$elder" -e family "$family" -e due "$due" -e class "$pkg.FamilyDeviceTest#$2" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee "/tmp/$2.txt"
  grep -qx 'INSTRUMENTATION_STATUS_CODE: 0' <(tr -d '\r' <"/tmp/$2.txt")
}
adb -s "$first" logcat -c
run_test "$first" elderReceivesEdit &
elder_test=$!
for attempt in {1..65}; do
  if adb -s "$first" logcat -d -s LifeDeviceTest | grep -q ELDER_READY; then break; fi
  if ! kill -0 "$elder_test" 2>/dev/null; then wait "$elder_test"; exit 1; fi
  sleep 1
done
run_test "$second" familyEditsSchedule
wait "$elder_test"

adb -s "$first" shell am instrument -w -r -e class "$pkg.FamilyPermissionTest" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/family-permissions.txt
test "$(tr -d '\r' </tmp/family-permissions.txt | grep -cx 'INSTRUMENTATION_STATUS_CODE: 0')" = 2
