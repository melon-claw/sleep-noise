const FADE_S = 40;
const PRESETS = [0, 30, 600];
const PLAY = '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>';
const PAUSE = '<svg viewBox="0 0 24 24"><path d="M6 5h4v14H6zM14 5h4v14h-4z"/></svg>';
const VERSION = 'v8';
const LOOP_SRC = 'audio/brown-c.wav';
const FADE_SRC = 'audio/brown-c-fade.wav';

const T = {
  zh: {
    title: '助眠噪音', sound: '棕噪音', none: '不定时', custom: '自定义', min: '分钟', ok: '确定',
    h: (n) => `${n} 小时`, m: (n) => `${n} 分`, hm: (h, m) => `${h} 小时 ${m} 分`,
    timer: (t) => `定时 ${t}`, endless: '持续播放', left: (t) => `${t} 后关闭`, fading: (t) => `渐弱中… ${t}`,
    offline: '已可离线使用', fail: '无法播放：', play: '播放棕噪音', pause: '暂停', toggle: 'EN',
    toggleLabel: 'Switch to English', toggleLang: 'en', timers: '定时关闭', customLabel: '自定义定时（分钟）',
    started: '开始播放', sep: '，', stopped: '已停止',
  },
  en: {
    title: 'Sleep Noise', sound: 'Brown noise', none: 'No timer', custom: 'Custom', min: 'min', ok: 'Set',
    h: (n) => `${n} h`, m: (n) => `${n} min`, hm: (h, m) => `${h} h ${m} min`,
    timer: (t) => `Timer ${t}`, endless: 'Playing', left: (t) => `Stops in ${t}`, fading: (t) => `Fading out… ${t}`,
    offline: 'Available offline', fail: 'Cannot play: ', play: 'Play brown noise', pause: 'Pause', toggle: '中文',
    toggleLabel: '切换到中文', toggleLang: 'zh-CN', timers: 'Sleep timer', customLabel: 'Custom timer (minutes)',
    started: 'Playing', sep: ', ', stopped: 'Stopped',
  },
};
const $ = (s) => document.querySelector(s);
const audio = $('#audio');
const playBtn = $('#play');
const status = $('#status');
const customBtn = $('#customBtn');
const customForm = $('#custom');
const customMin = $('#customMin');
const live = $('#live');
function announce(msg) { live.textContent = ''; setTimeout(() => { live.textContent = msg; }, 50); }

let saved = {};
try { saved = JSON.parse(localStorage.getItem('sleepnoise') || '{}'); } catch (e) {}
let minutes = saved.minutes ?? 600;
let lang = saved.lang === 'en' ? 'en' : 'zh';
const L = () => T[lang];
let swReady = false;
let playing = false;
let endAt = 0;        // timestamp when playback stops (0 = no timer)
let fading = false;
let ignorePauseUntil = 0; // src swaps may emit a pause event

// iOS ignores element.volume; there we fade by switching to a pre-faded file.
audio.volume = 0.5;
const canSetVolume = Math.abs(audio.volume - 0.5) < 0.01;
audio.volume = 1;

// Gapless mode (Android/desktop): <audio loop> leaves a tiny pause at the loop point in
// Chrome, so loop the decoded buffer in Web Audio instead and feed it to the <audio>
// element through a MediaStream; lock-screen controls and background play keep working.
// iOS (canSetVolume false) keeps the plain file loop.
let wa = canSetVolume && 'AudioContext' in window && 'srcObject' in audio;
let ctx, dest, buf, src, bufPromise;
if (wa) {
  try {
    try { ctx = new AudioContext({ sampleRate: 11025 }); } catch (e) { ctx = new AudioContext(); }
    dest = ctx.createMediaStreamDestination();
  } catch (e) { wa = false; }
}
function loadBuffer() {
  if (!bufPromise) {
    bufPromise = fetch(LOOP_SRC).then(r => r.arrayBuffer()).then(a => ctx.decodeAudioData(a)).then(b => (buf = b));
    bufPromise.catch(() => { bufPromise = null; });
  }
  return bufPromise;
}
if (wa) loadBuffer().catch(() => {});

