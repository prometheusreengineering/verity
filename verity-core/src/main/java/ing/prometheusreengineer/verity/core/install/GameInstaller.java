package ing.prometheusreengineer.verity.core.install;

import com.fasterxml.jackson.databind.JsonNode;
import ing.prometheusreengineer.verity.core.meta.Rule;
import ing.prometheusreengineer.verity.core.meta.VersionJson;
import ing.prometheusreengineer.verity.core.net.Downloader;
import ing.prometheusreengineer.verity.core.util.FileUtil;
import ing.prometheusreengineer.verity.core.util.Json;
import ing.prometheusreengineer.verity.core.util.Progress;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Makes an already-described version launchable: vanilla JSON, client jar, libraries and logging config. Loader
 * installers write their version JSON first and then call {@link #complete}. Assets are separate ({@link #assets}):
 * they're only needed to launch, and a profile may go without them.
 */
public final class GameInstaller {
    public static final String RESOURCES = "https://resources.download.minecraft.net/";

    private final InstallContext ctx;

    public GameInstaller(InstallContext ctx) {
        this.ctx = ctx;
    }

    /** Downloads vanilla {@code mc}'s JSON and client jar. */
    public void ensureVanilla(String mc, Progress progress) throws IOException {
        progress.stage("Fetching Minecraft " + mc);
        VersionJson v = ctx.meta().mojang().vanillaVersion(mc);
        VersionJson.DownloadInfo client = v.downloads == null ? null : v.downloads.get("client");
        if (client == null) throw new IOException("Minecraft " + mc + " has no client download");
        ctx.downloader().download(new Downloader.Artifact(List.of(URI.create(client.url)), clientJar(mc), client.sha1, client.size, true));
    }

    public Path clientJar(String id) {
        return ctx.home().versions().resolve(id).resolve(id + ".jar");
    }

    /** Mojang's client mappings for vanilla {@code mc} (official → obfuscated names, ProGuard format). */
    public Path clientMappings(String mc) {
        return ctx.home().versions().resolve(mc).resolve(mc + "-client-mappings.txt");
    }

    /** Downloads {@link #clientMappings}, if Mojang publishes them for {@code mc} (1.14.4 and later). */
    public void ensureClientMappings(String mc) throws IOException {
        VersionJson v = ctx.meta().mojang().vanillaVersion(mc);
        VersionJson.DownloadInfo m = v.downloads == null ? null : v.downloads.get("client_mappings");
        if (m == null || m.url == null) return;
        ctx.downloader().download(new Downloader.Artifact(List.of(URI.create(m.url)), clientMappings(mc), m.sha1, m.size, true));
    }

    /** Installs everything {@code versionId} needs and returns its flattened JSON. */
    public InstalledVersion complete(String versionId, Progress progress) throws IOException {
        List<VersionJson> chain = ctx.resolver().chain(versionId);
        VersionJson merged = VersionResolver.merge(chain);
        String baseJar = VersionResolver.baseJarId(chain);

        progress.stage("Downloading libraries for " + versionId);
        downloadLibraries(merged, progress);

        // The official launcher runs a child version from its own copy of the base jar (Forge's ignoreList relies on
        // the ${version_name}.jar filename).
        Path jar = clientJar(versionId);
        if (!versionId.equals(baseJar)) {
            Path base = clientJar(baseJar);
            if (!Files.isRegularFile(base)) throw new IOException("Base client jar " + base + " missing");
            // Compare bytes, not sizes: a copy torn by a crash or power loss keeps its size but not its content.
            if (!Files.isRegularFile(jar) || Files.mismatch(jar, base) != -1) {
                Files.createDirectories(jar.getParent());
                Path tmp = jar.resolveSibling(jar.getFileName() + ".tmp");
                Files.copy(base, tmp, StandardCopyOption.REPLACE_EXISTING);
                FileUtil.moveAtomically(tmp, jar);
            }
        }

        installLogging(merged);
        return new InstalledVersion(versionId, merged, jar);
    }

    /** Downloads {@code version}'s libraries; ones an installer generates must already exist. */
    public void downloadLibraries(VersionJson version, Progress progress) throws IOException {
        List<Downloader.Artifact> libs = new ArrayList<>();
        for (Libraries.Resolved r : Libraries.resolve(version, Rule.Environment.current(), ctx.home().libraries())) {
            if (r.localOnly()) {
                if (!Files.isRegularFile(r.path())) {
                    throw new IOException("Library " + r.coordinate() + " should have been produced by the installer but is missing");
                }
                continue;
            }
            libs.add(r.artifact());
        }
        ctx.downloader().downloadAll(libs, progress);
    }

    /**
     * The folders a launch reads assets from: {@code root} for {@code assets_root}, {@code gameAssets} for
     * {@code game_assets} (legacy versions' virtual copy), and {@code resources}, when not null, a folder to copy into
     * the game directory (the oldest versions read their assets from there).
     */
    public record AssetFolders(Path root, Path gameAssets, Path resources) {
    }

    /**
     * Sets up {@code v}'s assets: with {@code full}, downloads its index and objects from Mojang; without, writes an
     * empty index of the same name in a folder of its own (assets/none), so the game starts without any and the real
     * index, if another profile downloads it, stays as it is.
     */
    public AssetFolders assets(VersionJson v, boolean full, Progress progress) throws IOException {
        Path assets = ctx.home().assets();
        if (v.assetIndex == null) return new AssetFolders(assets, assets, null);
        if (!full) {
            Path root = assets.resolve("none");
            Path index = root.resolve("indexes").resolve(v.assetIndex.id + ".json");
            // Targets sharing an index set up at once, and Windows won't move a file over one being replaced.
            try {
                ctx.locks().withLock("assets-none-" + v.assetIndex.id, () -> {
                    if (!Files.isRegularFile(index)) FileUtil.writeAtomically(index, EMPTY_INDEX);
                    return null;
                });
            } catch (IOException | RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
            return new AssetFolders(root, root, null);
        }
        progress.stage("Downloading assets (" + v.assetIndex.id + ")");
        Path indexFile = assets.resolve("indexes").resolve(v.assetIndex.id + ".json");
        ctx.downloader().download(new Downloader.Artifact(List.of(URI.create(v.assetIndex.url)), indexFile, v.assetIndex.sha1,
                v.assetIndex.size, true));
        JsonNode index = Json.tree(indexFile);
        boolean mapToResources = index.path("map_to_resources").asBoolean(false);
        boolean virtual = index.path("virtual").asBoolean(false) || mapToResources;
        List<Downloader.Artifact> objects = new ArrayList<>();
        Iterator<Map.Entry<String, JsonNode>> it = index.path("objects").properties().iterator();
        List<Map.Entry<String, String>> virtualCopies = new ArrayList<>();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> e = it.next();
            String hash = e.getValue().path("hash").asText();
            long size = e.getValue().path("size").asLong(-1);
            String rel = hash.substring(0, 2) + "/" + hash;
            objects.add(new Downloader.Artifact(List.of(URI.create(RESOURCES + rel)), assets.resolve("objects").resolve(rel), hash,
                    size, false));
            if (virtual) virtualCopies.add(Map.entry(e.getKey(), rel));
        }
        ctx.downloader().downloadAll(objects, progress);
        if (!virtual) return new AssetFolders(assets, assets, null);
        Path vdir = assets.resolve("virtual").resolve(v.assetIndex.id);
        for (Map.Entry<String, String> c : virtualCopies) {
            Path dst = vdir.resolve(c.getKey());
            if (!Files.exists(dst)) {
                Files.createDirectories(dst.getParent());
                Files.copy(assets.resolve("objects").resolve(c.getValue()), dst, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return new AssetFolders(assets, vdir, mapToResources ? vdir : null);
    }

    private static final byte[] EMPTY_INDEX = "{\"objects\":{}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    void installLogging(VersionJson v) throws IOException {
        Path cfg = loggingConfig(v);
        if (cfg == null) return;
        VersionJson.DownloadInfo f = v.logging.client.file;
        ctx.downloader().download(new Downloader.Artifact(List.of(URI.create(f.url)), cfg, f.sha1, f.size, true));
    }

    public Path loggingConfig(VersionJson v) {
        if (v.logging == null || v.logging.client == null || v.logging.client.file == null || v.logging.client.file.url == null) {
            return null;
        }
        String id = v.logging.client.file instanceof VersionJson.FileRef ref && ref.id != null ? ref.id
                : URI.create(v.logging.client.file.url).getPath().replaceAll(".*/", "");
        return ctx.home().assets().resolve("log_configs").resolve(id);
    }
}
