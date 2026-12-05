plugins {
    java
    id("net.fabricmc.fabric-loom") version "1.18.2"
}

val minecraft_version: String by project
val loader_version: String by project
val fabric_api_version: String by project
val mod_version: String by project

group = "com.billu.music"
version = mod_version

base {
    archivesName.set("BilluMusic-Fabric-$minecraft_version")
}

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/")
}

// Mojang's Nov 25, 2026 Minecraft2Shell patch uses org.lwjgl:lwjgl-freetype:3.4.1-mojang-2.15.0.3,
// which has no Maven POM on Maven Central. Rewrite compile-time resolution to standard LWJGL 3.4.1
// (identical Java bindings; runtime still uses the launcher's patched FreeType native binary).
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.lwjgl"
            && requested.name == "lwjgl-freetype"
            && requested.version?.contains("mojang") == true
        ) {
            useVersion("3.4.1")
            because("Map Mojang-patched lwjgl-freetype to Maven Central 3.4.1 Java bindings for compilation")
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraft_version")
    implementation("net.fabricmc:fabric-loader:$loader_version")
    implementation("net.fabricmc.fabric-api:fabric-api:$fabric_api_version")

    // Pure-Java streaming audio codecs nested cleanly via Loom jar-in-jar (100% Android ARM64 safe)
    implementation("javazoom:jlayer:1.0.1")
    include("javazoom:jlayer:1.0.1")

    implementation("org.jflac:jflac-codec:1.5.2")
    include("org.jflac:jflac-codec:1.5.2")

    implementation("org.jcraft:jorbis:0.0.17")
    include("org.jcraft:jorbis:0.0.17")
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
}

tasks.processResources {
    val props = mapOf(
        "version" to mod_version,
        "minecraft_version" to minecraft_version,
        "loader_version" to loader_version
    )
    inputs.properties(props)
    filesMatching("fabric.mod.json") {
        expand(props)
    }
}
