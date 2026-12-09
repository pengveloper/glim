package com.glim.relay

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import com.glim.kit.Deed
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 안경이 시킨 일을 휴대폰에서 합니다.
 *
 * 안경에서 사람이 카드를 보고 끄덕인 것만 여기까지 옵니다. 그래도 받은 줄을 그대로 믿지 않고
 * 같은 자([Deed.parse])로 한 번 더 잽니다.
 *
 * 일은 두 갈래입니다.
 *  - **조용히 끝나는 것** — 일정, 연락처(권한을 줬을 때), 와이파이, 복사. 화면을 열지 않습니다.
 *  - **화면을 여는 것** — 알람, 타이머, 지도, 전화 앱, 링크. 안드로이드는 뒤에 있는 앱이 화면을
 *    여는 것을 막으므로, '다른 앱 위에 표시' 를 허락해 두었으면 바로 열고, 아니면 알림을 남겨
 *    한 번 누르게 합니다.
 *
 * 무엇을 했는지는 늘 휴대폰 알림에 남깁니다. 안경이 한 일을 나중에 휴대폰에서도 볼 수 있게.
 * 하지 않는 일: 돈 보내기, 메시지 보내기, 전화 걸기.
 */
object Act {

    private const val CHANNEL = "act"
    private var seq = 100

    data class Result(val ok: Boolean, val msg: String)

