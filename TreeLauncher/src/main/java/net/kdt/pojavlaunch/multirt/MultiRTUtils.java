package net.kdt.pojavlaunch.multirt;

import static org.apache.commons.io.FileUtils.listFiles;

import android.system.Os;

import com.kdt.mcgui.ProgressLayout;
import com.treelaunch.zalith.R;
import com.treelaunch.zalith.feature.log.Logging;
import com.treelaunch.zalith.feature.unpack.Jre;
import com.treelaunch.zalith.utils.path.PathManager;
import com.treelaunch.zalith.utils.stringutils.SortStrings;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.MathUtils;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;

public class MultiRTUtils {

    private static final HashMap<String,Runtime> sCache = new HashMap<>();

    private static final File RUNTIME_FOLDER = new File(PathManager.DIR_MULTIRT_HOME);
    private static final String JAVA_VERSION_STR = "JAVA_VERSION=\"";
    private static final String OS_ARCH_STR = "OS_ARCH=\"";

    public static List<Runtime> getRuntimes() {
        if (!RUNTIME_FOLDER.exists() && !RUNTIME_FOLDER.mkdirs()) {
            // Do not throw: this method is hit from LocaleHelper during every activity's
            // attachBaseContext, so a failure to create the folder would crash the launcher
            // before it can even show the missing-storage screen.
            Logging.e("MultiRTUtils", "Failed to create the runtime directory");
            return new ArrayList<>();
        }

        ArrayList<Runtime> runtimes = new ArrayList<>();
        File[] files = RUNTIME_FOLDER.listFiles();
        if (files == null) {
            Logging.e("MultiRTUtils", "The runtime directory does not exist or cannot be listed");
            return runtimes;
        }
        for (File file : files) {
            if (file.isFile()) continue;

            String fileName = file.getName();
            Runtime runtime = read(fileName);

            for (Jre jre : Jre.getEntries()) {
                if (jre.getJreName().equals(fileName)) {
                    runtime.isProvidedByLauncher = true;
                    break;
                }
            }

            runtimes.add(runtime);
        }

        runtimes.sort((o1, o2) -> {
            String thisRuntime = o1.versionString != null ? o1.versionString : o1.name;
            String otherRuntime = o2.versionString != null ? o2.versionString : o2.name;
            return -SortStrings.compareClassVersions(thisRuntime, otherRuntime);
        });

        return runtimes;
    }

    public static String getExactJreName(int majorVersion) {
        List<Runtime> runtimes = getRuntimes();
        for(Runtime r : runtimes)
            if(r.javaVersion == majorVersion)return r.name;

        return null;
    }

    public static String getNearestJreName(int majorVersion) {
        List<Runtime> runtimes = getRuntimes();
        MathUtils.RankedValue<Runtime> nearestRankedRuntime = MathUtils.findNearestPositive(majorVersion, runtimes, (runtime)->runtime.javaVersion);
        if(nearestRankedRuntime == null) return null;
        Runtime nearestRuntime = nearestRankedRuntime.value;
        if(nearestRuntime == null) return null;
        return nearestRuntime.name;
    }

    public static void installRuntimeNamed(String nativeLibDir, InputStream runtimeInputStream, String name) throws IOException {
        File dest = runtimeDestination(name);
        if(dest.exists()) FileUtils.deleteDirectory(dest);
        uncompressTarXZ(runtimeInputStream,dest);
        runtimeInputStream.close();
        unpack200(nativeLibDir,RUNTIME_FOLDER + "/" + name);
        ProgressLayout.clearProgress(ProgressLayout.UNPACK_RUNTIME);
        read(name);
    }

    /**
     * Resolves the folder of a runtime from its name, rejecting names that would point outside of
     * the runtime directory. The name comes from a file picked by the user, so it must never be
     * able to escape (e.g. ".." or a name containing a path separator).
     */
    private static File runtimeDestination(String name) throws IOException {
        if (name == null || name.isEmpty() || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..")) {
            throw new IOException("Invalid runtime name: " + name);
        }
        File dest = new File(RUNTIME_FOLDER, name);
        String root = RUNTIME_FOLDER.getCanonicalPath();
        String resolved = dest.getCanonicalPath();
        if (!resolved.startsWith(root.endsWith(File.separator) ? root : root + File.separator)) {
            throw new IOException("Invalid runtime name: " + name);
        }
        return dest;
    }

