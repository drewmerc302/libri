// Libri, native. The arrows only ever point down this list:
//   :app    Android: the screens, the page view, the phone behind its interfaces
//   :ios    iOS: :app's own sources, compiled against :droid, plus the iOS forks of its platform files
//   :droid  the Android APIs :app uses, for iOS, on Skia and UIKit
//   :desk   a desktop tool for working on the engine without a phone
//   :core   what the app knows (library, stats, settings…), pure Kotlin (JVM and iOS)
//   :engine book in, pages out, pure Kotlin (JVM and iOS)
//   :unicode  generates the engine's Unicode tables for iOS (tools/unicode)
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "libri"
include(":engine", ":core", ":desk", ":droid", ":ios", ":unicode")
project(":unicode").projectDir = file("tools/unicode")

// :app needs an Android SDK (ANDROID_HOME, or sdk.dir in local.properties). A checkout without one,
// such as a Mac that only builds the iOS app, leaves :app out instead of failing to configure.
val localSdk = file("local.properties").takeIf { it.isFile }?.let { f ->
    java.util.Properties().apply { f.inputStream().use { load(it) } }.getProperty("sdk.dir")
}
if (System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null || localSdk != null) {
    include(":app")
} else {
    logger.lifecycle("No Android SDK found (ANDROID_HOME or local.properties sdk.dir): building without :app.")
}
