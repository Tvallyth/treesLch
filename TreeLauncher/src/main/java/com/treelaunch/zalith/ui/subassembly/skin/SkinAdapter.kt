package com.treelaunch.zalith.ui.subassembly.skin

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.ItemSkinBinding
import com.treelaunch.zalith.feature.skin.SkinDecoder
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.task.TaskExecutors
import java.io.File

/**
 * Shows the skins of the library in a grid.
 */
class SkinAdapter(
    private val entries: MutableList<SkinLibrary.Entry>,
    private val onSelect: (SkinLibrary.Entry) -> Unit,
    private val onLongClick: (SkinLibrary.Entry) -> Unit
) : RecyclerView.Adapter<SkinAdapter.ViewHolder>() {

    private var selectedId: String? = null

    /**
     * A copy of what each row currently shows.
     *
     * The library renames, re-models and re-applies entries **in place**, so the list it hands
     * over holds the very same objects that were given the last time. Comparing the old list
     * with the new one would then always compare an object with itself, and DiffUtil would
     * report "nothing changed" even though the name or the model did change. Keeping a snapshot
     * of the visible values is what makes the comparison meaningful.
     */
    private val shown = LinkedHashMap<String?, ShownRow>()

    private data class ShownRow(
        val name: String?,
        val addedAt: Long,
        val accounts: List<String>
    )

    private fun snapshot(entry: SkinLibrary.Entry) = ShownRow(
        name = entry.name,
        addedAt = entry.addedAt,
        accounts = entry.appliedTo()
    )

    /** Replaces the content of the list, only the changed rows are refreshed. */
    fun submit(newEntries: List<SkinLibrary.Entry>) {
        val oldEntries = entries.toList()
        val oldShown = LinkedHashMap(shown)

        val newShown = LinkedHashMap<String?, ShownRow>()
        newEntries.forEach { newShown[it.id] = snapshot(it) }

        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldEntries.size
            override fun getNewListSize(): Int = newEntries.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                return oldEntries[oldItemPosition].id == newEntries[newItemPosition].id
            }

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val id = oldEntries[oldItemPosition].id
                return oldShown[id] == newShown[id]
            }
        })

        entries.clear()
        entries.addAll(newEntries)
        shown.clear()
        shown.putAll(newShown)
        diff.dispatchUpdatesTo(this)
    }

    /** Highlights the given skin. */
    fun setSelected(id: String?) {
        if (selectedId == id) return
        val oldIndex = entries.indexOfFirst { it.id == selectedId }
        val newIndex = entries.indexOfFirst { it.id == id }
        selectedId = id
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(ItemSkinBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(entries[position])
    }

    override fun getItemCount(): Int = entries.size

    inner class ViewHolder(private val binding: ItemSkinBinding) : RecyclerView.ViewHolder(binding.root) {

        fun bind(entry: SkinLibrary.Entry) {
            binding.skinItemName.text = entry.name

            val selected = entry.id == selectedId
            binding.skinItemSelected.visibility = if (selected) View.VISIBLE else View.GONE
            binding.root.setBackgroundResource(
                if (selected) R.drawable.bg_glass_card_selected else R.drawable.bg_glass_card
            )

            binding.skinItemPreview.animated = false
            binding.skinItemPreview.tag = entry.id
            binding.skinItemPreview.setSkin(null)

            binding.root.setOnClickListener { onSelect(entry) }
            binding.root.setOnLongClickListener {
                onLongClick(entry)
                true
            }

            // The texture is decoded in the background so that scrolling stays smooth.
            TaskExecutors.getDefault().execute {
                val bitmap = SkinDecoder.decode(File(SkinLibrary.libraryDir, entry.fileName.orEmpty()))
                TaskExecutors.runInUIThread {
                    // The view may have been recycled in the meantime.
                    if (binding.skinItemPreview.tag == entry.id) {
                        binding.skinItemPreview.setSkin(bitmap)
                    }
                }
            }
        }
    }
}
