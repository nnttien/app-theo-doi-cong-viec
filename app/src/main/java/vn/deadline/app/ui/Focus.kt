package vn.deadline.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import vn.deadline.app.audio.SoundCatalog
import vn.deadline.app.audio.SoundPlayer
import vn.deadline.app.core.*
import vn.deadline.app.data.Settings
import vn.deadline.app.notify.FocusControl
import java.time.LocalDate

private fun hm(ms: Long) = Fmt.dur((ms / 60_000).toInt())

@Composable
fun GardenScreen(vm: AppVm, s: Snapshot) {
    val today = rememberNow().toLocalDate()
    var mon by remember { mutableStateOf(today.monday) }
    val week = s.focus.filter { it.endedAt != null && it.date in mon..mon.plusDays(6) }
    val total = week.sumOf { it.focusedMs }
    val by = week.groupBy { it.categoryId }.mapValues { e -> e.value.sumOf { it.focusedMs } }.entries.sortedByDescending { it.value }
    val active = s.focus.lastOrNull { it.endedAt == null }
    val k = colors
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 20.dp)) {
        item {
            Muted("Khu vườn tuần ${Fmt.dm(mon)} đến ${Fmt.dm(mon.plusDays(6))}", style = T.body)
            Heading(if (total < 60_000) "Vườn chưa có cây" else hm(total), style = T.display)
            Row(Modifier.fillMaxWidth().padding(top = 14.dp).clip(Shape.card).background(k.surface).padding(6.dp, 12.dp).heightIn(min = 172.dp), verticalAlignment = Alignment.Bottom) {
                for (i in 0L..6L) {
                    val d = mon.plusDays(i)
                    val list = week.filter { it.date == d && Garden.planted(it) }
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "${Fmt.dayDm(d)}, ${list.size} cây" }, horizontalAlignment = Alignment.CenterHorizontally) {
                        if (list.size > 3) Tx("+${list.size - 3}", T.label, k.muted)
                        list.takeLast(3).forEach { f ->
                            val z = if (Garden.big(f)) 44.dp else 34.dp
                            Plant(s.catKey(f.categoryId), if (f.status == FocusStatus.COMPLETED) GrowthStage.BLOOM else GrowthStage.of(f, f.focusedMs), Modifier.padding(bottom = 2.dp).size(z))
                        }
                        Muted(Fmt.dayShort(d), Modifier.padding(top = 6.dp))
                    }
                }
            }
            Muted("Mỗi cây là một phiên từ 10 phút. Cây lớn: từ 50 phút.", Modifier.padding(top = 8.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextBtn("Tuần trước", color = k.muted) { mon = mon.minusWeeks(1) }
                if (mon != today.monday) TextBtn("Tuần này") { mon = today.monday }
            }
            if (by.isNotEmpty()) Heading("Theo hạng mục", Modifier.padding(top = 6.dp))
            by.forEach { (c, ms) ->
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) { Tx(s.catName(c), T.body, k.ink); Tx(hm(ms), T.strong, k.ink) }
                Bar(ms.toFloat() / by.first().value.coerceAtLeast(1), s.catColors(c).strong, Modifier.padding(top = 6.dp), k.surface)
            }
            Btn(if (active != null) "Mở phiên đang chạy" else "Bắt đầu tập trung", Modifier.fillMaxWidth().padding(top = 22.dp)) {
                if (active != null) vm.open(Page.Focus) else vm.sheet = SheetKind.FocusSetup()
            }
            TextBtn("Nghe tiếng nền", Modifier.fillMaxWidth()) { vm.sheet = SheetKind.Sounds }
        }
    }
}

