package com.treelaunch.zalith.ui.fragment

import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.GridLayoutManager
import com.bumptech.glide.Glide
import com.movtery.anim.AnimPlayer
import com.movtery.anim.animations.Animations
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.FragmentSkinManagerBinding
import com.treelaunch.zalith.event.single.AccountUpdateEvent
import com.treelaunch.zalith.feature.accounts.AccountUtils
import com.treelaunch.zalith.feature.accounts.AccountsManager
import com.treelaunch.zalith.feature.background.BackgroundManager
import com.treelaunch.zalith.feature.background.BackgroundType
import com.treelaunch.zalith.feature.skin.CapeLibrary
import com.treelaunch.zalith.feature.skin.SkinDecoder
import com.treelaunch.zalith.feature.skin.SkinLibrary
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.task.Task
import com.treelaunch.zalith.task.TaskExecutors
import com.treelaunch.zalith.ui.dialog.EditTextDialog
import com.treelaunch.zalith.ui.dialog.TipDialog
import com.treelaunch.zalith.ui.subassembly.skin.SkinAdapter
import com.treelaunch.zalith.utils.ZHTools
import com.treelaunch.zalith.utils.file.FileTools
import net.kdt.pojavlaunch.Tools
import net.kdt.pojavlaunch.value.MinecraftAccount
import org.greenrobot.eventbus.EventBus
import java.io.File

/**
 * Lets the user import skins and apply them to an account.
 *
 * The preview is a real 2D rendering of the skin texture, the same model the game shows in
 * the inventory screen, including the second layers such as the hat or the jacket.
 */
class SkinManagerFragment : FragmentWithAnim(R.layout.fragment_skin_manager) {

    companion object {
        const val TAG = "SkinManagerFragment"

        private const val MIME_PNG = "image/png"
    }

    private lateinit var binding: FragmentSkinManagerBinding
    private lateinit var skinAdapter: SkinAdapter

    private var selectedEntry: SkinLibrary.Entry? = null
    private var openDocumentLauncher: ActivityResultLauncher<Array<String>>? = null
    private var capePicker: ActivityResultLauncher<Array<String>>? = null

    /** False as soon as the view is destroyed, so that no task touches a dead view. */
    private var viewAlive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openDocumentLauncher = registerForActivityResult<Array<String>, Uri>(
            ActivityResultContracts.OpenDocument()
        ) { uri -> uri?.let { importSkin(it) } }
        capePicker = registerForActivityResult<Array<String>, Uri>(
            ActivityResultContracts.OpenDocument()
        ) { uri -> uri?.let { importCape(it) } }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentSkinManagerBinding.inflate(inflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewAlive = true
        skinAdapter = SkinAdapter(
            mutableListOf(),
            onSelect = { entry -> selectEntry(entry) },
            onLongClick = { entry -> showSkinActions(entry) }
        )
        setupBackdrop()
        setupList()
        setupActions()
        refreshLibrary()
        selectAppliedSkin()
        loadAppliedCape()
    }

    // --- Setup ------------------------------------------------------------------------

