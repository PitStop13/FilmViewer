// Shared primitives: session, the fetch wrapper, the small formatters, the
// modal and toast plumbing. Everything here is used by more than one page.
//
// Loaded before app.js and panel.js, and a classic script on purpose, not a
// module: the markup still carries inline onclick handlers, which resolve
// against global scope. See the rework plan.


// ── Session ────────────────────────────────────────────────────────────────────

let _me = null;           // { user, csrf_token, auth_enabled }
let _csrf = '';
let _authEnabled = false; // false in open mode (no authentication required)

function can(permission) {
  return !!_me && _me.user.permission_names.includes(permission);
}

// Every state-changing call carries the session's CSRF token, and an expired or
// revoked session lands on the login page instead of failing silently. Wrapping
// fetch once covers every call site, including the ones written before auth
// existed.
const _nativeFetch = window.fetch.bind(window);

function _withCsrfHeader(opts, method) {
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && _csrf) {
    opts.headers = { ...(opts.headers || {}), 'X-CSRF-Token': _csrf };
  }
  return opts;
}

/** Re-fetch identity and CSRF token without the page-load side effects
 * (nav visibility, header). Returns false if the session itself is gone. */
async function _refreshIdentity() {
  const res = await _nativeFetch('/api/auth/me', { credentials: 'same-origin' });
  if (!res.ok) return false;
  _me = await res.json();
  _csrf = _me.csrf_token;
  return true;
}

window.fetch = async (input, init) => {
  init = init || {};
  if (!init.credentials) init.credentials = 'same-origin';
  const method = (init.method || 'GET').toUpperCase();
  const isAuthCall = String(input).startsWith('/api/auth/');

  let res = await _nativeFetch(input, _withCsrfHeader(init, method));

  // A stale token — typically a tab left open across a newer login elsewhere,
  // which rotates the (browser-wide) session cookie but leaves this tab's own
  // in-memory token behind — is safe to recover from: refresh it once and
  // retry. A real permission-denied 403 carries no such header and falls
  // through untouched, since refreshing a token would never fix that.
  if (res.status === 403 && res.headers.get('X-CSRF-Retry') && !isAuthCall) {
    if (await _refreshIdentity()) {
      res = await _nativeFetch(input, _withCsrfHeader(init, method));
    }
  }

function _preservePendingJamCode() {
  try {
    if (window.Jam && typeof window.Jam.isActive === 'function' && window.Jam.isActive()) {
      return;
    }
    const raw = (window.location.hash || '') + (window.location.search || '');
    const match = raw.match(/code=([0-9]{6})/);
    if (match && match[1]) {
      sessionStorage.setItem('fv_jam_pending_code', match[1]);
    }
  } catch (_) {}
}

  if (res.status === 401 && !isAuthCall) {
    _preservePendingJamCode();
    if (window.Jam && typeof window.Jam.leaveRoom === 'function') {
      try { window.Jam.leaveRoom(); } catch (_) {}
    }
    window.location.href = '/login';
  }
  return res;
};

async function initAuth() {
  if (!await _refreshIdentity()) {
    _preservePendingJamCode();
    if (window.Jam && typeof window.Jam.leaveRoom === 'function') {
      try { window.Jam.leaveRoom(); } catch (_) {}
    }
    window.location.href = '/login';
    return false;
  }

  _authEnabled = _me.auth_enabled !== false;

  if (_me && _me.user && _me.user.theme) {
    applyTheme(_me.user.theme, false);
  }

  const initials = (_me.user.username || '?').slice(0, 2).toUpperCase();
  const roleText = _roleLabel();

  const userInitialsEl = document.getElementById('user-initials');
  if (userInitialsEl) userInitialsEl.textContent = initials;
  const userNameEl = document.getElementById('user-name');
  if (userNameEl) userNameEl.textContent = _me.user.username;
  const userRoleEl = document.getElementById('user-role');
  if (userRoleEl) userRoleEl.textContent = roleText;

  const sbName = document.getElementById('sb-user-name');
  if (sbName) sbName.textContent = _me.user.username;
  const sbProfile = document.getElementById('sb-user-profile');
  if (sbProfile) sbProfile.textContent = roleText;
  const sbAvatar = document.getElementById('sb-user-avatar');
  if (sbAvatar) sbAvatar.textContent = initials;

  const version = document.getElementById('app-version');
  if (version) version.textContent = _me.version ? `v${_me.version}` : '';

  // Menu entries follow the permissions. This is cosmetic only — every one of
  // these endpoints is checked server-side as well.
  document.querySelectorAll('[data-perm]').forEach(el => {
    const needed = el.dataset.perm.split('|');
    el.style.display = needed.some(can) ? '' : 'none';
  });
  // The inverse: hidden *because* the user holds a permission. Someone who
  // downloads directly never files a request, so the queue of their own
  // requests is an empty page with a name.
  //
  // A followed series does file requests in their name, but that is
  // machinery, not something they asked for: the request exists so dedup, the
  // library check and the notifications keep working, it is auto-approved
  // against their own DOWNLOAD permission, and what they actually want to see
  // - the episode arriving - shows up under Download like any other job. One
  // that parks on a missing track still reaches them through the bell, which
  // carries no permission gate.
  //
  // Applied second so it can override a data-perm that just showed the
  // element.
  document.querySelectorAll('[data-hide-perm]').forEach(el => {
    if (el.dataset.hidePerm.split('|').some(can)) el.style.display = 'none';
  });
  // Without authentication there is no identity or request queue to show
  if (!_authEnabled) {
    document.querySelectorAll('[data-requires-auth]').forEach(el => { el.style.display = 'none'; });
  }
  if (window.Jam && typeof window.Jam.onUserChanged === 'function') {
    window.Jam.onUserChanged();
  }
  return true;
}

function _roleLabel() {
  if (can('MANAGE_SETTINGS') || can('DOWNLOAD')) return 'Amministratore';
  return 'Utente';
}

async function logout() {
  if (window.Jam && typeof window.Jam.leaveRoom === 'function') {
    try { window.Jam.leaveRoom(); } catch (_) {}
  }
  // Best effort: the cookie is the session, and landing on /login without
  // having managed to tell the server is still better than staying put.
  try { await api.post('/api/auth/logout'); } catch (e) { /* leaving anyway */ }
  window.location.href = '/login';
}

// ── Connection status indicator ────────────────────────────────────────────────

function setConnectionStatus(state, label) {
  const lbl = document.getElementById('stream-label');
  const dot = document.querySelector('.stream-dot');
  if (!lbl || !dot) return;

  dot.classList.remove('ready', 'missing');

  if (state === 'live' || state === 'ready') {
    lbl.textContent = label || 'Live';
    dot.classList.add('ready');
    dot.style.background = '#2fb344';
  } else if (state === 'missing' || state === 'mancante') {
    lbl.textContent = label || 'Mancante';
    dot.classList.add('missing');
    dot.style.background = '#d63939';
  } else if (state === 'connecting' || state === 'searching') {
    lbl.textContent = label || 'Connessione...';
    dot.style.background = '';
  } else if (state === 'error' || state === 'reconnecting') {
    lbl.textContent = label || 'Connessione...';
    dot.style.background = '#d63939';
  }
}

// ── Utilities ──────────────────────────────────────────────────────────────────

