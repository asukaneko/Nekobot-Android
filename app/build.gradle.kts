plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.nekobot.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nekobot.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 79
        versionName = "0.9.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // 内置 Linux 沙盒当前使用 arm64 PRoot�?
            abiFilters += providers.gradleProperty("nekobot.testAbi").getOrElse("arm64-v8a")
        }
        vectorDrawables { useSupportLibrary = true }
    }

    // Release 固定使用�?Windows 构建证书，保证可覆盖安装已发布版本�?
    // 密钥文件仅保存在本地 .signing/ 目录，不纳入 Git�?
    //
    // 口令优先从环境变�?/ local.properties 读取（CI 场景），缺省回退到历史值以保持
    // 本地构建与已发布 APK 的签名一致。要更换发布密钥属于产品决策：一旦换密钥�?
    // 老用户无法覆盖安装，必须先确认再改�?
    val legacyStoreFile = rootProject.file(".signing/legacy-debug.keystore")
    // 直接按行解析 local.properties，避免在 Kotlin DSL 中引�?java.util.Properties�?
    val localProps: Map<String, String> = rootProject.file("local.properties")
        .takeIf { it.isFile }
        ?.readLines()
        ?.mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@mapNotNull null
            val separator = trimmed.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            trimmed.substring(0, separator).trim() to trimmed.substring(separator + 1).trim()
        }
        ?.toMap()
        .orEmpty()
    fun signingValue(key: String, fallback: String): String {
        System.getenv("NEKOBOT_SIGNING_${key.uppercase()}")?.takeIf { it.isNotBlank() }?.let { return it }
        localProps["nekobot.signing.$key"]?.takeIf { it.isNotBlank() }?.let { return it }
        return fallback
    }

    signingConfigs {
        create("legacyRelease") {
            storeFile = legacyStoreFile
            storePassword = signingValue("storePassword", "android")
            keyAlias = signingValue("keyAlias", "androiddebugkey")
            keyPassword = signingValue("keyPassword", "android")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("legacyRelease")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlinOptions {
        jvmTarget = "21"
    }
    buildFeatures {
        compose = true
    }
    sourceSets.getByName("androidTest").assets.srcDir("$projectDir/schemas")
    androidResources {
        // tom_roush pdfbox �?afm 资源�?Windows 上压缩时会导致路径异常，跳过压缩
        noCompress += listOf("afm", "ttf", "otf", "pfb")
    }
    packaging {
        jniLibs {
            // PRoot 需要以真实可执行文件存在于 nativeLibraryDir�?
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.incremental", "true")
    // 保持现有�?Java 代码生成方式，适配新版 KSP�?
    arg("room.generateKotlin", "false")
}

dependencies {
    implementation(project(":lianxu"))
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.41.2.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.backdrop)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.gson)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.gif)
    implementation(libs.coil.svg)
    implementation(libs.socket.io.client) {
        // 排除冲突�?org.json（Android 系统自带�?
        exclude(group = "org.json", module = "json")
    }
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.work.runtime.ktx)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    ksp(libs.androidx.room.compiler)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}
