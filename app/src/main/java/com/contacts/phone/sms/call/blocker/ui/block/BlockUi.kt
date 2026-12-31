package com.contacts.phone.sms.call.blocker.ui.block

import android.Manifest
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.BlkDialogBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkGateSheetBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkGateStepBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkSheetBinding
import com.contacts.phone.sms.call.blocker.databinding.BlkSheetOptionBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.repository.NumberProblem
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.onboarding.OnbAnim
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shared block surfaces from the design's Overlays board (owned by the Blocked group). */
object BlockUi {
    /**
     * "Dialog · confirm block": "Block <name or number>?", Cancel / Block.
     * Block closes the dialog, passes [gate], runs [onConfirm], then adds [number] to the block list itself unless [onConfirm] already did
     * (so callers may pass `{}`; `BlockListRepository.block` is idempotent either way) and toasts "<who> blocked".
     * A number that can't be blocked (already blocked, empty, invalid, emergency) gets a toast instead of the dialog, and [onConfirm] never runs.
     */
    fun confirmBlock(f: Fragment, name: String?, number: String, onConfirm: () -> Unit) {
        val ctx = f.requireContext()
        val blocks = ctx.container.blocks
        if (blocks.isBlocked(number)) { toast(f, ctx.getString(R.string.blk_already)); return }
        blocks.problem(number)?.let { toast(f, problemText(ctx, it)); return }
        val who = name?.takeIf { it.isNotBlank() } ?: number
        val b = BlkDialogBinding.inflate(LayoutInflater.from(ctx))
        b.title.text = ctx.getString(R.string.blk_confirm_title, bidi(who))
        val o = Overlay(f, b.root, b.scrim, b.card, sheet = false)
        b.cancel.setOnClickListener { o.close() }
        b.ok.setOnClickListener {
            o.close()
            gate(f) {
                onConfirm()
                if (blocks.isBlocked(number) || blocks.block(number)) toast(f, ctx.getString(R.string.blk_toast_blocked, bidi(who)))
            }
        }
    }

    /** The same block sign on every screen: red for Block, green for Unblock. [red]: the shade that screen's Block uses. */
    internal fun paint(blocked: Boolean, icon: ImageView, label: TextView?, box: View?, red: Int = R.color.on_danger_soft) {
        val fg = ContextCompat.getColorStateList(icon.context, if (blocked) R.color.av_green_fg else red)
        icon.setImageResource(R.drawable.ic_block)
        icon.imageTintList = fg
        label?.setTextColor(fg)
        box?.painter()?.fill = ContextCompat.getColor(icon.context, if (blocked) R.color.av_green_bg else R.color.danger_soft)
    }

    /** Unblocks at once, with a toast: undoing a block needs no question. */
    internal fun unblock(f: Fragment, name: String?, number: String) {
        val ctx = f.requireContext()
        ctx.container.blocks.unblock(number)
        toast(f, ctx.getString(R.string.blk_toast_unblocked, bidi(name?.takeIf { it.isNotBlank() } ?: number)))
    }

    /** The confirm dialog the other way round, for a long press, which is easy to do by accident. */
    internal fun confirmUnblock(f: Fragment, name: String?, number: String) {
        val ctx = f.requireContext()
        val b = BlkDialogBinding.inflate(LayoutInflater.from(ctx))
        paint(blocked = true, b.icon, null, b.disc)
        b.title.setText(R.string.det_menu_unblock)
        b.body.text = bidi(name?.takeIf { it.isNotBlank() } ?: number)
        b.ok.setText(R.string.blk_unblock)
        b.ok.painter()?.fill = ContextCompat.getColor(ctx, R.color.call_green)
        val o = Overlay(f, b.root, b.scrim, b.card, sheet = false)
        b.cancel.setOnClickListener { o.close() }
        b.ok.setOnClickListener { o.close(); unblock(f, name, number) }
    }

    internal fun gate(f: Fragment, action: () -> Unit) = gate(f.requireActivity(), f.viewLifecycleOwnerLiveData.value ?: f, action = action)

    /** The same sheet worded for Caller ID. [onCancel] gets why [action] did not run: `sheet_closed` or `role_denied`. */
    internal fun callerIdGate(f: Fragment, onCancel: (String) -> Unit, action: () -> Unit) = gate(f.requireActivity(), f.viewLifecycleOwnerLiveData.value ?: f, true, onCancel, action)

    /**
     * Everything that blocks goes through here. While Contacts is not the "Caller ID & spam app", a sheet explains the system popup first;
     * [action] runs once the role is held. "Not now" or a refused popup drops it, so nothing looks blocked that would still ring.
     * Phones without the role (Android 8 and 9) run it at once.
     */
    internal fun gate(a: ComponentActivity, owner: LifecycleOwner, callerId: Boolean = false, onCancel: (String) -> Unit = {}, action: () -> Unit) {
        if (!CallBlocking.supported(a) || CallBlocking.active(a)) return action()
        val b = BlkGateSheetBinding.inflate(LayoutInflater.from(a))
        fun row(s: BlkGateStepBinding, icon: Int, title: String, sub: String) {
            s.icon.setImageResource(icon)
            s.title.text = title
            s.sub.text = sub
        }
        if (callerId) {
            b.title.setText(R.string.blk_off_cta)
            row(b.why, R.drawable.ic_id_card, a.getString(R.string.set_caller_id), a.getString(R.string.set_caller_id_sub))
        } else row(b.why, R.drawable.ic_bell_off, a.getString(R.string.blk_gate_silent), a.getString(R.string.blk_gate_silent_sub))
        // The name as the popup lists it, which often has the phone's own "Contacts" too.
        row(b.how, R.drawable.ic_radio_on, a.getString(R.string.blk_gate_next, bidi(a.getString(R.string.system_label))), a.getString(R.string.blk_gate_then, a.getString(R.string.onb_m_set_default)))
        b.why.root.tag = "rise d3"
        b.how.root.tag = "rise d5"
        val o = Overlay(a, owner, b.root, b.scrim, b.sheet, sheet = true)
        o.onCancel = { onCancel("sheet_closed") }
        OnbAnim.hide(b.root)
        OnbAnim.entrances(b.root)
        OnbAnim.loops(b.root)
        pickLoop(b)
        val go = View.OnClickListener {
            o.close {
                unlocked(a) { askForRole(a, { onCancel("role_denied") }) { if (owner.lifecycle.currentState != Lifecycle.State.DESTROYED) action() } }
            }
        }
        b.notNow.setOnClickListener { o.close(); onCancel("sheet_closed") }
        b.cta.setOnClickListener(go)
        b.pick.setOnClickListener(go)
    }