function scConfirm(msg) {
  return new Promise(resolve => {
    document.getElementById('sc-confirm-msg').textContent = msg;
    const ok = document.getElementById('sc-confirm-ok');
    const cancel = document.getElementById('sc-confirm-cancel');
    function cleanup() {
      ok.removeEventListener('click', onOk);
      cancel.removeEventListener('click', onCancel);
    }
    function onOk()     { cleanup(); hideModal('sc-confirm-modal'); resolve(true); }
    function onCancel() { cleanup(); hideModal('sc-confirm-modal'); resolve(false); }
    ok.addEventListener('click', onOk, {once:true});
    cancel.addEventListener('click', onCancel, {once:true});
    showModal('sc-confirm-modal');
  });
}

function scPrompt(msg, defaultVal='') {
  return new Promise(resolve => {
    document.getElementById('sc-prompt-msg').textContent = msg;
    const input = document.getElementById('sc-prompt-input');
    input.value = defaultVal;
    const ok = document.getElementById('sc-prompt-ok');
    const cancel = document.getElementById('sc-prompt-cancel');
    function cleanup() {
      ok.removeEventListener('click', onOk);
      cancel.removeEventListener('click', onCancel);
      input.removeEventListener('keydown', onKey);
    }
    function onOk()     { cleanup(); hideModal('sc-prompt-modal'); resolve(input.value); }
    function onCancel() { cleanup(); hideModal('sc-prompt-modal'); resolve(null); }
    function onKey(e)   { if (e.key === 'Enter') onOk(); }
    ok.addEventListener('click', onOk, {once:true});
    cancel.addEventListener('click', onCancel, {once:true});
    input.addEventListener('keydown', onKey);
    showModal('sc-prompt-modal');
    setTimeout(() => {
      try { input.focus(); input.select(); } catch (_) { try { input.focus(); } catch (_) {} }
    }, 50);
  });
}

// Universal clipboard copy with fallback for non-secure HTTP contexts (e.g. LAN / Docker)
async function copyToClipboard(text) {
  if (!text) return false;

  // 1. Try modern Async Clipboard API in secure contexts (HTTPS or localhost)
  if (window.isSecureContext && navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch (e) {
      console.warn('[Clipboard] Async API failed, falling back:', e);
    }
  }

  // 2. Fallback using temporary textarea + execCommand('copy')
  try {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.setAttribute('readonly', '');
    ta.style.cssText = 'position:fixed;top:-9999px;left:-9999px;opacity:0;pointer-events:none;z-index:-1;';
    document.body.appendChild(ta);

    // iOS selection compatibility
    if (navigator.userAgent.match(/ipad|ipod|iphone/i)) {
      const range = document.createRange();
      range.selectNodeContents(ta);
      const sel = window.getSelection();
      if (sel) {
        sel.removeAllRanges();
        sel.addRange(range);
      }
      ta.setSelectionRange(0, 999999);
    } else {
      ta.focus();
      ta.select();
      ta.setSelectionRange(0, text.length);
    }

    const success = document.execCommand('copy');
    document.body.removeChild(ta);
    if (success) return true;
  } catch (err) {
    console.warn('[Clipboard] execCommand fallback failed:', err);
  }

  return false;
}

function escapeHtml(s) {
  if (!s) return '';
  return String(s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
}
function formatSize(bytes) {
  if (bytes == null) return '—';
  if (bytes < 1024) return bytes + ' B';
  if (bytes < 1048576) return (bytes/1024).toFixed(1) + ' KB';
  if (bytes < 1073741824) return (bytes/1048576).toFixed(1) + ' MB';
  return (bytes/1073741824).toFixed(2) + ' GB';
}
function fmtEta(sec) {
  if (sec == null || sec <= 0) return '';
  if (sec < 60) return `${sec}s`;
  const m = Math.floor(sec / 60), s = sec % 60;
  if (m < 60) return `${m}m ${s.toString().padStart(2,'0')}s`;
  const h = Math.floor(m / 60), rm = m % 60;
  return `${h}h ${rm}m`;
}

// ── Modal helpers ──────────────────────────────────────────────────────────────

function showModal(id) {
  const el = document.getElementById(id);
  if (!el) return;
  // Blur currently focused element so button clicks don't swallow Space/keys
  if (document.activeElement && typeof document.activeElement.blur === 'function') {
    document.activeElement.blur();
  }
  el.style.display = 'block';
  el.classList.add('show');
  el.setAttribute('aria-modal', 'true');
  el.removeAttribute('aria-hidden');
  if (!document.querySelector('.modal-backdrop')) {
    const bd = document.createElement('div');
    bd.className = 'modal-backdrop fade show';
    document.body.appendChild(bd);
  }
  document.body.classList.add('modal-open');

  const v = el.querySelector('video');
  if (v) {
    v.tabIndex = -1;
  }
  try {
    el.dispatchEvent(new CustomEvent('shown.bs.modal', { bubbles: true }));
    el.dispatchEvent(new CustomEvent('modal:shown', { detail: { id }, bubbles: true }));
  } catch (err) {}
}
function hideModal(id) {
  const el = document.getElementById(id);
  if (!el) return;

  // Immediately stop, pause and detach any audio/video elements inside this modal
  el.querySelectorAll('video, audio').forEach(media => {
    try {
      media.pause();
      media.currentTime = 0;
      media.removeAttribute('src');
      media.load();
    } catch (err) {}
  });

  // Also clean up any active iframes (e.g. streaming embeds) to stop background playback
  el.querySelectorAll('iframe').forEach(iframe => {
    try {
      iframe.src = 'about:blank';
    } catch (err) {}
  });

  // If player modal is closed while in fullscreen, cleanly exit fullscreen and unlock orientation
  const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
  if (fsEl && (fsEl === el || el.contains(fsEl))) {
    tryUnlockOrientation();
    if (document.exitFullscreen) document.exitFullscreen().catch(() => {});
    else if (document.webkitExitFullscreen) document.webkitExitFullscreen();
  }

  el.style.display = 'none';
  el.classList.remove('show');
  el.setAttribute('aria-hidden', 'true');
  el.removeAttribute('aria-modal');
  document.querySelector('.modal-backdrop')?.remove();
  document.body.classList.remove('modal-open');

  try {
    el.dispatchEvent(new CustomEvent('hidden.bs.modal', { bubbles: true }));
    el.dispatchEvent(new CustomEvent('modal:hidden', { detail: { id }, bubbles: true }));
  } catch (err) {}
}
document.addEventListener('click', (e) => {
  if (e.target.classList.contains('modal') && (e.target.classList.contains('show') || e.target.style.display === 'block'))
    hideModal(e.target.id);
  if (e.target.closest('[data-bs-dismiss="modal"]')) {
    const modal = e.target.closest('.modal');
    if (modal) hideModal(modal.id);
  }
});

// Close open modal on Escape key (only if not currently exiting browser fullscreen)
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape' || e.key === 'Esc') {
    if (document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement) {
      return;
    }
    const openModals = document.querySelectorAll('.modal.show, .modal[style*="display: block"]');
    openModals.forEach(m => hideModal(m.id));
  }
});

// ── Global Video Player Controls & Hotkeys ───────────────────────────────────

function isTypingContext(target) {
  if (!target) return false;
  const tag = target.tagName;
  if (tag === 'INPUT') {
    const type = (target.type || 'text').toLowerCase();
    return !['checkbox', 'radio', 'button', 'submit', 'reset', 'range'].includes(type);
  }
  if (tag === 'TEXTAREA' || tag === 'SELECT') return true;
  if (target.isContentEditable) return true;
  return false;
}

