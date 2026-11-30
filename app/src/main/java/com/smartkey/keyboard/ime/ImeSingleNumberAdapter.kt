package com.smartkey.keyboard.ime

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.smartkey.keyboard.R
import com.smartkey.keyboard.data.prefs.ResolvedKeyboardColors

data class IndexedPhoneNumber(
    val index: Int,
    val zeroBasedIndex: Int,
    val number: String
)

class ImeSingleNumberAdapter(
    private val onPasteSingle: (String) -> Unit,
    private val onDeleteSingle: (IndexedPhoneNumber) -> Unit
) : RecyclerView.Adapter<ImeSingleNumberAdapter.NumberViewHolder>() {

    private var items: List<IndexedPhoneNumber> = emptyList()
    private var themeColors: ResolvedKeyboardColors? = null

    fun submitList(list: List<IndexedPhoneNumber>) {
        items = list
        notifyDataSetChanged()
    }

    fun updateTheme(colors: ResolvedKeyboardColors) {
        themeColors = colors
        notifyDataSetChanged()
    }

    fun getItemAt(position: Int): IndexedPhoneNumber? {
        return if (position in items.indices) items[position] else null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NumberViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ime_single_number, parent, false)
        return NumberViewHolder(view)
    }

    override fun onBindViewHolder(holder: NumberViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class NumberViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val rowRoot: LinearLayout = itemView.findViewById(R.id.ime_single_number_row)
        private val tvIndex: TextView = itemView.findViewById(R.id.tv_single_num_index)
        private val tvValue: TextView = itemView.findViewById(R.id.tv_single_num_value)
        private val btnDelete: ImageButton = itemView.findViewById(R.id.btn_single_num_delete)
        private val btnPaste: TextView = itemView.findViewById(R.id.btn_single_num_paste)

        fun bind(item: IndexedPhoneNumber) {
            val colors = themeColors
            val density = itemView.resources.displayMetrics.density

            if (colors != null) {
                rowRoot.background = GradientDrawable().apply {
                    setColor(colors.keyColor)
                    cornerRadius = 9f * density
                }
                tvIndex.setTextColor(colors.secondaryTextColor)
                tvValue.setTextColor(colors.keyTextColor)
                btnDelete.setColorFilter(android.graphics.Color.parseColor("#F87171"))

                btnPaste.setTextColor(colors.accentTextColor)
                btnPaste.background = GradientDrawable().apply {
                    setColor(colors.accentColor)
                    cornerRadius = 8f * density
                }
            }

            tvIndex.text = "${item.index}."
            tvValue.text = item.number

            btnPaste.setOnClickListener { onPasteSingle(item.number) }
            btnDelete.setOnClickListener { onDeleteSingle(item) }
            rowRoot.setOnClickListener { onPasteSingle(item.number) }
        }
    }
}
