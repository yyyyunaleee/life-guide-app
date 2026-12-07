package com.example.mci_project;

import static org.junit.Assert.*;
import android.app.NotificationManager;
import android.content.Context;
import android.service.notification.StatusBarNotification;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Calendar;
import java.util.Collections;
import org.junit.Test;

public class AlarmExceptionTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

  @Test public void prepareScheduleForRestart() {
    Calendar due = Calendar.getInstance();
    due.setTimeInMillis(Long.parseLong(InstrumentationRegistry.getArguments().getString("due")));
    int minutes = due.get(Calendar.HOUR_OF_DAY) * 60 + due.get(Calendar.MINUTE);
    LifeSchedule item = new LifeSchedule("restart-test", "재시작 알림", LifeSchedule.dayKey(due),
        minutes, Repeat.ONCE, Collections.emptyList(), true);
    assertTrue(Reminders.canNotify(context));
    assertTrue(Reminders.canBeExact(context));
    new ScheduleStore(context).put(item);
    // 테스트가 끝나면 프로세스가 바로 종료되므로 앞선 일정 저장이 끝날 때까지 기다린다.
    assertTrue(context.getSharedPreferences("life_guide", Context.MODE_PRIVATE).edit().commit());
    Reminders.schedule(context, item);
  }

  @Test public void deniedPermissionBlocksNotification() {
    assertFalse(Reminders.canNotify(context));
    Calendar now = Calendar.getInstance();
    now.set(Calendar.SECOND, 0);
    now.set(Calendar.MILLISECOND, 0);
    int minutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
    LifeSchedule item = new LifeSchedule("denied-test", "권한 거부 알림", LifeSchedule.dayKey(now),
        minutes, Repeat.ONCE, Collections.emptyList(), true);
    Reminders.fire(context, item, now.getTimeInMillis(), null);
    NotificationManager manager = context.getSystemService(NotificationManager.class);
    for (StatusBarNotification notice : manager.getActiveNotifications()) {
      assertNotEquals("device:denied-test", notice.getTag());
    }
  }
}