    public static void postPrepare(String name) throws IOException {
        File dest = new File(RUNTIME_FOLDER,"/" + name);
        if(!dest.exists()) return;
        Runtime runtime = read(name);
        String libFolder = "lib";
        if(new File(dest,libFolder + "/" + runtime.arch).exists()) libFolder = libFolder + "/" + runtime.arch;
        File ftIn = new File(dest, libFolder + "/libfreetype.so.6");
        File ftOut = new File(dest, libFolder + "/libfreetype.so");
        if (ftIn.exists() && (!ftOut.exists() || ftIn.length() != ftOut.length())) {
            if(!ftIn.renameTo(ftOut)) throw new IOException("Failed to rename freetype");
        }

        // Refresh libraries
        copyDummyNativeLib("libawt_xawt.so", dest, libFolder);
    }

    public static void installRuntimeNamedBinpack(InputStream universalFileInputStream, InputStream platformBinsInputStream, String name, String binpackVersion) throws IOException {
        File dest = new File(RUNTIME_FOLDER,"/"+name);
        if(dest.exists()) FileUtils.deleteDirectory(dest);
        installRuntimeNamedNoRemove(universalFileInputStream,dest);
        installRuntimeNamedNoRemove(platformBinsInputStream,dest);

        unpack200(PathManager.DIR_NATIVE_LIB,RUNTIME_FOLDER + "/" + name);

        File binpack_verfile = new File(RUNTIME_FOLDER,"/"+name+"/pojav_version");
        try (FileOutputStream fos = new FileOutputStream(binpack_verfile)) {
            fos.write(binpackVersion.getBytes());
        }

        ProgressLayout.clearProgress(ProgressLayout.UNPACK_RUNTIME);

        forceReread(name);
    }


    public static String readInternalRuntimeVersion(String name) {
        File versionFile = new File(RUNTIME_FOLDER,"/" + name + "/pojav_version");
        try {
            if (versionFile.exists()) {
                return Tools.read(versionFile.getAbsolutePath());
            }else{
                return null;
            }
        }catch (IOException e) {
            Logging.e("ReadInternalRuntimeVersion", Tools.printToString(e));
            return null;
        }
    }

    public static void removeRuntimeNamed(String name) throws IOException {
        File dest = new File(RUNTIME_FOLDER, name);
        if(dest.exists()) {
            FileUtils.deleteDirectory(dest);
            sCache.remove(name);
        }
    }

    public static File getRuntimeHome(String name) {
        File dest = new File(RUNTIME_FOLDER, name);
        Logging.i("MiltiRTUitls", "Dest exists? "+dest.exists());
        if((!dest.exists()) || MultiRTUtils.forceReread(name).versionString == null) throw new RuntimeException("Selected runtime is broken!");
        return dest;
    }

    public static Runtime forceReread(String name) {
        sCache.remove(name);
        return read(name);
    }

    public static Runtime read(String name) {
        Runtime returnRuntime = sCache.get(name);
        if(returnRuntime != null) return returnRuntime;
        File release = new File(RUNTIME_FOLDER,name+"/release");
        if(!release.exists()) {
            return new Runtime(name);
        }
        try {
            String content = Tools.read(release.getAbsolutePath());
            String javaVersion = Tools.extractUntilCharacter(content, JAVA_VERSION_STR, '"');
            String osArch = Tools.extractUntilCharacter(content, OS_ARCH_STR, '"');
            if(javaVersion != null && osArch != null) {
                String[] javaVersionSplit = javaVersion.split("\\.");
                int javaVersionInt;
                if (javaVersionSplit[0].equals("1") && javaVersionSplit.length > 1) {
                    javaVersionInt = Integer.parseInt(javaVersionSplit[1]);
                } else {
                    javaVersionInt = Integer.parseInt(javaVersionSplit[0]);
                }
                returnRuntime = new Runtime(name, javaVersion, osArch, javaVersionInt);
            }else{
                returnRuntime =  new Runtime(name);
            }
        }catch(Exception e) {
            // The release file belongs to a runtime archive supplied by the user, so it may be
            // malformed (bad JAVA_VERSION/OS_ARCH values). Any parsing failure must degrade to an
            // "unknown" runtime instead of taking the whole launcher down.
            Logging.e("MultiRTUtils", "Failed to parse the release file of " + name + ": " + Tools.printToString(e));
            returnRuntime =  new Runtime(name);
        }
        sCache.put(name, returnRuntime);
        return returnRuntime;
    }

