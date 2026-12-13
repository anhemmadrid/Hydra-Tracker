package com.anhemmadrid.hydratracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anhemmadrid.hydratracker.CUP_MAX
import com.anhemmadrid.hydratracker.CUP_MIN
import com.anhemmadrid.hydratracker.HydraViewModel
import com.anhemmadrid.hydratracker.Kind
import com.anhemmadrid.hydratracker.Link
import com.anhemmadrid.hydratracker.R
import com.anhemmadrid.hydratracker.Screen
import com.anhemmadrid.hydratracker.data.Entry
import com.anhemmadrid.hydratracker.dateKey
import com.anhemmadrid.hydratracker.formatCups
import com.anhemmadrid.hydratracker.formatDate
import com.anhemmadrid.hydratracker.formatInt
import com.anhemmadrid.hydratracker.formatTime
import com.anhemmadrid.hydratracker.hasMixedCups
import com.anhemmadrid.hydratracker.levelFraction
import com.anhemmadrid.hydratracker.parseIntIn
import com.anhemmadrid.hydratracker.totalsFor
import com.anhemmadrid.hydratracker.validTime
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

private fun localOf(millis: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())

// ---------------- Hôm nay ----------------
@Composable
fun ColumnScope.TodayScreen(vm: HydraViewModel, entries: List<Entry>) {
    val s = vm.settings
    val day = dateKey(vm.today)
    val t = totalsFor(entries, day)
    val cups = formatCups(t.water.ml, s.cup)
    val target = formatCups(s.goalMl, s.cup)
    val remaining = (s.goalMl - t.water.ml).coerceAtLeast(0)
    val mixed = hasMixedCups(entries, s.cup, day)

    Title("Hôm nay", formatDate(vm.today))
    Card(
        Modifier.clickable(role = Role.Button, onClickLabel = "Nghe tổng hôm nay") { vm.readToday() }
            .semantics(mergeDescendants = true) {
                contentDescription = "Tổng hôm nay. Nước, $cups trên $target ly. Sữa, ${t.milk.cups} ly. Thuốc bổ, ${t.supplement} lần. Chạm để nghe."
            },
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tổng hôm nay", style = LabelStyle, color = C.Action, modifier = Modifier.weight(1f))
                Icon(R.drawable.ic_sound, 28)
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Glass(levelFraction(t.water.ml, s.goalMl), vm.celebratePending, vm::celebrated)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(if (mixed) "Nước · ly quy đổi" else "Nước đã ghi", style = LabelStyle.copy(fontSize = 17.sp), color = C.Action)
                    FlowRow(verticalArrangement = Arrangement.Bottom) {
                        Text(cups, fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.ExtraBold, color = C.Ink)
                        Text(" / $target ly", fontSize = 20.sp, color = C.Muted, modifier = Modifier.align(Alignment.Bottom).padding(bottom = 6.dp))
                    }
                    if (remaining > 0) Text("Còn ${formatCups(remaining, s.cup)} ly để đạt mục tiêu", style = MaterialTheme.typography.bodyMedium)
                    Text("Mục tiêu ${formatInt(s.goalMl)} ml", style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (remaining == 0) {
                Text(
                    "✓  Đã đạt mục tiêu hôm nay!", style = LabelStyle, color = C.Action,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFF7FAF2), RoundedCornerShape(10.dp))
                        .border(1.dp, Color(0xFF527B64), RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 1.dp).background(C.SoftLine))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(R.drawable.ic_milk, 22); Spacer(Modifier.width(4.dp))
                    Text("Sữa · ${t.milk.cups} ly", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(R.drawable.ic_supplement, 22); Spacer(Modifier.width(4.dp))
                    Text(if (t.supplement > 0) "Thuốc bổ · ${t.supplement} lần" else "Thuốc bổ · Chưa ghi", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp))
                }
            }
        }
    }

    if (vm.reminderActive) Banner(R.drawable.ic_bell, "Đến giờ uống nước", "Chạm để mở lời nhắc") { vm.openReminder() }
    vm.dueFamilyReminders.forEach { r ->
        Banner(R.drawable.ic_family, "Lời nhắc từ ${r.sender}", r.message) { vm.openFamilyReminder(r.id) }
    }
    val pending = vm.family?.incoming?.filter { it.state == "pending" }.orEmpty()
    if (pending.isNotEmpty()) {
        Banner(R.drawable.ic_family, "Yêu cầu chia sẻ lịch sử",
            if (pending.size == 1) "${pending[0].name} đang chờ bạn xác nhận." else "${pending.size} yêu cầu đang chờ.") { vm.go(Screen.Sharing) }
    }

    Section("Ghi nhanh", Modifier.padding(top = 24.dp, bottom = 12.dp))
    val choice = @Composable { kind: Kind, m: Modifier ->
        Column(
            m.heightIn(min = 108.dp).background(kind.tint(), RoundedCornerShape(16.dp)).border(1.dp, C.Line, RoundedCornerShape(16.dp))
                .clickable(role = Role.Button) { vm.chooseKind(kind) }.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Icon(kind.icon(), 46)
            Text(kind.label, style = LabelStyle, color = C.Ink, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (bigFont()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Kind.entries.forEach { choice(it, Modifier.fillMaxWidth()) } }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Kind.entries.forEach { choice(it, Modifier.weight(1f)) } }
    }
}

