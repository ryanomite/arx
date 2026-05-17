package com.arx.appblocker.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.arx.appblocker.R

class BlockedAppsAdapter(private val items: MutableList<String>) :
    RecyclerView.Adapter<BlockedAppsAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.tv_package_name)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_blocked_app, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.label.text = items[position]
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: MutableList<String>) {
        items.clear()
        items.addAll(newItems.sorted())
        notifyDataSetChanged()
    }
}