@Composable
fun FocusSetupSheet(vm: AppVm, s: Snapshot, st: Settings, f: SheetKind.FocusSetup) {
    val opts = listOf(25, 50, 0, -1)
    var pick by remember { mutableIntStateOf(opts.indexOf(st.focusMinutes).let { if (it < 0) 2 else it }) }
    var custom by remember { mutableIntStateOf(st.focusMinutes.takeIf { it !in opts } ?: 35) }
    var cat by remember { mutableStateOf(f.categoryId ?: s.categories.firstOrNull { it.colorKey == "study" }?.id ?: s.categories.first().id) }
    var askCat by remember { mutableStateOf(false) }
    val running = s.focus.any { it.endedAt == null }
    Sheet({ vm.sheet = null }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Heading(f.title, Modifier.weight(1f))
            CatTag(s.catName(cat), s.catKey(cat), if (f.taskId == null) ({ askCat = true }) else null)
        }
        if (running) Tx("Đang có một phiên chạy. Dừng phiên đó trước khi bắt đầu phiên mới.", T.body, colors.danger, Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(10.dp))
        Choices(listOf("25 phút, nghỉ 5", "50 phút, nghỉ 10", "Tự chọn", "Đếm tăng"), pick) { pick = it }
        if (pick == 2) {
            Tx("$custom phút", T.title, colors.ink, Modifier.padding(top = 8.dp))
            Slider(custom.toFloat(), { custom = (it / 5).toInt() * 5 }, valueRange = 5f..180f, colors = sliderColors())
        }
        Btn(if (running) "Mở phiên đang chạy" else "Bắt đầu", Modifier.fillMaxWidth().padding(top = 16.dp)) {
            val up = pick == 3
            val min = if (pick == 2) custom.coerceAtLeast(5) else opts[pick]
            vm.run {
                if (!running) {
                    if (!up) vm.c.prefs.update { it.copy(focusMinutes = min) }
                    vm.c.focus.start(FocusSession(taskId = f.taskId, sessionId = f.sessionId, eventId = f.eventId, categoryId = cat, title = f.title, date = LocalDate.now(), startedAt = 0,
                        mode = if (up) FocusMode.COUNT_UP else FocusMode.COUNTDOWN, plannedMin = if (up) null else min))
                }
                vm.sheet = null
                vm.open(Page.Focus)
            }
        }
    }
    if (askCat) CategoryDialog(s.categories, { askCat = false }) { cat = it.id }
}

@Composable
fun sliderColors() = SliderDefaults.colors(thumbColor = colors.ink, activeTrackColor = colors.ink, inactiveTrackColor = colors.line)

