package com.arx.appblocker.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.arx.appblocker.R
import com.arx.appblocker.data.UnlockManager.ScheduleWindow

class ScheduleWindowsAdapter(
    private val items: MutableList<ScheduleWindow>,
    private var onRemove: ((Int) -> Unit)?
) : RecyclerView.Adapter<ScheduleWindowsAdapter.VH>() {

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.tv_window_desc)
        val btnRemove: Button = view.findViewById(R.id.btn_remove_window)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_schedule_window, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val window = items[position]
        val start = formatHour(window.startHour)
        val end = formatHour(window.endHour)
        holder.label.text = "${window.day.name.lowercase().replaceFirstChar { it.uppercase() }}: $start – $end"

        if (onRemove != null) {
            holder.btnRemove.visibility = View.VISIBLE
            holder.btnRemove.setOnClickListener { onRemove?.invoke(position) }
        } else {
            holder.btnRemove.visibility = View.GONE
        }
    }

    override fun getItemCount() = items.size

    fun updateList(newItems: MutableList<ScheduleWindow>) {
        items.clear()
        items.addAll(newItems.sortedBy { it.day.value * 100 + it.startHour })
        notifyDataSetChanged()
    }

    fun setRemoveCallback(callback: ((Int) -> Unit)?) {
        onRemove = callback
        notifyDataSetChanged()
    }

    private fun formatHour(hour: Int): String =
        when (hour) {
            0 -> "12am"
            12 -> "12pm"
            in 1..11 -> "${hour}am"
            else -> "${hour - 12}pm"
        }
}
