package com.example.callrecordings

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class RecordingAdapter(
    private val onPlayClick: (Recording) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed class Row {
        class Header(val title: String) : Row()
        class Item(val rec: Recording) : Row()
    }

    private var rows: List<Row> = emptyList()
    private var playingPath: String? = null
    private var isPlaying = false

    /** Show these recordings (already sorted newest first), grouped under month headers. */
    fun submit(list: List<Recording>) {
        val out = ArrayList<Row>()
        var lastMonth: String? = null
        for (r in list) {
            if (r.monthTitle != lastMonth) {
                out.add(Row.Header(r.monthTitle))
                lastMonth = r.monthTitle
            }
            out.add(Row.Item(r))
        }
        rows = out
        notifyDataSetChanged()
    }

    /** Re-draw rows, e.g. after durations have been read in the background. */
    fun refresh() {
        notifyDataSetChanged()
    }

    /** Tell the list which recording is playing (or paused) so the button icons match. */
    fun setPlayback(path: String?, playing: Boolean) {
        val old = playingPath
        playingPath = path
        isPlaying = playing
        rows.forEachIndexed { index, row ->
            if (row is Row.Item) {
                val p = row.rec.file.absolutePath
                if (p == old || p == path) notifyItemChanged(index)
            }
        }
    }

    override fun getItemCount() = rows.size

    override fun getItemViewType(position: Int) =
        if (rows[position] is Row.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(inflater.inflate(R.layout.item_header, parent, false))
        } else {
            ItemHolder(inflater.inflate(R.layout.item_recording, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).title.text = row.title
            is Row.Item -> (holder as ItemHolder).bind(row.rec)
        }
    }

    private class HeaderHolder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.header_title)
    }

    private inner class ItemHolder(v: View) : RecyclerView.ViewHolder(v) {
        private val name: TextView = v.findViewById(R.id.name)
        private val info: TextView = v.findViewById(R.id.info)
        private val play: ImageButton = v.findViewById(R.id.play)

        fun bind(rec: Recording) {
            name.text = rec.name
            val dur = if (rec.durationMs >= 0) formatDuration(rec.durationMs) else "–"
            info.text = "${rec.dateText}  •  ${rec.timeText}  •  $dur"
            val active = isPlaying && rec.file.absolutePath == playingPath
            play.setImageResource(if (active) R.drawable.ic_pause else R.drawable.ic_play)
            play.contentDescription = if (active) "Pause" else "Play"
            play.setOnClickListener { onPlayClick(rec) }
        }
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = (ms + 500) / 1000
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1
    }
}
