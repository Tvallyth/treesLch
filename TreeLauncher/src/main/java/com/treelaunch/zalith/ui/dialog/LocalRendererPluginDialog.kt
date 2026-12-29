package com.treelaunch.zalith.ui.dialog

import android.annotation.SuppressLint
import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.ItemLocalRendererViewBinding
import com.treelaunch.zalith.plugins.PluginLoader
import com.treelaunch.zalith.plugins.renderer.LocalRendererPlugin
import com.treelaunch.zalith.plugins.renderer.RendererPluginManager
import org.apache.commons.io.FileUtils

class LocalRendererPluginDialog(
    private val context: Context
) : AbstractSelectDialog(context) {
    override fun initDialog(recyclerView: RecyclerView) {
        setTitleText(R.string.setting_renderer_local_manage)

        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = LocalRendererPluginAdapter {
            this.dismiss()
        }
    }

    private class LocalRendererPluginAdapter(
        private val onNoPlugin: () -> Unit
    ) : RecyclerView.Adapter<LocalRendererPluginAdapter.ViewHolder>() {
        // Local snapshot: the registry rebuild is asynchronous now, so reading it
        // right after a delete would still show the deleted plugin.
        private val plugins = RendererPluginManager.getAllLocalRendererList().toMutableList()
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            return ViewHolder(ItemLocalRendererViewBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            holder.bind(plugins[position], position)
        }

        override fun getItemCount(): Int = plugins.size

        inner class ViewHolder(
            private val binding: ItemLocalRendererViewBinding
        ) : RecyclerView.ViewHolder(binding.root) {
            @SuppressLint("NotifyDataSetChanged")
            fun bind(renderer: LocalRendererPlugin, position: Int) {
                binding.apply {
                    rendererIdentifier.text = renderer.uniqueIdentifier
                    rendererName.text = renderer.displayName
                    rendererId.text = renderer.id

                    delete.setOnClickListener {
                        TipDialog.Builder(binding.root.context)
                            .setTitle(R.string.generic_warning)
                            .setMessage(R.string.setting_renderer_local_delete)
                            .setWarning()
                            .setConfirmClickListener {
                                FileUtils.deleteQuietly(renderer.folderPath)
                                // Async rescan; deleting the folder changes the plugin
                                // signature, so the registry is rebuilt in the background.
                                // Wiping Renderers here would leave it empty until then.
                                PluginLoader.loadAllPlugins(root.context, true)
                                plugins.remove(renderer)
                                if (plugins.isNotEmpty()) {
                                    notifyItemRemoved(position)
                                } else onNoPlugin()
                            }.showDialog()
                    }
                }
            }
        }
    }
}