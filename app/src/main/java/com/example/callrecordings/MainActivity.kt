package com.example.callrecordings

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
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
    private lateinit var columnsView: View

    private var all: List<Recording> = emptyList()
    private var query: String = ""

    // ---- player (one recording at a time) ----
    private var player: MediaPlayer? = null
    private var playingPath: String? = null

    // ---- detail ("spotlight") window ----
    private var detailDialog: Dialog? = null
    private var detailRec: Recording? = null
    private var detailInfo: TextView? = null
    private var detailPlay: ImageButton? = null
    private var detailSeek: SeekBar? = null
    private var detailElapsed: TextView? = null
    private var detailTotal: TextView? = null
    private var dragging = false

    private val ui = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updateDetail()
            ui.postDelayed(this, 250)
        }
    }

    private val worker = Executors.newSingleThreadExecutor()

    @Volatile
    private var loadToken = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById<Toolbar>(R.id.toolbar))

        listView = findViewById(R.id.list)
        emptyView = findViewById(R.id.empty)
        permissionView = findViewById(R.id.permission)
        columnsView = findViewById(R.id.columns)

        adapter = RecordingAdapter({ togglePlay(it) }, { showDetail(it) })
        listView.layoutManager = LinearLayoutManager(this)
        listView.adapter = adapter

        findViewById<Button>(R.id.grant).setOnClickListener { requestAccess() }
    }

    override fun onResume() {
        super.onResume()
        if (hasAccess()) {
            permissionView.visibility = View.GONE
            columnsView.visibility = View.VISIBLE
            load()
        } else {
            permissionView.visibility = View.VISIBLE
            columnsView.visibility = View.GONE
            listView.visibility = View.GONE
            emptyView.visibility = View.GONE
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ui.removeCallbacks(ticker)
        detailDialog?.dismiss()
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

    private fun isCurrent(rec: Recording): Boolean =
        player != null && playingPath == rec.file.absolutePath

    /** Loads a recording into the player (paused, at the start). Returns null if it can't be opened. */
    private fun loadPlayer(rec: Recording): MediaPlayer? {
        releasePlayer()
        val mp = MediaPlayer()
        return try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            mp.setDataSource(rec.file.absolutePath)
            mp.setOnCompletionListener { onFinished(it) }
            mp.setOnErrorListener { _, _, _ ->
                releasePlayer()
                true
            }
            mp.prepare()
            player = mp
            playingPath = rec.file.absolutePath
            adapter.setPlayback(playingPath, false)
            mp
        } catch (e: Exception) {
            try {
                mp.release()
            } catch (e2: Exception) {
                // ignore
            }
            Toast.makeText(this, "Can't play this recording", Toast.LENGTH_SHORT).show()
            null
        }
    }

    private fun onFinished(mp: MediaPlayer) {
        if (mp !== player) return
        try {
            mp.seekTo(0)
        } catch (e: Exception) {
            // ignore
        }
        adapter.setPlayback(playingPath, false)
        updateDetail()
    }

    private fun togglePlay(rec: Recording) {
        val mp = (if (isCurrent(rec)) player else loadPlayer(rec)) ?: return
        if (mp.isPlaying) {
            mp.pause()
            adapter.setPlayback(playingPath, false)
        } else {
            mp.start()
            adapter.setPlayback(playingPath, true)
        }
        updateDetail()
    }

    private fun seekTo(rec: Recording, ms: Int) {
        val mp = (if (isCurrent(rec)) player else loadPlayer(rec)) ?: return
        mp.seekTo(ms)
        updateDetail()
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
        updateDetail()
    }

    // ---------- detail window ----------

    private fun showDetail(rec: Recording) {
        detailDialog?.dismiss()

        val view = layoutInflater.inflate(R.layout.dialog_detail, null)
        view.findViewById<TextView>(R.id.d_name).text = rec.name
        val info = view.findViewById<TextView>(R.id.d_info)
        val play = view.findViewById<ImageButton>(R.id.d_play)
        val seek = view.findViewById<SeekBar>(R.id.d_seek)
        val elapsed = view.findViewById<TextView>(R.id.d_elapsed)
        val total = view.findViewById<TextView>(R.id.d_total)

        play.setOnClickListener { togglePlay(rec) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) elapsed.text = formatDuration(progress.toLong())
            }

            override fun onStartTrackingTouch(sb: SeekBar) {
                dragging = true
            }

            override fun onStopTrackingTouch(sb: SeekBar) {
                dragging = false
                seekTo(rec, sb.progress)
            }
        })

        val dialog = Dialog(this, R.style.DetailDialog)
        dialog.setContentView(view)
        dialog.setOnDismissListener {
            // Only clear if this is still the window on screen (an older one may dismiss late).
            if (detailDialog === dialog) {
                ui.removeCallbacks(ticker)
                detailDialog = null
                detailRec = null
                detailInfo = null
                detailPlay = null
                detailSeek = null
                detailElapsed = null
                detailTotal = null
                dragging = false
            }
        }

        detailDialog = dialog
        detailRec = rec
        detailInfo = info
        detailPlay = play
        detailSeek = seek
        detailElapsed = elapsed
        detailTotal = total
        dragging = false

        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.setDimAmount(0.75f)

        updateDetail()
        ui.removeCallbacks(ticker)
        ui.postDelayed(ticker, 250)
    }

    private fun updateDetail() {
        val rec = detailRec ?: return
        val seek = detailSeek ?: return

        var duration = 0
        var position = 0
        var playing = false
        val mp = if (isCurrent(rec)) player else null
        if (mp != null) {
            try {
                duration = mp.duration
                position = mp.currentPosition
                playing = mp.isPlaying
            } catch (e: IllegalStateException) {
                // player was just released
            }
        }
        if (duration <= 0 && rec.durationMs > 0) duration = rec.durationMs.toInt()

        if (seek.max != duration) seek.max = duration
        if (!dragging) {
            seek.progress = position
            detailElapsed?.text = formatDuration(position.toLong())
        }
        detailTotal?.text = formatDuration(duration.toLong())

        val shown = if (rec.durationMs >= 0) rec.durationMs else duration.toLong()
        val durText = if (shown > 0) formatDuration(shown) else "–"
        detailInfo?.text = "${rec.dateText}  •  ${rec.timeText}  •  $durText"

        detailPlay?.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        detailPlay?.contentDescription = if (playing) "Pause" else "Play"
    }

    private companion object {
        val AUDIO_EXTENSIONS = setOf("m4a", "mp3", "aac", "amr", "3gp", "wav", "ogg")
    }
}
