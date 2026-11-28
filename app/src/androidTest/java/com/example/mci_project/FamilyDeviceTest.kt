package com.example.mci_project

import android.app.NotificationManager
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.TimePicker
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.concurrent.TimeUnit

class FamilyDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val args = InstrumentationRegistry.getArguments()
    private val due = Calendar.getInstance().apply { timeInMillis = args.getString("due")!!.toLong() }
    private val time = "%02d:%02d".format(due.get(Calendar.HOUR_OF_DAY), due.get(Calendar.MINUTE))
    // 가족이 수정하기 전에는 알림이 30분 뒤로 예약되어 있다.
    private val updatedMinutes = due.get(Calendar.HOUR_OF_DAY) * 60 + due.get(Calendar.MINUTE)
    private val originalMinutes = (updatedMinutes + 30) % (24 * 60)
    private val elderId = args.getString("elder")!!
    private val familyId = args.getString("family")!!

    private fun login(role: String): FirebaseFirestore {
        val options = FirebaseOptions.Builder().setProjectId("demo-life-guide")
            .setApplicationId("1:1234567890:android:abcdef").setApiKey("demo-test-key").build()
        val app = FirebaseApp.initializeApp(context, options)
        val auth = FirebaseAuth.getInstance(app)
        auth.useEmulator("127.0.0.1", 9099)
        val db = FirebaseFirestore.getInstance(app)
        db.useEmulator("127.0.0.1", 8080)
        Tasks.await(auth.signInWithEmailAndPassword("$role@example.test", "demo-only-123"), 30, TimeUnit.SECONDS)
        assertEquals(if (role == "elder") elderId else familyId, auth.uid)
        return db
    }

    private fun waitForText(text: String, seconds: Int = 45) {
        repeat(seconds * 2) {
            try {
                onView(withText(text)).check(matches(isDisplayed()))
                return
            } catch (_: androidx.test.espresso.NoMatchingViewException) {
                SystemClock.sleep(500)
            }
        }
        onView(withText(text)).check(matches(isDisplayed()))
    }

    @Test fun elderReceivesEdit() {
        val db = login("elder")
        val owner = db.collection("lifeGuideUsers").document(elderId)
        Tasks.await(owner.collection("scheduleEditors").document(familyId).set(mapOf("active" to true)))
        Tasks.await(owner.collection("schedules").document("walk").set(mapOf(
            "title" to "산책 준비", "date" to dayKey(due), "minutes" to originalMinutes,
            "steps" to listOf("외투를 입어요"), "repeat" to "DAILY", "reminder" to true)))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("산책 준비")
            Log.i("LifeDeviceTest","ELDER_READY")
            waitForText("저녁 산책", 90)
            waitForText(time)
            onView(withText("안내 시작")).perform(scrollTo(), click())
            onView(withText("다시 듣기")).perform(scrollTo(), click())
            waitForText("음성 안내를 읽었어요.")
            val manager = context.getSystemService(NotificationManager::class.java)
            while (System.currentTimeMillis() < due.timeInMillis + 25000) {
                val alarm = manager.activeNotifications.firstOrNull { n -> n.tag == "$elderId:walk" }
                if (alarm != null) {
                    assertTrue(alarm.postTime - due.timeInMillis in 0L..25000L)
                    assertTrue(alarm.notification.extras.getCharSequence("android.text").toString().contains("저녁 산책"))
                    return
                }
                SystemClock.sleep(300)
            }
            fail("변경 시각에 어르신 알림이 게시되지 않음")
        }
    }

    @Test fun familyEditsSchedule() {
        login("family")
        val intent = Intent(context, MainActivity::class.java).putExtra(FirebaseLifeSchedules.ELDER_UID, elderId)
        ActivityScenario.launch<MainActivity>(intent).use {
            waitForText("산책 준비")
            onView(withText("수정")).perform(scrollTo(), click())
            onView(withHint("예: 산책")).perform(replaceText("저녁 산책"), closeSoftKeyboard())
            val originalTime = "%02d:%02d".format(originalMinutes / 60, originalMinutes % 60)
            onView(withText(originalTime)).perform(scrollTo(), click())
            onView(isAssignableFrom(TimePicker::class.java)).perform(object : ViewAction {
                override fun getDescription() = "검증할 시각 선택"
                override fun getConstraints() = isAssignableFrom(TimePicker::class.java)
                override fun perform(ui: UiController, view: View) {
                    val picker = view as TimePicker
                    picker.hour = due.get(Calendar.HOUR_OF_DAY)
                    picker.minute = due.get(Calendar.MINUTE)
                    ui.loopMainThreadUntilIdle()
                }
            })
            onView(withId(android.R.id.button1)).perform(click())
            onView(withText("저장")).perform(scrollTo(), click())
            waitForText("저녁 산책")
            waitForText("${dayKey(due)} · $time · 매일")
        }
    }
}
