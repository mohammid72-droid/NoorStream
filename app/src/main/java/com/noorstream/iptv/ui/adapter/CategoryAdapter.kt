package com.noorstream.iptv.ui.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.noorstream.iptv.R
import com.noorstream.iptv.data.model.Category
import com.noorstream.iptv.databinding.ItemCategoryChipBinding

class CategoryAdapter(
    private val onSelected: (Category) -> Unit
) : RecyclerView.Adapter<CategoryAdapter.ViewHolder>() {

    private var items: List<Category> = emptyList()
    var selectedId: String = ""
        private set

    fun submit(list: List<Category>, selectedId: String) {
        items = list
        this.selectedId = selectedId
        notifyDataSetChanged()
    }

    fun select(id: String) {
        if (selectedId == id) return
        val oldIdx = items.indexOfFirst { it.id == selectedId }
        val newIdx = items.indexOfFirst { it.id == id }
        selectedId = id
        if (oldIdx >= 0) notifyItemChanged(oldIdx)
        if (newIdx >= 0) notifyItemChanged(newIdx)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemCategoryChipBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemCategoryChipBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(cat: Category) {
            val ctx = binding.root.context
            val isSelected = cat.id == selectedId
            binding.tvChip.text = if (cat.count > 0) "${cat.name} (${cat.count})" else cat.name

            if (isSelected) {
                binding.tvChip.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.accent))
                binding.tvChip.setTextColor(ContextCompat.getColor(ctx, R.color.text_on_accent))
            } else {
                binding.tvChip.backgroundTintList = null
                binding.tvChip.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
            }

            binding.tvChip.setOnClickListener {
                select(cat.id)
                onSelected(cat)
            }
        }
    }
}