@Composable
private fun Banner(icon: Int, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().background(C.Blue, RoundedCornerShape(14.dp)).border(1.dp, C.Line, RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, 28); Spacer(Modifier.width(12.dp))
        Column { Text(title, style = LabelStyle, color = C.Ink); Text(detail, style = MaterialTheme.typography.bodyMedium) }
    }
}

// ---------------- Chọn số ly / Thuốc bổ ----------------
@Composable
fun ColumnScope.QuantityScreen(vm: HydraViewModel, s: Screen.Quantity) {
    BackLink(if (s.editing != null) "Lịch sử" else "Quay lại") { vm.back() }
    FlowIcon(s.kind)
    Title(vm.quantityQuestion(s.kind, s.editing))
    val option = @Composable { n: Int, m: Modifier ->
        Column(
            m.heightIn(min = 116.dp).background(if (s.editing?.cups == n) C.Mint else C.Surface, RoundedCornerShape(16.dp))
                .border(if (s.editing?.cups == n) 3.dp else 1.dp, if (s.editing?.cups == n) C.Action else C.Line, RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClickLabel = "Chọn $n ly") { vm.record(n) }
                .semantics(mergeDescendants = true) { contentDescription = "$n ly" }.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("$n", fontSize = 48.sp, fontWeight = FontWeight.ExtraBold, color = C.Action)
            Text("ly", style = LabelStyle, color = C.Ink)
        }
    }
    if (bigFont()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { (1..3).forEach { option(it, Modifier.fillMaxWidth()) } }
    else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { (1..3).forEach { option(it, Modifier.weight(1f)) } }
    if (s.editing != null) SecondButton("Xóa lần ghi", { vm.deleteEntry(s.editing) }, Modifier.padding(top = 18.dp), danger = true)
}

@Composable
private fun FlowIcon(kind: Kind?, icon: Int = kind?.icon() ?: R.drawable.ic_bell) {
    Box(Modifier.padding(bottom = 16.dp).size(96.dp).background(kind?.tint() ?: C.Blue, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, 62)
    }
}

@Composable
fun ColumnScope.SupplementScreen(vm: HydraViewModel) {
    BackLink("Quay lại") { vm.back() }
    FlowIcon(Kind.SUPPLEMENT)
    Title("Đã dùng thuốc bổ?", "App ghi lại giờ bạn xác nhận.")
    MainButton("Đã dùng", { vm.record(1) }, icon = R.drawable.ic_check_light)
}

@Composable
fun ColumnScope.ReminderScreen(vm: HydraViewModel) {
    BackLink("Về Hôm nay") { vm.dismissReminder() }
    FlowIcon(null)
    Title("Đến giờ uống nước", "Uống xong, chọn số ly để ghi lại.")
    MainButton("Ghi nước đã uống", { vm.chooseKind(Kind.WATER, fromReminder = true) })
    SecondButton("Đóng lời nhắc", { vm.dismissReminder() }, Modifier.padding(top = 12.dp))
}

// ---------------- Lịch sử ----------------
@Composable
fun ColumnScope.HistoryScreen(vm: HydraViewModel, entries: List<Entry>) {
    Title("Lịch sử")
    if (entries.isEmpty()) { Empty("Chưa có lần nào được ghi."); return }
    val today = dateKey(vm.today)
    entries.groupBy { it.day }.forEach { (day, list) ->
        DayHeading(if (day == today) "Hôm nay" else formatDate(LocalDate.parse(day)))
        list.forEach { e ->
            val time = formatTime(localOf(e.atMillis))
            val detail = if (e.kind == Kind.SUPPLEMENT) "Đã dùng" else "${e.cups} ly · khoảng ${formatInt(e.cups * e.cup)} ml"
            EntryRow(e.kind, e.kind.label, "$time · $detail") {
                val label = if (e.kind == Kind.SUPPLEMENT) "Xóa" else "Sửa"
                SecondButton(label, { if (e.kind == Kind.SUPPLEMENT) vm.deleteEntry(e) else vm.chooseKind(e.kind, editing = e) },
                    Modifier.widthIn(min = 88.dp).width(androidx.compose.foundation.layout.IntrinsicSize.Max).semantics { contentDescription = "$label lần ghi ${e.kind.lower} lúc $time" })
            }
        }
    }
}

@Composable
private fun DayHeading(text: String) =
    Text(text, style = LabelStyle.copy(fontSize = 17.sp), color = C.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

@Composable
private fun EntryRow(kind: Kind, title: String, detail: String, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).background(kind.tint(), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(kind.icon(), 28) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = LabelStyle, color = C.Ink)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
        action?.invoke()
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp).background(C.SoftLine))
}

