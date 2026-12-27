plugins {
    id("fabric-loom")
}

base {
    archivesName.set("bettermob-fabric-mc26")
}

val fabricApiVersions = mapOf(
    "26.3" to "0.165.0+26.3",
    "26.4" to "0.170.1+26.4.1",
    "26.4.1" to "0.170.1+26.4.1",
)
val minecraftVersion = providers.gradleProperty("minecraft26").getOrElse(fabricApiVersions.keys.first())
val fabricApiVersion = fabricApiVersions[minecraftVersion]
    ?: throw GradleException("minecraft26 must be one of ${fabricApiVersions.keys}")

sourceSets {
    main {
        java.srcDir("../bettermob-fabric/src/shared/java")
    }
    test {
        java.srcDir("../bettermob-fabric/src/shared/test")
    }
}

extensions.configure<JavaPluginExtension> {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(25)
}

fabricApi {
    configureTests {
        createSourceSet.set(true)
        modId.set("bettermob-gametest")
        enableClientGameTests.set(false)
    }
}

loom.runs.named("gameTest") {
    vmArg("-Xmx1536m")
}

sourceSets.named("gametest") {
    java.srcDir("../bettermob-fabric/src/shared/gametest")
}

tasks.named("runGameTest") {
    val world = layout.buildDirectory.dir("run/gameTest/world").get().asFile
    doFirst { world.deleteRecursively() }
}

dependencies {
    "minecraft"("com.mojang:minecraft:$minecraftVersion")
    "implementation"("net.fabricmc:fabric-loader:0.20.1")
    "implementation"("net.fabricmc.fabric-api:fabric-api:$fabricApiVersion")

    implementation(project(":bettermob-core"))
    include(project(":bettermob-core"))
    include(project(":bettermob-api"))
    include("org.yaml:snakeyaml:2.4")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    inputs.property("version", project.version)

    filesMatching("fabric.mod.json") {
        expand(mapOf("version" to project.version))
    }
}
