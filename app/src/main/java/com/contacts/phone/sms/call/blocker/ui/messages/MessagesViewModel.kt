package com.contacts.phone.sms.call.blocker.ui.messages

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.data.source.SmsCat
import com.contacts.phone.sms.call.blocker.data.source.SmsSource
import com.contacts.phone.sms.call.blocker.data.source.SmsThread
import com.contacts.phone.sms.call.blocker.data.source.classify
import com.contacts.phone.sms.call.blocker.data.source.otpIn
import com.contacts.phone.sms.call.blocker.sms.SmsNotSpam
import com.contacts.phone.sms.call.blocker.domain.repository.BlockListRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import com.contacts.phone.sms.call.blocker.domain.usecase.nameRank
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The inbox as the tab draws it. [all] is null while the first read is running. */
data class MessagesUi(
    val granted: Boolean = false,
    val all: List<SmsThread>? = null,
    val shown: List<SmsThread> = emptyList(),
    val cat: SmsCat? = null,
    val query: String = "",
    val counts: Map<SmsCat, Int> = emptyMap(),
    val unread: Int = 0,
)

/** Messages tab: reads SMS threads off the main thread, filters by chip ([cat], null = All) and search text. */
class MessagesViewModel(private val app: Context, private val blocks: BlockListRepository) : ViewModel() {
    private val threads = MutableStateFlow<List<SmsThread>?>(null)
    private val granted = MutableStateFlow(SmsSource.granted(app))
    private val cat = MutableStateFlow<SmsCat?>(null)
    private val query = MutableStateFlow("")
    private var job: Job? = null

    val state: StateFlow<MessagesUi> = combine(granted, threads, cat, query) { g, all, c, q -> build(g, all, c, q.trim()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, MessagesUi(granted = granted.value))

    init {
        // Blocking or unblocking moves a sender in or out of Spam.
        blocks.blocked.drop(1).onEach { refresh(force = true) }.launchIn(viewModelScope)
    }

    /**
     * Re-reads permission and the SMS store (on resume, tab shown, permission answered). The store itself is read at most
     * once per RC `sms_refresh_min` minutes (default 30; 0 = once per launch) unless [force]d.
     */
    fun refresh(force: Boolean = false) {
        val ok = SmsSource.granted(app)
        granted.value = ok
        job?.cancel()
        if (!ok) { threads.value = null; cache = null; return }
        val min = com.contacts.phone.sms.call.blocker.ads.AdConfig.int(app, "sms_refresh_min", 30)
        val stale = min > 0 && android.os.SystemClock.elapsedRealtime() - readAt > min * 60_000L
        cache?.takeIf { !force && !stale }?.let { threads.value = it; return }
        job = viewModelScope.launch {
            threads.value = withContext(Dispatchers.IO) {
                runCatching { SmsSource.threads(app, blocked = { blocks.isBlocked(it) && !SmsNotSpam.has(app, it) }).map(::notSpam) }.getOrDefault(emptyList())
            }.also { cache = it; readAt = android.os.SystemClock.elapsedRealtime() }
        }
    }

    companion object {
        private var cache: List<SmsThread>? = null
        private var readAt = 0L
        /** A contact's picture changed: the next refresh reads the store. A new SMS does not do this, it waits for `sms_refresh_min`. */
        fun invalidate() { cache = null }
    }

    /** A sender marked "Not spam" is re-sorted as if saved (so the scam-link rule can't flag it). */
    private fun notSpam(t: SmsThread): SmsThread {
        if (t.cat != SmsCat.Spam || !SmsNotSpam.has(app, t.address)) return t
        val cat = classify(t.address, t.body, blocked = false, saved = true)
        return t.copy(cat = cat, otp = if (cat == SmsCat.Otp) otpIn(t.body) else null)
    }

    fun setCat(c: SmsCat?) { cat.value = c }
    fun setQuery(q: String) { query.value = q }

    private fun build(g: Boolean, all: List<SmsThread>?, c: SmsCat?, q: String): MessagesUi {
        if (!g || all == null) return MessagesUi(granted = g, cat = c, query = q)
        return MessagesUi(
            granted = true,
            all = all,
            // Best sender match first, then texts that only mention it; newest first within each.
            shown = all.filter { c == null || it.cat == c }.let { list ->
                if (q.isEmpty()) list else list.mapNotNull { t ->
                    val rank = t.name?.let { nameRank(it, q) } ?: nameRank(t.address, q) ?: if (t.body.contains(q, ignoreCase = true)) 4 else null
                    rank?.let { t to it }
                }.sortedBy { it.second }.map { it.first }
            },
            cat = c,
            query = q,
            counts = all.groupingBy { it.cat }.eachCount(),
            unread = all.sumOf { it.unread },
        )
    }
}
