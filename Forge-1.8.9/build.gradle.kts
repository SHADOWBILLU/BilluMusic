plugins {
    java
    id("gg.essential.loom") version "0.10.0.5"
    id("dev.architectury.architectury-pack200") version "0.1.3"
    id("com.github.johnrengelman.shadow") version "8.1.1"
}

val modVersion: String by project
val mcVersion: String by project
val modid: String by project

group = "com.billu.music"
version = modVersion

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

loom {
    forge {
        pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter())
    }
}

repositories {
    mavenCentral()
    maven("https://maven.minecraftforge.net/")
    maven("https://repo.essential.gg/repository/maven-public/")
}

val shadowImpl: Configuration by configurations.creating {
    configurations.implementation.get().extendsFrom(this)
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")

    // Lightweight pure-Java streaming audio codecs (100% Android ARM64 / Termux safe)
    shadowImpl("javazoom:jlayer:1.0.1")
    shadowImpl("org.jflac:jflac-codec:1.5.2")
    shadowImpl("org.jcraft:jorbis:0.0.17")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.processResources {
    inputs.property("version", modVersion)
    inputs.property("mcversion", mcVersion)
    inputs.property("modid", modid)
    filesMatching("mcmod.info") {
        expand(mapOf(
            "version" to modVersion,
            "mcversion" to mcVersion,
            "modid" to modid
        ))
    }
}

tasks.jar {
    archiveBaseName.set("BilluMusic-Forge-1.8.9")
    archiveClassifier.set("thin")
    destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
}

tasks.shadowJar {
    archiveBaseName.set("BilluMusic-Forge-1.8.9")
    archiveClassifier.set("dev-shadow")
    destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
    configurations = listOf(shadowImpl)
    relocate("javazoom", "com.billu.music.deps.javazoom")
    relocate("org.jflac", "com.billu.music.deps.jflac")
    relocate("com.jcraft", "com.billu.music.deps.jcraft")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
}

val remapJar by tasks.named<net.fabricmc.loom.task.RemapJarTask>("remapJar") {
    archiveBaseName.set("BilluMusic-Forge-1.8.9")
    archiveClassifier.set("")
    input.set(tasks.shadowJar.flatMap { it.archiveFile })
    dependsOn(tasks.shadowJar)
}

tasks.assemble {
    dependsOn(remapJar)
}
