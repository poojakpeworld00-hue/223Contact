package com.contacts.phone.sms.call.blocker.ui.home

import android.animation.ValueAnimator
import android.os.Bundle
import android.telephony.PhoneNumberUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.animation.doOnEnd
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdSlots
import com.contacts.phone.sms.call.blocker.databinding.HomeFavCardBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFavFrequentBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFavoritesBinding
import com.contacts.phone.sms.call.blocker.databinding.HomeFrequentRowBinding
import com.contacts.phone.sms.call.blocker.di.container
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.Frequent
import com.contacts.phone.sms.call.blocker.domain.model.inOrder
import com.contacts.phone.sms.call.blocker.ui.common.Avatar
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.applySystemBars
import com.contacts.phone.sms.call.blocker.ui.common.appViewModel
import com.contacts.phone.sms.call.blocker.ui.navigation.Nav
import com.contacts.phone.sms.call.blocker.ui.widget.painter
import kotlinx.coroutines.launch

/** HomeFavorites: starred people as tinted cards (Call / Message), Reorder, and Frequently contacted with a star to add. */
class FavoritesFragment : Fragment() {
    private val vm by appViewModel {
        HomeViewModel(it, getContacts, getCallLog, findContact, contactsRepo, callLogRepo, settings, filterCalls, searchContacts, keypadMatch, frequentContacts, numberInfo)
    }
    private var _b: HomeFavoritesBinding? = null
    private val b get() = _b!!
    private val adapter = Adapter()

