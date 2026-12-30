package com.contacts.phone.sms.call.blocker.ui.block

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.BlkDialogBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkSheetBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkSheetOptionBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.repository.NumberProblem
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared block surfaces from the design's Overlays board (owned by the Blocked group). */
object BlockUi {
    /**
     * "Dialog · confirm block": "Block <name or number>?", Cancel / Block.
     * Block closes the dialog, runs [onConfirm], then adds [number] to the block list itself unless [onConfirm] already did
     * (so callers may pass `{}`; `BlockListRepository.block` is idempotent either way) and toasts "<who> blocked".
     * A number that can't be blocked (empty, invalid, emergency) gets a toast instead of the dialog, and [onConfirm] never runs.
     * Blocking is not gated on the call-screening role: the Blocked tab shows the list as paused until the role is granted.
     */
    fun confirmBlock(f: Fragment, name: String?, number: String, onConfirm: () -> Unit) {
        val ctx = f.requireContext()
        val blocks = ctx.container.blocks
        blocks.problem(number)?.let { toast(f, problemText(ctx, it)); return }
        val who = name?.takeIf { it.isNotBlank() } ?: number
        val b = BlkDialogBinding.inflate(LayoutInflater.from(ctx))
        b.title.text = ctx.getString(R.string.blk_confirm_title, bidi(who))
        val o = Overlay(f, b.root, b.scrim, b.card, sheet = false)
        b.cancel.setOnClickListener { o.close() }
        b.ok.setOnClickListener {
            o.close()
            onConfirm()
            if (blocks.isBlocked(number) || blocks.block(number)) toast(f, ctx.getString(R.string.blk_toast_blocked, bidi(who)))
        }
    }

    /** "Bottom sheet · add to blocked": From contacts, From recents, Enter a number, Block a series, Cancel. */
    fun addToBlocked(f: Fragment) {
        val ctx = f.requireContext()
        val b = BlkSheetBinding.inflate(LayoutInflater.from(ctx))
        val o = Overlay(f, b.root, b.scrim, b.sheet, sheet = true)
        fun opt(row: BlkSheetOptionBinding, icon: Int, title: Int, sub: Int, go: () -> Unit) {
            row.icon.setImageResource(icon)
            row.title.setText(title)
            row.sub.setText(sub)
            row.root.setOnClickListener { o.close { if (f.isAdded) go() } }
        }
        opt(b.optContacts, R.drawable.ic_users, R.string.blk_opt_contacts, R.string.blk_opt_contacts_sub) { pickContact(f) }
        opt(b.optRecents, R.drawable.ic_clock, R.string.blk_opt_recents, R.string.blk_opt_recents_sub) { pickRecent(f) }
        opt(b.optNumber, R.drawable.ic_keypad_w3, R.string.blk_opt_number, R.string.blk_opt_number_sub) { enterNumber(f, series = false) }
        opt(b.optSeries, R.drawable.ic_alert, R.string.blk_opt_series, R.string.blk_opt_series_sub) { enterNumber(f, series = true) }
        b.cancel.setOnClickListener { o.close() }
    }

    /** Contacts in a searchable sheet (asks for contacts first); refused → the system picker, which needs no permission. */
    internal fun pickContact(f: Fragment) {
        val ctx = f.requireContext()
        if (Perms.granted(ctx, arrayOf(Manifest.permission.READ_CONTACTS))) return contactsSheet(f)
        if (Perms.deniedTwice(ctx, Perms.P.CONTACTS)) return systemPicker(f)
        launch(f, ActivityResultContracts.RequestPermission(), Manifest.permission.READ_CONTACTS) { ok ->
            if (!f.isAdded) return@launch
            Perms.answered(ctx, "block", Perms.P.CONTACTS)
            if (ok) contactsSheet(f) else systemPicker(f)
        }
    }

    private fun contactsSheet(f: Fragment) = com.contacts.phone.sms.call.blocker.ui.navigation.Nav.open(f, R.id.blockPick, BlockPickFragment.args(recents = false))

