plugins {
    id("java-library")
    kotlin("jvm") version "2.4.21"
    id("net.neoforged.moddev") version "2.0.149"
}

group = "com.hhpps"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
    maven("https://maven.neoforged.net/releases")
}

neoForge {
    // Minecraft 1.21.1 / NeoForge 21.1.x
    version = "21.1.268"

    runs {
        create("client") {
            client()
        }
        create("server") {
            server()
        }
    }

    mods {
        create("hhpps") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    // Pure gameplay math lives in :core (no Minecraft imports, unit-tested offline via ./gradlew :core:test).
    implementation(project(":core"))

    // Third-party integration mods (TaCZ / ParCool / Xaero / Plasmo Voice) are wired per-phase
    // from jars dropped into ./libs (see docs/roadmap.md P0-P6).
    //
    // Kotlin stdlib is put on the dev classpath by the Kotlin Gradle plugin. It is NOT bundled
    // into the mod jar: end users install the "kotlinforforge" library mod (bundles
    // kotlin-stdlib 2.4.21, matching the compiler version pinned above).
}

// Bundle :core classes into the mod jar (pure Kotlin, tiny) so the shipped artifact is self-contained.
tasks.jar {
    from(project(":core").sourceSets.main.get().output)
}

tasks.withType<ProcessResources>().configureEach {
    val expandProps = mapOf("version" to project.version.toString())
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(expandProps)
    }
}
// Dev runs: jars dropped into ./libs (e.g. kotlinforforge-5.13.0-all.jar) are synced into run/mods/.
val syncDevMods = tasks.register<Copy>("syncDevMods") {
    from(layout.projectDirectory.dir("libs")) { include("*.jar") }
    into(layout.projectDirectory.dir("run/mods"))
}

tasks.matching { it.name == "runServer" || it.name == "runClient" }.configureEach {
    dependsOn(syncDevMods)
}