    /** A finger comes in, presses the app's row, and the row is picked. One loop for all parts keeps them in step; its first track sets the state shown with animations off. */
    private fun pickLoop(b: BlkGateSheetBinding) {
        val dir = if (b.root.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
        val d = b.root.resources.displayMetrics.density
        fun scale(v: View) = { s: Float -> v.scaleX = s; v.scaleY = s }
        b.pick.kf(5000) {
            ease = Ease.easeInOut
            custom(0f to 0f, .42f to 0f, .47f to 1f, 1f to 1f) { b.picked.alpha = it }
            custom(0f to 1f, .40f to 1f, .44f to 0f, 1f to 0f) { b.tapHint.alpha = it }
            custom(0f to 0f, .40f to 0f, .48f to 1.25f, .54f to 1f, 1f to 1f, apply = scale(b.dot))
            custom(0f to 1f, .38f to 1f, .45f to 1.14f, .54f to 1f, 1f to 1f, apply = scale(b.shield))
            scale(0f to 1f, .36f to 1f, .41f to .96f, .47f to 1f, 1f to 1f)
            custom(0f to 0f, .10f to 0f, .18f to 1f, .56f to 1f, .68f to 0f, 1f to 0f) { b.hand.alpha = it }
            custom(0f to -50f, .10f to -50f, .32f to 0f, .56f to 0f, .68f to 16f, 1f to 16f) { b.hand.translationX = it * d * dir }
            custom(0f to 60f, .10f to 60f, .32f to 0f, .56f to 0f, .68f to 50f, 1f to 50f) { b.hand.translationY = it * d }
            custom(0f to 1f, .32f to 1f, .40f to .82f, .47f to 1f, 1f to 1f, apply = scale(b.hand))
        }
    }

    /** The call-back screen shows over the lock screen; the system popup does not. */
    private fun unlocked(a: ComponentActivity, then: () -> Unit) {
        val km = a.getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) return then()
        km.requestDismissKeyguard(a, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() = then() })
    }

    private fun askForRole(a: ComponentActivity, denied: () -> Unit, granted: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29) return
        val start = SystemClock.elapsedRealtime()
        launch(a, ActivityResultContracts.StartActivityForResult(), a.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)) {
            when {
                CallBlocking.active(a) -> granted()
                // After "Don't ask again" Android answers at once without its popup: the Default apps page is the only way left.
                SystemClock.elapsedRealtime() - start < 500 -> {
                    com.contacts.phone.sms.call.blocker.notify.OwnTrip.mark()
                    launch(a, ActivityResultContracts.StartActivityForResult(), Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) { if (CallBlocking.active(a)) granted() else denied() }
                }
                else -> denied()
            }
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
        launch(f.requireActivity(), ActivityResultContracts.RequestPermission(), Manifest.permission.READ_CONTACTS) { ok ->
            if (!f.isAdded) return@launch
            Perms.answered(ctx, "block", Perms.P.CONTACTS)
            if (ok) contactsSheet(f) else systemPicker(f)
        }
    }

    private fun contactsSheet(f: Fragment) = com.contacts.phone.sms.call.blocker.ui.navigation.Nav.open(f, R.id.blockPick, BlockPickFragment.args(recents = false))

    private fun systemPicker(f: Fragment) {
        launch(f.requireActivity(), ActivityResultContracts.StartActivityForResult(), Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)) { r ->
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
        launch(f.requireActivity(), ActivityResultContracts.RequestPermission(), Manifest.permission.READ_CALL_LOG) { ok ->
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
                if (prefix == null) ctx.getString(if (text.isEmpty()) R.string.blk_err_empty else R.string.blk_err_series)
                else if (BlockSeries.all(ctx).value.any { it.prefix == prefix }) ctx.getString(R.string.blk_already) else null
            } else if (ctx.container.blocks.isBlocked(text)) ctx.getString(R.string.blk_already)
            else ctx.container.blocks.problem(text)?.let { problemText(ctx, it) }
            if (err != null) { b.error.text = err; b.error.isVisible = true; return@submit }
            o.close()
            gate(f) {
                if (series) BlockSeries.normalize(text)?.let { BlockSeries.add(ctx, it) } else ctx.container.blocks.block(text)
                toast(f, ctx.getString(R.string.blk_toast_blocked, bidi(if (series) ctx.getString(R.string.blk_series_title, text) else text)))
            }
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
    private fun <I, O> launch(a: ComponentActivity, contract: ActivityResultContract<I, O>, input: I, onResult: (O) -> Unit) {
        lateinit var l: ActivityResultLauncher<I>
        l = a.activityResultRegistry.register("blk_result_${seq++}", contract) { l.unregister(); onResult(it) }
        try { l.launch(input) } catch (_: android.content.ActivityNotFoundException) { l.unregister(); Toast.makeText(a, R.string.common_no_app, Toast.LENGTH_SHORT).show() }
    }
}
