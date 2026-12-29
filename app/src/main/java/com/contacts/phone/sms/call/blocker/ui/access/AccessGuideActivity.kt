package com.contacts.phone.sms.call.blocker.ui.access

import com.contacts.phone.sms.call.blocker.ui.common.lockPortrait
import android.os.Bundle
import android.view.View
import android.view.animation.PathInterpolator
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.databinding.AccGuideBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.widget.Ease
import com.contacts.phone.sms.call.blocker.ui.widget.kf

/**
 * Design "AccessGuide": how to turn the switch on, opened over the Settings page by [SpecialAccess.open] (extra `kind`).
 * A dim scrim, the highlighted Contacts switch row and the hint sheet. Any tap (Not now, Enable now, outside the sheet) or 3 s close it, uncovering Settings; the access page's poll brings the app back.
 */
class AccessGuideActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lockPortrait()
        val b = AccGuideBinding.inflate(layoutInflater)
        setContentView(b.root)
        val fsi = intent.getStringExtra("kind") != SpecialAccess.OVERLAY
        b.accGuideHint.setText(if (fsi) R.string.acc_guide_hint_fsi else R.string.acc_guide_hint_overlay)
        b.accGuideSheetTitle.setText(if (fsi) R.string.acc_guide_sheet_fsi else R.string.acc_guide_sheet_overlay)
        b.accGuideSheetText.setText(if (fsi) R.string.acc_guide_body_fsi else R.string.acc_guide_body_overlay)
        b.accGuideSheet.applySystemBars(top = false, bottom = true)
        // A picture of the switch: on, and takes no taps.
        b.accSwContacts.setChecked(true, false)
        b.accSwContacts.isClickable = false
        // tapHand: translate(6px,10px) → 0 at 40%, press to .88 at 50%, back at 60%; 1.8 s ease-in-out, infinite.
        b.accGuideHand.kf(1800) {
            ease = Ease.easeInOut
            tx(0f to 6f, .4f to 0f, .6f to 0f, 1f to 6f); ty(0f to 10f, .4f to 0f, .6f to 0f, 1f to 10f)
            scale(0f to 1f, .4f to 1f, .5f to .88f, .6f to 1f, 1f to 1f)
        }
        // sheetUp: slides in from below, .7s cubic-bezier(.2,.8,.2,1).
        if (savedInstanceState == null) b.accGuideBottom.post {
            b.accGuideBottom.translationY = b.accGuideBottom.height.toFloat()
            b.accGuideBottom.animate().translationY(0f).setDuration(700).setInterpolator(PathInterpolator(.2f, .8f, .2f, 1f))
        }
        val close = View.OnClickListener { finish() }
        b.root.setOnClickListener(close)
        b.accGuideNotNow.setOnClickListener(close)
        b.accGuideEnable.setOnClickListener(close)
        // As the reference guide: it goes on any tap, else after 3 s, uncovering the switch; the poll brings the app back.
        b.root.postDelayed({ if (!isFinishing) finish() }, GUIDE_MS)
    }

    private companion object { const val GUIDE_MS = 3_000L }
}