function stopSource() {
  if (src) { try { src.stop(); } catch (e) {} src.disconnect(); src = null; }
  if (ctx && ctx.state === 'running') ctx.suspend();
}

function save() {
  try { localStorage.setItem('sleepnoise', JSON.stringify({ minutes, lang })); } catch (e) {}
}

function setLoopSrc() {
  ignorePauseUntil = Date.now() + 1500;
  audio.volume = 1;
  if (wa) return;
  audio.loop = true;
  audio.src = LOOP_SRC;
  audio.volume = 1;
}

function fmtMin(m) {
  if (m % 60 === 0) return L().h(m / 60);
  if (m > 60) return L().hm(Math.floor(m / 60), m % 60);
  return L().m(m);
}

function render() {
  const t = L();
  document.documentElement.lang = lang === 'zh' ? 'zh-CN' : 'en';
  document.title = t.title;
  $('#lang').textContent = t.toggle;
  $('#lang').lang = t.toggleLang;
  $('#lang').setAttribute('aria-label', t.toggleLabel);
  $('#title').textContent = t.title;
  $('#timersLabel').textContent = t.timers;
  $('#customLabel').textContent = t.customLabel;
  document.querySelectorAll('#timers button[data-m]').forEach(b => { b.textContent = +b.dataset.m ? fmtMin(+b.dataset.m) : t.none; });
  customMin.placeholder = t.min;
  $('#custom span').textContent = t.min;
  $('#custom button').textContent = t.ok;
  $('#offline').textContent = (swReady ? t.offline + ' · ' : '') + VERSION;
  playBtn.innerHTML = playing ? PAUSE : PLAY;
  playBtn.classList.toggle('on', playing);
  playBtn.setAttribute('aria-label', playing ? L().pause : L().play);
  document.querySelectorAll('#timers button[data-m]').forEach(b => { const on = +b.dataset.m === minutes; b.classList.toggle('sel', on); b.setAttribute('aria-pressed', on); });
  const isCustom = !PRESETS.includes(minutes);
  customBtn.classList.toggle('sel', isCustom);
  customBtn.setAttribute('aria-expanded', customForm.classList.contains('show'));
  customBtn.textContent = isCustom ? fmtMin(minutes) : L().custom;
  renderStatus();
}

function renderStatus() {
  const L_ = L();
  if (!playing) { status.textContent = minutes ? L_.timer(fmtMin(minutes)) : L_.none; return; }
  if (!endAt) { status.textContent = L_.endless; return; }
  const left = Math.max(0, Math.round((endAt - Date.now()) / 1000));
  const h = Math.floor(left / 3600), m = Math.floor(left % 3600 / 60), s = left % 60;
  const t = (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s).padStart(2, '0');
  status.textContent = fading ? L_.fading(t) : L_.left(t);
}

function armTimer() {
  endAt = minutes > 0 ? Date.now() + minutes * 60000 : 0;
}

async function start() {
  fading = false;
  if (wa) {
    try {
      const resumed = ctx.resume();
      await loadBuffer();
      await resumed;
      if (!src) {
        src = ctx.createBufferSource();
        src.buffer = buf; src.loop = true;
        src.connect(dest); src.start();
      }
      if (audio.srcObject !== dest.stream) { ignorePauseUntil = Date.now() + 1500; audio.srcObject = dest.stream; }
      audio.volume = 1;
    } catch (e) {
      // fall back to the plain file loop
      wa = false; stopSource(); audio.srcObject = null; setLoopSrc();
    }
  } else if (audio.loop !== true || !audio.src.endsWith(LOOP_SRC)) setLoopSrc();
  armTimer();
  try { await audio.play(); } catch (e) { status.textContent = L().fail + e.message; announce(status.textContent); return; }
  playing = true;
  setMediaSession();
  render();
  announce(L().started + (minutes ? L().sep + L().timer(fmtMin(minutes)) : ''));
}

