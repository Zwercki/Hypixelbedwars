import org.apache.commons.lang3.SystemUtils

plugins {
    idea
    java
    id("gg.essential.loom") version "0.10.0.5"
    id("dev.architectury.architectury-pack200") version "0.1.3"
    id("com.gradleup.shadow") version "8.3.6"
}

val baseGroup: String by project
val mcVersion: String by project
val mod_version: String by project
val modid: String by project

project.group = baseGroup
project.version = mod_version

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(8))
}

loom {
    runConfigs {
        "client" {
            if (SystemUtils.IS_OS_MAC_OSX) {
                vmArgs.remove("-XstartOnFirstThread")
            }
        }
        remove(getByName("server"))
    }
    forge {
        pack200Provider.set(dev.architectury.pack200.java.Pack200Adapter())
    }
}

val generatedVersionDir = layout.buildDirectory.dir("generated/sources/version/java")

val generateVersionClass by tasks.registering {
    inputs.property("version", mod_version)
    outputs.dir(generatedVersionDir)
    doLast {
        val outFile = generatedVersionDir.get().file("de/squadsync/BuildInfo.java").asFile
        outFile.parentFile.mkdirs()
        outFile.writeText(
            """
            package de.squadsync;

            /**
             * Auto-generated from mod_version in gradle.properties.
             * Do not edit manually.
             */
            public final class BuildInfo {
                public static final String VERSION = "$mod_version";

                private BuildInfo() {
                }
            }
            """.trimIndent() + "\n"
        )
    }
}

sourceSets.main {
    java.srcDir(generatedVersionDir)
    output.setResourcesDir(sourceSets.main.flatMap { it.java.classesDirectory })
}

repositories {
    mavenCentral()
}

val shadowImpl: Configuration by configurations.creating {
    configurations.implementation.get().extendsFrom(this)
}

dependencies {
    minecraft("com.mojang:minecraft:1.8.9")
    mappings("de.oceanlabs.mcp:mcp_stable:22-1.8.9")
    forge("net.minecraftforge:forge:1.8.9-11.15.1.2318-1.8.9")

    shadowImpl("org.java-websocket:Java-WebSocket:1.5.7")
    shadowImpl("org.slf4j:slf4j-nop:1.7.36")
}

tasks.withType(JavaCompile::class) {
    options.encoding = "UTF-8"
    dependsOn(generateVersionClass)
}

tasks.withType(org.gradle.jvm.tasks.Jar::class) {
    archiveBaseName.set(modid)
    manifest.attributes.run {
        this["FMLCorePluginContainsFMLMod"] = "true"
        this["ForceLoadAsMod"] = "true"
    }
}

tasks.processResources {
    inputs.property("version", project.version)
    inputs.property("mcversion", mcVersion)

    filesMatching(listOf("mcmod.info")) {
        expand(inputs.properties)
    }
}

val remapJar by tasks.named<net.fabricmc.loom.task.RemapJarTask>("remapJar") {
    archiveClassifier.set("")
    from(tasks.shadowJar)
    input.set(tasks.shadowJar.get().archiveFile)
}

tasks.jar {
    archiveClassifier.set("without-deps")
    destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
}

tasks.shadowJar {
    destinationDirectory.set(layout.buildDirectory.dir("intermediates"))
    archiveClassifier.set("non-obfuscated-with-deps")
    configurations = listOf(shadowImpl)
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    relocate("org.java_websocket", "$baseGroup.deps.org.java_websocket")
    relocate("org.slf4j", "$baseGroup.deps.org.slf4j")

    exclude("META-INF/maven/**")
    exclude("META-INF/LICENSE*")
    exclude("META-INF/NOTICE*")
}

tasks.assemble.get().dependsOn(tasks.remapJar)
