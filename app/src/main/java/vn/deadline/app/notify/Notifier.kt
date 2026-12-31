package vn.deadline.app.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationCompat
import vn.deadline.app.R
import vn.deadline.app.core.AlarmType
import vn.deadline.app.core.Fmt
import vn.deadline.app.core.FocusMode
import vn.deadline.app.core.FocusSession
import vn.deadline.app.core.FocusStatus
import vn.deadline.app.core.FocusTimer
import vn.deadline.app.core.DeviceClock
import vn.deadline.app.core.RefType
import vn.deadline.app.core.Wanted
import vn.deadline.app.ui.MainActivity

enum class Channel(val id: String, val title: String, val level: Int) {
    DEADLINE("deadline", "Deadline", NotificationManager.IMPORTANCE_HIGH),
    EVENT("event", "Buổi học và cuộc hẹn", NotificationManager.IMPORTANCE_HIGH),
    SESSION("session", "Phiên làm việc", NotificationManager.IMPORTANCE_DEFAULT),
    OVERVIEW("overview", "Tổng quan ngày", NotificationManager.IMPORTANCE_DEFAULT),
    REVIEW("review", "Rà soát tối", NotificationManager.IMPORTANCE_LOW),
    FOCUS_END("focus_end", "Hết giờ tập trung", NotificationManager.IMPORTANCE_HIGH),
    FOCUS("focus", "Đang tập trung", NotificationManager.IMPORTANCE_LOW),
}

class Notifier(private val ctx: Context) {
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        for (c in Channel.entries) nm.createNotificationChannel(NotificationChannel(c.id, c.title, c.level).apply {
            if (c == Channel.FOCUS_END) {
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 600)
                setSound(Settings.System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            }
        })
    }

    val enabled get() = nm.areNotificationsEnabled()
    fun channelOn(c: Channel) = nm.getNotificationChannel(c.id)?.importance != NotificationManager.IMPORTANCE_NONE

    private fun channel(t: AlarmType) = when (t) {
        AlarmType.DEADLINE -> Channel.DEADLINE
        AlarmType.EVENT, AlarmType.TEST -> Channel.EVENT
        AlarmType.SESSION -> Channel.SESSION
        AlarmType.OVERVIEW -> Channel.OVERVIEW
        AlarmType.REVIEW -> Channel.REVIEW
    }

    private fun base(c: Channel) = NotificationCompat.Builder(ctx, c.id)
        .setSmallIcon(R.drawable.ic_stat).setColor(0xFF141A2E.toInt()).setAutoCancel(true)
        .setPriority(if (c.level >= NotificationManager.IMPORTANCE_HIGH) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

    fun open(code: Int, put: Intent.() -> Unit = {}): PendingIntent = PendingIntent.getActivity(ctx, code,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply(put),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun action(code: Int, name: String, tag: String, w: Wanted): PendingIntent = PendingIntent.getBroadcast(ctx, code,
        Intent(ctx, ActionReceiver::class.java).setAction(name).putExtra("tag", tag).putExtra("type", w.type.name).putExtra("ref", w.refType.name)
            .putExtra("id", w.refId).putExtra("date", w.refDate?.toString()).putExtra("title", w.title),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun show(w: Wanted) {
        val tag = "${w.type}:${w.refType}:${w.refId}:${w.refDate}"
        val code = tag.hashCode()
        val b = base(channel(w.type)).setContentTitle(w.title).setContentText(w.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(w.text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open(code) { putExtra("ref", w.refType.name).putExtra("id", w.refId).putExtra("date", w.refDate?.toString()) })
        if (w.refType != RefType.NONE) {
            if (w.refType != RefType.PROJECT) b.addAction(0, "Xong", action(code + 1, ActionReceiver.DONE, tag, w))
            b.addAction(0, "Hoãn 10 phút", action(code + 2, ActionReceiver.SNOOZE, tag, w))
        }
        if (w.type == AlarmType.SESSION) b.addAction(0, "Bắt đầu tập trung", open(code + 3) { putExtra("focusSession", w.refId).putExtra("tag", tag) })
        post(tag, 1, b.build())
    }

    fun missed(n: Int) = post("missed", 2, base(Channel.EVENT).setContentTitle("Bạn đã lỡ $n nhắc")
        .setContentText("Máy tắt hoặc app bị dừng lúc đó. Chạm để xem hôm nay.").setContentIntent(open(2)).build())

    fun focusRunning(f: FocusSession, c: DeviceClock) {
        val b = base(Channel.FOCUS).setContentTitle(f.title).setOngoing(true).setAutoCancel(false).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(open(3) { putExtra("openFocus", true) })
        if (f.status == FocusStatus.RUNNING) {
            val down = f.mode == FocusMode.COUNTDOWN
            b.setContentText("Đang tập trung").setUsesChronometer(true).setShowWhen(true).setChronometerCountDown(down)
                .setWhen(if (down) c.wall + FocusTimer.remaining(f, c) else c.wall - FocusTimer.focused(f, c))
        } else b.setContentText("Đang tạm dừng, đã làm ${Fmt.dur((f.focusedMs / 60_000).toInt())}").setShowWhen(false)
        post("focus", 3, b.build())
    }

    fun focusEnd(title: String, text: String) = post("focusEnd", 4, base(Channel.FOCUS_END).setContentTitle(title).setContentText(text)
        .setCategory(NotificationCompat.CATEGORY_ALARM).setContentIntent(open(4) { putExtra("openFocus", true) }).build())

    fun cancelFocus() = nm.cancel("focus", 3)
    fun cancel(tag: String) = nm.cancel(tag, 1)

    /** Tắt quyền thì hệ thống bỏ qua thông báo; trạng thái này đã hiện rõ ở Hôm nay và Kiểm tra thông báo. */
    private fun post(tag: String, id: Int, n: Notification) { if (enabled) nm.notify(tag, id, n) }
}
