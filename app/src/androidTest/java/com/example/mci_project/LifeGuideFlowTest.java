package com.example.mci_project;

import static androidx.test.espresso.Espresso.closeSoftKeyboard;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.NotificationManager;
import android.content.*;
import android.os.SystemClock;
import android.util.Log;
import android.view.*;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.Test;

public class LifeGuideFlowTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private final ScheduleStore store = new ScheduleStore(context);

  @Test
  public void addRepeatReopenCompleteAndDeleteSchedule() {
    String title = "검증용 산책 " + System.nanoTime(), updatedTitle = title + " 수정";
    try {
      try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
        onView(withText("일정 관리")).perform(scrollTo(), click());
        onView(withText("새 일정 추가")).perform(scrollTo(), click());
        onView(withHint("예: 산책")).perform(scrollTo(), replaceText(title));
        onView(withHint("겉옷을 입어요\n휴대폰을 챙겨요")).perform(scrollTo(), replaceText("겉옷 입기\n휴대폰 챙기기"));
        closeSoftKeyboard();
        onView(withText("매일")).perform(scrollTo(), click());
        onView(withText("저장")).perform(click());
        onView(withText(title)).check(matches(isDisplayed()));
        onView(allOf(withText("수정"), withParent(withParent(hasDescendant(withText(title))))))
            .perform(scrollTo(), click());
        onView(withHint("예: 산책")).perform(scrollTo(), replaceText(updatedTitle));
        closeSoftKeyboard();
        onView(withText("저장")).perform(click());
        onView(withText(updatedTitle)).check(matches(isDisplayed()));
      }
      LifeSchedule saved =
          store.all().stream().filter(item -> item.title.equals(updatedTitle)).findFirst().get();
      assertEquals(Repeat.DAILY, saved.repeat);
      assertEquals(Arrays.asList("겉옷 입기", "휴대폰 챙기기"), saved.steps);
      assertNotNull(saved.nextAlarm(System.currentTimeMillis()));
      Intent intent = new Intent(context, MainActivity.class).putExtra(Reminders.ID, saved.id);
      try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
        onView(withText("겉옷 입기")).check(matches(isDisplayed()));
        onView(withText("다시 듣기")).perform(scrollTo(), click());
        String[] outcome = {null};
        assertTrue(
            eventually(
                150,
                () -> {
                  scenario.onActivity(
                      activity -> outcome[0] = voiceOutcome(activity.getWindow().getDecorView()));
                  return outcome[0] != null;
                }));
        Log.i("LifeGuideSmoke", "Voice outcome: " + outcome[0]);
        onView(withText("다음 단계")).perform(scrollTo(), click());
        onView(withText("휴대폰 챙기기")).check(matches(isDisplayed()));
        onView(withText("확인했어요")).perform(scrollTo(), click());
        assertTrue(store.isDone(saved.id, LifeSchedule.dayKey(Calendar.getInstance())));
        onView(withText("일정 관리")).perform(scrollTo(), click());
        onView(allOf(withText("삭제"), withParent(withParent(hasDescendant(withText(updatedTitle))))))
            .perform(scrollTo(), click());
        onView(allOf(withText("삭제"), withParent(withClassName(endsWith("ButtonBarLayout")))))
            .perform(click());
      }
      for (LifeSchedule item : store.all()) assertNotEquals(saved.id, item.id);
    } finally {
      for (LifeSchedule item : store.all())
        if (item.title.equals(title) || item.title.equals(updatedTitle)) store.remove(item.id);
    }
  }

  private String voiceOutcome(View view) {
    if (view.getVisibility() != View.VISIBLE) return null;
    if (view instanceof TextView) {
      String text = ((TextView) view).getText().toString();
      if (text.equals("음성 안내를 읽었어요.")
          || text.startsWith("음성 재생에 실패")
          || text.startsWith("한국어 음성 데이터가 필요")
          || text.startsWith("음성 안내를 시작할 수 없어요")) return text;
    }
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        String found = voiceOutcome(group.getChildAt(i));
        if (found != null) return found;
      }
    }
    return null;
  }

  private boolean eventually(int attempts, BooleanSupplier check) {
    for (int i = 0; i < attempts; i++) {
      if (check.getAsBoolean()) return true;
      SystemClock.sleep(100);
    }
    return false;
  }

  @Test
  public void notificationCanBeConfirmedOrPaused() {
    assumeTrue(Reminders.canNotify(context));
    NotificationManager manager = context.getSystemService(NotificationManager.class);
    Calendar now = Calendar.getInstance();
    now.set(Calendar.SECOND, 0);
    now.set(Calendar.MILLISECOND, 0);
    String date = LifeSchedule.dayKey(now), id = UUID.randomUUID().toString();
    LifeSchedule item =
        new LifeSchedule(
            id,
            "검증용 알림",
            date,
            now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE),
            Repeat.DAILY,
            Collections.emptyList(),
            true);
    BooleanSupplier present =
        () ->
            Arrays.stream(manager.getActiveNotifications())
                .anyMatch(n -> ("device:" + id).equals(n.getTag()));
    try {
      store.put(item);
      Reminders.fire(context, item, now.getTimeInMillis(), null);
      assertTrue(eventually(20, present));
      new ReminderReceiver()
          .onReceive(
              context,
              new Intent(Reminders.CONFIRM)
                  .putExtra(Reminders.ID, id)
                  .putExtra(Reminders.DATE, date));
      assertTrue(store.isDone(id, date));
      assertTrue(eventually(20, () -> !present.getAsBoolean()));
      new ReminderReceiver()
          .onReceive(context, new Intent(Reminders.PAUSE).putExtra(Reminders.ID, id));
      LifeSchedule paused = store.all().stream().filter(s -> s.id.equals(id)).findFirst().get();
      assertFalse(paused.reminder);
    } finally {
      Reminders.cancel(context, id);
      store.remove(id);
    }
  }
}
