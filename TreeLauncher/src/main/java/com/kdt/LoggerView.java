package com.kdt;

import android.content.Context;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.movtery.anim.animations.Animations;
import com.treelaunch.zalith.databinding.ViewLoggerBinding;
import com.treelaunch.zalith.feature.log.LogBuffer;
import com.treelaunch.zalith.setting.AllSettings;
import com.treelaunch.zalith.utils.anim.ViewAnimUtils;

import net.kdt.pojavlaunch.Logger;

/**
 * A class able to display logs to the user.
 * It has support for the Logger class
 */
public class LoggerView extends ConstraintLayout {
    private Logger.eventLogListener mLogListener;
    private ViewLoggerBinding binding;
    private boolean isShowing = false;

    /**
     * The text of the viewer, bounded on purpose.
     *
     * The game logs almost everything it does and the viewer is open while it runs, so appending
     * without a limit made the TextView grow until measuring it cost more than a frame. That cost
     * is paid on the user interface thread, which is why an open log used to stutter the game.
     */
    private final LogBuffer mLogBuffer = new LogBuffer(LogBuffer.DEFAULT_MAX_CHARS);
    /** True while a redraw is already scheduled, so a burst of lines causes a single update. */
    private boolean mRedrawScheduled = false;
    private boolean mHasNewLines = false;

    public LoggerView(@NonNull Context context) {
        this(context, null);
    }

    public LoggerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        // Triggers the log view shown state by default when viewing it
        binding.toggleLog.setChecked(visibility == VISIBLE);
    }

    public void toggleViewWithAnim() {
        setVisibilityWithAnim(!isShowing);
    }

    public void setVisibilityWithAnim(boolean visibility) {
        if (isShowing == visibility) return;
        isShowing = visibility;

        ViewAnimUtils.setViewAnim(this,
                visibility ? Animations.BounceInUp : Animations.SlideOutDown,
                (long) (AllSettings.getAnimationSpeed().getValue() * 0.7),
                () -> setVisibility(VISIBLE),
                () -> setVisibility(visibility ? VISIBLE : GONE));
    }

    /**
     * 强制展示日志，如果点击关闭按钮，那么将进行回调
     */
    public void forceShow(OnCloseClickListener listener) {
        setVisibilityWithAnim(true);
        binding.cancel.setOnClickListener(v -> listener.onClick());
    }

    /**
     * Inflate the layout, and add component behaviors
     */
    private void init() {
        binding = ViewLoggerBinding.inflate(LayoutInflater.from(getContext()), this, true);

        binding.logView.setTypeface(Typeface.MONOSPACE);
        // Text is bounded by LogBuffer before it reaches this view; no manual clamp needed.
        binding.logView.setMaxLines(Integer.MAX_VALUE);
        binding.logView.setEllipsize(null);
        binding.logView.setVisibility(GONE);

        // Toggle log visibility
        binding.toggleLog.setOnCheckedChangeListener(
                (compoundButton, isChecked) -> {
                    binding.logView.setVisibility(isChecked ? VISIBLE : GONE);
                    if (isChecked) {
                        Logger.setLogListener(mLogListener);
                    } else {
                        mLogBuffer.clear();
                        binding.logView.setText("");
                        Logger.setLogListener(null); // Makes the JNI code be able to skip expensive logger callbacks
                        // NOTE: was tested by rapidly smashing the log on/off button, no sync issues found :)
                    }
                });
        binding.toggleLog.setChecked(false);

        // Remove the loggerView from the user View
        binding.cancel.setOnClickListener(view -> setVisibilityWithAnim(false));

        // Set the scroll view
        binding.scroll.setKeepFocusing(true);

        //Set up the autoscroll switch
        binding.toggleAutoscroll.setOnCheckedChangeListener(
                (compoundButton, isChecked) -> {
                    if (isChecked) binding.scroll.fullScroll(View.FOCUS_DOWN);
                    binding.scroll.setKeepFocusing(isChecked);
                }
        );
        binding.toggleAutoscroll.setChecked(true);

        // Listen to logs
        mLogListener = text -> {
            if (binding.logView.getVisibility() != VISIBLE) return;
            // The callback arrives on the game thread, the buffer is touched from the main thread
            // only, so the text is handed over here.
            post(() -> {
                if (binding.logView.getVisibility() != VISIBLE) return;
                mLogBuffer.append(text);
                mHasNewLines = true;
                // Throttle to ~8 Hz instead of once per frame: a TextView holding the buffer
                // has to re-measure on the same thread that feeds the render surface.
                if (mRedrawScheduled) return;
                mRedrawScheduled = true;
                postDelayed(this::flushLogBuffer, 120L);
            });
        };
    }

    /** Copies the bounded buffer into the view and scrolls to the end when asked to. */
    private void flushLogBuffer() {
        mRedrawScheduled = false;
        if (!mHasNewLines || binding.logView.getVisibility() != VISIBLE) return;
        mHasNewLines = false;
        binding.logView.setText(mLogBuffer.getText());
        if (binding.scroll.isKeepFocusing()) binding.scroll.fullScroll(View.FOCUS_DOWN);
    }

    public ViewLoggerBinding getBinding() {
        return binding;
    }

    public interface OnCloseClickListener {
        void onClick();
    }
}
