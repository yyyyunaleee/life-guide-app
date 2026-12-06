package com.example.mci_project;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import java.util.*;

final class Reminders {
  static final String FIRE = "com.example.mci_project.REMINDER_FIRE",
      CONFIRM = "com.example.mci_project.REMINDER_CONFIRM",
      PAUSE = "com.example.mci_project.REMINDER_PAUSE";
  static final String ID = "schedule_id", DATE = "schedule_date";
  private static final String OWNER = "schedule_owner", AT = "alarm_at", CHANNEL = "life_schedule";
  private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

  static boolean canNotify(Context context) {
    if (Build.VERSION.SDK_INT >= 33
        && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return false;
    if (Build.VERSION.SDK_INT >= 26) {
      NotificationChannel channel =
          context.getSystemService(NotificationManager.class).getNotificationChannel(CHANNEL);
      if (channel != null && channel.getImportance() == NotificationManager.IMPORTANCE_NONE)
        return false;
    }
    return NotificationManagerCompat.from(context).areNotificationsEnabled();
  }

  static boolean canBeExact(Context context) {
    return Build.VERSION.SDK_INT < 31
        || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
  }

  private static String account(String owner) {
    return owner == null ? "device" : owner;
  }

  private static Uri uri(String authority, String owner, String id) {
    return new Uri.Builder()
        .scheme("life-guide")
        .authority(authority)
        .appendPath(account(owner))
        .appendPath(id)
        .build();
  }

  private static Intent intent(Context c, String action, String id, String owner) {
    return new Intent(c, ReminderReceiver.class)
        .setAction(action)
        .setData(uri("reminder", owner, id))
        .putExtra(ID, id)
        .putExtra(OWNER, owner);
  }

  static void cancel(Context c, String id) {
    cancel(c, id, null);
  }

  static void cancel(Context c, String id, String owner) {
    PendingIntent pending =
        PendingIntent.getBroadcast(
            c,
            0,
            intent(c, FIRE, id, owner),
            PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
    if (pending != null) {
      c.getSystemService(AlarmManager.class).cancel(pending);
      pending.cancel();
    }
    dismiss(c, id, owner);
  }

  static void dismiss(Context c, String id, String owner) {
    NotificationManagerCompat.from(c).cancel(account(owner) + ":" + id, 0);
  }

  static void schedule(Context c, LifeSchedule item) {
    schedule(c, item, null);
  }

  static void schedule(Context c, LifeSchedule item, String owner) {
    schedule(c, item, owner, System.currentTimeMillis());
  }

  private static void schedule(Context c, LifeSchedule item, String owner, long after) {
    if (!item.reminder || (owner != null && new ScheduleStore(c, owner).isPaused(item.id))) return;
    Long time = item.nextAlarm(after);
    if (time == null) return;
    PendingIntent pending =
        PendingIntent.getBroadcast(
            c, 0, intent(c, FIRE, item.id, owner).putExtra(AT, time.longValue()), FLAGS);
    AlarmManager manager = c.getSystemService(AlarmManager.class);
    if (canBeExact(c)) {
      try {
        manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
        return;
      } catch (SecurityException ignored) {
        /* 권한이 바뀌면 일반 알림을 예약한다. */
      }
    }
    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
  }

  static void fire(Context c, LifeSchedule item, long trigger, String owner) {
    if (!item.reminder || trigger <= 0 || !Objects.equals(item.nextAlarm(trigger - 1), trigger))
      return;
    schedule(c, item, owner, Math.max(System.currentTimeMillis(), trigger));
    Calendar date = Calendar.getInstance();
    date.setTimeInMillis(trigger);
    String day = LifeSchedule.dayKey(date);
    ScheduleStore store = new ScheduleStore(c, owner);
    if (!day.equals(LifeSchedule.dayKey(Calendar.getInstance()))
        || store.isDone(item.id, day)
        || store.isPaused(item.id)) return;
    if (Build.VERSION.SDK_INT >= 26)
      c.getSystemService(NotificationManager.class)
          .createNotificationChannel(
              new NotificationChannel(CHANNEL, "생활 일정 알림", NotificationManager.IMPORTANCE_HIGH));
    if (!canNotify(c)) return;
    Intent open =
        new Intent(c, MainActivity.class)
            .setData(uri("open", owner, item.id))
            .putExtra(ID, item.id)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    Notification notification =
        new NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("생활 일정 안내")
            .setContentText(item.timeLabel() + " " + item.title)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .setContentIntent(PendingIntent.getActivity(c, 0, open, FLAGS))
            .addAction(0, "확인", action(c, CONFIRM, item.id, owner, day))
            .addAction(0, "알림 끄기", action(c, PAUSE, item.id, owner, day))
            .setAutoCancel(true)
            .build();
    try {
      NotificationManagerCompat.from(c).notify(account(owner) + ":" + item.id, 0, notification);
    } catch (SecurityException ignored) {
      /* 알림을 표시하기 전에 권한이 취소된 경우 */
    }
  }

  private static PendingIntent action(Context c, String name, String id, String owner, String day) {
    return PendingIntent.getBroadcast(c, 0, intent(c, name, id, owner).putExtra(DATE, day), FLAGS);
  }

  private static void restore(Context c, String owner) {
    for (LifeSchedule item : new ScheduleStore(c, owner).all()) {
      cancel(c, item.id, owner);
      schedule(c, item, owner);
    }
  }

  static void handle(Context c, Intent intent) {
    String action = intent.getAction();
    if (action == null) return;
    switch (action) {
      case Intent.ACTION_BOOT_COMPLETED:
      case Intent.ACTION_TIME_CHANGED:
      case Intent.ACTION_TIMEZONE_CHANGED:
      case AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED:
        String uid = FirebaseLifeSchedules.uid(c);
        if (uid != null) restore(c, uid);
        restore(c, null);
        return;
      case FIRE:
      case CONFIRM:
      case PAUSE:
        break;
      default:
        return;
    }
    String owner = intent.getStringExtra(OWNER);
    if (owner != null && !owner.equals(FirebaseLifeSchedules.uid(c))) return;
    ScheduleStore store = new ScheduleStore(c, owner);
    for (LifeSchedule item : store.all()) {
      if (!item.id.equals(intent.getStringExtra(ID))) continue;
      if (FIRE.equals(action)) fire(c, item, intent.getLongExtra(AT, 0), owner);
      else if (CONFIRM.equals(action)) {
        String date = intent.getStringExtra(DATE);
        if (date != null) {
          store.markDone(item.id, date);
          dismiss(c, item.id, owner);
        }
      } else {
        if (owner == null)
          store.put(
              new LifeSchedule(
                  item.id, item.title, item.date, item.minutes, item.repeat, item.steps, false));
        else store.pauseReminder(item.id);
        cancel(c, item.id, owner);
      }
      return;
    }
  }
}