function getActiveVideoPlayer() {
  const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
  if (fsEl) {
    if (fsEl.tagName === 'VIDEO') return fsEl;
    const vInFs = fsEl.querySelector('video');
    if (vInFs) return vInFs;
  }
  const streamVideo = document.getElementById('stream-video-player');
  if (streamVideo && streamVideo.webkitDisplayingFullscreen) return streamVideo;
  const localVideo = document.getElementById('video-player');
  if (localVideo && localVideo.webkitDisplayingFullscreen) return localVideo;

  const streamModal = document.getElementById('stream-player-modal');
  if (streamModal && (streamModal.classList.contains('show') || streamModal.style.display === 'block')) {
    if (streamVideo && streamVideo.style.display !== 'none') return streamVideo;
  }
  const playerModal = document.getElementById('player-modal');
  if (playerModal && (playerModal.classList.contains('show') || playerModal.style.display === 'block')) {
    if (localVideo && localVideo.style.display !== 'none') return localVideo;
  }
  const videos = document.querySelectorAll('video');
  for (const v of videos) {
    if (!v.paused && v.offsetWidth > 0 && v.offsetHeight > 0) return v;
  }
  if (streamModal && (streamModal.classList.contains('show') || streamModal.style.display === 'block')) {
    if (streamVideo) return streamVideo;
  }
  if (playerModal && (playerModal.classList.contains('show') || playerModal.style.display === 'block')) {
    if (localVideo) return localVideo;
  }
  return null;
}

function clearPlayerFocus(specificVideo) {
  if (document.activeElement && !isTypingContext(document.activeElement) && document.activeElement !== document.body) {
    try { document.activeElement.blur(); } catch (_) {}
  }
  const video = specificVideo || getActiveVideoPlayer();
  if (video && typeof video.blur === 'function') {
    try { video.blur(); } catch (_) {}
  }
}

function isMobileDevice() {
  return /Android|webOS|iPhone|iPad|iPod|BlackBerry|IEMobile|Opera Mini/i.test(navigator.userAgent)
    || (window.matchMedia && window.matchMedia('(pointer: coarse)').matches)
    || ('ontouchstart' in window && window.innerWidth <= 1024);
}

function tryLockLandscape() {
  if (!isMobileDevice()) return;
  try {
    if (screen.orientation && typeof screen.orientation.lock === 'function') {
      screen.orientation.lock('landscape').catch(() => {
        screen.orientation.lock('sensor-landscape').catch(() => {});
      });
    }
  } catch (_) {}
}

function tryUnlockOrientation() {
  if (!isMobileDevice()) return;
  try {
    if (screen.orientation && typeof screen.orientation.unlock === 'function') {
      screen.orientation.unlock();
    }
  } catch (_) {}
}

function togglePlayerFullscreen(specificVideo) {
  const video = specificVideo || getActiveVideoPlayer();
  if (!video) return;

  const isFullscreen = !!(document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement);
  if (!isFullscreen) {
    const container = video.closest('.player-container');
    const target = (container && (container.requestFullscreen || container.webkitRequestFullscreen)) ? container : video;
    if (target.requestFullscreen) {
      const p = target.requestFullscreen();
      if (p && typeof p.then === 'function') {
        p.then(tryLockLandscape).catch(() => {});
      } else {
        tryLockLandscape();
      }
    } else if (target.webkitRequestFullscreen) {
      target.webkitRequestFullscreen();
      tryLockLandscape();
    } else if (video.msRequestFullscreen) {
      video.msRequestFullscreen();
      tryLockLandscape();
    } else if (video.webkitEnterFullscreen) {
      video.webkitEnterFullscreen();
    }
  } else {
    tryUnlockOrientation();
    if (document.exitFullscreen) {
      document.exitFullscreen().catch(() => {});
    } else if (document.webkitExitFullscreen) {
      document.webkitExitFullscreen();
    } else if (document.msExitFullscreen) {
      document.msExitFullscreen();
    }
  }
  clearPlayerFocus(video);
}

// ── Mobile Netflix-style Pinch-to-Zoom (Fill / Original) ──────────────────────

let _pinchState = null;
let _zoomPillTimer = null;

function showNetflixZoomPill(container, type) {
  if (!container) return;
  let pill = container.querySelector('.player-zoom-pill');
  if (!pill) {
    pill = document.createElement('div');
    pill.className = 'player-zoom-pill';
    container.appendChild(pill);
  }

  if (type === 'fill') {
    pill.innerHTML = '<i class="ti ti-arrows-maximize"></i><span>Riempi schermo</span>';
  } else {
    pill.innerHTML = '<i class="ti ti-arrows-minimize"></i><span>Originale</span>';
  }

  // Force reflow to restart CSS animation cleanly
  void pill.offsetWidth;
  pill.classList.add('is-visible');

  if (_zoomPillTimer) {
    clearTimeout(_zoomPillTimer);
    _zoomPillTimer = null;
  }

  _zoomPillTimer = setTimeout(() => {
    pill.classList.remove('is-visible');
    _zoomPillTimer = null;
  }, 1400);
}

function hideNetflixZoomPill(container) {
  if (!container) return;
  const pill = container.querySelector('.player-zoom-pill');
  if (pill) {
    pill.classList.remove('is-visible');
  }
  if (_zoomPillTimer) {
    clearTimeout(_zoomPillTimer);
    _zoomPillTimer = null;
  }
}

function isVideoZoomed(video) {
  if (!video) return false;
  const container = video.closest('.player-container');
  return video.classList.contains('player-zoom-fill') || (container && container.classList.contains('zoom-fill'));
}

function updateZoomButtons(isZoomed) {
  document.querySelectorAll('#player-zoom-btn, #stream-player-zoom-btn').forEach(btn => {
    btn.setAttribute('title', isZoomed ? 'Ripristina proporzioni originali (Z)' : 'Riempi schermo senza barre nere (Z)');
    btn.classList.toggle('btn-primary', !!isZoomed);
    btn.classList.toggle('btn-dark', !isZoomed);
    const icon = btn.querySelector('i');
    if (icon) {
      icon.className = isZoomed ? 'ti ti-aspect-ratio-filled' : 'ti ti-aspect-ratio';
    }
  });
  document.querySelectorAll('.player-fs-zoom-pill').forEach(pill => {
    pill.setAttribute('title', isZoomed ? 'Ripristina proporzioni originali (Z)' : 'Riempi schermo senza barre nere (Z)');
    const icon = pill.querySelector('i');
    if (icon) {
      icon.className = isZoomed ? 'ti ti-aspect-ratio-filled me-1 text-primary' : 'ti ti-aspect-ratio me-1';
    }
    const label = pill.querySelector('.player-zoom-btn-label');
    if (label) {
      label.textContent = isZoomed ? 'Originale (Z)' : 'Riempi (Z)';
    }
  });
}

function togglePlayerZoom(specificVideo) {
  const video = specificVideo || getActiveVideoPlayer();
  if (!video) return;
  const isZoomed = isVideoZoomed(video);
  setVideoZoomFill(video, !isZoomed);
}

function setVideoZoomFill(video, fill, specificContainer) {
  if (!video) return;
  const container = specificContainer || video.closest('.player-container');
  const wasFilled = isVideoZoomed(video);

  if (fill) {
    video.classList.add('player-zoom-fill');
    if (container) container.classList.add('zoom-fill');
    video.style.setProperty('object-fit', 'cover', 'important');
    if (!wasFilled) {
      showNetflixZoomPill(container, 'fill');
    }
  } else {
    video.classList.remove('player-zoom-fill');
    if (container) container.classList.remove('zoom-fill');
    video.style.setProperty('object-fit', 'contain', 'important');
    if (wasFilled) {
      showNetflixZoomPill(container, 'original');
    }
  }
  updateZoomButtons(fill);
}

