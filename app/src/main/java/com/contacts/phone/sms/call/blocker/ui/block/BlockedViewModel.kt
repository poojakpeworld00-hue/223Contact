package com.contacts.phone.sms.call.blocker.ui.block

import android.content.Context
import android.provider.CallLog
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.contacts.phone.sms.call.blocker.di.AppContainer
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

/** One entry of the blocked list: a whole number (with its contact name, if saved) or a series prefix. */
data class BlockedRow(val key: String, val name: String?, val at: Long, val stopped: Int, val series: Boolean)

/**
 * [week]: calls turned away on each of the last 7 days, oldest first (today last), from the call log's "blocked" entries;
 * null without call-log access (the hero then shows the all-time count from the block list and flat bars).
 */
data class BlockedState(val rows: List<BlockedRow> = emptyList(), val week: List<Int>? = null, val autoSpam: Boolean = false) {
    val weekTotal get() = week?.sum() ?: rows.sumOf { it.stopped }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BlockedViewModel(private val c: AppContainer, private val app: Context) : ViewModel() {
    private val auto = MutableStateFlow(c.settings.callerId.blockSpam)
    private val week = MutableStateFlow<List<Int>?>(null)

    private val rows = combine(c.blocks.blocked, BlockSeries.all(app)) { list, series -> list to series }.mapLatest { (list, series) ->
        val named = list.map { b ->
            val name = if (c.contactsRepo.hasAccess) runCatching { c.contactsRepo.findByNumber(b.number)?.name }.getOrNull() else null
            BlockedRow(b.number, name?.takeIf { it != b.number }, b.at, b.stopped, series = false)
        }
        (named + series.map { BlockedRow(it.prefix, null, it.at, 0, series = true) }).sortedByDescending { it.at }
    }.flowOn(Dispatchers.IO)

    val state: StateFlow<BlockedState> = combine(rows, week, auto) { r, w, a -> BlockedState(r, w, a) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BlockedState(autoSpam = auto.value))

    /** Re-reads the week (call log) and the auto-block setting; the tab calls it on every resume. */
    fun refresh() {
        auto.value = c.settings.callerId.blockSpam
        viewModelScope.launch(Dispatchers.IO) { week.value = readWeek() }
    }

    fun setAutoSpam(on: Boolean) {
        c.settings.callerId = c.settings.callerId.copy(blockSpam = on)
        auto.value = on
    }

    fun unblock(row: BlockedRow) = if (row.series) BlockSeries.remove(app, row.key) else c.blocks.unblock(row.key)

    private fun readWeek(): List<Int>? {
        if (!Perms.granted(app, Perms.CALL_LOG)) return null
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -6)
        }
        val counts = IntArray(7)
        return runCatching {
            app.contentResolver.query(
                CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.DATE),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} >= ?",
                arrayOf(CallLog.Calls.BLOCKED_TYPE.toString(), start.timeInMillis.toString()), null,
            )?.use { cur ->
                val day = Calendar.getInstance()
                while (cur.moveToNext()) {
                    day.timeInMillis = cur.getLong(0)
                    val i = daysBetween(start, day)
                    if (i in 0..6) counts[i]++
                }
            }
            counts.toList()
        }.getOrNull()
    }

    private fun daysBetween(start: Calendar, t: Calendar): Int {
        val d = start.clone() as Calendar
        var i = 0
        while (i < 7) { d.add(Calendar.DAY_OF_YEAR, 1); if (t.before(d)) return i; i++ }
        return 7
    }
}
