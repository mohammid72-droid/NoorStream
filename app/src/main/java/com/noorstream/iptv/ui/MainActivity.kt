package com.noorstream.iptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.noorstream.iptv.R
import com.noorstream.iptv.data.PlaylistRepository
import com.noorstream.iptv.data.db.AppDatabase
import com.noorstream.iptv.data.model.Category
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.databinding.ActivityMainBinding
import com.noorstream.iptv.ui.adapter.CategoryAdapter
import com.noorstream.iptv.ui.adapter.StreamAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: PlaylistRepository
    private lateinit var categoryAdapter: CategoryAdapter
    private lateinit var streamAdapter: StreamAdapter

    private var activePlaylist: Playlist? = null
    private var currentTab: Tab = Tab.LIVE
    private var currentCategoryId: String = AppDatabase.CAT_ALL
    private var currentQuery: String = ""
    private var searchJob: Job? = null
    private var isSyncing = false

    private enum class Tab { LIVE, MOVIES, SERIES, FAVORITES }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = PlaylistRepository(this)
        setupLists()
        setupControls()
    }

    override fun onResume() {
        super.onResume()
        loadActivePlaylistAndContent()
    }

    private fun setupLists() {
        categoryAdapter = CategoryAdapter { category ->
            currentCategoryId = category.id
            loadStreams()
        }
        binding.rvCategories.apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = categoryAdapter
            itemAnimator = null
        }

        streamAdapter = StreamAdapter(
            onClick = { item, index -> onStreamClicked(item, index) },
            onFavoriteClick = { item -> toggleFavorite(item) }
        )
        binding.rvStreams.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = streamAdapter
            setHasFixedSize(true)
        }
    }

    private fun setupControls() {
        binding.btnSelectPlaylist.setOnClickListener { openPlaylists() }
        binding.btnPlaylists.setOnClickListener { openPlaylists() }
        binding.btnEmptyAddPlaylist.setOnClickListener { openPlaylists() }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnRefresh.setOnClickListener { syncActivePlaylist() }

        binding.swipeRefresh.setColorSchemeResources(R.color.accent)
        binding.swipeRefresh.setProgressBackgroundColorSchemeResource(R.color.bg_surface_elevated)
        binding.swipeRefresh.setOnRefreshListener { syncActivePlaylist() }

        binding.btnToggleSearch.setOnClickListener {
            if (binding.searchBar.visibility == View.VISIBLE) {
                hideSearch()
            } else {
                binding.searchBar.visibility = View.VISIBLE
                binding.etSearch.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
            }
        }

        binding.btnClearSearch.setOnClickListener {
            if (binding.etSearch.text.isNullOrEmpty()) {
                hideSearch()
            } else {
                binding.etSearch.setText("")
            }
        }

        binding.etSearch.doAfterTextChanged { text ->
            val q = text?.toString().orEmpty()
            if (q == currentQuery) return@doAfterTextChanged
            currentQuery = q
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(200)
                loadStreams()
            }
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            val next = when (item.itemId) {
                R.id.nav_live -> Tab.LIVE
                R.id.nav_movies -> Tab.MOVIES
                R.id.nav_series -> Tab.SERIES
                R.id.nav_favorites -> Tab.FAVORITES
                else -> Tab.LIVE
            }
            if (next != currentTab) {
                currentTab = next
                currentCategoryId = AppDatabase.CAT_ALL
                loadCategoriesAndStreams()
            }
            true
        }
    }

    private fun hideSearch() {
        binding.searchBar.visibility = View.GONE
        binding.etSearch.setText("")
        currentQuery = ""
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
        loadStreams()
    }

    private fun openPlaylists() {
        startActivity(Intent(this, PlaylistsActivity::class.java))
    }

    private fun loadActivePlaylistAndContent() {
        lifecycleScope.launch {
            val playlist = withContext(Dispatchers.IO) {
                val activeId = repo.prefs.activePlaylistId
                repo.db.getPlaylist(activeId) ?: repo.db.getAllPlaylists().firstOrNull()?.also {
                    repo.prefs.activePlaylistId = it.id
                }
            }
            activePlaylist = playlist
            if (playlist == null) {
                binding.tvPlaylistTitle.setText(R.string.app_name)
                binding.tvPlaylistSubtitle.setText(R.string.btn_add_playlist)
                binding.rvCategories.visibility = View.GONE
                binding.swipeRefresh.visibility = View.GONE
                binding.emptyState.visibility = View.VISIBLE
                binding.tvEmptyTitle.setText(R.string.no_playlist_title)
                binding.tvEmptySubtitle.setText(R.string.no_playlist_subtitle)
                binding.btnEmptyAddPlaylist.visibility = View.VISIBLE
                streamAdapter.submitList(emptyList())
                return@launch
            }

            binding.tvPlaylistTitle.text = playlist.name
            binding.tvPlaylistSubtitle.text = getString(
                R.string.playlist_stats,
                playlist.liveCount,
                playlist.movieCount,
                playlist.seriesCount
            )
            binding.swipeRefresh.visibility = View.VISIBLE
            loadCategoriesAndStreams()
        }
    }

    private fun loadCategoriesAndStreams() {
        val pl = activePlaylist ?: return
        if (currentTab == Tab.FAVORITES) {
            binding.rvCategories.visibility = View.GONE
            loadStreams()
            return
        }

        val type = tabToStreamType(currentTab)
        lifecycleScope.launch {
            val categories = withContext(Dispatchers.IO) {
                val dbCats = repo.db.getCategories(pl.id, type)
                buildList {
                    add(Category(AppDatabase.CAT_ALL, getString(R.string.cat_all)))
                    add(Category(AppDatabase.CAT_RECENT, getString(R.string.cat_recent)))
                    addAll(dbCats)
                }
            }
            if (categories.none { it.id == currentCategoryId }) {
                currentCategoryId = AppDatabase.CAT_ALL
            }
            binding.rvCategories.visibility = if (categories.size > 2) View.VISIBLE else View.GONE
            categoryAdapter.submit(categories, currentCategoryId)
            loadStreams()
        }
    }

    private fun loadStreams() {
        val pl = activePlaylist ?: return
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                if (currentTab == Tab.FAVORITES) {
                    repo.db.getFavoriteStreams(pl.id, currentQuery)
                } else {
                    repo.db.getStreams(
                        playlistId = pl.id,
                        type = tabToStreamType(currentTab),
                        categoryId = currentCategoryId,
                        query = currentQuery
                    )
                }
            }
            streamAdapter.submitList(list)
            if (list.isEmpty()) {
                binding.emptyState.visibility = View.VISIBLE
                binding.btnEmptyAddPlaylist.visibility = View.GONE
                binding.tvEmptyTitle.text = if (currentTab == Tab.FAVORITES) {
                    getString(R.string.nav_favorites)
                } else {
                    pl.name
                }
                binding.tvEmptySubtitle.text = if (currentTab == Tab.FAVORITES) {
                    getString(R.string.empty_favorites)
                } else {
                    getString(R.string.empty_category)
                }
            } else {
                binding.emptyState.visibility = View.GONE
            }
        }
    }

    private fun onStreamClicked(item: StreamItem, index: Int) {
        if (item.type == StreamType.SERIES) {
            val intent = Intent(this, SeriesDetailActivity::class.java).apply {
                putExtra(SeriesDetailActivity.EXTRA_PLAYLIST_ID, item.playlistId)
                putExtra(SeriesDetailActivity.EXTRA_SERIES_ID, item.streamId)
                putExtra(SeriesDetailActivity.EXTRA_NAME, item.name)
                putExtra(SeriesDetailActivity.EXTRA_COVER, item.iconUrl)
                putExtra(SeriesDetailActivity.EXTRA_PLOT, item.plot)
                putExtra(SeriesDetailActivity.EXTRA_GENRE, item.genre)
                putExtra(SeriesDetailActivity.EXTRA_RATING, item.rating)
                putExtra(SeriesDetailActivity.EXTRA_RELEASE_DATE, item.releaseDate)
            }
            startActivity(intent)
        } else {
            val currentList = streamAdapter.currentList
            PlaybackQueue.setQueue(currentList, index)
            val intent = Intent(this, PlayerActivity::class.java)
            startActivity(intent)
        }
    }

    private fun toggleFavorite(item: StreamItem) {
        val newFav = !item.isFavorite
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                repo.db.setFavorite(item.playlistId, item.streamId, item.type, newFav)
            }
            if (currentTab == Tab.FAVORITES && !newFav) {
                loadStreams()
            } else {
                val updated = streamAdapter.currentList.map {
                    if (it.playlistId == item.playlistId && it.streamId == item.streamId && it.type == item.type) {
                        it.copy(isFavorite = newFav)
                    } else it
                }
                streamAdapter.submitList(updated)
            }
        }
    }

    private fun syncActivePlaylist() {
        val pl = activePlaylist
        if (pl == null) {
            binding.swipeRefresh.isRefreshing = false
            openPlaylists()
            return
        }
        if (isSyncing) return
        isSyncing = true
        binding.syncProgressContainer.visibility = View.VISIBLE
        binding.tvSyncStatus.text = getString(R.string.sync_authenticating)

        lifecycleScope.launch {
            try {
                val updated = repo.syncPlaylist(pl) { status ->
                    lifecycleScope.launch(Dispatchers.Main) {
                        binding.tvSyncStatus.text = status
                    }
                }
                activePlaylist = updated
                binding.tvPlaylistSubtitle.text = getString(
                    R.string.playlist_stats,
                    updated.liveCount,
                    updated.movieCount,
                    updated.seriesCount
                )
                Toast.makeText(
                    this@MainActivity,
                    getString(
                        R.string.playlist_synced,
                        updated.liveCount,
                        updated.movieCount,
                        updated.seriesCount
                    ),
                    Toast.LENGTH_SHORT
                ).show()
                loadCategoriesAndStreams()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.sync_failed, e.localizedMessage ?: e.javaClass.simpleName),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isSyncing = false
                binding.syncProgressContainer.visibility = View.GONE
                binding.swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun tabToStreamType(tab: Tab): StreamType = when (tab) {
        Tab.LIVE -> StreamType.LIVE
        Tab.MOVIES -> StreamType.MOVIE
        Tab.SERIES -> StreamType.SERIES
        Tab.FAVORITES -> StreamType.LIVE
    }
}