@Composable
fun FocusScreen(vm: AppVm, s: Snapshot, st: Settings) {
    val k = colors
    val f = s.focus.lastOrNull { it.endedAt == null }
    val last = s.focus.lastOrNull()
    var clock by remember { mutableStateOf(vm.repo.clock()) }
    LaunchedEffect(f?.id, f?.status) {
        while (true) {
            clock = vm.repo.clock()
            val ms = f?.let { FocusTimer.focused(it, clock) } ?: 0
            if (f?.status == FocusStatus.RUNNING && ms / 1000 % 60 == 59L) vm.c.focus.checkpoint()
            delay(1000 - ms % 1000)
        }
    }
    Column(Modifier.fillMaxSize().background(k.background).systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp, 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconBtn(Icons.back, "Quay lại", Modifier.align(Alignment.Start).offset((-12).dp)) { vm.back() }
        if (f == null) { FocusDone(vm, s, st, last, clock.wall); return@Column }
        val ms = FocusTimer.focused(f, clock)
        val down = f.mode == FocusMode.COUNTDOWN
        val target = (f.plannedMin ?: 25) * 60_000L
        val sub = when {
            f.status == FocusStatus.PAUSED -> "Đang tạm dừng"
            f.taskId != null && f.sessionId != null -> s.sessions.filter { it.taskId == f.taskId }.sortedWith(compareBy({ it.date }, { it.startMin })).let { l -> "Phiên ${l.indexOfFirst { it.id == f.sessionId } + 1} trên ${l.size}" + if (down) " · ${f.plannedMin} phút" else "" }
            down -> "${f.plannedMin} phút"
            else -> "Đếm tăng"
        }
        Heading(f.title)
        Muted(sub, style = T.body)
        val ring = s.catColors(f.categoryId).strong
        Box(Modifier.padding(top = 24.dp).size(264.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 8.dp.toPx()
                val z = Size(size.width - w, size.height - w)
                drawArc(k.line, 0f, 360f, false, Offset(w / 2, w / 2), z, style = Stroke(w))
                drawArc(ring, -90f, 360f * (ms.toFloat() / target).coerceIn(0f, 1f), false, Offset(w / 2, w / 2), z, style = Stroke(w, cap = StrokeCap.Round))
            }
            Crossfade(GrowthStage.of(f, ms), animationSpec = tween(400), label = "cây") { Plant(s.catKey(f.categoryId), it, Modifier.size(180.dp)) }
        }
        val show = if (down) (target - ms + 999).coerceAtLeast(0) / 1000 else ms / 1000
        Tx(if (show >= 3600) "%d:%02d:%02d".format(show / 3600, show / 60 % 60, show % 60) else "%02d:%02d".format(show / 60, show % 60), T.clock, k.ink, Modifier.padding(top = 24.dp), 1)
        Muted(if (down) "Cây nở hoa khi hết giờ" else "Bông nhỏ ở 25 phút, bông lớn ở 50 phút", Modifier.padding(top = 8.dp), T.body)
        Row(Modifier.fillMaxWidth().padding(top = 24.dp).clip(Shape.block).background(k.surface).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tx(SoundCatalog.name(st.soundId, s.sounds) ?: "Không có tiếng", T.strong, k.ink, Modifier.widthIn(max = 120.dp), 1)
            if (st.soundId != null) VolumeSlider(vm, st, Modifier.weight(1f).padding(horizontal = 12.dp)) else Spacer(Modifier.weight(1f))
            TextBtn("Đổi", color = k.muted) { vm.sheet = SheetKind.Sounds }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 28.dp), Arrangement.spacedBy(8.dp)) {
            Btn("Dừng", Modifier.width(104.dp), primary = false) { vm.run { vm.c.focus.stop() } }
            if (f.status == FocusStatus.RUNNING) Btn("Tạm dừng", Modifier.weight(1f)) { vm.run { vm.c.focus.pause() } } else Btn("Tiếp tục", Modifier.weight(1f)) { vm.run { vm.c.focus.resume() } }
        }
    }
}

@Composable
private fun ColumnScope.FocusDone(vm: AppVm, s: Snapshot, st: Settings, last: FocusSession?, wall: Long) {
    val k = colors
    if (last == null) { LaunchedEffect(Unit) { vm.back() }; return }
    val rest = if ((last.plannedMin ?: 50) >= 50) 10 else 5
    val full = last.status == FocusStatus.COMPLETED
    Heading(last.title, Modifier.padding(top = 8.dp))
    Muted(FocusControl.summary(last), style = T.body)
    Plant(s.catKey(last.categoryId), if (full) GrowthStage.BLOOM else GrowthStage.of(last, last.focusedMs), Modifier.padding(top = 36.dp).size(200.dp))
    Tx(hm(last.focusedMs), T.display, k.ink, Modifier.padding(top = 24.dp))
    val left = st.breakEndsAt - wall
    if (left > 0) {
        Muted("Đang nghỉ, còn %02d:%02d".format(left / 60_000, left / 1000 % 60), Modifier.padding(top = 8.dp), T.body)
        Btn("Bỏ qua nghỉ", Modifier.fillMaxWidth().padding(top = 28.dp), primary = false) { vm.run { vm.c.focus.cancelBreak() } }
    } else Row(Modifier.fillMaxWidth().padding(top = 36.dp), Arrangement.spacedBy(8.dp)) {
        Btn("Nghỉ $rest phút", Modifier.weight(1f), primary = false) { vm.run { vm.c.focus.startBreak(rest) } }
        Btn("Làm tiếp", Modifier.weight(1f)) { vm.sheet = SheetKind.FocusSetup(last.taskId, null, last.eventId, last.title, last.categoryId) }
    }
}

