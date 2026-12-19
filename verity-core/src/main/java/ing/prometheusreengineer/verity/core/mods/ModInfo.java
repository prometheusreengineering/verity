package ing.prometheusreengineer.verity.core.mods;

import ing.prometheusreengineer.verity.core.util.VersionPredicate;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

/**
 * What a jar declares about itself.
 *
 * @param constraints Minecraft version requirement per family; families present without a requirement map to
 *                    {@link VersionPredicate#ANY}
 * @param minJava     the lowest Java major version {@code fabric.mod.json}'s {@code depends.java} allows, or 0
 */
public record ModInfo(Path file, String id, String name, String version, Map<LoaderFamily, VersionPredicate> constraints,
                      int minJava) {
    public Set<LoaderFamily> families() {
        return constraints.keySet();
    }

    public boolean hasMetadata() {
        return !constraints.isEmpty();
    }

    public String displayName() {
        return name != null ? name : (id != null ? id : file.getFileName().toString());
    }
}
