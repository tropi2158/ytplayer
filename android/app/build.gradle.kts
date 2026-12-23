plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.ytplaylist"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.ytplaylist"
        minSdk = 26
        targetSdk = 35
        versionCode = 56
        versionName = "6.4.1"
    }

    // 서명 키는 저장소에 넣지 않아요. CI는 GitHub Secrets에서 키 파일과 비밀번호를 받아요.
    // 로컬에서 쓰려면 키를 app/playlist.keystore에 두고 환경 변수나 ~/.gradle/gradle.properties에 값을 넣어 주세요.
    fun secret(name: String): String? = System.getenv(name) ?: (findProperty(name) as String?)
    val ksFile = file("playlist.keystore")
    val hasKey = ksFile.exists() && secret("ANDROID_KEYSTORE_PASSWORD") != null

    signingConfigs {
        if (hasKey) create("shared") {
            storeFile = ksFile
            storePassword = secret("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = secret("ANDROID_KEY_ALIAS") ?: "playlist"
            keyPassword = secret("ANDROID_KEY_PASSWORD") ?: secret("ANDROID_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        // 릴리스 빌드: 디버그 빌드보다 화면이 훨씬 부드럽게 돌아가요
        getByName("release") {
            isMinifyEnabled = false
            if (hasKey) signingConfig = signingConfigs.getByName("shared")
        }
        // 키가 없으면 디버그 빌드는 기본 디버그 키로 서명돼요 (기존 설치본 위에는 안 깔려요)
        getByName("debug") {
            if (hasKey) signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true   // NewPipeExtractor 필수
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES")
        jniLibs.excludes += setOf("lib/x86/libonnxruntime*", "lib/x86_64/libonnxruntime*", "lib/armeabi-v7a/libonnxruntime*")
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.0.4")

    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1") { exclude(module = "nativeruntime-dist-compat") } // 진짜 재생기로 곡 자리 맞추기를 시험해요 (그래픽 부품은 필요 없어요)
    testImplementation("org.json:json:20240303") // 안드로이드 org.json 은 단위 시험에서 비어 있어요

    // AI 반주: 태블릿 안에서 모델을 돌려요 (arm64만, 아래 packaging 참고)
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("androidx.media3:media3-datasource:1.4.1")

    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.palette:palette-ktx:1.0.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.guava:guava:33.2.1-android")
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
}
