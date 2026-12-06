package com.example.mci_project;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.*;
import android.content.Context;
import android.os.*;
import android.service.notification.StatusBarNotification;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ScheduledAlarmDeliveryTest {
  @Test
  public void reminderAppearsAtTheScheduledMinuteWithoutOpeningActivity() {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    assumeTrue("알림 권한이 필요합니다.", Reminders.canNotify(context));
    assumeTrue("정확한 알람 권한이 필요합니다.", Reminders.canBeExact(context));
    Calendar due = Calendar.getInstance();
    due.add(Calendar.MINUTE, 1);
    due.set(Calendar.SECOND, 0);
    due.set(Calendar.MILLISECOND, 0);
    if (due.getTimeInMillis() - System.currentTimeMillis() < 15000) due.add(Calendar.MINUTE, 1);
    String id = UUID.randomUUID().toString();
    LifeSchedule item =
        new LifeSchedule(
            id,
            "12주차 실제 예약 알림 테스트",
            LifeSchedule.dayKey(due),
            due.get(Calendar.HOUR_OF_DAY) * 60 + due.get(Calendar.MINUTE),
            Repeat.ONCE,
            Collections.emptyList(),
            true);
    ScheduleStore store = new ScheduleStore(context);
    NotificationManager manager = context.getSystemService(NotificationManager.class);
    try {
      store.put(item);
      Reminders.schedule(context, item);
      long deadline =
          SystemClock.elapsedRealtime()
              + Math.max(0, due.getTimeInMillis() - System.currentTimeMillis())
              + 25000;
      while (SystemClock.elapsedRealtime() < deadline) {
        for (StatusBarNotification posted : manager.getActiveNotifications()) {
          if (!("device:" + id).equals(posted.getTag())) continue;
          Notification notification = posted.getNotification();
          assertTrue(
              notification
                  .extras
                  .getCharSequence(Notification.EXTRA_TEXT)
                  .toString()
                  .contains(item.title));
          if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel =
                manager.getNotificationChannel(notification.getChannelId());
            assertNotNull(channel);
            assertNotNull(channel.getSound());
          }
          long delay = posted.getPostTime() - due.getTimeInMillis();
          assertTrue("알림 지연 " + delay + "ms", delay >= 0 && delay <= 25000);
          return;
        }
        SystemClock.sleep(400);
      }
      fail("예약 시각 이후에도 생활 일정 알림이 나타나지 않았습니다.");
    } finally {
      Reminders.cancel(context, id);
      store.remove(id);
    }
  }
}
