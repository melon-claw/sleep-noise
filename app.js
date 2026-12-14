const FADE_S = 40;
const PRESETS = [0, 30, 600];
const PLAY = '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>';
const PAUSE = '<svg viewBox="0 0 24 24"><path d="M6 5h4v14H6zM14 5h4v14h-4z"/></svg>';
const VERSION = 'v10';
const REPO = 'https://github.com/melon-claw/sleep-noise';
const INFO_URL = { privacy: 'privacy.html', contact: 'mailto:admin@melon-lab.com', source: REPO };
const LOOP_SRC = 'audio/brown-d.wav';
const FADE_SRC = 'audio/brown-d-fade.wav';

const T = {
  zh: {
    title: '助眠噪音', sound: '棕噪音', none: '不定时', custom: '自定义', min: '分钟', ok: '确定',
    h: (n) => `${n} 小时`, m: (n) => `${n} 分`, hm: (h, m) => `${h} 小时 ${m} 分`,
    timer: (t) => `定时 ${t}`, endless: '持续播放', left: (t) => `${t} 后关闭`, fading: (t) => `渐弱中… ${t}`,
    offline: '已可离线使用', fail: '无法播放：', play: '播放棕噪音', pause: '暂停', toggle: 'EN',
    toggleLabel: 'Switch to English', toggleLang: 'en', timers: '定时关闭', customLabel: '自定义定时（分钟）',
    started: '开始播放', sep: '，', stopped: '已停止',
    close: '关闭',
    info: {
      privacy: ['隐私声明', '助眠噪音不收集、不存储、也不分享任何个人信息。\n\n• 不需要账号，没有广告，没有统计或跟踪\n• 声音在本机播放；网页托管在 GitHub Pages，GitHub 可能会记录访问日志（如 IP 地址）\n• 定时设置保存在你的设备上', '完整声明'],
      contact: ['联系我们', '有问题或建议，欢迎发邮件给我们：\n\nadmin@melon-lab.com', '写邮件'],
      source: ['开源', '助眠噪音是开源项目，源代码公开在 GitHub：\n\ngithub.com/melon-claw/sleep-noise', '查看代码'],
    },
  },
  en: {
    title: 'Sleep Noise', sound: 'Brown noise', none: 'No timer', custom: 'Custom', min: 'min', ok: 'Set',
    h: (n) => `${n} h`, m: (n) => `${n} min`, hm: (h, m) => `${h} h ${m} min`,
    timer: (t) => `Timer ${t}`, endless: 'Playing', left: (t) => `Stops in ${t}`, fading: (t) => `Fading out… ${t}`,
    offline: 'Available offline', fail: 'Cannot play: ', play: 'Play brown noise', pause: 'Pause', toggle: '中文',
    toggleLabel: '切换到中文', toggleLang: 'zh-CN', timers: 'Sleep timer', customLabel: 'Custom timer (minutes)',
    started: 'Playing', sep: ', ', stopped: 'Stopped',
    close: 'Close',
    info: {
      privacy: ['Privacy', 'Sleep Noise does not collect, store, or share any personal information.\n\n• No account, no ads, no analytics or tracking\n• Sound plays on your device; this page is hosted on GitHub Pages, and GitHub may log visits (such as IP addresses)\n• Your timer setting is saved on your device', 'Full policy'],
      contact: ['Contact us', 'Questions or suggestions? Email us:\n\nadmin@melon-lab.com', 'Send email'],
      source: ['Open source', 'Sleep Noise is an open-source project. The code is on GitHub:\n\ngithub.com/melon-claw/sleep-noise', 'View code'],
    },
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

// Non-iOS: play the loop from an in-memory blob, so the seek back to the start at the
// loop point never waits on the service worker or network (that wait was the tiny pause).
// Plain <audio> keeps playing with the screen locked; Web Audio did not (Android stops it).
let loopUrl = LOOP_SRC;
if (canSetVolume) {
  fetch(LOOP_SRC).then(r => r.ok ? r.blob() : Promise.reject())
    .then(b => {
      loopUrl = URL.createObjectURL(b);
      if (!playing) setLoopSrc();
    }).catch(() => {});
}

function save() {
  try { localStorage.setItem('sleepnoise', JSON.stringify({ minutes, lang })); } catch (e) {}
}

function setLoopSrc() {
  ignorePauseUntil = Date.now() + 1500;
  audio.volume = 1;
  audio.loop = true;
  audio.src = loopUrl;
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
  document.querySelectorAll('#info button').forEach(b => { b.textContent = t.info[b.dataset.info][0]; });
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
  if (audio.loop !== true || audio.src !== new URL(loopUrl, location.href).href) setLoopSrc();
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

$('#info').onclick = (e) => {
  const key = e.target.dataset.info;
  if (!key) return;
  const [title, body, open] = L().info[key];
  $('#infoTitle').textContent = title;
  $('#infoBody').textContent = body;
  $('#infoLink').textContent = open;
  $('#infoLink').href = INFO_URL[key];
  $('#infoClose').textContent = L().close;
  $('#infoDlg').showModal();
};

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
