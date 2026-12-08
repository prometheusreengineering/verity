package ing.prometheusreengineer.verity.core.launch;

import static org.assertj.core.api.Assertions.assertThat;

import ing.prometheusreengineer.verity.core.meta.LoaderType;
import ing.prometheusreengineer.verity.core.profile.Profile;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstancePreparerTest {
    @TempDir
    Path tmp;

    @Test
    void seedsOnlyMissingOptions() throws Exception {
        Path options = tmp.resolve("options.txt");
        Files.writeString(options, "renderDistance:12\nlang:en_us\n");
        InstancePreparer.seedOptions(options, 30);
        String s = Files.readString(options);
        assertThat(s).contains("renderDistance:12").doesNotContain("renderDistance:4").contains("pauseOnLostFocus:false").contains("lang:en_us")
                .contains("maxFps:30");
    }

    @Test
    void theProfilesFrameRateLimitGivesWayToTheOptionsFile() throws Exception {
        Path seeded = tmp.resolve("seeded.txt");
        InstancePreparer.seedOptions(seeded, 10);
        assertThat(Files.readAllLines(seeded)).contains("maxFps:10");
        Path own = tmp.resolve("own.txt");
        Files.writeString(own, "maxFps:60\n");
        InstancePreparer.seedOptions(own, 10);
        assertThat(Files.readAllLines(own)).contains("maxFps:60").doesNotContain("maxFps:10");
    }

    @Test
    void aFileWithoutRulesGoesToEveryGame() {
        Profile.FileEntry f = new Profile.FileEntry();
        assertThat(InstancePreparer.applies(f, LoaderType.FORGE, "1.8.9")).isTrue();
        assertThat(InstancePreparer.applies(f, LoaderType.VANILLA, "1.21.11")).isTrue();
    }

    @Test
    void aFilesRulesLimitItToTheirLoadersAndVersions() {
        Profile.FileEntry f = new Profile.FileEntry();
        f.loaders.add(LoaderType.FABRIC);
        assertThat(InstancePreparer.applies(f, LoaderType.FABRIC, "1.21.10")).isTrue();
        assertThat(InstancePreparer.applies(f, LoaderType.FORGE, "1.21.10")).isFalse();
        assertThat(InstancePreparer.applies(f, LoaderType.NEOFORGE, "1.21.10")).isFalse();
        f.minecraft = ">=1.20";
        assertThat(InstancePreparer.applies(f, LoaderType.FABRIC, "1.21.10")).isTrue();
        assertThat(InstancePreparer.applies(f, LoaderType.FABRIC, "1.19.2")).isFalse();
    }
}
