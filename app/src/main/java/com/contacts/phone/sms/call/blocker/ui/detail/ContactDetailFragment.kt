package com.contacts.phone.sms.call.blocker.ui.detail

import com.contacts.phone.sms.call.blocker.ui.common.bidi
import com.contacts.phone.sms.call.blocker.ui.widget.TOSS_MS
import com.contacts.phone.sms.call.blocker.ui.widget.toss
import com.contacts.phone.sms.call.blocker.ui.widget.kf
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import android.widget.ImageView
import android.graphics.Rect
import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.data.source.SmsSource
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.BlkDialogBinding
import com.contacts.phone.sms.call.blocker.databinding.DetFaceCellBinding
import com.contacts.phone.sms.call.blocker.databinding.DetFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.DetItemCallBinding
import com.contacts.phone.sms.call.blocker.databinding.DetItemInfoBinding
import com.contacts.phone.sms.call.blocker.databinding.DetKeyCellBinding
import com.contacts.phone.sms.call.blocker.databinding.DetKeySheetBinding
import com.contacts.phone.sms.call.blocker.databinding.DetMenuItemBinding
import com.contacts.phone.sms.call.blocker.databinding.DetPhotoSheetBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import com.contacts.phone.sms.call.blocker.domain.model.QuickSlot
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.block.Overlay
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.PermAsker
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.PhotoFiles
import com.contacts.phone.sms.call.blocker.ui.messages.MessagesViewModel
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.callTime
import com.contacts.phone.sms.call.blocker.ui.common.initials
import com.contacts.phone.sms.call.blocker.ui.common.photo
import com.contacts.phone.sms.call.blocker.ui.home.QuickLock
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private suspend fun android.content.Context.texts(numbers: List<String>) =
    withContext(Dispatchers.IO) { if (SmsSource.granted(this@texts)) SmsSource.messagesWith(this@texts, numbers) else null }

