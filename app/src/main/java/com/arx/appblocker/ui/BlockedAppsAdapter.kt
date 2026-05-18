package com.arx.appblocker.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.arx.appblocker.R

class BlockedAppsAdapter(
    private val items: MutableList<String>,
    private var onRemove: ((String) -> Unit)? = null
) : RecyclerView.Adapter<BlockedAppsAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView  = view.findViewById(R.id.tv_package_name)
        val btnRemove: Button = view.findViewById(R.id.btn_remove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_blocked_app, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val pkg = items[position]
        holder.label.text = pkg
        if (onRemove != null) {
            holder.btnRemove.visibility = View.VISIBLE
            holder.btnRemove.setOnClickListener { onRemove?.invoke(pkg) }
        } else {
            holder.btnRemove.visibility = View.GONE
        }
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: MutableList<String>) {
        items.clear()
        items.addAll(newItems.sorted())
        notifyDataSetChanged()
    }

    /** Call with a non-null callback to show remove buttons, null to hide them. */
    fun setRemoveCallback(callback: ((String) -> Unit)?) {
        onRemove = callback
        notifyDataSetChanged()
    }
}
