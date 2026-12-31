package com.contacts.phone.sms.call.blocker.ui.onboarding

import androidx.activity.addCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.ui.navigation.FirstRunSteps
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Back and auto-next of first-run screen [name] (step [dest]), from RC `onboarding_flow.<name>`; [onNext] is the page's own way on. */
internal fun Fragment.stepControls(name: String, dest: Int, onNext: () -> Unit) {
    stepBack({ name }, { Nav.firstRunPrev(this, dest) }, onNext = onNext)
    autoNext(name, onNext)
}

/** `on_back` of the page in front ([name]): next, prev, none, else ([default], used while RC has no value) the app closes. */
internal fun Fragment.stepBack(name: () -> String, onPrev: () -> Unit, default: () -> String = { "exit" }, onNext: () -> Unit) {
    requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner) {
        when (FirstRunSteps.onBack(requireContext(), name(), default())) {
            "next" -> onNext()
            "prev" -> onPrev()
            "none" -> Unit
            else -> requireActivity().finish()
        }
    }
}

/** `auto_next`: [onNext] once the page was in front for `auto_next_sec` without a break (a system dialog or Settings starts it over). */
internal fun Fragment.autoNext(name: String, onNext: () -> Unit): Job = viewLifecycleOwner.lifecycleScope.launch {
    val ms = FirstRunSteps.autoNextMs(requireContext(), name)
    if (ms > 0) viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) { delay(ms); onNext() }
}
