package com.noorstream.iptv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.noorstream.iptv.R
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.databinding.ItemPlaylistBinding

class PlaylistAdapter(
    private val onOpen: (Playlist) -> Unit,
    private val onSync: (Playlist) -> Unit,
    private val onEdit: (Playlist) -> Unit,
    private val onDelete: (Playlist) -> Unit
) : RecyclerView.Adapter<PlaylistAdapter.ViewHolder>() {

    private var items: List<Playlist> = emptyList()
    private var activeId: Long = -1L

    fun submit(list: List<Playlist>, activeId: Long) {
        items = list
        this.activeId = activeId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPlaylistBinding.inflate(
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

    inner class ViewHolder(private val binding: ItemPlaylistBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(pl: Playlist) {
            val ctx = binding.root.context
            binding.tvName.text = pl.name
            binding.tvTypeBadge.text = when (pl.type) {
                PlaylistType.XTREAM -> ctx.getString(R.string.type_xtream)
                PlaylistType.M3U_URL -> ctx.getString(R.string.type_m3u_url)
                PlaylistType.M3U_FILE -> ctx.getString(R.string.type_m3u_file)
            }
            binding.tvActiveBadge.visibility = if (pl.id == activeId) View.VISIBLE else View.GONE
            binding.tvStats.text = ctx.getString(
                R.string.playlist_stats,
                pl.liveCount,
                pl.movieCount,
                pl.seriesCount
            )

            if (pl.type == PlaylistType.XTREAM && (pl.status.isNotBlank() || pl.expDate.isNotBlank())) {
                binding.tvAccountMeta.visibility = View.VISIBLE
                binding.tvAccountMeta.text = ctx.getString(
                    R.string.account_meta,
                    pl.status.ifBlank { "-" },
                    pl.expDate.ifBlank { "-" }
                )
            } else {
                binding.tvAccountMeta.visibility = View.GONE
            }

            binding.root.setOnClickListener { onOpen(pl) }
            binding.btnOpen.setOnClickListener { onOpen(pl) }
            binding.btnSync.setOnClickListener { onSync(pl) }
            binding.btnEdit.setOnClickListener { onEdit(pl) }
            binding.btnDelete.setOnClickListener { onDelete(pl) }
        }
    }
}
