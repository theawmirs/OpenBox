import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.1.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20"
    id("org.jetbrains.compose") version "1.7.3"
}

group = "io.openbox.desktop"
version = "0.5.0"

kotlin {
    jvmToolchain(17)
}

sourceSets {
    main {
        // Reuse exact Android pure-Kotlin core directly (zero code duplication!).
        kotlin.srcDir("../android/app/src/main/kotlin/io/openbox/vpn/core")
        resources.srcDir("../android/app/src/main/assets")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.1")
    implementation("com.google.code.gson:gson:2.12.1")
    implementation("com.google.zxing:core:3.5.3")
}

compose.desktop {
    application {
        mainClass = "io.openbox.desktop.MainKt"
        jvmArgs("-Dfile.encoding=UTF-8")
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Dmg)
            modules("jdk.unsupported")
            packageName = "OpenBox"
            packageVersion = "0.5.0"
            description = "Lightweight open-source OpenVPN client powered by sing-box"
            vendor = "OpenBox"
            windows {
                menuGroup = "OpenBox"
                shortcut = true
                iconFile.set(project.file("src/main/resources/openbox.ico"))
            }
            macOS {
                dmgPackageVersion = "1.0.0"
                packageVersion = "1.0.0"
            }
        }
    }
}

// Always copy sidecar & sing-box binaries into a real bin/ directory after createDistributable.
tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        val srcBin = project.file("bin")
        val dstBin = layout.buildDirectory.dir("compose/binaries/main/app/OpenBox/bin").get().asFile
        if (dstBin.exists() && !dstBin.isDirectory) dstBin.delete()
        dstBin.mkdirs()
        if (srcBin.isDirectory) {
            srcBin.listFiles { f -> f.isFile && (f.name.endsWith(".exe") || !f.name.contains('.')) }?.forEach { f ->
                f.copyTo(dstBin.resolve(f.name), overwrite = true)
            }
        }
    }
}
