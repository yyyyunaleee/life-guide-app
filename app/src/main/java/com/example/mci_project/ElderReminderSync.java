package com.example.mci_project;

import android.content.Context;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.ListenerRegistration;
import java.util.*;

// 화면을 닫아도 로그인한 어르신 기기의 예약을 갱신한다.
public final class ElderReminderSync {
  private static String owner;
  private static ListenerRegistration schedules;
  private static FirebaseAuth.AuthStateListener accountListener;

  public static void start(Context screen) {
    Context context = screen.getApplicationContext();
    FirebaseApp app = FirebaseLifeSchedules.app(context);
    if (app == null) return;
    FirebaseAuth auth = FirebaseAuth.getInstance(app);
    String uid = auth.getUid();
    if (uid == null || uid.equals(owner)) return;
    stop(context, auth);
    owner = uid;
    accountListener = current -> {
      if (uid.equals(owner) && !uid.equals(current.getUid())) stop(context, auth);
    };
    auth.addAuthStateListener(accountListener);
    schedules = new FirebaseLifeSchedules(app, uid).listen((items, error) -> {
      if (items != null && uid.equals(owner) && uid.equals(auth.getUid())) {
        update(context, uid, items);
      }
    });
  }

  private static void stop(Context context, FirebaseAuth auth) {
    if (schedules != null) schedules.remove();
    if (accountListener != null) auth.removeAuthStateListener(accountListener);
    if (owner != null) {
      ScheduleStore store = new ScheduleStore(context, owner);
      for (LifeSchedule item : store.all()) Reminders.cancel(context, item.id, owner);
      store.replace(Collections.emptyList());
    }
    owner = null;
    schedules = null;
    accountListener = null;
  }

  private static void update(Context context, String uid, List<LifeSchedule> items) {
    ScheduleStore mirror = new ScheduleStore(context, uid);
    List<LifeSchedule> previous = mirror.all();
    Set<LifeSchedule> received = new HashSet<>(items), old = new HashSet<>(previous);
    for (LifeSchedule item : previous)
      if (!received.contains(item)) Reminders.cancel(context, item.id, uid);
    mirror.replace(items);
    for (LifeSchedule item : items) if (!old.contains(item)) Reminders.schedule(context, item, uid);
  }
}
