package com.noorstream.iptv.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.noorstream.iptv.R
import com.noorstream.iptv.data.PlaylistRepository
import com.noorstream.iptv.data.api.XtreamClient
import com.noorstream.iptv.data.model.Playlist
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.databinding.ActivityPlaylistsBinding
import com.noorstream.iptv.databinding.DialogPlaylistFormBinding
import com.noorstream.iptv.ui.adapter.PlaylistAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaylistsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlaylistsBinding
    private lateinit var repo: PlaylistRepository
    private lateinit var adapter: PlaylistAdapter
    private var isSyncing = false

    private val pickM3uFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // Some providers don't support persistable permissions; still works for immediate read
            }
            val displayName = queryFileName(uri).removeSuffix(".m3u8").removeSuffix(".m3u")
                .ifBlank { getString(R.string.type_m3u_file) }
            val pl = Playlist(
                name = displayName,
                type = PlaylistType.M3U_FILE,
                serverUrl = uri.toString()
            )
            saveAndSync(pl, isNew = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlaylistsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = PlaylistRepository(this)
        setupUi()
        loadPlaylists()
    }

    private fun setupUi() {
        binding.btnBack.setOnClickListener { finish() }

        adapter = PlaylistAdapter(
            onOpen = { pl ->
                repo.prefs.activePlaylistId = pl.id
                finish()
            },
            onSync = { pl -> syncPlaylist(pl) },
            onEdit = { pl -> showPlaylistDialog(pl.type, pl) },
            onDelete = { pl -> confirmDelete(pl) }
        )

        binding.rvPlaylists.apply {
            layoutManager = LinearLayoutManager(this@PlaylistsActivity)
            adapter = this@PlaylistsActivity.adapter
        }

        binding.btnAddXtream.setOnClickListener { showPlaylistDialog(PlaylistType.XTREAM, null) }
        binding.btnAddM3uUrl.setOnClickListener { showPlaylistDialog(PlaylistType.M3U_URL, null) }
        binding.btnAddM3uFile.setOnClickListener {
            pickM3uFile.launch(arrayOf("*/*"))
        }
    }

    private fun loadPlaylists() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { repo.db.getAllPlaylists() }
            binding.tvNoPlaylists.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            adapter.submit(list, repo.prefs.activePlaylistId)
        }
    }

    private fun showPlaylistDialog(type: PlaylistType, existing: Playlist?) {
        val form = DialogPlaylistFormBinding.inflate(LayoutInflater.from(this))
        val isXtream = type == PlaylistType.XTREAM
        val isFile = type == PlaylistType.M3U_FILE

        form.tilUrl.visibility = if (isFile) View.GONE else View.VISIBLE
        form.tilUrl.hint = if (isXtream) {
            getString(R.string.field_server_url)
        } else {
            getString(R.string.field_m3u_url)
        }
        form.tilUsername.visibility = if (isXtream) View.VISIBLE else View.GONE
        form.tilPassword.visibility = if (isXtream) View.VISIBLE else View.GONE

        existing?.let {
            form.etName.setText(it.name)
            form.etUrl.setText(it.serverUrl)
            form.etUsername.setText(it.username)
            form.etPassword.setText(it.password)
            form.etUserAgent.setText(it.userAgent)
        }

        val title = when (type) {
            PlaylistType.XTREAM -> getString(R.string.add_xtream)
            PlaylistType.M3U_URL -> getString(R.string.add_m3u_url)
            PlaylistType.M3U_FILE -> getString(R.string.add_m3u_file)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(form.root)
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_save_sync) { _, _ ->
                val name = form.etName.text?.toString()?.trim().orEmpty()
                val rawUrl = if (isFile) existing?.serverUrl.orEmpty() else form.etUrl.text?.toString()?.trim().orEmpty()
                val user = form.etUsername.text?.toString()?.trim().orEmpty()
                val pass = form.etPassword.text?.toString()?.trim().orEmpty()
                val ua = form.etUserAgent.text?.toString()?.trim().orEmpty()

                val invalid = name.isEmpty() ||
                    (!isFile && rawUrl.isEmpty()) ||
                    (isXtream && (user.isEmpty() || pass.isEmpty()))

                if (invalid) {
                    Toast.makeText(this, R.string.field_required, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                val normalizedUrl = if (isXtream) {
                    XtreamClient.normalizeServerUrl(rawUrl)
                } else if (!isFile && !rawUrl.startsWith("http://", true) && !rawUrl.startsWith("https://", true)) {
                    "http://$rawUrl"
                } else {
                    rawUrl
                }

                val pl = (existing ?: Playlist(name = name, type = type, serverUrl = normalizedUrl)).copy(
                    name = name,
                    type = type,
                    serverUrl = normalizedUrl,
                    username = user,
                    password = pass,
                    userAgent = ua
                )
                saveAndSync(pl, isNew = existing == null)
            }
            .show()
    }

    private fun saveAndSync(playlist: Playlist, isNew: Boolean) {
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                if (isNew) {
                    val id = repo.db.insertPlaylist(playlist)
                    repo.prefs.activePlaylistId = id
                    playlist.copy(id = id)
                } else {
                    repo.db.updatePlaylist(playlist)
                    playlist
                }
            }
            loadPlaylists()
            syncPlaylist(saved, closeOnSuccess = isNew)
        }
    }

    private fun syncPlaylist(playlist: Playlist, closeOnSuccess: Boolean = false) {
        if (isSyncing) return
        isSyncing = true
        binding.syncContainer.visibility = View.VISIBLE
        binding.tvSyncStatus.text = getString(R.string.sync_authenticating)

        lifecycleScope.launch {
            try {
                val updated = repo.syncPlaylist(playlist) { status ->
                    lifecycleScope.launch(Dispatchers.Main) {
                        binding.tvSyncStatus.text = status
                    }
                }
                repo.prefs.activePlaylistId = updated.id
                Toast.makeText(
                    this@PlaylistsActivity,
                    getString(
                        R.string.playlist_synced,
                        updated.liveCount,
                        updated.movieCount,
                        updated.seriesCount
                    ),
                    Toast.LENGTH_SHORT
                ).show()
                loadPlaylists()
                if (closeOnSuccess) finish()
            } catch (e: Exception) {
                Toast.makeText(
                    this@PlaylistsActivity,
                    getString(R.string.sync_failed, e.localizedMessage ?: e.javaClass.simpleName),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isSyncing = false
                binding.syncContainer.visibility = View.GONE
            }
        }
    }

    private fun confirmDelete(pl: Playlist) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.confirm_delete_title)
            .setMessage(getString(R.string.confirm_delete_msg, pl.name))
            .setNegativeButton(R.string.btn_cancel, null)
            .setPositiveButton(R.string.btn_delete) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        repo.db.deletePlaylist(pl.id)
                        if (repo.prefs.activePlaylistId == pl.id) {
                            repo.prefs.activePlaylistId =
                                repo.db.getAllPlaylists().firstOrNull()?.id ?: -1L
                        }
                    }
                    loadPlaylists()
                }
            }
            .show()
    }

    private fun queryFileName(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else ""
                }.orEmpty()
        } catch (_: Exception) {
            ""
        }
    }
}
