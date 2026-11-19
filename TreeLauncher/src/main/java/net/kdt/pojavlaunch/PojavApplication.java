package net.kdt.pojavlaunch;

import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static com.treelaunch.zalith.utils.ZHTools.getVersionCode;
import static com.treelaunch.zalith.utils.ZHTools.getVersionName;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;

import com.treelaunch.zalith.InfoDistributor;
import com.treelaunch.zalith.context.ContextExecutor;
import com.treelaunch.zalith.context.LocaleHelper;
import com.treelaunch.zalith.feature.log.LaunchWatchdog;
import com.treelaunch.zalith.feature.log.Logging;
import com.treelaunch.zalith.feature.performance.LowEndProfile;
import com.treelaunch.zalith.setting.AllSettings;
import com.treelaunch.zalith.ui.activity.ErrorActivity;
import com.treelaunch.zalith.utils.path.PathManager;
import com.treelaunch.zalith.utils.ZHTools;

import net.kdt.pojavlaunch.utils.FileUtils;

import java.io.File;
import java.io.PrintStream;
import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;

public class PojavApplication extends Application {
	public static final String CRASH_REPORT_TAG = "TreeLauncherCrashReport";

	@Override
	public void onCreate() {
		ContextExecutor.setApplication(this);

		// Watch the user interface thread so that a frozen launcher can be diagnosed.
		LaunchWatchdog.start();

		// Prepare the key used by the local skin server ahead of time.
		com.treelaunch.zalith.feature.skin.LocalSkinServer.INSTANCE.warmUp();

		Thread.setDefaultUncaughtExceptionHandler((thread, th) -> {
			boolean storagePermAllowed = false;
			try {
				storagePermAllowed = (Build.VERSION.SDK_INT >= 29 || ActivityCompat.checkSelfPermission(PojavApplication.this, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) && Tools.checkStorageRoot();
			} catch (Throwable ignored) {
				// Keep the crash handler itself non-fatal when storage/path initialization was the
				// thing that failed.
			}
			File crashDirectory;
			try {
				crashDirectory = new File(storagePermAllowed ? PathManager.DIR_LAUNCHER_LOG : PathManager.DIR_DATA);
			} catch (Throwable ignored) {
				// A crash can happen before attachBaseContext has initialized PathManager. The crash
				// handler must still be able to write a report instead of crashing a second time.
				crashDirectory = getFilesDir();
			}
			File crashFile = new File(crashDirectory, "latestcrash.txt");
			try {
				// Write to file, since some devices may not able to show error
				FileUtils.ensureParentDirectory(crashFile);
				PrintStream crashStream = new PrintStream(crashFile);
				crashStream.append(InfoDistributor.APP_NAME + " crash report\n");
				crashStream.append(" - Time: ").append(DateFormat.getDateTimeInstance().format(new Date())).append("\n");
				crashStream.append(" - Device: ").append(Build.PRODUCT).append(" ").append(Build.MODEL).append("\n");
				crashStream.append(" - Android version: ").append(Build.VERSION.RELEASE).append("\n");
				crashStream.append(" - Launcher version: ").append(getVersionName()).append(" (").append(String.valueOf(getVersionCode())).append(")").append("\n");
				crashStream.append(" - Thread: ").append(thread == null ? "unknown" : thread.getName()).append("\n");
				crashStream.append(" - Exception: ").append(th == null ? "unknown" : th.getClass().getName()).append("\n");
				crashStream.append(" - Crash stack trace:\n");
				crashStream.append(Log.getStackTraceString(th));
				crashStream.close();
			} catch (Throwable throwable) {
				Logging.e(CRASH_REPORT_TAG, " - Exception attempt saving crash stack trace:", throwable);
				Logging.e(CRASH_REPORT_TAG, " - The crash stack trace was:", th);
			}

			ErrorActivity.showLauncherCrash(PojavApplication.this, crashFile.getAbsolutePath(), th);
			ZHTools.killProcess();
		});
		
		try {
			super.onCreate();
			PathManager.DIR_DATA = getDir("files", MODE_PRIVATE).getParent();
			PathManager.DIR_CACHE = getCacheDir();
			PathManager.DIR_ACCOUNT_NEW = PathManager.DIR_DATA + "/accounts";
			Tools.DEVICE_ARCHITECTURE = Architecture.getDeviceArchitecture();
			//Force x86 lib directory for Asus x86 based zenfones
			if(Architecture.isx86Device() && Architecture.is32BitsDevice()){
				String originalJNIDirectory = getApplicationInfo().nativeLibraryDir;
				getApplicationInfo().nativeLibraryDir = originalJNIDirectory.substring(0,
												originalJNIDirectory.lastIndexOf("/"))
												.concat("/x86");
			}
		} catch (Throwable throwable) {
			Intent ferrorIntent = new Intent(this, ErrorActivity.class);
			ferrorIntent.putExtra("throwable", throwable);
			ferrorIntent.setFlags(FLAG_ACTIVITY_NEW_TASK);
			startActivity(ferrorIntent);
		}

		// Apply the low-end profile once, before any settings screen reads these values.
		LowEndProfile.applyOnce(this);

		// Apply the launcher theme. "system" follows the Android theme explicitly so that a
		// user returning from a forced light/dark choice gets the system behaviour back.
		String launcherTheme = AllSettings.getLauncherTheme().getValue();
		if (Objects.equals(launcherTheme, "light")) {
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
		} else if (Objects.equals(launcherTheme, "dark")) {
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
		} else {
			AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
		}
	}

	@Override
    public void onTerminate() {
		super.onTerminate();
		LaunchWatchdog.stop();
		ContextExecutor.clearApplication();
	}

	@Override
    protected void attachBaseContext(Context base) {
		ContextExecutor.setApplication(this);
        super.attachBaseContext(LocaleHelper.Companion.setLocale(base));
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
		ContextExecutor.setApplication(this);
		LocaleHelper.Companion.setLocale(this);
    }
}
