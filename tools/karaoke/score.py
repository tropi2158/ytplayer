# 노래방 모드가 진짜 노래에서 어떤지 재기 (쓰는 법은 README.md)
import glob, os, sys
import numpy as np
from scipy.signal import stft

ED = [(40, 120), (120, 250), (250, 500), (500, 1000), (1000, 2000), (2000, 4000), (4000, 8000), (8000, 15000)]
LAG = 2048  # VocalRemover.SIZE 만큼 늦게 나와요
load = lambda p: np.fromfile(p, np.int16).reshape(-1, 2).astype(float).T / 32768
F = stft(np.zeros(4096), 44100, nperseg=2048)[0]
spec = lambda x: stft(x, 44100, nperseg=2048)[2]

def score(out, mix, inst):
    n = min(out.shape[1], mix.shape[1], inst.shape[1])
    X, M, I = spec(out[:, :n]), spec(mix[:, :n]), spec(inst[:, :n]); V = M - I
    voice, back, level = [], [], []
    for a, b in ED:
        k = (F >= a) & (F < b); v, i, y = (Z[:, k].ravel() for Z in (V, I, X))
        q = np.array([[np.vdot(v, v), np.vdot(v, i)], [np.vdot(i, v), np.vdot(i, i)]])
        c = np.linalg.solve(q + 1e-9 * np.trace(q).real * np.eye(2), [np.vdot(v, y), np.vdot(i, y)])
        voice.append(20 * np.log10(abs(c[0]) + 1e-4)); back.append(20 * np.log10(abs(c[1]) + 1e-4))
        level.append(10 * np.log10((abs(X[:, k]) ** 2).sum() / (abs(M[:, k]) ** 2).sum()))
    return np.mean(voice[2:]), np.mean(back[2:5]), np.mean(back[6:]), np.mean(level[6:]) - np.mean(level[2:5])

d = sys.argv[1]
for lv in range(3):
    r = []
    for p in sorted(glob.glob(os.path.join(d, f'*.lv{lv}.out'))):
        s = p[:-len(f'.lv{lv}.out')]; q = score(load(p)[:, LAG:], load(s + '.mix'), load(s + '.inst')); r.append(q)
        print(f'세기 {lv} {os.path.basename(s):16s} 목소리 %6.1f  반주 중음 %5.1f 고음 %5.1f  고음-중음 %5.1f' % q)
    print(f'세기 {lv} 평균             목소리 %6.1f  반주 중음 %5.1f 고음 %5.1f  고음-중음 %5.1f' % tuple(np.mean(r, 0)))