    /**
     * Unpacks all .pack files into .jar Serves only for java 8, as java 9 brought project jigsaw
     * @param nativeLibraryDir The native lib path, required to execute the unpack200 binary
     * @param runtimePath The path to the runtime to walk into
     */
    private static void unpack200(String nativeLibraryDir, String runtimePath) {

        File basePath = new File(runtimePath);
        Collection<File> files = listFiles(basePath, new String[]{"pack"}, true);

        File workdir = new File(nativeLibraryDir);

        ProcessBuilder processBuilder = new ProcessBuilder().directory(workdir);
        for(File jarFile : files){
            try{
                Process process = processBuilder.command("./libunpack200.so", "-r", jarFile.getAbsolutePath(), jarFile.getAbsolutePath().replace(".pack", "")).start();
                process.waitFor();
            }catch (InterruptedException | IOException e) {
                Logging.e("MULTIRT", "Failed to unpack the runtime !");
            }
        }
    }

    @SuppressWarnings("SameParameterValue")
    private static void copyDummyNativeLib(String name, File dest, String libFolder) throws IOException {
        File fileLib = new File(dest, "/"+libFolder + "/" + name);
        try (FileInputStream is = new FileInputStream(new File(PathManager.DIR_NATIVE_LIB, name));
             FileOutputStream os = new FileOutputStream(fileLib)) {
            IOUtils.copy(is, os);
        }
    }

    private static void installRuntimeNamedNoRemove(InputStream runtimeInputStream, File dest) throws IOException {
        uncompressTarXZ(runtimeInputStream,dest);
        runtimeInputStream.close();
    }

    private static void uncompressTarXZ(final InputStream tarFileInputStream, final File dest) throws IOException {
        net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(dest);

        // Runtime archives are supplied by the user, so entry names can contain "../" and
        // absolute paths. Every resolved entry has to stay inside `dest`; otherwise the install
        // could overwrite arbitrary files of the launcher sandbox.
        String destinationRoot = dest.getCanonicalPath();
        String destinationPrefix = destinationRoot.endsWith(File.separator)
                ? destinationRoot : destinationRoot + File.separator;

        byte[] buffer = new byte[8192];
        TarArchiveInputStream tarIn = new TarArchiveInputStream(
                new XZCompressorInputStream(tarFileInputStream)
        );
        TarArchiveEntry tarEntry = tarIn.getNextTarEntry();
        // tarIn is a TarArchiveInputStream
        while (tarEntry != null) {

            final String tarEntryName = tarEntry.getName();
            // publishProgress(null, "Unpacking " + tarEntry.getName());
            ProgressLayout.setProgress(ProgressLayout.UNPACK_RUNTIME, 100, R.string.generic_unpacking, tarEntryName);

            File destPath = new File(dest, tarEntry.getName());
            String canonicalEntryPath = destPath.getCanonicalPath();
            // A "./" entry resolves to the root itself, which is inside the destination even
            // though it does not start with "root/". Treating it as an escape logged a false
            // ERROR for every runtime unpack.
            if (!canonicalEntryPath.equals(destinationRoot)
                    && !canonicalEntryPath.startsWith(destinationPrefix)) {
                Logging.e("MultiRT", "Skipping runtime entry outside of the destination: " + tarEntryName);
                tarEntry = tarIn.getNextTarEntry();
                continue;
            }
            net.kdt.pojavlaunch.utils.FileUtils.ensureParentDirectory(destPath);
            if (tarEntry.isSymbolicLink()) {
                // Resolve the link target relative to the link's parent, validate it too, and use
                // absolute paths so Os.symlink's target/link argument order is unambiguous.
                File linkTarget = new File(destPath.getParentFile(), tarEntry.getLinkName());
                String canonicalLinkTarget = linkTarget.getCanonicalPath();
                if (!canonicalLinkTarget.startsWith(destinationPrefix)) {
                    Logging.e("MultiRT", "Skipping runtime symlink outside of the destination: " + tarEntryName);
                } else {
                    try {
                        Os.symlink(canonicalLinkTarget, destPath.getAbsolutePath());
                    } catch (Throwable e) {
                        Logging.e("MultiRT", Tools.printToString(e));
                    }
                }
            } else if (tarEntry.isDirectory()) {
                net.kdt.pojavlaunch.utils.FileUtils.ensureDirectory(destPath);
            } else if (!destPath.exists() || destPath.length() != tarEntry.getSize()) {
                try (FileOutputStream os = new FileOutputStream(destPath)) {
                    IOUtils.copyLarge(tarIn, os, buffer);
                }
            }
            tarEntry = tarIn.getNextTarEntry();
        }
        tarIn.close();
    }
}
