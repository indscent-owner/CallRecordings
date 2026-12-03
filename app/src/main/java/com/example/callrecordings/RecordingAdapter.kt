package com.example.callrecordings

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

class RecordingAdapter(
    private val onPlayClick: (Recording) -> Unit,
    private val onRowClick: (Recording) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private sealed class Row {
        class Header(val title: String) : Row()
        class Item(val rec: Recording, val stripe: Int) : Row()
    }

    private var rows: List<Row> = emptyList()

    // The recording that is loaded in the player (playing or paused) is highlighted.
    private var activePath: String? = null
    private var isPlaying = false

    /** Show these recordings (already sorted newest first), grouped under month headers. */
    fun submit(list: List<Recording>) {
        val out = ArrayList<Row>()
        var lastMonth: String? = null
        var stripe = 0
        for (r in list) {
            if (r.monthTitle != lastMonth) {
                out.add(Row.Header(r.monthTitle))
                lastMonth = r.monthTitle
            }
            out.add(Row.Item(r, stripe % 2))
            stripe++
        }
        rows = out
        notifyDataSetChanged()
    }

    /** Re-draw rows, e.g. after durations have been read in the background. */
    fun refresh() {
        notifyDataSetChanged()
    }

    /** Tell the list which recording is loaded (or none) and whether it is playing. */
    fun setPlayback(path: String?, playing: Boolean) {
        val old = activePath
        activePath = path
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
            is Row.Item -> (holder as ItemHolder).bind(row.rec, row.stripe)
        }
    }

    private class HeaderHolder(v: View) : RecyclerView.ViewHolder(v) {
        val title: TextView = v.findViewById(R.id.header_title)
    }

    private inner class ItemHolder(v: View) : RecyclerView.ViewHolder(v) {
        private val name: TextView = v.findViewById(R.id.name)
        private val date: TextView = v.findViewById(R.id.date)
        private val time: TextView = v.findViewById(R.id.time)
        private val duration: TextView = v.findViewById(R.id.duration)
        private val play: ImageButton = v.findViewById(R.id.play)

        fun bind(rec: Recording, stripe: Int) {
            val selected = rec.file.absolutePath == activePath
            val colorRes = when {
                selected -> R.color.row_active
                stripe == 0 -> R.color.row_a
                else -> R.color.row_b
            }
            itemView.setBackgroundColor(ContextCompat.getColor(itemView.context, colorRes))

            name.text = rec.name
            date.text = rec.dateText
            time.text = rec.timeText
            duration.text = if (rec.durationMs >= 0) formatDuration(rec.durationMs) else "–"

            val showPause = selected && isPlaying
            play.setImageResource(if (showPause) R.drawable.ic_pause else R.drawable.ic_play)
            play.contentDescription = if (showPause) "Pause" else "Play"
            play.setOnClickListener { onPlayClick(rec) }
            itemView.setOnClickListener { onRowClick(rec) }
        }
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1
    }
}
