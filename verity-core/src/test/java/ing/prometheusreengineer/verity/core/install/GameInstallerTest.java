package ing.prometheusreengineer.verity.core.install;

import static org.assertj.core.api.Assertions.assertThat;

import ing.prometheusreengineer.verity.core.home.GlobalSettings;
import ing.prometheusreengineer.verity.core.home.VerityHome;
import ing.prometheusreengineer.verity.core.meta.VersionJson;
import ing.prometheusreengineer.verity.core.net.Http;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.Progress;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameInstallerTest {
    @TempDir
    Path tmp;

    @Test
    void withoutAssetsTheGameGetsAnEmptyIndexOfItsOwnAndNothingIsDownloaded() throws Exception {
        VerityHome home = new VerityHome(tmp.resolve("home")).ensureCreated();
        GameInstaller game = new GameInstaller(new InstallContext(home, new GlobalSettings(), new Http()));
        // Another profile's real index: left as it is.
        Path real = home.assets().resolve("indexes").resolve("17.json");
        Files.createDirectories(real.getParent());
        Files.writeString(real, "{\"objects\":{\"minecraft/sounds.json\":{\"hash\":\"00\",\"size\":1}}}");
        VersionJson v = new VersionJson();
        v.assetIndex = new VersionJson.AssetIndexRef();
        v.assetIndex.id = "17";
        // Unreachable, so a download would fail the test.
        v.assetIndex.url = "https://invalid.example/17.json";

        GameInstaller.AssetFolders folders = game.assets(v, false, Progress.NONE);

        assertThat(folders.root()).isEqualTo(home.assets().resolve("none"));
        assertThat(folders.gameAssets()).isEqualTo(folders.root());
        assertThat(folders.resources()).isNull();
        assertThat(Json.tree(folders.root().resolve("indexes").resolve("17.json")).path("objects").isEmpty()).isTrue();
        assertThat(real).content().contains("sounds.json");
        assertThat(home.assets().resolve("objects")).doesNotExist();
    }

    @Test
    void targetsSharingAnIndexCanSetItUpAtOnce() throws Exception {
        for (int round = 0; round < 20; round++) {
            VerityHome home = new VerityHome(tmp.resolve("home" + round)).ensureCreated();
            GameInstaller game = new GameInstaller(new InstallContext(home, new GlobalSettings(), new Http()));
            VersionJson v = new VersionJson();
            v.assetIndex = new VersionJson.AssetIndexRef();
            v.assetIndex.id = "1.14";
            var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
            try {
                var start = new java.util.concurrent.CountDownLatch(1);
                java.util.List<java.util.concurrent.Future<GameInstaller.AssetFolders>> all = new java.util.ArrayList<>();
                for (int i = 0; i < 8; i++) {
                    all.add(pool.submit(() -> {
                        start.await();
                        return game.assets(v, false, Progress.NONE);
                    }));
                }
                start.countDown();
                for (var f : all) assertThat(f.get().root()).isEqualTo(home.assets().resolve("none"));
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void aVersionWithoutAnIndexUsesTheAssetsFolder() throws Exception {
        VerityHome home = new VerityHome(tmp.resolve("home")).ensureCreated();
        GameInstaller game = new GameInstaller(new InstallContext(home, new GlobalSettings(), new Http()));
        GameInstaller.AssetFolders folders = game.assets(new VersionJson(), true, Progress.NONE);
        assertThat(folders.root()).isEqualTo(home.assets());
        assertThat(folders.gameAssets()).isEqualTo(home.assets());
        assertThat(folders.resources()).isNull();
    }
}
