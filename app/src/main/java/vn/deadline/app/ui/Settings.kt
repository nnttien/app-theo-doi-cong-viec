package vn.deadline.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as Sys
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import vn.deadline.app.core.*
import vn.deadline.app.data.AlarmState
import vn.deadline.app.data.Backup
import vn.deadline.app.data.BackupError
import vn.deadline.app.data.BackupFile
import vn.deadline.app.data.Settings
import vn.deadline.app.notify.Channel
import vn.deadline.app.notify.localTime
import java.time.LocalDate

@Composable
private fun PageScaffold(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 4.dp)) {
        IconBtn(Icons.back, "Quay lại", Modifier.offset((-12).dp), onClick = onBack)
        Heading(title, style = T.display)
        content()
        Spacer(Modifier.height(32.dp))
    }

@Composable
fun SettingsScreen(vm: AppVm, s: Snapshot, st: Settings) {
    val ctx = LocalContext.current
    var time by remember { mutableStateOf<Triple<String, Int, (Settings, Int) -> Settings>?>(null) }
    var cat by remember { mutableStateOf<Category?>(null) }
    var len by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<BackupFile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) vm.run("Đã sao lưu") {
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(Backup.encode(vm.repo.read(), System.currentTimeMillis()).toByteArray()) } }
            vm.c.prefs.update { it.copy(lastBackup = System.currentTimeMillis()) }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) vm.run {
            try {
                error = null
                preview = Backup.decode(withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(u)!!.use { it.readBytes().decodeToString() } })
            } catch (e: BackupError) { error = e.message } catch (_: java.io.IOException) { error = "Không đọc được file này. Dữ liệu hiện tại không đổi." }
        }
    }
    PageScaffold("Cài đặt", vm::back) {
        Heading("Nhắc việc", Modifier.padding(top = 16.dp))
        FieldRow("Kiểm tra thông báo", if (notificationsOn()) "Đang bật" else "Đang tắt", !notificationsOn()) { vm.open(Page.Health) }
        FieldRow("Tổng quan ngày", Fmt.time(st.overviewMin)) { time = Triple("Tổng quan ngày", st.overviewMin) { x, m -> x.copy(overviewMin = m) } }
        FieldRow("Rà soát tối", Fmt.time(st.reviewMin), last = true) { time = Triple("Rà soát tối", st.reviewMin) { x, m -> x.copy(reviewMin = m) } }

        Heading("Giờ cố định", Modifier.padding(top = 20.dp))
        s.events.filter { it.kind == EventKind.ROUTINE && it.untilDate == null }.forEach { e ->
            FieldRow(e.title, Fmt.range(e.startMin ?: 0, e.durationMin)) { vm.sheet = SheetKind.EventEdit(e.copy(startDate = maxOf(e.startDate, LocalDate.now())), maxOf(e.startDate, LocalDate.now())) }
        }
        TextBtn("Thêm giờ cố định") {
            vm.sheet = SheetKind.EventEdit(Event(title = "", categoryId = (s.categories.find { it.colorKey == "health" } ?: s.categories.first()).id, kind = EventKind.ROUTINE,
                startDate = LocalDate.now(), startMin = 12 * 60, freq = Freq.DAILY, reminderOffsets = emptyList()), LocalDate.now())
        }

        Heading("Xếp lịch cho deadline", Modifier.padding(top = 20.dp))
        FieldRow("Tối đa mỗi ngày", Fmt.dur(st.maxPerDay)) { len = 1 }
        FieldRow("Thời gian trống tối thiểu", Fmt.dur(st.minFree)) { len = 2 }
        FieldRow("Ưu tiên từ", Fmt.time(st.focusFrom)) { time = Triple("Ưu tiên từ", st.focusFrom) { x, m -> x.copy(focusFrom = m, focusTo = maxOf(x.focusTo, minOf(m + 60, 1439))) } }
        FieldRow("Ưu tiên đến", Fmt.time(st.focusTo), last = true) { time = Triple("Ưu tiên đến", st.focusTo) { x, m -> x.copy(focusTo = maxOf(m, x.focusFrom + 30)) } }

        Heading("Tập trung", Modifier.padding(top = 20.dp))
        SwitchRow("Nghiêm túc", st.strictFocus, "Sang app khác quá 15 giây thì tạm dừng") { on -> vm.set { it.copy(strictFocus = on) } }

        Heading("Hạng mục", Modifier.padding(top = 20.dp))
        s.categories.forEach { c -> FieldRow(c.name + if (c.archived) " (đã ẩn)" else "", c.weeklyGoalMin?.let { "Mục tiêu ${Fmt.dur(it)} mỗi tuần" } ?: "Sửa") { cat = c } }
        TextBtn("Thêm hạng mục") { cat = Category(name = "", colorKey = "study", sortOrder = s.categories.size) }

        Heading("Giao diện", Modifier.padding(top = 20.dp, bottom = 8.dp))
        Choices(listOf("Theo máy", "Sáng", "Tối"), st.theme) { i -> vm.set { it.copy(theme = i) } }

        Heading("Sao lưu", Modifier.padding(top = 20.dp))
        Muted("Dữ liệu chỉ nằm trên máy này. Gỡ app là mất, nên hãy lưu một file ở nơi an toàn.", Modifier.padding(vertical = 6.dp), T.body)
        if (st.lastBackup > 0) Muted("Lần gần nhất: ${Fmt.full(localTime(st.lastBackup).toLocalDate())}", Modifier.padding(bottom = 6.dp), T.body)
        error?.let { Tx(it, T.body, colors.danger, Modifier.padding(bottom = 6.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Sao lưu", Modifier.weight(1f)) { export.launch("deadline-${LocalDate.now()}.json") }
            Btn("Khôi phục", Modifier.weight(1f), primary = false) { import.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }
        }
    }
    time?.let { (n, v, f) -> TimeDialog(v, n, { time = null }) { m -> vm.set { f(it, m) } } }
    if (len == 1) DurationDialog("Tối đa mỗi ngày", { len = 0 }, listOf(60, 120, 180, 240, 300, 360, 480)) { m -> vm.set { it.copy(maxPerDay = m) } }
    if (len == 2) DurationDialog("Thời gian trống tối thiểu", { len = 0 }, listOf(30, 60, 120, 180, 240)) { m -> vm.set { it.copy(minFree = m) } }
    cat?.let { CategoryEdit(vm, s.categories, it) { cat = null } }
    preview?.let { b ->
        Confirm("Khôi phục bản này?", "Bản ngày ${Fmt.full(localTime(b.exportedAt).toLocalDate())}: ${b.events.size} lịch, ${b.tasks.size} việc, ${b.projects.size} dự án, ${b.focus.size} phiên tập trung.\n\nDữ liệu hiện tại trên máy sẽ bị thay hết.",
            "Thay dữ liệu", { preview = null }, true) { vm.run("Đã khôi phục") { vm.repo.restore(b) } }
    }
}

@Composable
private fun CategoryEdit(vm: AppVm, all: List<Category>, c0: Category, close: () -> Unit) {
    var c by remember { mutableStateOf(c0) }
    val keys = listOf("school", "study", "project", "work", "health", "personal")
    val goals = listOf(null, 120, 300, 600, 900, 1200)
    Sheet(close) {
        Heading(if (c0.id == 0L) "Hạng mục mới" else "Sửa hạng mục")
        Input(c.name, { c = c.copy(name = it) }, "Tên hạng mục", Modifier.padding(vertical = 8.dp))
        Tx("Màu", T.strong, colors.ink)
        Choices(listOf("Lam", "Tím", "Cam", "Ngọc", "Lục", "Hồng"), keys.indexOf(c.colorKey)) { c = c.copy(colorKey = keys[it]) }
        CatTag(c.name.ifBlank { "Xem thử" }, c.colorKey)
        Tx("Mục tiêu mỗi tuần", T.strong, colors.ink, Modifier.padding(top = 10.dp))
        Choices(goals.map { it?.let(Fmt::dur) ?: "Không đặt" }, goals.indexOf(c.weeklyGoalMin)) { c = c.copy(weeklyGoalMin = goals[it]) }
        Input(c.keywords, { c = c.copy(keywords = it) }, "Từ khóa, cách nhau bằng dấu phẩy", Modifier.padding(top = 8.dp), single = false)
        SwitchRow("Ẩn hạng mục", c.archived) { c = c.copy(archived = it) }
        Btn("Lưu", Modifier.fillMaxWidth().padding(top = 12.dp), enabled = c.name.isNotBlank() && !(c.archived && all.none { it.id != c.id && !it.archived })) {
            vm.run("Đã lưu ${c.name}") { vm.repo.saveCategory(c.copy(name = c.name.trim())) }; close()
        }
    }
}

// ---- kiểm tra thông báo ----

private fun Context.appSettings() = startActivity(Intent(Sys.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))

/** Màn Tự khởi chạy của MIUI không có API công khai; mở không được thì về trang thông tin app. */
private fun Context.openAutostart() = try {
    startActivity(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
} catch (_: ActivityNotFoundException) { appSettings() } catch (_: SecurityException) { appSettings() }

@SuppressLint("InlinedApi")
@Composable
fun rememberAskNotification(onResult: (Boolean) -> Unit = {}): () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        onResult(ok)
        if (!ok) ctx.startActivity(Intent(Sys.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Sys.EXTRA_APP_PACKAGE, ctx.packageName))
    }
    return {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else ctx.startActivity(Intent(Sys.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Sys.EXTRA_APP_PACKAGE, ctx.packageName))
    }
}

