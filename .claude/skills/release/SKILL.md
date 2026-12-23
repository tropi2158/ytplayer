---
name: release
description: 앱을 새 버전으로 내보내기(버전 올리기, 커밋, main에 push, 빌드 확인, 받는 링크 알려 주기). 기능이나 수정이 끝나서 사용자가 태블릿에서 받아 볼 수 있게 할 때 써요.
---

# 새 버전 내보내기

`main`에 push하면 곧바로 사용자에게 나가는 APK가 바뀌어요. 아래 순서를 지켜 주세요.

1. **확인**: 컴파일과 관련 단위 시험이 통과했는지 봐요. 화면 점검은 돌리지 않아요.
   노래방 계산(`VocalRemover`)을 바꿨으면 `/karaoke-check`, 모델 주소를 바꿨으면 `YTM_LIVE=1 … --tests '*SeparateTest*'`까지.
2. **버전**: 안드로이드는 `android/app/build.gradle.kts`의 `versionCode`(+1)와 `versionName`. 앱 안 업데이트가 `versionCode`를 비교하니 안 올리면 사용자에게 안 떠요.
   PC는 `desktop/build.gradle.kts`의 `version`과 `packageVersion`.
   `CLAUDE.md`의 "현재 …"도 같이 고쳐요.
3. **기록**: 새로 알게 된 규칙은 `.claude/rules/`에, 상태는 `docs/HANDOFF.md`에.
4. **커밋**: 첫 줄이 앱 안 업데이트 안내에 그대로 보여요. `6.5: 무엇이 좋아졌는지`처럼 사용자 말로 짧게 쓰고, 본문은 `- ` 몇 줄.
5. **올리기**: `git push origin HEAD:main`
6. **지켜보기**: 보통 몇 분 걸려요.
   ```bash
   gh run list -R tropi2158/ytplayer -w build.yml -c "$(git rev-parse HEAD)"   # PC는 desktop.yml
   gh run watch 번호 -R tropi2158/ytplayer --exit-status
   gh run view 번호 -R tropi2158/ytplayer --log-failed | grep "e: file"         # 실패했을 때 오류 줄만
   ```
7. **나갔는지 확인**: `gh api repos/tropi2158/ytplayer/releases/tags/latest --jq .body`에 새 `versionCode`가 보여야 끝난 거예요. (PC는 태그 `pc-latest`)
8. **알리기**: 받는 링크, 바뀐 점 몇 줄, 실기기에서 확인 못 한 것.

막혔을 때

- "서명 인증서가 달라요"로 멈추면 올리지 말고 사용자에게 알려요. 키나 그 확인 단계를 바꿔서 넘어가지 않아요.
- `gh`에서 GraphQL이 막히면(`gh pr` 등) `gh api repos/tropi2158/ytplayer/…`로 해요.
