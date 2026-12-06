package com.example.mci_project;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.*;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ExampleInstrumentedTest {
  @Test
  public void useAppContext() {
    assertEquals(
        "com.example.mci_project",
        InstrumentationRegistry.getInstrumentation().getTargetContext().getPackageName());
  }
}