    fun has(ctx: Context, perm: String): Boolean = ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    fun calendarOk(ctx: Context) = has(ctx, Manifest.permission.WRITE_CALENDAR) && has(ctx, Manifest.permission.READ_CALENDAR)
    fun contactsOk(ctx: Context) = has(ctx, Manifest.permission.WRITE_CONTACTS)
    fun direct(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun run(ctx: Context, line: String): Result {
        val d = when (val p = Deed.parse(line)) {
            is Deed.Parsed.Ok -> p.deed
            is Deed.Parsed.No -> return Result(false, p.why)
        }
        return try {
            when (d.kind) {
                Deed.Kind.EVENT -> event(ctx, d)
                Deed.Kind.CONTACT -> contact(ctx, d)
                Deed.Kind.WIFI -> wifi(ctx, d)
                Deed.Kind.ALARM -> {
                    val (h, m) = d["time"].split(':').map { it.toInt() }
                    open(ctx, Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h).putExtra(AlarmClock.EXTRA_MINUTES, m)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, d["label"]).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                        "알람 ${d["time"]}", d["label"], "알람을 맞췄습니다")
                }
                Deed.Kind.TIMER -> open(ctx, Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, d["seconds"].toIntOrNull()?.coerceIn(1, 86_400) ?: 60)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, d["label"]).putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                    "타이머", d["label"], "타이머를 켰습니다")
                Deed.Kind.MAP -> open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(d["place"]))), "길 찾기", d["place"], "지도를 열었습니다")
                // 전화 앱에 번호만 넣어 엽니다. 거는 것은 사람이 합니다.
                Deed.Kind.CALL -> open(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(d["phone"]))), "전화", d["phone"], "전화 앱을 열었습니다")
                Deed.Kind.LINK -> open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(d["url"])).addCategory(Intent.CATEGORY_BROWSABLE), "링크", Deed.host(d["url"]), "링크를 열었습니다")
                Deed.Kind.COPY -> copy(ctx, d["text"])
            }
        } catch (e: SecurityException) {
            Result(false, "휴대폰에서 권한을 주지 않았습니다. 휴대폰의 HUD 커넥터를 열어 주세요")
        } catch (e: Exception) {
            Result(false, "휴대폰에서 하지 못했습니다")
        }
    }

    // ---- 조용히 끝나는 것 ----

    private fun event(ctx: Context, d: Deed.One): Result {
        val start = Deed.moment(d["start"]) ?: return Result(false, "날짜를 읽지 못했습니다")
        val end = Deed.moment(d["end"])
        val zone = ZoneId.systemDefault()
        val allDay = start.second == null
        val from = if (allDay) start.first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            else LocalDateTime.of(start.first, start.second).atZone(zone).toInstant().toEpochMilli()
        val to = when {
            allDay -> from + 86_400_000L
            end?.second != null -> LocalDateTime.of(end.first, end.second).atZone(zone).toInstant().toEpochMilli()
            else -> from + 3_600_000L
        }
        val cal = if (calendarOk(ctx)) calendar(ctx) else null
        if (cal == null) {
            // 권한이 없거나 쓸 달력이 없으면 달력 앱의 '새 일정' 을 채워서 엽니다.
            val i = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, from).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, to)
                .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay)
                .putExtra(CalendarContract.Events.TITLE, d["title"]).putExtra(CalendarContract.Events.EVENT_LOCATION, d["place"])
            return open(ctx, i, "일정", d["title"], "달력의 새 일정을 열었습니다")
        }
        val v = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, cal)
            put(CalendarContract.Events.TITLE, d["title"])
            put(CalendarContract.Events.DTSTART, from); put(CalendarContract.Events.DTEND, to)
            put(CalendarContract.Events.ALL_DAY, if (allDay) 1 else 0)
            put(CalendarContract.Events.EVENT_TIMEZONE, if (allDay) "UTC" else zone.id)
            if (d["place"].isNotEmpty()) put(CalendarContract.Events.EVENT_LOCATION, d["place"])
            put(CalendarContract.Events.DESCRIPTION, "안경에서 보고 넣음 (Glim)")
        }
        val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v) ?: return Result(false, "달력에 넣지 못했습니다")
        note(ctx, "일정을 넣었습니다", d["title"] + " · " + d["start"].replace('T', ' '), Intent(Intent.ACTION_VIEW, uri))
        return Result(true, "일정에 넣었습니다")
    }

    /** 쓸 수 있는 달력 가운데 으뜸인 것. */
    private fun calendar(ctx: Context): Long? {
        val cols = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.IS_PRIMARY, CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL, CalendarContract.Calendars.VISIBLE)
        var best: Long? = null; var bestScore = -1
        ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                if (c.getInt(2) < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                val score = c.getInt(1) * 2 + c.getInt(3)
                if (score > bestScore) { bestScore = score; best = c.getLong(0) }
            }
        }
        return best
    }

    private fun contact(ctx: Context, d: Deed.One): Result {
        val name = d["name"].ifEmpty { d["org"] }
        if (!contactsOk(ctx)) {
            val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
                .putExtra(ContactsContract.Intents.Insert.NAME, name).putExtra(ContactsContract.Intents.Insert.PHONE, d["phone"])
                .putExtra(ContactsContract.Intents.Insert.EMAIL, d["email"]).putExtra(ContactsContract.Intents.Insert.COMPANY, d["org"])
                .putExtra(ContactsContract.Intents.Insert.JOB_TITLE, d["role"])
            return open(ctx, i, "연락처", name, "새 연락처를 열었습니다")
        }
        val ops = ArrayList<ContentProviderOperation>()
        ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build())
        fun row(mime: String, vararg kv: Pair<String, Any>) {
            val b = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, mime)
            for ((k, v) in kv) b.withValue(k, v)
            ops.add(b.build())
        }
        row(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME to name)
        if (d["phone"].isNotEmpty()) row(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Phone.NUMBER to d["phone"], ContactsContract.CommonDataKinds.Phone.TYPE to ContactsContract.CommonDataKinds.Phone.TYPE_WORK)
        if (d["email"].isNotEmpty()) row(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Email.ADDRESS to d["email"], ContactsContract.CommonDataKinds.Email.TYPE to ContactsContract.CommonDataKinds.Email.TYPE_WORK)
        if (d["org"].isNotEmpty() || d["role"].isNotEmpty()) row(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
            ContactsContract.CommonDataKinds.Organization.COMPANY to d["org"], ContactsContract.CommonDataKinds.Organization.TITLE to d["role"])
        val res = ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        val view = res.firstOrNull()?.uri?.let { Intent(Intent.ACTION_VIEW, it) }
        note(ctx, "연락처에 넣었습니다", listOf(name, d["phone"]).filter { it.isNotEmpty() }.joinToString(" · "), view)
        return Result(true, "연락처에 넣었습니다")
    }

    private fun wifi(ctx: Context, d: Deed.One): Result {
        val sug = try {
            WifiNetworkSuggestion.Builder().setSsid(d["ssid"]).apply { if (d["pass"].isNotEmpty()) setWpa2Passphrase(d["pass"]) }.build()
        } catch (e: IllegalArgumentException) { return Result(false, "와이파이 이름이나 비밀번호의 꼴이 맞지 않습니다") }
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val st = wm.addNetworkSuggestions(listOf(sug))
        if (st != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS && st != WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE)
            return Result(false, "휴대폰이 와이파이를 받지 않았습니다 ($st)")
        note(ctx, "와이파이를 기억했습니다", d["ssid"] + " · 처음이면 허용을 눌러 주세요", Intent(Settings.Panel.ACTION_WIFI))
        return Result(true, "휴대폰이 와이파이를 기억했습니다. 처음이면 휴대폰에서 허용해 주세요")
    }

    private fun copy(ctx: Context, text: String): Result {
        // 클립보드는 화면 스레드에서 만집니다.
        Handler(Looper.getMainLooper()).post {
            try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Glim", text)) } catch (e: Exception) {}
        }
        note(ctx, "복사했습니다 (${text.length}자)", text.replace('\n', ' ').take(120), null, text)
        return Result(true, "휴대폰 클립보드에 넣었습니다")
    }

    // ---- 화면을 여는 것 ----

    private fun open(ctx: Context, intent: Intent, title: String, text: String, done: String): Result {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        var opened = false
        if (direct(ctx)) opened = try { ctx.startActivity(intent); true } catch (e: Exception) { false }
        note(ctx, if (opened) title else "$title — 눌러서 열기", text, intent)
        return Result(true, if (opened) done else "휴대폰 알림을 눌러 마무리하세요")
    }

    private fun note(ctx: Context, title: String, text: String, tap: Intent?, long: String? = null) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "안경이 시킨 일", NotificationManager.IMPORTANCE_HIGH))
            val b = Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle(title).setContentText(text).setAutoCancel(true)
            if (long != null) b.setStyle(Notification.BigTextStyle().bigText(long.take(2000)))
            val id = seq++
            if (tap != null) b.setContentIntent(PendingIntent.getActivity(ctx, id, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            nm.notify(id, b.build())
        } catch (e: Exception) {}
    }
}
