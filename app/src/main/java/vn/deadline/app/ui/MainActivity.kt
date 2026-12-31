package vn.deadline.app.ui

import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import vn.deadline.app.container
import vn.deadline.app.core.FocusStatus
import vn.deadline.app.core.RefType
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val vm by viewModels<AppVm> { viewModelFactory { initializer { AppVm(container) } } }
    private var strictJob: Job? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            val st by vm.settings.collectAsStateWithLifecycle()
            val s = st ?: return@setContent
            AppTheme(if (s.theme == 0) isSystemInDarkTheme() else s.theme == 2) { Root(vm, s) }
        }
        if (state == null) route(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); route(i) }

    /** Chạm thông báo thì mở đúng việc đó. */
    private fun route(i: Intent) {
        if (i.getBooleanExtra("openFocus", false)) { vm.tab = 2; vm.open(Page.Focus); return }
        val session = i.getLongExtra("focusSession", 0)
        val ref = i.getStringExtra("ref")
        if (session == 0L && ref == null) return
        i.getStringExtra("tag")?.let(container.notifier::cancel)
        vm.run {
            val s = vm.snap.first { it.loaded }
            val id = i.getLongExtra("id", 0)
            if (session != 0L) {
                val w = s.sessions.find { it.id == session } ?: return@run
                val t = s.task(w.taskId) ?: return@run
                vm.sheet = SheetKind.FocusSetup(t.id, w.id, null, t.title, t.categoryId)
            } else when (ref) {
                RefType.EVENT.name -> { vm.tab = 0; s.events.find { it.id == id }?.let { e ->
                    val d = LocalDate.parse(i.getStringExtra("date") ?: e.startDate.toString())
                    val moved = s.exceptions.find { it.eventId == id && it.originalDate == d }
                    vm.sheet = SheetKind.EventEdit(e.copy(startDate = moved?.newDate ?: d, startMin = moved?.newStartMin ?: e.startMin, durationMin = moved?.newDurationMin ?: e.durationMin), d)
                } }
                RefType.TASK.name -> { vm.tab = 3; s.task(id)?.let { vm.sheet = SheetKind.TaskEdit(it) } }
                RefType.PROJECT.name -> { vm.tab = 3; vm.board = 3; vm.open(Page.ProjectDetail(id)) }
                RefType.SESSION.name -> { vm.tab = 0; vm.sheet = SheetKind.SessionEdit(id) }
                else -> vm.tab = 0
            }
        }
    }

    override fun onStart() {
        super.onStart()
        strictJob?.cancel()
        container.scope.launch { container.focus.recover(); container.alarms.sync() }
    }

    /** Chế độ Nghiêm túc: sang app khác quá 15 giây thì tạm dừng. Tắt màn hình không tính là rời app. */
    override fun onStop() {
        super.onStop()
        val pm = getSystemService(PowerManager::class.java)
        if (vm.settings.value?.strictFocus != true || !pm.isInteractive || vm.snap.value.focus.none { it.status == FocusStatus.RUNNING }) return
        val c = container
        strictJob = c.scope.launch {
            delay(15_000)
            if (pm.isInteractive) { c.focus.pause(); c.notifier.focusEnd("Đã tạm dừng tập trung", "Bạn rời app quá 15 giây. Chạm để làm tiếp.") }
        }
    }
}

@Composable
fun Root(vm: AppVm, st: vn.deadline.app.data.Settings) {
    val snap by vm.snap.collectAsStateWithLifecycle()
    val k = colors
    val bar = remember { SnackbarHostState() }
    LaunchedEffect(vm.notice) {
        val n = vm.notice ?: return@LaunchedEffect
        if (bar.showSnackbar(n.text, n.action, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) vm.run { n.onAction() }
        if (vm.notice === n) vm.notice = null
    }
    Box(Modifier.fillMaxSize().background(k.background).semantics { testTagsAsResourceId = true }) {
        if (!snap.loaded || snap.categories.isEmpty()) return@Box
        if (!st.onboarded) { Onboarding(vm, snap); Sheets(vm, snap, st); return@Box }
        val page = vm.pages.lastOrNull()
        BackHandler(page != null || vm.tab != 0) { if (page != null) vm.back() else vm.tab = 0 }
        if (page == Page.Focus) { AppTheme(true) { FocusScreen(vm, snap, st) } } else Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).statusBarsPadding()) {
                when (page) {
                    Page.Settings -> SettingsScreen(vm, snap, st)
                    Page.Health -> HealthScreen(vm)
                    is Page.ProjectDetail -> ProjectScreen(vm, snap, page.id)
                    else -> when (vm.tab) {
                        0 -> TodayScreen(vm, snap, st)
                        1 -> CalendarScreen(vm, snap, st)
                        2 -> GardenScreen(vm, snap)
                        3 -> DeadlineScreen(vm, snap, st)
                        else -> SummaryScreen(snap)
                    }
                }
            }
            if (page == null) BottomBar(vm.tab) { vm.tab = it } else Spacer(Modifier.navigationBarsPadding())
        }
        Sheets(vm, snap, st)
        SnackbarHost(bar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 76.dp))
    }
}

@Composable
private fun BottomBar(tab: Int, onTab: (Int) -> Unit) {
    val k = colors
    Column(Modifier.background(k.surface).navigationBarsPadding()) {
        HorizontalDivider(color = k.line)
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
            listOf("Hôm nay", "Lịch", "Tập trung", "Deadline", "Tổng kết").forEachIndexed { i, s ->
                val on = i == tab
                Column(Modifier.weight(1f).heightIn(min = 64.dp).selectable(on, role = Role.Tab) { onTab(i) }.padding(top = 10.dp), Arrangement.Top, Alignment.CenterHorizontally) {
                    Icon(Icons.nav[i].let { if (on) it.second else it.first }, null, Modifier.size(24.dp), if (on) k.ink else k.muted)
                    androidx.compose.material3.Text(s, Modifier.padding(top = 4.dp), if (on) k.ink else k.muted, style = if (on) T.nav.copy(fontWeight = FontWeight.W700) else T.nav, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
