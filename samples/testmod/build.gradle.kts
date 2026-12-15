plugins {
    java
    alias(libs.plugins.shadow)
}

description = "A universal (any version, any loader) test mod showing how to report to Verity."

repositories {
    maven("https://cootshk.dev/maven")
    maven("https://maven.fabricmc.net")
    maven("https://maven.neoforged.net/releases")
}

dependencies {
    implementation(project(":verity-api"))
    compileOnly("dev.cootshk:universalfml:1.0.0")
    compileOnly("net.fabricmc:fabric-loader:0.20.1")
    compileOnly("net.neoforged.fancymodloader:loader:13.0.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.compilerArgs.removeAll(listOf("-Xlint:all,-serial,-processing,-options"))
    options.compilerArgs.add("-Xlint:-options")
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching(listOf("fabric.mod.json", "mcmod.info", "META-INF/mods.toml", "META-INF/neoforge.mods.toml")) {
        expand("version" to project.version)
    }
}

tasks.jar { enabled = false }

tasks.shadowJar {
    archiveBaseName.set("verity-testmod")
    archiveClassifier.set("")
    // Relocate so several mods can each shade verity-api without clashing on Forge/NeoForge's module layer.
    relocate("ing.prometheusreengineer.verity.api", "ing.prometheusreengineer.verity.sample.shadow.api")
    manifest {
        attributes(
            "Implementation-Version" to project.version,
            "Automatic-Module-Name" to "ing.prometheusreengineer.verity.sample",
        )
    }
}

tasks.assemble { dependsOn(tasks.shadowJar) }
