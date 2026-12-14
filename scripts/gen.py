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
x = x / np.sqrt(np.mean(x ** 2)) * 10 ** (-11 / 20)   # RMS -11 dBFS (user found -16 too quiet)
# soft knee limiter: the rare peaks above 0.7 are squeezed smoothly below 1.0 (sample-wise, so the loop stays seamless)
ax = np.abs(x); knee = 0.7
x = np.where(ax < knee, x, np.sign(x) * (knee + (1 - knee) * np.tanh((ax - knee) / (1 - knee))))

def write(path, y):
    y = np.clip(y, -1, 1)
    with wave.open(path, 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((y * 32767).astype('<i2').tobytes())

write(f'{out}/brown-d.wav', x)
m = SR * FADE_S
t = np.arange(m) / m
write(f'{out}/brown-d-fade.wav', x[:m] * np.cos(t * np.pi / 2) ** 2)
