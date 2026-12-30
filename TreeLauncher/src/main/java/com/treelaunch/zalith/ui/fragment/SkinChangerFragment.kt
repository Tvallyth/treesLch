package com.treelaunch.zalith.ui.fragment

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.widget.ImageView
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.movtery.anim.AnimPlayer
import com.movtery.anim.animations.Animations
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.FragmentSkinChangerBinding
import com.treelaunch.zalith.databinding.ItemSkinSimpleBinding
import com.treelaunch.zalith.databinding.ItemCapeSimpleBinding
import com.treelaunch.zalith.event.single.AccountUpdateEvent
import com.treelaunch.zalith.feature.accounts.AccountsManager
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.SkinDecoder
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.feature.skin.Skin3DRenderer
import com.treelaunch.zalith.feature.skin.SkinPreview
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.task.Task
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.ui.dialog.EditTextDialog
import com.treelaunch.zalith.utils.anim.RecyclerViewPerf
import com.treelaunch.zalith.utils.ZHTools
import com.treelaunch.zalith.utils.file.FileTools
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Skin manager screen.
 *
 * The library backend (SkinLibrary, CapeLibrary, LocalSkinServer) is mature; the UI used to be
 * stripped down to plain text rows. This screen brings back a real preview, but deliberately as
 * a small flat Canvas render from cached textures instead of the old live 3D view: it answers
 * "is this the right skin?" without the GPU cost that hurt 4/64 devices.
 *
 * Import/apply/reset still run off the UI thread and list selection only rebinds the affected
 * rows, so a large library stays smooth.
 */
class SkinChangerFragment : FragmentWithAnim(R.layout.fragment_skin_changer) {