function resetVideoZoom(video) {
  if (!video) return;
  const container = video.closest('.player-container');
  video.classList.remove('player-zoom-fill', 'is-pinching');
  if (container) container.classList.remove('zoom-fill');
  video.style.transform = '';
  video.style.removeProperty('object-fit');
  hideNetflixZoomPill(container);
  const pill = container?.querySelector('.player-zoom-pill');
  if (pill) pill.remove();
  updateZoomButtons(false);
}

function initMobilePlayerPinchZoom() {
  const getDistance = (t1, t2) => Math.hypot(t1.clientX - t2.clientX, t1.clientY - t2.clientY);

  const findTargetPlayer = (container, e) => {
    if (!isMobileDevice()) return null;
    const t1 = e.touches[0];
    const t2 = e.touches[1];
    if (!t1 || !t2) return null;

    const target1 = document.elementFromPoint(t1.clientX, t1.clientY);
    const target2 = document.elementFromPoint(t2.clientX, t2.clientY);

    // Ignore interactive UI controls (buttons, links, sliders, next-ep card, jam pill)
    const isInteractive = el => el && el.closest && el.closest('button, a, input, select, .dropdown-menu, .next-episode-card, .jam-pill');
    if (isInteractive(target1) || isInteractive(target2)) return null;

    const video = container.querySelector('video') || getActiveVideoPlayer();
    if (!video || video.style.display === 'none') return null;

    return { video, container };
  };

  const wireContainer = (container) => {
    if (!container || container._pinchWired) return;
    container._pinchWired = true;

    container.addEventListener('touchstart', (e) => {
      if (!isMobileDevice()) return;

      if (e.touches.length === 2) {
        const playerInfo = findTargetPlayer(container, e);
        if (!playerInfo) return;

        const { video } = playerInfo;
        const startDist = getDistance(e.touches[0], e.touches[1]);
        if (startDist < 12) return;

        const startZoomed = isVideoZoomed(video);

        _pinchState = {
          video,
          container,
          startDist,
          startZoomed,
          currentRatio: 1,
          triggered: false,
          targetZoomed: startZoomed
        };

        video.classList.add('is-pinching');
        if (e.cancelable) e.preventDefault();
      } else if (e.touches.length > 2 && _pinchState) {
        _pinchState.video.classList.remove('is-pinching');
        _pinchState.video.style.transform = '';
        _pinchState = null;
      }
    }, { passive: false });

    container.addEventListener('touchmove', (e) => {
      if (!_pinchState || _pinchState.container !== container) return;
      if (e.touches.length !== 2) return;

      const dist = getDistance(e.touches[0], e.touches[1]);
      const ratio = dist / _pinchState.startDist;
      _pinchState.currentRatio = ratio;

      if (e.cancelable) e.preventDefault();

      const { video, startZoomed } = _pinchState;

      if (!startZoomed) {
        // Normal (contain) -> User drags two fingers outward to expand (fill screen)
        const liveScale = Math.max(1, Math.min(1.35, 1 + (ratio - 1) * 0.7));
        video.style.transform = `scale(${liveScale})`;

        if (ratio >= 1.15 && !_pinchState.triggered) {
          _pinchState.triggered = true;
          _pinchState.targetZoomed = true;
          showNetflixZoomPill(container, 'fill');
          if (navigator.vibrate) {
            try { navigator.vibrate(20); } catch (_) {}
          }
        } else if (ratio < 1.05 && _pinchState.triggered && _pinchState.targetZoomed) {
          _pinchState.triggered = false;
          _pinchState.targetZoomed = false;
          hideNetflixZoomPill(container);
        }
      } else {
        // Zoomed (cover) -> User pinches two fingers inward to shrink (return to original)
        const liveScale = Math.max(0.75, Math.min(1, 1 - (1 - ratio) * 0.7));
        video.style.transform = `scale(${liveScale})`;

        if (ratio <= 0.85 && !_pinchState.triggered) {
          _pinchState.triggered = true;
          _pinchState.targetZoomed = false;
          showNetflixZoomPill(container, 'original');
          if (navigator.vibrate) {
            try { navigator.vibrate(20); } catch (_) {}
          }
        } else if (ratio > 0.95 && _pinchState.triggered && !_pinchState.targetZoomed) {
          _pinchState.triggered = false;
          _pinchState.targetZoomed = true;
          hideNetflixZoomPill(container);
        }
      }
    }, { passive: false });

    const endGesture = (e) => {
      if (!_pinchState || _pinchState.container !== container) return;

      const { video, startZoomed, currentRatio, triggered, targetZoomed } = _pinchState;
      _pinchState = null;

      let finalZoomed = startZoomed;
      if (triggered) {
        finalZoomed = targetZoomed;
      } else {
        // Quick gesture threshold detection
        if (!startZoomed && currentRatio >= 1.10) {
          finalZoomed = true;
        } else if (startZoomed && currentRatio <= 0.90) {
          finalZoomed = false;
        }
      }

      setVideoZoomFill(video, finalZoomed, container);

      video.classList.remove('is-pinching');
      video.style.transform = 'scale(1)';
      setTimeout(() => {
        if (!_pinchState && video) {
          video.style.transform = '';
        }
      }, 220);

      if (e && e.cancelable) e.preventDefault();
    };

    container.addEventListener('touchend', endGesture, { passive: false });
    container.addEventListener('touchcancel', endGesture, { passive: false });
  };

  document.querySelectorAll('.player-container').forEach(wireContainer);
  document.addEventListener('shown.bs.modal', (e) => {
    e.target?.querySelectorAll?.('.player-container').forEach(wireContainer);
  });
}

// Initialize mobile player pinch gesture
initMobilePlayerPinchZoom();

// Reset zoom when player modals close
document.addEventListener('hidden.bs.modal', (e) => {
  const modal = e.target;
  if (modal && (modal.id === 'player-modal' || modal.id === 'stream-player-modal')) {
    const video = modal.querySelector('video');
    if (video) resetVideoZoom(video);
  }
});

// Floating fullscreen header controls auto-hide & quick dismiss
let _fsControlsTimer = null;

function _hideFsControls() {
  if (_fsControlsTimer) {
    clearTimeout(_fsControlsTimer);
    _fsControlsTimer = null;
  }
  document.querySelectorAll('.player-container.show-fs-controls').forEach(c => {
    c.classList.remove('show-fs-controls');
  });
}

function _triggerFsControls(duration = 2000) {
  const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
  if (!fsEl) return;
  const container = fsEl.classList.contains('player-container') ? fsEl : fsEl.closest('.player-container');
  if (!container) return;

  container.classList.add('show-fs-controls');
  if (_fsControlsTimer) clearTimeout(_fsControlsTimer);
  _fsControlsTimer = setTimeout(() => {
    container.classList.remove('show-fs-controls');
    _fsControlsTimer = null;
  }, duration);
}

['fullscreenchange', 'webkitfullscreenchange', 'mozfullscreenchange', 'MSFullscreenChange'].forEach(evt => {
  document.addEventListener(evt, () => {
    const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
    const isFullscreen = !!fsEl;
    if (isFullscreen) {
      tryLockLandscape();
    } else {
      tryUnlockOrientation();
      if (_fsControlsTimer) {
        clearTimeout(_fsControlsTimer);
        _fsControlsTimer = null;
      }
    }
    document.querySelectorAll('#stream-player-fs-btn i, #player-fs-btn i').forEach(icon => {
      icon.className = isFullscreen ? 'ti ti-minimize' : 'ti ti-maximize';
    });
    document.querySelectorAll('.player-container').forEach(c => {
      const active = isFullscreen && (c === fsEl || c.contains(fsEl) || (fsEl && fsEl.contains(c)));
      c.classList.toggle('is-fullscreen', !!active);
      if (active) {
        c.classList.add('show-fs-controls');
        if (_fsControlsTimer) clearTimeout(_fsControlsTimer);
        _fsControlsTimer = setTimeout(() => {
          c.classList.remove('show-fs-controls');
          _fsControlsTimer = null;
        }, 2000);
      } else {
        c.classList.remove('show-fs-controls');
      }
    });
    clearPlayerFocus();
    setTimeout(clearPlayerFocus, 50);
    setTimeout(clearPlayerFocus, 150);
  });
});

