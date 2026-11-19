package net.kdt.pojavlaunch.mirrors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.lang.reflect.Method;

/** 1.20.1 downloads its client jar and JNA AAR from hosts that previously had no mirror. */
public class DownloadMirrorUrlMappingTest {

    private static String mirror(String base, String path) throws Exception {
        Method m = DownloadMirror.class.getDeclaredMethod("mirrorLibraryUrl", String.class, String.class);
        m.setAccessible(true);
        return (String) m.invoke(null, base, path);
    }

    @Test
    public void clientJarHostIsMapped() throws Exception {
        assertEquals("https://bmclapi2.bangbang93.com/v1/objects/0c/abc/client.jar",
            mirror("https://piston-data.mojang.com", "/v1/objects/0c/abc/client.jar"));
        assertNull(mirror("https://unknown.example", "/file.jar"));
    }

    @Test
    public void mavenHostIsMappedWithoutTheMaven2Segment() throws Exception {
        assertEquals("https://bmclapi2.bangbang93.com/maven/net/java/dev/jna/jna/5.13.0/jna-5.13.0.jar",
            mirror("https://repo1.maven.org", "/maven2/net/java/dev/jna/jna/5.13.0/jna-5.13.0.jar"));
    }
}
