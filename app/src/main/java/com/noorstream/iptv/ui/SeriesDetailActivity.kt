package com.noorstream.iptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.noorstream.iptv.R
import com.noorstream.iptv.data.PlaylistRepository
import com.noorstream.iptv.data.model.Category
import com.noorstream.iptv.data.model.EpisodeItem
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.databinding.ActivitySeriesDetailBinding
import com.noorstream.iptv.databinding.ItemEpisodeBinding
import com.noorstream.iptv.ui.adapter.CategoryAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SeriesDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySeriesDetailBinding
    private lateinit var repo: PlaylistRepository
    private lateinit var seasonAdapter: CategoryAdapter
    private lateinit var episodeAdapter: EpisodeAdapter

    private var playlistId: Long = -1L
    private var seriesId: String = ""
    private var seriesName: String = ""
    private var seriesCover: String = ""
    private var seasonsMap: Map<String, List<EpisodeItem>> = emptyMap()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySeriesDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = PlaylistRepository(this)

        playlistId = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1L)
        seriesId = intent.getStringExtra(EXTRA_SERIES_ID).orEmpty()
        seriesName = intent.getStringExtra(EXTRA_NAME).orEmpty()
        seriesCover = intent.getStringExtra(EXTRA_COVER).orEmpty()

        binding.btnBack.setOnClickListener { finish() }
        binding.tvHeaderTitle.text = seriesName
        binding.tvSeriesTitle.text = seriesName
        binding.tvPlot.text = intent.getStringExtra(EXTRA_PLOT).orEmpty()
        binding.tvMeta.text = listOfNotNull(
            intent.getStringExtra(EXTRA_GENRE)?.takeIf { it.isNotBlank() },
            intent.getStringExtra(EXTRA_RELEASE_DATE)?.takeIf { it.isNotBlank() },
            intent.getStringExtra(EXTRA_RATING)?.takeIf { it.isNotBlank() && it != "0" }?.let { "★ $it" }
        ).joinToString(" · ")

        if (seriesCover.isNotBlank()) {
            binding.ivCover.load(seriesCover) {
                size(240, 360)
                placeholder(R.drawable.ic_series)
                error(R.drawable.ic_series)
            }
        } else {
            binding.ivCover.setImageResource(R.drawable.ic_series)
        }

        seasonAdapter = CategoryAdapter { seasonCat ->
            showSeason(seasonCat.id)
        }
        binding.rvSeasons.apply {
            layoutManager = LinearLayoutManager(this@SeriesDetailActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = seasonAdapter
        }

        episodeAdapter = EpisodeAdapter { episodes, index ->
            val queueItems = episodes.map { ep ->
                StreamItem(
                    playlistId = playlistId,
                    streamId = "ep_${ep.id}",
                    type = StreamType.MOVIE,
                    name = "$seriesName - S${ep.seasonKey}E${ep.episodeNum} ${ep.title}",
                    categoryId = seriesId,
                    categoryName = seriesName,
                    iconUrl = seriesCover,
                    streamUrl = ep.streamUrl,
                    containerExt = ep.containerExt
                )
            }
            PlaybackQueue.setQueue(queueItems, index)
            startActivity(Intent(this, PlayerActivity::class.java))
        }
        binding.rvEpisodes.apply {
            layoutManager = LinearLayoutManager(this@SeriesDetailActivity)
            adapter = episodeAdapter
        }

        loadDetails()
    }

    private fun loadDetails() {
        lifecycleScope.launch {
            val playlist = withContext(Dispatchers.IO) { repo.db.getPlaylist(playlistId) }
            if (playlist == null || playlist.type != PlaylistType.XTREAM) {
                binding.loadingBar.visibility = View.GONE
                binding.tvEmpty.visibility = View.VISIBLE
                binding.tvEmpty.setText(R.string.series_m3u_note)
                return@launch
            }

            try {
                val details = withContext(Dispatchers.IO) {
                    repo.createXtreamClient().fetchSeriesDetails(playlist, seriesId)
                }
                binding.loadingBar.visibility = View.GONE
                if (details.plot.isNotBlank()) binding.tvPlot.text = details.plot
                if (details.cover.isNotBlank() && seriesCover.isBlank()) {
                    seriesCover = details.cover
                    binding.ivCover.load(details.cover) { size(240, 360) }
                }

                seasonsMap = details.seasons
                if (seasonsMap.isEmpty()) {
                    binding.tvEmpty.visibility = View.VISIBLE
                    return@launch
                }

                val cats = seasonsMap.keys.map { key ->
                    Category(
                        id = key,
                        name = getString(R.string.season_label, key),
                        count = seasonsMap[key]?.size ?: 0
                    )
                }
                seasonAdapter.submit(cats, cats.first().id)
                showSeason(cats.first().id)
            } catch (_: Exception) {
                binding.loadingBar.visibility = View.GONE
                binding.tvEmpty.visibility = View.VISIBLE
            }
        }
    }

    private fun showSeason(seasonKey: String) {
        val eps = seasonsMap[seasonKey].orEmpty()
        episodeAdapter.submit(eps)
        binding.tvEmpty.visibility = if (eps.isEmpty()) View.VISIBLE else View.GONE
    }

    private class EpisodeAdapter(
        private val onClick: (List<EpisodeItem>, Int) -> Unit
    ) : RecyclerView.Adapter<EpisodeAdapter.ViewHolder>() {

        private var items: List<EpisodeItem> = emptyList()

        fun submit(list: List<EpisodeItem>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val binding = ItemEpisodeBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return ViewHolder(binding)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(items[position], position)
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(private val binding: ItemEpisodeBinding) :
            RecyclerView.ViewHolder(binding.root) {

            fun bind(ep: EpisodeItem, position: Int) {
                val ctx = binding.root.context
                binding.tvEpTitle.text = ctx.getString(R.string.episode_label, ep.episodeNum, ep.title)
                val meta = listOfNotNull(
                    ep.duration.takeIf { it.isNotBlank() },
                    ep.plot.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
                if (meta.isNotBlank()) {
                    binding.tvEpMeta.visibility = View.VISIBLE
                    binding.tvEpMeta.text = meta
                } else {
                    binding.tvEpMeta.visibility = View.GONE
                }
                binding.root.setOnClickListener {
                    val pos = bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION } ?: position
                    onClick(items, pos)
                }
            }
        }
    }

    companion object {
        const val EXTRA_PLAYLIST_ID = "playlist_id"
        const val EXTRA_SERIES_ID = "series_id"
        const val EXTRA_NAME = "name"
        const val EXTRA_COVER = "cover"
        const val EXTRA_PLOT = "plot"
        const val EXTRA_GENRE = "genre"
        const val EXTRA_RATING = "rating"
        const val EXTRA_RELEASE_DATE = "release_date"
    }
}