    private fun setupBackdrop() {
        val background = BackgroundManager.getBackgroundImage(BackgroundType.MAIN_MENU)
        if (background == null) {
            binding.skinBackdrop.visibility = View.GONE
            return
        }
        Glide.with(this).load(background).centerCrop().into(binding.skinBackdrop)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            binding.skinBackdrop.alpha = 0.8f
            binding.skinBackdrop.setRenderEffect(
                RenderEffect.createBlurEffect(48f, 48f, Shader.TileMode.CLAMP)
            )
        } else {
            // Without the blur effect the background is dimmed instead, so the cards stay readable.
            binding.skinBackdrop.alpha = 0.35f
        }
    }

    private fun setupList() {
        val spanCount = if (resources.displayMetrics.widthPixels / resources.displayMetrics.density >= 600) 4 else 2
        binding.skinList.layoutManager = GridLayoutManager(requireContext(), spanCount)
        binding.skinList.adapter = skinAdapter
    }

    private fun setupActions() {
        binding.skinBackButton.setOnClickListener {
            parentFragmentManager.popBackStack()
        }
        binding.skinImportButton.setOnClickListener {
            openDocumentLauncher?.launch(arrayOf(MIME_PNG))
        }
        binding.skinApplyButton.setOnClickListener {
            applySelectedSkin()
        }
        // Front / back switch: the cape is only visible from behind.
        binding.skinShowFront.setOnClickListener {
            setPreviewSide(showBack = false)
        }
        binding.skinShowBack.setOnClickListener {
            setPreviewSide(showBack = true)
        }
        binding.capeImportButton.setOnClickListener {
            capePicker?.launch(arrayOf(MIME_PNG))
        }
        binding.capeTitle.setOnClickListener {
            showCapeActions()
        }
        // The front is what the screen opens with.
        setPreviewSide(showBack = false)
    }

    /**
     * Shows one side of the character and marks the matching button as selected.
     *
     * Without the highlight the two buttons look identical, and the user cannot tell which side
     * of the model is on screen.
     */
    private fun setPreviewSide(showBack: Boolean) {
        binding.skinPreview.showBack = showBack
        val active = requireContext().getDrawable(R.drawable.bg_glass_card_selected)
        val inactive = requireContext().getDrawable(R.drawable.bg_glass_pill)
        binding.skinShowFront.background = if (showBack) inactive else active
        binding.skinShowBack.background = if (showBack) active else inactive
    }

    // --- Library ----------------------------------------------------------------------

    private fun refreshLibrary() {
        val entries = SkinLibrary.list()
        skinAdapter.submit(entries)
        binding.skinEmptyView.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        binding.skinList.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Loads the cape applied to the current account and shows it on the back. */
    private fun loadAppliedCape() {
        val account = AccountsManager.currentAccount
        val cape = account?.let { CapeLibrary.capeOf(it) }
        binding.capeTitle.text = cape?.name?.takeIf { it.isNotBlank() }
            ?: getString(R.string.cape_none)

        if (account == null) {
            binding.skinPreview.setCape(null)
            return
        }
        TaskExecutors.getDefault().execute {
            val bitmap = SkinDecoder.decode(CapeLibrary.capeFile(account))
            TaskExecutors.runInUIThread {
                if (!viewAlive) return@runInUIThread
                binding.skinPreview.setCape(bitmap)
            }
        }
    }

    private fun selectAppliedSkin() {
        val account = AccountsManager.currentAccount ?: return
        val applied = SkinLibrary.skinOf(account) ?: return
        selectEntry(applied)
    }

    private fun selectEntry(entry: SkinLibrary.Entry) {
        selectedEntry = entry
        skinAdapter.setSelected(entry.id)
        binding.skinName.text = entry.name
        binding.skinApplyButton.isEnabled = AccountsManager.currentAccount != null

        TaskExecutors.getDefault().execute {
            val bitmap = SkinDecoder.decode(File(SkinLibrary.libraryDir, entry.fileName.orEmpty()))
            TaskExecutors.runInUIThread {
                if (!viewAlive) return@runInUIThread
                if (selectedEntry?.id != entry.id) return@runInUIThread
                binding.skinPreview.setSkin(bitmap)
                binding.skinInfo.text = buildInfo(entry, bitmap)
            }
        }
    }

    private fun buildInfo(entry: SkinLibrary.Entry, bitmap: android.graphics.Bitmap?): String {
        val builder = StringBuilder()
        if (bitmap != null) {
            builder.append("${bitmap.width}×${bitmap.height}")
        }
        if (builder.isNotEmpty()) builder.append("  •  ")
        builder.append(
            if (SkinLibrary.modelOf(entry) == SkinTexture.MODEL_SLIM) {
                getString(R.string.skin_manager_model_slim)
            } else {
                getString(R.string.skin_manager_model_classic)
            }
        )
        val account = AccountsManager.currentAccount
        val appliedTo = entry.accounts().size
        if (appliedTo > 0) {
            if (builder.isNotEmpty()) builder.append("  •  ")
            builder.append(
                if (account != null && account.uniqueUUID in entry.accounts()) {
                    getString(R.string.skin_manager_applied_to_current)
                } else {
                    getString(R.string.skin_manager_applied)
                }
            )
        }
        if (builder.isEmpty()) {
            builder.append(getString(R.string.skin_manager_empty_hint))
        }
        return builder.toString()
    }

    // --- Import -----------------------------------------------------------------------

    private fun importSkin(uri: Uri) {
        val context = requireContext()
        val dialog = ZHTools.showTaskRunningDialog(context)
        Task.runTask {
            val temp = File(context.cacheDir, "skin_import_${System.currentTimeMillis()}.png")
            FileTools.copyFileInBackground(context, uri, temp)
            temp
        }.ended(TaskExecutors.getAndroidUI()) { file ->
            if (file == null || !file.exists()) {
                toast(R.string.skin_manager_import_failed)
                return@ended
            }
            val bitmap = SkinDecoder.decode(file)
            if (bitmap == null || !SkinTexture.isSupportedSkin(bitmap)) {
                toast(R.string.skin_manager_invalid)
                file.delete()
                return@ended
            }
            val displayName = runCatching { Tools.getFileName(context, uri) }
                .getOrNull()
                ?.substringBeforeLast('.')
                ?.takeIf { it.isNotBlank() }
                ?: file.nameWithoutExtension
            val entry = SkinLibrary.importSkin(file, displayName, SkinTexture.MODEL_CLASSIC)
            file.delete()
            if (entry == null) {
                toast(R.string.skin_manager_import_failed)
                return@ended
            }
            refreshLibrary()
            selectEntry(entry)
            toast(R.string.skin_manager_imported)
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            runCatching { dialog.dismiss() }
        }.execute()
    }

    // --- Cape -------------------------------------------------------------------------

    private fun importCape(uri: Uri) {
        val context = requireContext()
        val account = AccountsManager.currentAccount
        if (account == null) {
            toast(R.string.skin_manager_no_account)
            return
        }
        val dialog = ZHTools.showTaskRunningDialog(context)
        Task.runTask {
            val temp = File(context.cacheDir, "cape_import_${System.currentTimeMillis()}.png")
            FileTools.copyFileInBackground(context, uri, temp)
            val bitmap = SkinDecoder.decode(temp)
            if (bitmap == null || !CapeLibrary.isSupportedCape(bitmap)) {
                temp.delete()
                null
            } else {
                val displayName = runCatching { Tools.getFileName(context, uri) }
                    .getOrNull()
                    ?.substringBeforeLast('.')
                    ?.takeIf { it.isNotBlank() }
                    ?: temp.nameWithoutExtension
                val entry = CapeLibrary.importCape(temp, displayName)
                temp.delete()
                if (entry != null && CapeLibrary.applyToAccount(entry, account)) entry else null
            }
        }.ended(TaskExecutors.getAndroidUI()) { entry ->
            if (entry == null) {
                toast(R.string.cape_invalid)
            } else {
                toast(R.string.cape_applied)
                loadAppliedCape()
                setPreviewSide(showBack = true)
            }
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.finallyTask(TaskExecutors.getAndroidUI()) {
            runCatching { dialog.dismiss() }
        }.execute()
    }

    private fun showCapeActions() {
        val account = AccountsManager.currentAccount ?: return
        val cape = CapeLibrary.capeOf(account) ?: return
        val options = arrayOf(
            getString(R.string.cape_remove),
            getString(R.string.skin_manager_delete)
        )
        AlertDialog.Builder(requireContext())
            .setTitle(cape.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        CapeLibrary.removeFromAccount(account)
                        toast(R.string.cape_removed)
                        loadAppliedCape()
                    }
                    1 -> {
                        CapeLibrary.delete(cape)
                        CapeLibrary.removeFromAccount(account)
                        toast(R.string.skin_manager_deleted)
                        loadAppliedCape()
                    }
                }
            }
            .show()
    }

    // --- Apply / reset ----------------------------------------------------------------

    private fun applySelectedSkin() {
        val entry = selectedEntry ?: return
        val account = AccountsManager.currentAccount
        if (account == null) {
            toast(R.string.skin_manager_no_account)
            return
        }

        Task.runTask {
            val applied = SkinLibrary.applyToAccount(entry, account)
            if (applied) {
                account.customSkin = true
                runCatching { account.save() }
            }
            applied
        }.ended(TaskExecutors.getAndroidUI()) { applied ->
            if (applied == true) {
                AccountsManager.reload()
                EventBus.getDefault().post(AccountUpdateEvent())
                toast(R.string.skin_manager_applied)
                refreshLibrary()
                updateInfo()
            } else {
                toast(R.string.skin_manager_apply_failed)
            }
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.execute()
    }

    private fun updateInfo() {
        val entry = selectedEntry ?: return
        TaskExecutors.getDefault().execute {
            val bitmap = SkinDecoder.decode(File(SkinLibrary.libraryDir, entry.fileName.orEmpty()))
            TaskExecutors.runInUIThread {
                if (!viewAlive) return@runInUIThread
                if (selectedEntry?.id != entry.id) return@runInUIThread
                binding.skinInfo.text = buildInfo(entry, bitmap)
            }
        }
    }

    private fun confirmReset(account: MinecraftAccount, entry: SkinLibrary.Entry) {
        TipDialog.Builder(requireContext())
            .setTitle(R.string.skin_manager_reset)
            .setMessage(R.string.skin_manager_reset_message)
            .setWarning()
            .setConfirm(R.string.skin_manager_reset)
            .setConfirmClickListener {
                resetSkin(account, entry)
            }
            .showDialog()
    }

    private fun resetSkin(account: MinecraftAccount, entry: SkinLibrary.Entry) {
        Task.runTask {
            SkinLibrary.detachFromAccount(account.uniqueUUID, entry)
            account.customSkin = false
            runCatching { account.save() }
            // Bring the original skin of the account back.
            if (AccountUtils.isMicrosoftAccount(account)) {
                runCatching { account.updateMicrosoftSkin() }
            }
            true
        }.ended(TaskExecutors.getAndroidUI()) {
            AccountsManager.reload()
            EventBus.getDefault().post(AccountUpdateEvent())
            toast(R.string.skin_manager_reset_done)
            refreshLibrary()
            updateInfo()
        }.onThrowable { e ->
            Tools.showErrorRemote(e)
        }.execute()
    }

    // --- Library item actions ---------------------------------------------------------

    private fun showSkinActions(entry: SkinLibrary.Entry) {
        val account = AccountsManager.currentAccount
        val isApplied = account != null && account.uniqueUUID in entry.accounts()
        val options = if (isApplied) {
            arrayOf(
                getString(R.string.skin_manager_rename),
                getString(R.string.skin_manager_model),
                getString(R.string.skin_manager_reset),
                getString(R.string.skin_manager_delete)
            )
        } else {
            arrayOf(
                getString(R.string.skin_manager_rename),
                getString(R.string.skin_manager_model),
                getString(R.string.skin_manager_delete)
            )
        }
        AlertDialog.Builder(requireContext())
            .setTitle(entry.name)
            .setItems(options) { _, which ->
                val label = options[which]
                when {
                    label == getString(R.string.skin_manager_rename) -> showRenameDialog(entry)
                    label == getString(R.string.skin_manager_model) -> showModelDialog(entry)
                    label == getString(R.string.skin_manager_reset) -> {
                        if (account != null) confirmReset(account, entry)
                    }
                    else -> confirmDelete(entry)
                }
            }
            .show()
    }

    private fun showModelDialog(entry: SkinLibrary.Entry) {
        val models = arrayOf(
            getString(R.string.skin_manager_model_classic),
            getString(R.string.skin_manager_model_slim)
        )
        val current = if (SkinLibrary.modelOf(entry) == SkinTexture.MODEL_SLIM) 1 else 0
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.skin_manager_model)
            .setSingleChoiceItems(models, current) { dialog, which ->
                val model = if (which == 1) SkinTexture.MODEL_SLIM else SkinTexture.MODEL_CLASSIC
                SkinLibrary.setModel(entry, model)
                dialog.dismiss()
                if (selectedEntry?.id == entry.id) updateInfo()
                toast(
                    getString(
                        R.string.skin_manager_model_changed,
                        if (model == SkinTexture.MODEL_SLIM) models[1] else models[0]
                    )
                )
            }
            .show()
    }

    private fun showRenameDialog(entry: SkinLibrary.Entry) {
        EditTextDialog.Builder(requireContext())
            .setTitle(R.string.skin_manager_rename)
            .setEditText(entry.name.orEmpty())
            .setHintText(R.string.skin_manager_name_hint)
            .setConfirmText(R.string.generic_ok)
            .setConfirmListener { editText, _ ->
                val name = editText.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    false
                } else {
                    SkinLibrary.rename(entry, name)
                    refreshLibrary()
                    if (selectedEntry?.id == entry.id) {
                        binding.skinName.text = entry.name
                    }
                    true
                }
            }
            .showDialog()
    }

    private fun confirmDelete(entry: SkinLibrary.Entry) {
        TipDialog.Builder(requireContext())
            .setTitle(R.string.skin_manager_delete)
            .setMessage(R.string.skin_manager_delete_message)
            .setWarning()
            .setConfirm(R.string.skin_manager_delete)
            .setConfirmClickListener {
                SkinLibrary.delete(entry)
                if (selectedEntry?.id == entry.id) {
                    selectedEntry = null
                    skinAdapter.setSelected(null)
                    binding.skinPreview.setSkin(null)
                    binding.skinName.setText(R.string.skin_manager_no_selection)
                    binding.skinInfo.setText(R.string.skin_manager_empty_hint)
                    binding.skinApplyButton.isEnabled = false
                }
                refreshLibrary()
                toast(R.string.skin_manager_deleted)
            }
            .showDialog()
    }

    private fun toast(resId: Int) {
        if (!isAdded) return
        Toast.makeText(requireContext(), resId, Toast.LENGTH_SHORT).show()
    }

    private fun toast(message: String) {
        if (!isAdded) return
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroyView() {
        viewAlive = false
        binding.skinList.adapter = null
        super.onDestroyView()
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.skinPreviewCard, Animations.BounceInDown))
    }

    override fun slideOut(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.skinPreviewCard, Animations.FadeOutUp))
    }
}
