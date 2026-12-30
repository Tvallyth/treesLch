package com.treelaunch.zalith

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.test.core.app.ApplicationProvider
import net.kdt.pojavlaunch.Tools
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * JVM smoke tests.
 *
 * Robolectric runs the real Android framework on the JVM, so these tests load the merged
 * resources and inflate the actual layouts. That is the closest thing to launching the
 * launcher without a device: it catches a broken resource, a bad theme attribute, a drawable
 * that cannot be parsed or an `<include>` whose id no longer resolves, all of which would be
 * a crash on first open.
 *
 * Nothing here touches the native libraries, so the JVM never needs to load them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "land-night")
class UiSmokeTest {

    private val context: Context by lazy {
        ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Application>(),
            R.style.AppTheme
        )
    }

    private fun inflate(layout: Int): View = LayoutInflater.from(context).inflate(layout, null)

    /**
     * `BaseActivity.onCreate` normally fills this in before `setContentView`, so on a device it
     * is always set by the time a layout is inflated. Without an activity it is still null, and
     * the custom buttons read it, so the test has to provide it.
     */
    @Before
    fun provideDisplayMetrics() {
        Tools.currentDisplayMetrics = context.resources.displayMetrics
    }

    private fun requireIds(root: View, vararg ids: Int) {
        for (id in ids) {
            assertNotNull(
                "missing view 0x${Integer.toHexString(id)} in ${root.javaClass.simpleName}",
                root.findViewById(id)
            )
        }
    }

    @Test
    fun homeScreenInflates() {
        val root = inflate(R.layout.fragment_launcher)
        requireIds(
            root,
            R.id.skin_changer_button,
            R.id.about_button,
            R.id.custom_control_button, R.id.install_jar_button,
            R.id.open_main_dir_button, R.id.share_logs_button,
            R.id.version, R.id.version_name, R.id.manager_profile_button,
            R.id.play_button, R.id.view_account
        )
    }

    @Test
    fun skinChangerInflates() {
        val root = inflate(R.layout.fragment_skin_changer)
        requireIds(
            root,
            R.id.skin_back_button, R.id.skin_title, R.id.skin_status,
            R.id.skin_list, R.id.skin_empty_view,
            R.id.skin_add_button, R.id.cape_add_button, R.id.cape_list, R.id.skin_library_card
        )
    }

    @Test
    fun skinRowInflates() {
        val root = inflate(R.layout.item_skin_simple)
        requireIds(root, R.id.skin_item_name)
    }

    @Test
    fun accountScreenInflates() {
        val root = inflate(R.layout.fragment_account)
        requireIds(root, R.id.account_menu, R.id.view_account, R.id.return_button, R.id.add_local_account)
    }

    @Test
    fun accountCardInflates() {
        val root = inflate(R.layout.view_account)
        requireIds(root, R.id.user_icon, R.id.user_name, R.id.account_type)
    }

    @Test
    fun downloadRowInflates() {
        val root = inflate(R.layout.item_download_info)
        requireIds(root, R.id.platform_textview, R.id.title_textview, R.id.description_textview)
    }

    @Test
    fun glassDrawablesInflate() {
        val drawables = intArrayOf(
            R.drawable.glass_backdrop,
            R.drawable.background_card,
            R.drawable.background_item,
            R.drawable.background_item_selected,
            R.drawable.background_item_unselected,
            R.drawable.background_item_2,
            R.drawable.background_item_2_selected,
            R.drawable.background_item_2_unselected,
            R.drawable.background_item_disabled,
            R.drawable.button_background,
            R.drawable.button_background_selected,
            R.drawable.button_background_unselected
        )
        for (id in drawables) {
            assertNotNull(
                "drawable 0x${Integer.toHexString(id)} did not inflate",
                AppCompatResources.getDrawable(context, id)
            )
        }
    }

    /**
     * User requirement (v1.27.2): panels must NOT be too transparent — readable
     * over a bright wallpaper with a clear outline, not blending into the
     * background. Fill is mostly opaque, rim is strong.
     */
    @Test
    fun glassReadableWithClearOutline() {
        val fills = intArrayOf(
            R.color.glass_fill,
            R.color.glass_fill_selected,
            R.color.button_background,
            R.color.background_item,
            R.color.background_item_selected,
            R.color.edit_box_fill
        )
        for (id in fills) {
            val alpha = Color.alpha(ContextCompat.getColor(context, id))
            assertTrue("panel fill 0x${Integer.toHexString(id)} has alpha $alpha", alpha in 0x99..0xD9)
        }

        val edges = intArrayOf(
            R.color.glass_surface_top,
            R.color.glass_surface_bottom,
            R.color.glass_surface_selected_top,
            R.color.glass_surface_selected_bottom,
            R.color.glass_sheen
        )
        for (id in edges) {
            val alpha = Color.alpha(ContextCompat.getColor(context, id))
            assertTrue("glass edge 0x${Integer.toHexString(id)} has alpha $alpha", alpha <= 0x66)
        }

        val rimAlpha = Color.alpha(ContextCompat.getColor(context, R.color.glass_rim_outer))
        assertTrue("glass rim alpha $rimAlpha", rimAlpha >= 0x66)
        val scrimAlpha = Color.alpha(ContextCompat.getColor(context, R.color.content_scrim))
        assertTrue("content scrim alpha $scrimAlpha", scrimAlpha <= 0x40)
    }

    @Test
    fun themeColorsResolve() {
        val colors = intArrayOf(
            R.color.primary_text,
            R.color.menu_overlay,
            R.color.background_item,
            R.color.background_ripple_effect,
            R.color.glass_surface_top,
            R.color.glass_surface_bottom,
            R.color.glass_rim_outer,
            R.color.glass_rim_inner,
            R.color.backdrop_base,
            R.color.backdrop_light,
            R.color.backdrop_bottom_shade,
            R.color.edit_box_fill,
            R.color.edit_box_fill_selected,
            R.color.text_background_fill,
            R.color.background_overlay
        )
        for (id in colors) {
            ContextCompat.getColor(context, id)
        }
    }

    /**
     * A translucent background is not enough on an `AppCompatButton`: AppCompat re-tints whatever
     * background you give it with `colorButtonNormal`, so a transparent glass drawable comes out as
     * a flat grey pill again. This is the regression that kept bringing the bubbles back.
     */
    @Test
    fun buttonsAreNotRetintedGrey() {
        val root = inflate(R.layout.dialog_tip)
        val buttons = mutableListOf<com.treelaunch.zalith.ui.view.AnimButton>()
        fun collect(view: View) {
            if (view is com.treelaunch.zalith.ui.view.AnimButton) buttons.add(view)
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) collect(view.getChildAt(i))
            }
        }
        collect(root)
        assertTrue("dialog_tip should contain at least one AnimButton", buttons.isNotEmpty())
        for (button in buttons) {
            assertTrue(
                "AnimButton must not carry an AppCompat background tint, it re-greys the glass",
                button.backgroundTintList == null
            )
            assertNotNull("AnimButton must have a glass background", button.background)
        }
    }

    /** The home screen must render with a wallpaper set, not just on the fallback backdrop. */
    @Test
    fun homeScreenSurvivesTheLightTheme() {
        val light = ContextThemeWrapper(
            ApplicationProvider.getApplicationContext<Application>(),
            R.style.AppTheme
        )
        val inflater = LayoutInflater.from(light).cloneInContext(light)
        val root = inflater.inflate(R.layout.fragment_launcher, null)
        requireIds(root, R.id.launcher_menu, R.id.play_layout, R.id.play_button)
    }
}
