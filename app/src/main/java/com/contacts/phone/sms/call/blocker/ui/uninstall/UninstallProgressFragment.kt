package com.contacts.phone.sms.call.blocker.ui.uninstall

import android.animation.ValueAnimator
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentUninstallProgressBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.BoxImage
import com.contacts.phone.sms.call.blocker.ui.widget.painter

/**
 * The `advance` route's wrap-up (reference UninstallProgressScreen): the ring fills 0→100 in 3 s while three steps tick off,
 * the bin turns into a check and the Uninstall button appears; its tap goes on to Thanks. Back does nothing here.
 * Wording is "closing", not "uninstalling": nothing is removed here.
 */
class UninstallProgressFragment : Fragment(R.layout.set_fragment_uninstall_progress) {

    override fun onViewCreated(view: View, s: Bundle?) {
        val b = SetFragmentUninstallProgressBinding.bind(view)
        b.root.applySystemBars()
        UninstallFlow.onBack(this) {}
        Analytics.log(requireContext(), "uninstall_progress_open")
        val c = requireContext()
        fun col(id: Int) = ContextCompat.getColor(c, id)
        val dp = resources.displayMetrics.density
        val steps = listOf(R.string.set_un_step_feedback to 20, R.string.set_un_step_wrap to 60, R.string.set_un_step_close to 100).map { (label, at) ->
            val dot = BoxImage(c).apply { layoutParams = LinearLayout.LayoutParams((22 * dp).toInt(), (22 * dp).toInt()); setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt()); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
            val text = TextView(c).apply { setText(label); textSize = 15f; setTextAppearance(R.style.T_I500); textSize = 15f }
            b.steps.addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (5 * dp).toInt(), 0, (5 * dp).toInt())
                addView(dot); addView(text, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (10 * dp).toInt() })
            })
            Triple(dot, text, at)
        }
        fun render(p: Int) {
            val done = p >= 100
            b.ring.setProgressCompat(p, false)
            b.pct.text = if (done) getString(R.string.set_un_progress_done) else "$p%"
            b.bin.setImageResource(if (done) R.drawable.ic_check else R.drawable.ic_trash)
            b.bin.painter()?.fill = col(if (done) R.color.primary else R.color.surface)
            b.bin.setColorFilter(col(if (done) R.color.white else R.color.danger))
            steps.forEach { (dot, text, at) ->
                val ticked = p >= at
                dot.painter()?.fill = col(if (ticked) R.color.primary else R.color.line)
                dot.painter()?.oval = true
                dot.setImageResource(if (ticked) R.drawable.ic_check else 0)
                dot.setColorFilter(col(R.color.white))
                text.setTextColor(col(if (ticked) R.color.text else R.color.text2))
            }
            if (done) b.uninstall.isVisible = true
        }
        render(0)
        val anim = ValueAnimator.ofInt(0, 100).apply {
            duration = 3_000; interpolator = LinearInterpolator()
            addUpdateListener { if (view != null) render(it.animatedValue as Int) }
            start()
        }
        viewLifecycleOwner.lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_DESTROY) anim.cancel() })
        b.uninstall.setOnClickListener {
            Analytics.log(c, "uninstall_progress_click")
            AdSlots.uninstallNext(requireActivity(), "progress") { if (view != null) Nav.open(this, R.id.uninstallConfirm) }
        }
        AdSlots.uninstallNative(viewLifecycleOwner, b.adSlot, "progress")
    }
}