    private fun systemPicker(f: Fragment) {
        launch(f, ActivityResultContracts.StartActivityForResult(), Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) { r ->
            val uri = r.data?.data ?: return@launch
            val ctx = f.context ?: return@launch
            val picked = runCatching {
                ctx.contentResolver.query(uri, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) to c.getString(1) else null
                }
            }.getOrNull() ?: return@launch
            if (f.isAdded && !picked.first.isNullOrBlank()) confirmBlock(f, picked.second, picked.first) {}
        }
    }

    /** Recent callers in a sheet (asks for the call log first), then the confirm dialog. */
    internal fun pickRecent(f: Fragment) {
        val ctx = f.requireContext()
        if (Perms.granted(ctx, Perms.CALL_LOG)) return recentsSheet(f)
        if (Perms.blocked(ctx, "block", Perms.P.CALL_LOG)) return
        launch(f, ActivityResultContracts.RequestPermission(), Manifest.permission.READ_CALL_LOG) { ok ->
            if (!f.isAdded) return@launch
            Perms.answered(ctx, "block", Perms.P.CALL_LOG)
            if (ok) recentsSheet(f) else toast(f, f.getString(R.string.blk_need_call_log))
        }
    }

    private fun recentsSheet(f: Fragment) = com.contacts.phone.sms.call.blocker.ui.navigation.Nav.open(f, R.id.blockPick, BlockPickFragment.args(recents = true))

    /** Enter a number / Block a series: the confirm card with a field; Block validates, then blocks and closes. */
    internal fun enterNumber(f: Fragment, series: Boolean) {
        val ctx = f.requireContext()
        val b = BlkDialogBinding.inflate(LayoutInflater.from(ctx))
        b.disc.painter()?.fill = ContextCompat.getColor(ctx, R.color.soft)
        b.icon.setImageResource(if (series) R.drawable.ic_alert else R.drawable.ic_keypad_w3)
        b.icon.imageTintList = ContextCompat.getColorStateList(ctx, R.color.on_soft)
        b.title.setText(if (series) R.string.blk_opt_series else R.string.blk_opt_number)
        b.body.setText(if (series) R.string.blk_series_body else R.string.blk_number_body)
        b.field.isVisible = true
        b.input.setHint(if (series) R.string.blk_series_hint else R.string.blk_number_hint)
        val o = Overlay(f, b.root, b.scrim, b.card, sheet = false)
        b.cancel.setOnClickListener { o.close() }
        b.input.doAfterTextChanged { b.error.isVisible = false }
        val submit = submit@{
            val text = b.input.text.toString().trim()
            val err: String? = if (series) {
                val prefix = BlockSeries.normalize(text)
                if (prefix != null) BlockSeries.add(ctx, prefix)
                if (prefix == null) ctx.getString(if (text.isEmpty()) R.string.blk_err_empty else R.string.blk_err_series) else null
            } else {
                val blocks = ctx.container.blocks
                blocks.problem(text)?.let { problemText(ctx, it) } ?: run { blocks.block(text); null }
            }
            if (err != null) { b.error.text = err; b.error.isVisible = true; return@submit }
            o.close()
            toast(f, ctx.getString(R.string.blk_toast_blocked, bidi(if (series) ctx.getString(R.string.blk_series_title, text) else text)))
        }
        b.ok.setOnClickListener { submit() }
        b.input.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { submit(); true } else false }
        b.input.requestFocus()
        b.input.post { ViewCompat.getWindowInsetsController(b.input)?.show(WindowInsetsCompat.Type.ime()) }
    }

    private fun problemText(ctx: Context, p: NumberProblem) = ctx.getString(when (p) {
        NumberProblem.EMPTY -> R.string.blk_err_empty
        NumberProblem.EMERGENCY -> R.string.blk_err_emergency
        NumberProblem.INVALID -> R.string.blk_err_invalid
    })

    internal fun toast(f: Fragment, text: String) { f.context?.let { Toast.makeText(it, text, Toast.LENGTH_SHORT).show() } }

    private var seq = 0

    /**
     * One-off activity result from a plain function (no registration before STARTED needed).
     * shortcut: a result that arrives after the activity was recreated is dropped; fine for pickers, revisit if that matters.
     */
    private fun <I, O> launch(f: Fragment, contract: ActivityResultContract<I, O>, input: I, onResult: (O) -> Unit) {
        lateinit var l: ActivityResultLauncher<I>
        l = f.requireActivity().activityResultRegistry.register("blk_result_${seq++}", contract) { l.unregister(); onResult(it) }
        try { l.launch(input) } catch (_: android.content.ActivityNotFoundException) { l.unregister(); toast(f, f.getString(R.string.common_no_app)) }
    }
}