@Composable
private fun Empty(text: String) = Text(
    text, style = MaterialTheme.typography.bodyLarge, color = C.Muted,
    modifier = Modifier.fillMaxWidth().background(C.Surface, RoundedCornerShape(14.dp)).border(1.dp, C.SoftLine, RoundedCornerShape(14.dp)).padding(18.dp),
)

// ---------------- Cài đặt ----------------
@Composable
fun ColumnScope.SettingsScreen(vm: HydraViewModel, requestNotify: () -> Unit) {
    val s = vm.settings
    Title("Cài đặt")
    Section("Người nhà")
    MainButton("Chia sẻ với người nhà", { vm.go(Screen.Sharing) }, Modifier.padding(top = 10.dp), icon = R.drawable.ic_family_light)
    SecondButton("Theo dõi người thân", { vm.go(Screen.Following) }, Modifier.padding(top = 10.dp), icon = R.drawable.ic_family)
    Divider()

    Section("Mục tiêu nước mỗi ngày")
    Text("Mục tiêu mẫu 1.500 ml. Nhập theo hướng dẫn của bác sĩ nếu có.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
    GoalEditor(s.goalMl, s.cup, vm::saveGoal)
    Divider()

    Section("Dung tích một ly")
    Text("Dùng chung cho nước và sữa. Áp dụng từ lần ghi tiếp theo.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
    var cup by remember(s.cup) { mutableStateOf(s.cup.toString()) }
    val cupValue = parseIntIn(cup, CUP_MIN..CUP_MAX)
    NumberField("Ml mỗi ly", cup, { cup = it.filter(Char::isDigit).take(4) },
        error = if (cup.isNotEmpty() && cupValue == null) "Từ ${formatInt(CUP_MIN)} đến ${formatInt(CUP_MAX)} ml." else null)
    MainButton("Lưu ly", { cupValue?.let(vm::saveCup) }, Modifier.padding(top = 10.dp), enabled = cupValue != null && cupValue != s.cup)
    Divider()

    Section("Giọng đọc")
    SecondButton(if (s.voice) "Giọng tiếng Việt · Đang bật" else "Giọng tiếng Việt · Đang tắt", vm::toggleVoice,
        Modifier.padding(top = 10.dp).semantics { contentDescription = "Bật giọng tiếng Việt, ${if (s.voice) "đang bật" else "đang tắt"}" },
        icon = R.drawable.ic_sound, fill = if (s.voice) C.Mint else C.Surface)
    Divider()

    Section("Giờ nhắc uống nước")
    Text("Mỗi ngày điện thoại báo một lần vào giờ này. Để trống để tắt.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
    // Only digits are stored; the colon is drawn by TimeColon so the cursor never lands before it.
    var digits by remember(s.reminderTime) { mutableStateOf(s.reminderTime.filter(Char::isDigit)) }
    val time = if (digits.length > 2) digits.take(2) + ":" + digits.drop(2) else digits
    val timeOk = time.isEmpty() || validTime(time)
    NumberField("Giờ (ví dụ 09:30)", digits, { t -> digits = t.filter(Char::isDigit).take(4) },
        error = if (!timeOk && digits.length == 4) "Nhập giờ từ 00:00 đến 23:59." else null, placeholder = "HHMM", visual = TimeColon)
    if (s.reminderTime.isNotEmpty() && !vm.canNotify) {
        Text("Thông báo đang bị tắt. Bạn vẫn ghi và xem lịch sử được; lời nhắc chỉ hiện trong app.", style = MaterialTheme.typography.bodyMedium, color = C.Danger, modifier = Modifier.padding(top = 6.dp))
    }
    MainButton("Lưu giờ", {
        vm.saveReminder(time)
        if (time.isNotEmpty()) requestNotify()
    }, Modifier.padding(top = 10.dp), enabled = timeOk && time != s.reminderTime)
    SecondButton("Thử lời nhắc ngay", vm::showReminderBanner, Modifier.padding(top = 10.dp), icon = R.drawable.ic_bell)
}

internal val TimeColon = androidx.compose.ui.text.input.VisualTransformation { text ->
    val raw = text.text
    val out = if (raw.length > 2) raw.take(2) + ":" + raw.drop(2) else raw
    androidx.compose.ui.text.input.TransformedText(AnnotatedString(out), object : androidx.compose.ui.text.input.OffsetMapping {
        override fun originalToTransformed(offset: Int) = if (raw.length > 2 && offset > 2) offset + 1 else offset
        override fun transformedToOriginal(offset: Int) = if (raw.length > 2 && offset > 2) offset - 1 else offset.coerceAtMost(raw.length)
    })
}

// ---------------- Chia sẻ (máy cha mẹ) ----------------
@Composable
fun ColumnScope.SharingScreen(vm: HydraViewModel, requestNotify: () -> Unit) {
    BackLink("Cài đặt") { vm.back() }
    Title("Chia sẻ lịch sử", "Bạn chọn ai có thể xem những lần ghi nước kể từ khi kết nối.")
    if (!vm.api.configured) { Empty("Bản cài này chưa được nối với máy chủ người nhà."); return }
    val snap = vm.family
    Card(color = C.Surface) {
        Column {
            MainButton(if (snap?.invite != null) "Tạo mã mới" else "Tạo mã ghép nối", vm::createInvite, enabled = !vm.busy)
            val invite = snap?.invite
            if (invite != null) {
                var now by remember { mutableLongStateOf(vm.serverNow()) }
                LaunchedEffect(invite) { while (true) { now = vm.serverNow(); delay(1000) } }
                val seconds = ((invite.expiry - now) / 1000).coerceAtLeast(0)
                if (seconds > 0) {
                    val clipboard = LocalClipboardManager.current
                    Text("Mã ghép nối dùng một lần", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 14.dp))
                    Text(invite.code.chunked(3).joinToString(" "), fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, color = C.Ink, letterSpacing = 4.sp,
                        modifier = Modifier.semantics { contentDescription = "Mã " + invite.code.toList().joinToString(" ") })
                    Text("Còn ${seconds / 60} phút ${"%02d".format(seconds % 60)} giây", style = MaterialTheme.typography.bodyMedium)
                    SecondButton("Sao chép mã", { clipboard.setText(AnnotatedString(invite.code)) }, Modifier.padding(top = 10.dp))
                } else {
                    Text("Mã đã hết hạn. Hãy tạo mã mới.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                }
            }
        }
    }
    Status(vm)
    Section("Người nhà", Modifier.padding(top = 22.dp, bottom = 8.dp))
    val incoming = snap?.incoming.orEmpty()
    if (snap == null) Empty("Đang tải danh sách.")
    else if (incoming.isEmpty()) Empty("Chưa có ai được chia sẻ lịch sử.")
    if (incoming.any { it.state == "active" && it.canSendReminder } && !vm.canNotify) {
        Text("Thông báo đang tắt. Lời nhắc của người nhà chỉ hiện khi bạn mở app.", style = MaterialTheme.typography.bodyMedium,
            color = C.Danger, modifier = Modifier.padding(bottom = 10.dp))
    }
    incoming.forEach { link -> IncomingLink(vm, link, requestNotify) }
}

@Composable
private fun IncomingLink(vm: HydraViewModel, link: Link, requestNotify: () -> Unit) {
    Card(Modifier.padding(bottom = 10.dp), color = C.Surface) {
        Column {
            Text(link.name, style = SectionStyle)
            Text(
                when {
                    link.state == "pending" -> "Muốn xem những lần ghi nước kể từ khi bạn chấp nhận."
                    else -> listOfNotNull(
                        "Được xem lịch sử nước",
                        "chỉnh mục tiêu".takeIf { link.canSetGoal },
                        "gửi lời nhắc".takeIf { link.canSendReminder },
                    ).joinToString(", ") + "."
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp),
            )
            if (link.state == "pending") {
                MainButton("Chấp nhận", { vm.respond(link, "accept"); requestNotify() }, enabled = !vm.busy)
                SecondButton("Từ chối", { vm.respond(link, "decline") }, Modifier.padding(top = 8.dp), enabled = !vm.busy)
            } else {
                SecondButton(if (link.canSetGoal) "Tắt quyền đổi mục tiêu" else "Cho đổi mục tiêu", { vm.toggleGoalAccess(link) }, enabled = !vm.busy)
                SecondButton(if (link.canSendReminder) "Tắt lời nhắc từ ${link.name}" else "Cho gửi lời nhắc", { vm.toggleReminderAccess(link) },
                    Modifier.padding(top = 8.dp), enabled = !vm.busy)
                var confirmStop by remember(link.id) { mutableStateOf(false) }
                if (!confirmStop) {
                    SecondButton("Ngừng chia sẻ", { confirmStop = true }, Modifier.padding(top = 8.dp), danger = true, enabled = !vm.busy)
                } else {
                    Text("Ngừng chia sẻ với ${link.name}? Người này sẽ không xem được lịch sử nước và không gửi được lời nhắc nữa.",
                        style = MaterialTheme.typography.bodyMedium, color = C.Ink, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    SecondButton("Có, ngừng chia sẻ", { confirmStop = false; vm.respond(link, "revoke") }, Modifier.padding(top = 8.dp), danger = true, enabled = !vm.busy)
                    SecondButton("Không, giữ chia sẻ", { confirmStop = false }, Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun Status(vm: HydraViewModel) {
    if (vm.familyStatus.isNotEmpty()) {
        Text(vm.familyStatus, style = LabelStyle, color = C.Action,
            modifier = Modifier.padding(top = 12.dp).fillMaxWidth().background(C.Mint, RoundedCornerShape(12.dp)).padding(12.dp))
    }
}

// ---------------- Theo dõi người thân (máy người nhà) ----------------
private val relationship = mapOf(
    "pending" to "Đang chờ người thân chấp nhận",
    "active" to "Đang theo dõi lịch sử nước",
    "expired" to "Yêu cầu đã hết hạn",
    "revoked" to "Người thân đã ngừng chia sẻ",
    "declined" to "Người thân chưa đồng ý chia sẻ",
)

@Composable
fun ColumnScope.FollowingScreen(vm: HydraViewModel) {
    BackLink("Cài đặt") { vm.back() }
    Title("Theo dõi người thân", "Nhập mã từ máy cha mẹ để gửi yêu cầu xem lịch sử nước.")
    if (!vm.api.configured) { Empty("Bản cài này chưa được nối với máy chủ người nhà."); return }
    Section("Người bạn theo dõi", Modifier.padding(bottom = 8.dp))
    val list = vm.family?.following.orEmpty()
    if (vm.family == null) Empty("Đang tải danh sách.") else if (list.isEmpty()) Empty("Chưa có người thân nào được kết nối.")
    list.forEach { link ->
        Card(Modifier.padding(bottom = 10.dp), color = if (link.state == "active") C.Mint else C.Surface) {
            Column {
                Text(link.name, style = SectionStyle)
                Text(relationship[link.state] ?: link.state, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
                if (link.state == "active") MainButton("Xem lịch sử nước", { vm.go(Screen.Remote(link.id)) },
                    Modifier.semantics { contentDescription = "Xem lịch sử nước của ${link.name}" })
            }
        }
    }
    Status(vm)

    Section("Thêm người thân", Modifier.padding(top = 22.dp, bottom = 8.dp))
    var contact by rememberSaveable { mutableStateOf("") }
    var alias by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    TextInput("Tên của bạn", contact, "Ví dụ Linh") { contact = it.take(40) }
    TextInput("Tên gọi người thân", alias, "Ví dụ Mẹ") { alias = it.take(40) }
    NumberField("Mã 6 chữ số trên máy người thân", code, { code = it.filter(Char::isDigit).take(6) })
    Text("Mã được tạo trong Cài đặt → Chia sẻ với người nhà.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    MainButton("Gửi yêu cầu kết nối", {
        vm.join(code, contact.trim(), alias.trim())
        code = ""
    }, Modifier.padding(top = 12.dp), enabled = !vm.busy && code.length == 6 && contact.isNotBlank() && alias.isNotBlank())
}

@Composable
private fun TextInput(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label, fontSize = 16.sp) }, placeholder = { Text(placeholder) },
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, color = C.Ink),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(unfocusedContainerColor = C.Surface, focusedContainerColor = C.Surface, unfocusedBorderColor = C.Line),
        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
    )
}

@Composable
fun ColumnScope.RemoteScreen(vm: HydraViewModel, s: Screen.Remote) {
    BackLink("Người thân") { vm.back() }
    val h = vm.remote?.takeIf { it.linkId == s.linkId }
    if (h == null) {
        Title("Lịch sử nước", vm.remoteMessage)
        Empty("Hiện chưa có lịch sử nước để xem.")
        Status(vm)
        return
    }
    val sync = h.lastSync?.let { val t = localOf(it); "Đồng bộ lần cuối lúc ${formatTime(t)} ${t.dayOfMonth}/${t.monthValue}." } ?: "Đang chờ máy người thân đồng bộ."
    Title("${h.alias} · Lịch sử nước", "$sync Mục tiêu ${formatInt(h.goalMl)} ml · ${formatCups(h.goalMl, h.cupMl)} ly.")

    val today = dateKey(vm.today)
    val todayMl = h.entries.filter { dateKey(localOf(it.at).toLocalDate()) == today }.sumOf { it.cups * it.cup }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glass(levelFraction(todayMl, h.goalMl), false)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Hôm nay đã ghi", style = LabelStyle.copy(fontSize = 17.sp), color = C.Action)
                Text("${formatCups(todayMl, h.cupMl)} / ${formatCups(h.goalMl, h.cupMl)} ly", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = C.Ink)
                Text("Khoảng ${formatInt(todayMl)} ml", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    Status(vm)
    if (h.canSetGoal) {
        Section("Mục tiêu nước mỗi ngày", Modifier.padding(top = 22.dp, bottom = 10.dp))
        GoalEditor(h.goalMl, h.cupMl, { vm.saveRemoteGoal(h.linkId, it) }, enabled = !vm.busy)
    }
    SendReminder(vm, h)
    Section("Các lần ghi nước", Modifier.padding(top = 22.dp))
    if (h.entries.isEmpty()) { Spacer(Modifier.size(8.dp)); Empty("Chưa có lần ghi nước nào kể từ khi kết nối.") }
    h.entries.groupBy { dateKey(localOf(it.at).toLocalDate()) }.forEach { (day, list) ->
        DayHeading(if (day == today) "Hôm nay" else formatDate(LocalDate.parse(day)))
        list.forEach { e -> EntryRow(Kind.WATER, "Nước · ${e.cups} ly", "${formatTime(localOf(e.at))} · khoảng ${formatInt(e.cups * e.cup)} ml") }
    }
}

// ---------------- Mốc 3 · Lời nhắc từ người nhà ----------------
private val presets = listOf("Uống một ly nước nhé", "Nhớ uống thuốc bổ", "Uống một ly sữa nhé")

/** Next local occurrence of HH:MM (today if still ahead, else tomorrow), as epoch millis. */
private fun nextOccurrence(hhmm: String): Long {
    val t = java.time.LocalTime.parse(hhmm)
    var at = LocalDateTime.now().with(t).withSecond(0).withNano(0)
    if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
    return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

@Composable
private fun SendReminder(vm: HydraViewModel, h: com.anhemmadrid.hydratracker.RemoteHistory) {
    Section("Gửi lời nhắc", Modifier.padding(top = 22.dp, bottom = 8.dp))
    if (!h.canSendReminder) {
        Empty("${h.alias} đã tắt nhận lời nhắc từ bạn.")
    } else {
        var message by rememberSaveable { mutableStateOf("") }
        var digits by rememberSaveable { mutableStateOf("") }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            presets.forEach { p ->
                Text(p, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp), color = C.Ink,
                    modifier = Modifier.background(if (message == p) C.Mint else C.Surface, RoundedCornerShape(20.dp))
                        .border(1.dp, if (message == p) C.Action else C.Line, RoundedCornerShape(20.dp))
                        .clickable(role = Role.Button) { message = p }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 11.dp))
            }
        }
        TextInput("Lời nhắc", message, "Ví dụ: Mẹ nhớ uống nước nhé") { message = it.take(200) }
        val time = if (digits.length > 2) digits.take(2) + ":" + digits.drop(2) else digits
        val timeOk = digits.isEmpty() || validTime(time)
        NumberField("Giờ nhắc (để trống = gửi ngay)", digits, { t -> digits = t.filter(Char::isDigit).take(4) },
            error = if (!timeOk && digits.length == 4) "Nhập giờ từ 00:00 đến 23:59." else null, placeholder = "HHMM", visual = TimeColon)
        val ready = message.isNotBlank() && timeOk && (digits.isEmpty() || digits.length == 4)
        MainButton(if (digits.isEmpty()) "Gửi ngay" else "Hẹn lúc $time", {
            val due = if (digits.isEmpty()) 0L else vm.toServerTime(nextOccurrence(time))
            vm.sendReminder(h.linkId, message.trim(), due)
            message = ""; digits = ""
        }, Modifier.padding(top = 10.dp), enabled = ready && !vm.busy)
    }
    if (h.reminders.isNotEmpty()) {
        Text("Đã gửi", style = LabelStyle.copy(fontSize = 17.sp), color = C.Muted, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
        h.reminders.forEach { r ->
            val due = localOf(vm.toLocalTime(r.due))
            val whenText = "${formatTime(due)} ${due.dayOfMonth}/${due.monthValue}"
            val state = when (r.state) {
                "opened" -> "Đã mở" + (r.opened?.let { " lúc " + formatTime(localOf(vm.toLocalTime(it))) } ?: "")
                "cancelled" -> "Đã hủy"
                else -> if (r.due > vm.serverNow()) "Hẹn lúc $whenText" else "Đã gửi, chưa mở"
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).background(C.Blue, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(R.drawable.ic_bell, 26) }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(r.message, style = LabelStyle, color = C.Ink)
                    Text(state, style = MaterialTheme.typography.bodyMedium, color = if (r.state == "opened") C.Action else C.Muted)
                }
                if (r.state == "scheduled") SecondButton("Hủy", { vm.cancelReminder(r.id) }, Modifier.widthIn(min = 80.dp).width(androidx.compose.foundation.layout.IntrinsicSize.Max), enabled = !vm.busy)
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 1.dp).background(C.SoftLine))
        }
    }
}

@Composable
fun ColumnScope.FamilyNoteScreen(vm: HydraViewModel, s: Screen.FamilyNote) {
    BackLink("Về Hôm nay") { vm.back() }
    FlowIcon(null, R.drawable.ic_family)
    val r = vm.familyReminders.firstOrNull { it.id == s.id }
    if (r == null) {
        Title("Lời nhắc", "Đang tải lời nhắc. Nếu không hiện, lời nhắc có thể đã bị hủy.")
        return
    }
    LaunchedEffect(r.id) { if (r.state == "scheduled") vm.readFamilyReminder(r) } // opened from a cold start
    Title("Lời nhắc từ ${r.sender}", "Lúc ${formatTime(localOf(vm.toLocalTime(r.due)))}")
    Card(color = C.Blue) { Text(r.message, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = C.Ink) }
    SecondButton("Nghe lại", { vm.speak("Lời nhắc từ ${r.sender}. ${r.message}") }, Modifier.padding(top = 14.dp), icon = R.drawable.ic_sound)
    MainButton("Ghi nước đã uống", { vm.chooseKind(Kind.WATER) }, Modifier.padding(top = 10.dp), icon = R.drawable.ic_water)
    SecondButton("Ghi sữa", { vm.chooseKind(Kind.MILK) }, Modifier.padding(top = 10.dp), icon = R.drawable.ic_milk)
    SecondButton("Ghi thuốc bổ", { vm.chooseKind(Kind.SUPPLEMENT) }, Modifier.padding(top = 10.dp), icon = R.drawable.ic_supplement)
}
