package com.noorstream.iptv.ui

import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.noorstream.iptv.BuildConfig
import com.noorstream.iptv.NoorStreamApp
import com.noorstream.iptv.R
import com.noorstream.iptv.data.AppPrefs
import com.noorstream.iptv.data.db.AppDatabase
import com.noorstream.iptv.databinding.ActivitySettingsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: AppPrefs
    private lateinit var db: AppDatabase

    @OptIn(ExperimentalCoilApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = AppPrefs(this)
        db = AppDatabase(this)

        binding.btnBack.setOnClickListener { finish() }
        binding.tvAbout.text = getString(R.string.about_text, BuildConfig.VERSION_NAME)

        refreshLabels()

        binding.rowLiveFormat.setOnClickListener {
            val labels = arrayOf(getString(R.string.format_hls), getString(R.string.format_ts))
            val values = arrayOf("m3u8", "ts")
            val checked = values.indexOf(prefs.liveStreamFormat).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_live_format)
                .setSingleChoiceItems(labels, checked) { dialog, which ->
                    prefs.liveStreamFormat = values[which]
                    refreshLabels()
                    dialog.dismiss()
                }
                .show()
        }

        binding.rowBuffer.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.buffer_low),
                getString(R.string.buffer_balanced),
                getString(R.string.buffer_high)
            )
            val values = arrayOf("low", "balanced", "high")
            val checked = values.indexOf(prefs.bufferProfile).coerceAtLeast(1)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_buffer)
                .setSingleChoiceItems(labels, checked) { dialog, which ->
                    prefs.bufferProfile = values[which]
                    refreshLabels()
                    dialog.dismiss()
                }
                .show()
        }

        binding.switchHwDecoder.isChecked = prefs.hardwareDecoder
        binding.switchHwDecoder.setOnCheckedChangeListener { _, isChecked ->
            prefs.hardwareDecoder = isChecked
        }

        binding.rowUserAgent.setOnClickListener {
            val input = EditText(this).apply {
                setText(prefs.defaultUserAgent)
                setSingleLine(true)
            }
            val pad = (20 * resources.displayMetrics.density).toInt()
            val container = android.widget.FrameLayout(this).apply {
                setPadding(pad, pad / 2, pad, 0)
                addView(input)
            }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_user_agent)
                .setView(container)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_save) { _, _ ->
                    prefs.defaultUserAgent = input.text?.toString()?.trim().orEmpty()
                    refreshLabels()
                }
                .show()
        }

        binding.rowLanguage.setOnClickListener {
            val labels = arrayOf(
                getString(R.string.lang_system),
                getString(R.string.lang_ar),
                getString(R.string.lang_en)
            )
            val values = arrayOf("system", "ar", "en")
            val checked = values.indexOf(prefs.language).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.setting_language)
                .setSingleChoiceItems(labels, checked) { dialog, which ->
                    val lang = values[which]
                    prefs.language = lang
                    NoorStreamApp.applyAppLocale(lang)
                    dialog.dismiss()
                }
                .show()
        }

        binding.rowClearCache.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) {
                imageLoader.memoryCache?.clear()
                imageLoader.diskCache?.clear()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsActivity, R.string.cache_cleared, Toast.LENGTH_SHORT).show()
                }
            }
        }

        binding.rowClearHistory.setOnClickListener {
            lifecycleScope.launch(Dispatchers.IO) {
                db.clearHistory()
                withContext(Dispatchers.Main) {
                    Toast.makeText(this@SettingsActivity, R.string.history_cleared, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun refreshLabels() {
        binding.tvLiveFormatValue.text =
            if (prefs.liveStreamFormat == "ts") getString(R.string.format_ts)
            else getString(R.string.format_hls)

        binding.tvBufferValue.text = when (prefs.bufferProfile) {
            "low" -> getString(R.string.buffer_low)
            "high" -> getString(R.string.buffer_high)
            else -> getString(R.string.buffer_balanced)
        }

        binding.tvUserAgentValue.text = prefs.defaultUserAgent

        binding.tvLanguageValue.text = when (prefs.language) {
            "ar" -> getString(R.string.lang_ar)
            "en" -> getString(R.string.lang_en)
            else -> getString(R.string.lang_system)
        }
    }
}
