package com.treelaunch.zalith.ui.fragment.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.movtery.anim.AnimPlayer
import com.movtery.anim.animations.Animations
import com.treelaunch.zalith.R
import com.treelaunch.zalith.databinding.SettingsFragmentExperimentalBinding
import com.treelaunch.zalith.setting.AllSettings
import com.treelaunch.zalith.ui.fragment.settings.wrapper.SeekBarSettingsWrapper
import com.treelaunch.zalith.ui.fragment.settings.wrapper.SwitchSettingsWrapper

class ExperimentalSettingsFragment :
    AbstractSettingsFragment(R.layout.settings_fragment_experimental, SettingCategory.EXPERIMENTAL) {
    private lateinit var binding: SettingsFragmentExperimentalBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = SettingsFragmentExperimentalBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val context = requireContext()

        SwitchSettingsWrapper(
            context,
            AllSettings.dumpShaders,
            binding.dumpShadersLayout,
            binding.dumpShaders
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.bigCoreAffinity,
            binding.bigCoreAffinityLayout,
            binding.bigCoreAffinity
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.aggressiveGc,
            binding.aggressiveGcLayout,
            binding.aggressiveGc
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.performanceOverlay,
            binding.performanceOverlayLayout,
            binding.performanceOverlay
        )

        SwitchSettingsWrapper(
            context,
            AllSettings.autoResolveModConflicts,
            binding.autoResolveConflictsLayout,
            binding.autoResolveConflicts
        )

        SeekBarSettingsWrapper(
            context,
            AllSettings.tcVibrateDuration,
            binding.tcVibrateDurationLayout,
            binding.tcVibrateDurationTitle,
            binding.tcVibrateDurationSummary,
            binding.tcVibrateDurationValue,
            binding.tcVibrateDuration,
            "ms"
        )
    }

    override fun slideIn(animPlayer: AnimPlayer) {
        animPlayer.apply(AnimPlayer.Entry(binding.root, Animations.BounceInDown))
    }
}