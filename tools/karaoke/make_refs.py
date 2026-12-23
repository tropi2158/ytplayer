# 노래 파일에서 재기용 이름.mix(원곡)와 이름.inst(정답 반주)를 만들기
#   python3 tools/karaoke/make_refs.py 폴더 노래1 노래2 ...
# ffmpeg, numpy, onnxruntime이 필요해요 (pip install numpy onnxruntime). 모델(64MB)은 처음 한 번 받아요.
import hashlib, os, subprocess, sys, urllib.request
import numpy as np
import onnxruntime as ort

URL = 'https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/UVR-MDX-NET-Voc_FT.onnx'
SHA = '534b2070fcc7df514b13ef660dc8cbb328679c2374d04354a5c42bb14ecce111'
N, HOP = 7680, 1024

def model():
    p = os.path.expanduser('~/.cache/ytplayer/UVR-MDX-NET-Voc_FT.onnx')
    if not os.path.exists(p):
        os.makedirs(os.path.dirname(p), exist_ok=True); urllib.request.urlretrieve(URL, p + '.part')
        if hashlib.sha256(open(p + '.part', 'rb').read()).hexdigest() != SHA: sys.exit('받은 모델이 온전하지 않아요')
        os.replace(p + '.part', p)
    ort.set_default_logger_severity(3)
    return ort.InferenceSession(p, providers=['CPUExecutionProvider'])

def vocals(s, x):
    """목소리만 뽑기. x: [2, 길이], -1..1"""
    name, (_, _, bins, times) = s.get_inputs()[0].name, s.get_inputs()[0].shape
    size, trim = HOP * (times - 1), N // 2; step = size - 2 * trim
    w = np.hanning(N + 1)[:-1].astype(np.float32); env = np.zeros(size + N, np.float32)
    for k in range(times): env[k * HOP:k * HOP + N] += w * w
    pad = np.concatenate([np.zeros((2, trim), np.float32), x, np.zeros((2, size), np.float32)], 1); out = np.zeros_like(pad)
    idx = np.arange(times)[:, None] * HOP + np.arange(N)
    for t in range(0, x.shape[1], step):
        c = pad[:, t:t + size]; c = np.pad(c, ((0, 0), (0, size - c.shape[1])))
        X = np.fft.rfft(np.pad(c, ((0, 0), (N // 2, N // 2)), mode='reflect')[:, idx] * w, axis=-1)[..., :bins]
        i = np.stack([X[0].real.T, X[0].imag.T, X[1].real.T, X[1].imag.T])[None].astype(np.float32)
        y = s.run(None, {name: i})[0][0]; Z = np.zeros((2, times, N // 2 + 1), np.complex64)
        for ch in range(2): Z[ch, :, :bins] = (y[ch * 2] + 1j * y[ch * 2 + 1]).T
        f = np.fft.irfft(Z, axis=-1).astype(np.float32) * w; o = np.zeros((2, size + N), np.float32)
        for k in range(times): o[:, k * HOP:k * HOP + N] += f[:, k]
        o = (o / np.maximum(env, 1e-6))[:, N // 2:N // 2 + size]; e = min(step, out.shape[1] - t - trim)
        out[:, t + trim:t + trim + e] = o[:, trim:trim + e]
    return out[:, trim:trim + x.shape[1]]

if len(sys.argv) < 3: sys.exit('쓰는 법: python3 tools/karaoke/make_refs.py 폴더 노래1 노래2 ...')
d = sys.argv[1]; os.makedirs(d, exist_ok=True); s = model()
for p in sys.argv[2:]:
    raw = subprocess.run(['ffmpeg', '-v', 'error', '-i', p, '-ac', '2', '-ar', '44100', '-f', 's16le', '-'], stdout=subprocess.PIPE, check=True).stdout
    x = np.frombuffer(raw, np.int16).reshape(-1, 2).T.astype(np.float32) / 32768; inst = x - vocals(s, x)
    q = os.path.join(d, os.path.splitext(os.path.basename(p))[0])
    open(q + '.mix', 'wb').write(raw); np.clip(inst * 32767, -32768, 32767).astype(np.int16).T.tofile(q + '.inst'); print('만들었어요', q, f'{x.shape[1] / 44100:.0f}초')