function stop() {
  playing = false; fading = false; endAt = 0;
  audio.pause();
  if (wa) stopSource();
  setLoopSrc();
  if ('mediaSession' in navigator) navigator.mediaSession.playbackState = 'paused';
  render();
  announce(L().stopped);
}

function beginFade() {
  fading = true;
  if (canSetVolume) return; // handled in tick by ramping volume
  // iOS: swap to the pre-faded file, which fades to silence over FADE_S seconds.
  audio.loop = false;
  ignorePauseUntil = Date.now() + 1500;
  audio.src = FADE_SRC;
  audio.play().catch(() => stop());
}

function tick() {
  if (!playing || !endAt) { renderStatus(); return; }
  const left = (endAt - Date.now()) / 1000;
  if (left <= 0) { stop(); return; }
  if (left <= FADE_S && !fading) beginFade();
  if (fading && canSetVolume) {
    const k = Math.max(0, left / FADE_S);
    audio.volume = k * k;
  }
  renderStatus();
}
setInterval(tick, 1000);
audio.addEventListener('timeupdate', tick); // keeps firing when the screen is locked
audio.addEventListener('ended', () => { if (fading) stop(); });
audio.addEventListener('pause', () => {
  // paused from lock screen / headphones
  if (playing && !audio.ended && Date.now() > ignorePauseUntil) stop();
});

function setMediaSession() {
  if (!('mediaSession' in navigator)) return;
  navigator.mediaSession.metadata = new MediaMetadata({
    title: L().sound, artist: L().title,
    artwork: [{ src: 'icon-512.png', sizes: '512x512', type: 'image/png' }],
  });
  navigator.mediaSession.playbackState = 'playing';
  navigator.mediaSession.setActionHandler('play', () => start());
  navigator.mediaSession.setActionHandler('pause', () => stop());
  navigator.mediaSession.setActionHandler('stop', () => stop());
}

function setMinutes(m) {
  minutes = m; save();
  customForm.classList.remove('show');
  if (playing) {
    if (fading) { fading = false; setLoopSrc(); audio.play(); }
    armTimer();
  }
  render();
  announce(minutes ? L().timer(fmtMin(minutes)) : L().none);
}

$('#lang').onclick = () => { lang = lang === 'zh' ? 'en' : 'zh'; save(); render(); if (playing) setMediaSession(); };

playBtn.onclick = () => (playing ? stop() : start());

$('#timers').onclick = (e) => {
  const b = e.target.closest('button');
  if (!b) return;
  if (b === customBtn) {
    customForm.classList.toggle('show');
    render();
    if (customForm.classList.contains('show')) {
      customMin.value = PRESETS.includes(minutes) ? '' : minutes;
      customMin.focus();
    }
    return;
  }
  setMinutes(+b.dataset.m);
};

customForm.onkeydown = (e) => {
  if (e.key === 'Escape') { customForm.classList.remove('show'); render(); customBtn.focus(); }
};

customForm.onsubmit = (e) => {
  e.preventDefault();
  const m = Math.round(+customMin.value);
  if (m >= 1 && m <= 1440) { setMinutes(m); customBtn.focus(); }
};

setLoopSrc();
render();

if ('serviceWorker' in navigator) {
  // A new version took over: reload to pick up its files, unless audio is playing.
  let hadController = !!navigator.serviceWorker.controller;
  navigator.serviceWorker.addEventListener('controllerchange', () => {
    if (hadController && !playing) location.reload();
    hadController = true;
  });
  navigator.serviceWorker.register('sw.js', { updateViaCache: 'none' }).then(() => navigator.serviceWorker.ready).then(() => {
    swReady = true; render();
  }).catch(() => {});
}