// Show floating header controls in fullscreen on mouse movement (throttled)
let _lastFsMouseMove = 0;
document.addEventListener('mousemove', () => {
  const now = Date.now();
  if (now - _lastFsMouseMove < 200) return;
  _lastFsMouseMove = now;
  _triggerFsControls(2000);
});

// Tap or click on video area dismisses the fullscreen header immediately
document.addEventListener('click', (e) => {
  const fsEl = document.fullscreenElement || document.webkitFullscreenElement || document.mozFullScreenElement || document.msFullscreenElement;
  if (!fsEl) return;
  if (e.target && e.target.closest && (
    e.target.closest('button') ||
    e.target.closest('a') ||
    e.target.closest('.dropdown-menu') ||
    e.target.closest('.next-episode-card')
  )) {
    return;
  }
  const container = fsEl.classList.contains('player-container') ? fsEl : fsEl.closest('.player-container');
  if (container) {
    if (container.classList.contains('show-fs-controls')) {
      _hideFsControls();
    } else {
      _triggerFsControls(2000);
    }
  }
}, true);

function handlePlayerKeyDown(e) {
  if (isTypingContext(e.target)) return;
  if (document.documentElement.classList.contains('is-tv') && window.TVPlayer && window.TVPlayer.isActive()) {
    return;
  }

  const key = e.key;
  const code = e.code;
  const isSpace = code === 'Space' || key === ' ' || key === 'Spacebar';
  const isPlayPause = isSpace || key === 'k' || key === 'K';
  const isSeekRight = key === 'ArrowRight' || key === 'l' || key === 'L';
  const isSeekLeft = key === 'ArrowLeft' || key === 'j' || key === 'J';
  const isVolUp = key === 'ArrowUp';
  const isVolDown = key === 'ArrowDown';
  const isMute = key === 'm' || key === 'M';
  const isFs = key === 'f' || key === 'F';
  const isZoom = key === 'z' || key === 'Z' || key === 'c' || key === 'C';
  const isDigit = !e.ctrlKey && !e.altKey && !e.metaKey && /^[0-9]$/.test(key);
  const isHome = key === 'Home';
  const isEnd = key === 'End';

  if (!isPlayPause && !isSeekRight && !isSeekLeft && !isVolUp && !isVolDown && !isMute && !isFs && !isZoom && !isDigit && !isHome && !isEnd) {
    return;
  }

  const video = getActiveVideoPlayer();
  if (!video) return;

  // Discard key repetitions for toggle actions (play/pause, fullscreen, mute, zoom)
  if (e.repeat && (isPlayPause || isFs || isMute || isZoom)) {
    e.preventDefault();
    return;
  }

  e.preventDefault();
  e.stopImmediatePropagation();

  // Spacebar or 'k' / 'K': Play / Pause toggle
  if (isPlayPause) {
    if (video.paused) {
      video.play().catch(() => {});
    } else {
      video.pause();
    }
    clearPlayerFocus(video);
    return;
  }

  // ArrowRight or 'l' / 'L': Seek +10s (or +30s with Shift)
  if (isSeekRight) {
    const step = e.shiftKey ? 30 : 10;
    video.currentTime = Math.min(video.duration || Infinity, video.currentTime + step);
    clearPlayerFocus(video);
    return;
  }

  // ArrowLeft or 'j' / 'J': Seek -10s (or -30s with Shift)
  if (isSeekLeft) {
    const step = e.shiftKey ? 30 : 10;
    video.currentTime = Math.max(0, video.currentTime - step);
    clearPlayerFocus(video);
    return;
  }

  // Number keys 0-9: Seek to percentage (0 = 0%, 5 = 50%, etc.)
  if (isDigit) {
    if (video.duration && isFinite(video.duration) && video.duration > 0) {
      const pct = parseInt(key, 10) * 0.1;
      video.currentTime = video.duration * pct;
    }
    clearPlayerFocus(video);
    return;
  }

  // Home: Seek to beginning
  if (isHome) {
    video.currentTime = 0;
    clearPlayerFocus(video);
    return;
  }

  // End: Seek to end
  if (isEnd) {
    if (video.duration && isFinite(video.duration) && video.duration > 0) {
      video.currentTime = Math.max(0, video.duration - 1);
    }
    clearPlayerFocus(video);
    return;
  }

  // ArrowUp: Volume +10%
  if (isVolUp) {
    video.volume = Math.min(1, Math.round((video.volume + 0.1) * 10) / 10);
    video.muted = false;
    clearPlayerFocus(video);
    return;
  }

  // ArrowDown: Volume -10%
  if (isVolDown) {
    video.volume = Math.max(0, Math.round((video.volume - 0.1) * 10) / 10);
    clearPlayerFocus(video);
    return;
  }

  // 'm' or 'M': Mute / Unmute
  if (isMute) {
    video.muted = !video.muted;
    clearPlayerFocus(video);
    return;
  }

  // 'f' or 'F': Fullscreen toggle directly on the video element
  if (isFs) {
    togglePlayerFullscreen(video);
    clearPlayerFocus(video);
    return;
  }

  // 'z' / 'Z' or 'c' / 'C': Toggle Zoom to Fill (Netflix Crop / Fill)
  if (isZoom) {
    togglePlayerZoom(video);
    clearPlayerFocus(video);
    return;
  }
}

// Intercept hotkeys on window in capture phase
window.addEventListener('keydown', handlePlayerKeyDown, true);

// Clear button focus on pointerdown without locking focus on video
document.addEventListener('pointerdown', (e) => {
  if (e.target && e.target.tagName === 'VIDEO') {
    if (document.activeElement && document.activeElement !== document.body && document.activeElement !== e.target) {
      try { document.activeElement.blur(); } catch (_) {}
    }
  }
}, true);

// When seek finishes (e.g. mouse scrub or key seek), clear focus so controls auto-hide cleanly
document.addEventListener('seeked', (e) => {
  if (e.target && e.target.tagName === 'VIDEO') {
    setTimeout(() => {
      clearPlayerFocus(e.target);
    }, 120);
  }
}, true);

// When mouse click/touch is released in fullscreen, ensure focus is cleared
document.addEventListener('pointerup', (e) => {
  if (e.target && (e.target.tagName === 'VIDEO' || (e.target.closest && e.target.closest('#stream-player-modal, #player-modal')))) {
    setTimeout(() => {
      if (document.fullscreenElement || document.webkitFullscreenElement) {
        clearPlayerFocus();
      }
    }, 120);
  }
}, true);

// Auto-focus suppression when modal opens (blur any background buttons)
document.addEventListener('shown.bs.modal', (e) => {
  if (document.activeElement && document.activeElement !== document.body) {
    try { document.activeElement.blur(); } catch (_) {}
  }
});

// Double click directly on video in fullscreen toggles fullscreen
window.addEventListener('dblclick', (e) => {
  if (e.target && e.target.tagName === 'VIDEO') {
    const video = e.target;
    const rect = video.getBoundingClientRect();
    const isNearBottom = (e.clientY - rect.top) > (rect.height - 58);
    if (!isNearBottom) {
      e.preventDefault();
      togglePlayerFullscreen(video);
    }
  }
}, true);

