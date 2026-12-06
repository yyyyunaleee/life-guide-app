package com.example.mci_project;

import android.content.Context;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.*;
import com.google.firebase.firestore.*;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

final class FirebaseLifeSchedules {
  static final String ELDER_UID = "com.example.mci_project.LIFE_GUIDE_ELDER_UID";
  private final CollectionReference schedules;

  FirebaseLifeSchedules(FirebaseApp app, String elderUid) {
    schedules =
        FirebaseFirestore.getInstance(app)
            .collection("lifeGuideUsers")
            .document(elderUid)
            .collection("schedules");
  }

  interface Listener {
    void receive(List<LifeSchedule> items, String error);
  }

  ListenerRegistration listen(Listener listener) {
    return schedules.addSnapshotListener(
        MetadataChanges.INCLUDE,
        (snapshot, error) -> {
          if (error != null) {
            listener.receive(null, "가족 일정을 열 수 없어요. 연결과 공유 권한을 확인해 주세요.");
            return;
          }
          if (snapshot == null || snapshot.getMetadata().isFromCache()) return;
          List<LifeSchedule> items = new ArrayList<>();
          try {
            for (DocumentSnapshot doc : snapshot.getDocuments()) {
              Map<String, Object> data = Objects.requireNonNull(doc.getData());
              JSONObject json = new JSONObject(data);
              json.put("id", doc.getId());
              json.put("steps", new JSONArray((List<?>) data.get("steps")));
              items.add(LifeSchedule.fromJson(json));
            }
          } catch (Exception e) {
            listener.receive(null, "일정 정보를 읽을 수 없어요.");
            return;
          }
          listener.receive(items, null);
        });
  }

  void put(LifeSchedule item, Consumer<Boolean> result) {
    Map<String, Object> data = new HashMap<>();
    data.put("title", item.title);
    data.put("date", item.date);
    data.put("minutes", item.minutes);
    data.put("repeat", item.repeat.name());
    data.put("steps", item.steps);
    data.put("reminder", item.reminder);
    schedules
        .document(item.id)
        .set(data)
        .addOnCompleteListener(task -> result.accept(task.isSuccessful()));
  }

  void remove(String id, Consumer<Boolean> result) {
    schedules
        .document(id)
        .delete()
        .addOnCompleteListener(task -> result.accept(task.isSuccessful()));
  }

  static FirebaseApp app(Context context) {
    for (FirebaseApp app : FirebaseApp.getApps(context))
      if (FirebaseApp.DEFAULT_APP_NAME.equals(app.getName())) return app;
    return null;
  }

  static String uid(Context context) {
    FirebaseApp app = app(context);
    if (app == null) return null;
    FirebaseUser user = FirebaseAuth.getInstance(app).getCurrentUser();
    return user == null ? null : user.getUid();
  }
}
