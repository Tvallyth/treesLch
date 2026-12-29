package com.treelaunch.zalith.ui.fragment.about

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.viewpager2.widget.ViewPager2
import com.treelaunch.zalith.InfoDistributor
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.FragmentAboutInfoPageBinding
import com.treelaunch.zalith.ui.subassembly.about.AboutItemBean
import com.treelaunch.zalith.ui.subassembly.about.AboutRecyclerAdapter

/**
 * About page: what Tree Launcher is, who made it, and where the code lives.
 *
 * Tree Launcher is developed by De Vyc.jq (GitHub: Tvallyth) on top of Zalith Launcher,
 * which itself is based on PojavLauncher. The GitHub and license buttons are shown; the
 * upstream QQ/Discord/sponsor entries stay hidden because they belong to the upstream
 * projects, not to this one.
 */
class AboutInfoPageFragment() : Fragment(R.layout.fragment_about_info_page) {
    private lateinit var binding: FragmentAboutInfoPageBinding
    private val mAboutData: MutableList<AboutItemBean> = ArrayList()
    private var parentPager2: ViewPager2? = null

    constructor(parentPager: ViewPager2) : this() {
        this.parentPager2 = parentPager
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = FragmentAboutInfoPageBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        loadAboutData(requireContext().resources)

        binding.apply {
            title.text = InfoDistributor.APP_NAME
            dec1.text = "Tree Launcher runs Minecraft: Java Edition on Android — quiet, " +
                "fast, and out of your way. Bundled Java runtimes, renderer plugins, " +
                "offline and Microsoft accounts, and skins that follow you into the game, " +
                "wrapped in a monochrome glass interface that disappears the moment the " +
                "game starts."
            dec2.text = "Developed by De Vyc.jq. Tree Launcher is built on Zalith Launcher, " +
                "which is based on PojavLauncher; thanks to both projects and to everyone " +
                "whose libraries make running the Java edition on a phone possible."
            dec3.text = buildString {
                append("Version ")
                append(appVersionName() ?: "—")
                append(" • Licensed under GPL-3.0")
                append("\nCopyright © De Vyc.jq (github.com/Tvallyth)")
                append("\nNot affiliated with Mojang or Microsoft.")
            }

            // GitHub profile of the developer and the GPL-3.0 license text.
            githubButton.visibility = View.VISIBLE
            githubButton.text = "GitHub @Tvallyth"
            githubButton.setOnClickListener { openUrl(GITHUB_URL) }
            aboutAvatar.setOnClickListener { openUrl(GITHUB_URL) }
            aboutDeveloper.setOnClickListener { openUrl(GITHUB_URL) }
            aboutBanner.setOnClickListener { openUrl(REPO_URL) }

            licenseButton.visibility = View.VISIBLE
            licenseButton.setOnClickListener { openUrl(LICENSE_URL) }

            // Upstream community/sponsor entries are not Tree Launcher's; keep them hidden.
            qqGroupButton.visibility = View.GONE
            discordButton.visibility = View.GONE
            sponsor.visibility = View.GONE

            // Credits/contributors card (the layout ships it gone; the data is filled by
            // loadAboutData, so show it again).
            constraintLayout4.visibility = View.VISIBLE

            val aboutAdapter = AboutRecyclerAdapter(this@AboutInfoPageFragment.mAboutData)
            aboutRecycler.apply {
                layoutManager = LinearLayoutManager(requireContext())
                adapter = aboutAdapter
            }
        }
    }

    private fun appVersionName(): String? = runCatching {
        val context = requireContext()
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            // No browser installed; there is nothing useful to fall back to here.
        }
    }

    @SuppressLint("UseCompatLoadingForDrawables")
    private fun loadAboutData(resources: Resources) {
        mAboutData.clear()

        // The app's own icon as the avatar: no extra drawable resources to keep in sync.
        val appIcon: Drawable = runCatching {
            val context = requireContext()
            context.packageManager.getApplicationIcon(context.packageName)
        }.getOrNull() ?: resources.getDrawable(android.R.drawable.sym_def_app_icon, null)

        mAboutData.add(
            aboutItem(
                appIcon,
                "De Vyc.jq",
                "Developer of Tree Launcher — github.com/Tvallyth"
            )
        )
        mAboutData.add(
            aboutItem(
                appIcon,
                "Zalith Launcher",
                "The launcher Tree Launcher is built on — github.com/ZalithLauncher"
            )
        )
        mAboutData.add(
            aboutItem(
                appIcon,
                "PojavLauncher",
                "The original Minecraft: Java Edition launcher for Android — " +
                    "github.com/PojavLauncherTeam"
            )
        )
        mAboutData.add(
            aboutItem(
                appIcon,
                "Tree Launcher source",
                "github.com/Tvallyth/treesLch"
            )
        )
    }

    /**
     * Builds one credits row.
     *
     * NOTE: AboutItemBean is not part of the source copy this patch was made against, so
     * this constructor call is the one place to verify against the full tree before
     * pushing. The shape assumed here — (avatar drawable, name, description) — matches
     * the UseCompatLoadingForDrawables suppression the original loadAboutData carried.
     */
    private fun aboutItem(avatar: Drawable, name: String, description: String): AboutItemBean =
        AboutItemBean(avatar, name, description, null)

    companion object {
        private const val GITHUB_URL = "https://github.com/Tvallyth"
        private const val REPO_URL = "https://github.com/Tvallyth/treesLch"
        private const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"
    }
}
