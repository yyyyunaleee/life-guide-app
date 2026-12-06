package com.example.mci_project;

import android.content.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

enum WeatherCity {
  SEOUL("서울", 37.5665, 126.9780),
  INCHEON("인천", 37.4563, 126.7052),
  DAEJEON("대전", 36.3504, 127.3845),
  DAEGU("대구", 35.8714, 128.6014),
  GWANGJU("광주", 35.1595, 126.8526),
  BUSAN("부산", 35.1796, 129.0756),
  JEJU("제주", 33.4996, 126.5312);
  final String label;
  final double latitude, longitude;

  WeatherCity(String label, double latitude, double longitude) {
    this.label = label;
    this.latitude = latitude;
    this.longitude = longitude;
  }
}

final class LifeWeather {
  static class Reading {
    final String summary;
    final long fetchedAt;

    Reading(String summary, long fetchedAt) {
      this.summary = summary;
      this.fetchedAt = fetchedAt;
    }
  }

  private final SharedPreferences prefs;

  LifeWeather(Context context) {
    prefs = context.getSharedPreferences("life_weather", Context.MODE_PRIVATE);
  }

  WeatherCity city() {
    String name = prefs.getString("city", null);
    for (WeatherCity city : WeatherCity.values()) if (city.name().equals(name)) return city;
    return WeatherCity.SEOUL;
  }

  void setCity(WeatherCity city) {
    prefs.edit().putString("city", city.name()).apply();
  }

  Reading cached(WeatherCity city) {
    String text = prefs.getString(city.name() + ":text", null);
    return text == null ? null : new Reading(text, prefs.getLong(city.name() + ":time", 0));
  }

  private String condition(int code) {
    if (code == 0) return "맑음";
    if (code == 1 || code == 2) return "구름 조금";
    if (code == 3) return "흐림";
    if (code == 45 || code == 48) return "안개";
    if (code >= 51 && code <= 67 || code >= 80 && code <= 82) return "비";
    if (code >= 71 && code <= 77 || code == 85 || code == 86) return "눈";
    if (code >= 95 && code <= 99) return "천둥번개";
    return "날씨 상태 미확인";
  }

  void fetch(WeatherCity city) throws IOException, JSONException {
    URL url =
        new URL(
            "https://api.open-meteo.com/v1/forecast?latitude="
                + city.latitude
                + "&longitude="
                + city.longitude
                + "&current=temperature_2m,weather_code&timezone=Asia%2FSeoul");
    HttpURLConnection connection = (HttpURLConnection) url.openConnection();
    try {
      connection.setConnectTimeout(7000);
      connection.setReadTimeout(7000);
      StringBuilder body = new StringBuilder();
      try (BufferedReader reader =
          new BufferedReader(
              new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) body.append(line);
      }
      JSONObject current = new JSONObject(body.toString()).getJSONObject("current");
      String summary =
          condition(current.getInt("weather_code"))
              + " · "
              + Math.round(current.getDouble("temperature_2m"))
              + "°C";
      prefs
          .edit()
          .putString(city.name() + ":text", summary)
          .putLong(city.name() + ":time", System.currentTimeMillis())
          .apply();
    } finally {
      connection.disconnect();
    }
  }
}
