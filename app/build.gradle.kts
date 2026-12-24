import java.text.SimpleDateFormat
import java.util.Date

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Keep Gradle output out of app/, which publish.ps1 mirrors into the backup
// repo and backup.ps1 packs into the source snapshot.
layout.buildDirectory.set(rootProject.layout.projectDirectory.dir(".gradle-build/app"))

android {
    namespace = "io.github.yingxingyswx_design.wechatglass"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.yingxingyswx_design.wechatglass"
        minSdk = 24
        targetSdk = 34
        versionCode = 143
        versionName = "1.4.3-pre"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    signingConfigs {
        // Same debug certificate the module has always been signed with, so
        // the APK can update the copy already installed on the phone.
        create("moduleDebug") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("moduleDebug")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module")
    }
}

dependencies {
    compileOnly(files("libs/api-82.jar"))
    compileOnly("androidx.recyclerview:recyclerview:1.3.2")

    implementation("io.github.kyant0:backdrop:2.0.2")
    implementation("io.github.kyant0:shapes:1.2.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.compose.foundation:foundation:1.13.0")
    implementation("org.jetbrains.compose.ui:ui:1.13.0")
    implementation("org.jetbrains.compose.ui:ui-graphics:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("top.yukonga.miuix.kmp:miuix-ui:0.9.5-rc06")
    implementation("top.yukonga.miuix.kmp:miuix-preference:0.9.5-rc06")
    implementation("com.google.android.material:material:1.14.0")
}

val copyApk = tasks.register<Copy>("copyApk") {
    from(layout.buildDirectory.file("outputs/apk/release/app-release.apk"))
    into(rootProject.layout.projectDirectory.dir("out"))
    rename { "wechat-glass-1.4.3-pre.apk" }
}

// Every release ships the source archive next to the APK.
val sourceZip = tasks.register<Zip>("sourceZip") {
    from(rootProject.file("app/src")) {
        into("app/src")
    }
    from(rootProject.file("gradle")) {
        into("gradle")
    }
    from(rootProject.file("docs")) {
        into("docs")
    }
    listOf("build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradlew",
        "gradlew.bat", "README.md", "HANDOFF.md", "VERSION.md",
        "THIRD_PARTY_NOTICES.md", "LICENSE").forEach { name ->
        from(rootProject.file(name))
    }
    archiveFileName.set("wechat-glass-1.4.3-pre-source.zip")
    destinationDirectory.set(rootProject.layout.projectDirectory.dir("out"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The version also lives in ModuleVersion.java (build.ps1 has no BuildConfig),
// so both must agree or the build stops.
val verifyModuleVersion = tasks.register("verifyModuleVersion") {
    doLast {
        val expected = android.defaultConfig.versionName
        val expectedCode = android.defaultConfig.versionCode
        val source = rootProject.file(
            "app/src/main/java/com/wechatglass/ModuleVersion.java").readText()
        val name = Regex("NAME\\s*=\\s*\"([^\"]+)\"").find(source)?.groupValues?.get(1)
        val code = Regex("CODE\\s*=\\s*(\\d+)").find(source)?.groupValues?.get(1)?.toInt()
        if (name != expected || code != expectedCode) {
            throw GradleException("ModuleVersion.java (/) does not match" +
                " build.gradle.kts (/)")
        }
    }
}
tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn(verifyModuleVersion)
    finalizedBy(copyApk)
    // Hard rule: a successful build must be backed up into the git repo.
    // doLast only runs when the task actually succeeded, so a failed compile
    // never commits a half state.
    doLast {
        val script = rootProject.file("publish.ps1")
        if (!script.exists()) {
            throw GradleException("publish.ps1 not found: ${script.absolutePath}")
        }
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm").format(Date())
        val appVersion = android.defaultConfig.versionName ?: "unknown"
        val message = "build: 鑷姩澶囦唤 $appVersion @ $stamp"
        println("backup -> C:\\git\\wechat_NewUI_kairu   ($message)")
        val process = ProcessBuilder(
            "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
            "-File", script.absolutePath, "-Message", message
        ).directory(rootProject.projectDir).inheritIO().start()
        if (process.waitFor() != 0) {
            throw GradleException("backup to C:\\git\\wechat_NewUI_kairu failed")
        }
    }
}


