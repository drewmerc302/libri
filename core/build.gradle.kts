// iOS port: core as Kotlin Multiplatform, the same way :engine is. Upstream sources stay in src/main/kotlin; the
// java.* stand-ins are in src/port (same names as the Java APIs, imported with `libri.core.port.*`).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins { kotlin("multiplatform") }
kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") } }
    iosArm64(); iosSimulatorArm64(); macosArm64()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        commonMain {
            kotlin.srcDirs("src/main/kotlin", "src/port/common/kotlin")
            dependencies { implementation(project(":engine")) }
        }
        jvmMain {
            kotlin.srcDir("src/port/jvm/kotlin")
            // The pairing's models. On iOS the app's bundle has the same folder (iosApp/project.yml).
            resources.srcDir("src/main/resources")
        }
        appleMain { kotlin.srcDir("src/port/apple/kotlin") }
        commonTest { dependencies { implementation(kotlin("test")) } }
        jvmTest { kotlin.srcDir("src/test/kotlin"); resources.srcDir("src/test/resources"); dependencies { implementation("junit:junit:4.13.2") } }
    }
}

// The date and collation tests pin their zones in code; the locale they compare in is English, pinned here on the JVM.
tasks.withType<Test>().configureEach {
    systemProperty("user.language", "en")
    systemProperty("user.country", "US")
    // A class to a process, some side by side, as the app's: the pairing's take minutes.
    maxParallelForks = 3
}

// Kotlin/Native tests of iOS run on Kotlin's default simulator, or on the one named by
// -Plibri.simulator=<name or UDID> (also settable in ~/.gradle/gradle.properties).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    providers.gradleProperty("libri.simulator").orNull?.let { device.set(it) }
}

// UnusedMembersTest reads :desk as compiled classes when they are built, and as source text when not. The port's
// Thread.isDaemon entry holds only with the classes, so the JVM tests wait for them.
tasks.named("jvmTest") { dependsOn(":desk:classes") }
