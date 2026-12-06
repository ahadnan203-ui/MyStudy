package com.adnan.mystudy

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.*
import android.net.Uri
import android.os.*
import android.webkit.*
import java.util.*

object AlarmSoundHelper {
    var activeRingtone: Ringtone? = null
    fun play(ctx: Context, gentle: Boolean = false) {
        stop()
        val prefs = ctx.getSharedPreferences("mystudy_prefs", Context.MODE_PRIVATE)
        val uriStr = prefs.getString("ringtone_uri", null)
        val uri = if (gentle) {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        } else if (!uriStr.isNullOrBlank()) {
            Uri.parse(uriStr)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
        runCatching {
            val r = RingtoneManager.getRingtone(ctx, uri)
            if (!gentle && Build.VERSION.SDK_INT >= 28) r.isLooping = true
            r.play()
            activeRingtone = r
            Handler(Looper.getMainLooper()).postDelayed({ stop() }, if (gentle) 4_000L else 45_000L)
        }
    }
    fun stop() {
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
    }
}

class StopAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AlarmSoundHelper.stop()
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(intent?.getIntExtra("notifId", 901) ?: 901)
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title") ?: "পড়াশোনার সময় হয়েছে!"
        val time = intent.getStringExtra("time") ?: ""
        val usePhone = intent.getBooleanExtra("usePhone", true)
        val isPrayer = intent.getBooleanExtra("isPrayer", false)
        val notifId = intent.getIntExtra("notifId", 901)

        if (usePhone || isPrayer) AlarmSoundHelper.play(context, gentle = isPrayer)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = if (isPrayer) "mystudy_prayer_ch" else "mystudy_alarm_ch"
        if (Build.VERSION.SDK_INT >= 26) {
            val imp = if (isPrayer) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_HIGH
            val label = if (isPrayer) "নামাজের সময় রিমাইন্ডার" else "My study Alarms"
            nm.createNotificationChannel(NotificationChannel(ch, label, imp).apply { enableVibration(!isPrayer) })
        }
        val openIntent = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, ch) else Notification.Builder(context)
        b.setContentTitle(if (isPrayer) "🕌 $title" else "⏰ My study: $title")
            .setContentText(if (isPrayer) "রংপুর সময়: $time — নামাজের ওয়াক্ত হয়েছে" else "নির্ধারিত সময়: $time — এখনই শুরু করুন!")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
        if (!isPrayer) {
            val stopIntent = PendingIntent.getBroadcast(context, notifId, Intent(context, StopAlarmReceiver::class.java).putExtra("notifId", notifId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            b.addAction(android.R.drawable.ic_media_pause, "বন্ধ করুন", stopIntent)
        }
        nm.notify(notifId, b.build())
    }
}

class MainActivity : Activity() {
    private lateinit var web: WebView
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this).apply {
            setBackgroundColor(0xFFF8FAFC.toInt())
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            addJavascriptInterface(StudyBridge(this@MainActivity, this), "StudyBridge")
            loadUrl("file:///android_asset/index.html")
        }
        setContentView(web)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 777 && resultCode == RESULT_OK && data != null) {
            @Suppress("DEPRECATION") val uri: Uri? = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            getSharedPreferences("mystudy_prefs", Context.MODE_PRIVATE).edit().putString("ringtone_uri", uri?.toString() ?: "").apply()
            val name = if (uri != null) RingtoneManager.getRingtone(this, uri)?.getTitle(this) ?: "Selected Ringtone" else "Default Alarm"
            web.post { web.evaluateJavascript("window.onRingtonePicked(${org.json.JSONObject.quote(name)})", null) }
        }
    }
}

class StudyBridge(private val act: Activity, private val web: WebView) {
    private val prefs = act.getSharedPreferences("mystudy_prefs", Context.MODE_PRIVATE)
    @JavascriptInterface fun saveData(json: String) { prefs.edit().putString("app_data", json).apply() }
    @JavascriptInterface fun loadData(): String = prefs.getString("app_data", "") ?: ""
    @JavascriptInterface fun pickRingtone() {
        val cur = prefs.getString("ringtone_uri", null)?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM); putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, cur); putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "এলার্ম রিংটোন বাছাই করুন")
        }
        act.startActivityForResult(intent, 777)
    }
    @JavascriptInterface fun testPhoneAlarm() { AlarmSoundHelper.play(act, false); Handler(Looper.getMainLooper()).postDelayed({ AlarmSoundHelper.stop() }, 4000L) }
    @JavascriptInterface fun stopPhoneAlarm() { AlarmSoundHelper.stop() }
    @JavascriptInterface fun scheduleAlarm(id: String, title: String, hhmm: String, usePhone: Boolean) { scheduleInternal(id, title, hhmm, usePhone, false) }
    @JavascriptInterface fun schedulePrayerBell(id: String, title: String, hhmm: String) { scheduleInternal(id, title, hhmm, true, true) }
    private fun scheduleInternal(id: String, title: String, hhmm: String, usePhone: Boolean, isPrayer: Boolean) {
        val parts = hhmm.split(":"); if (parts.size != 2) return
        val h = parts[0].toIntOrNull() ?: return; val m = parts[1].toIntOrNull() ?: return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        val code = id.hashCode()
        val intent = Intent(act, AlarmReceiver::class.java).apply { putExtra("title", title); putExtra("time", hhmm); putExtra("usePhone", usePhone); putExtra("isPrayer", isPrayer); putExtra("notifId", code) }
        val pi = PendingIntent.getBroadcast(act, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching { (act.getSystemService(Context.ALARM_SERVICE) as AlarmManager).setAlarmClock(AlarmManager.AlarmClockInfo(cal.timeInMillis, pi), pi) }
    }
    @JavascriptInterface fun cancelAlarm(id: String) {
        val pi = PendingIntent.getBroadcast(act, id.hashCode(), Intent(act, AlarmReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        (act.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi)
    }
}