    /** Reference ScreenNative("HomeFavorites", mid): the grid's first, full-width item while there are favourites. */
    private val adHeader = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = if (favs.isEmpty()) 0 else 1
        override fun onCreateViewHolder(p: ViewGroup, type: Int) = object : RecyclerView.ViewHolder(adRow(p, viewLifecycleOwner, "HomeFavorites", "mid", 6, 5)) {}
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) = Unit
    }
    private var favs: List<Contact> = emptyList()
    private var frequent: List<Frequent> = emptyList()

    /** Reorder: the order the user dragged to, kept by the app (the system has no favourite order). */
    private var order: List<Long> = emptyList()
    private var reordering = false
    private var demo: ValueAnimator? = null

    private val drag = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.START or ItemTouchHelper.END, 0) {
        override fun isLongPressDragEnabled() = reordering
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
            if (vh.bindingAdapter === adapter && vh.bindingAdapterPosition < favs.size) super.getMovementFlags(rv, vh) else 0
        override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            if (from.bindingAdapter !== adapter || to.bindingAdapter !== adapter) return false
            val a = from.bindingAdapterPosition; val z = to.bindingAdapterPosition
            if (a !in favs.indices || z !in favs.indices) return false
            favs = favs.toMutableList().apply { add(z, removeAt(a)) }
            order = favs.map { it.id }
            adapter.notifyItemMoved(a, z)
            return true
        }
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(vh, state)
            if (state == ItemTouchHelper.ACTION_STATE_DRAG) hideHint()
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            if (_b != null && order.isNotEmpty()) rv.post { vm.saveFavOrder(order) } // posted: the list may be mid-layout here
        }
        override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) = Unit
    })

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = HomeFavoritesBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, s: Bundle?) {
        b.root.applySystemBars()
        AdSlots.screenBottom(viewLifecycleOwner, b.adBottom, "HomeFavorites")
        b.favBack.root.setImageResource(R.drawable.ic_arrow_left)
        b.favBack.root.contentDescription = getString(R.string.common_back)
        b.favBack.root.setOnClickListener { Nav.back(this) }
        b.favReorder.setOnClickListener {
            reordering = !reordering
            b.favReorderText.setText(if (reordering) R.string.home_done else R.string.home_reorder)
            if (reordering) hintOnce() else hideHint()
        }
        val grid = GridLayoutManager(requireContext(), 2)
        grid.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = (position - adHeader.itemCount).let { if (it in favs.indices) 1 else 2 }
        }
        b.favList.layoutManager = grid
        b.favList.adapter = ConcatAdapter(adHeader, adapter)
        drag.attachToRecyclerView(b.favList)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect { st ->
                    favs = if (order.isEmpty()) st.favorites else st.favorites.inOrder(order)
                    frequent = st.frequent.filter { f -> st.favorites.none { PhoneNumberUtils.compare(it.number, f.number) } }
                    b.favSub.text = resources.getQuantityString(R.plurals.home_fav_count, favs.size, favs.size)
                    b.favReorder.isVisible = favs.size > 1
                    adapter.notifyDataSetChanged()
                    adHeader.notifyDataSetChanged()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        demo?.cancel()
        _b = null
    }

    /** The first Reorder tap ever: a line on how to drag, and the first two cards trade places and back. */
    private fun hintOnce() {
        val settings = requireContext().container.settings
        if (settings.reorderHinted) return
        settings.reorderHinted = true
        b.favHint.isVisible = true
        b.favList.scrollToPosition(0)
        b.favList.doOnNextLayout { it.post { if (_b != null && b.favHint.isVisible) swapDemo() } }
    }

    private fun swapDemo() {
        fun card(i: Int) = b.favList.findViewHolderForAdapterPosition(adHeader.itemCount + i)?.itemView
        val one = card(0) ?: return
        val two = card(1) ?: return
        fun place(t: Float) { // 0 = at home, 1 = in each other's place
            val lift = (t * 5).coerceAtMost(1f)
            one.scaleX = 1 + .05f * lift; one.scaleY = one.scaleX
            one.translationZ = lift
            one.translationX = (two.left - one.left) * t
            two.translationX = -one.translationX
        }
        demo = ValueAnimator.ofFloat(0f, 1f, 1f, 0f).apply {
            startDelay = 300
            duration = 2000
            addUpdateListener { place(it.animatedValue as Float) }
            doOnEnd { place(0f) } // also after cancel
            start()
        }
    }

    private fun hideHint() {
        demo?.cancel()
        b.favHint.isVisible = false
    }

    private fun bindCard(cb: HomeFavCardBinding, c: Contact) {
        val ctx = requireContext()
        val (bg, fg) = Avatar.tint(ctx, c.name)
        cb.fcCard.painter()?.fill = bg
        cb.fcAvatar.avatar(c.name, c.photo)
        cb.fcName.text = c.name
        cb.fcName.setTextColor(fg)
        cb.fcLabel.text = c.types
        cb.fcLabel.setTextColor(fg)
        cb.fcCard.setOnClickListener { Nav.open(this, "Home", R.id.detail, Nav.detail(c.id)) }
        cb.fcStar.setOnClickListener { vm.toggleFavorite(c) }
        cb.fcCall.contentDescription = getString(R.string.home_call_person, c.name)
        cb.fcCall.setOnClickListener { Intents.call(ctx, c.number) }
        cb.fcMessage.contentDescription = getString(R.string.home_message_person, c.name)
        cb.fcMessage.setOnClickListener { Intents.sms(ctx, c.number) }
    }

    private fun bindFrequent(fb: HomeFavFrequentBinding) {
        val ctx = requireContext()
        fb.root.isVisible = frequent.isNotEmpty()
        fb.freqCard.rows(frequent.size, { i, p -> HomeFrequentRowBinding.inflate(i, p, false) }) { r, i ->
            val f = frequent[i]
            r.frRule.isVisible = i > 0
            r.frAvatar.bind(f.name, photo = f.photo)
            r.frName.text = f.name
            r.frMeta.text = resources.getQuantityString(R.plurals.home_calls_month, f.calls, f.calls)
            r.frStar.contentDescription = getString(R.string.home_add_fav, f.name)
            r.frStar.setOnClickListener { vm.favoriteNumber(f.number) }
            r.frRow.setOnClickListener {
                vm.openNumber(f.number, { id -> Nav.open(this, "Home", R.id.detail, Nav.detail(id)) }, { n -> Intents.call(ctx, n) })
            }
        }
    }

    private class VH(val vb: ViewBinding) : RecyclerView.ViewHolder(vb.root)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun getItemCount() = favs.size + 1
        override fun getItemViewType(position: Int) = if (position < favs.size) 0 else 1
        override fun onCreateViewHolder(p: ViewGroup, type: Int): VH {
            val i = LayoutInflater.from(p.context)
            return VH(if (type == 0) HomeFavCardBinding.inflate(i, p, false) else HomeFavFrequentBinding.inflate(i, p, false))
        }
        override fun onBindViewHolder(h: VH, pos: Int) {
            if (pos < favs.size) bindCard(h.vb as HomeFavCardBinding, favs[pos]) else bindFrequent(h.vb as HomeFavFrequentBinding)
        }
    }
}
