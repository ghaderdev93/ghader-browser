import java.io.File
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
}

android {
    namespace = "com.ghader.browser"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.ghader.browser"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.1"

        // Ghader's target handset is a modern ARM64 Android device.
        // Excluding unused x86 and 32-bit native GeckoView/Hev libraries
        // keeps the installable APK substantially smaller.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }

    signingConfigs {
        create("release") {
            val keystorePath = providers.environmentVariable("GHADER_KEYSTORE_PATH").orNull
            val storePasswordValue = providers.environmentVariable("GHADER_KEYSTORE_PASSWORD").orNull
            val aliasValue = providers.environmentVariable("GHADER_KEY_ALIAS").orNull
            val keyPasswordValue = providers.environmentVariable("GHADER_KEY_PASSWORD").orNull

            // Debug builds remain available without signing credentials. Release builds
            // must never silently fall back to the Android debug certificate.
            if (keystorePath != null && storePasswordValue != null &&
                aliasValue != null && keyPasswordValue != null
            ) {
                storeFile = file(keystorePath)
                storePassword = storePasswordValue
                keyAlias = aliasValue
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

}

val hevTunnelAar = layout.buildDirectory.file("generated/hev/hev-socks5-tunnel-2.20.0.aar")
val downloadHevTunnelAar by tasks.registering {
    outputs.file(hevTunnelAar)
    doLast {
        val target = hevTunnelAar.get().asFile
        if (!target.exists()) {
            target.parentFile.mkdirs()
            val partial = File(target.parentFile, target.name + ".part")
            val url = URL("https://github.com/heiher/hev-socks5-tunnel/releases/download/2.20.0/hev-socks5-tunnel.aar")
            val connection = url.openConnection()
            connection.connectTimeout = 20_000
            connection.readTimeout = 90_000
            connection.getInputStream().use { input ->
                partial.outputStream().use { output -> input.copyTo(output) }
            }
            val actual = MessageDigest.getInstance("SHA-256")
                .digest(partial.readBytes())
                .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
            check(actual == "ae8a2e96b80b4eccccd037805a4bb4a278090c89dbcae8bc6fcb7634e9a255b9") {
                "Hev SOCKS5 Tunnel AAR checksum mismatch"
            }
            check(partial.renameTo(target)) { "Could not install verified Hev AAR" }
        }
    }
}

dependencies {
    implementation(files(hevTunnelAar))
    implementation("androidx.webkit:webkit:1.12.1")
    // GeckoView is the primary browser runtime; real-device network acceptance remains a separate release gate.
    implementation("org.mozilla.geckoview:geckoview:161.0.20261130185826")
    testImplementation("junit:junit:4.13.2")
}

tasks.named("preBuild").configure {
    dependsOn(downloadHevTunnelAar)
}


// Refuse release tasks unless all signing inputs are present. Never ship a debug-signed APK.
val releaseRequested = gradle.startParameter.taskNames.any {
    it.contains("Release", ignoreCase = true)
}
if (releaseRequested) {
    val required = listOf(
        "GHADER_KEYSTORE_PATH",
        "GHADER_KEYSTORE_PASSWORD",
        "GHADER_KEY_ALIAS",
        "GHADER_KEY_PASSWORD"
    )
    val missing = required.filter { providers.environmentVariable(it).orNull.isNullOrBlank() }
    if (missing.isNotEmpty()) {
        throw GradleException(
            "Release signing is not configured. Missing environment variables: ${missing.joinToString()}"
        )
    }
}
