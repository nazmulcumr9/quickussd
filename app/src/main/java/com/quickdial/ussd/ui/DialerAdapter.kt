package com.quickdial.ussd.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.quickdial.ussd.R
import com.quickdial.ussd.databinding.ItemDialerCardBinding
import com.quickdial.ussd.model.DialerProfile
import com.quickdial.ussd.model.DialerType

class DialerAdapter(
    private var items: List<DialerProfile>,
    private var hideDialerCodes: Boolean = false,
    private val onCheckClick: (DialerProfile) -> Unit,
    private val onEditClick: (DialerProfile) -> Unit,
    private val onDeleteClick: (DialerProfile) -> Unit
) : RecyclerView.Adapter<DialerAdapter.DialerViewHolder>() {

    inner class DialerViewHolder(val binding: ItemDialerCardBinding) :
        RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DialerViewHolder {
        val binding = ItemDialerCardBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return DialerViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DialerViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context

        holder.binding.tvSerial.text = "${position + 1}"
        holder.binding.tvName.text = item.name.ifBlank { "Unnamed Dialer" }

        if (hideDialerCodes) {
            holder.binding.tvCode.visibility = View.GONE
        } else {
            holder.binding.tvCode.visibility = View.VISIBLE
            holder.binding.tvCode.text = item.code
        }

        if (item.type == DialerType.MULTI_STEP) {
            holder.binding.tvTypeBadge.text = "REPLY (${item.steps.size})"
            holder.binding.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_amber)
            holder.binding.tvTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
        } else {
            holder.binding.tvTypeBadge.text = "DIRECT"
            holder.binding.tvTypeBadge.setBackgroundResource(R.drawable.bg_pill_emerald)
            holder.binding.tvTypeBadge.setTextColor(ContextCompat.getColor(ctx, R.color.accent_emerald))
        }

        if (item.simSlot in 1..2) {
            holder.binding.tvSimBadge.visibility = View.VISIBLE
            holder.binding.tvSimBadge.text = "SIM ${item.simSlot}"
        } else {
            holder.binding.tvSimBadge.visibility = View.GONE
        }

        holder.binding.tvLastMessage.text =
            item.lastMessage.ifBlank { "Tap Check to dial & save response" }
        holder.binding.tvTimestamp.text = if (item.lastCheckedAt.isBlank()) {
            "Last check: never"
        } else {
            "Last check: ${item.lastCheckedAt}"
        }

        holder.binding.btnCheck.setOnClickListener { onCheckClick(item) }
        holder.binding.btnEdit.setOnClickListener { onEditClick(item) }
        holder.binding.btnDelete.setOnClickListener { onDeleteClick(item) }
    }

    override fun getItemCount(): Int = items.size

    fun updateList(newItems: List<DialerProfile>, hideCodes: Boolean) {
        items = newItems
        hideDialerCodes = hideCodes
        notifyDataSetChanged()
    }
}
