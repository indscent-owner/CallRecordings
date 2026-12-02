package com.example.callrecordings

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.Menu
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var adapter: RecordingAdapter
    private lateinit var listView: RecyclerView
    private lateinit var emptyView: TextView
    private lateinit var permissionView: View

    private var all: List<Recording> = emptyList()
    private var query: String = ""

    private var player: MediaPlayer? = null
    private var playingPath: String? = null

    private val worker = Executors.newSingleThreadExecutor()

    @Volatile
    private var loadToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        listView = findViewById(R.id.list)
        emptyView = findViewById(R.id.empty)
        permissionView = findViewById(R.id.permission)

        adapter = RecordingAdapter { togglePlay(it) }
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter

        findViewById<Button>(R.id.grant).setOnClickListener { requestAccess() }
    }

    override fun onResume() {
        super.onResume()
        if (hasAccess()) {
            permissionView.visibility = View.GONE
            load()
        } else {
            permissionView.visibility = View.VISIBLE
            listView.visibility = View.GONE
            emptyView.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releasePlayer()
        worker.shutdownNow()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        val searchView = menu.findItem(R.id.action_search).actionView as SearchView
        searchView.queryHint = "Search name or date"
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?): Boolean {
                searchView.clearFocus()
                return true
            }

            override fun onQueryTextChange(newText: String?): Boolean {
                query = newText ?: ""
                applyFilter()
                return true
            }
        })
        return true
    }

    // ---------- permission ----------

    private fun hasAccess(): Boolean = Environment.isExternalStorageManager()

    private fun requestAccess() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    // ---------- loading ----------

    private fun load() {
        val token = ++loadToken
        val prefs = getSharedPreferences("durations", Context.MODE_PRIVATE)

        worker.execute {
            val dir = File(Environment.getExternalStorageDirectory(), "Recordings/Call")
            val recs = dir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase(Locale.ROOT) in AUDIO_EXTENSIONS }
                .map { Recording.from(it) }
                .sortedByDescending { it.timestamp }
                .toList()

            for (r in recs) r.durationMs = prefs.getLong(r.cacheKey, -1L)

            runOnUiThread {
                if (token == loadToken) {
                    all = recs
                    listView.visibility = View.VISIBLE
                    applyFilter()
                }
            }

            // Read any durations we haven't seen before (cached afterwards)
            var changed = 0
            for (r in recs) {
                if (token != loadToken) return@execute
                if (r.durationMs < 0) {
                    r.durationMs = readDuration(r.file)
                    if (r.durationMs >= 0) {
                        prefs.edit().putLong(r.cacheKey, r.durationMs).apply()
                    }
                    changed++
                    if (changed % 15 == 0) runOnUiThread { adapter.refresh() }
                }
            }
            if (changed > 0) runOnUiThread { adapter.refresh() }
        }
    }

    private fun readDuration(file: File): Long {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: -1L
        } catch (e: Exception) {
            -1L
        } finally {
            try {
                mmr.release()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    private fun applyFilter() {
        val q = query.trim().lowercase(Locale.getDefault())
        val shown = if (q.isEmpty()) all else all.filter { it.searchText.contains(q) }
        adapter.submit(shown)
        supportActionBar?.subtitle = "${shown.size} recordings"
        emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = if (all.isEmpty()) {
            "No recordings found in Recordings/Call"
        } else {
            "No matches"
        }
    }

    // ---------- playback ----------

    private fun togglePlay(rec: Recording) {
        val path = rec.file.absolutePath
        val current = player

        if (current != null && playingPath == path) {
            if (current.isPlaying) {
                current.pause()
                adapter.setPlayback(path, false)
            } else {
                current.start()
                adapter.setPlayback(path, true)
            }
            return
        }

        releasePlayer()
        try {
            val mp = MediaPlayer()
            player = mp // so releasePlayer() cleans it up if anything below fails
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(path)
            mp.setOnCompletionListener { releasePlayer() }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            mp.prepare()
            mp.start()
            playingPath = path
            adapter.setPlayback(path, true)
        } catch (e: Exception) {
            Toast.makeText(this, "Can't play this recording", Toast.LENGTH_SHORT).show()
            releasePlayer()
        }
    }

    private fun releasePlayer() {
        val mp = player
        player = null
        playingPath = null
        if (mp != null) {
            try {
                mp.release()
            } catch (e: Exception) {
                // ignore
            }
        }
        if (::adapter.isInitialized) adapter.setPlayback(null, false)
    }

    private companion object {
        val AUDIO_EXTENSIONS = setOf("m4a", "mp3", "aac", "amr", "3gp", "wav", "ogg")
    }
}