@Composable
fun HealthScreen(vm: AppVm) {
    val ctx = LocalContext.current
    val log by vm.c.alarms.log.collectAsStateWithLifecycle(emptyList())
    var tick by remember { mutableIntStateOf(0) }
    var testing by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    val ask = rememberAskNotification()
    val on = remember(tick) { vm.c.notifier.enabled }
    val exact = remember(tick) { vm.c.alarms.canExact() }
    PageScaffold("Kiểm tra thông báo", vm::back) {
        Card(Modifier.padding(top = 14.dp)) {
            FieldRow("Quyền thông báo", if (on) "Đang bật" else "Đang tắt", !on)
            FieldRow("Báo đúng giờ", if (exact) "Được phép" else "Chưa được phép", !exact)
            Channel.entries.forEachIndexed { i, c -> val ok = remember(tick) { vm.c.notifier.channelOn(c) }; FieldRow(c.title, if (ok) "Bật" else "Tắt", !ok, i == Channel.entries.lastIndex) }
            if (!on) Btn("Bật thông báo", Modifier.fillMaxWidth().padding(top = 8.dp), onClick = ask)
            else TextBtn("Mở cài đặt thông báo") { ctx.startActivity(Intent(Sys.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Sys.EXTRA_APP_PACKAGE, ctx.packageName)) }
        }
        Heading("Máy Xiaomi, Redmi", Modifier.padding(top = 20.dp))
        Tx("1. Bật Tự khởi chạy cho Deadline!. App không đọc được mục này đang bật hay tắt, nên bạn cần tự xem.", T.body, colors.ink, Modifier.padding(top = 6.dp))
        TextBtn("Mở Tự khởi chạy") { ctx.openAutostart() }
        Tx("2. Trong thông tin app, chọn Tiết kiệm pin: Không hạn chế.", T.body, colors.ink)
        TextBtn("Mở thông tin app") { ctx.appSettings() }
        Tx("3. Đừng bấm Buộc dừng. Android sẽ hủy mọi nhắc cho đến khi bạn mở lại app.", T.body, colors.ink)
        Heading("Thử thật", Modifier.padding(top = 20.dp))
        Muted(if (testing) "Đã đặt. Tắt màn hình và chờ khoảng 1 đến 2 phút." else "Đặt một nhắc thật, rồi tắt màn hình và chờ.", Modifier.padding(vertical = 6.dp), T.body)
        Btn("Thử sau 1 phút", Modifier.fillMaxWidth(), enabled = on) { testing = true; vm.run { vm.c.alarms.snooze(AlarmType.TEST, RefType.NONE, 1, null, "Thử thông báo", 1) } }
        TextBtn("Thử sau 8 giờ (để máy yên qua đêm)", Modifier.fillMaxWidth()) { vm.run("Đã đặt nhắc sau 8 giờ") { vm.c.alarms.snooze(AlarmType.TEST, RefType.NONE, 8, null, "Thử thông báo sau 8 giờ", 480) } }
        Heading("20 nhắc gần nhất", Modifier.padding(top = 20.dp))
        if (log.isEmpty()) Muted("Chưa có nhắc nào.", Modifier.padding(top = 6.dp), T.body)
        log.forEach { a ->
            val at = localTime(a.fireAt)
            val late = a.firedAt?.let { (it - a.fireAt) / 1000 }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Tx(a.label, T.strong, colors.ink, max = 1); Muted("Hẹn ${Fmt.time(at.minuteOfDay)} ngày ${Fmt.dm(at.toLocalDate())}") }
                val bad = a.state == AlarmState.MISSED || (late ?: 0) > 60
                Tx(if (a.state == AlarmState.MISSED) "Bị lỡ" else if ((late ?: 0) < 60) "Trễ $late giây" else "Trễ ${late!! / 60} phút", T.label, if (bad) colors.danger else colors.muted)
            }
            HorizontalDivider(color = colors.line)
        }
    }
}

