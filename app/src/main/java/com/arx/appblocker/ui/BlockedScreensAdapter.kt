package com.arx.appblocker.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.arx.appblocker.R
import com.arx.appblocker.data.BlockedScreens

class BlockedScreensAdapter(
    private val items: MutableList<BlockedScreens.ScreenRule>,
    private var onRemove: ((BlockedScreens.ScreenRule) -> Unit)? = null
) : RecyclerView.Adapter<BlockedScreensAdapter.VH>() {

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvLabel: TextView  = v.findViewById(R.id.tv_package_name)
        val btnRemove: Button  = v.findViewById(R.id.btn_remove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_blocked_app, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val rule = items[position]
        holder.tvLabel.text = "${rule.packageName}  ›  \"${rule.titleKeyword}\""
        if (onRemove != null) {
            holder.btnRemove.visibility = View.VISIBLE
            holder.btnRemove.setOnClickListener { onRemove?.invoke(rule) }
        } else {
            holder.btnRemove.visibility = View.GONE
        }
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: List<BlockedScreens.ScreenRule>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    /** Call with a non-null callback to show remove buttons, null to hide them. */
    fun setRemoveCallback(callback: ((BlockedScreens.ScreenRule) -> Unit)?) {
        onRemove = callback
        notifyDataSetChanged()
    }
}
