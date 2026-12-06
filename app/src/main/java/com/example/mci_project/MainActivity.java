package com.example.mci_project;

import static com.example.mci_project.LifeSchedule.*;

import android.Manifest;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.speech.tts.*;
import android.text.*;
import android.view.View;
import android.widget.*;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.*;
import androidx.core.view.*;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.ListenerRegistration;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends AppCompatActivity {
  private ScheduleStore store;
  private LifeWeather weather;
  private final ExecutorService weatherWorker = Executors.newSingleThreadExecutor();
  private TextView weatherTitle, weatherStatus, speechStatus;
  private boolean weatherLoading, weatherFailed, managing, wasExact, voiceReady;
  private String guideId,
      pendingSpeech,
      activeUtterance,
      sessionUid,
      elderUid,
      sharedStatus,
      cloudUpdate;
  private int guideStep, connectionGeneration;
  private TextToSpeech voice;
  private FirebaseAuth auth;
  private FirebaseLifeSchedules shared;
  private ListenerRegistration subscription;
  private List<LifeSchedule> sharedSchedules;
  private final FirebaseAuth.AuthStateListener authListener = ignored -> connectSharedSchedules();

  private String familyTarget() {
    return getIntent().getStringExtra(FirebaseLifeSchedules.ELDER_UID);
  }

  private String cloudOwner() {
    return Objects.equals(elderUid, sessionUid) ? elderUid : null;
  }

  private boolean isFamily() {
    return elderUid != null && !elderUid.equals(sessionUid);
  }

  private ScheduleStore localStatus() {
    String owner = cloudOwner();
    return owner == null ? store : new ScheduleStore(this, owner);
  }

  private final int ink = Color.rgb(21, 43, 64),
      muted = Color.rgb(65, 85, 105),
      accent = Color.rgb(0, 87, 81),
      pageColor = Color.rgb(245, 247, 250),
      hero = Color.rgb(224, 244, 237);
  private final ActivityResultLauncher<String> notificationPermission =
      registerForActivityResult(
          new ActivityResultContracts.RequestPermission(),
          granted -> {
            if (granted) offerExactAlarmPermission();
            else message("알림을 받으려면 휴대폰 설정에서 알림을 허용해 주세요.");
          });

  @Override
  protected void onCreate(Bundle state) {
    super.onCreate(state);
    store = new ScheduleStore(this);
    weather = new LifeWeather(this);
    if (getSupportActionBar() != null) getSupportActionBar().hide();
    guideId = state == null ? null : state.getString("guide");
    if (guideId == null) guideId = getIntent().getStringExtra(Reminders.ID);
    guideStep = state == null ? 0 : state.getInt("step");
    managing = familyTarget() != null || (state != null && state.getBoolean("managing"));
    wasExact = Reminders.canBeExact(this);
    FirebaseApp app = FirebaseLifeSchedules.app(this);
    if (app != null) auth = FirebaseAuth.getInstance(app);
    getOnBackPressedDispatcher()
        .addCallback(
            this,
            new OnBackPressedCallback(true) {
              @Override
              public void handleOnBackPressed() {
                if (managing || guideId != null) goHome();
                else finish();
              }
            });
  }

  @Override
  protected void onStart() {
    super.onStart();
    if (auth != null) auth.addAuthStateListener(authListener);
  }

  @Override
  protected void onResume() {
    super.onResume();
    boolean exact = Reminders.canBeExact(this);
    if (exact && !wasExact) {
      for (LifeSchedule item : store.all()) Reminders.schedule(this, item);
      String owner = cloudOwner();
      if (owner != null)
        for (LifeSchedule item : localStatus().all()) Reminders.schedule(this, item, owner);
    }
    wasExact = exact;
    render();
  }

  @Override
  protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    guideId = intent.getStringExtra(Reminders.ID);
    guideStep = 0;
    managing = familyTarget() != null;
    connectSharedSchedules();
  }

  @Override
  protected void onSaveInstanceState(Bundle state) {
    state.putString("guide", guideId);
    state.putInt("step", guideStep);
    state.putBoolean("managing", managing);
    super.onSaveInstanceState(state);
  }

  @Override
  protected void onStop() {
    if (auth != null) auth.removeAuthStateListener(authListener);
    if (subscription != null) subscription.remove();
    subscription = null;
    connectionGeneration++;
    stopSpeech();
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    if (voice != null) voice.shutdown();
    weatherWorker.shutdownNow();
    super.onDestroy();
  }

  private void connectSharedSchedules() {
    if (subscription != null) subscription.remove();
    subscription = null;
    int generation = ++connectionGeneration;
    String uid =
        auth == null || auth.getCurrentUser() == null ? null : auth.getCurrentUser().getUid();
    String target = familyTarget() == null ? uid : familyTarget();
    if (!Objects.equals(sessionUid, uid) || !Objects.equals(elderUid, target)) {
      String previous = cloudOwner();
      if (previous != null)
        for (LifeSchedule item : new ScheduleStore(this, previous).all())
          Reminders.cancel(this, item.id, previous);
      sharedSchedules = null;
      cloudUpdate = null;
    }
    sessionUid = uid;
    elderUid = target;
    FirebaseApp app = FirebaseLifeSchedules.app(this);
    if (uid == null || target == null || app == null) {
      shared = null;
      sharedStatus = familyTarget() == null ? null : "가족 계정으로 로그인하고 연결을 완료해 주세요.";
      render();
      return;
    }
    shared = new FirebaseLifeSchedules(app, target);
    sharedStatus = "공유 일정을 불러오는 중";
    render();
    subscription =
        shared.listen(
            (items, error) -> {
              if (generation != connectionGeneration || isFinishing()) return;
              if (items != null
                  && sharedSchedules != null
                  && !new HashSet<>(items).equals(new HashSet<>(sharedSchedules)))
                cloudUpdate = "공유 일정이 갱신됐어요.";
              sharedSchedules = items;
              sharedStatus = error;
              if (items != null && uid.equals(cloudOwner())) mirrorOwnerSchedules(uid, items);
              render();
            });
  }

  private void mirrorOwnerSchedules(String uid, List<LifeSchedule> items) {
    ScheduleStore mirror = new ScheduleStore(this, uid);
    List<LifeSchedule> previous = mirror.all();
    Set<LifeSchedule> received = new HashSet<>(items), old = new HashSet<>(previous);
    for (LifeSchedule item : previous)
      if (!received.contains(item)) Reminders.cancel(this, item.id, uid);
    mirror.replace(items);
    for (LifeSchedule item : items) if (!old.contains(item)) Reminders.schedule(this, item, uid);
  }

  private void render() {
    if (sharedSchedules == null && (shared != null || familyTarget() != null)) {
      LinearLayout page = screen("공유 생활 일정");
      page.addView(
          label(sharedStatus == null ? "공유 일정을 불러오는 중" : sharedStatus, 20, muted), spacing(12));
      page.addView(button("다시 연결", this::connectSharedSchedules), spacing(10));
      if (familyTarget() != null) page.addView(button("닫기", this::finish), spacing(8));
      return;
    }
    List<LifeSchedule> schedules = sharedSchedules == null ? store.all() : sharedSchedules;
    for (LifeSchedule item : schedules)
      if (item.id.equals(guideId)) {
        showGuide(item);
        return;
      }
    if (managing || isFamily()) showManagement(schedules);
    else showHome(schedules);
  }

  private void showHome(List<LifeSchedule> schedules) {
    Calendar now = Calendar.getInstance();
    String today = dayKey(now);
    int nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
    List<LifeSchedule> list = new ArrayList<>();
    for (LifeSchedule item : schedules) if (item.occursOn(now)) list.add(item);
    list.sort(Comparator.comparingInt(item -> item.minutes));
    LifeSchedule next = null;
    for (LifeSchedule item : list) {
      if (localStatus().isDone(item.id, today)) continue;
      if (next == null) next = item;
      if (item.minutes >= nowMinutes) {
        next = item;
        break;
      }
    }
    LinearLayout page = screen("오늘의 생활 가이드");
    page.addView(label(formatDate("M월 d일 EEEE", now), 22, muted), spacing(8));
    if (cloudUpdate != null) page.addView(label(cloudUpdate, 17, accent), spacing(6));
    LinearLayout weatherCard = card(Color.WHITE);
    weatherCard.addView(label("오늘의 날씨", 20, ink, true, true));
    weatherTitle = label("", 22, ink, true, false);
    weatherCard.addView(weatherTitle, spacing(6));
    weatherStatus = label("", 16, muted);
    weatherCard.addView(weatherStatus, spacing(5));
    LinearLayout actions = row();
    actions.addView(button("지역 선택", this::selectWeatherCity), equal());
    actions.addView(button("날씨 새로고침", () -> refreshWeather(true)), equal());
    weatherCard.addView(actions, spacing(4));
    page.addView(weatherCard, spacing(18));
    refreshWeather(false);
    LinearLayout nextCard = card(hero);
    nextCard.addView(
        label(
            next != null && next.minutes <= nowMinutes ? "지금 할 일" : "다음 할 일",
            20,
            accent,
            true,
            true));
    if (next == null) nextCard.addView(label("오늘 남은 일정이 없어요", 25, ink, true, false), spacing(8));
    else {
      LifeSchedule selected = next;
      nextCard.addView(label(next.timeLabel(), 22, accent), spacing(8));
      nextCard.addView(label(next.title, 30, ink, true, false), spacing(3));
      nextCard.addView(
          button(
              "안내 시작",
              true,
              () -> {
                guideId = selected.id;
                guideStep = 0;
                render();
              }),
          spacing(8));
    }
    page.addView(nextCard, spacing(14));
    page.addView(label("오늘 일정", 24, ink, true, true), spacing(20));
    LinearLayout scheduleCard = card(Color.WHITE);
    if (list.isEmpty()) scheduleCard.addView(label("등록된 일정이 없어요", 19, muted));
    for (LifeSchedule item : list) {
      String done = localStatus().isDone(item.id, today) ? " · 확인 완료" : "";
      scheduleCard.addView(label(item.timeLabel() + "  " + item.title + done, 20, ink), spacing(5));
    }
    page.addView(scheduleCard, spacing(10));
    page.addView(
        button(
            "일정 관리",
            true,
            () -> {
              managing = true;
              render();
            }),
        spacing(10));
  }

  private void showManagement(List<LifeSchedule> schedules) {
    LinearLayout page = screen(isFamily() ? "가족 생활 일정 관리" : "생활 일정 관리");
    page.addView(
        button(
            isFamily() ? "닫기" : "오늘 화면으로",
            () -> {
              if (isFamily()) finish();
              else goHome();
            }),
        spacing(8));
    if (cloudUpdate != null) page.addView(label(cloudUpdate, 17, accent), spacing(6));
    page.addView(button("새 일정 추가", true, () -> editSchedule(null)), spacing(10));
    if (schedules.isEmpty()) page.addView(label("첫 일정을 추가해 주세요.", 20, muted), spacing(18));
    List<LifeSchedule> sorted = new ArrayList<>(schedules);
    sorted.sort(
        Comparator.comparing((LifeSchedule item) -> item.date)
            .thenComparingInt(item -> item.minutes));
    boolean hasReminder = false;
    for (LifeSchedule item : sorted) {
      hasReminder |= item.reminder;
      LinearLayout panel = card(Color.WHITE);
      panel.addView(label(item.title, 23, ink, true, true));
      panel.addView(
          label(item.date + " · " + item.timeLabel() + " · " + item.repeat.label, 17, muted),
          spacing(4));
      panel.addView(
          label(item.reminder && !localStatus().isPaused(item.id) ? "알림 켜짐" : "알림 꺼짐", 17, muted),
          spacing(4));
      LinearLayout actions = row();
      actions.addView(button("수정", () -> editSchedule(item)), equal());
      actions.addView(button("삭제", () -> confirmDelete(item)), equal());
      panel.addView(actions, spacing(5));
      page.addView(panel, spacing(12));
    }
    if (!isFamily() && hasReminder && missingPermission())
      page.addView(button("알림 권한 설정", this::checkReminderPermissions), spacing(12));
  }

  private void editSchedule(LifeSchedule existing) {
    LinearLayout form = column();
    form.setPadding(dp(20), dp(4), dp(20), dp(12));
    EditText title = new EditText(this);
    title.setHint("예: 산책");
    title.setSingleLine(true);
    if (existing != null) title.setText(existing.title);
    form.addView(label("일정 이름", 17, ink, true, false));
    form.addView(title);
    Calendar day = existing == null ? Calendar.getInstance() : dayFromKey(existing.date);
    if (existing == null) day.add(Calendar.MINUTE, 10);
    else {
      day.set(Calendar.HOUR_OF_DAY, existing.minutes / 60);
      day.set(Calendar.MINUTE, existing.minutes % 60);
    }
    Button dateButton = new Button(this), timeButton = new Button(this);
    styleButton(dateButton, formatDate("yyyy년 M월 d일", day), false);
    styleButton(timeButton, timeLabel(minutesOfDay(day)), false);
    dateButton.setOnClickListener(
        v ->
            new DatePickerDialog(
                    this,
                    (picker, y, m, d) -> {
                      day.set(y, m, d);
                      dateButton.setText(formatDate("yyyy년 M월 d일", day));
                    },
                    day.get(Calendar.YEAR),
                    day.get(Calendar.MONTH),
                    day.get(Calendar.DAY_OF_MONTH))
                .show());
    timeButton.setOnClickListener(
        v ->
            new TimePickerDialog(
                    this,
                    (picker, h, m) -> {
                      day.set(Calendar.HOUR_OF_DAY, h);
                      day.set(Calendar.MINUTE, m);
                      timeButton.setText(timeLabel(minutesOfDay(day)));
                    },
                    day.get(Calendar.HOUR_OF_DAY),
                    day.get(Calendar.MINUTE),
                    true)
                .show());
    form.addView(dateButton, spacing(6));
    form.addView(timeButton);
    form.addView(label("반복", 17, ink, true, false), spacing(6));
    RadioGroup repeat = new RadioGroup(this);
    repeat.setOrientation(RadioGroup.HORIZONTAL);
    for (Repeat option : Repeat.values()) {
      RadioButton b = new RadioButton(this);
      b.setId(View.generateViewId());
      b.setText(option.label);
      b.setTag(option);
      b.setTextSize(17);
      b.setMinimumHeight(dp(48));
      repeat.addView(b, new RadioGroup.LayoutParams(0, -2, 1f));
      if (option == (existing == null ? Repeat.ONCE : existing.repeat)) repeat.check(b.getId());
    }
    form.addView(repeat);
    form.addView(label("단계 안내 · 한 줄에 하나씩", 17, ink, true, false), spacing(6));
    EditText steps = new EditText(this);
    steps.setHint("겉옷을 입어요\n휴대폰을 챙겨요");
    steps.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    steps.setMinLines(2);
    if (existing != null) steps.setText(TextUtils.join("\n", existing.steps));
    form.addView(steps);
    Switch reminder = new Switch(this);
    reminder.setText("정해진 시간에 알림");
    reminder.setChecked(
        existing != null && existing.reminder && !localStatus().isPaused(existing.id));
    reminder.setMinimumHeight(dp(48));
    form.addView(reminder, spacing(8));
    ScrollView scroll = new ScrollView(this);
    scroll.addView(form);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(existing == null ? "일정 추가" : "일정 수정")
            .setView(scroll)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create();
    dialog.setOnShowListener(
        ignored ->
            dialog
                .getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(
                    v -> {
                      String name = title.getText().toString().trim();
                      if (name.isEmpty() || name.length() > 60) {
                        title.setError("일정 이름을 1~60자로 입력해 주세요.");
                        return;
                      }
                      List<String> instructions = new ArrayList<>();
                      for (String line : steps.getText().toString().split("\\r\\n|\\r|\\n")) {
                        String step = line.trim();
                        if (step.isEmpty()) continue;
                        instructions.add(step);
                        if (instructions.size() > 10 || step.length() > 120) {
                          steps.setError("안내는 최대 10단계이며, 단계별로 120자까지 입력할 수 있어요.");
                          return;
                        }
                      }
                      RadioButton checked = repeat.findViewById(repeat.getCheckedRadioButtonId());
                      LifeSchedule saved =
                          new LifeSchedule(
                              existing == null ? UUID.randomUUID().toString() : existing.id,
                              name,
                              dayKey(day),
                              minutesOfDay(day),
                              (Repeat) checked.getTag(),
                              instructions,
                              reminder.isChecked());
                      if (saved.reminder && saved.nextAlarm(System.currentTimeMillis()) == null) {
                        message("알림을 받으려면 지금보다 나중 시간을 선택해 주세요.");
                        return;
                      }
                      saveSchedule(saved);
                      dialog.dismiss();
                    }));
    dialog.show();
  }

  private int minutesOfDay(Calendar day) {
    return day.get(Calendar.HOUR_OF_DAY) * 60 + day.get(Calendar.MINUTE);
  }

  private void saveSchedule(LifeSchedule saved) {
    if (shared != null) {
      if (saved.reminder && !isFamily()) localStatus().resumeReminder(saved.id);
      shared.put(
          saved,
          success -> {
            if (!success) {
              message("공유 일정을 저장하지 못했어요. 연결을 확인해 주세요.");
              return;
            }
            message("공유 일정을 저장했어요.");
            String owner = cloudOwner();
            if (owner != null) Reminders.schedule(this, saved, owner);
            if (saved.reminder && !isFamily() && missingPermission()) checkReminderPermissions();
          });
      return;
    }
    Reminders.cancel(this, saved.id);
    store.put(saved);
    Reminders.schedule(this, saved);
    render();
    if (saved.reminder && missingPermission()) checkReminderPermissions();
  }

  private void confirmDelete(LifeSchedule item) {
    new AlertDialog.Builder(this)
        .setTitle("일정을 삭제할까요?")
        .setMessage(item.title)
        .setNegativeButton("취소", null)
        .setPositiveButton(
            "삭제",
            (dialog, which) -> {
              if (shared != null)
                shared.remove(
                    item.id,
                    success -> {
                      if (!success) message("공유 일정을 삭제하지 못했어요.");
                    });
              else {
                Reminders.cancel(this, item.id);
                store.remove(item.id);
                render();
              }
            })
        .show();
  }

  private boolean missingPermission() {
    return !Reminders.canNotify(this) || !Reminders.canBeExact(this);
  }

  private void checkReminderPermissions() {
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED)
      notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
    else if (!Reminders.canNotify(this))
      startActivity(
          new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
              .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    else offerExactAlarmPermission();
  }

  private void offerExactAlarmPermission() {
    if (Build.VERSION.SDK_INT < 31 || Reminders.canBeExact(this)) return;
    new AlertDialog.Builder(this)
        .setTitle("정해진 시간에 알림 받기")
        .setMessage("정확한 알림을 허용하면 설정한 시간에 맞춰 안내할 수 있어요. 허용하지 않으면 알림이 늦을 수 있어요.")
        .setNegativeButton("나중에", null)
        .setPositiveButton(
            "설정 열기",
            (dialog, which) -> {
              try {
                startActivity(
                    new Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())));
              } catch (RuntimeException e) {
                message("휴대폰 설정에서 알람 및 리마인더 권한을 확인해 주세요.");
              }
            })
        .show();
  }

  private void showGuide(LifeSchedule item) {
    List<String> steps = item.steps.isEmpty() ? Collections.singletonList(item.title) : item.steps;
    guideStep = Math.min(Math.max(guideStep, 0), steps.size() - 1);
    LinearLayout page = screen(item.title);
    page.addView(
        label((guideStep + 1) + " / " + steps.size() + " 단계", 21, accent, true, false),
        spacing(14));
    LinearLayout panel = card(hero);
    panel.addView(label(steps.get(guideStep), 32, ink, true, true));
    page.addView(panel, spacing(12));
    page.addView(button("다시 듣기", () -> speak(steps.get(guideStep))), spacing(12));
    speechStatus = label("", 17, muted);
    speechStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    speechStatus.setVisibility(View.GONE);
    page.addView(speechStatus);
    boolean last = guideStep == steps.size() - 1;
    page.addView(
        button(
            last ? "확인했어요" : "다음 단계",
            true,
            () -> {
              stopSpeech();
              if (last) {
                localStatus().markDone(item.id, dayKey(Calendar.getInstance()));
                Reminders.dismiss(this, item.id, cloudOwner());
                goHome();
              } else {
                guideStep++;
                render();
              }
            }),
        spacing(8));
    if (guideStep > 0)
      page.addView(
          button(
              "이전 단계",
              () -> {
                stopSpeech();
                guideStep--;
                render();
              }),
          spacing(8));
    page.addView(button("오늘 화면으로", this::goHome), spacing(8));
  }

  private void setSpeechStatus(String text) {
    if (speechStatus != null) {
      speechStatus.setText(text);
      speechStatus.setVisibility(View.VISIBLE);
    }
  }

  private void stopSpeech() {
    pendingSpeech = null;
    activeUtterance = null;
    if (voice != null) voice.stop();
  }

  private void speak(String text) {
    setSpeechStatus("음성 안내 준비 중");
    if (voiceReady) {
      activeUtterance = UUID.randomUUID().toString();
      if (voice.speak(text, TextToSpeech.QUEUE_FLUSH, null, activeUtterance) == TextToSpeech.ERROR)
        setSpeechStatus("음성 안내를 시작할 수 없어요.");
      return;
    }
    pendingSpeech = text;
    if (voice == null)
      voice = new TextToSpeech(this, status -> runOnUiThread(() -> prepareVoice(status)));
  }

  private void prepareVoice(int status) {
    if (isDestroyed() || isFinishing()) return;
    voiceReady =
        status == TextToSpeech.SUCCESS
            && voice != null
            && voice.setLanguage(Locale.KOREA) >= TextToSpeech.LANG_AVAILABLE;
    if (voiceReady) {
      voice.setSpeechRate(0.9f);
      voice.setOnUtteranceProgressListener(
          new UtteranceProgressListener() {
            private void report(String id, String text) {
              runOnUiThread(
                  () -> {
                    if (id != null && id.equals(activeUtterance)) setSpeechStatus(text);
                  });
            }

            @Override
            public void onStart(String id) {
              report(id, "음성 안내를 읽고 있어요.");
            }

            @Override
            public void onDone(String id) {
              report(id, "음성 안내를 읽었어요.");
            }

            @Override
            public void onError(String id) {
              report(id, "음성 재생에 실패했어요. 한국어 음성 설정을 확인해 주세요.");
            }
          });
      if (pendingSpeech != null) speak(pendingSpeech);
    } else {
      if (voice != null) voice.shutdown();
      voice = null;
      if (pendingSpeech != null) setSpeechStatus("한국어 음성 데이터가 필요해요. 휴대폰의 텍스트 음성 변환 설정을 확인해 주세요.");
    }
    pendingSpeech = null;
  }

  private void goHome() {
    stopSpeech();
    guideId = null;
    managing = false;
    render();
  }

  private void selectWeatherCity() {
    WeatherCity[] cities = WeatherCity.values();
    String[] labels = new String[cities.length];
    for (int i = 0; i < cities.length; i++) labels[i] = cities[i].label;
    new AlertDialog.Builder(this)
        .setTitle("날씨 지역 선택")
        .setSingleChoiceItems(
            labels,
            weather.city().ordinal(),
            (dialog, which) -> {
              weather.setCity(cities[which]);
              weatherFailed = false;
              dialog.dismiss();
              refreshWeather(true);
            })
        .setNegativeButton("닫기", null)
        .show();
  }

  private void refreshWeather(boolean force) {
    WeatherCity city = weather.city();
    LifeWeather.Reading cached = weather.cached(city);
    showWeatherState();
    if (weatherLoading) return;
    if (!force
        && (weatherFailed
            || cached != null && System.currentTimeMillis() - cached.fetchedAt < 15 * 60000L))
      return;
    weatherLoading = true;
    weatherFailed = false;
    showWeatherState();
    weatherWorker.execute(
        () -> {
          boolean failed = false;
          try {
            weather.fetch(city);
          } catch (Exception e) {
            failed = true;
          }
          final boolean fetchFailed = failed;
          runOnUiThread(
              () -> {
                if (isDestroyed() || isFinishing()) return;
                weatherLoading = false;
                if (weather.city() != city) refreshWeather(true);
                else {
                  weatherFailed = fetchFailed;
                  showWeatherState();
                }
              });
        });
  }

  private void showWeatherState() {
    if (weatherTitle == null || weatherStatus == null) return;
    WeatherCity city = weather.city();
    LifeWeather.Reading cached = weather.cached(city);
    weatherTitle.setText(cached == null ? city.label : city.label + "  " + cached.summary);
    String timestamp = null;
    if (cached != null) {
      Calendar day = Calendar.getInstance();
      day.setTimeInMillis(cached.fetchedAt);
      timestamp = formatDate("M/d HH:mm", day);
    }
    if (weatherLoading) weatherStatus.setText("날씨 정보를 불러오는 중");
    else if (weatherFailed)
      weatherStatus.setText(timestamp == null ? "날씨를 불러오지 못했어요" : "갱신 실패 · 마지막 조회 " + timestamp);
    else
      weatherStatus.setText(
          timestamp == null ? "아직 조회한 날씨가 없어요" : "마지막 조회 " + timestamp + " · Open-Meteo");
  }

  private LinearLayout screen(String title) {
    weatherTitle = null;
    weatherStatus = null;
    speechStatus = null;
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(pageColor);
    scroll.setFillViewport(true);
    LinearLayout page = column();
    scroll.addView(page);
    ViewCompat.setOnApplyWindowInsetsListener(
        scroll,
        (view, insets) -> {
          var bars =
              insets.getInsets(
                  WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
          page.setPadding(
              bars.left + dp(20), bars.top + dp(20), bars.right + dp(20), bars.bottom + dp(24));
          return insets;
        });
    setContentView(scroll);
    WindowCompat.getInsetsController(getWindow(), scroll).setAppearanceLightStatusBars(true);
    page.addView(label(title, 30, ink, true, true));
    return page;
  }

  private void message(String text) {
    Toast.makeText(this, text, Toast.LENGTH_LONG).show();
  }

  private LinearLayout column() {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.VERTICAL);
    return layout;
  }

  private LinearLayout row() {
    LinearLayout layout = new LinearLayout(this);
    layout.setOrientation(LinearLayout.HORIZONTAL);
    return layout;
  }

  private LinearLayout.LayoutParams equal() {
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
    params.setMarginEnd(dp(4));
    return params;
  }

  private LinearLayout card(int fill) {
    LinearLayout panel = column();
    GradientDrawable background = new GradientDrawable();
    background.setColor(fill);
    background.setCornerRadius(dp(18));
    panel.setBackground(background);
    panel.setPadding(dp(16), dp(14), dp(16), dp(14));
    return panel;
  }

  private void styleButton(Button button, String text, boolean primary) {
    button.setText(text);
    button.setTextSize(17);
    button.setAllCaps(false);
    button.setMinimumHeight(dp(52));
    button.setBackgroundTintList(ColorStateList.valueOf(primary ? accent : hero));
    button.setTextColor(primary ? Color.WHITE : accent);
  }

  private Button button(String text, Runnable action) {
    return button(text, false, action);
  }

  private Button button(String text, boolean primary, Runnable action) {
    Button button = new Button(this);
    styleButton(button, text, primary);
    button.setOnClickListener(v -> action.run());
    return button;
  }

  private TextView label(String text, int size, int color) {
    return label(text, size, color, false, false);
  }

  private TextView label(String text, int size, int color, boolean bold, boolean heading) {
    TextView view = new TextView(this);
    view.setText(text);
    view.setTextSize(size);
    view.setTextColor(color);
    if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    if (heading) ViewCompat.setAccessibilityHeading(view, true);
    return view;
  }

  private LinearLayout.LayoutParams spacing(int top) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.topMargin = dp(top);
    return p;
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