// ---- mở app lần đầu ----

@Composable
fun Onboarding(vm: AppVm, s: Snapshot) {
    var step by remember { mutableIntStateOf(0) }
    var ask by remember { mutableIntStateOf(-1) }
    // tên, bắt đầu, độ dài
    val rows = remember { mutableStateListOf(Triple("Ngủ", 23 * 60, 420), Triple("Ăn trưa", 11 * 60 + 30, 60), Triple("Ăn tối", 18 * 60 + 30, 45)) }
    val request = rememberAskNotification { step = 2 }
    val on = notificationsOn()
    fun finish() = vm.set { it.copy(onboarded = true) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Muted("Bước ${step + 1} trên 3", style = T.body); TextBtn("Bỏ qua", color = colors.muted) { if (step == 2) finish() else step++ } }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            when (step) {
                0 -> {
                    Heading("Giờ ngủ và giờ ăn", style = T.display)
                    Muted("App sẽ tránh những giờ này khi xếp việc cho bạn.", Modifier.padding(vertical = 8.dp), T.body)
                    rows.forEachIndexed { i, (n, a, l) -> FieldRow(n, Fmt.range(a, l)) { ask = i * 2 } }
                }
                1 -> {
                    Heading("Cho phép nhắc bạn", style = T.display)
                    Muted("Deadline! nhắc trước giờ học và trước hạn nộp. Không có quyền thông báo thì việc vẫn được lưu nhưng bạn sẽ không được nhắc.", Modifier.padding(vertical = 8.dp), T.body)
                    if (on) Tx("Thông báo đang bật", T.strong, colors.ink)
                    Muted("Máy Xiaomi và Redmi cần bật thêm Tự khởi chạy. Vào Cài đặt, Kiểm tra thông báo để làm và thử.", Modifier.padding(top = 8.dp), T.body)
                }
                else -> {
                    Heading("Gõ thử một câu", style = T.display)
                    Muted("App đọc giờ, ngày và cách lặp trong câu. Bạn luôn được xem lại trước khi lưu.", Modifier.padding(vertical = 8.dp), T.body)
                    listOf("học tiếng Anh từ 21h-22h, từ ngày 6/1 -> 9/1", "nộp tiểu luận 23h59 ngày 15/1, cần 6 tiếng", "mai 14h họp nhóm").forEach { x -> Card(Modifier.padding(top = 8.dp), { vm.sheet = SheetKind.QuickAdd(x) }) { Tx(x, T.body, colors.ink) } }
                }
            }
        }
        Btn(when (step) { 0 -> "Lưu và tiếp tục"; 1 -> if (on) "Tiếp tục" else "Cho phép thông báo"; else -> "Vào app" }, Modifier.fillMaxWidth()) {
            when (step) {
                0 -> {
                    val cat = (s.categories.find { it.colorKey == "health" } ?: s.categories.first()).id
                    val today = LocalDate.now()
                    vm.run {
                        // Giấc ngủ bắt đầu từ đêm qua để sáng nay đã được trừ.
                        rows.forEach { (n, a, l) -> vm.repo.addEvent(Event(title = n, categoryId = cat, kind = EventKind.ROUTINE, startDate = if (a + l > 1440) today.minusDays(1) else today, startMin = a, durationMin = l, freq = Freq.DAILY, reminderOffsets = emptyList())) }
                    }
                    step = 1
                }
                1 -> if (on) step = 2 else request()
                else -> finish()
            }
        }
    }
    if (ask >= 0) {
        val i = ask / 2
        val (n, a, l) = rows[i]
        if (ask % 2 == 0) TimeDialog(a, "$n từ", { if (ask % 2 == 0) ask = -1 }) { rows[i] = Triple(n, it, l); ask = i * 2 + 1 }
        else TimeDialog((a + l) % 1440, "$n đến", { ask = -1 }) { e -> rows[i] = Triple(n, a, ((e - a + 1440) % 1440).let { d -> if (d == 0) 60 else d }) }
    }
}

