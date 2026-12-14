"""Generate the brown-noise loop and its pre-faded tail.

FFT-shaped noise is circular, so the 60 s buffer loops with no seam.
Usage: python3 scripts/gen.py audio
"""
import numpy as np, wave, sys, os
SR = 11025        # content is low-passed at 450 Hz, so 11 kHz loses nothing audible
LOOP_S = 300      # 5-minute loop: any loop restart gap happens once per 5 min
FADE_S = 40
CUTOFF_HZ = 450   # low-pass: deeper, "slower" sound (user picked version B)
SEED = 7
out = sys.argv[1]
os.makedirs(out, exist_ok=True)

n = SR * LOOP_S
rng = np.random.default_rng(SEED)
spec = np.fft.rfft(rng.standard_normal(n))
f = np.fft.rfftfreq(n, 1 / SR); f[0] = 1
g = 1 / f
g[f < 20] = 0
g *= 1 / np.sqrt(1 + (f / CUTOFF_HZ) ** 4)
x = np.fft.irfft(spec * g, n)
x = x / np.sqrt(np.mean(x ** 2)) * 10 ** (-16 / 20)

def write(path, y):
    y = np.clip(y, -1, 1)
    with wave.open(path, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((y * 32767).astype('<i2').tobytes())

# 30 ms fade at both ends: where a player leaves a tiny gap at the loop point,
# it sounds like a soft dip instead of a click.
k = int(SR * 0.03)
ramp = np.sin(np.linspace(0, np.pi / 2, k)) ** 2
y = x.copy(); y[:k] *= ramp; y[-k:] *= ramp[::-1]
write(f'{out}/brown-c.wav', y)
m = SR * FADE_S
t = np.arange(m) / m
write(f'{out}/brown-c-fade.wav', x[:m] * np.cos(t * np.pi / 2) ** 2)
