package com.iconosatuestilo

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AppEntry(
    val pkg: String,
    val label: String,
    val icon: Drawable,
    var custom: Bitmap? = null
)

class AppAdapter(
    private val items: List<AppEntry>,
    private val style: Style,
    private val onPick: (AppEntry) -> Unit,
    private val onClear: (AppEntry) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val orig: ImageView = v.findViewById(R.id.imgOrig)
        val custom: ImageView = v.findViewById(R.id.imgCustom)
        val label: TextView = v.findViewById(R.id.label)
        val clear: ImageButton = v.findViewById(R.id.btnClear)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val e = items[position]
        h.orig.setImageDrawable(e.icon)
        h.label.text = e.label
        val bmp = e.custom
        if (bmp != null) {
            h.custom.setImageBitmap(IconRenderer.render(bmp, 128, style))
            h.clear.visibility = View.VISIBLE
        } else {
            h.custom.setImageResource(android.R.drawable.ic_input_add)
            h.clear.visibility = View.INVISIBLE
        }
        h.itemView.setOnClickListener { onPick(e) }
        h.clear.setOnClickListener { onClear(e) }
    }
}
