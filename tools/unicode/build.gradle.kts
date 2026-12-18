// Generates the engine's Unicode tables for its iOS build, where java.lang.Character, java.text.Bidi and ICU's
// BreakIterator are not available. The engine's own code never depends on this module or on ICU4J.
//
//   ./gradlew :unicode:generate      rewrites the three tables in engine/src/port/common/kotlin/libri/engine/port/
//
// The tables follow the ICU4J version below (line breaking) and JDK 21's Character data, the JDK of the project's CI;
// Gradle needs a JDK 21 installed (org.gradle.java.installations.paths names one it does not find by itself).
plugins { kotlin("jvm") }

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies { implementation("com.ibm.icu:icu4j:79.1") }

val port = rootProject.layout.projectDirectory.dir("engine/src/port/common/kotlin/libri/engine/port")

val unicodeTables = tasks.register<JavaExec>("generateUnicode") {
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("libri.unicode.GenUnicodeKt")
    args(port.file("unicode/UnicodeTables.kt").asFile.path, port.file("linebreak/LineBreakTables.kt").asFile.path)
}
val bidiTables = tasks.register<JavaExec>("generateBidi") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("libri.unicode.GenBidiKt")
    args(port.file("bidi/BidiTables.kt").asFile.path)
}
tasks.register("generate") { dependsOn(unicodeTables, bidiTables) }
