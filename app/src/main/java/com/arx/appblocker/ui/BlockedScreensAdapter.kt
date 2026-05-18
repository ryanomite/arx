package com.arx.appblocker.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.arx.appblocker.R
import com.arx.appblocker.data.BlockedScreens

class BlockedScreensAdapter(
    private val items: MutableList<BlockedScreens.ScreenRule>
) : RecyclerView.Adapter<BlockedScreensAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvLabel: TextView = v.findViewById(R.id.tv_app_label)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_blocked_app, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val rule = items[position]
        holder.tvLabel.text = "${rule.packageName}  ›  \"${rule.titleKeyword}\""
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: List<BlockedScreens.ScreenRule>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }
}
