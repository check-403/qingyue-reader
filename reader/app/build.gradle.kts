import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 固定签名：以前用本机 ~/.android/debug.keystore，机器一换/keystore 一重建，
// 已安装的包就再也升不上去（INSTALL_FAILED_UPDATE_INCOMPATIBLE，只能卸载重装）。
// 这里把签名库放到工程内，debug 和 release 都用它，保证每次构建出来的证书一致。
val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val hasQingyueKeystore = keystorePropsFile.exists()
val keystoreProps = Properties().apply {
    if (hasQingyueKeystore) keystorePropsFile.inputStream().use { load(it) }
}
if (!hasQingyueKeystore) {
    logger.lifecycle(
        "未找到 ${keystorePropsFile.path}，debug / release 将回退使用默认 debug 签名" +
            "（正式发布请参考 reader/keystore.properties.example）"
    )
}

android {
    namespace = "com.qingye.reader"
    compileSdk = 34

    signingConfigs {
        if (hasQingyueKeystore) {
            create("qingyue") {
                val storeFileName = keystoreProps.getProperty("storeFile")
                    ?.takeIf { it.isNotBlank() }
                    ?: error("${keystorePropsFile.path} 缺少 storeFile 配置")
                val resolvedStoreFile = rootProject.file("keystore/$storeFileName")
                check(resolvedStoreFile.exists()) {
                    "找不到签名库文件：${resolvedStoreFile.path}"
                }
                storeFile = resolvedStoreFile
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    defaultConfig {
        applicationId = "com.qingye.reader"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.0.10"
        vectorDrawables { useSupportLibrary = true }
        // 内置离线语音只带 arm64：sherpa-onnx 的 so 合计 25MB，4 个 ABI 全带会翻三倍。
        // 32 位设备会装不上，这在本项目的目标机型上可以接受。
        ndk { abiFilters += "arm64-v8a" }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        // onnx 权重本身几乎不可压缩，noCompress 省掉首次解压，直接流式拷贝
        noCompress += "onnx"
    }

    buildTypes {
        debug {
            if (hasQingyueKeystore) {
                signingConfig = signingConfigs.getByName("qingyue")
            }
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (hasQingyueKeystore) {
                signingConfigs.getByName("qingyue")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true
        buildConfig = true
    }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.8" }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
    }
}

// 内置离线语音的运行时与模型约 45MB，不入库（见 scripts/fetch-tts-assets.sh）。
// 缺文件时让构建直接失败并给出命令，避免打出「能装但没声音」的包。
val ttsRequiredFiles = listOf(
    "src/main/jniLibs/arm64-v8a/libsherpa-onnx-jni.so",
    "src/main/jniLibs/arm64-v8a/libonnxruntime.so",
    "src/main/assets/tts/zh_CN-xiao_ya-medium.onnx",
    "src/main/assets/tts/lexicon.txt",
    "src/main/assets/tts/tokens.txt",
).map { file(it) }

val checkTtsAssets = tasks.register("checkTtsAssets") {
    group = "verification"
    description = "确认内置离线语音的二进制约 45MB）已就位"
    inputs.files(ttsRequiredFiles)
    doFirst {
        val missing = ttsRequiredFiles.filterNot { it.exists() }
        check(missing.isEmpty()) {
            val list = missing.joinToString("\n") { "  - ${it.path.removePrefix(projectDir.path + "/")}" }
            "内置离线语音缺少 ${missing.size} 个文件：\n$list\n\n" +
                "请先在本仓库根目录执行：\n  ./scripts/fetch-tts-assets.sh"
        }
    }
}

tasks.named("preBuild") { dependsOn(checkTtsAssets) }

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation(platform("androidx.compose:compose-bom:2024.02.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("net.sf.kxml:kxml2:2.3.0")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test:runner:1.5.2")
}
