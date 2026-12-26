package com.noorstream.iptv.ui.adapter

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noorstream.iptv.R
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.databinding.ItemStreamBinding

class StreamAdapter(
    private val onClick: (StreamItem, Int) -> Unit,
    private val onFavoriteClick: (StreamItem) -> Unit
) : ListAdapter<StreamItem, StreamAdapter.ViewHolder>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemStreamBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    inner class ViewHolder(private val binding: ItemStreamBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: StreamItem, position: Int) {
            val ctx = binding.root.context
            binding.tvName.text = item.name
            binding.tvCategory.text = item.categoryName

            val placeholderRes = when (item.type) {
                StreamType.LIVE -> R.drawable.ic_live_tv
                StreamType.MOVIE -> R.drawable.ic_movie
                StreamType.SERIES -> R.drawable.ic_series
            }

            if (item.iconUrl.isNotBlank()) {
                binding.ivLogo.load(item.iconUrl) {
                    size(112, 112)
                    placeholder(placeholderRes)
                    error(placeholderRes)
                }
            } else {
                binding.ivLogo.setImageResource(placeholderRes)
            }

            when {
                item.rating.isNotBlank() && item.rating != "0" -> {
                    binding.tvBadge.visibility = View.VISIBLE
                    binding.tvBadge.text = "★ ${item.rating}"
                }
                item.containerExt.isNotBlank() && item.type == StreamType.MOVIE -> {
                    binding.tvBadge.visibility = View.VISIBLE
                    binding.tvBadge.text = item.containerExt.uppercase()
                }
                else -> binding.tvBadge.visibility = View.GONE
            }

            val starRes = if (item.isFavorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline
            val starColor = if (item.isFavorite) R.color.favorite_gold else R.color.text_secondary
            binding.btnFavorite.setImageResource(starRes)
            binding.btnFavorite.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, starColor))

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION } ?: position
                onClick(item, pos)
            }
            binding.btnFavorite.setOnClickListener { onFavoriteClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<StreamItem>() {
            override fun areItemsTheSame(oldItem: StreamItem, newItem: StreamItem): Boolean =
                oldItem.playlistId == newItem.playlistId &&
                    oldItem.streamId == newItem.streamId &&
                    oldItem.type == newItem.type

            override fun areContentsTheSame(oldItem: StreamItem, newItem: StreamItem): Boolean =
                oldItem == newItem
        }
    }
}