// ── Toast ──────────────────────────────────────────────────────────────────────

function showToast(message, type = 'info') {
  const colors = { success:'bg-success', danger:'bg-danger', info:'bg-info', warning:'bg-warning' };
  const toast = document.createElement('div');
  toast.style.cssText = 'position:fixed;bottom:1rem;right:1rem;left:auto;z-index:9999;min-width:220px;max-width:calc(100vw - 2rem)';
  toast.innerHTML = `<div class="alert ${colors[type]||'bg-info'} alert-dismissible text-white mb-0 shadow" role="alert">
    ${escapeHtml(message)}
    <button type="button" class="btn-close btn-close-white" data-action="toast:dismiss"></button>
  </div>`;
  document.body.appendChild(toast);
  setTimeout(() => toast.remove(), 4000);
}

// ── Artwork ───────────────────────────────────────────────────────────────────
//
// Stills and posters travel through /api/image/, which reaches the source's
// CDN on the server's behalf. A single failure there is usually transient, so
// a missing image should not collapse the row it belongs to: the slot stays,
// a placeholder holds it, and the fetch is retried a couple of times before
// giving up quietly.

const _THUMB_RETRIES = 2;

function thumbHtml(src, cls, alt = '') {
  if (!src) return `<span class="${cls} thumb is-failed" aria-hidden="true"></span>`;
  // No onload: the image is visible from the start and the placeholder simply
  // sits behind it. Gating visibility on a handler meant a missed load event
  // hid the picture permanently.
  return `<span class="${cls} thumb">
    <img src="${escapeHtml(src)}" alt="${escapeHtml(alt)}" loading="lazy"
         data-src="${escapeHtml(src)}" onerror="thumbError(this)">
  </span>`;
}

function thumbError(img) {
  const tries = Number(img.dataset.tries || 0);
  if (tries >= _THUMB_RETRIES) { img.parentElement?.classList.add('is-failed'); return; }
  img.dataset.tries = String(tries + 1);
  // A cache-busting query, not a fragment: a fragment change does not make
  // the browser ask again.
  const base = img.dataset.src;
  const sep = base.includes('?') ? '&' : '?';
  img.parentElement?.classList.remove('is-failed');
  setTimeout(() => { img.src = `${base}${sep}_retry=${tries + 1}`; }, 500 * (tries + 1));
}

// A poster that will not load: reveal the placeholder already sitting behind
// it and take the broken image out. Named, rather than three statements
// written into an onerror attribute — error does not bubble, so this one
// genuinely cannot be delegated, but it does not have to be inline JS either.
function posterError(img) {
  const wrap = img.closest('.poster-wrap');
  const placeholder = wrap && wrap.querySelector('.poster-noimg');
  if (placeholder) placeholder.style.display = 'flex';
  img.style.display = 'none';
}

// A title's poster. AnimeUnity sends an absolute URL; StreamingCommunity sends
// a bare filename that /api/image/ resolves against the current source host -
// which is why it must not be hardcoded anywhere.
function posterUrl(item) {
  const p = item && item.poster;
  if (!p) return '';
  return p.startsWith('http') ? p : `/api/image/${p}`;
}


// ── Delegated actions ────────────────────────────────────────────────────────
//
// One listener on the document, instead of an onclick= per button. Two reasons
// beyond tidiness: an inline handler interpolates its arguments into an HTML
// attribute with no escaping, so a title containing an apostrophe used to break
// the button it was rendered into; and a row that is re-rendered mid-interaction
// keeps working, because nothing is bound to the node that went away.
//
// Additive on purpose: it coexists with the inline handlers that have not been
// converted yet. A page converts its own markup when it is reworked, never in a
// sweep across all of them at once.
//
// Arguments travel as data-* attributes and arrive as the element's dataset, so
// they are strings: a handler that wants a number converts it.
const _ACTIONS = Object.create(null);

function registerActions(map) { Object.assign(_ACTIONS, map); }

// A checkbox's click event carries its own activation: cancelling it un-checks
// the box the user just checked. So the default is only suppressed for things
// that have no useful default of their own.
const _KEEPS_ITS_DEFAULT = new Set(['INPUT', 'SELECT', 'TEXTAREA', 'OPTION', 'LABEL']);

function _dispatchAction(event, attribute) {
  const el = event.target.closest(`[${attribute}]`);
  if (!el || el.disabled) return;
  const handler = _ACTIONS[el.getAttribute(attribute)];
  if (!handler) return;
  // Only swallow the event once something is actually going to handle it: an
  // unregistered name must look broken, not silently eat the click.
  if (event.type === 'click' && !_KEEPS_ITS_DEFAULT.has(el.tagName)) event.preventDefault();
  handler(el.dataset, el, event);
}

document.addEventListener('click', e => _dispatchAction(e, 'data-action'));
document.addEventListener('change', e => _dispatchAction(e, 'data-change'));
document.addEventListener('input', e => _dispatchAction(e, 'data-input'));

// Two keys, because those are the two a text field answers: Enter runs the
// thing, Escape abandons it. Anything more belongs to the field itself.
document.addEventListener('keydown', e => {
  if (e.key === 'Enter') _dispatchAction(e, 'data-enter');
  else if (e.key === 'Escape') _dispatchAction(e, 'data-escape');
});


// ── Language names ───────────────────────────────────────────────────────────
//
// Shared, not owned by a page: the title page names the tracks you are picking
// and the request pages name the tracks a request was made with. This lived in
// the detail view until splitting the scripts showed the request rows reaching
// across for it.
//
// Anything not listed is shown as the source spelled it, rather than dropped.

const LANG_NAMES = {
  ita:'Italiano', eng:'English', fra:'Français', spa:'Español',
  deu:'Deutsch', por:'Português', jpn:'日本語', zho:'中文',
  ara:'العربية', rus:'Русский', kor:'한국어',
};
const langName = c => c.startsWith('forced-')
  ? `${langName(c.slice(7))} (forzati)`
  : LANG_NAMES[c] || c;


// formatSize() stops at GB and is used for file rows; volumes are routinely in
// terabytes, so the disk readout gets its own scale.
function fmtBytes(bytes) {
  if (bytes == null) return '—';
  const units = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'];
  let value = bytes, i = 0;
  while (value >= 1024 && i < units.length - 1) { value /= 1024; i++; }
  return `${value.toFixed(value >= 100 || i === 0 ? 0 : 1).replace('.', ',')} ${units[i]}`;
}


// How full is too full, in one place. The sidebar bar and the file page's bar
// were each carrying their own pair of numbers, and they had already drifted
// apart: the same volume read amber in one and fine in the other.
//
// Past 92% a 4K season may not fit, which is the number worth a red bar.
function diskLevel(pct) {
  if (pct >= 92) return 'is-critical';
  if (pct >= 80) return 'is-warning';
  return '';
}


registerActions({
  'session:logout': () => logout(),
  // The button sits inside the .alert; the positioned wrapper is its parent,
  // and that is what has to go, or an invisible box keeps covering the corner.
  'toast:dismiss':  (d, el) => el.closest('.alert')?.parentElement?.remove(),
  'theme:toggle':   () => toggleThemePanel(),
  'theme:select':   d => {
    applyTheme(d.theme);
    const th = THEMES.find(t => t.id === d.theme);
    showToast(`Tema "${th ? th.name : d.theme}" applicato`, 'success');
  },
  'player:toggleFullscreen': () => togglePlayerFullscreen(),
  'player:toggleZoom': () => togglePlayerZoom(),
});


// ── Theming System ─────────────────────────────────────────────────────────────

