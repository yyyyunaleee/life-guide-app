package com.example.mci_project;

import android.content.*;
import java.util.*;
import org.json.*;

final class ScheduleStore {
  private final SharedPreferences prefs;

  ScheduleStore(Context context) {
    this(context, null);
  }

  ScheduleStore(Context context, String owner) {
    prefs =
        context.getSharedPreferences(
            owner == null ? "life_guide" : "life_guide_cloud_" + owner, Context.MODE_PRIVATE);
  }

  List<LifeSchedule> all() {
    try {
      JSONArray array = new JSONArray(prefs.getString("schedules", "[]"));
      List<LifeSchedule> items = new ArrayList<>();
      for (int i = 0; i < array.length(); i++)
        items.add(LifeSchedule.fromJson(array.getJSONObject(i)));
      return items;
    } catch (JSONException e) {
      throw new IllegalStateException("저장한 일정을 읽을 수 없어요.", e);
    }
  }

  void replace(List<LifeSchedule> items) {
    JSONArray array = new JSONArray();
    try {
      for (LifeSchedule item : items) array.put(item.toJson());
    } catch (JSONException e) {
      throw new IllegalArgumentException(e);
    }
    prefs.edit().putString("schedules", array.toString()).apply();
  }

  void put(LifeSchedule item) {
    List<LifeSchedule> items = all();
    items.removeIf(old -> old.id.equals(item.id));
    items.add(item);
    replace(items);
  }

  void remove(String id) {
    List<LifeSchedule> items = all();
    items.removeIf(item -> item.id.equals(id));
    replace(items);
    prefs.edit().remove("done:" + id).apply();
  }

  void pauseReminder(String id) {
    prefs.edit().putBoolean("paused:" + id, true).apply();
  }

  void resumeReminder(String id) {
    prefs.edit().remove("paused:" + id).apply();
  }

  boolean isPaused(String id) {
    return prefs.getBoolean("paused:" + id, false);
  }

  boolean isDone(String id, String date) {
    return date.equals(prefs.getString("done:" + id, null));
  }

  void markDone(String id, String date) {
    prefs.edit().putString("done:" + id, date).apply();
  }
}
