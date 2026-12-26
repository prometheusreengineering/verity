package ing.prometheusreengineer.verity.core.launch;

import ing.prometheusreengineer.verity.core.install.InstalledVersion;
import ing.prometheusreengineer.verity.core.install.Libraries;
import ing.prometheusreengineer.verity.core.install.PreparedClient;
import ing.prometheusreengineer.verity.core.meta.LoaderType;
import ing.prometheusreengineer.verity.core.profile.Profile;
import ing.prometheusreengineer.verity.core.profile.ProfileException;
import ing.prometheusreengineer.verity.core.util.FileUtil;
import ing.prometheusreengineer.verity.core.util.VersionPredicate;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Lays out one client's private instance:
 * <pre>
 * instance/
 *   game/      game directory (mods/, config/, options.txt, saves/, logs/, crash-reports/)
 *   natives/   extracted native libraries
 *   home/      sandboxed user home / APPDATA
 * </pre>
 */
public final class InstancePreparer {
    /** Defaults that make unattended clients behave: no pausing when unfocused, no first-run screens, quiet, cheap. */
    static final List<String> DEFAULT_OPTIONS = List.of(
            "pauseOnLostFocus:false",
            "onboardAccessibility:false",
            "skipMultiplayerWarning:true",
            "joinedFirstServer:true",
            "tutorialStep:none",
            "narrator:0",
            "soundCategory_master:0.0",
            "soundCategory_music:0.0",
            "renderDistance:4",
            "enableVsync:false",
            "fullscreen:false",
            "advancedItemTooltips:false",
            "hideServerAddress:true");

    public record Layout(Path root, Path gameDir, Path nativesDir, Path homeDir) {
        public static Layout of(Path root) {
            return new Layout(root, root.resolve("game"), root.resolve("natives"), root.resolve("home"));
        }
    }

    private InstancePreparer() {
    }

    public static Layout prepare(Path instanceRoot, boolean fresh, Profile profile, LoaderType loader, String minecraft,
                                 List<Path> mods, InstalledVersion version, List<Libraries.Resolved> libraries, Path resources)
            throws IOException, ProfileException {
        Layout l = Layout.of(instanceRoot);
        if (fresh) FileUtil.deleteRecursively(instanceRoot);
        Files.createDirectories(l.gameDir());
        Files.createDirectories(l.homeDir());

        // Mods are always replaced so a rebuilt jar is picked up even when the instance is kept.
        Path modsDir = l.gameDir().resolve(version.version() instanceof PreparedClient c ? c.mods : "mods").normalize();
        if (!modsDir.startsWith(l.gameDir())) throw new ProfileException("Mods folder outside the game directory: " + modsDir);
        FileUtil.deleteRecursively(modsDir);
        Files.createDirectories(modsDir);
        for (Path mod : mods) Files.copy(mod, modsDir.resolve(mod.getFileName()), StandardCopyOption.REPLACE_EXISTING);

        for (Profile.FileEntry f : profile.files) {
            if (f.from == null || f.from.isBlank() || !applies(f, loader, minecraft)) continue;
            Path from = profile.baseDir().resolve(f.from).normalize();
            if (!Files.exists(from)) throw new ProfileException("Extra file not found: " + from);
            String to = f.to == null || f.to.isBlank() ? from.getFileName().toString() : f.to;
            Path target = l.gameDir().resolve(to).normalize();
            if (!target.startsWith(l.gameDir())) throw new ProfileException("Extra file target escapes the game directory: " + to);
            FileUtil.copyRecursively(from, target);
        }

        seedOptions(l.gameDir().resolve("options.txt"), profile.display.maxFps);

        FileUtil.deleteRecursively(l.nativesDir());
        Natives.extract(libraries, l.nativesDir());

        if (resources != null) FileUtil.copyRecursively(resources, l.gameDir().resolve("resources"));
        return l;
    }

    /** Whether a {@code files} entry's rules (none means every target) let it into a game of this loader and version. */
    static boolean applies(Profile.FileEntry f, LoaderType loader, String minecraft) {
        if (f.loaders != null && !f.loaders.isEmpty() && !f.loaders.contains(loader)) return false;
        return f.minecraft == null || f.minecraft.isBlank() || VersionPredicate.parse(f.minecraft).test(minecraft);
    }

    /** Adds Verity's defaults for keys the user's options.txt does not set. */
    static void seedOptions(Path options, int maxFps) throws IOException {
        List<String> lines = Files.exists(options) ? new ArrayList<>(Files.readAllLines(options, StandardCharsets.UTF_8)) : new ArrayList<>();
        List<String> defaults = new ArrayList<>(DEFAULT_OPTIONS);
        defaults.add("maxFps:" + maxFps);
        for (String def : defaults) {
            String key = def.substring(0, def.indexOf(':') + 1);
            if (lines.stream().noneMatch(l -> l.startsWith(key))) lines.add(def);
        }
        Files.write(options, lines, StandardCharsets.UTF_8);
    }
}
