package com.smartkey.keyboard.ime

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.smartkey.keyboard.R
import com.smartkey.keyboard.clipboard.PhoneNumberDetector
import com.smartkey.keyboard.data.db.ClipboardEntryEntity
import com.smartkey.keyboard.data.prefs.ResolvedKeyboardColors
import com.smartkey.keyboard.data.repository.ClipboardRepository

class ImeClipboardAdapter(
    private val onPasteClick: (ClipboardEntryEntity) -> Unit,
    private val onPickSingleClick: (ClipboardEntryEntity, List<String>) -> Unit,
    private val onDeleteClick: (ClipboardEntryEntity) -> Unit
) : ListAdapter<ClipboardEntryEntity, ImeClipboardAdapter.ClipViewHolder>(DIFF_CALLBACK) {

    private var themeColors: ResolvedKeyboardColors? = null
    private var currentNowMillis: Long = System.currentTimeMillis()
    private val extractedItemsCache = HashMap<Long, Pair<Int, List<String>>>()

    fun updateTheme(colors: ResolvedKeyboardColors) {
        themeColors = colors
        notifyDataSetChanged()
    }

    fun updateNowMillis(nowMillis: Long) {
        currentNowMillis = nowMillis
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClipViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_ime_clipboard, parent, false)
        return ClipViewHolder(view)
    }

    override fun onBindViewHolder(holder: ClipViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    fun getEntryAt(position: Int): ClipboardEntryEntity? {
        return if (position in 0 until itemCount) getItem(position) else null
    }

    private fun getExtractedContacts(entry: ClipboardEntryEntity): List<String> {
        val contentHash = entry.content.hashCode()
        val cached = extractedItemsCache[entry.id]
        if (cached != null && cached.first == contentHash) {
            return cached.second
        }
        val parsed = PhoneNumberDetector.extractContacts(entry.content)
        extractedItemsCache[entry.id] = contentHash to parsed
        return parsed
    }

    inner class ClipViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val card: LinearLayout = itemView.findViewById(R.id.ime_clip_card)
        private val phoneBadge: ImageView = itemView.findViewById(R.id.iv_ime_phone_badge)
        private val tvContent: TextView = itemView.findViewById(R.id.tv_ime_clip_content)
        private val tvMeta: TextView = itemView.findViewById(R.id.tv_ime_clip_meta)
        private val btnDelete: ImageButton = itemView.findViewById(R.id.btn_ime_delete)
        private val btnPickOne: TextView = itemView.findViewById(R.id.btn_ime_pick_one)
        private val btnPaste: TextView = itemView.findViewById(R.id.btn_ime_paste)

        fun bind(entry: ClipboardEntryEntity) {
            val colors = themeColors
            val density = itemView.resources.displayMetrics.density
            val bulkItems = getExtractedContacts(entry)
            val isSingleWrappedEmail = bulkItems.size == 1 &&
                PhoneNumberDetector.isEmail(bulkItems.first()) &&
                entry.content.trim() != bulkItems.first()
            val canPickSingle = bulkItems.size >= 2 || isSingleWrappedEmail
            val isEmailEntry = PhoneNumberDetector.isEmail(entry.content)

            if (colors != null) {
                card.background = GradientDrawable().apply {
                    setColor(colors.keyColor)
                    cornerRadius = 10f * density
                }
                tvContent.setTextColor(colors.keyTextColor)
                tvMeta.setTextColor(colors.secondaryTextColor)
                phoneBadge.setColorFilter(colors.accentColor)
                btnDelete.setColorFilter(android.graphics.Color.parseColor("#F87171"))

                btnPickOne.setTextColor(colors.keyTextColor)
                btnPickOne.background = GradientDrawable().apply {
                    setColor(colors.specialKeyColor)
                    cornerRadius = 8f * density
                    setStroke((1f * density).toInt(), colors.accentColor)
                }

                btnPaste.setTextColor(colors.accentTextColor)
                btnPaste.background = GradientDrawable().apply {
                    setColor(colors.accentColor)
                    cornerRadius = 8f * density
                }
            }

            phoneBadge.visibility = if (entry.isPhoneNumber || isEmailEntry || bulkItems.isNotEmpty()) {
                View.VISIBLE
            } else {
                View.GONE
            }
            tvContent.text = entry.content

            val remaining = ClipboardRepository.formatRemainingTime(entry, currentNowMillis)
            val metaParts = buildList {
                if (bulkItems.size >= 2) {
                    add(PhoneNumberDetector.formatContactSummary(bulkItems))
                } else if (isEmailEntry || isSingleWrappedEmail) {
                    add("Mail")
                } else if (entry.isPhoneNumber) {
                    add("Phone")
                }
                add(remaining)
                if (entry.pasteCount > 0) add("Pasted ${entry.pasteCount}x")
            }
            tvMeta.text = metaParts.joinToString(" • ")

            btnPickOne.visibility = if (canPickSingle) View.VISIBLE else View.GONE
            btnPaste.text = if (canPickSingle) "Paste All" else "Paste"

            btnPickOne.setOnClickListener { onPickSingleClick(entry, bulkItems) }
            btnPaste.setOnClickListener { onPasteClick(entry) }
            btnDelete.setOnClickListener { onDeleteClick(entry) }
            card.setOnClickListener {
                if (canPickSingle) {
                    onPickSingleClick(entry, bulkItems)
                } else {
                    onPasteClick(entry)
                }
            }
        }
    }

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<ClipboardEntryEntity>() {
            override fun areItemsTheSame(oldItem: ClipboardEntryEntity, newItem: ClipboardEntryEntity): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: ClipboardEntryEntity, newItem: ClipboardEntryEntity): Boolean {
                return oldItem == newItem
            }
        }
    }
}
