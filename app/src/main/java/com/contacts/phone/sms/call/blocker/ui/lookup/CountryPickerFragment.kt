package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.telephony.TelephonyManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.setFragmentResult
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.LkxCountryFragmentBinding
import com.contacts.phone.sms.call.blocker.databinding.LkxCountryRowBinding
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.flag
import com.contacts.phone.sms.call.blocker.ui.home.adRow
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** One dial-code choice: "IN", "India", "+91". */
data class Country(val region: String, val name: String, val code: String)

/** Every region libphonenumber can parse, named and sorted in the current language. */
internal fun countries(): List<Country> {
    val util = PhoneNumberUtil.getInstance()
    val lang = Locale.getDefault()
    return util.supportedRegions.map { Country(it, Locale("", it).getDisplayCountry(lang), "+" + util.getCountryCodeForRegion(it)) }
        .sortedWith(compareBy(Collator.getInstance(lang)) { it.name })
}

/** The SIM's region, else the network's, else the phone's locale ("IN"). */
internal fun simRegion(c: Context): String {
    val tm = c.getSystemService(TelephonyManager::class.java)
    return listOfNotNull(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
        .map { it.uppercase() }.firstOrNull { it.length == 2 }.orEmpty()
}

/** The region shown for [code]: the SIM's region when it shares the code (+1 is the US, Canada, …), else the main one. */
internal fun regionFor(code: String, sim: String): String {
    val util = PhoneNumberUtil.getInstance()
    val n = code.removePrefix("+").toIntOrNull() ?: return ""
    return if (util.getCountryCodeForRegion(sim) == n) sim else util.getRegionCodeForCountryCode(n)
}

/**
 * Design "CountryPicker": search, Suggested (selected, SIM, network, locale, then the design's popular codes) and every
 * country A–Z. Returns the pick to [LookupFragment] with the Fragment Result API ([KEY]: [REGION], [CODE]).
 */
class CountryPickerFragment : Fragment() {
    private var _b: LkxCountryFragmentBinding? = null
    private val b get() = _b!!
    private var all: List<Country> = emptyList()
    private lateinit var selected: String

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?) = LkxCountryFragmentBinding.inflate(i, c, false).also { _b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.root.applySystemBars()
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "CountryActivity")
        AdSlots.hideWithKeyboard(b.adBottom)
        val ctx = requireContext()
        selected = arguments?.getString(REGION).orEmpty().ifBlank { regionFor(arguments?.getString(CODE).orEmpty(), simRegion(ctx)) }
        b.back.setOnClickListener { Nav.back(this) }
        val adapter = Adapter(::pick) { adRow(it, viewLifecycleOwner, "CountryActivity", "mid", 16, 6) }
        b.list.layoutManager = LinearLayoutManager(ctx)
        b.list.adapter = adapter
        b.list.addItemDecoration(CardDecoration(ctx, adapter))
        viewLifecycleOwner.lifecycleScope.launch {
            if (all.isEmpty()) all = withContext(Dispatchers.Default) { countries() }
            b.search.doAfterTextChanged { adapter.submitList(items(it?.toString().orEmpty())) }
            adapter.submitList(items(b.search.text?.toString().orEmpty()))
        }
    }

    override fun onDestroyView() { super.onDestroyView(); _b = null }

    private fun items(query: String): List<Item> {
        val q = query.trim().removePrefix("+")
        if (q.isNotEmpty()) {
            val hits = all.filter { it.name.contains(q, true) || it.code.removePrefix("+").startsWith(q) || it.region.equals(q, true) }
            return if (hits.isEmpty()) listOf(Item.Empty(query.trim())) else rows(hits, 0)
        }
        val byRegion = all.associateBy { it.region }
        val sim = requireContext().getSystemService(TelephonyManager::class.java)
        val suggested = (listOf(selected, sim?.simCountryIso.orEmpty(), sim?.networkCountryIso.orEmpty(), Locale.getDefault().country) + POPULAR)
            .map { it.uppercase() }.distinct().mapNotNull(byRegion::get).take(7)
        return listOf(Item.Label(R.string.lkx_suggested)) + rows(suggested, 1) + Item.Ad + Item.Label(R.string.lkx_all_countries) + rows(all, 2)
    }

    private fun rows(list: List<Country>, group: Int) = list.mapIndexed { i, c -> Item.Row(c, group, i == 0, i == list.lastIndex, c.region == selected) }

    private fun pick(c: Country) {
        Analytics.action(requireContext(), "country_pick", "region" to c.region)
        requireContext().getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(b.search.windowToken, 0)
        setFragmentResult(KEY, bundleOf(REGION to c.region, CODE to c.code))
        Nav.back(this)
    }

    internal sealed class Item {
        abstract val id: String
        data class Label(val text: Int) : Item() { override val id get() = "l$text" }
        data class Row(val c: Country, val group: Int, val first: Boolean, val last: Boolean, val on: Boolean) : Item() { override val id get() = "$group${c.region}" }
        /** The native between the suggested and all countries; no height while there is none. */
        object Ad : Item() { override val id get() = "ad" }
        data class Empty(val q: String) : Item() { override val id get() = "e" }
    }

    private class Holder(v: View) : RecyclerView.ViewHolder(v)

    private class Adapter(val onPick: (Country) -> Unit, val ad: (ViewGroup) -> View) : ListAdapter<Item, Holder>(object : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.id == b.id
        override fun areContentsTheSame(a: Item, b: Item) = a == b
    }) {
        override fun getItemViewType(position: Int) = when (getItem(position)) { is Item.Row -> 0; is Item.Label -> 1; is Item.Empty -> 2; is Item.Ad -> 3 }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            if (type == 3) return Holder(ad(parent))
            val inf = LayoutInflater.from(parent.context)
            return if (type == 0) Holder(LkxCountryRowBinding.inflate(inf, parent, false).root.also { it.tag = LkxCountryRowBinding.bind(it) })
            else Holder(inf.inflate(R.layout.lkx_country_label, parent, false))
        }

        override fun onBindViewHolder(h: Holder, position: Int) {
            val ctx = h.itemView.context
            when (val it = getItem(position)) {
                is Item.Label -> (h.itemView as TextView).setText(it.text)
                is Item.Empty -> (h.itemView as TextView).apply {
                    text = ctx.getString(R.string.lkx_no_match, it.q)
                    isAllCaps = false
                    textAlignment = View.TEXT_ALIGNMENT_CENTER
                    setPadding(paddingLeft, (24 * resources.displayMetrics.density).toInt(), paddingRight, paddingBottom)
                }
                is Item.Ad -> Unit
                is Item.Row -> (h.itemView.tag as LkxCountryRowBinding).bind(it)
            }
        }

        private fun LkxCountryRowBinding.bind(it: Item.Row) {
            val ctx = root.context
            fun col(id: Int) = ContextCompat.getColor(ctx, id)
            val d = ctx.resources.displayMetrics.density
            // The selected row's soft fill follows the card's 20dp corners (19 inside its 1dp border).
            val r = 19 * d
            row.painter()?.apply {
                radii = floatArrayOf(if (it.first) r else 0f, if (it.first) r else 0f, if (it.last) r else 0f, if (it.last) r else 0f)
                fill = if (it.on) col(R.color.soft) else 0
            }
            flag.text = flag(it.c.region)
            name.text = it.c.name
            name.typeface = ResourcesCompat.getFont(ctx, if (it.on) R.font.inter_bold else R.font.inter_medium)
            name.setTextColor(col(if (it.on) R.color.on_soft else R.color.text))
            code.text = it.c.code
            code.setTextColor(col(if (it.on) R.color.on_soft else R.color.text2))
            check.isVisible = it.on
            divider.isVisible = !it.last
            root.contentDescription = listOfNotNull(it.c.name, it.c.code, if (it.on) ctx.getString(R.string.lkx_selected_cd) else null).joinToString(", ")
            row.setOnClickListener { _ -> onPick(it.c) }
        }
    }

    /** Draws each group's card (r20, surface, 1dp line border) behind its rows, and the 1dp border space around them. */
    private class CardDecoration(ctx: Context, val adapter: Adapter) : RecyclerView.ItemDecoration() {
        private val d = ctx.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.surface) }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(ctx, R.color.line); style = Paint.Style.STROKE; strokeWidth = d }
        private val rect = RectF()

        private fun row(p: Int) = adapter.currentList.getOrNull(p) as? Item.Row

        override fun getItemOffsets(out: Rect, v: View, parent: RecyclerView, s: RecyclerView.State) {
            val r = row(parent.getChildAdapterPosition(v)) ?: return
            out.set(0, if (r.first) d.toInt() else 0, 0, if (r.last) d.toInt() else 0)
        }

        override fun onDraw(c: Canvas, parent: RecyclerView, s: RecyclerView.State) {
            var i = 0
            while (i < parent.childCount) {
                val first = parent.getChildAt(i)
                val r = row(parent.getChildAdapterPosition(first))
                if (r == null) { i++; continue }
                var j = i
                while (j + 1 < parent.childCount && row(parent.getChildAdapterPosition(parent.getChildAt(j + 1)))?.group == r.group) j++
                val last = parent.getChildAt(j)
                val lastRow = row(parent.getChildAdapterPosition(last))
                // A group running off screen extends past the edge so its rounded corners stay hidden.
                val top = if (r.first) first.top - d else -40 * d
                val bottom = if (lastRow?.last == true) last.bottom + d else parent.height + 40 * d
                rect.set(16 * d + d / 2, top + d / 2 + first.translationY, parent.width - 16 * d - d / 2, bottom - d / 2 + last.translationY)
                c.drawRoundRect(rect, 20 * d, 20 * d, fill)
                c.drawRoundRect(rect, 20 * d, 20 * d, line)
                i = j + 1
            }
        }
    }

    companion object {
        const val KEY = "lkx_country"
        const val REGION = "region"
        const val CODE = "code"
        /** After the user's own regions, as in the design: UAE, UK, US, Indonesia, Nigeria, Germany. */
        private val POPULAR = listOf("IN", "AE", "GB", "US", "ID", "NG", "DE")
    }
}
