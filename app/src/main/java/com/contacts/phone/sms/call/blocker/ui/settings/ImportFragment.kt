package com.contacts.phone.sms.call.blocker.ui.settings

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.SetFragmentImportBinding
import com.contacts.phone.sms.call.blocker.databinding.SetOptionBinding
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** Import & export artboard: Import (SIM or .vcf) / Export (save or share one .vcf) tabs, radio source cards, sticky CTA. */
class ImportFragment : Fragment() {
    private var _b: SetFragmentImportBinding? = null
    private val b get() = _b!!
    private val vm by appViewModel { ImportViewModel(requireContext().applicationContext) }

    private val askContacts = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        context?.let { Perms.answered(it, "import", Perms.P.CONTACTS) }
        if (r.values.all { it }) vm.load() else toast(R.string.set_imp_need_perm)
    }
    private val pickVcf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        // The system contacts app owns .vcf import.
        if (uri != null) Intents.open(requireContext(), Intent(Intent.ACTION_VIEW).setDataAndType(uri, "text/x-vcard").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    private val saveVcf = registerForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { uri ->
        if (uri != null) vm.export(uri) { ok -> context?.let { com.contacts.phone.sms.call.blocker.Analytics.action(it, "export_result", "ok" to ok) }; toast(if (ok) R.string.set_exp_saved else R.string.set_exp_failed) }
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) =
        SetFragmentImportBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        b.top.back.setOnClickListener { Nav.back(this) }
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Import")
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "Import")
        b.top.titles(R.string.set_imp_eyebrow, R.string.set_imp_title)
        b.tabImport.setOnClickListener { openTab(false) }
        b.tabExport.setOnClickListener { openTab(true) }
        b.opt0.root.setOnClickListener { vm.pick(0) }
        b.opt1.root.setOnClickListener { vm.pick(1) }
        b.cta.setOnClickListener { start() }
        vm.load()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { vm.state.collect(::render) }
        }
    }

    /** Another tab brings a new native. */
    private fun openTab(export: Boolean) {
        if (vm.state.value.export == export) return
        vm.setTab(export)
        AdSlots.screenNative(viewLifecycleOwner, b.adNative, "Import")
    }

    private fun start() {
        val s = vm.state.value
        val c = requireContext()
        if (s.busy) return
        val needsContacts = s.export || s.pick == 0
        when {
            needsContacts && !Perms.granted(c, Perms.CONTACTS) -> if (!Perms.blocked(c, "import", Perms.P.CONTACTS)) askContacts.launch(Perms.CONTACTS)
            !s.export && s.pick == 0 -> if (s.sim.isEmpty()) toast(R.string.set_imp_sim_none)
                else vm.importSim { added, skipped -> com.contacts.phone.sms.call.blocker.Analytics.action(c, "import_result", "added" to added, "skipped" to skipped); if (isAdded) Toast.makeText(c, getString(R.string.set_imp_done, added, skipped), Toast.LENGTH_LONG).show() }
            !s.export -> pickVcf.orNoApp(arrayOf("text/x-vcard", "text/vcard", "text/directory"))
            s.keys.isEmpty() -> Unit
            s.pick == 0 -> saveVcf.orNoApp("contacts.vcf")
            else -> Intents.open(c, Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/x-vcard").putExtra(Intent.EXTRA_STREAM, vm.vcardUri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null,
            ))
        }
    }

    private fun render(s: ImportUiState) {
        tab(b.tabImport, b.tabImportIcon, b.tabImportLabel, !s.export)
        tab(b.tabExport, b.tabExportIcon, b.tabExportLabel, s.export)

        val file = s.export || s.pick == 1
        b.sourceIcon.setImageResource(if (file) R.drawable.ic_file else R.drawable.ic_sim)
        b.sourceLabel.setText(if (file) R.string.set_imp_file_short else R.string.set_imp_sim)
        b.flow.scaleX = if (s.export) -1f else 1f // export flows from Contacts to the file
        b.heroTitle.text = when {
            s.export -> getString(R.string.set_exp_ready, s.keys.size)
            s.pick == 0 -> getString(R.string.set_imp_ready, s.sim.size)
            else -> getString(R.string.set_imp_file)
        }
        b.heroSub.setText(if (s.export) R.string.set_exp_ready_sub else R.string.set_imp_ready_sub)

        b.section.setText(if (s.export) R.string.set_exp_to else R.string.set_imp_from)
        if (s.export) {
            option(b.opt0, R.drawable.ic_file, getString(R.string.set_exp_save), getString(R.string.set_exp_save_sub), s.pick == 0)
            option(b.opt1, R.drawable.ic_share, getString(R.string.set_exp_share), getString(R.string.set_exp_share_sub), s.pick == 1)
        } else {
            val found = if (s.sim.isEmpty()) getString(R.string.set_imp_sim_none) else getString(R.string.set_imp_sim_found, s.sim.size)
            option(b.opt0, R.drawable.ic_sim, getString(R.string.set_imp_sim), found, s.pick == 0)
            option(b.opt1, R.drawable.ic_file, getString(R.string.set_imp_file), getString(R.string.set_imp_file_sub), s.pick == 1)
        }

        b.ctaIcon.setImageResource(if (s.export) R.drawable.ic_upload else R.drawable.ic_download)
        b.ctaLabel.text = when {
            s.busy && !s.export -> getString(R.string.set_imp_working)
            s.export -> getString(R.string.set_exp_cta, s.keys.size)
            s.pick == 0 -> getString(R.string.set_imp_cta_sim, s.sim.size)
            else -> getString(R.string.set_imp_cta_file)
        }
        b.cta.alpha = if (s.busy) .6f else 1f
        b.cta.isEnabled = !s.busy
    }

    /** Segment: brand gradient + white when selected, transparent + text2 otherwise. */
    private fun tab(box: View, icon: android.widget.ImageView, label: android.widget.TextView, on: Boolean) {
        val col = requireContext().col(if (on) R.color.white else R.color.text2)
        box.painter()?.gradient = if (on) getString(R.string.grad_brand) else null
        icon.imageTintList = ColorStateList.valueOf(col)
        label.setTextColor(col)
        box.isSelected = on
    }

    /** Source card: 2px azure border + soft tile when picked; 1px line border + raised tile otherwise (CSS border adds to the padding). */
    private fun option(o: SetOptionBinding, icon: Int, title: String, sub: String, on: Boolean) {
        val c = requireContext()
        val d = resources.displayMetrics.density
        o.icon.setImageResource(icon)
        o.icon.painter()?.fill = c.col(if (on) R.color.soft else R.color.raised)
        o.icon.imageTintList = ColorStateList.valueOf(c.col(if (on) R.color.on_soft else R.color.text))
        o.title.text = title
        o.sub.text = sub
        o.root.painter()?.apply { stroke = c.col(if (on) R.color.azure else R.color.line); strokeW = (if (on) 2 else 1) * d }
        val bw = if (on) 2 else 1
        o.root.updatePadding(left = ((16 + bw) * d).toInt(), right = ((16 + bw) * d).toInt(), top = ((14 + bw) * d).toInt(), bottom = ((14 + bw) * d).toInt())
        o.radio.set(on)
        o.root.isSelected = on
    }

    /** An import or export may end after the screen was recreated: then there is nothing to show it on. */
    private fun toast(res: Int) { context?.let { Toast.makeText(it, res, Toast.LENGTH_SHORT).show() } }

    /** The system Files app can be missing or switched off. */
    private fun <I> androidx.activity.result.ActivityResultLauncher<I>.orNoApp(input: I) =
        try { launch(input) } catch (_: android.content.ActivityNotFoundException) { toast(R.string.common_no_app) }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
