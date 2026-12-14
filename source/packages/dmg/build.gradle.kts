import de.undercouch.gradle.tasks.download.*
import net.legacylauncher.gradle.*
import org.apache.tools.ant.filters.*

plugins {
    base
    alias(libs.plugins.download)
    net.legacylauncher.brand
}

val jreZipDownload = "https://cdn.azul.com/zulu/bin/zulu21.32.17-ca-fx-jre21.0.2-macosx_x64.zip"
val jreZipSha256 = "49c9ab085278660c7f3236a70be07a9d15077ce6815f97239d3d3a066c6ad1dd"
val jreZipEntry = "zulu21.32.17-ca-fx-jre21.0.2-macosx_x64/zulu-21.jre"
val jreZipFile = layout.buildDirectory.file("jreZip/macOsJre.zip")

val bundleName = brand.displayName.map { "Legacy Launcher $it" }

// Use provider for configuration cache compatibility
val jreZipFileProvider = project.objects.fileProperty().value(jreZipFile)

evaluationDependsOn(projects.launcher.path)

val bootstrapJar: Configuration by configurations.creating {
    isCanBeDeclared = true
    isCanBeResolved = true
    isCanBeConsumed = false
    attributes {
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(LegacyLauncherPackaging.ATTRIBUTE, objects.named(LegacyLauncherPackaging.BOOTSTRAP_JAR))
    }
}

dependencies {
    bootstrapJar(projects.bootstrap)
}

val tokens = mapOf(
    "bundle_name" to bundleName,
    "short_brand" to brand.brand,
    "full_brand" to brand.displayName,
    "version" to projects.launcher.version
)

val verifyMacOsJre by tasks.registering(Verify::class) {
    src(jreZipFileProvider)
    algorithm("SHA-256")
    checksum(jreZipSha256)
}

val downloadMacOsJre by tasks.registering(Download::class) {
    src(jreZipDownload)
    dest(jreZipFileProvider)
    overwrite(false)
    finalizedBy(verifyMacOsJre)
}

val prepareDmgBuild by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("dmg").dir(brand.brand))

    from("TL.icns")
    from("background/background.tiff")
    from("script") {
        filter<ReplaceTokens>("tokens" to tokens)
        filteringCharset = "UTF-8"
    }

    into(bundleName.map { "$it.app/Contents" }) {
        from("contents/binary")
        from("contents/textual") {
            filter<ReplaceTokens>("tokens" to tokens)
            filteringCharset = "UTF-8"
        }

        into("Resources") {
            from("TL.icns")
        }

        into("app") {
            from(bootstrapJar) {
                rename { "bootstrap.jar" }
            }
        }

        into("runtime") {
            dependsOn(downloadMacOsJre)
            from(zipTree(downloadMacOsJre.map { it.dest })) {
                eachFile {
                    if (relativePath.segments.size <= 5) exclude()
                    else relativePath = relativePath.dropSegments(3..4)
                }
                includeEmptyDirs = false
            }
        }
    }
}

val assemble: Task by tasks.getting {
    providers.environmentVariable("DMG_ENABLED").configure { it.map { value ->
        if (value == "true") {
            dependsOn(prepareDmgBuild)
        }
    } }
    doLast {
        prepareDmgBuild.map { it.destinationDir.mkdirs() }
    }
}

fun RelativePath.dropSegments(range: IntRange): RelativePath {
    val segments = segments.filterIndexed { idx, _ ->
        idx !in range
    }
    return RelativePath(isFile, *segments.toTypedArray())
}
