import java.io.File
import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.ghader.browser"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.ghader.browser"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        // AGP 8.7.3's bundled lint crashes inside this detector with Kotlin 2.0.21.
        // Disable only the crashing rule; keep the rest of lint analysis enabled.
        disable += "NullSafeMutableLiveData"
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
    // GeckoView is a prebuilt Android browser-engine library from Mozilla Maven.
    // GeckoView 140 is a temporary compatibility pin for the current AGP 8.7.3 / compileSdk 35 probe; re-evaluate security updates before production.
    implementation("org.mozilla.geckoview:geckoview:140.0.20250707120347")
    testImplementation("junit:junit:4.13.2")
}

tasks.named("preBuild").configure {
    dependsOn(downloadHevTunnelAar)
}