const THEMES = [
  {
    id: 'default',
    name: 'Blu Notte',
    tag: 'Classico',
    desc: 'L\'iconica palette dark navy con accenti blu cobalto e bagliori al neon.',
    bg: '#070A12',
    surface: '#10151F',
    accent: '#3D6BF5',
    isLight: false,
  },
  {
    id: 'rose',
    name: 'Rosa Neon',
    tag: 'Cyberpunk',
    desc: 'Atmosfera dark velvet con intensi riflessi rosa acceso e sfumature prugna.',
    bg: '#0E0713',
    surface: '#170D20',
    accent: '#F43F85',
    isLight: false,
  },
  {
    id: 'emerald',
    name: 'Verde Smeraldo',
    tag: 'Matrix',
    desc: 'Fondo ossidiana e riflessi verde smeraldo / menta ad alta visibilità.',
    bg: '#05120B',
    surface: '#0A1E14',
    accent: '#10B981',
    isLight: false,
  },
  {
    id: 'amber',
    name: 'Arancione Fuoco',
    tag: 'Solare',
    desc: 'Tonalità calde carbone con contrasti solari ambra e arancione tramonto.',
    bg: '#120904',
    surface: '#1C1108',
    accent: '#F97316',
    isLight: false,
  },
  {
    id: 'light',
    name: 'Bianco Perla',
    tag: 'Luminoso',
    desc: 'Stile chiaro, pulito e moderno con superfici bianco porcellana e blu zaffiro.',
    bg: '#EDF1F7',
    surface: '#FFFFFF',
    accent: '#2563EB',
    isLight: true,
  },
  {
    id: 'purple',
    name: 'Viola Galassia',
    tag: 'Cosmico',
    desc: 'Nero galattico con riflessi ultravioletti e ametista misteriosi ed eleganti.',
    bg: '#0B0716',
    surface: '#130D26',
    accent: '#9333EA',
    isLight: false,
  },
  {
    id: 'cyan',
    name: 'Ciano Abissale',
    tag: 'Vaporwave',
    desc: 'Nero abisso profondo con accenti ciano elettrico e bagliori oceanici.',
    bg: '#040E14',
    surface: '#091822',
    accent: '#06B6D4',
    isLight: false,
  },
  {
    id: 'oled',
    name: 'Nero OLED',
    tag: 'AMOLED',
    desc: 'Nero assoluto 100% per il massimo risparmio energetico e contrasto crimson.',
    bg: '#000000',
    surface: '#09090B',
    accent: '#E11D48',
    isLight: false,
  },
  {
    id: 'crimson',
    name: 'Rosso Rubino',
    tag: 'Passione',
    desc: 'Tonalità dark crimson sofisticata con accenti rosso fuoco decisi.',
    bg: '#110608',
    surface: '#1D0B0F',
    accent: '#DC2626',
    isLight: false,
  },
];

function getCurrentTheme() {
  return document.documentElement.getAttribute('data-theme') || 'default';
}

function applyTheme(themeId, saveToServer = true) {
  const targetTheme = THEMES.some(t => t.id === themeId) ? themeId : 'default';

  if (targetTheme === 'default') {
    document.documentElement.removeAttribute('data-theme');
  } else {
    document.documentElement.setAttribute('data-theme', targetTheme);
  }

  const themeObj = THEMES.find(t => t.id === targetTheme) || THEMES[0];
  const metaTheme = document.getElementById('meta-theme-color');
  if (metaTheme && themeObj) metaTheme.setAttribute('content', themeObj.bg);

  try {
    localStorage.setItem('sc_theme', targetTheme);
  } catch (e) {}

  updateThemeUI(targetTheme);

  if (saveToServer && _me && _me.user && _me.user.id) {
    _saveThemeToServer(targetTheme);
  }
}

async function _saveThemeToServer(themeId) {
  try {
    const res = await _nativeFetch('/api/auth/theme', _withCsrfHeader({
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ theme: themeId }),
    }, 'PUT'));
    if (res.ok && _me && _me.user) {
      _me.user.theme = themeId;
    }
  } catch (err) {
    console.warn('Could not save theme to server', err);
  }
}

function updateThemeUI(activeTheme = getCurrentTheme()) {
  const currentObj = THEMES.find(t => t.id === activeTheme) || THEMES[0];

  // Update header theme panel items
  renderHeaderThemeOptions(activeTheme);

  // Update Settings page badge and cards if rendered
  const currentBadge = document.getElementById('current-theme-name');
  if (currentBadge) currentBadge.textContent = currentObj.name;

  document.querySelectorAll('.theme-card').forEach(card => {
    const isThis = card.dataset.theme === activeTheme;
    card.classList.toggle('is-active', isThis);
    const btn = card.querySelector('.btn-theme-apply');
    if (btn) {
      btn.className = isThis ? 'btn btn-sm btn-primary' : 'btn btn-sm btn-secondary';
      btn.innerHTML = isThis ? '<i class="ti ti-check me-1"></i>Attivo' : 'Seleziona';
    }
  });
}

function renderHeaderThemeOptions(activeTheme = getCurrentTheme()) {
  const container = document.getElementById('theme-options-list');
  if (!container) return;

  container.innerHTML = THEMES.map(t => {
    const isActive = t.id === activeTheme;
    return `
      <button class="theme-option-btn ${isActive ? 'is-active' : ''}" data-action="theme:select" data-theme="${t.id}" type="button">
        <div class="theme-swatch-pill" style="background:${t.bg}; border-color:${t.isLight ? 'rgba(0,0,0,.15)' : 'rgba(255,255,255,.15)'}">
          <div class="theme-swatch-dot" style="background:${t.accent}; color:${t.accent};"></div>
        </div>
        <div class="theme-option-info">
          <div class="theme-option-name">${escapeHtml(t.name)}</div>
          <div class="theme-option-desc">${escapeHtml(t.tag)} &bull; ${escapeHtml(t.desc)}</div>
        </div>
        <i class="ti ti-check theme-option-check"></i>
      </button>
    `;
  }).join('');
}

function toggleThemePanel() {
  const panel = document.getElementById('theme-panel');
  if (!panel) return;
  const opening = panel.style.display === 'none' || !panel.style.display;
  panel.style.display = opening ? 'block' : 'none';
  if (opening) {
    renderHeaderThemeOptions();
    // Close notifications panel if open
    const notif = document.getElementById('notif-panel');
    if (notif) notif.style.display = 'none';
  }
}

document.addEventListener('click', event => {
  const panel = document.getElementById('theme-panel');
  if (!panel || panel.style.display === 'none') return;
  if (!event.target.closest('#theme-panel') && !event.target.closest('[data-action="theme:toggle"]')) {
    panel.style.display = 'none';
  }
});


// ── PWA Registration & Safari / Mobile Player Enhancements ─────────────────────

function isSafariOrIOS() {
  const ua = navigator.userAgent || '';
  const isIOS = /iPad|iPhone|iPod/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  const isSafari = /^((?!chrome|android|crios|fxios|edgios).)*safari/i.test(ua);
  return isIOS || isSafari;
}

(function _registerServiceWorker() {
  if ('serviceWorker' in navigator && window.location.protocol !== 'file:') {
    window.addEventListener('load', () => {
      navigator.serviceWorker.register('/sw.js').catch(() => {});
    });
  }
})();

// Screen Wake Lock during video playback
let _playerWakeLock = null;

async function _acquireWakeLock() {
  if (!('wakeLock' in navigator) || document.visibilityState !== 'visible') return;
  if (_playerWakeLock) return;
  try {
    _playerWakeLock = await navigator.wakeLock.request('screen');
    _playerWakeLock.addEventListener('release', () => {
      _playerWakeLock = null;
    });
  } catch (_) {}
}