// ---- tổng kết ----

@Composable
fun SummaryScreen(s: Snapshot) {
    val now = rememberNow()
    val today = now.toLocalDate()
    var mon by remember { mutableStateOf(today.monday) }
    val sun = mon.plusDays(6)
    val k = colors
    val items = remember(s, mon) { Agenda.items(s, mon, sun).filter { it.date in mon..sun && !it.routine } }
    // Phiên và lịch đã xong, cộng giờ tập trung thật; phần nào đã có giờ tập trung thì không cộng lại.
    val by = remember(s, mon) {
        val focus = s.focus.filter { it.endedAt != null && it.date in mon..sun }
        val sessions = focus.mapNotNullTo(HashSet()) { it.sessionId }
        val events = focus.mapNotNullTo(HashSet()) { f -> f.eventId?.let { it to f.date } }
        val tasks = focus.mapNotNullTo(HashSet()) { it.taskId }
        val out = HashMap<Long, Int>()
        focus.forEach { out.merge(it.categoryId, (it.focusedMs / 60_000).toInt(), Int::plus) }
        items.filter { it.done && !it.allDay }.forEach { i ->
            val counted = when (i.kind) { ItemKind.SESSION -> i.refId in sessions; ItemKind.EVENT -> (i.refId to i.date) in events; ItemKind.TASK -> i.refId in tasks }
            if (!counted) out.merge(i.categoryId, i.durationMin, Int::plus)
        }
        out.filterValues { it > 0 }
    }
    val rows = s.categories.filter { by.containsKey(it.id) || (it.weeklyGoalMin != null && !it.archived) }.sortedByDescending { by[it.id] ?: 0 }
    val top = rows.maxOfOrNull { maxOf(by[it.id] ?: 0, it.weeklyGoalMin ?: 0) }?.coerceAtLeast(1) ?: 1
    val total = by.values.sum()
    val taskDone = s.tasks.filter { t -> t.status == ItemStatus.DONE && t.doneAt?.let { localTime(it).toLocalDate() in mon..sun } == true }
    val doneCount = items.count { it.done && it.kind == ItemKind.EVENT } + taskDone.size
    val late = s.tasks.count { t -> t.status != ItemStatus.DROPPED && t.dueDate in mon..sun && t.dueAt < now && (t.doneAt == null || localTime(t.doneAt) > t.dueAt) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 8.dp)) {
        Muted("Tuần ${Fmt.dm(mon)} đến ${Fmt.dm(sun)}", style = T.body)
        Heading(if (total == 0) "Chưa có giờ nào" else "Đã làm ${Fmt.dur(total)}", style = T.display)
        Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
            Card(Modifier.weight(1f)) { Tx("$doneCount", T.number, k.ink); Muted("việc xong") }
            Card(Modifier.weight(1f)) { Tx("$late", T.number, if (late > 0) k.danger else k.ink); Muted("lần trễ hạn") }
        }
        Heading("Giờ theo hạng mục", Modifier.padding(top = 20.dp))
        if (rows.isEmpty()) Muted("Đánh dấu xong lịch học hoặc chạy đồng hồ tập trung thì giờ sẽ hiện ở đây.", Modifier.padding(top = 8.dp), T.body)
        rows.forEach { c ->
            val m = by[c.id] ?: 0
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.SpaceBetween) { Tx(c.name, T.body, k.ink); Tx(Fmt.dur(m) + (c.weeklyGoalMin?.let { " trên ${Fmt.dur(it)}" } ?: ""), T.strong, k.ink) }
            Bar(m.toFloat() / top, k.cat(c.colorKey).strong, Modifier.padding(top = 8.dp), k.surface, c.weeklyGoalMin?.let { it.toFloat() / top })
        }
        if (rows.any { it.weeklyGoalMin != null }) Muted("Vạch đứng là mục tiêu tuần.", Modifier.padding(top = 10.dp))
        val open = s.projects.filter { it.status == ItemStatus.OPEN }
        if (open.isNotEmpty()) {
            Heading("Dự án", Modifier.padding(top = 22.dp))
            open.forEach { p ->
                val r = Tracking.project(p, s.tasks, now)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) { Tx(p.title, T.body, k.ink, Modifier.weight(1f), 1); Tx("${r.done} trên ${r.total} việc", T.strong, k.ink) }
                Bar(r.ratio, k.cat(s.catKey(p.categoryId)).strong, Modifier.padding(top = 8.dp), k.surface, r.elapsed)
            }
            Muted("Vạch đứng là thời gian đã qua.", Modifier.padding(top = 10.dp))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.SpaceBetween) {
            TextBtn("Tuần trước", color = k.muted) { mon = mon.minusWeeks(1) }
            if (mon != today.monday) TextBtn("Tuần này") { mon = today.monday }
        }
    }
}
