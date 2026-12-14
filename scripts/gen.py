import numpy as np, wave, sys, os
SR = 22050
LOOP_S = 60
FADE_S = 40
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
rng = np.random.default_rng(42)

def shaped(n, kind):
    # FFT-shaped noise is circular, so the buffer loops with no seam.
    spec = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    f[0] = 1
    if kind == 'white':
        g = np.ones_like(f)
    elif kind == 'pink':
        g = 1 / np.sqrt(f)
    else:  # brown
        g = 1 / f
    g[f < 20] = 0  # remove sub-audio rumble / DC
    # gentle top-end roll-off so it is softer for sleep
    g *= 1 / np.sqrt(1 + (f / 9000) ** 4)
    x = np.fft.irfft(spec * g, n)
    x /= np.sqrt(np.mean(x ** 2))
    return x * 10 ** (-16 / 20)  # RMS -16 dBFS

def write(path, x):
    x = np.clip(x, -1, 1)
    with wave.open(path, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((x * 32767).astype('<i2').tobytes())

for kind in ['white', 'pink', 'brown']:
    x = shaped(SR * LOOP_S, kind)
    write(f'{out}/{kind}.wav', x)
    n = SR * FADE_S
    t = np.arange(n) / n
    write(f'{out}/{kind}-fade.wav', x[:n] * np.cos(t * np.pi / 2) ** 2)
    print(kind, np.abs(x).max())