function _releaseWakeLock() {
  if (_playerWakeLock) {
    try { _playerWakeLock.release(); } catch (_) {}
    _playerWakeLock = null;
  }
}

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') {
    const v = getActiveVideoPlayer();
    if (v && !v.paused && !v.ended) _acquireWakeLock();
  } else {
    _releaseWakeLock();
  }
});

['play', 'playing'].forEach(evt => {
  document.addEventListener(evt, (e) => {
    if (e.target && e.target.tagName === 'VIDEO') _acquireWakeLock();
  }, true);
});
['pause', 'ended'].forEach(evt => {
  document.addEventListener(evt, (e) => {
    if (e.target && e.target.tagName === 'VIDEO') _releaseWakeLock();
  }, true);
});

// MediaSession API (OS Lock Screen / Control Center / Notification Controls)
function updatePlayerMediaSession(video, { title = 'Riproduzione', subtitle = '', poster = '' } = {}) {
  if (!('mediaSession' in navigator)) return;
  try {
    const artwork = [];
    if (poster) {
      artwork.push({ src: poster, sizes: '512x512', type: 'image/jpeg' });
    } else {
      artwork.push({ src: '/static/logo.png', sizes: '192x192', type: 'image/png' });
    }
    navigator.mediaSession.metadata = new MediaMetadata({
      title: String(title || 'Riproduzione'),
      artist: String(subtitle || 'SC Panel'),
      album: 'SC Panel',
      artwork,
    });
    navigator.mediaSession.setActionHandler('play', () => { video?.play?.().catch(() => {}); });
    navigator.mediaSession.setActionHandler('pause', () => { video?.pause?.(); });
    navigator.mediaSession.setActionHandler('seekbackward', (d) => {
      if (video) video.currentTime = Math.max(0, video.currentTime - (d?.seekOffset || 10));
    });
    navigator.mediaSession.setActionHandler('seekforward', (d) => {
      if (video) video.currentTime = Math.min(video.duration || Infinity, video.currentTime + (d?.seekOffset || 10));
    });
  } catch (_) {}
}

function togglePlayerLock(containerEl) {
  const container = containerEl || getActiveVideoPlayer()?.closest('.player-container');
  if (!container) return;
  const locked = !container.classList.contains('is-locked');
  container.classList.toggle('is-locked', locked);
  const video = container.querySelector('video');
  if (video) {
    video.controls = !locked;
  }
  container.closest('.player-shell')?.querySelectorAll('[data-action="player:toggleLock"] i').forEach(icon => {
    icon.className = locked ? 'ti ti-lock-open' : 'ti ti-lock';
  });
  const shield = container.querySelector('.player-lock-shield');
  if (shield) {
    shield.classList.toggle('show-hint', locked);
    if (locked) {
      clearTimeout(shield._hintTimer);
      shield._hintTimer = setTimeout(() => shield.classList.remove('show-hint'), 2200);
    }
  }
}

registerActions({
  'player:toggleLock': (d, el) => togglePlayerLock(el.closest('.player-shell')?.querySelector('.player-container')),
  'native:changeServer': () => {
    if (window.SCPanelApp && typeof window.SCPanelApp.changeServer === 'function') {
      window.SCPanelApp.changeServer();
    }
  },
});

if (window.SCPanelApp) {
  document.addEventListener('DOMContentLoaded', () => {
    document.querySelectorAll('[data-hide-in-native-app]').forEach(el => { el.style.display = 'none'; });
    document.querySelectorAll('[data-native-app-only]').forEach(el => { el.style.display = ''; });
  });
}

function _ensurePlayerTouchOverlays(container) {
  if (!container || container._touchEnhanced) return;
  container._touchEnhanced = true;

  const leftFb = document.createElement('div');
  leftFb.className = 'player-seek-feedback left';
  leftFb.innerHTML = '<i class="ti ti-rewind-backward-10" style="font-size:22px"></i><span>-10s</span>';

  const rightFb = document.createElement('div');
  rightFb.className = 'player-seek-feedback right';
  rightFb.innerHTML = '<i class="ti ti-rewind-forward-10" style="font-size:22px"></i><span>+10s</span>';

  const shield = document.createElement('div');
  shield.className = 'player-lock-shield';
  shield.innerHTML = `<button type="button" class="player-unlock-pill" data-action="player:toggleLock">
    <i class="ti ti-lock-open"></i><span>Controlli bloccati — Tocca per sbloccare</span>
  </button>`;
  shield.addEventListener('click', (e) => {
    if (e.target.closest('.player-unlock-pill')) return;
    shield.classList.add('show-hint');
    clearTimeout(shield._hintTimer);
    shield._hintTimer = setTimeout(() => shield.classList.remove('show-hint'), 2200);
  });

  container.appendChild(leftFb);
  container.appendChild(rightFb);
  container.appendChild(shield);

  let lastTapAt = 0;
  let lastTapSide = null;
  container.addEventListener('touchend', (e) => {
    if (container.classList.contains('is-locked')) return;
    if (e.touches && e.touches.length > 0) return;
    const t = e.changedTouches && e.changedTouches[0];
    if (!t) return;
    if (e.target.closest('button, a, .dropdown-menu, .next-episode-card, .player-fs-header')) return;
    const rect = container.getBoundingClientRect();
    if (t.clientY - rect.top > rect.height - 64) return;
    const relX = (t.clientX - rect.left) / (rect.width || 1);
    const side = relX < 0.38 ? 'left' : (relX > 0.62 ? 'right' : null);
    if (!side) { lastTapAt = 0; return; }

    const now = Date.now();
    if (now - lastTapAt < 300 && lastTapSide === side) {
      lastTapAt = 0;
      const video = container.querySelector('video');
      if (video) {
        const delta = side === 'left' ? -10 : 10;
        video.currentTime = Math.max(0, Math.min(video.duration || Infinity, video.currentTime + delta));
        const fb = side === 'left' ? leftFb : rightFb;
        fb.classList.add('show');
        clearTimeout(fb._t);
        fb._t = setTimeout(() => fb.classList.remove('show'), 550);
      }
      if (e.cancelable) e.preventDefault();
    } else {
      lastTapAt = now;
      lastTapSide = side;
    }
  }, { passive: false });
}

document.addEventListener('shown.bs.modal', (e) => {
  const modal = e.target;
  if (modal && (modal.id === 'player-modal' || modal.id === 'stream-player-modal')) {
    const container = modal.querySelector('.player-container');
    _ensurePlayerTouchOverlays(container);
    // Inject lock button into header toolbar next to zoom button if not present yet
    const zoomBtn = modal.querySelector('#player-zoom-btn, #stream-player-zoom-btn');
    if (zoomBtn && !modal.querySelector('[data-action="player:toggleLock"]')) {
      const lockBtn = document.createElement('button');
      lockBtn.type = 'button';
      lockBtn.className = 'btn btn-sm btn-dark';
      lockBtn.setAttribute('data-action', 'player:toggleLock');
      lockBtn.title = 'Blocca controlli tocco';
      lockBtn.innerHTML = '<i class="ti ti-lock"></i>';
      zoomBtn.parentNode.insertBefore(lockBtn, zoomBtn);
    }
  }
});

document.addEventListener('hidden.bs.modal', (e) => {
  const modal = e.target;
  if (modal && (modal.id === 'player-modal' || modal.id === 'stream-player-modal')) {
    _releaseWakeLock();
    const container = modal.querySelector('.player-container');
    if (container && container.classList.contains('is-locked')) {
      togglePlayerLock(container);
    }
  }
});

