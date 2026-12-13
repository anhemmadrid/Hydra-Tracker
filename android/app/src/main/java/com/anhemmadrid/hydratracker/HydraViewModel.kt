package com.anhemmadrid.hydratracker

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anhemmadrid.hydratracker.data.Entry
import com.anhemmadrid.hydratracker.data.HydraDb
import com.anhemmadrid.hydratracker.data.Prefs
import com.anhemmadrid.hydratracker.data.Settings
import com.anhemmadrid.hydratracker.family.FamilyApi
import com.anhemmadrid.hydratracker.family.FamilyError
import com.anhemmadrid.hydratracker.family.FamilyReminder
import com.anhemmadrid.hydratracker.family.FamilyReminders
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID

enum class Tab { TODAY, HISTORY, SETTINGS }

sealed interface Screen {
    val tab: Tab
    data object Today : Screen { override val tab = Tab.TODAY }
    data object History : Screen { override val tab = Tab.HISTORY }
    data object Settings : Screen { override val tab = Tab.SETTINGS }
    /** Pick 1/2/3 cups. `editing` set = change an existing entry from History. */
    data class Quantity(val kind: Kind, val editing: Entry?, val back: Screen, val fromReminder: Boolean = false) : Screen {
        override val tab get() = back.tab
    }
    data object Supplement : Screen { override val tab = Tab.TODAY }
    data object Reminder : Screen { override val tab = Tab.TODAY }
    data object Sharing : Screen { override val tab = Tab.SETTINGS }
    data object Following : Screen { override val tab = Tab.SETTINGS }
    data class Remote(val linkId: String) : Screen { override val tab = Tab.SETTINGS }
    /** Mốc 3: a reminder from a family member, opened from the notification or the Hôm nay banner. */
    data class FamilyNote(val id: String) : Screen { override val tab = Tab.TODAY }
}

data class Feedback(val message: String, val undo: (suspend () -> Unit)? = null)

data class Invite(val code: String, val expiry: Long)
data class Link(
    val id: String, val name: String, val state: String, val accepted: Long?, val canSetGoal: Boolean, val canSendReminder: Boolean = false,
)
data class SentReminder(val id: String, val message: String, val due: Long, val state: String, val opened: Long?)
data class FamilySnapshot(
    val invite: Invite?, val incoming: List<Link>, val following: List<Link>,
    val goalMl: Int, val cupMl: Int, val configured: Boolean, val serverTime: Long,
)
data class RemoteEntry(val id: String, val at: Long, val cups: Int, val cup: Int)
data class RemoteHistory(
    val linkId: String, val alias: String, val canSetGoal: Boolean, val goalMl: Int, val cupMl: Int,
    val lastSync: Long?, val entries: List<RemoteEntry>,
    val canSendReminder: Boolean = false, val reminders: List<SentReminder> = emptyList(),
)

class HydraViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    private val dao = HydraDb.get(app).entries()
    val api = FamilyApi(prefs)

    val entries = dao.observeAll().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var settings by mutableStateOf(prefs.load()); private set
    var screen by mutableStateOf<Screen>(Screen.Today); private set
    var feedback by mutableStateOf<Feedback?>(null); private set
    var reminderActive by mutableStateOf(false); private set
    /** True until the Today glass has played the goal animation once. */
    var celebratePending by mutableStateOf(false); private set
    var audioError by mutableStateOf(false); private set
    var today by mutableStateOf(LocalDate.now()); private set

    var family by mutableStateOf<FamilySnapshot?>(null); private set
    var familyStatus by mutableStateOf(""); private set
    var remote by mutableStateOf<RemoteHistory?>(null); private set
    var remoteMessage by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    var familyReminders by mutableStateOf<List<FamilyReminder>>(emptyList()); private set
    var canNotify by mutableStateOf(Reminders.canNotify(app)); private set

    fun refreshPermission() { canNotify = Reminders.canNotify(getApplication()) }

    /** Clock offset so invite countdown follows the server clock. */
    private var serverSkew = 0L
    private val speech = Speech(app) { audioError = true }
    private var lastReminderKey = ""
    private val refreshLock = Mutex()
    private var lastUpload: String? = null
    private var pollJob: Job? = null

    private fun save(s: Settings) {
        settings = s
        prefs.save(s)
    }

    fun speak(text: String) {
        audioError = false
        if (settings.voice) speech.speak(text) else speech.stop()
    }

    private fun stopSound() {
        audioError = false
        speech.stop()
    }

    // ---------- navigation ----------
    fun go(target: Screen) {
        if (target != screen) familyStatus = ""
        screen = target
        if (target is Screen.Remote) {
            remote = null
            remoteMessage = "Đang tải lịch sử nước."
        }
        if (target is Screen.Sharing || target is Screen.Following || target is Screen.Remote) refreshSoon()
    }

    fun selectTab(tab: Tab) {
        stopSound()
        feedback = null
        familyStatus = ""
        go(when (tab) { Tab.TODAY -> Screen.Today; Tab.HISTORY -> Screen.History; Tab.SETTINGS -> Screen.Settings })
    }

    /** System back. Returns false when Android should close the app. */
    fun back(): Boolean {
        stopSound()
        val s = screen
        go(when (s) {
            is Screen.Quantity -> s.back
            Screen.Supplement, Screen.Reminder, Screen.History, Screen.Settings, is Screen.FamilyNote -> Screen.Today
            Screen.Sharing, Screen.Following -> Screen.Settings
            is Screen.Remote -> Screen.Following
            Screen.Today -> return false
        })
        return true
    }

    // ---------- logging ----------
    fun chooseKind(kind: Kind, editing: Entry? = null, fromReminder: Boolean = false) {
        feedback = null
        if (kind == Kind.SUPPLEMENT && editing == null) {
            go(Screen.Supplement)
            speak("Bạn đã dùng thuốc bổ chưa?")
            return
        }
        val back = if (editing != null) Screen.History else if (fromReminder) Screen.Reminder else Screen.Today
        go(Screen.Quantity(kind, editing, back, fromReminder))
        speak(quantityQuestion(kind, editing))
    }

    fun quantityQuestion(kind: Kind, editing: Entry?) =
        if (editing != null) "Sửa số ly ${kind.lower}" else "Bạn đã uống bao nhiêu ly ${kind.lower}?"

    fun record(count: Int) = viewModelScope.launch {
        val s = screen
        val kind = when (s) { is Screen.Quantity -> s.kind; Screen.Supplement -> Kind.SUPPLEMENT; else -> return@launch }
        val editing = (s as? Screen.Quantity)?.editing
        val fromReminder = (s as? Screen.Quantity)?.fromReminder == true
        val day = dateKey(LocalDate.now())
        val beforeMl = totalsFor(entries.value, day).water.ml
        // Leave the picker first so a double tap cannot log twice.
        screen = if (editing != null) Screen.History else Screen.Today
        val undo: suspend () -> Unit
        if (editing != null) {
            val updated = editing.copy(cups = count)
            dao.update(updated)
            undo = { dao.upsert(editing) }
        } else {
            val now = LocalDateTime.now()
            val entry = Entry(UUID.randomUUID().toString(), kind, count, settings.cup, System.currentTimeMillis(), dateKey(now.toLocalDate()))
            dao.upsert(entry)
            undo = {
                dao.delete(entry)
                if (fromReminder) reminderActive = true
            }
        }
        if (fromReminder) reminderActive = false
        val afterMl = beforeMl + if (editing == null && kind == Kind.WATER) count * settings.cup else 0
        if (editing == null && kind == Kind.WATER && justReachedGoal(beforeMl, afterMl, settings.goalMl, settings.celebratedDay, day)) {
            save(settings.copy(celebratedDay = day))
            celebratePending = true
        }
        val prefix = if (editing != null) "Đã sửa" else "Đã ghi"
        val visual = if (kind == Kind.SUPPLEMENT) "Đã ghi một lần dùng thuốc bổ." else "$prefix $count ly ${kind.lower}."
        feedback = Feedback(visual, undo)
        speak(if (kind == Kind.SUPPLEMENT) visual else "$prefix ${spokenAmount(kind, count)}.")
        afterLocalChange()
    }

    fun deleteEntry(entry: Entry) = viewModelScope.launch {
        go(Screen.History)
        dao.delete(entry)
        feedback = Feedback("Đã xóa lần ghi.") { dao.upsert(entry) }
        speak("Đã xóa lần ghi.")
        afterLocalChange()
    }

    fun undo() = viewModelScope.launch {
        val action = feedback?.undo ?: return@launch
        feedback = Feedback("Đã hoàn tác.")
        action()
        speak("Đã hoàn tác.")
        afterLocalChange()
    }

    fun celebrated() { celebratePending = false }

    fun readToday() = speak(spokenToday(entries.value, dateKey(LocalDate.now())))

    // ---------- settings ----------
    fun saveGoal(ml: Int) {
        save(settings.copy(goalMl = ml, pendingGoalMl = ml))
        feedback = Feedback("Đã lưu mục tiêu ${formatInt(ml)} ml · ${formatCups(ml, settings.cup)} ly.")
        val voiceGoal = spokenGoal(ml.toDouble() / settings.cup)
        speak(if (voiceGoal.isNotEmpty()) "Đã lưu mục tiêu $voiceGoal mỗi ngày." else "Đã lưu mục tiêu nước mỗi ngày.")
        afterLocalChange()
    }

    fun saveCup(ml: Int) {
        save(settings.copy(cup = ml))
        feedback = Feedback("Đã lưu một ly ${formatInt(ml)} ml.")
        speak("Đã lưu dung tích một ly.")
        afterLocalChange()
    }

    fun toggleVoice() {
        save(settings.copy(voice = !settings.voice))
        feedback = Feedback(if (settings.voice) "Đã bật giọng tiếng Việt." else "Đã tắt giọng đọc.")
        if (settings.voice) speak("Đã bật giọng tiếng Việt.") else stopSound()
    }

    fun saveReminder(time: String) {
        save(settings.copy(reminderTime = time))
        Reminders.schedule(getApplication(), time)
        feedback = Feedback(if (time.isEmpty()) "Đã tắt giờ nhắc." else "Đã lưu giờ nhắc $time.")
        speak(if (time.isEmpty()) "Đã tắt giờ nhắc uống nước." else "Đã lưu giờ nhắc uống nước.")
    }

    fun showReminderBanner() {
        reminderActive = true
        feedback = null
        go(Screen.Today)
    }

    fun openReminder() {
        feedback = null
        reminderActive = true
        go(Screen.Reminder)
        speak("Đến giờ uống nước.")
    }

    fun dismissReminder() {
        reminderActive = false
        stopSound()
        go(Screen.Today)
    }

    /** Called every ~15 s while the app is visible: day rollover + in-app reminder banner. */
    fun tick() {
        val now = LocalDateTime.now()
        if (now.toLocalDate() != today) today = now.toLocalDate()
        val key = "${dateKey(now.toLocalDate())} ${formatTime(now)}"
        if (settings.reminderTime == formatTime(now) && lastReminderKey != key) {
            lastReminderKey = key
            reminderActive = true
        }
    }

    // ---------- family (Mốc 2) ----------
    private val hasFamilySession get() = prefs.accessToken != null

    private fun afterLocalChange() {
        if (api.configured && hasFamilySession) refreshSoon()
    }

    fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                if (api.configured && (hasFamilySession || screen is Screen.Sharing || screen is Screen.Following)) refresh()
                delay(if (screen is Screen.Sharing || screen is Screen.Following || screen is Screen.Remote) 2_500 else 10_000)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    fun refreshSoon() {
        if (api.configured) viewModelScope.launch { refresh() }
    }

    fun serverNow() = System.currentTimeMillis() + serverSkew

    private suspend fun refresh() = refreshLock.withLock {
        try {
            refreshOnce()
            if (familyStatus.startsWith("Chưa kết nối")) familyStatus = ""
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            val message = (e as? FamilyError)?.message ?: "Chưa kết nối được máy chủ. Đang chờ kết nối lại."
            if (screen is Screen.Remote && remote == null) remoteMessage = "Chưa kiểm tra được quyền xem. Hãy đợi kết nối lại."
            if (screen is Screen.Sharing || screen is Screen.Following || screen is Screen.Remote) familyStatus = message
        }
    }

    private suspend fun refreshOnce() {
        var snap = parseSnapshot(api.rpc("family_status") as JSONObject)
        serverSkew = snap.serverTime - System.currentTimeMillis()

        if (!snap.configured || snap.cupMl != settings.cup) {
            val g = api.rpc("set_cup", JSONObject().put("ml", settings.cup)) as JSONObject
            snap = snap.copy(cupMl = g.getInt("cupMl"))
        }
        val pending = settings.pendingGoalMl ?: if (!snap.configured) settings.goalMl else null
        if (pending != null) {
            val body = JSONObject().put("ml", pending)
            if (snap.configured) settings.serverGoalMl?.let { body.put("expected", it) }
            val g = api.rpc("set_goal", body) as JSONObject
            val serverGoal = g.getInt("goalMl")
            // Only clear if the user did not save another goal meanwhile.
            if (settings.pendingGoalMl == null || settings.pendingGoalMl == pending) {
                save(settings.copy(goalMl = serverGoal, pendingGoalMl = null, serverGoalMl = serverGoal))
                if (g.optBoolean("conflict")) {
                    feedback = Feedback("Người nhà đã đổi mục tiêu thành ${formatInt(serverGoal)} ml trước khi mục tiêu của bạn được lưu. Lưu lại nếu bạn vẫn muốn đổi.")
                }
            }
        } else if (snap.goalMl != settings.goalMl || settings.serverGoalMl != snap.goalMl) {
            save(settings.copy(goalMl = snap.goalMl, serverGoalMl = snap.goalMl)) // changed by a family member with permission
        }
        family = snap
        familyReminders = FamilyReminders.pull(getApplication(), api)
        if (snap.incoming.any { it.state == "active" }) FamilyReminders.startBackground(getApplication())
        else FamilyReminders.stopBackground(getApplication())
        if (snap.invite == null && familyStatus == "Đã tạo mã ghép nối.") familyStatus = ""
        if (familyStatus.startsWith("Đã gửi yêu cầu") && snap.following.none { it.state == "pending" }) familyStatus = ""

        val active = snap.incoming.filter { it.state == "active" }
        if (active.isNotEmpty()) {
            val firstShare = active.mapNotNull { it.accepted }.min()
            val rows = entries.value.filter { it.kind == Kind.WATER && it.atMillis >= firstShare }
            val payload = JSONArray(rows.map {
                JSONObject().put("kind", "water").put("id", it.id).put("at", it.atMillis).put("cups", it.cups).put("cup", it.cup)
            })
            val signature = active.map { it.id }.sorted().toString() + payload
            if (signature != lastUpload) {
                api.rpc("sync_water", JSONObject().put("entries", payload))
                lastUpload = signature
            }
        } else {
            lastUpload = null
        }

        val s = screen
        if (s is Screen.Remote) {
            val link = snap.following.firstOrNull { it.id == s.linkId }
            if (link == null || link.state != "active") {
                remote = null
                remoteMessage = "Quyền xem đã kết thúc."
                return
            }
            try {
                val h = parseRemote(s.linkId, api.rpc("read_history", JSONObject().put("link_id", s.linkId)) as JSONObject)
                if (screen == s) { remote = h; remoteMessage = null }
            } catch (e: FamilyError) {
                if (e.status != 403 && e.status != 400) throw e
                if (screen == s) { remote = null; remoteMessage = "Quyền xem đã kết thúc." }
            }
        }
    }

    private fun familyAction(success: String? = null, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        familyStatus = ""
        viewModelScope.launch {
            try {
                block()
                if (success != null) familyStatus = success
                refreshLock.withLock { runCatching { refreshOnce() } }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                familyStatus = (e as? FamilyError)?.message ?: "Thao tác chưa thực hiện được."
            } finally {
                busy = false
            }
        }
    }

    // ---------- family reminders (Mốc 3) ----------
    /** Reminders that are due and not opened yet: shown as banners on Hôm nay. */
    val dueFamilyReminders get() = familyReminders.filter { it.state == "scheduled" && it.due <= serverNow() }

    fun openFamilyReminder(id: String) {
        feedback = null
        go(Screen.FamilyNote(id))
        val r = familyReminders.firstOrNull { it.id == id }
        if (r == null) { refreshSoon(); return } // cold start from the notification: show once loaded
        readFamilyReminder(r)
    }

    fun readFamilyReminder(r: FamilyReminder) {
        FamilyReminders.dismiss(getApplication(), r.id)
        speak("Lời nhắc từ ${r.sender}. ${r.message}")
        if (r.state != "scheduled") return
        familyReminders = familyReminders.map { if (it.id == r.id) it.copy(state = "opened") else it }
        FamilyReminders.markOpened(getApplication(), r.id)
        refreshSoon() // sends it now; if offline, the next refresh retries
    }

    fun toggleReminderAccess(link: Link) = familyAction(
        if (link.canSendReminder) "Đã tắt lời nhắc từ ${link.name}. Các lời nhắc đang chờ đã được hủy." else "Đã cho ${link.name} gửi lời nhắc.",
    ) { api.rpc("set_reminder_access", JSONObject().put("link_id", link.id).put("enabled", !link.canSendReminder)) }

    /** due = 0 sends now. */
    fun sendReminder(linkId: String, message: String, due: Long) = familyAction(
        if (due == 0L) "Đã gửi lời nhắc." else "Đã hẹn lời nhắc lúc ${formatTime(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(due - serverSkew), java.time.ZoneId.systemDefault()))}.",
    ) { api.rpc("send_reminder", JSONObject().put("link_id", linkId).put("message", message).put("due", due)) }

    fun cancelReminder(id: String) = familyAction("Đã hủy lời nhắc.") {
        api.rpc("cancel_reminder", JSONObject().put("reminder_id", id))
    }

    /** Converts a local wall-clock time to the server clock used for `due`. */
    fun toServerTime(localMillis: Long) = localMillis + serverSkew

    /**
     * Server-clock timestamps (due, opened) back to this phone's clock, rounded to the nearest minute for display:
     * the skew is re-measured on every refresh, so a 22:45:00 due could otherwise come back as 22:44:59.9 and show "22:44".
     */
    fun toLocalTime(serverMillis: Long) = (serverMillis - serverSkew + 30_000) / 60_000 * 60_000

    fun createInvite() = familyAction("Đã tạo mã ghép nối.") { api.rpc("create_invite") }

    fun respond(link: Link, action: String) = familyAction(
        when (action) { "accept" -> "Đã chấp nhận ${link.name}."; "decline" -> "Đã từ chối yêu cầu."; else -> "Đã ngừng chia sẻ với ${link.name}." },
    ) { api.rpc("respond_link", JSONObject().put("link_id", link.id).put("action", action)) }

    fun toggleGoalAccess(link: Link) = familyAction(
        if (link.canSetGoal) "Đã tắt quyền đổi mục tiêu." else "Đã cho ${link.name} đổi mục tiêu.",
    ) { api.rpc("set_goal_access", JSONObject().put("link_id", link.id).put("enabled", !link.canSetGoal)) }

    fun join(code: String, contact: String, alias: String) = familyAction("Đã gửi yêu cầu. Hãy chờ người thân chấp nhận.") {
        api.rpc("redeem_invite", JSONObject().put("code", code).put("contact", contact).put("alias", alias))
    }

    fun saveRemoteGoal(linkId: String, ml: Int) = familyAction {
        val g = api.rpc("set_goal", JSONObject().put("ml", ml).put("link_id", linkId)) as JSONObject
        familyStatus = "Đã lưu mục tiêu ${formatInt(g.getInt("goalMl"))} ml · ${formatCups(g.getInt("goalMl"), g.getInt("cupMl"))} ly."
    }

    private fun JSONObject.optLongOrNull(name: String) = if (isNull(name) || !has(name)) null else getLong(name)

    private fun parseSnapshot(o: JSONObject): FamilySnapshot {
        fun links(arr: JSONArray, nameKey: String) = (0 until arr.length()).map {
            val l = arr.getJSONObject(it)
            Link(
                l.getString("id"), l.getString(nameKey), l.getString("state"), l.optLongOrNull("accepted"),
                l.optBoolean("can_set_goal"), l.optBoolean("can_send_reminder"),
            )
        }
        val inv = o.optJSONObject("invite")
        return FamilySnapshot(
            invite = inv?.let { Invite(it.getString("code"), it.getLong("expiry")) },
            incoming = links(o.getJSONArray("incoming"), "contact"),
            following = links(o.getJSONArray("following"), "alias"),
            goalMl = o.getInt("goalMl"), cupMl = o.getInt("cupMl"), configured = o.getBoolean("configured"),
            serverTime = o.getLong("serverTime"),
        )
    }

    private fun parseRemote(linkId: String, o: JSONObject): RemoteHistory {
        val arr = o.getJSONArray("entries")
        val sent = o.optJSONArray("reminders") ?: JSONArray()
        return RemoteHistory(
            linkId, o.getString("alias"), o.getBoolean("canSetGoal"), o.getInt("goalMl"), o.getInt("cupMl"), o.optLongOrNull("lastSync"),
            (0 until arr.length()).map {
                val e = arr.getJSONObject(it)
                RemoteEntry(e.getString("id"), e.getLong("at"), e.getInt("cups"), e.getInt("cup"))
            },
            o.optBoolean("canSendReminder"),
            (0 until sent.length()).map {
                val r = sent.getJSONObject(it)
                SentReminder(r.getString("id"), r.getString("message"), r.getLong("due"), r.getString("state"), r.optLongOrNull("opened"))
            },
        )
    }

    override fun onCleared() {
        speech.shutdown()
    }
}
