package com.example.mci_project;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

import android.app.NotificationManager;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.View;
import android.widget.TimePicker;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.*;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.*;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.hamcrest.Matcher;
import org.junit.*;

public class FamilyDeviceTest {
  private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
  private final Bundle args = InstrumentationRegistry.getArguments();
  private final Calendar due = Calendar.getInstance();
  private String time, elderId, familyId;
  private int originalMinutes;

  @Before
  public void setUp() {
    due.setTimeInMillis(Long.parseLong(args.getString("due")));
    int minutes = due.get(Calendar.HOUR_OF_DAY) * 60 + due.get(Calendar.MINUTE);
    time = LifeSchedule.timeLabel(minutes);
    originalMinutes = (minutes + 1439) % (24 * 60);
    elderId = args.getString("elder");
    familyId = args.getString("family");
  }

  private FirebaseFirestore login(String role) throws Exception {
    FirebaseOptions options =
        new FirebaseOptions.Builder()
            .setProjectId("demo-life-guide")
            .setApplicationId("1:1234567890:android:abcdef")
            .setApiKey("demo-test-key")
            .build();
    FirebaseApp app = FirebaseApp.initializeApp(context, options);
    FirebaseAuth auth = FirebaseAuth.getInstance(app);
    auth.useEmulator("127.0.0.1", 9099);
    FirebaseFirestore db = FirebaseFirestore.getInstance(app);
    db.useEmulator("127.0.0.1", 8080);
    Tasks.await(
        auth.signInWithEmailAndPassword(role + "@example.test", "demo-only-123"),
        30,
        TimeUnit.SECONDS);
    assertEquals(role.equals("elder") ? elderId : familyId, auth.getUid());
    return db;
  }

  private void waitForText(String text) {
    waitForText(text, 45);
  }

  private void waitForText(String text, int seconds) {
    for (int i = 0; i < seconds * 2; i++) {
      try {
        onView(withText(text)).check(matches(isDisplayed()));
        return;
      } catch (NoMatchingViewException e) {
        SystemClock.sleep(500);
      }
    }
    onView(withText(text)).check(matches(isDisplayed()));
  }

  @Test
  public void elderReceivesEdit() throws Exception {
    DocumentReference owner = login("elder").collection("lifeGuideUsers").document(elderId);
    Tasks.await(
        owner
            .collection("scheduleEditors")
            .document(familyId)
            .set(Collections.singletonMap("active", true)));
    Map<String, Object> data = new HashMap<>();
    data.put("title", "산책 준비");
    Calendar original = (Calendar) due.clone();
    original.add(Calendar.MINUTE, -1);
    data.put("date", LifeSchedule.dayKey(original));
    data.put("minutes", originalMinutes);
    data.put("steps", Collections.singletonList("외투를 입어요"));
    data.put("repeat", "DAILY");
    data.put("reminder", true);
    Tasks.await(owner.collection("schedules").document("walk").set(data));
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
      waitForText("산책 준비");
    }
    // 가족이 수정하기 전에 어르신 화면을 완전히 닫는다.
    assertTrue(System.currentTimeMillis() < original.getTimeInMillis());
    Log.i("LifeDeviceTest", "ELDER_READY");
    NotificationManager manager = context.getSystemService(NotificationManager.class);
    while (System.currentTimeMillis() < due.getTimeInMillis() + 25000) {
      for (StatusBarNotification alarm : manager.getActiveNotifications()) {
        if (!(elderId + ":walk").equals(alarm.getTag())) continue;
        long delay = alarm.getPostTime() - due.getTimeInMillis();
        assertTrue(delay >= 0 && delay <= 25000);
        assertTrue(
            alarm
                .getNotification()
                .extras
                .getCharSequence("android.text")
                .toString()
                .contains("저녁 산책"));
        try (ActivityScenario<MainActivity> reopened = ActivityScenario.launch(MainActivity.class)) {
          waitForText("저녁 산책", 90);
          waitForText(time);
          onView(withText("안내 시작")).perform(scrollTo(), click());
          onView(withText("다시 듣기")).perform(scrollTo(), click());
          waitForText("음성 안내를 읽었어요.");
        }
        return;
      }
      SystemClock.sleep(300);
    }
    fail("변경 시각에 어르신 알림이 게시되지 않음");
  }

  @Test
  public void familyEditsSchedule() throws Exception {
    login("family");
    Intent intent =
        new Intent(context, MainActivity.class).putExtra(FirebaseLifeSchedules.ELDER_UID, elderId);
    try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(intent)) {
      waitForText("산책 준비");
      onView(withText("수정")).perform(scrollTo(), click());
      onView(withHint("예: 산책")).perform(replaceText("저녁 산책"), closeSoftKeyboard());
      onView(withText(LifeSchedule.timeLabel(originalMinutes))).perform(scrollTo(), click());
      onView(isAssignableFrom(TimePicker.class))
          .perform(
              new ViewAction() {
                public String getDescription() {
                  return "검증할 시각 선택";
                }

                public Matcher<View> getConstraints() {
                  return isAssignableFrom(TimePicker.class);
                }

                public void perform(UiController ui, View view) {
                  TimePicker picker = (TimePicker) view;
                  picker.setHour(due.get(Calendar.HOUR_OF_DAY));
                  picker.setMinute(due.get(Calendar.MINUTE));
                  ui.loopMainThreadUntilIdle();
                }
              });
      onView(withId(android.R.id.button1)).perform(click());
      onView(withText("저장")).perform(scrollTo(), click());
      waitForText("저녁 산책");
      Calendar original = (Calendar) due.clone();
      original.add(Calendar.MINUTE, -1);
      waitForText(LifeSchedule.dayKey(original) + " · " + time + " · 매일");
      assertTrue("가족 수정이 원래 알림 시각보다 늦음", System.currentTimeMillis() < original.getTimeInMillis());
    }
  }
}
