package com.example.mci_project

import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.UUID

/**
 * 12주차 / 19: AlarmManager가 실제 예약 시각에 ReminderReceiver를 실행하는지 확인.
 *
 * 기존 LifeGuideFlowTest.notificationCanBeConfirmedOrPaused는 fire()를 직접 호출한다.
 * 이 테스트는 직접 호출하지 않고 OS가 예약한 알림을 전달할 때까지 기다린다.
 *
 * 실행 조건: 실제 Android 기기(또는 알람을 지원하는 에뮬레이터), 알림 권한,
 * Android 12+의 정확한 알람 권한. 조건이 부족하면 테스트를 건너뛴다.
 * 알림 소리가 실제 들리는지는 기기 음량/방해금지 설정에 따라 수동 점검한다.
 */
@RunWith(AndroidJUnit4::class)
class ScheduledAlarmDeliveryTest {
    @Test
    fun reminderAppearsAtTheScheduledMinuteWithoutOpeningActivity() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("알림 권한이 필요합니다.", Reminders.canNotify(context))
        assumeTrue("정확한 알람 권한이 필요합니다.", Reminders.canBeExact(context))

        val due = Calendar.getInstance().apply {
            add(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            // 바로 다음 분이 너무 가까우면 등록 전에 시간이 지날 수 있음.
            if (timeInMillis - System.currentTimeMillis() < 15_000L) {
                add(Calendar.MINUTE, 1)
            }
        }
        val id = UUID.randomUUID().toString()
        val item = LifeSchedule(
            id = id,
            title = "12주차 실제 예약 알림 테스트",
            date = dayKey(due),
            minutes = due.get(Calendar.HOUR_OF_DAY) * 60 + due.get(Calendar.MINUTE),
            repeat = Repeat.ONCE,
            steps = emptyList(),
            reminder = true
        )
        val store = ScheduleStore(context)
        val manager = context.getSystemService(NotificationManager::class.java)

        try {
            store.put(item)
            Reminders.schedule(context, item)
            // Activity를 실행하지 않은 상태에서 OS 예약 알림의 전달을 관찰.
            val deadline = SystemClock.elapsedRealtime() +
                (due.timeInMillis - System.currentTimeMillis()).coerceAtLeast(0L) + 25_000L
            var posted: android.service.notification.StatusBarNotification? = null
            while (SystemClock.elapsedRealtime() < deadline) {
                for (notification in manager.activeNotifications) {
                    if (notification.tag == "device:$id") {
                        posted = notification
                        break
                    }
                }
                if (posted != null) break
                SystemClock.sleep(400)
            }
            if (posted == null) {
                throw AssertionError("예약 시각 이후에도 생활 일정 알림이 나타나지 않았습니다.")
            }
            val notification = posted.notification
            assertTrue("알림 내용에 일정 이름이 필요합니다.",
                notification.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().contains(item.title))
            if (Build.VERSION.SDK_INT >= 26) {
                val channel = manager.getNotificationChannel(notification.channelId)
                assertTrue("알림 채널에 소리가 설정되어야 합니다.", channel?.sound != null)
            }
            val delayMs = posted.postTime - due.timeInMillis
            assertTrue("예약 시각 대비 알림 게시 차이: ${delayMs}ms", delayMs in 0L..25_000L)
        } finally {
            Reminders.cancel(context, id)
            store.remove(id)
        }
    }
}
