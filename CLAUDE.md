# Playlist — 유튜브로 듣는 음악 앱

안드로이드 앱(주력)과 Windows PC 버전. 사용자는 한 명이고 **주로 태블릿**으로 써요.

**이어서 작업할 때는 `docs/HANDOFF.md`부터 읽어 주세요.** 지금 상태, 멈춘 작업, 아직 확인 못 한 것이 있어요.

## 사용자와 일하는 법

- 답변·커밋 설명·앱 안의 문구는 모두 **한국어**, 부드러운 해요체로 써요.
- 답은 짧게. 결과와 받는 링크, 바뀐 점 몇 줄이면 돼요. 폰으로 읽을 때가 많아요.
- 빠른 걸 좋아해요. 뜻이 분명하면 묻지 말고 바로 만들고, 오래 걸리면 중간에 한 줄 알려 주세요.
- **화면 점검(에뮬레이터·스크린샷·`ui/**` 브랜치)은 돌리지 않아요.** "보는 건 내가 할게", "화면점검 하지마"(2026-12-22).
- 컴파일과 관련 단위 시험이 통과하면 바로 `main`에 올려요. 실기기 확인은 사용자가 해요.
- 확인 못 한 부분은 못 했다고 그대로 알려 주세요.
- 기존 화면을 크게 뜯어고치지 말고 다듬어요. 난잡하면 싫어해요.
- "기능 추가할 거 있나"는 목록을 달라는 뜻이에요. 고르면 그때 만들어요.

### 정해서 뺀 기능 (다시 넣거나 제안하지 말 것)

인트로 퀴즈, 색으로 둘러보기, 청취 달력, 작년 오늘, 집중 모드, 곡 메모, 흔들어 넘기기, 베이스 진동, 스탠바이, 운전 모드, 분위기 셔플, 파형 비주얼라이저, 섞어 듣기

## 구성

| 폴더 | 내용 | 빌드 |
|---|---|---|
| `android/` | 안드로이드 앱 (Kotlin, Compose, Media3 ExoPlayer, NewPipeExtractor) | `.github/workflows/build.yml` |
| `desktop/` | Windows PC 버전 (Compose Desktop + JavaFX 오디오) | `.github/workflows/desktop.yml` |
| `tools/` | 노래방 음질 재기(`karaoke/`), 새 환경 준비(`setup/`) | |

자세한 규칙은 `.claude/rules/`에 있고, 맞는 파일을 열면 저절로 읽혀요.

- `android-map` 어떤 파일에 뭐가 있는지, 컴파일 함정
- `design` 디자인 원칙과 리퀴드 글래스
- `sound` 노래방·AI 반주·이어폰 보정
- `net` 유튜브 통로와 데이터 아끼기
- `desktop` PC 버전

**새 파일을 만들거나 화면을 고치기 전에는 해당 규칙을 먼저 읽어요.** (새 파일은 규칙이 저절로 안 읽힐 수 있어요)

## 빌드와 시험

```bash
cd android
./gradlew assembleDebug testDebugUnitTest --tests '*SoundDspTest*' -Dorg.gradle.jvmargs=-Xmx3g > /tmp/g.log 2>&1
grep -E "^e:|BUILD|FAILED" /tmp/g.log
```

- 바꾼 곳과 관련된 시험만 골라 돌려요. 결과는 파일로 받아 필요한 줄만 봐요(전부 찍으면 너무 길어요).
- `./gradlew`가 막히면 설치된 `gradle`로. SDK가 없으면 `bash tools/setup/cloud.sh --wait`(클라우드), 그래도 안 되면 `test/**` 브랜치에 push해 CI로 확인해요.
- `YTM_LIVE=1` 진짜 유튜브·모델 주소 시험, `REAL_DIR=폴더` 진짜 노래로 노래방 재기, `AI_DIR=폴더` 진짜 모델.
- `StemPlaybackTest`는 `test/**` 브랜치에 push하면 `player-test.yml`이 돌려요.
- PC: `cd desktop && ./gradlew run`

## 내보내기 (`/release`)

`main`에 push하면 바뀐 폴더에 맞는 빌드가 돌고 GitHub Release가 새 파일로 바뀌어요. 앱 안 업데이트도 이걸 읽어요.

- 안드로이드 버전: `android/app/build.gradle.kts`의 `versionCode`/`versionName` (현재 61 / "6.6.1"). 기능을 내보낼 때마다 올려요.
- PC 버전: `desktop/build.gradle.kts`의 `version`과 `packageVersion` (현재 6.6.1, 안드로이드와 번호를 맞췄어요). 둘을 같이 올려요.
- APK: https://github.com/tropi2158/ytplayer/releases/download/latest/Playlist.apk
- PC 설치: https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-setup.exe
- PC 포터블: https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-portable.zip

## 서명 키 (건드리지 말 것)

- 같은 키 하나로 계속 서명해요. 바꾸면 기존 설치본 위에 업데이트가 안 돼요.
- 키는 저장소에 없어요(`.gitignore`). CI는 Secrets `ANDROID_KEYSTORE_B64`·`ANDROID_KEYSTORE_PASSWORD`·`ANDROID_KEY_ALIAS`·`ANDROID_KEY_PASSWORD`로 서명하고, 올라가 있는 APK와 인증서가 다르면 릴리스에 올리지 않아요.
- 사용자 PC 백업: `C:\Users\acehc\Documents\playlist-keystore\`
- 예전 커밋 기록에는 키와 비밀번호가 남아 있어요(공개 저장소) — 알고 정한 일이에요.

## 기록 남기기

- 새 기능이나 사용자가 정한 취향은 맞는 `.claude/rules/` 파일에 짧게 적어요. 이 파일은 200줄을 넘기지 않아요.
- 작업을 멈추거나 끝내면 `docs/HANDOFF.md`를 고쳐요.
