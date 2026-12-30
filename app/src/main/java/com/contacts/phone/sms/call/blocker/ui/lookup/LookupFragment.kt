package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.ClipboardManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.setFragmentResultListener
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.ads.Ads
import com.contacts.phone.sms.call.blocker.databinding.LkFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.LkItemRecentBinding
import com.contacts.phone.sms.call.blocker.databinding.LkStepBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.launch

/** Design "Lookup": number + country code, "Look up now" opens LookupResult; recent lookups below. */
class LookupFragment : Fragment() {
    private var _b: LkFragmentBinding? = null
    private val b get() = _b!!
    // No "number" in the handle: this screen only prefills it; the lookup itself runs on LookupResult.
    private val vm by appViewModel { LookupViewModel(SavedStateHandle(), lookupNumber) }

    /** The picked region ("CA"), so +1 keeps showing Canada and not the US; null until the user picks one. */
    private var region: String? = null
    /** "You're offline" came from Look up now: Try again runs that lookup once online. */
    private var retry = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        region = savedInstanceState?.getString(CountryPickerFragment.REGION)
        setFragmentResultListener(CountryPickerFragment.KEY) { _, r ->
            region = r.getString(CountryPickerFragment.REGION)
            r.getString(CountryPickerFragment.CODE)?.let(vm::onCountry)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString(CountryPickerFragment.REGION, region) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = LkFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        val arg = arguments?.getString("number").orEmpty()
        if (savedInstanceState == null && vm.state.value.input.isEmpty() && arg.isNotBlank()) vm.onInput(arg)
        b.input.setText(vm.state.value.input)
        b.input.doAfterTextChanged { vm.onInput(it?.toString().orEmpty()) }
        b.input.setOnEditorActionListener { _, id, _ -> (id == EditorInfo.IME_ACTION_SEARCH).also { if (it) search() } }
        step(b.step1, 1, R.string.lk_step1, R.string.lk_step1_sub)
        step(b.step2, 2, R.string.lk_step2, R.string.lk_step2_sub)
        step(b.step3, 3, R.string.lk_step3, R.string.lk_step3_sub)
        Nav.backAd(this, "Lookup", b.back, b.offline.offlineBack)
        offline(b.offline, this) { b.offline.root.isVisible = false; if (retry) { retry = false; search() } }
        // Reference: opening Number Lookup with no connection shows "You're offline" instead of the form.
        if (savedInstanceState == null && !Ads.online(requireContext())) b.offline.root.isVisible = true
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Lookup", defaultType = "mid2")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "Lookup")
        AdSlots.hideWithKeyboard(b.adBottom)
        b.history.setOnClickListener { Nav.open(this, R.id.lookupHistory) }
        b.search.setOnClickListener { search() }
        b.country.setOnClickListener { Ads.click(requireActivity(), "Lookup") { if (view != null) pickCountry() } }
        b.paste.setOnClickListener {
            val clip = requireContext().getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(requireContext())?.toString()
            clip?.filter { it.isDigit() || it == '+' || it == ' ' }?.trim()?.takeIf { it.isNotEmpty() }?.let { b.input.setText(it); b.input.setSelection(it.length.coerceAtMost(20)) }
        }
        b.clear.setOnClickListener { vm.clearRecent() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect { render(it) } }
        }
    }

    override fun onResume() { super.onResume(); vm.reload() }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private fun step(s: LkStepBinding, n: Int, title: Int, text: Int) { s.num.text = n.toString(); s.title.setText(title); s.text.setText(text) }

    private fun render(s: LookupUiState) {
        b.code.text = s.countryCode
        b.country.isVisible = !s.input.trim().startsWith("+")
        b.badge.isVisible = s.recent.isNotEmpty()
        b.badge.text = s.recent.size.toString()
        val shown = entries(requireContext(), s.recent.take(3))
        b.recentLabel.isVisible = shown.isNotEmpty()
        b.recent.isVisible = shown.isNotEmpty()
        b.recent.removeAllViews()
        shown.forEach { e ->
            if (b.recent.childCount > 0) b.recent.addView(divider(requireContext(), 68))
            LkItemRecentBinding.inflate(layoutInflater, b.recent, true).apply {
                bind(e, history = false)
                root.setOnClickListener { open(e.number) }
                root.setOnLongClickListener { vm.removeRecent(e.number); Toast.makeText(requireContext(), R.string.lk_removed, Toast.LENGTH_SHORT).show(); true }
            }
        }
    }

    private fun search() {
        val s = vm.state.value
        if (s.input.isBlank()) { b.input.requestFocus(); return }
        val e164 = requireContext().container.lookupNumber.normalize(s.input, s.countryCode)
        val util = PhoneNumberUtil.getInstance()
        if (runCatching { util.isPossibleNumber(util.parse(e164, null)) }.getOrDefault(false).not()) {
            Toast.makeText(requireContext(), R.string.lk_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        requireContext().getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(b.input.windowToken, 0)
        if (!Ads.online(requireContext())) { retry = true; b.offline.still.isVisible = false; b.offline.root.isVisible = true; return }
        open(e164)
    }

    private fun open(number: String) = Nav.open(this, R.id.lookupResult, Nav.lookup(number))

    private fun pickCountry() = Nav.open(this, R.id.countryPicker, bundleOf(CountryPickerFragment.REGION to region, CountryPickerFragment.CODE to vm.state.value.countryCode))
}
