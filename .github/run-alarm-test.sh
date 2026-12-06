set -eu
package=com.example.mci_project
./gradlew :app:testDebugUnitTest :app:installDebug :app:installDebugAndroidTest
# Run the alarm tests and the schedule editing flow on a fresh emulator.
adb shell am instrument -w -r -e class "$package.ScheduledAlarmDeliveryTest,$package.LifeGuideFlowTest,$package.ExampleInstrumentedTest" "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/alarm-result.txt
# Code 0 denotes an executed, passing test. A skipped test has a different code.
test "$(tr -d '\r' </tmp/alarm-result.txt | grep -cx 'INSTRUMENTATION_STATUS_CODE: 0')" = 4
