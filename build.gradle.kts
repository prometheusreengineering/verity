plugins {
    java
}

allprojects {
    group = "ing.prometheusreengineer.verity"
    repositories { mavenCentral() }
}

subprojects {
    apply(plugin = "java")
    apply(plugin = "jacoco")

    // The same JaCoCo as the other Prometheus repositories' CI (its JACOCO env), so CI merges unit and e2e data with it.
    configure<JacocoPluginExtension> { toolVersion = "0.8.14" }

    java {
        toolchain { languageVersion.set(JavaLanguageVersion.of(25)) }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing,-options", "-parameters"))
    }

    dependencies {
        val libs = rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs")
        "testImplementation"(platform(libs.findLibrary("junit-bom").get()))
        "testImplementation"(libs.findLibrary("junit-jupiter").get())
        "testImplementation"(libs.findLibrary("assertj").get())
        "testRuntimeOnly"(libs.findLibrary("junit-launcher").get())
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform {
            // Network/game-launching tests only run when explicitly requested (CI e2e job).
            if (!project.hasProperty("e2e")) excludeTags("e2e")
        }
        testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }

    // Coverage of each module's unit tests: build/jacoco/test.exec, and an HTML and XML report in build/reports/jacoco.
    tasks.named<Test>("test") { finalizedBy("jacocoTestReport") }
    tasks.named<JacocoReport>("jacocoTestReport") {
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }
}
