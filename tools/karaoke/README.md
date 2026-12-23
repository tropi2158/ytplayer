# 노래방 모드(AI 없이 목소리 빼기) 재는 법

만들어 낸 시험 소리에만 맞추면 진짜 노래에서 먹먹해져요(6.3.3~6.4.2에서 그랬어요). 값을 바꾸면 꼭 진짜 노래로 재 주세요.

1. `python3 tools/karaoke/make_refs.py 폴더 노래1.mp3 노래2.wav …`
   노래마다 `이름.mix`(원곡)와 `이름.inst`(AI로 나눈 반주, 정답)가 생겨요. 둘 다 44.1kHz 스테레오 16비트 PCM, 머리말 없이.
   정답은 앱의 AI 반주보다 좋은 모델(UVR-MDX-NET-Voc_FT)로 만들어요. **노래 파일은 저장소에 올리지 않아요.**
   쓸 노래가 없으면 sherpa-onnx의 시험 노래로: `https://github.com/k2-fsa/sherpa-onnx/releases/download/source-separation-models/`의 `qi-feng-le-zh.wav`, `audio_example.wav`
2. `cd android && REAL_DIR=폴더 gradle testDebugUnitTest --tests '*karaokeOnRealSongs*'`
3. `python3 tools/karaoke/score.py 폴더`

보는 법: **고음-중음**이 0에 가까워야 먹먹하지 않아요. 목소리는 작을수록(-15dB쯤), 반주는 0에 가까울수록 좋아요.
6.4.2는 고음-중음 -3.5(어떤 노래는 -9), 6.4.3은 -0.1이에요.
