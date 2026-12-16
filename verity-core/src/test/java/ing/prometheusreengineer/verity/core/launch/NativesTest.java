package ing.prometheusreengineer.verity.core.launch;

import static org.assertj.core.api.Assertions.assertThat;

import ing.prometheusreengineer.verity.core.install.Libraries;
import ing.prometheusreengineer.verity.core.util.MavenCoordinate;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativesTest {
    @TempDir
    Path dir;

    @Test
    void keepsOnlyTheGamesArchitectureOfLwjgl3Natives() throws IOException {
        // the order Mojang lists them in, so the x86 build came last and won before
        List<Libraries.Resolved> libraries = List.of(
                lwjgl("natives-windows", "windows/x64/org/lwjgl/stb/lwjgl_stb.dll", "x64"),
                lwjgl("natives-windows-arm64", "windows/arm64/org/lwjgl/stb/lwjgl_stb.dll", "arm64"),
                lwjgl("natives-windows-x86", "windows/x86/org/lwjgl/stb/lwjgl_stb.dll", "x86"));

        Path natives = dir.resolve("natives");
        Natives.extract(libraries, natives, "x86_64");
        assertThat(natives.resolve("lwjgl_stb.dll")).hasContent("x64");

        Natives.extract(libraries, natives, "arm64");
        assertThat(natives.resolve("lwjgl_stb.dll")).hasContent("arm64");
    }

    @Test
    void keepsNativesWithoutAnArchitectureFolder() throws IOException {
        // LWJGL 3.2's jars hold their libraries at the root
        Path natives = dir.resolve("natives");
        Natives.extract(List.of(lwjgl("natives-windows", "lwjgl.dll", "3.2")), natives, "x86_64");
        assertThat(natives.resolve("lwjgl.dll")).hasContent("3.2");
    }

    private Libraries.Resolved lwjgl(String classifier, String entry, String content) throws IOException {
        Path jar = dir.resolve("lwjgl-stb-3.3.1-" + classifier + ".jar");
        try (OutputStream file = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(file)) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
        }
        MavenCoordinate coordinate = MavenCoordinate.parse("org.lwjgl:lwjgl-stb:3.3.1:" + classifier);
        return new Libraries.Resolved(null, coordinate, jar, List.of(), null, 0, false, List.of());
    }
}
