package com.anhemmadrid.hydratracker

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.anhemmadrid.hydratracker.ui.C
import com.anhemmadrid.hydratracker.family.EXTRA_FAMILY_REMINDER
import com.anhemmadrid.hydratracker.ui.FamilyNoteScreen
import com.anhemmadrid.hydratracker.ui.FeedbackBar
import com.anhemmadrid.hydratracker.ui.FollowingScreen
import com.anhemmadrid.hydratracker.ui.HistoryScreen
import com.anhemmadrid.hydratracker.ui.HydraTheme
import com.anhemmadrid.hydratracker.ui.Icon
import com.anhemmadrid.hydratracker.ui.QuantityScreen
import com.anhemmadrid.hydratracker.ui.ReminderScreen
import com.anhemmadrid.hydratracker.ui.RemoteScreen
import com.anhemmadrid.hydratracker.ui.SettingsScreen
import com.anhemmadrid.hydratracker.ui.SharingScreen
import com.anhemmadrid.hydratracker.ui.SupplementScreen
import com.anhemmadrid.hydratracker.ui.TodayScreen
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val vm: HydraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        setContent { HydraTheme { App(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_REMINDER, false) == true) {
            intent.removeExtra(EXTRA_OPEN_REMINDER)
            vm.openReminder()
        }
        intent?.getStringExtra(EXTRA_FAMILY_REMINDER)?.let { id ->
            intent.removeExtra(EXTRA_FAMILY_REMINDER)
            vm.openFamilyReminder(id)
        }
    }
}

@Composable
fun App(vm: HydraViewModel) {
    val entries by vm.entries.collectAsStateWithLifecycle()
    val screen = vm.screen
    val scroll = rememberScrollState()
    val notifyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermission() }
    val requestNotify = {
        if (Build.VERSION.SDK_INT >= 33 && !vm.canNotify) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = screen != Screen.Today) { vm.back() }
    LaunchedEffect(screen) { scroll.scrollTo(0) }
    LifecycleResumeEffect(Unit) {
        vm.refreshPermission()
        vm.startPolling()
        onPauseOrDispose { vm.stopPolling() }
    }
    LaunchedEffect(Unit) { while (true) { vm.tick(); delay(15_000) } }

    Column(Modifier.fillMaxSize().background(C.Paper).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(R.drawable.ic_water, 26)
            Spacer(Modifier.width(6.dp))
            Text("Hydra Tracker", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = C.Ink)
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 1.dp).background(C.SoftLine))
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 20.dp)) {
            when (screen) {
                Screen.Today -> TodayScreen(vm, entries)
                Screen.History -> HistoryScreen(vm, entries)
                Screen.Settings -> SettingsScreen(vm, requestNotify)
                is Screen.Quantity -> QuantityScreen(vm, screen)
                Screen.Supplement -> SupplementScreen(vm)
                Screen.Reminder -> ReminderScreen(vm)
                Screen.Sharing -> SharingScreen(vm, requestNotify)
                Screen.Following -> FollowingScreen(vm)
                is Screen.Remote -> RemoteScreen(vm, screen)
                is Screen.FamilyNote -> FamilyNoteScreen(vm, screen)
            }
            vm.feedback?.let { FeedbackBar(it.message, it.undo != null, vm::undo) }
            if (vm.audioError) {
                Text("Máy chưa có giọng tiếng Việt. Bạn vẫn xem được nội dung trên màn hình.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
            }
        }
        TabBar(screen.tab, vm::selectTab)
    }
}

@Composable
private fun TabBar(current: Tab, onSelect: (Tab) -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp).background(C.SoftLine))
    Row(Modifier.fillMaxWidth().background(C.Paper).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(Triple(Tab.TODAY, "Hôm nay", R.drawable.ic_water), Triple(Tab.HISTORY, "Lịch sử", R.drawable.ic_history), Triple(Tab.SETTINGS, "Cài đặt", R.drawable.ic_settings))
            .forEach { (tab, label, icon) ->
                val selected = tab == current
                Column(
                    Modifier.weight(1f).heightIn(min = 60.dp)
                        .background(if (selected) C.Mint else Color.Transparent, RoundedCornerShape(14.dp))
                        .border(1.dp, if (selected) C.Line else Color.Transparent, RoundedCornerShape(14.dp))
                        .selectable(selected, role = Role.Tab) { onSelect(tab) }
                        .padding(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Icon(icon, 26)
                    Text(label, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = C.Ink)
                }
            }
    }
}
