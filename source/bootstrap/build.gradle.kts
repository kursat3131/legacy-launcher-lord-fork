import com.fasterxml.jackson.databind.*
import net.legacylauncher.gradle.*
import net.legacylauncher.gradle.LegacyLauncherS3UploadTask.Companion.bucketProperty
import org.gradle.nativeplatform.platform.internal.*
import org.springframework.boot.gradle.tasks.bundling.*
import java.nio.charset.*
import java.security.*

plugins {
    java
    `jvm-test-suite`
    alias(libs.plugins.javafx)
    alias(libs.plugins.buildconfig)
    alias(libs.plugins.lombok)
    alias(libs.plugins.spring.boot)
    net.legacylauncher.brand
}

val java11: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
    compileClasspath += sourceSets.main.get().output

    java {
        setSrcDirs(files("src/main/java11"))
    }
}

val dev: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().compileClasspath
    runtimeClasspath += sourceSets.main.get().runtimeClasspath
    compileClasspath += sourceSets.main.get().output
}

val boot: SourceSet by sourceSets.creating {}

sourceSets.test {
    compileClasspath += java11.compileClasspath
    runtimeClasspath += java11.runtimeClasspath
    compileClasspath += java11.output
}

val compileJava11Java by tasks.getting(JavaCompile::class) {
    options.release = 11
}

val compileTestJava by tasks.getting(JavaCompile::class) {
    options.release = 11
}

val compileDevJava by tasks.getting(JavaCompile::class) {
    val jreLegacy = providers.environmentVariable("JRE_LEGACY")
    jreLegacy.map { value ->
        if (value == "true") {
            targetCompatibility = "8"
            sourceCompatibility = "8"
        } else {
            options.release = 11
        }
    }
}

val compileBootJava by tasks.getting(JavaCompile::class) {
    targetCompatibility = "8"
    sourceCompatibility = "8"
}

dependencies {
    implementation(projects.utils)
    implementation(projects.bridge)
    implementation(projects.common)
    implementation(libs.commons.compress)
    implementation(libs.commons.io)
    implementation(libs.gson)
    implementation(libs.java.semver)
    implementation(libs.java.statsd.client)
    implementation(libs.jopt.simple)
    implementation(libs.oshi)
    implementation(libs.slf4j.api)
    implementation(libs.slf4j.simple)

    "java11CompileOnly"(projects.common) {
        capabilities {
            requireFeature("java11")
        }
    }
    "java11Implementation"(libs.bundles.dbus)
    "java11Implementation"(libs.junixsocket.core)
    "java11Implementation"(projects.dbusJavaTransportJunixsocket)
    "java11Implementation"(libs.system.theme.detector)

    testImplementation(libs.junit.jupiter.api)
    testImplementation(libs.mockito.core)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.mockito.junit.jupiter)

    "bootCompileOnly"(libs.spring.boot.loader)
}

val jar by tasks.getting(Jar::class) {
    into("META-INF/versions/11") {
        from(java11.output)
    }

    manifest.attributes(
        "Main-Class" to "net.legacylauncher.bootstrap.BootstrapStarter",
        "Multi-Release" to "true",
    )
}

val bootClasspath: Configuration by configurations.creating {
    extendsFrom(configurations.runtimeClasspath.get())
    extendsFrom(project.configurations[java11.runtimeClasspathConfigurationName])
    exclude(group = "org.openjfx")
}

val bootJar by tasks.getting(BootJar::class) {
    mainClass.set("net.legacylauncher.bootstrap.BootstrapStarter")
    classpath = files(bootClasspath, jar)
    from(boot.output)
}

val devJar by tasks.registering(Jar::class) {
    manifest.attributes(
        "Main-Class" to "net.legacylauncher.bootstrap.BootstrapDebug"
    )
    from(dev.output)
}

val processBootResources by tasks.getting(ProcessResources::class) {
    inputs.property("version", brand.version)
    inputs.property("shortBrand", brand.brand)
    inputs.property("fullBrand", brand.displayName)

    doLast {
        val meta = mapOf(
            "version" to brand.version.get(),
            "shortBrand" to brand.brand.get(),
            "brand" to brand.displayName.get(),
        )
        val file = destinationDir.resolve("META-INF/bootstrap-meta.json")
        file.parentFile.mkdirs()
        file.writer().use { writer ->
            ObjectMapper().writeValue(writer, meta)
        }
    }
}

fun ByteArray.encodeHex(): String = buildString(size * 2) {
    this@encodeHex.forEach { b ->
        append(b.toUByte().toString(16).padStart(2, '0'))
    }
}

fun generateChecksum(file: File, algorithm: String = "SHA-256"): String = file.inputStream().use { inputStream ->
    val digest = MessageDigest.getInstance(algorithm)
    val buffer = ByteArray(8192)
    var read: Int
    while (inputStream.read(buffer).also { read = it } >= 0) {
        digest.update(buffer, 0, read)
    }
    digest.digest().encodeHex()
}

buildConfig {
    className("BuildConfig")
    packageName("net.legacylauncher.bootstrap")

    useJavaOutput()

    buildConfigField("String", "SHORT_BRAND", brand.brand.map { "\"$it\"" })
    buildConfigField("String", "FULL_BRAND", brand.displayName.map { "\"$it\"" })
    buildConfigField("String", "VERSION", brand.version.map { "\"$it\"" })
}

val assemble: Task by tasks.getting {
    dependsOn(bootJar)
}

@Suppress("UnstableApiUsage")
testing {
    suites {
        val test by getting(JvmTestSuite::class) {
            useJUnitJupiter()
        }
    }
}

val bootstrapJar by configurations.consumable("bootstrapJar") {
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(LegacyLauncherPackaging.ATTRIBUTE, objects.named(LegacyLauncherPackaging.BOOTSTRAP_JAR))
    }
}

artifacts {
    add(bootstrapJar.name, bootJar)
}