    companion object {
        const val TAG = "SkinChangerFragment"
        private const val MIME_PNG = "image/png"
        private const val PAYLOAD_SELECTION = "selection"
        // Render at (or above) display size so the ImageView never upscales pixel art:
        // the preview is shown at 64x128dp and thumbnails at 32x64dp, which is 192x384 /
        // 96x192 physical pixels on an xxhdpi phone.
        private const val PREVIEW_WIDTH = 640
        private const val PREVIEW_HEIGHT = 640
        private const val THUMB_WIDTH = 152
        private const val THUMB_HEIGHT = 304
        // Byte budget for the thumbnail cache (one 96x192 ARGB thumb is 72 KiB, so this
        // holds roughly 56 thumbnails) instead of an entry count that ignores bitmap size.
        private const val THUMB_CACHE_BYTES = 4 * 1024 * 1024
        // Shared silhouettes shown while a render is in flight; never recycled.
        private val previewPlaceholder: Bitmap by lazy {
            SkinPreview.placeholder(PREVIEW_WIDTH, PREVIEW_HEIGHT)
        }
        private val thumbPlaceholder: Bitmap by lazy {
            SkinPreview.placeholder(THUMB_WIDTH, THUMB_HEIGHT)
        }
        // One daemon thread for the whole app. Thumbnails are tiny and cached; a per-row thread
        // made fast scrolling spawn dozens of decoders on low-end devices.
        private val THUMB_EXECUTOR: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "skin-thumbnails").apply { isDaemon = true }
        }
    }

    private var _binding: FragmentSkinChangerBinding? = null
    private val binding get() = _binding!!

    private var selectedId: String? = null
    private var picker: ActivityResultLauncher<Array<String>>? = null
    private var capePicker: ActivityResultLauncher<Array<String>>? = null
    private val capeAdapter = CapeAdapter(onClick = { applyCape(it) }, onDelete = { deleteCape(it) })
    private var viewAlive = false
    // Bumped on every preview request (and on destroy) so a slow render for an earlier
    // selection can never overwrite a newer one, even for the same skin id.
    private var previewGeneration = 0

    private val thumbnails = SkinThumbnails()
    private val adapter = SkinAdapter(
        onClick = { select(it, apply = true) },
        onLongClick = { showActions(it) },
        onDelete = { confirmDelete(it) },
        isSelected = { id -> id != null && id == selectedId },
        thumbnails = thumbnails
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Upload one or many PNGs; every valid skin lands in the library automatically
        // and the last one becomes the selection, no extra steps.
        picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) previewImport(uri)
        }
        capePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importCape(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSkinChangerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewAlive = true
        binding.skinList.layoutManager = GridLayoutManager(requireContext(), 3)
        RecyclerViewPerf.optimize(binding.skinList)
        binding.skinList.adapter = adapter
        binding.capeList.layoutManager = LinearLayoutManager(requireContext())
        binding.capeList.adapter = capeAdapter
        // Parallax: cape cards shrink/fade/shift as they scroll away from the top.
        binding.capeList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                for (i in 0 until rv.childCount) {
                    val child = rv.getChildAt(i)
                    val t = (child.top.toFloat() / rv.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    child.alpha = 1f - 0.35f * t
                    val scale = 1f - 0.06f * t
                    child.scaleX = scale; child.scaleY = scale
                    child.translationX = 10f * t
                }
            }
        })
        binding.skinBackButton.setOnClickListener { parentFragmentManager.popBackStack() }
        binding.skinAddButton.setOnClickListener { picker?.launch(arrayOf(MIME_PNG)) }
        binding.skinAddEmpty.setOnClickListener { picker?.launch(arrayOf(MIME_PNG)) }
        binding.skinAddCorner.setOnClickListener { picker?.launch(arrayOf(MIME_PNG)) }
        binding.capeAddButton.setOnClickListener { capePicker?.launch(arrayOf(MIME_PNG)) }

        refresh()
        selectAppliedSkin()
        // Showcase must never sit empty when the library has skins: select the first
        // entry automatically (upload/import also auto-selects the new skin).
        if (selectedId == null) SkinLibrary.list().firstOrNull()?.let { select(it) }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) binding.skinPreview.start()
    }

    override fun onPause() {
        // Leaving the Skins screen (including launching the game) stops the
        // 3D preview completely: no frames, no thread, nothing in background.
        if (_binding != null) binding.skinPreview.stop()
        super.onPause()
    }

    override fun onDestroyView() {
        if (_binding != null) binding.skinPreview.setSkin(null, null)
        viewAlive = false
        previewGeneration++
        // Queued thumbnail work for this screen is stale now; let it skip itself.
        thumbnails.cancelAll()
        binding.skinList.adapter = null
        binding.capeList.adapter = null
        _binding = null
        super.onDestroyView()
    }

    // --- Data ------------------------------------------------------------------------

    private fun currentAccount(): MinecraftAccount? = AccountsManager.currentAccount

    private fun refresh() {
        if (!viewAlive) return
        val entries = SkinLibrary.list()
        val capes = CapeLibrary.list()
        adapter.submitList(entries)
        capeAdapter.submitList(capes)
        binding.skinEmptyView.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        binding.skinList.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        binding.capeEmptyView.visibility = if (capes.isEmpty()) View.VISIBLE else View.GONE
        binding.capeList.visibility = if (capes.isEmpty()) View.GONE else View.VISIBLE
        binding.skinAddEmpty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        binding.skinAddCorner.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        binding.skinLibraryCount.text = getString(R.string.skin_changer_library_count, entries.size)
        val account = currentAccount()
        val installed = account?.let { SkinLibrary.skinOf(it) }
        binding.skinInstalledText.text = if (installed == null) {
            getString(R.string.skin_changer_no_skin)
        } else {
            val modelLabel = if (SkinLibrary.modelOf(installed) == SkinTexture.MODEL_SLIM)
                getString(R.string.skin_changer_alex) else getString(R.string.skin_changer_steve)
            val capeName = account?.let { CapeLibrary.capeOf(it) }?.name
            listOfNotNull(installed.name?.takeIf { it.isNotBlank() }, modelLabel,
                capeName?.let { "Cape: $it" }).joinToString("\n")
        }
        updateStatus()
        selectedEntry()?.let { updatePreview(it) }
            ?: run { binding.skinPreview.setSkin(null, null); binding.skinPreviewName.text = ""; binding.skinPreviewMeta.text = "" }
    }

    private fun updateStatus() {
        if (!viewAlive) return
        binding.skinStatus.text = getString(
            R.string.skin_changer_counts, SkinLibrary.list().size, CapeLibrary.list().size
        )
    }

    private fun selectAppliedSkin() {
        val account = currentAccount() ?: return
        SkinLibrary.skinOf(account)?.let { select(it) }
    }

    private fun select(entry: SkinLibrary.Entry, apply: Boolean = false) {
        val previousId = selectedId
        selectedId = entry.id
        // Rebind only the two affected rows instead of the whole list.
        if (previousId != null && previousId != entry.id) notifySelectionChanged(previousId)
        notifySelectionChanged(entry.id)
        updateStatus()
        updatePreview(entry)
        if (apply) applyEntry(entry)
    }

    private fun notifySelectionChanged(id: String?) {
        if (id == null) return
        val index = adapter.currentList.indexOfFirst { it.id == id }
        if (index >= 0) adapter.notifyItemChanged(index, PAYLOAD_SELECTION)
    }

    /**
     * Decodes and renders the flat preview off the UI thread. A cancelled/stale result is ignored
     * by checking the selected id again, so fast scrolling or tapping cannot show the wrong skin.
     */
    private fun updatePreview(entry: SkinLibrary.Entry) {
        if (!viewAlive) return
        val generation = ++previewGeneration
        binding.skinPreviewName.text = entry.name.orEmpty()
        val model = SkinLibrary.modelOf(entry)
        val modelLabel = if (model == SkinTexture.MODEL_SLIM) {
            getString(R.string.skin_changer_alex)
        } else {
            getString(R.string.skin_changer_steve)
        }
        val appliedCount = entry.appliedTo().size
        binding.skinPreviewMeta.text = if (appliedCount > 0) {
            "$modelLabel • ${getString(R.string.skin_changer_installed)} $appliedCount"
        } else modelLabel
        // One rotatable 3D model (ely.by style): decode the texture off-thread,
        // then hand it to the interactive view. Drag rotates, idle auto-spins.
        Task.runTask {
            val file = SkinLibrary.fileOf(entry)
            val skinBmp = file?.let { SkinDecoder.decode(it) }
            val capeBmp = currentAccount()?.let { CapeLibrary.capeOf(it) }
                ?.let { CapeLibrary.fileOf(it) }?.let { SkinDecoder.decode(it) }
            Pair(skinBmp, capeBmp)
        }.ended(TaskExecutors.getAndroidUI()) { pair ->
            if (viewAlive && generation == previewGeneration && selectedId == entry.id) {
                binding.skinPreview.setSkin(pair?.first, model, entry.name, pair?.second)
            }
        }.onThrowable { e ->
            Logging.w(TAG, "Could not render the skin preview", e)
        }.execute()
    }

    private fun selectedEntry(): SkinLibrary.Entry? =
        SkinLibrary.list().firstOrNull { it.id == selectedId }

    // --- Actions ----------------------------------------------------------------------

    /** Pick file -> preview Steve/Alex -> Apply/Cancel. Nothing saved before Apply. */
    private fun previewImport(uri: Uri) {
        val context = requireContext()
        Task.runTask {
            val temp = File(context.cacheDir, "skin_import_${System.currentTimeMillis()}.png")
            FileTools.copyFileInBackground(context, uri, temp)
            val bitmap = SkinDecoder.decode(temp)
            val name = runCatching { Tools.getFileName(context, uri) }.getOrNull()
                ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Skin"
            Triple(temp, bitmap, name)
        }.ended(TaskExecutors.getAndroidUI()) { result ->
            val (temp, bitmap, name) = result ?: return@ended
            if (!viewAlive) { temp.delete(); return@ended }
            if (bitmap == null || !SkinTexture.isSupportedSkin(bitmap)) {
                temp.delete(); toast(R.string.skin_changer_import_failed); return@ended
            }
            showImportPreview(temp, bitmap, name)
        }.onThrowable { e -> Tools.showErrorRemote(e) }.execute()
    }

    private fun showImportPreview(temp: File, bitmap: Bitmap, name: String) {
        var model = runCatching { SkinTexture(bitmap).detectedModel() }
            .getOrDefault(SkinTexture.MODEL_CLASSIC)
        val density = resources.displayMetrics.density
        val image = ImageView(requireContext()).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(
                (150 * density).toInt(), (300 * density).toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        fun render() {
            image.setImageBitmap(runCatching {
                Skin3DRenderer.render(bitmap, 300, 600, model, -0.45f, 0.08f)
            }.getOrNull())
        }
        render()
        val dialog = AlertDialog.Builder(requireContext())
            .setTitle(name)
            .setView(image)
            .setNeutralButton(R.string.skin_changer_steve) { _, _ -> }
            .setNegativeButton(R.string.skin_changer_cancel) { _, _ -> temp.delete() }
            .setPositiveButton(R.string.skin_changer_apply) { _, _ -> commitImport(temp, name, model) }
            .setOnCancelListener { temp.delete() }
            .create()
        dialog.setOnShowListener {
            val steve = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            fun label() {
                steve.text = if (model == SkinTexture.MODEL_SLIM)
                    getString(R.string.skin_changer_alex) else getString(R.string.skin_changer_steve)
            }
            label()
            steve.setOnClickListener {
                model = if (model == SkinTexture.MODEL_SLIM)
                    SkinTexture.MODEL_CLASSIC else SkinTexture.MODEL_SLIM
                label(); render()
            }
        }
        dialog.show()
    }

    private fun commitImport(temp: File, name: String, model: String) {
        // Anti-duplicate: same name already in library -> reuse it, never a second card.
        val tempBytes = runCatching { temp.readBytes() }.getOrNull()
        val existing = SkinLibrary.list().firstOrNull {
            it.name?.trim().equals(name.trim(), ignoreCase = true) ||
                (tempBytes != null && SkinLibrary.fileOf(it)?.let { f ->
                    runCatching { f.readBytes().contentEquals(tempBytes) }.getOrDefault(false)
                } == true)
        }
        if (existing != null) {
            temp.delete()
            select(existing, apply = true); refresh()
            toast(R.string.skin_changer_duplicate)
            return
        }
        Task.runTask { SkinLibrary.importSkin(temp, name, model) }
            .ended(TaskExecutors.getAndroidUI()) { entry ->
                temp.delete()
                if (entry == null) toast(R.string.skin_changer_import_failed)
                else { select(entry, apply = true); refresh(); toast(R.string.skin_changer_imported) }
            }.onThrowable { e -> temp.delete(); Tools.showErrorRemote(e) }.execute()
    }

    private fun applyEntry(entry: SkinLibrary.Entry) {
        val account = currentAccount() ?: run { toast(R.string.skin_changer_no_account); return }
        Task.runTask {
            val ok = SkinLibrary.applyToAccount(entry, account)
            if (ok) { account.customSkin = true; runCatching { account.save() } }
            ok
        }.ended(TaskExecutors.getAndroidUI()) { ok ->
            if (ok == true) {
                AccountsManager.reload(); EventBus.getDefault().post(AccountUpdateEvent())
                refresh(); toast(R.string.skin_changer_applied)
            } else toast(R.string.skin_changer_apply_failed)
        }.onThrowable { e -> Tools.showErrorRemote(e) }.execute()
    }

    private fun importCape(uri: Uri) {
        val context = requireContext()
        Task.runTask {
            val temp = File(context.cacheDir, "cape_import_${System.currentTimeMillis()}.png")
            FileTools.copyFileInBackground(context, uri, temp)
            val bitmap = SkinDecoder.decode(temp)
            val name = runCatching { Tools.getFileName(context, uri) }.getOrNull()
                ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Cape"
            val entry = if (bitmap != null && CapeLibrary.isSupportedCape(bitmap))
                CapeLibrary.importCape(temp, name) else null
            temp.delete(); entry
        }.ended(TaskExecutors.getAndroidUI()) { entry ->
            if (entry == null) toast(R.string.skin_changer_cape_failed)
            else { applyCape(entry); toast(R.string.skin_changer_cape_imported) }
        }.onThrowable { e -> Tools.showErrorRemote(e) }.execute()
    }

    private fun applyCape(entry: CapeLibrary.Entry) {
        val account = currentAccount() ?: run { toast(R.string.skin_changer_no_account); refresh(); return }
        Task.runTask { CapeLibrary.applyToAccount(entry, account) }
            .ended(TaskExecutors.getAndroidUI()) { ok ->
                if (ok == true) toast(R.string.skin_changer_cape_applied)
                refresh()
            }.onThrowable { e -> Tools.showErrorRemote(e) }.execute()
    }

    private fun deleteCape(entry: CapeLibrary.Entry) {
        Task.runTask { CapeLibrary.delete(entry); true }
            .ended(TaskExecutors.getAndroidUI()) { refresh() }
            .onThrowable { e -> Tools.showErrorRemote(e) }.execute()
    }

    private fun confirmDelete(entry: SkinLibrary.Entry) {
        AlertDialog.Builder(requireContext())
            .setTitle(entry.name)
            .setMessage(R.string.skin_changer_delete_confirm)
            .setPositiveButton(R.string.skin_changer_delete) { _, _ ->
                Task.runTask {
                        val acc = currentAccount()
                        val wasInstalled = acc != null && SkinLibrary.skinOf(acc)?.id == entry.id
                        SkinLibrary.delete(entry)
                        if (wasInstalled && acc != null) {
                            acc.customSkin = false; runCatching { acc.save() }
                        }
                        true
                    }
                    .ended(TaskExecutors.getAndroidUI()) {
                        if (selectedId == entry.id) selectedId = null
                        refresh()
                    }.onThrowable { e -> Tools.showErrorRemote(e) }.execute()
            }
            .setNegativeButton(R.string.skin_changer_cancel, null)
            .show()
    }

    private fun showActions(entry: SkinLibrary.Entry) {
        val options = arrayOf(
            getString(R.string.skin_changer_rename),
            getString(R.string.skin_changer_delete)
        )
        AlertDialog.Builder(requireContext())
            .setTitle(entry.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showRename(entry)
                    1 -> confirmDelete(entry)
                }
            }
            .show()
    }

    private fun showRename(entry: SkinLibrary.Entry) {
        EditTextDialog.Builder(requireContext())
            .setTitle(R.string.skin_changer_rename)
            .setEditText(entry.name.orEmpty())
            .setAsRequired()
            .setConfirmListener { edit, _ ->
                SkinLibrary.rename(entry, edit.text.toString())
                refresh()
                true
            }
            .showDialog()
    }

    private fun toast(resId: Int) {
        if (!viewAlive) return
        Toast.makeText(requireContext(), resId, Toast.LENGTH_SHORT).show()
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.skinList, Animations.BounceInDown))
    }

    override fun slideOut(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.skinList, Animations.FadeOutUp))
    }

    // --- List -------------------------------------------------------------------------

    private class SkinAdapter(
        private val onClick: (SkinLibrary.Entry) -> Unit,
        private val onLongClick: (SkinLibrary.Entry) -> Unit,
        private val onDelete: (SkinLibrary.Entry) -> Unit,
        private val isSelected: (String?) -> Boolean,
        private val thumbnails: SkinThumbnails
    ) : ListAdapter<SkinLibrary.Entry, SkinAdapter.Row>(Diff) {

        object Diff : DiffUtil.ItemCallback<SkinLibrary.Entry>() {
            override fun areItemsTheSame(a: SkinLibrary.Entry, b: SkinLibrary.Entry) = a.id == b.id
            override fun areContentsTheSame(a: SkinLibrary.Entry, b: SkinLibrary.Entry) =
                a.name == b.name && a.model == b.model &&
                    a.appliedTo().toTypedArray().contentEquals(b.appliedTo().toTypedArray())
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
            val binding = ItemSkinSimpleBinding.inflate(
                LayoutInflater.from(parent.context), parent, false
            )
            return Row(binding)
        }

        override fun onBindViewHolder(holder: Row, position: Int) = holder.bind(getItem(position))

        override fun onBindViewHolder(holder: Row, position: Int, payloads: MutableList<Any>) {
            // Selection changes only rebind one row and only its text/alpha; no image work.
            if (PAYLOAD_SELECTION in payloads) {
                holder.bindSelection()
            } else {
                holder.bind(getItem(position))
            }
        }

        inner class Row(private val binding: ItemSkinSimpleBinding) : RecyclerView.ViewHolder(binding.root) {
            private var entry: SkinLibrary.Entry? = null

            fun bind(value: SkinLibrary.Entry) {
                entry = value
                val context = binding.root.context
                binding.skinItemName.text = value.name.orEmpty()
                binding.skinItemMeta.text = if (SkinLibrary.modelOf(value) == SkinTexture.MODEL_SLIM) {
                    context.getString(R.string.skin_changer_alex)
                } else {
                    context.getString(R.string.skin_changer_steve)
                }
                binding.root.setOnClickListener { onClick(value) }
                binding.root.setOnLongClickListener {
                    onLongClick(value)
                    true
                }
                binding.skinItemDelete.setOnClickListener { onDelete(value) }
                bindSelection()
                thumbnails.load(value, binding.skinItemPreview)
            }

            fun bindSelection() {
                val value = entry ?: return
                val selected = isSelected(value.id)
                binding.skinItemMeta.text = if (SkinLibrary.modelOf(value) == SkinTexture.MODEL_SLIM) {
                    binding.root.context.getString(R.string.skin_changer_alex)
                } else {
                    binding.root.context.getString(R.string.skin_changer_steve)
                }
                binding.root.isSelected = selected
                binding.root.alpha = if (selected) 1f else 0.94f
            }
        }
    }


    private class CapeAdapter(
        private val onClick: (CapeLibrary.Entry) -> Unit,
        private val onDelete: (CapeLibrary.Entry) -> Unit
    ) : ListAdapter<CapeLibrary.Entry, CapeAdapter.Row>(Diff) {
        object Diff : DiffUtil.ItemCallback<CapeLibrary.Entry>() {
            override fun areItemsTheSame(a: CapeLibrary.Entry, b: CapeLibrary.Entry) = a.id == b.id
            override fun areContentsTheSame(a: CapeLibrary.Entry, b: CapeLibrary.Entry) =
                a.name == b.name && a.appliedTo() == b.appliedTo()
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row =
            Row(ItemCapeSimpleBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        override fun onBindViewHolder(holder: Row, position: Int) = holder.bind(getItem(position))
        inner class Row(private val binding: ItemCapeSimpleBinding) :
            RecyclerView.ViewHolder(binding.root) {
            fun bind(value: CapeLibrary.Entry) {
                binding.capeItemName.text = value.name.orEmpty()
                binding.root.isSelected = value.appliedTo().isNotEmpty()
                binding.root.setOnClickListener { onClick(value) }
                binding.capeItemDelete.setOnClickListener { onDelete(value) }
                val file = CapeLibrary.fileOf(value)
                if (file != null) {
                    THUMB_EXECUTOR.execute {
                        val bmp = SkinDecoder.decode(file)
                        val front = bmp?.let {
                            val scale = maxOf(1, it.width / 64)
                            runCatching {
                                Bitmap.createBitmap(it, scale, scale, 10 * scale, 16 * scale)
                            }.getOrNull()
                        }
                        binding.capeItemPreview.post {
                            if (binding.capeItemPreview.isAttachedToWindow)
                                setSharpBitmap(binding.capeItemPreview, front)
                        }
                    }
                }
            }
        }
    }

    /**
     * Cached, off-UI-thread thumbnails for the skin list.
     *
     * Cache keys include the skin file's modification time and length, so replacing a skin
     * file under the same id cannot serve a stale thumbnail. The cache is budgeted in bytes
     * (see [THUMB_CACHE_BYTES]), every load carries a generation token, and queued work
     * whose row has already been recycled (or whose screen is gone) skips rendering instead
     * of piling up behind a fast scroll.
     */
    private class SkinThumbnails {

        /** One load request; identity is the token, so an older request never matches. */
        private class LoadToken(val key: String, val generation: Int)

        private val cache = object : LruCache<String, Bitmap>(THUMB_CACHE_BYTES) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        // Last cache key seen per skin id, so a changed file evicts its old thumbnail
        // instead of leaving it to age out of the cache on its own.
        private val keyById = HashMap<String, String>()

        @Volatile
        private var generation = 0

        /** Invalidates every queued load; in-flight renders finish but are not shown. */
        fun cancelAll() {
            generation++
        }

        fun load(entry: SkinLibrary.Entry, view: ImageView) {
            val key = cacheKey(entry)
            val token = LoadToken(key, generation)
            view.tag = token
            cache.get(key)?.let { setSharpBitmap(view, it); return }
            // Placeholder, not blank and not the recycled row's previous skin.
            setSharpBitmap(view, thumbPlaceholder)
            val model = SkinLibrary.modelOf(entry)
            THUMB_EXECUTOR.execute {
                // Another queued load may have rendered this exact key already.
                cache.get(key)?.let { cached ->
                    postIfCurrent(view, token, cached)
                    return@execute
                }
                // Stale queue entry: the row was recycled, rebound, or the screen is gone.
                // Skip the decode/render entirely instead of working through the backlog.
                if (!isCurrent(view, token)) return@execute
                val thumb = render(entry, model) ?: return@execute
                cache.put(key, thumb)
                postIfCurrent(view, token, thumb)
            }
        }

        private fun isCurrent(view: ImageView, token: LoadToken): Boolean =
            token.generation == generation && view.tag === token

        private fun postIfCurrent(view: ImageView, token: LoadToken, bitmap: Bitmap) {
            view.post {
                if (view.isAttachedToWindow && isCurrent(view, token)) {
                    setSharpBitmap(view, bitmap)
                }
            }
        }

        /**
         * `id@mtime:length` for the skin file. Statting the file here (one syscall pair on
         * bind) is what makes the key trustworthy; a missing file keys as `id@0:0` and
         * simply never caches, because its render returns null.
         */
        private fun cacheKey(entry: SkinLibrary.Entry): String {
            val file = runCatching { SkinLibrary.fileOf(entry) }.getOrNull()
            val key = if (file != null) {
                "${entry.id}@${file.lastModified()}:${file.length()}"
            } else {
                "${entry.id}@0:0"
            }
            synchronized(keyById) {
                val previous = keyById.put(entry.id.toString(), key)
                if (previous != null && previous != key) cache.remove(previous)
            }
            return key
        }

        private fun render(entry: SkinLibrary.Entry, model: String?): Bitmap? {
            val file = SkinLibrary.fileOf(entry) ?: return null
            val source = SkinDecoder.decode(file) ?: return null
            return runCatching {
                Skin3DRenderer.render(source, THUMB_WIDTH, THUMB_HEIGHT, model, -0.45f, 0.08f)
            }.getOrNull()
        }
    }
}

/**
 * Sets [bitmap] on [view] with bitmap filtering and anti-aliasing disabled on the drawable,
 * so any scaling the ImageView still has to do stays nearest-neighbour and the pixel art
 * remains sharp instead of being smoothed.
 */
private fun setSharpBitmap(view: ImageView, bitmap: Bitmap?) {
    view.setImageBitmap(bitmap)
    (view.drawable as? BitmapDrawable)?.paint?.apply {
        isFilterBitmap = false
        isAntiAlias = false
    }
}
