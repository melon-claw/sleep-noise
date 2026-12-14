const FADE_S = 40;
const NAMES = { white: '白噪音', pink: '粉红噪音', brown: '棕噪音' };
const PLAY = '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>';
const PAUSE = '<svg viewBox="0 0 24 24"><path d="M6 5h4v14H6zM14 5h4v14h-4z"/></svg>';

const $ = (s) => document.querySelector(s);
const audio = $('#audio');
const playBtn = $('#play');
const status = $('#status');
const vol = $('#vol');

const saved = JSON.parse(localStorage.getItem('sleepnoise') || '{}');
let sound = saved.sound || 'brown';
let minutes = saved.minutes ?? 60;
let volume = saved.volume ?? 0.8;
let playing = false;
let endAt = 0;        // timestamp when playback stops (0 = no timer)
let fading = false;
let ignorePauseUntil = 0; // src swaps may emit a pause event

// iOS ignores element.volume; there we fade by switching to a pre-faded file.
audio.volume = 0.5;
const canSetVolume = Math.abs(audio.volume - 0.5) < 0.01;
audio.volume = 1;
if (!canSetVolume) $('#volwrap').style.display = 'none';
vol.value = volume;

function save() {
  localStorage.setItem('sleepnoise', JSON.stringify({ sound, minutes, volume }));
}

function setLoopSrc() {
  ignorePauseUntil = Date.now() + 1500;
  audio.loop = true;
  audio.src = `audio/${sound}.wav`;
  audio.volume = canSetVolume ? volume : 1;
}

function render() {
  document.body.classList.toggle('brown', sound === 'brown');
  playBtn.innerHTML = playing ? PAUSE : PLAY;
  playBtn.classList.toggle('on', playing);
  playBtn.setAttribute('aria-label', playing ? '暂停' : '播放');
  document.querySelectorAll('#sounds button').forEach(b => b.classList.toggle('sel', b.dataset.s === sound));
  document.querySelectorAll('#timers button').forEach(b => b.classList.toggle('sel', +b.dataset.m === minutes));
  renderStatus();
}

function renderStatus() {
  if (!playing) { status.textContent = ''; return; }
  if (!endAt) { status.textContent = `${NAMES[sound]} · 持续播放`; return; }
  const left = Math.max(0, Math.round((endAt - Date.now()) / 1000));
  const h = Math.floor(left / 3600), m = Math.floor(left % 3600 / 60), s = left % 60;
  const t = (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s).padStart(2, '0');
  status.textContent = fading ? `渐弱中… ${t}` : `${NAMES[sound]} · ${t} 后关闭`;
}

function armTimer() {
  endAt = minutes > 0 ? Date.now() + minutes * 60000 : 0;
}

async function start() {
  fading = false;
  if (!audio.src || audio.src.includes('-fade') || !audio.src.includes(`/${sound}.wav`)) setLoopSrc();
  armTimer();
  try { await audio.play(); } catch (e) { status.textContent = '无法播放：' + e.message; return; }
  playing = true;
  setMediaSession();
  render();
}

function stop() {
  playing = false; fading = false; endAt = 0;
  audio.pause();
  setLoopSrc();
  if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'paused';
  render();
}

function beginFade() {
  fading = true;
  if (canSetVolume) return; // handled in tick by ramping volume
  // iOS: swap to the pre-faded file, which fades to silence over FADE_S seconds.
  audio.loop = false;
  ignorePauseUntil = Date.now() + 1500;
  audio.src = `audio/${sound}-fade.wav`;
  audio.play().catch(() => stop());
}

function tick() {
  if (!playing || !endAt) { renderStatus(); return; }
  const left = (endAt - Date.now()) / 1000;
  if (left <= 0) { stop(); return; }
  if (left <= FADE_S && !fading) beginFade();
  if (fading && canSetVolume) {
    const k = Math.max(0, left / FADE_S);
    audio.volume = volume * k * k;
  }
  renderStatus();
}
setInterval(tick, 1000);
audio.addEventListener('timeupdate', tick); // keeps firing when the screen is locked
audio.addEventListener('ended', () => { if (fading) stop(); });
audio.addEventListener('pause', () => {
  // paused from lock screen / headphones
  if (playing && !audio.ended && Date.now() > ignorePauseUntil) { playing = false; endAt = 0; fading = false; render(); }
});

function setMediaSession() {
  if (!('mediaSession' in navigator)) return;
  navigator.mediaSession.metadata = new MediaMetadata({
    title: NAMES[sound], artist: '助眠噪音',
    artwork: [{ src: 'icon-512.png', sizes: '512x512', type: 'image/png' }],
  });
  navigator.mediaSession.playbackState = 'playing';
  navigator.mediaSession.setActionHandler('play', () => start());
  navigator.mediaSession.setActionHandler('pause', () => stop());
  navigator.mediaSession.setActionHandler('stop', () => stop());
}

playBtn.onclick = () => (playing ? stop() : start());

$('#sounds').onclick = (e) => {
  const s = e.target.dataset.s; if (!s) return;
  sound = s; save();
  if (playing) {
    const keepEnd = endAt;
    fading = false; setLoopSrc();
    audio.play().then(() => { endAt = keepEnd; setMediaSession(); });
  } else setLoopSrc();
  render();
};

$('#timers').onclick = (e) => {
  if (e.target.dataset.m === undefined) return;
  minutes = +e.target.dataset.m; save();
  if (playing) {
    if (fading) { fading = false; setLoopSrc(); audio.play(); }
    armTimer();
  }
  render();
};

vol.oninput = () => {
  volume = +vol.value; save();
  if (!fading) audio.volume = volume;
};

setLoopSrc();
render();

if ('serviceWorker' in navigator) {
  navigator.serviceWorker.register('sw.js').then(() => navigator.serviceWorker.ready).then(() => {
    $('#offline').textContent = '已可离线使用';
  }).catch(() => {});
}