@Composable
private fun VolumeSlider(vm: AppVm, st: Settings, modifier: Modifier) {
    var v by remember { mutableFloatStateOf(st.volume) }
    Slider(v, { v = it; vm.run { vm.c.sound.setVolume(it) } }, modifier.semantics { contentDescription = "Âm lượng" }, onValueChangeFinished = { vm.run { vm.c.prefs.update { it.copy(volume = v) } } }, colors = sliderColors())
}

@Composable
fun SoundsSheet(vm: AppVm, s: Snapshot, st: Settings) {
    val k = colors
    val playing by vm.c.sound.playing.collectAsStateWithLifecycle()
    val ends by vm.c.sound.timerEnds.collectAsStateWithLifecycle()
    val focusing = s.focus.any { it.endedAt == null }
    var error by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<UserSound?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) vm.run {
            when (val r = vm.c.sound.import(u)) {
                is SoundPlayer.Import.Ok -> { vm.repo.addSound(r.sound); error = null }
                is SoundPlayer.Import.Fail -> error = r.reason
            }
        }
    }
    fun choose(id: String?) = vm.run {
        vm.c.prefs.update { it.copy(soundId = id) }
        if (id == null) vm.c.sound.fadeOut() else vm.c.sound.play(id)
    }
    Sheet({ vm.sheet = null }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Heading("Tiếng nền"); TextBtn("Tắt tiếng") { choose(null) } }
        @Composable fun row(id: String, name: String, hint: String, missing: Boolean = false, more: (() -> Unit)? = null) {
            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).selectable(st.soundId == id, !missing, Role.RadioButton) { choose(id) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) { Tx(name, T.strong, k.ink); Muted(if (missing) "Cần thêm lại file" else if (playing == id) "Đang phát" else hint) }
                more?.let { TextBtn("Sửa", color = k.muted, onClick = it) }
                RadioButton(st.soundId == id, null, Modifier.padding(start = 8.dp))
            }
            HorizontalDivider(color = k.line)
        }
        SoundCatalog.all.forEach { row(it.id, it.name, it.hint) }
        s.sounds.forEach { u -> SoundCatalog.userId(u).let { id -> row(id, u.name, "Bạn thêm từ máy", !vm.c.sound.exists(id)) { edit = u } } }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Tx("Âm lượng", T.body, k.muted); VolumeSlider(vm, st, Modifier.weight(1f).padding(start = 20.dp)) }
        if (!focusing && playing != null) {
            Muted(if (ends > 0) "Tự tắt sau ${((ends - System.currentTimeMillis()) / 60_000 + 1).coerceAtLeast(1)} phút" else "Hẹn tắt")
            Choices(listOf("Không hẹn", "15 phút", "30 phút", "60 phút"), if (ends == 0L) 0 else -1) { vm.c.sound.setTimer(listOf(0, 15, 30, 60)[it]) }
        }
        error?.let { Tx("Chưa thêm được: $it", T.body, k.danger, Modifier.padding(vertical = 8.dp)) }
        Btn("Thêm tiếng từ máy", Modifier.fillMaxWidth().padding(top = 8.dp)) { pick.launch(arrayOf("audio/*", "application/ogg")) }
    }
    edit?.let { u ->
        var name by remember(u) { mutableStateOf(u.name) }
        androidx.compose.material3.AlertDialog({ edit = null }, { TextBtn("Lưu") { if (name.isNotBlank()) vm.run { vm.repo.addSound(u.copy(name = name.trim())) }; edit = null } },
            title = { Heading("Tên tiếng") }, text = { Input(name, { name = it }, "Tên tiếng") },
            dismissButton = { TextBtn("Xóa", color = k.danger) {
                vm.run("Đã xóa tiếng") {
                    val id = SoundCatalog.userId(u)
                    vm.repo.deleteSound(u); vm.c.sound.deleteFile(u)
                    if (st.soundId == id) { vm.c.prefs.update { it.copy(soundId = "white_noise") }; if (playing == id) vm.c.sound.play("white_noise") }
                }
                edit = null
            } })
    }
}
