import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

fun loadReleaseSigning(): Properties? {
    val envFile = providers.environmentVariable("DEEPKEY_STORE_FILE").orNull?.takeIf { it.isNotBlank() }
    val envStorePassword = providers.environmentVariable("DEEPKEY_STORE_PASSWORD").orNull?.takeIf { it.isNotBlank() }
    val envAlias = providers.environmentVariable("DEEPKEY_KEY_ALIAS").orNull?.takeIf { it.isNotBlank() }
    val envKeyPassword = providers.environmentVariable("DEEPKEY_KEY_PASSWORD").orNull?.takeIf { it.isNotBlank() }
    if (envFile != null && envStorePassword != null && envAlias != null && envKeyPassword != null) {
        return Properties().apply {
            setProperty("storeFile", envFile)
            setProperty("storePassword", envStorePassword)
            setProperty("keyAlias", envAlias)
            setProperty("keyPassword", envKeyPassword)
        }
    }

    val propsFile = rootProject.file("keystore.properties")
    if (!propsFile.isFile) return null
    val props = Properties()
    propsFile.inputStream().use(props::load)
    val required = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
    if (required.any { props.getProperty(it).isNullOrBlank() }) return null
    return props
}

val releaseSigning = loadReleaseSigning()

android {
    namespace = "com.copydeep.deepkey"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.copydeep.deepkey"
        minSdk = libs.versions.minSdk.get().toInt()
        // Intentionally pinned to Android 16 (API 36) while compileSdk tracks
        // Android 17 (API 37, required by androidx.core:core-ktx 1.19.1).
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = libs.versions.appVersionCode.get().toInt()
        versionName = libs.versions.appVersionName.get()
        resValue("string", "app_build_date", libs.versions.appBuildDate.get())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        resValues = true
    }

    bundle {
        language {
            // In-app language switcher (EN/ZH) requires both locales in any AAB.
            enableSplit = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                val rawPath = releaseSigning.getProperty("storeFile")
                val resolved = File(rawPath).let { if (it.isAbsolute) it else rootProject.file(rawPath) }
                storeFile = resolved
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
    }

    compileOptions {
        val javaVersion = JavaVersion.toVersion(libs.versions.jvmTarget.get())
        sourceCompatibility = javaVersion
        targetCompatibility = javaVersion
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // targetSdk = 36 is intentional (see defaultConfig comment).
        disable += "OldTargetApi"
    }

    buildFeatures {
        buildConfig = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    androidResources {
        // rime-ice-prebuilt.zip is already DEFLATE-compressed at level 9;
        // storing it uncompressed avoids double-decompression overhead on first launch.
        noCompress += "zip"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.jvmTarget.get()))
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
}
