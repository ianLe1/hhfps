plugins {
    id("java-library")
    kotlin("jvm") version "2.4.21"
    id("net.neoforged.moddev") version "2.0.149"
}

group = "com.hhfps"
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
            // Headless smoke test: HHFPS_SELFTEST=true ./gradlew runServer
            val selftest = System.getenv("HHFPS_SELFTEST")
            if (!selftest.isNullOrEmpty()) {
                systemProperty("hhfps.devtools.selftest", selftest)
            }
            val selftestMap = System.getenv("HHFPS_SELFTEST_MAP")
            if (!selftestMap.isNullOrEmpty()) {
                systemProperty("hhfps.devtools.selftestmap", selftestMap)
            }
            val menuprobe = System.getenv("HHFPS_MENUPROBE")
            if (!menuprobe.isNullOrEmpty()) {
                systemProperty("hhfps.devtools.menuprobe", menuprobe)
            }
        }
    }

    mods {
        create("hhfps") {
            sourceSet(sourceSets.main.get())
        }
    }
}

// The pure gameplay math lives in core/src/main/kotlin (module :core runs its unit tests).
// It is compiled into the mod source set so the dev run classpath and the shipped jar share
// one compilation (FML's mod classloader does not see plain project() dependencies in dev).
sourceSets {
    main {
        kotlin.srcDir("core/src/main/kotlin")
    }
}

dependencies {
    // Compile-time only: the mod must run without TaCZ installed (every call is guarded by
    // ModList.isLoaded("tacz") and lives in a separate class so absent classes are never linked).
    compileOnly(files("libs/tacz-neoforge-1.21.1-1.2.0-hotfix.jar"))

    // Third-party integration mods (TaCZ / ParCool / Xaero / Plasmo Voice) are wired per-phase
    // from jars dropped into ./libs (see docs/roadmap.md P0-P6).
    //
    // Kotlin stdlib is put on the dev classpath by the Kotlin Gradle plugin. It is NOT bundled
    // into the mod jar: end users install the "kotlinforforge" library mod (bundles
    // kotlin-stdlib 2.4.21, matching the compiler version pinned above).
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
