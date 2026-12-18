import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

// droid: the Android SDK classes libri's UI code uses (android.graphics, android.os, android.util, android.content),
// declared with the SDK's package, names and signatures and implemented on Skia (skiko) and UIKit. See docs/ios/DROID.md.
plugins {
    kotlin("multiplatform")
    id("org.jetbrains.compose")
    kotlin("plugin.compose")
}

kotlin {
    iosArm64()
    val sim = iosSimulatorArm64()
    // Throwaway compile probe (only with -Pdroid.probe=kit,page,...): compiles those folders of the app against droid to
    // list what is still unresolved. Run `:droid:compileProbeKotlinIosSimulatorArm64`.
    val probe = providers.gradleProperty("droid.probe").orNull
    if (probe != null) {
        sim.compilations.create("probe") {
            associateWith(sim.compilations.getByName("main"))
            defaultSourceSet.kotlin.srcDirs(probe.split(",").map { rootProject.file("app/src/main/kotlin/libri/app/$it") })
            defaultSourceSet.dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:1.9.3")
            }
        }
    }
    // droid declares the few JVM names the app's files use without an import (Runnable), as the Kotlin package they
    // would be visible from on native; the flag lets this module declare them.
    compilerOptions {
        freeCompilerArgs.add("-Xallow-kotlin-package")
        optIn.addAll("kotlinx.cinterop.ExperimentalForeignApi", "kotlinx.cinterop.BetaInteropApi")
    }
    sourceSets {
        commonMain.dependencies {
            // The java.* types the app uses are typealiases of the ports core and engine already stand in with.
            api(project(":engine"))
            api(project(":core"))
            implementation(compose.runtime)
            implementation(compose.ui)
            implementation(compose.foundation)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Kotlin/Native tests of iOS run on Kotlin's default simulator, or on the one named by
// -Plibri.simulator=<name or UDID> (also settable in ~/.gradle/gradle.properties).
tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    providers.gradleProperty("libri.simulator").orNull?.let { device.set(it) }
}
