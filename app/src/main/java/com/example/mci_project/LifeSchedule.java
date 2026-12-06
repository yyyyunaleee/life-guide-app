package com.example.mci_project;

import java.text.SimpleDateFormat;
import java.util.*;
import org.json.*;

enum Repeat {
  ONCE("한 번"),
  DAILY("매일"),
  WEEKLY("매주");
  final String label;

  Repeat(String label) {
    this.label = label;
  }
}

final class LifeSchedule {
  final String id, title, date;
  final int minutes;
  final Repeat repeat;
  final List<String> steps;
  final boolean reminder;

  LifeSchedule(
      String id,
      String title,
      String date,
      int minutes,
      Repeat repeat,
      List<String> steps,
      boolean reminder) {
    this.id = id;
    this.title = title;
    this.date = date;
    this.minutes = minutes;
    this.repeat = repeat;
    this.steps = new ArrayList<>(steps);
    this.reminder = reminder;
  }

  static String formatDate(String pattern, Calendar day) {
    SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.KOREA);
    format.setTimeZone(day.getTimeZone());
    return format.format(day.getTime());
  }

  static String dayKey(Calendar day) {
    return formatDate("yyyy-MM-dd", day);
  }

  static Calendar dayFromKey(String key) {
    String[] parts = key.split("-");
    Calendar day = Calendar.getInstance();
    day.clear();
    day.set(
        Integer.parseInt(parts[0]),
        Integer.parseInt(parts[1]) - 1,
        Integer.parseInt(parts[2]),
        12,
        0);
    return day;
  }

  static String timeLabel(int minutes) {
    return String.format(Locale.KOREA, "%02d:%02d", minutes / 60, minutes % 60);
  }

  String timeLabel() {
    return timeLabel(minutes);
  }

  boolean occursOn(Calendar day) {
    String key = dayKey(day);
    if (key.compareTo(date) < 0) return false;
    switch (repeat) {
      case DAILY:
        return true;
      case WEEKLY:
        return day.get(Calendar.DAY_OF_WEEK) == dayFromKey(date).get(Calendar.DAY_OF_WEEK);
      default:
        return key.equals(date);
    }
  }

  Long nextAlarm(long after) {
    Calendar day = Calendar.getInstance();
    day.setTimeInMillis(after);
    if (dayKey(day).compareTo(date) < 0) day = dayFromKey(date);
    for (int i = 0; i < 8; i++) {
      if (occursOn(day)) {
        Calendar alarm = (Calendar) day.clone();
        alarm.set(Calendar.HOUR_OF_DAY, minutes / 60);
        alarm.set(Calendar.MINUTE, minutes % 60);
        alarm.set(Calendar.SECOND, 0);
        alarm.set(Calendar.MILLISECOND, 0);
        if (alarm.getTimeInMillis() > after) return alarm.getTimeInMillis();
      }
      if (repeat == Repeat.ONCE) break;
      day.add(Calendar.DATE, 1);
    }
    return null;
  }

  JSONObject toJson() throws JSONException {
    return new JSONObject()
        .put("id", id)
        .put("title", title)
        .put("date", date)
        .put("minutes", minutes)
        .put("repeat", repeat.name())
        .put("steps", new JSONArray(steps))
        .put("reminder", reminder);
  }

  static LifeSchedule fromJson(JSONObject json) throws JSONException {
    List<String> steps = new ArrayList<>();
    JSONArray array = json.getJSONArray("steps");
    for (int i = 0; i < array.length(); i++) steps.add(array.getString(i));
    return new LifeSchedule(
        json.getString("id"),
        json.getString("title"),
        json.getString("date"),
        json.getInt("minutes"),
        Repeat.valueOf(json.getString("repeat")),
        steps,
        json.getBoolean("reminder"));
  }

  @Override
  public boolean equals(Object other) {
    if (!(other instanceof LifeSchedule)) return false;
    LifeSchedule s = (LifeSchedule) other;
    return id.equals(s.id)
        && title.equals(s.title)
        && date.equals(s.date)
        && minutes == s.minutes
        && repeat == s.repeat
        && steps.equals(s.steps)
        && reminder == s.reminder;
  }

  @Override
  public int hashCode() {
    return Objects.hash(id, title, date, minutes, repeat, steps, reminder);
  }
}
