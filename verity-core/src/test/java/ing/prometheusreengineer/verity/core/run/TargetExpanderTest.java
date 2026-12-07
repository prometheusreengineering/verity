package ing.prometheusreengineer.verity.core.run;

import static org.assertj.core.api.Assertions.assertThat;

import ing.prometheusreengineer.verity.core.meta.LoaderType;
import ing.prometheusreengineer.verity.core.profile.Profile;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TargetExpanderTest {
    static final Map<LoaderType, List<String>> VERSIONS = Map.of(
            LoaderType.VANILLA, List.of("1.21.10", "1.21.1", "1.21", "1.20.6", "1.20.4", "1.20.1", "1.12.2", "1.8.9"),
            LoaderType.FABRIC, List.of("1.21.10", "1.21.1", "1.21", "1.20.6", "1.20.4", "1.20.1"),
            LoaderType.NEOFORGE, List.of("1.21.10", "1.21.1", "1.20.6", "1.20.4", "1.20.1"),
            LoaderType.FORGE, List.of("1.21.10", "1.20.1", "1.12.2", "1.8.9"));

    final TargetExpander expander = new TargetExpander(new TargetExpander.Catalog() {
        @Override
        public List<String> gameVersions(LoaderType loader) {
            return VERSIONS.get(loader);
        }

        @Override
        public String latestRelease() {
            return "1.21.10";
        }

        @Override
        public java.util.Set<Target> modrinthTargets(String project, String channel) {
            if (project.equals("essential")) {
                java.util.Set<Target> s = new java.util.LinkedHashSet<>(List.of(new Target("1.8.9", LoaderType.FORGE, null),
                        new Target("1.20.1", LoaderType.FORGE, null), new Target("1.20.1", LoaderType.FABRIC, null),
                        new Target("1.20.4", LoaderType.FABRIC, null), new Target("1.21.1", LoaderType.NEOFORGE, null),
                        // a pair no loader install exists for is dropped
                        new Target("1.19.4", LoaderType.FABRIC, null)));
                if (channel.equals("beta")) s.add(new Target("1.21.10", LoaderType.FABRIC, null));
                return s;
            }
            return java.util.Set.of(new Target("1.20.1", LoaderType.FABRIC, null), new Target("1.20.4", LoaderType.FABRIC, null));
        }
    });

    static Profile.TargetSpec modrinthSelector(String... projects) {
        Profile.TargetSpec sel = new Profile.TargetSpec();
        sel.select = new Profile.Selector();
        sel.select.modrinth = List.of(projects);
        return sel;
    }

    @Test
    void modrinthSelectorUsesPublishedPairs() throws Exception {
        Profile p = new Profile();
        p.targets.add(modrinthSelector("essential"));
        assertThat(expander.expand(p)).extracting(Target::id).containsExactly(
                "1.20.4-fabric", "1.20.1-fabric", "1.20.1-forge", "1.8.9-forge", "1.21.1-neoforge");

        // intersection of projects, narrowed by range and loaders
        Profile q = new Profile();
        Profile.TargetSpec sel = modrinthSelector("essential", "other");
        sel.select.minecraft = ">=1.20.2";
        q.targets.add(sel);
        assertThat(expander.expand(q)).extracting(Target::id).containsExactly("1.20.4-fabric");

        // channel comes from the matching mod entry
        Profile r = new Profile();
        r.targets.add(modrinthSelector("essential"));
        Profile.ModEntry e = Profile.ModEntry.modrinth("essential");
        e.channel = "beta";
        r.mods.add(e);
        Profile.TargetSpec only = r.targets.get(0);
        only.select.loaders = List.of(LoaderType.FABRIC);
        assertThat(expander.expand(r)).extracting(Target::id).containsExactly("1.21.10-fabric", "1.20.4-fabric", "1.20.1-fabric");
    }

    @Test
    void explicitAndSelectors() throws Exception {
        Profile p = new Profile();
        p.targets.add(Profile.TargetSpec.of("1.8.9", LoaderType.FORGE));
        Profile.TargetSpec sel = new Profile.TargetSpec();
        sel.select = new Profile.Selector();
        sel.select.minecraft = ">=1.20";
        sel.select.latestPatchOnly = true;
        sel.select.loaders = List.of(LoaderType.FABRIC, LoaderType.NEOFORGE);
        p.targets.add(sel);
        p.targets.add(Profile.TargetSpec.of("latest", null));
        Profile.TargetSpec disabled = Profile.TargetSpec.of("1.12.2", LoaderType.FORGE);
        disabled.enabled = false;
        p.targets.add(disabled);

        List<String> ids = expander.expand(p).stream().map(Target::id).toList();
        assertThat(ids).containsExactly("1.8.9-forge", "1.21.10-fabric", "1.20.6-fabric", "1.21.10-neoforge", "1.20.6-neoforge",
                "1.21.10-vanilla");
    }

    @Test
    void limitAndPinnedLoader() throws Exception {
        Profile p = new Profile();
        Profile.TargetSpec sel = new Profile.TargetSpec();
        sel.select = new Profile.Selector();
        sel.select.minecraft = "*";
        sel.select.loaders = List.of(LoaderType.FORGE);
        sel.select.limit = 2;
        p.targets.add(sel);
        Profile.TargetSpec pinned = Profile.TargetSpec.of("1.20.1", LoaderType.FABRIC);
        pinned.loaderVersion = "0.16.14";
        p.targets.add(pinned);
        List<Target> t = expander.expand(p);
        assertThat(t).extracting(Target::id).containsExactly("1.21.10-forge", "1.20.1-forge", "1.20.1-fabric-0.16.14");
        assertThat(t.get(2).matchesFilter("1.20.1/fabric")).isTrue();
        assertThat(t.get(2).matchesFilter("fabric")).isTrue();
        assertThat(t.get(0).matchesFilter("1.20.1")).isFalse();
    }

    @Test
    void targetsKeepTheOsesTheirEntriesAllow() throws Exception {
        Profile p = new Profile();
        Profile.TargetSpec linux = Profile.TargetSpec.of("1.8.9", LoaderType.FORGE);
        linux.os = List.of("linux");
        Profile.TargetSpec windowsToo = Profile.TargetSpec.of("1.12.2", LoaderType.FORGE);
        windowsToo.os = List.of("linux");
        Profile.TargetSpec windows = Profile.TargetSpec.of("1.12.2", LoaderType.FORGE);
        windows.os = List.of("Windows");
        Profile.TargetSpec anywhere = Profile.TargetSpec.of("1.20.1", LoaderType.FABRIC);
        Profile.TargetSpec againLinux = Profile.TargetSpec.of("1.20.1", LoaderType.FABRIC);
        againLinux.os = List.of("linux");
        p.targets.addAll(List.of(linux, windowsToo, windows, anywhere, againLinux));

        Map<Target, java.util.Set<ing.prometheusreengineer.verity.core.util.Os>> oses = expander.expandWithOses(p);
        Map<String, java.util.Set<ing.prometheusreengineer.verity.core.util.Os>> byId = new java.util.HashMap<>();
        oses.forEach((t, s) -> byId.put(t.id(), s));
        assertThat(byId.get("1.8.9-forge")).containsExactly(ing.prometheusreengineer.verity.core.util.Os.LINUX);
        // Two entries: either OS.
        assertThat(byId.get("1.12.2-forge")).containsExactlyInAnyOrder(ing.prometheusreengineer.verity.core.util.Os.LINUX,
                ing.prometheusreengineer.verity.core.util.Os.WINDOWS);
        // An entry without a list allows every OS, whatever the others say.
        assertThat(byId.get("1.20.1-fabric")).isEmpty();
        assertThat(TargetExpander.runsOn(byId.get("1.8.9-forge"), ing.prometheusreengineer.verity.core.util.Os.WINDOWS)).isFalse();
        assertThat(TargetExpander.runsOn(byId.get("1.20.1-fabric"), ing.prometheusreengineer.verity.core.util.Os.WINDOWS)).isTrue();
        assertThat(expander.expand(p)).extracting(Target::id).containsExactly("1.8.9-forge", "1.12.2-forge", "1.20.1-fabric");
    }

    @Test
    void anUnknownOsIsAProfileError() {
        Profile p = new Profile();
        Profile.TargetSpec t = Profile.TargetSpec.of("1.8.9", LoaderType.FORGE);
        t.os = List.of("bsd");
        p.targets.add(t);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> expander.expandWithOses(p))
                .isInstanceOf(ing.prometheusreengineer.verity.core.profile.ProfileException.class).hasMessageContaining("bsd");
    }
}
