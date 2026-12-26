plugins {
    `java-library`
    alias(libs.plugins.shadow)
}

description = "Verity command line interface."

dependencies {
    api(project(":verity-core"))
    api(libs.picocli)
}

tasks.shadowJar {
    archiveBaseName.set("verity-cli")
    archiveClassifier.set("all")
    manifest {
        attributes["Main-Class"] = "ing.prometheusreengineer.verity.cli.VerityCli"
        attributes["Implementation-Version"] = project.version
        attributes["Enable-Native-Access"] = "ALL-UNNAMED"
    }
    // Every copy of a service file has to reach the merge: Jackson's modules each bring their own.
    filesMatching("META-INF/services/**") { duplicatesStrategy = DuplicatesStrategy.INCLUDE }
    mergeServiceFiles()
}