/** Design "ContactDetail", with the "Menu · contact actions" popup from the more button. */
class ContactDetailFragment : Fragment() {
    private var _b: DetFragmentBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { DetailViewModel(it, contactsRepo, toggleFavorite, callLogRepo, PhoneNumberUtils::compare, app::texts) }
    private val app get() = requireContext().applicationContext
    private val perms = PermAsker(this)
    private val gallery = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(::savePhoto) }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) savePhoto(PhotoFiles.shot(requireContext())) }
    /** A chosen avatar is in the air: the page waits for it. */
    private var landing = false
    /** An avatar is being saved over the picture [before]: until the contact has the new one, the circle keeps what landed on it. */
    private var saving = false
    private var before: String? = null
    private var quick: List<QuickSlot> = emptyList()
    private var showing = 2 // calls in the history card; "See all" adds a page at a time
    private var drawn: List<CallEntry>? = null
    private var left = false
    private val menuBack = object : OnBackPressedCallback(false) { override fun handleOnBackPressed() = closeMenu() }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = DetFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        // Before menuBack, so an open menu still closes first.
        Nav.backAd(this, "Detail", b.back)
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, menuBack)
        DetHeader(b)
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Detail")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "Detail")
        b.fav.setOnClickListener { vm.toggleStar() }
        b.photoEdit.setOnClickListener { perms.allow("detail_photo", listOf(Perms.P.CONTACTS), {}) { if (_b != null && Perms.granted(requireContext(), Perms.P.CONTACTS)) choosePhoto() } }
        b.edit.setOnClickListener { contact()?.let { Intents.edit(requireContext(), it.id) } }
        b.more.setOnClickListener { openMenu() }
        b.scrim.setOnClickListener { closeMenu() }
        b.call.setOnClickListener { number()?.let { Intents.call(requireContext(), it) } }
        b.message.setOnClickListener { number()?.let { Intents.sms(requireContext(), it) } }
        b.video.setOnClickListener { number()?.let { Intents.video(requireContext(), it) } }
        b.whatsapp.setOnClickListener { number()?.let { Intents.whatsapp(requireContext(), requireContext().container.lookupNumber.normalize(it)) } }
        b.seeAll.setOnClickListener { showing = if (showing < PAGE) PAGE else showing + PAGE; renderCalls(vm.state.value) }
        b.quickCard.setOnClickListener { chooseKey() }
        b.smsCard.setOnClickListener { openTexts() }
        b.block.setOnClickListener { toggleBlock() }
        b.delete.setOnClickListener { contact()?.let(::confirmDelete) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.state.collect { if (!landing) render(it) } } // drawing the page mid-flight would make the avatar stutter
                loadQuick()
            }
        }
    }

    override fun onResume() { super.onResume(); vm.refresh(); b.video.isVisible = Intents.canVideo(requireContext()) }

    override fun onDestroyView() { super.onDestroyView(); saving = false; _b = null; drawn = null }

    private fun contact() = vm.state.value.contact
    private fun number() = contact()?.phones?.let { p -> (p.firstOrNull { it.primary } ?: p.firstOrNull())?.number }

    private fun render(s: DetailUiState) {
        if (_b == null) return
        val c = s.contact
        if (c == null) {
            b.scroll.visibility = View.INVISIBLE // keeps its weight: the pinned ad stays at the bottom
            if (!s.loading && !left) { left = true; Toast.makeText(requireContext(), R.string.det_not_found, Toast.LENGTH_SHORT).show(); Nav.back(this) }
            return
        }
        b.scroll.isVisible = true
        val ctx = requireContext()
        val (bg, fg) = Avatar.tint(ctx, c.name)
        b.avatar.painter()?.fill = bg
        b.avatar.setTextColor(fg)
        b.avatar.text = initials(c.name)
        if (!saving || c.photo != before) { saving = false; b.avatar.photo(c.photo, keep = true) }
        b.name.text = c.name
        b.sub.text = c.org
        b.sub.isVisible = !c.org.isNullOrBlank()
        b.favChip.isVisible = c.starred
        b.fav.setImageResource(if (c.starred) R.drawable.det_ic_heart_fill else R.drawable.ic_heart)
        b.fav.imageTintList = ContextCompat.getColorStateList(ctx, if (c.starred) R.color.danger else R.color.text)
        val hasNumber = c.phones.isNotEmpty()
        listOf(b.call, b.message, b.video, b.whatsapp, b.block).forEach { it.isEnabled = hasNumber; it.alpha = if (hasNumber) 1f else .5f }
        renderInfo(c)
        renderQuick(c)
        renderTexts(s)
        renderCalls(s)
        b.blockLabel.setText(if (blocked()) R.string.det_unblock else R.string.det_block)
        BlockUi.paint(blocked(), b.blockIcon, b.blockLabel, null, red = R.color.danger)
        b.block.painter()?.stroke = ContextCompat.getColor(requireContext(), if (blocked()) R.color.av_green_bg else R.color.det_block_stroke)
    }

    private fun divider(marginStart: Int) = View(requireContext()).apply {
        setBackgroundColor(ContextCompat.getColor(context, R.color.line))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply { this.marginStart = dp(marginStart) }
    }

    private fun renderInfo(c: ContactDetail) {
        val card = b.infoCard
        card.removeAllViews()
        c.phones.forEach { p ->
            if (card.childCount > 0) card.addView(divider(72))
            DetItemInfoBinding.inflate(layoutInflater, card, true).apply {
                icon.setImageResource(R.drawable.ic_phone)
                value.text = p.number
                meta.text = if (p.primary) getString(R.string.det_dot, p.label, getString(R.string.det_default)) else p.label
                root.setOnClickListener { Intents.call(requireContext(), p.number) }
                copy.contentDescription = getString(R.string.det_copy_number_cd)
                copy.setOnClickListener { copy(p.number) }
            }
        }
        c.emails.forEach { e ->
            if (card.childCount > 0) card.addView(divider(72))
            DetItemInfoBinding.inflate(layoutInflater, card, true).apply {
                icon.setImageResource(R.drawable.ic_mail)
                value.text = e
                meta.setText(R.string.det_personal)
                root.setOnClickListener { Intents.email(requireContext(), e) }
                copy.contentDescription = getString(R.string.det_copy_email_cd)
                copy.setOnClickListener { copy(e) }
            }
        }
        card.isVisible = card.childCount > 0
    }

    private suspend fun loadQuick() {
        quick = requireContext().container.getQuickDial()
        contact()?.let(::renderQuick)
    }

    private fun mine(c: ContactDetail, number: String) = c.phones.any { PhoneNumberUtils.compare(it.number, number) }

    private fun renderQuick(c: ContactDetail) {
        val key = quick.firstOrNull { mine(c, it.number) }?.key
        b.quickCard.isVisible = c.phones.isNotEmpty()
        b.quickKey.text = key?.toString() ?: "+"
        b.quickText.text = if (key == null) getString(R.string.det_quick_off) else getString(R.string.det_quick_on, key)
        b.quickAct.setText(if (key == null) R.string.home_add else R.string.det_change)
    }

    private fun chooseKey() {
        val c = contact() ?: return
        val n = number() ?: return
        val d = DetKeySheetBinding.inflate(layoutInflater)
        d.sub.text = getString(R.string.det_key_for, bidi(c.name))
        val o = Overlay(this, d.root, d.scrim, d.sheet, sheet = true)
        QuickDial.KEYS.forEachIndexed { i, key ->
            val slot = quick.firstOrNull { it.key == key }
            DetKeyCellBinding.inflate(layoutInflater, if (i < 4) d.row1 else d.row2, true).apply {
                this.key.text = key.toString()
                val locked = QuickLock.locked(requireContext(), key, used = slot != null)
                who.text = slot?.short ?: getString(if (locked) R.string.lk_full_locked else R.string.det_key_empty)
                if (slot != null && mine(c, slot.number)) root.painter()?.apply {
                    fill = ContextCompat.getColor(requireContext(), R.color.soft)
                    stroke = ContextCompat.getColor(requireContext(), R.color.primary)
                }
                root.setOnClickListener {
                    val save = {
                        val settings = requireContext().container.settings
                        settings.quickDial = QuickDial.put(settings.quickDial, key, n) { mine(c, it) }
                        viewLifecycleOwner.lifecycleScope.launch { loadQuick() }
                        Unit
                    }
                    if (locked) o.close { if (view != null) QuickLock.ask(this@ContactDetailFragment, key, used = false, save) }
                    else { o.close(); save() }
                }
            }
        }
    }

    private fun choosePhoto() {
        val c = contact() ?: return
        b.scroll.smoothScrollTo(0, 0) // a chosen avatar lands on the full-size circle
        val d = DetPhotoSheetBinding.inflate(layoutInflater)
        d.title.text = getString(R.string.det_photo_title, bidi(c.name))
        val o = Overlay(this, d.root, d.scrim, d.sheet, sheet = true)
        // The camera or the photo picker can be missing, or refuse to open.
        fun open(go: () -> Unit) = try { go(); o.close() } catch (_: RuntimeException) { Toast.makeText(requireContext(), R.string.common_no_app, Toast.LENGTH_SHORT).show() }
        d.gallery.setOnClickListener { open { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) } }
        d.camera.setOnClickListener { open { camera.launch(PhotoFiles.shot(requireContext())) } }
        var chosen = 0
        d.save.isEnabled = false
        d.save.alpha = .5f
        val cells = FACES.chunked(5).flatMap { five ->
            val line = LinearLayout(requireContext()).also { d.faces.addView(it, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) }
            five.map { (face, name) -> face to DetFaceCellBinding.inflate(layoutInflater, line, true).apply { this.name.setText(name) } }
        }
        cells.forEach { (face, cell) ->
            cell.face.setImageResource(face)
            cell.root.contentDescription = cell.name.text
            cell.root.setOnClickListener {
                chosen = face
                cells.forEach { (f, v) ->
                    v.check.isVisible = f == face
                    v.root.isSelected = f == face
                    v.ring.painter()?.stroke = if (f == face) ContextCompat.getColor(requireContext(), R.color.primary) else android.graphics.Color.TRANSPARENT
                }
                d.save.isEnabled = true
                d.save.alpha = 1f
            }
        }
        d.initials.isVisible = c.photo != null
        d.initials.setOnClickListener { o.close(); vm.setPhoto(null, ::photoDone) }
        d.save.setOnClickListener {
            d.save.isEnabled = false // a second tap would send a second avatar
            val from = cells.first { (f, _) -> f == chosen }.second.face
            if (ValueAnimator.areAnimatorsEnabled()) { land(d, from, chosen); o.close(holdMs = TOSS_MS - 180) } else o.close()
            savePhoto(chosen)
        }
    }

    /** The chosen avatar hops out of the closing sheet into the contact's circle, which bounces as it lands. */
    private fun land(d: DetPhotoSheetBinding, from: View, face: Int) {
        val side = b.avatar.width
        val art = RoundedBitmapDrawableFactory.create(resources, ContextCompat.getDrawable(requireContext(), face)!!.toBitmap(side, side)).apply { isCircular = true }
        val copy = ImageView(requireContext()).apply { setImageDrawable(art); layout(0, 0, side, side) }
        val origin = IntArray(2).also(d.root::getLocationOnScreen)
        val at = IntArray(2)
        // The sheet is a window of its own: screen positions, from its corner.
        fun Rect.of(v: View) { v.getLocationOnScreen(at); set(0, 0, v.width, v.height); offset(at[0] - origin[0], at[1] - origin[1]) }
        val start = Rect().apply { of(from) }
        from.visibility = View.INVISIBLE // it leaves its place in the grid
        landing = true
        saving = true
        before = contact()?.photo
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                toss(d.root, copy, start, { it.of(b.avatar) }) {
                    if (saving) b.avatar.foreground = art // until the saved picture is ready
                    b.photoEdit.kf(520) { repeat = false; ease = Ease.easeInOut; scale(0f to 1f, .22f to .9f, .52f to 1.05f, .78f to .985f, 1f to 1f) }
                    b.photoPulse.kf(600) { repeat = false; ease = Ease.easeOut; alpha(0f to .8f, 1f to 0f); scale(0f to 1f, 1f to 1.35f) }
                }
            } finally { landing = false }
            render(vm.state.value) // what changed meanwhile
        }
    }

    /** [picture]: a URI from the gallery or camera, or one of [FACES]. */
    private fun savePhoto(picture: Any) {
        val app = requireContext().applicationContext
        lifecycleScope.launch { PhotoFiles.square(app, picture)?.let { vm.setPhoto(it, ::photoDone) } ?: photoDone(false) }
    }

    private fun photoDone(ok: Boolean) {
        MessagesViewModel.invalidate() // its rows keep the old picture
        if (ok) return
        saving = false
        _b?.avatar?.run { photo(null); photo(contact()?.photo) } // off with the avatar that landed
        context?.let { Toast.makeText(it, R.string.det_photo_failed, Toast.LENGTH_SHORT).show() }
    }

    /** The last two texts with this contact; without SMS access, the ask; nothing when they never texted. */
    private fun renderTexts(s: DetailUiState) {
        val texts = s.texts
        b.smsCard.isVisible = s.textsLoaded && s.contact?.phones?.isNotEmpty() == true && (texts == null || texts.isNotEmpty())
        b.smsAsk.isVisible = texts == null
        b.smsAll.setText(if (texts == null) R.string.home_perm_allow else R.string.det_see_all)
        b.texts.removeAllViews()
        texts.orEmpty().takeLast(2).asReversed().forEach { m ->
            DetItemCallBinding.inflate(layoutInflater, b.texts, true).apply {
                icon.setImageResource(if (m.mine) R.drawable.ic_call_out else R.drawable.ic_call_in)
                icon.contentDescription = getString(if (m.mine) R.string.det_sms_sent else R.string.det_sms_received)
                icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                title.text = m.body.replace('\n', ' ')
                time.text = callTime(m.date)
            }
        }
    }

    private fun openTexts() {
        val c = contact() ?: return
        if (vm.state.value.texts == null) perms.allow("detail_sms", listOf(Perms.P.SMS), { vm.refresh() }) {}
        else Nav.open(this, "Detail", R.id.smsThread, Nav.smsWith(number().orEmpty(), c.phones.map { it.number }))
    }

    private fun renderCalls(s: DetailUiState) {
        val list = s.calls.take(showing)
        b.historyCard.isVisible = list.isNotEmpty()
        b.seeAll.isVisible = s.calls.size > showing
        val h = s.monthSeconds / 3600
        val m = (s.monthSeconds % 3600) / 60
        val total = if (h > 0) getString(R.string.det_h_min, h.toInt(), m.toInt()) else getString(R.string.det_min, m.toInt())
        b.historyMeta.text = resources.getQuantityString(R.plurals.det_history_meta, s.monthCalls, s.monthCalls, total)
        // Same calls as on screen: only the new page is added.
        if (drawn !== s.calls) { b.calls.removeAllViews(); drawn = s.calls }
        list.drop(b.calls.childCount).forEach { e -> DetItemCallBinding.inflate(layoutInflater, b.calls, true).bind(e) }
    }

    private fun DetItemCallBinding.bind(e: CallEntry) {
        val ctx = requireContext()
        icon.setImageResource(if (e.type == CallType.Outgoing) R.drawable.ic_call_out else R.drawable.ic_call_in)
        icon.imageTintList = ContextCompat.getColorStateList(ctx, if (e.missed) R.color.danger else R.color.text)
        val type = getString(when (e.type) { CallType.Incoming -> R.string.det_incoming; CallType.Outgoing -> R.string.det_outgoing; CallType.Missed -> R.string.det_missed; CallType.Rejected -> R.string.home_declined; CallType.Blocked -> R.string.home_tab_blocked })
        val dur = when {
            e.missed || e.duration <= 0 -> null
            e.duration < 60 -> getString(R.string.common_duration_sec, e.duration.toInt())
            else -> getString(R.string.det_min, (e.duration / 60).toInt())
        }
        title.text = if (dur == null) type else getString(R.string.det_dot, type, dur)
        // callTime gives a bare "10:42" for today; the design reads "Today 10:42".
        val t = callTime(e.date)
        time.text = if (t.any { it.isLetter() || it == ' ' }) t else getString(R.string.det_today_at, t)
        root.setOnClickListener { Intents.call(ctx, e.number) }
    }

    private fun blocked() = number()?.let { requireContext().container.blocks.isBlocked(it) } == true

    /** "Delete contact": the block-style confirm card (trash icon), then removes it from the phone and leaves. */
    private fun confirmDelete(c: ContactDetail) {
        val d = BlkDialogBinding.inflate(layoutInflater)
        d.icon.setImageResource(R.drawable.ic_trash_alt)
        d.title.text = getString(R.string.det_delete_title, bidi(c.name))
        d.body.setText(R.string.det_delete_body)
        d.ok.setText(R.string.det_delete_ok)
        val o = Overlay(this, d.root, d.scrim, d.card, sheet = false)
        d.cancel.setOnClickListener { o.close() }
        d.ok.setOnClickListener {
            o.close()
            val app = requireContext().applicationContext
            viewLifecycleOwner.lifecycleScope.launch {
                val uri = android.content.ContentUris.withAppendedId(android.provider.ContactsContract.Contacts.CONTENT_URI, c.id)
                val ok = withContext(Dispatchers.IO) { runCatching { app.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false) }
                if (ok) Nav.back(this@ContactDetailFragment) else Toast.makeText(app, R.string.det_delete_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toggleBlock() {
        val c = contact() ?: return
        val n = number() ?: return
        val blocks = requireContext().container.blocks
        if (blocks.isBlocked(n)) {
            blocks.unblock(n)
            Toast.makeText(requireContext(), getString(R.string.det_unblocked, bidi(c.name)), Toast.LENGTH_SHORT).show()
            render(vm.state.value)
        } else BlockUi.confirmBlock(this, c.name, n) {
            // BlockUi may already store it; block() is only called when it did not.
            if (!blocks.isBlocked(n)) blocks.block(n)
            if (_b != null) render(vm.state.value)
        }
    }

    private fun copy(text: String) {
        requireContext().getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(text, text))
        Toast.makeText(requireContext(), R.string.det_copied, Toast.LENGTH_SHORT).show()
    }

    // ---- Menu · contact actions: card 6dp under the more button, scaling/fading in from its top-right corner. ----

    private fun openMenu() {
        val c = contact() ?: return
        val menu = b.menu
        menu.removeAllViews()
        fun item(icon: Int, label: Int, tint: Int = R.color.text, action: () -> Unit) = DetMenuItemBinding.inflate(layoutInflater, menu, true).apply {
            val color = ContextCompat.getColorStateList(requireContext(), tint)
            this.icon.setImageResource(icon)
            this.icon.imageTintList = color
            this.label.setText(label)
            this.label.setTextColor(color)
            root.setOnClickListener { closeMenu(); action() }
        }
        item(R.drawable.ic_edit, R.string.det_menu_edit) { Intents.edit(requireContext(), c.id) }
        item(R.drawable.ic_share, R.string.det_menu_share) { Intents.share(requireContext(), c.lookupKey) }
        item(if (c.starred) R.drawable.det_ic_heart_fill else R.drawable.ic_heart, if (c.starred) R.string.det_menu_fav_remove else R.string.det_menu_fav_add) { vm.toggleStar() }
        if (number() != null) {
            item(R.drawable.ic_clipboard, R.string.det_menu_copy) { number()?.let(::copy) }
            menu.addView(divider(0).apply { (layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(4); bottomMargin = dp(4) } })
            if (blocked()) item(R.drawable.ic_block, R.string.det_menu_unblock, R.color.av_green_fg) { toggleBlock() }
            else item(R.drawable.ic_block, R.string.det_menu_block, R.color.danger) { toggleBlock() }
        }
        val header = b.more.parent as View
        // As wide as its longest label: with wrap_content the divider would stretch it across the screen.
        menu.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        // The dimming covers the system bars too, which the page itself is padded by.
        b.root.clipToPadding = false
        b.menuLayer.clipChildren = false
        b.scrim.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = -b.root.paddingTop; bottomMargin = -b.root.paddingBottom }
        menu.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = menu.measuredWidth.coerceAtMost(b.root.width - dp(32))
            topMargin = b.headBar.top + header.top + b.more.bottom + dp(6) + b.head.translationY.toInt() - b.scroll.scrollY
        }
        b.menuLayer.isVisible = true
        menuBack.isEnabled = true
        b.scrim.alpha = 0f
        b.scrim.animate().alpha(1f).setDuration(180).setInterpolator(Ease.out).start()
        menu.alpha = 0f
        menu.scaleX = .9f
        menu.scaleY = .9f
        menu.post {
            menu.pivotX = menu.width.toFloat()
            menu.pivotY = 0f
            menu.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(Ease.out).start()
        }
    }

    private fun closeMenu() {
        if (_b == null || !b.menuLayer.isVisible) return
        menuBack.isEnabled = false
        b.scrim.animate().alpha(0f).setDuration(140).setInterpolator(Ease.ease).start()
        b.menu.animate().alpha(0f).scaleX(.9f).scaleY(.9f).setDuration(140).setInterpolator(Ease.ease)
            .withEndAction { _b?.menuLayer?.isVisible = false }.start()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val PAGE = 50
        /** Avatars to choose from, with their names. */
        val FACES = listOf(
            R.drawable.face_baby to R.string.det_face_baby,
            R.drawable.face_boy to R.string.det_face_boy,
            R.drawable.face_girl to R.string.det_face_girl,
            R.drawable.face_teen to R.string.det_face_teen,
            R.drawable.face_student to R.string.det_face_student,
            R.drawable.face_man to R.string.det_face_man,
            R.drawable.face_woman to R.string.det_face_woman,
            R.drawable.face_uncle to R.string.det_face_uncle,
            R.drawable.face_aunty to R.string.det_face_aunty,
            R.drawable.face_cousin to R.string.det_face_cousin,
            R.drawable.face_grandpa to R.string.det_face_grandpa,
            R.drawable.face_grandma to R.string.det_face_grandma,
            R.drawable.face_loved to R.string.det_face_loved,
            R.drawable.face_friend to R.string.det_face_friend,
            R.drawable.face_boss to R.string.det_face_boss,
            R.drawable.face_teacher to R.string.det_face_teacher,
            R.drawable.face_doctor to R.string.det_face_doctor,
            R.drawable.face_nurse to R.string.det_face_nurse,
            R.drawable.face_police to R.string.det_face_police,
            R.drawable.face_engineer to R.string.det_face_engineer,
            R.drawable.face_driver to R.string.det_face_driver,
            R.drawable.face_delivery to R.string.det_face_delivery,
            R.drawable.face_mechanic to R.string.det_face_mechanic,
            R.drawable.face_chef to R.string.det_face_chef,
            R.drawable.face_shop to R.string.det_face_shop,
        )
    }
}
