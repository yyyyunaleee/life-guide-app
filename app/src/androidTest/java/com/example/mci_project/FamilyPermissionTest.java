package com.example.mci_project;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.google.android.gms.tasks.*;
import com.google.firebase.*;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;

public class FamilyPermissionTest {
  private FirebaseApp elderApp, familyApp;
  private DocumentReference elderSchedule, familySchedule, consent;
  private final Map<String, Object> original = new HashMap<>();

  private FirebaseApp account(String name) throws Exception {
    Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    FirebaseOptions options =
        new FirebaseOptions.Builder()
            .setProjectId("demo-life-guide")
            .setApplicationId("1:1234567890:android:abcdef")
            .setApiKey("demo-test-key")
            .build();
    FirebaseApp app = FirebaseApp.initializeApp(context, options, name);
    FirebaseAuth auth = FirebaseAuth.getInstance(app);
    auth.useEmulator("127.0.0.1", 9099);
    FirebaseFirestore.getInstance(app).useEmulator("127.0.0.1", 8080);
    Tasks.await(auth.signInAnonymously(), 30, TimeUnit.SECONDS);
    return app;
  }

  @Before
  public void setUp() throws Exception {
    elderApp = account("elder-" + UUID.randomUUID());
    familyApp = account("family-" + UUID.randomUUID());
    String owner = "lifeGuideUsers/" + FirebaseAuth.getInstance(elderApp).getUid();
    String path = owner + "/schedules/walk";
    elderSchedule = FirebaseFirestore.getInstance(elderApp).document(path);
    familySchedule = FirebaseFirestore.getInstance(familyApp).document(path);
    consent =
        FirebaseFirestore.getInstance(elderApp)
            .document(owner + "/scheduleEditors/" + FirebaseAuth.getInstance(familyApp).getUid());
    original.put("title", "산책");
    original.put("date", "2026-11-28");
    original.put("minutes", 720L);
    original.put("repeat", "ONCE");
    original.put("steps", Collections.emptyList());
    original.put("reminder", true);
    Tasks.await(elderSchedule.set(original), 30, TimeUnit.SECONDS);
  }

  private void assertDenied(Task<?> operation) throws Exception {
    try {
      Tasks.await(operation, 30, TimeUnit.SECONDS);
      fail("권한이 없는 가족의 요청이 허용되었습니다.");
    } catch (ExecutionException error) {
      assertTrue(error.getCause() instanceof FirebaseFirestoreException);
      assertEquals(
          FirebaseFirestoreException.Code.PERMISSION_DENIED,
          ((FirebaseFirestoreException) error.getCause()).getCode());
    }
  }

  @Test
  public void scheduleIsPrivateBeforeConsent() throws Exception {
    assertDenied(familySchedule.get(Source.SERVER));
    assertDenied(familySchedule.update("title", "저녁 산책"));
    assertEquals(
        original, Tasks.await(elderSchedule.get(Source.SERVER), 30, TimeUnit.SECONDS).getData());
  }

  @Test
  public void elderReceivesFamilyChangesAfterConsent() throws Exception {
    Tasks.await(consent.set(Collections.singletonMap("active", true)), 30, TimeUnit.SECONDS);
    BlockingQueue<DocumentSnapshot> updates = new LinkedBlockingQueue<>();
    ListenerRegistration listener =
        elderSchedule.addSnapshotListener(
            MetadataChanges.INCLUDE,
            (snapshot, error) -> {
              if (snapshot != null
                  && !snapshot.getMetadata().isFromCache()
                  && !snapshot.getMetadata().hasPendingWrites()) updates.offer(snapshot);
            });
    try {
      DocumentSnapshot initial = updates.poll(15, TimeUnit.SECONDS);
      assertNotNull(initial);
      assertEquals(original, initial.getData());
      Map<String, Object> expected = new HashMap<>(original);
      expected.put("title", "저녁 산책");
      expected.put("minutes", 1080L);
      Tasks.await(familySchedule.update("title", "저녁 산책", "minutes", 1080L), 30, TimeUnit.SECONDS);
      DocumentSnapshot changed = updates.poll(15, TimeUnit.SECONDS);
      assertNotNull(changed);
      assertEquals(expected, changed.getData());
    } finally {
      listener.remove();
    }
  }

  @Test
  public void familyLosesAccessAfterConsentIsRemoved() throws Exception {
    Tasks.await(consent.set(Collections.singletonMap("active", true)), 30, TimeUnit.SECONDS);
    Tasks.await(familySchedule.update("title", "오전 산책"), 30, TimeUnit.SECONDS);
    assertEquals("오전 산책", Tasks.await(familySchedule.get(Source.SERVER), 30, TimeUnit.SECONDS).getString("title"));

    Tasks.await(consent.delete(), 30, TimeUnit.SECONDS);
    assertDenied(familySchedule.get(Source.SERVER));
    assertDenied(familySchedule.update("title", "저녁 산책"));
    assertEquals("오전 산책", Tasks.await(elderSchedule.get(Source.SERVER), 30, TimeUnit.SECONDS).getString("title"));
  }

  @After
  public void cleanUp() throws Exception {
    try {
      if (elderSchedule != null) Tasks.await(elderSchedule.delete(), 30, TimeUnit.SECONDS);
      if (consent != null) Tasks.await(consent.delete(), 30, TimeUnit.SECONDS);
    } finally {
      if (elderApp != null) elderApp.delete();
      if (familyApp != null) familyApp.delete();
    }
  }
}
