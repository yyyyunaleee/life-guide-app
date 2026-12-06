package com.example.mci_project;

import android.content.*;

public class ReminderReceiver extends BroadcastReceiver {
  @Override
  public void onReceive(Context context, Intent intent) {
    Reminders.handle(context, intent);
  }
}
