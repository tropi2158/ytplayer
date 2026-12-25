import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}

group = "com.example.playlist"
version = "1.5.0"

// AI 엔진에서 윈도우용만 골라 담아요 (다 넣으면 설치 파일이 90MB 넘게 커져요)
val ort by configurations.creating
val ortWin by tasks.registering(Zip::class) {
    from({ ort.map { zipTree(it) } }) { exclude("**/linux-*/**", "**/osx-*/**", "**/*.pdb", "**/*.lib") }
    archiveFileName.set("onnxruntime-win.jar")
    destinationDirectory.set(layout.buildDirectory.dir("ort"))
}

dependencies {
    ort("com.microsoft.onnxruntime:onnxruntime:1.22.0")
    implementation(files(ortWin))
    // m4a(AAC) 풀기 (반주를 만들 때)
    implementation("com.tianscar.javasound:javasound-aac:0.9.8")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")

    // -Pnp=v0.26.5 처럼 바꿔 넣으면 다른 버전으로 점검할 수 있어요 (extractCheck 용)
    implementation("com.github.TeamNewPipe:NewPipeExtractor:${findProperty("np") ?: "v0.27.1"}")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")

    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")

    // 유튜브 오디오(m4a)를 표준 형태로 다시 묶어 재생 호환성을 높임
    implementation("org.mp4parser:isoparser:1.9.56")
    implementation("org.mp4parser:muxer:1.9.56")

    // 오디오 재생 (JavaFX Media, Windows용)
    val fx = "21.0.5"
    listOf("base", "graphics", "media").forEach { implementation("org.openjfx:javafx-$it:$fx:win") }
}

kotlin {
    jvmToolchain(17)
}

// 음원 찾기와 반주 계산은 안드로이드와 같은 파일을 그대로 써요 (화면·안드로이드 코드가 없는 것만)
val shared by tasks.registering(Sync::class) {
    from("../android/app/src/main/java/com/example/ytplaylist") {
        include("Net.kt", "Ytm.kt", "YtWeb.kt", "SongTools.kt", "TitleClean.kt", "Separate.kt", "SoundDsp.kt")
    }
    into(layout.buildDirectory.dir("shared"))
}
sourceSets.main { kotlin.srcDir(shared) }

// 실제 유튜브에서 오디오 주소를 뽑아 보는 점검 (.github/workflows/extract-check.yml)
tasks.register<JavaExec>("extractCheck") {
    group = "verification"
    mainClass.set("com.example.playlist.ExtractCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Dfile.encoding=UTF-8")
}

// 점검 프로그램을 실행 파일 묶음으로 (CI 아티팩트 → 로컬 PC에서 java -cp "probe/*" 로 실행)
tasks.register<Sync>("probeDist") {
    from(tasks.named("jar"))
    from(configurations.named("runtimeClasspath"))
    into(layout.buildDirectory.dir("probe"))
}

compose.desktop {
    application {
        mainClass = "com.example.playlist.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g")
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "Playlist"
            packageVersion = "1.5.0"
            description = "YouTube playlist music player"
            vendor = "tropicalgd2158"
            includeAllModules = true
            windows {
                iconFile.set(project.file("icon.ico"))
                menu = true
                menuGroup = "Playlist"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6f1c2a2e-4b7d-4a8e-9b51-3d7e2f0c9a11"
            }
        }
    }
}
