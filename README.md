# Playlist

유튜브 플레이리스트를 음악 앱처럼 재생하는 플레이어예요.

- `android/` — 안드로이드 앱 → [APK 받기](https://github.com/tropi2158/ytplayer/releases/download/latest/Playlist.apk)
- `desktop/` — Windows PC 버전 → [설치 파일](https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-setup.exe) · [포터블](https://github.com/tropi2158/ytplayer/releases/download/pc-latest/Playlist-PC-portable.zip)

`main`에 push하면 GitHub Actions가 자동으로 빌드해서 위 링크를 새 버전으로 바꿔요.

## Claude Code에서 이어서 개발하기

**폰·태블릿·웹** — Claude 앱의 Code 탭이나 [claude.ai/code](https://claude.ai/code)에서 이 저장소를 골라 시작해요.

처음 한 번, 환경 설정의 네트워크(Network access)를 이렇게 맞춰 주세요. 안 맞춰도 작업은 되지만 빌드 확인을 GitHub에서 해서 느려요.

- **Limited**에 **Allow package managers** 체크
- **Allowed domains**에 `dl.google.com`과 `jitpack.io` 추가
- 유튜브 검색·추천을 고칠 때 진짜 서버 시험까지 하려면 **Full**

안드로이드 SDK는 세션이 열릴 때 저절로 준비돼요 (`tools/setup/cloud.sh`).

**PC** — `git clone https://github.com/tropi2158/ytplayer` 한 폴더에서 `claude`를 실행해요. PC에서 직접 빌드하려면 Android Studio가 필요해요. 없으면 GitHub가 빌드해요.

이렇게 말하면 돼요.

- `이어서 하자` — `docs/HANDOFF.md`를 읽고 지금 상태부터 알려 줘요
- `/stems-speed` — 멈춰 있는 AI 반주 속도 올리기
- `/karaoke-check` — 노래방 소리를 진짜 노래로 재기
- `/release` — 새 버전 내보내기
