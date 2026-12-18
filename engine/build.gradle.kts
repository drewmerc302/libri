// iOS port: the engine as Kotlin Multiplatform. Upstream sources stay where they are (src/main, src/test); the
// java.* stand-ins are in src/port, so the diff against upstream is imports and a handful of call sites.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
plugins { kotlin("multiplatform") }
kotlin {
    jvm { compilerOptions { jvmTarget.set(JvmTarget.JVM_17); freeCompilerArgs.add("-Xjdk-release=17") } }
    iosArm64(); iosSimulatorArm64()
    macosArm64 { binaries { test(listOf(org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType.RELEASE)) } }  // releaseTest: lock costs are measured optimized
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        commonMain { kotlin.srcDirs("src/main/kotlin", "src/port/common/kotlin") }
        jvmMain { kotlin.srcDir("src/port/jvm/kotlin") }
        appleMain { kotlin.srcDir("src/port/apple/kotlin") }
        appleTest { kotlin.srcDir("src/portNativeTest/kotlin"); dependencies { implementation(kotlin("test")) } }
        jvmTest { kotlin.srcDirs("src/test/kotlin", "src/portTest/kotlin"); dependencies { implementation("junit:junit:4.13.2"); implementation("com.ibm.icu:icu4j:79.1") } }
    }
}

// Kotlin/Native tests of iOS run on Kotlin's default simulator, or on the one named by
// -Plibri.simulator=<name or UDID> (also settable in ~/.gradle/gradle.properties).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    providers.gradleProperty("libri.simulator").orNull?.let { device.set(it) }
}
