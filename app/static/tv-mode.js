/* FilmViewer — Fire TV / 10-Foot UI, Spatial D-Pad Navigation, Voice Input & Remote Player */
(function (global) {
  'use strict';

  const TV_UA_RE = /\b(AFT[A-Z0-9]+|SCFilmViewerFireTV|FireTV|Android TV|SmartTV|MIBOX|SHIELD|BRAVIA)\b/i;

  function detectTVMode() {
    try {
      const params = new URLSearchParams(global.location.search || '');
      const tvParam = params.get('tv');
      if (tvParam === '1' || tvParam === 'true') {
        try { localStorage.setItem('sc_tv_mode', '1'); } catch (_) {}
        return true;
      }
      if (tvParam === '0' || tvParam === 'false') {
        try { localStorage.removeItem('sc_tv_mode'); } catch (_) {}
        return false;
      }
    } catch (_) {}

    if (global.SCFireTV === true) return true;
    if (global.SCPanelApp && typeof global.SCPanelApp.isFireTV === 'function') {
      try {
        if (global.SCPanelApp.isFireTV()) return true;
      } catch (_) {}
    }
    try {
      if (localStorage.getItem('sc_tv_mode') === '1') return true;
    } catch (_) {}

    const ua = (global.navigator && global.navigator.userAgent) || '';
    return TV_UA_RE.test(ua);
  }

  function applyTVClass() {
    const active = detectTVMode();
    document.documentElement.classList.toggle('is-tv', active);
    return active;
  }

  applyTVClass();

  function isTVActive() {
    return document.documentElement.classList.contains('is-tv');
  }

  function isNativeFireTVApp() {
    return !!(global.SCPanelApp && typeof global.SCPanelApp.isFireTV === 'function' && global.SCPanelApp.isFireTV());
  }

  // ── Native Bridge Callbacks (Resume / Voice / Back / Media Keys) ──────────
  global.__onFireTVResume = async function () {
    // Called by Fire TV APK after TV wake / app resume when 5s ping succeeded.
    // Verifies session validity: if expired, sends user to /login; otherwise keeps session intact.
    if (global.location.pathname === '/login') return;
    try {
      const fetcher = typeof global._nativeFetch === 'function' ? global._nativeFetch : global.fetch;
      const res = await fetcher('/api/auth/me', { credentials: 'same-origin' });
      if (!res.ok) {
        if (global.Jam && typeof global.Jam.leaveRoom === 'function') {
          try { global.Jam.leaveRoom(); } catch (_) {}
        }
        global.location.href = '/login';
        return;
      }
      if (typeof global.refreshNotifications === 'function') global.refreshNotifications();
      if (typeof global.refreshContinueWatching === 'function') global.refreshContinueWatching();
    } catch (_) {
      // Network might still be settling; let normal error handling manage it
    }
  };

  function setInputValueAndDispatch(input, value) {
    if (!input) return;
    input.value = value;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    input.dispatchEvent(new Event('change', { bubbles: true }));
  }

  global.__onNativeVoiceResult = function (targetId, text) {
    const cleaned = String(text || '').trim();
    if (!cleaned) return;
    const input = document.getElementById(targetId);
    if (!input) return;

    if (targetId === 'search-input' && typeof global.doSearch === 'function') {
      input.value = cleaned;
      input.dispatchEvent(new Event('change', { bubbles: true }));
      global.doSearch();
    } else {
      setInputValueAndDispatch(input, cleaned);
      if (targetId === 'fm-search-input' && typeof global.onFmSearchInput === 'function') {
        global.onFmSearchInput(cleaned);
      }
    }
    try { input.focus(); } catch (_) {}
  };

  global.__onNativeVoiceError = function (targetId, msg) {
    if (typeof global.showToast === 'function') {
      global.showToast(msg || 'Dettatura vocale non disponibile', 'warning');
    }
    const input = document.getElementById(targetId);
    if (input) {
      try { input.focus(); } catch (_) {}
    }
  };

  function triggerVoiceInput(inputId, promptText, btnEl) {
    const input = document.getElementById(inputId);
    if (global.SCPanelApp && typeof global.SCPanelApp.startVoiceInput === 'function') {
      global.SCPanelApp.startVoiceInput(inputId, promptText || 'Parla ora...');
      return;
    }

    const SR = global.SpeechRecognition || global.webkitSpeechRecognition;
    if (SR) {
      try {
        const rec = new SR();
        rec.lang = 'it-IT';
        rec.interimResults = false;
        rec.maxAlternatives = 1;
        if (btnEl) btnEl.classList.add('is-listening');
        rec.onresult = function (ev) {
          const spoken = ev && ev.results && ev.results[0] && ev.results[0][0] ? ev.results[0][0].transcript : '';
          if (spoken) global.__onNativeVoiceResult(inputId, spoken);
        };
        rec.onerror = function () {
          if (btnEl) btnEl.classList.remove('is-listening');
          global.__onNativeVoiceError(inputId, 'Impossibile riconoscere la voce.');
        };
        rec.onend = function () {
          if (btnEl) btnEl.classList.remove('is-listening');
        };
        rec.start();
        return;
      } catch (_) {
        if (btnEl) btnEl.classList.remove('is-listening');
      }
    }

    if (typeof global.showToast === 'function') {
      global.showToast('Usa il tasto microfono sulla tastiera o sul telecomando.', 'info');
    }
    if (input) {
      try { input.focus(); } catch (_) {}
    }
  }

  function attachVoiceButton(inputId, promptText, mode) {
    const input = document.getElementById(inputId);
    if (!input || input.dataset.tvVoiceWired === '1') return;
    if (!isTVActive() && !isNativeFireTVApp()) return;
    input.dataset.tvVoiceWired = '1';

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'tv-voice-btn';
    btn.setAttribute('aria-label', 'Dettatura vocale');
    btn.title = 'Dettatura vocale con telecomando';
    btn.innerHTML = '<i class="ti ti-microphone"></i><span class="tv-voice-label">Voce</span>';
    btn.addEventListener('click', function (e) {
      e.preventDefault();
      e.stopPropagation();
      triggerVoiceInput(inputId, promptText, btn);
    });

    if (mode === 'searchbar') {
      const searchBtn = input.parentElement && input.parentElement.querySelector('.sc-search-btn');
      if (searchBtn) {
        input.parentElement.insertBefore(btn, searchBtn);
      } else {
        input.parentElement.appendChild(btn);
      }
    } else if (mode === 'input-group') {
      input.parentElement.appendChild(btn);
    } else {
      const wrap = document.createElement('div');
      wrap.className = 'tv-input-voice-wrap';
      input.parentNode.insertBefore(wrap, input);
      wrap.appendChild(input);
      wrap.appendChild(btn);
    }
  }

  function injectVoiceControls() {
    if (!isTVActive() && !isNativeFireTVApp()) return;
    attachVoiceButton('search-input', 'Pronuncia il titolo del film o serie TV', 'searchbar');
    attachVoiceButton('fm-search-input', 'Pronuncia il nome del file da cercare', 'input-group');
    attachVoiceButton('sc-prompt-input', 'Detta il testo', 'wrap');
    attachVoiceButton('auth-username', 'Pronuncia il nome utente', 'wrap');
  }

  function injectLoginServerButton() {
    if (!global.SCPanelApp && !isTVActive()) return;
    const footer = document.getElementById('auth-footer');
    if (!footer || document.getElementById('tv-change-server-btn')) return;
    if (!global.SCPanelApp || typeof global.SCPanelApp.changeServer !== 'function') return;

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.id = 'tv-change-server-btn';
    btn.className = 'tv-login-server-btn';
    btn.innerHTML = '<i class="ti ti-server-cog"></i><span>Cambia Server (IP / Porta)</span>';
    btn.addEventListener('click', function () {
      global.SCPanelApp.changeServer();
    });
    footer.parentNode.insertBefore(btn, footer);
  }

  // ── Spatial D-Pad Navigation Engine ────────────────────────────────────────
  const FOCUSABLE_SELECTOR = [
    'a[href]',
    'button',
    'input:not([type="hidden"])',
    'select',
    'textarea',
    '[tabindex]:not([tabindex="-1"])',
    '.result-card',
    '.cw-card',
    '.fav-card',
    '.fm-toggle',
    '.req-group-header',
    '.dropdown-item',
    '.tv-osd-btn',
    '.tv-seek-slider',
    '.tv-player-menu-item',
  ].join(', ');

  function isElementVisible(el) {
    if (!el || !el.isConnected) return false;
    if (el.disabled) return false;
    if (el.getAttribute('aria-hidden') === 'true') return false;
    const style = global.getComputedStyle(el);
    if (!style || style.display === 'none' || style.visibility === 'hidden' || style.pointerEvents === 'none') {
      return false;
    }
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0 || rect.height <= 0) return false;
    return true;
  }

  function ensureFocusableNodes(root) {
    if (!isTVActive()) return;
    const scope = root || document;
    const nonNative = scope.querySelectorAll(
      '.result-card, .cw-card, .fav-card, .fm-toggle, .req-group-header, [data-action]:not(button):not(a):not(input):not(select):not(textarea)'
    );
    nonNative.forEach(function (el) {
      if (el.classList.contains('cw-quick-play')) return;
      if (!el.hasAttribute('tabindex')) {
        el.setAttribute('tabindex', '0');
      }
      if (!el.hasAttribute('role') && el.tagName !== 'A' && el.tagName !== 'BUTTON') {
        el.setAttribute('role', 'button');
      }
    });
  }

  function getActiveScope() {
    const openTrackMenu = document.querySelector('.tv-player-menu-backdrop.is-open');
    if (openTrackMenu) return openTrackMenu;

    const openOsd = document.querySelector('.tv-player-osd.is-visible');
    if (openOsd && TVPlayer.isActive()) return openOsd;

    const openDropdown = document.querySelector('.dropdown-menu.show');
    if (openDropdown) return openDropdown;

    const modals = Array.from(document.querySelectorAll('.modal.show, .modal[style*="display: block"]'));
    if (modals.length) return modals[modals.length - 1];

    const themePanel = document.getElementById('theme-panel');
    if (themePanel && themePanel.style.display === 'block') return themePanel;

    const notifPanel = document.getElementById('notif-panel');
    if (notifPanel && notifPanel.style.display === 'block') return notifPanel;

    return document.body;
  }

  function getCandidates(scope) {
    const root = scope || getActiveScope();
    ensureFocusableNodes(root);
    const list = Array.from(root.querySelectorAll(FOCUSABLE_SELECTOR));
    return list.filter(function (el) {
      if (el.tagName === 'VIDEO') return false;
      if (el.classList.contains('cw-quick-play')) return false;
      if (el.getAttribute('tabindex') === '-1') return false;
      if (isTVActive() && el.closest('#player-modal, #stream-player-modal')) {
        // Inside TV player modal, only navigate OSD / Menu / Next Episode buttons
        if (!el.closest('.tv-player-osd, .tv-player-menu-backdrop, .next-episode-card, .jam-player-overlay, #stream-player-error')) {
          return false;
        }
      }
      return isElementVisible(el);
    });
  }

  /**
   * Pure geometric candidate selector.
   * Accepts an array of { el, rect } items (or DOM elements) for easy unit testing.
   */
  function findNextCandidate(currentEl, currentRect, direction, items) {
    if (!currentRect || !items || !items.length) return null;

    const fromCx = currentRect.left + currentRect.width / 2;
    const fromCy = currentRect.top + currentRect.height / 2;

    let best = null;
    let bestScore = Infinity;

    for (let i = 0; i < items.length; i++) {
      const item = items[i];
      const el = item.el || item;
      if (el === currentEl) continue;
      const r = item.rect || el.getBoundingClientRect();
      if (!r || r.width <= 0 || r.height <= 0) continue;

      const toCx = r.left + r.width / 2;
      const toCy = r.top + r.height / 2;
      const dx = toCx - fromCx;
      const dy = toCy - fromCy;

      let primaryDist = 0;
      let crossDist = 0;
      let aligned = false;

      if (direction === 'left') {
        if (dx >= -2) continue;
        primaryDist = -dx;
        crossDist = Math.abs(dy);
        aligned = Math.min(currentRect.bottom, r.bottom) - Math.max(currentRect.top, r.top) > 4;
      } else if (direction === 'right') {
        if (dx <= 2) continue;
        primaryDist = dx;
        crossDist = Math.abs(dy);
        aligned = Math.min(currentRect.bottom, r.bottom) - Math.max(currentRect.top, r.top) > 4;
      } else if (direction === 'up') {
        if (dy >= -2) continue;
        primaryDist = -dy;
        crossDist = Math.abs(dx);
        aligned = Math.min(currentRect.right, r.right) - Math.max(currentRect.left, r.left) > 4;
      } else if (direction === 'down') {
        if (dy <= 2) continue;
        primaryDist = dy;
        crossDist = Math.abs(dx);
        aligned = Math.min(currentRect.right, r.right) - Math.max(currentRect.left, r.left) > 4;
      } else {
        continue;
      }

      const score = primaryDist + crossDist * (aligned ? 1.5 : 4.2);
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }
    return best;
  }

  function focusElement(el) {
    if (!el) return false;
    try {
      el.focus({ preventScroll: false });
    } catch (_) {
      try { el.focus(); } catch (_) {}
    }
    if (typeof el.scrollIntoView === 'function') {
      try {
        el.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'smooth' });
      } catch (_) {
        try { el.scrollIntoView(false); } catch (_) {}
      }
    }
    return true;
  }

  function moveFocus(direction) {
    const scope = getActiveScope();
    const candidates = getCandidates(scope);
    if (!candidates.length) return false;

    const active = document.activeElement;
    if (!active || active === document.body || !scope.contains(active) || !isElementVisible(active)) {
      return focusElement(candidates[0]);
    }

    const items = candidates.map(function (el) {
      return { el: el, rect: el.getBoundingClientRect() };
    });

    // When browsing horizontally inside a shelf-rail, prefer staying on the same rail first
    if ((direction === 'left' || direction === 'right') && active.closest && active.closest('.shelf-rail')) {
      const rail = active.closest('.shelf-rail');
      const railItems = items.filter(function (it) { return rail.contains(it.el); });
      const sameRailNext = findNextCandidate(active, active.getBoundingClientRect(), direction, railItems);
      if (sameRailNext) {
        return focusElement(sameRailNext);
      }
    }

    const next = findNextCandidate(active, active.getBoundingClientRect(), direction, items);
    if (next) {
      return focusElement(next);
    }
    return false;
  }

  function shouldAllowInputArrow(el, direction) {
    if (!el) return false;
    const tag = el.tagName;
    if (tag === 'TEXTAREA') {
      return false; // Let textarea navigate lines naturally
    }
    if (tag === 'SELECT') {
      return direction === 'left' || direction === 'right';
    }
    if (tag === 'INPUT') {
      const type = (el.type || 'text').toLowerCase();
      if (type === 'range') {
        return direction === 'up' || direction === 'down';
      }
      if (['checkbox', 'radio', 'button', 'submit', 'reset'].includes(type)) {
        return true;
      }
      if (direction === 'up' || direction === 'down') return true;
      const val = el.value || '';
      try {
        const start = el.selectionStart;
        const end = el.selectionEnd;
        if (direction === 'left' && start === 0 && end === 0) return true;
        if (direction === 'right' && start === val.length && end === val.length) return true;
        return false;
      } catch (_) {
        return val.length === 0;
      }
    }
    return true;
  }

  function activateFocusedElement(el) {
    if (!el) return false;
    if (el.classList.contains('fav-card')) {
      const target = el.querySelector('.fav-poster-wrap') || el.querySelector('[data-action="fav:open"]');
      if (target) { target.click(); return true; }
    }
    const tag = el.tagName;
    if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') {
      return false;
    }
    el.click();
    return true;
  }

  function focusInitialForContext(container) {
    if (!isTVActive()) return;
    const scope = container || getActiveScope();
    const preferredSelectors = [
      '#cw-modal-btn-resume',
      '#sc-confirm-ok',
      '#sc-prompt-input',
      '#auth-username',
      '#tv-osd-play',
      '.th-cta .btn-success',
      '.th-cta .btn-primary',
      '#sh-spotlight-watch',
      '#cat-all',
      '.result-card',
      '.cw-card',
    ];
    for (let i = 0; i < preferredSelectors.length; i++) {
      const el = scope.querySelector(preferredSelectors[i]);
      if (el && isElementVisible(el)) {
        focusElement(el);
        return;
      }
    }
    const candidates = getCandidates(scope);
    if (candidates.length) focusElement(candidates[0]);
  }

  // ── Custom TV Video Player Controller ─────────────────────────────────────
  const TVPlayer = (function () {
    let _osdTimer = null;
    let _feedbackTimer = null;
    let _syncWired = new WeakSet();

    function getActiveModal() {
      const streamModal = document.getElementById('stream-player-modal');
      if (streamModal && (streamModal.classList.contains('show') || streamModal.style.display === 'block')) {
        return streamModal;
      }
      const playerModal = document.getElementById('player-modal');
      if (playerModal && (playerModal.classList.contains('show') || playerModal.style.display === 'block')) {
        return playerModal;
      }
      return null;
    }

    function isActive() {
      return isTVActive() && !!getActiveModal();
    }

    function getVideo(modal) {
      const m = modal || getActiveModal();
      if (!m) return null;
      return m.querySelector('video');
    }

    function formatClock(sec) {
      if (!sec || !isFinite(sec) || sec < 0) return '0:00';
      const total = Math.floor(sec);
      const h = Math.floor(total / 3600);
      const m = Math.floor((total % 3600) / 60);
      const s = total % 60;
      if (h > 0) {
        return h + ':' + String(m).padStart(2, '0') + ':' + String(s).padStart(2, '0');
      }
      return m + ':' + String(s).padStart(2, '0');
    }

    function ensureOverlay(modal) {
      if (!modal || !isTVActive()) return null;
      const container = modal.querySelector('.player-container');
      if (!container) return null;

      let osd = container.querySelector('.tv-player-osd');
      if (!osd) {
        osd = document.createElement('div');
        osd.className = 'tv-player-osd';
        osd.innerHTML = [
          '<div class="tv-osd-top">',
          '  <div>',
          '    <div class="tv-osd-title"></div>',
          '    <div class="tv-osd-sub"></div>',
          '  </div>',
          '  <div class="tv-osd-hint">D-Pad: Controlli • OK: Play/Pausa • Indietro: Chiudi</div>',
          '</div>',
          '<div class="tv-osd-bottom">',
          '  <div class="tv-osd-progress-row">',
          '    <span class="tv-osd-time tv-osd-cur">0:00</span>',
          '    <input type="range" class="tv-seek-slider" min="0" max="1000" value="0" aria-label="Posizione video">',
          '    <span class="tv-osd-time tv-osd-dur">0:00</span>',
          '  </div>',
          '  <div class="tv-osd-controls">',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="rew"><i class="ti ti-rewind-backward-10"></i><span>-10s</span></button>',
          '    <button type="button" class="tv-osd-btn is-primary" id="tv-osd-play" data-tv-ctrl="play"><i class="ti ti-player-pause-filled"></i><span>Pausa</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="ff"><i class="ti ti-rewind-forward-10"></i><span>+10s</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="audio" style="display:none"><i class="ti ti-volume"></i><span class="tv-lbl">Audio</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="subs" style="display:none"><i class="ti ti-badge-cc"></i><span class="tv-lbl">Sottotitoli</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="quality" style="display:none"><i class="ti ti-badge-hd"></i><span class="tv-lbl">Qualità</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="zoom"><i class="ti ti-aspect-ratio"></i><span class="tv-lbl">Riempi</span></button>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="next" style="display:none"><i class="ti ti-player-track-next"></i><span>Prossimo</span></button>',
          '    <span class="tv-osd-spacer"></span>',
          '    <button type="button" class="tv-osd-btn" data-tv-ctrl="close"><i class="ti ti-x"></i><span>Esci</span></button>',
          '  </div>',
          '</div>',
        ].join('');
        container.appendChild(osd);

        const fb = document.createElement('div');
        fb.className = 'tv-player-feedback';
        container.appendChild(fb);

        const menuBackdrop = document.createElement('div');
        menuBackdrop.className = 'tv-player-menu-backdrop';
        menuBackdrop.innerHTML = [
          '<div class="tv-player-menu-card">',
          '  <div class="tv-player-menu-title"></div>',
          '  <div class="tv-player-menu-list"></div>',
          '  <button type="button" class="tv-osd-btn tv-menu-close" style="align-self:flex-end">Chiudi</button>',
          '</div>',
        ].join('');
        container.appendChild(menuBackdrop);

        menuBackdrop.querySelector('.tv-menu-close').addEventListener('click', function () {
          closeTrackMenu(modal);
        });
        menuBackdrop.addEventListener('click', function (e) {
          if (e.target === menuBackdrop) closeTrackMenu(modal);
        });

        osd.addEventListener('click', function (e) {
          const btn = e.target.closest('[data-tv-ctrl]');
          if (!btn) return;
          handleControlClick(modal, btn.getAttribute('data-tv-ctrl'));
        });

        const slider = osd.querySelector('.tv-seek-slider');
        slider.addEventListener('input', function () {
          const v = getVideo(modal);
          if (v && v.duration && isFinite(v.duration)) {
            v.currentTime = (Number(slider.value) / 1000) * v.duration;
            resetAutoHide(modal);
          }
        });
      }

      const video = getVideo(modal);
      if (video && !_syncWired.has(video)) {
        _syncWired.add(video);
        video.controls = false;
        video.addEventListener('timeupdate', function () { syncState(modal); });
        video.addEventListener('play', function () { syncState(modal); resetAutoHide(modal); });
        video.addEventListener('pause', function () { syncState(modal); showOsd(modal, false); });
        video.addEventListener('loadedmetadata', function () { syncState(modal); });
      }
      if (video) video.controls = false;

      syncState(modal);
      return osd;
    }

    function syncState(modal) {
      const m = modal || getActiveModal();
      if (!m) return;
      const container = m.querySelector('.player-container');
      const osd = container && container.querySelector('.tv-player-osd');
      if (!osd) return;
      const video = getVideo(m);

      // Title & subtitle
      const isStream = m.id === 'stream-player-modal';
      const titleSrc = document.getElementById(isStream ? 'stream-player-modal-title' : 'player-modal-title');
      const subSrc = document.getElementById(isStream ? 'stream-player-modal-sub' : 'player-fs-sub');
      const titleEl = osd.querySelector('.tv-osd-title');
      const subEl = osd.querySelector('.tv-osd-sub');
      if (titleEl && titleSrc) titleEl.textContent = titleSrc.textContent || 'Riproduzione';
      if (subEl && subSrc) subEl.textContent = subSrc.textContent || '';

      // Play/Pause button
      const playBtn = osd.querySelector('[data-tv-ctrl="play"]');
      if (playBtn && video) {
        const paused = video.paused;
        playBtn.innerHTML = paused
          ? '<i class="ti ti-player-play-filled"></i><span>Riproduci</span>'
          : '<i class="ti ti-player-pause-filled"></i><span>Pausa</span>';
      }

      // Time & progress
      const curEl = osd.querySelector('.tv-osd-cur');
      const durEl = osd.querySelector('.tv-osd-dur');
      const slider = osd.querySelector('.tv-seek-slider');
      if (video) {
        const cur = video.currentTime || 0;
        const dur = (video.duration && isFinite(video.duration)) ? video.duration : 0;
        if (curEl) curEl.textContent = formatClock(cur);
        if (durEl) durEl.textContent = formatClock(dur);
        if (slider && document.activeElement !== slider) {
          slider.value = dur > 0 ? String(Math.round((cur / dur) * 1000)) : '0';
        }
      }

      // Zoom state
      const zoomBtn = osd.querySelector('[data-tv-ctrl="zoom"]');
      if (zoomBtn && video && typeof global.isVideoZoomed === 'function') {
        const zoomed = global.isVideoZoomed(video);
        zoomBtn.classList.toggle('is-active', zoomed);
        const lbl = zoomBtn.querySelector('.tv-lbl');
        if (lbl) lbl.textContent = zoomed ? 'Originale' : 'Riempi';
      }

      // Audio / Subtitles / Quality / Next buttons
      const audioBtn = osd.querySelector('[data-tv-ctrl="audio"]');
      const subsBtn = osd.querySelector('[data-tv-ctrl="subs"]');
      const qualBtn = osd.querySelector('[data-tv-ctrl="quality"]');
      const nextBtn = osd.querySelector('[data-tv-ctrl="next"]');

      if (audioBtn) {
        const items = getTrackItems(m, 'audio');
        audioBtn.style.display = items.length > 1 ? '' : 'none';
      }
      if (subsBtn) {
        const items = getTrackItems(m, 'subs');
        subsBtn.style.display = items.length > 0 ? '' : 'none';
      }
      if (qualBtn) {
        const items = getTrackItems(m, 'quality');
        qualBtn.style.display = items.length > 1 ? '' : 'none';
      }
      if (nextBtn) {
        const hasStreamNext = isStream && !!global._nextEpisodeData;
        const hasLocalNext = !isStream && !!global._localNextFile;
        nextBtn.style.display = (hasStreamNext || hasLocalNext) ? '' : 'none';
      }
    }

    function getTrackItems(modal, kind) {
      const video = getVideo(modal);
      if (modal && modal.id === 'stream-player-modal') {
        const map = {
          audio: 'stream-player-audio-menu',
          subs: 'stream-player-subs-menu',
          quality: 'stream-player-quality-menu',
        };
        const menu = document.getElementById(map[kind]);
        if (menu) {
          const btns = Array.from(menu.querySelectorAll('.dropdown-item'));
          if (btns.length) {
            return btns.map(function (b) {
              return {
                label: (b.textContent || '').trim(),
                active: b.classList.contains('active'),
                select: function () { b.click(); },
              };
            });
          }
        }
      }
      // Native HTML5 textTracks fallback (e.g., local MKV/MP4 with WebVTT tracks)
      if (kind === 'subs' && video && video.textTracks && video.textTracks.length > 0) {
        const list = [{
          label: 'Disattivati',
          active: Array.from(video.textTracks).every(function (t) { return t.mode !== 'showing'; }),
          select: function () {
            for (let i = 0; i < video.textTracks.length; i++) video.textTracks[i].mode = 'disabled';
          },
        }];
        for (let i = 0; i < video.textTracks.length; i++) {
          (function (idx) {
            const t = video.textTracks[idx];
            list.push({
              label: t.label || t.language || ('Sottotitoli ' + (idx + 1)),
              active: t.mode === 'showing',
              select: function () {
                for (let j = 0; j < video.textTracks.length; j++) {
                  video.textTracks[j].mode = (j === idx) ? 'showing' : 'disabled';
                }
              },
            });
          })(i);
        }
        return list;
      }
      return [];
    }

    function openTrackMenu(modal, kind) {
      const m = modal || getActiveModal();
      if (!m) return;
      const backdrop = m.querySelector('.tv-player-menu-backdrop');
      if (!backdrop) return;
      const items = getTrackItems(m, kind);
      if (!items.length) {
        flashFeedback(m, 'Nessuna traccia disponibile');
        return;
      }
      const titles = { audio: 'Seleziona Audio', subs: 'Seleziona Sottotitoli', quality: 'Seleziona Qualità' };
      backdrop.querySelector('.tv-player-menu-title').textContent = titles[kind] || 'Opzioni';
      const listEl = backdrop.querySelector('.tv-player-menu-list');
      listEl.innerHTML = '';

      let activeBtn = null;
      items.forEach(function (item) {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = 'tv-player-menu-item' + (item.active ? ' is-selected' : '');
        b.innerHTML = '<span>' + item.label.replace(/</g, '&lt;') + '</span>' +
          (item.active ? '<i class="ti ti-check text-success"></i>' : '');
        b.addEventListener('click', function () {
          item.select();
          closeTrackMenu(m);
          syncState(m);
          flashFeedback(m, item.label);
        });
        listEl.appendChild(b);
        if (item.active && !activeBtn) activeBtn = b;
      });

      clearTimeout(_osdTimer);
      backdrop.classList.add('is-open');
      focusElement(activeBtn || listEl.firstElementChild);
    }

    function closeTrackMenu(modal) {
      const m = modal || getActiveModal();
      if (!m) return false;
      const backdrop = m.querySelector('.tv-player-menu-backdrop');
      if (!backdrop || !backdrop.classList.contains('is-open')) return false;
      backdrop.classList.remove('is-open');
      showOsd(m, true);
      const playBtn = m.querySelector('[data-tv-ctrl="play"]');
      if (playBtn) focusElement(playBtn);
      return true;
    }

    function flashFeedback(modal, htmlText) {
      const m = modal || getActiveModal();
      if (!m) return;
      const fb = m.querySelector('.tv-player-feedback');
      if (!fb) return;
      fb.innerHTML = htmlText;
      fb.classList.add('is-visible');
      clearTimeout(_feedbackTimer);
      _feedbackTimer = setTimeout(function () {
        fb.classList.remove('is-visible');
      }, 950);
    }

    function showOsd(modal, focusPlay) {
      const m = modal || getActiveModal();
      if (!m) return;
      const osd = ensureOverlay(m);
      if (!osd) return;
      syncState(m);
      osd.classList.add('is-visible');
      if (focusPlay) {
        const playBtn = osd.querySelector('[data-tv-ctrl="play"]');
        if (playBtn) focusElement(playBtn);
      }
      resetAutoHide(m);
    }

    function hideOsd(modal) {
      const m = modal || getActiveModal();
      if (!m) return;
      const osd = m.querySelector('.tv-player-osd');
      if (osd) osd.classList.remove('is-visible');
      clearTimeout(_osdTimer);
    }

    function resetAutoHide(modal) {
      clearTimeout(_osdTimer);
      const m = modal || getActiveModal();
      if (!m) return;
      const video = getVideo(m);
      const menuOpen = m.querySelector('.tv-player-menu-backdrop.is-open');
      if (!video || video.paused || menuOpen) return;
      _osdTimer = setTimeout(function () {
        hideOsd(m);
      }, 4500);
    }

    function togglePlayPause(modal) {
      const m = modal || getActiveModal();
      const video = getVideo(m);
      if (!video) return;
      if (video.paused) {
        video.play().catch(function () {});
        flashFeedback(m, '<i class="ti ti-player-play-filled"></i><span>Riproduzione</span>');
        resetAutoHide(m);
      } else {
        video.pause();
        flashFeedback(m, '<i class="ti ti-player-pause-filled"></i><span>In pausa</span>');
        showOsd(m, false);
      }
      syncState(m);
    }

    function seekBy(modal, seconds) {
      const m = modal || getActiveModal();
      const video = getVideo(m);
      if (!video) return;
      const dur = (video.duration && isFinite(video.duration)) ? video.duration : Infinity;
      video.currentTime = Math.max(0, Math.min(dur, (video.currentTime || 0) + seconds));
      const label = (seconds > 0 ? '+' : '') + seconds + 's';
      const icon = seconds > 0 ? 'ti-rewind-forward-10' : 'ti-rewind-backward-10';
      flashFeedback(m, '<i class="ti ' + icon + '"></i><span>' + label + '</span>');
      syncState(m);
      const osd = m.querySelector('.tv-player-osd');
      if (osd && osd.classList.contains('is-visible')) resetAutoHide(m);
    }

    function handleControlClick(modal, ctrl) {
      const m = modal || getActiveModal();
      if (!m) return;
      resetAutoHide(m);
      if (ctrl === 'play') togglePlayPause(m);
      else if (ctrl === 'rew') seekBy(m, -10);
      else if (ctrl === 'ff') seekBy(m, 10);
      else if (ctrl === 'audio') openTrackMenu(m, 'audio');
      else if (ctrl === 'subs') openTrackMenu(m, 'subs');
      else if (ctrl === 'quality') openTrackMenu(m, 'quality');
      else if (ctrl === 'zoom') {
        const v = getVideo(m);
        if (typeof global.togglePlayerZoom === 'function') global.togglePlayerZoom(v);
        syncState(m);
      } else if (ctrl === 'next') {
        if (m.id === 'stream-player-modal' && typeof global.playNextEpisode === 'function') {
          global.playNextEpisode();
        } else if (m.id === 'player-modal' && global._localNextFile && typeof global.playFile === 'function') {
          global.playFile(global._localNextFile.path, global._localNextFile.name);
        }
      } else if (ctrl === 'close') {
        if (typeof global.hideModal === 'function') global.hideModal(m.id);
      }
    }

    function handleKeyDown(e) {
      const modal = getActiveModal();
      if (!modal || !isTVActive()) return false;

      const osd = ensureOverlay(modal);
      const menuOpen = !!modal.querySelector('.tv-player-menu-backdrop.is-open');
      const osdVisible = !!(osd && osd.classList.contains('is-visible'));
      const key = e.key;
      const keyCode = e.keyCode;

      if (menuOpen) {
        if (key === 'Escape' || key === 'Esc' || key === 'Backspace') {
          e.preventDefault();
          e.stopImmediatePropagation();
          closeTrackMenu(modal);
          return true;
        }
        return false; // Let TVNav move inside track menu
      }

      // When OSD is hidden, D-Pad gives immediate media shortcuts
      if (!osdVisible) {
        if (key === 'ArrowLeft' || keyCode === 21) {
          e.preventDefault(); e.stopImmediatePropagation();
          seekBy(modal, -10);
          return true;
        }
        if (key === 'ArrowRight' || keyCode === 22) {
          e.preventDefault(); e.stopImmediatePropagation();
          seekBy(modal, 10);
          return true;
        }
        if (key === 'ArrowUp' || key === 'ArrowDown' || keyCode === 19 || keyCode === 20) {
          e.preventDefault(); e.stopImmediatePropagation();
          showOsd(modal, true);
          return true;
        }
        if (key === 'Enter' || key === ' ' || key === 'Spacebar' || keyCode === 23 || keyCode === 66) {
          e.preventDefault(); e.stopImmediatePropagation();
          togglePlayPause(modal);
          return true;
        }
      } else {
        resetAutoHide(modal);
        // Seek slider: Left/Right scrubs +-10s cleanly
        if (document.activeElement && document.activeElement.classList.contains('tv-seek-slider')) {
          if (key === 'ArrowLeft' || keyCode === 21) {
            e.preventDefault(); e.stopImmediatePropagation();
            seekBy(modal, -10);
            return true;
          }
          if (key === 'ArrowRight' || keyCode === 22) {
            e.preventDefault(); e.stopImmediatePropagation();
            seekBy(modal, 10);
            return true;
          }
        }
        if (key === 'Escape' || key === 'Esc') {
          e.preventDefault(); e.stopImmediatePropagation();
          const v = getVideo(modal);
          if (v && !v.paused) hideOsd(modal);
          else if (typeof global.hideModal === 'function') global.hideModal(modal.id);
          return true;
        }
      }
      return false;
    }

    function handleMediaKey(name) {
      const modal = getActiveModal();
      if (!modal) return;
      const v = getVideo(modal);
      if (name === 'play_pause') togglePlayPause(modal);
      else if (name === 'play' && v) { v.play().catch(function () {}); syncState(modal); }
      else if (name === 'pause' && v) { v.pause(); showOsd(modal, false); }
      else if (name === 'fast_forward') seekBy(modal, 10);
      else if (name === 'rewind') seekBy(modal, -10);
      else if (name === 'stop' && typeof global.hideModal === 'function') global.hideModal(modal.id);
      else if (name === 'next') handleControlClick(modal, 'next');
    }

    function handleBack() {
      const modal = getActiveModal();
      if (!modal) return false;
      if (closeTrackMenu(modal)) return true;
      const osd = modal.querySelector('.tv-player-osd');
      const v = getVideo(modal);
      if (osd && osd.classList.contains('is-visible') && v && !v.paused) {
        hideOsd(modal);
        return true;
      }
      if (typeof global.hideModal === 'function') {
        global.hideModal(modal.id);
      }
      return true;
    }

    return {
      isActive: isActive,
      ensureOverlay: ensureOverlay,
      syncState: syncState,
      showOsd: showOsd,
      hideOsd: hideOsd,
      handleKeyDown: handleKeyDown,
      handleMediaKey: handleMediaKey,
      handleBack: handleBack,
    };
  })();

  global.__onFireTVMediaKey = function (name) {
    TVPlayer.handleMediaKey(name);
  };

  global.__onFireTVMenuKey = function () {
    const firstNav = document.querySelector('aside.navbar .nav-link');
    if (firstNav && isElementVisible(firstNav)) {
      focusElement(firstNav);
    }
  };

  global.__handleFireTVBack = function () {
    if (TVPlayer.isActive() && TVPlayer.handleBack()) {
      return 'handled';
    }
    const modals = Array.from(document.querySelectorAll('.modal.show, .modal[style*="display: block"]'));
    if (modals.length && typeof global.hideModal === 'function') {
      global.hideModal(modals[modals.length - 1].id);
      return 'handled';
    }
    const themePanel = document.getElementById('theme-panel');
    if (themePanel && themePanel.style.display === 'block') {
      themePanel.style.display = 'none';
      return 'handled';
    }
    const notifPanel = document.getElementById('notif-panel');
    if (notifPanel && notifPanel.style.display === 'block') {
      notifPanel.style.display = 'none';
      return 'handled';
    }

    if (global.location.pathname === '/login') {
      const active = document.activeElement;
      if (active && (active.tagName === 'INPUT' || active.tagName === 'TEXTAREA')) {
        try { active.blur(); } catch (_) {}
        const submitBtn = document.getElementById('btn-submit');
        if (submitBtn && isElementVisible(submitBtn)) focusElement(submitBtn);
        return 'handled';
      }
      return 'exit';
    }

    const searchInput = document.getElementById('search-input');
    const pageSearch = document.getElementById('page-search');
    if (pageSearch && pageSearch.style.display !== 'none' && searchInput && searchInput.value.trim()) {
      if (typeof global.resetSearchHome === 'function') {
        global.resetSearchHome();
        return 'handled';
      }
    }

    const route = typeof global.parseHash === 'function' ? global.parseHash() : null;
    if (route && route.page && route.page !== 'search') {
      if (global.history && global.history.length > 1) {
        global.history.back();
        return 'handled';
      }
      if (typeof global.navigate === 'function') {
        global.navigate('search');
        return 'handled';
      }
    }

    return 'exit';
  };

  // ── Global Keyboard / D-Pad Listener ──────────────────────────────────────
  document.addEventListener('keydown', function (e) {
    if (!isTVActive()) return;

    if (TVPlayer.handleKeyDown(e)) {
      return;
    }

    const key = e.key;
    const keyCode = e.keyCode;
    let direction = null;
    if (key === 'ArrowLeft' || keyCode === 21) direction = 'left';
    else if (key === 'ArrowRight' || keyCode === 22) direction = 'right';
    else if (key === 'ArrowUp' || keyCode === 19) direction = 'up';
    else if (key === 'ArrowDown' || keyCode === 20) direction = 'down';

    if (direction) {
      const active = document.activeElement;
      if (!shouldAllowInputArrow(active, direction)) {
        return;
      }
      e.preventDefault();
      e.stopPropagation();
      moveFocus(direction);
      return;
    }

    // DPAD_CENTER (23) or Enter on non-native interactive cards/divs
    if (key === 'Enter' || keyCode === 23) {
      const active = document.activeElement;
      if (active && active !== document.body) {
        const tag = active.tagName;
        if (tag !== 'INPUT' && tag !== 'TEXTAREA' && tag !== 'SELECT' && tag !== 'BUTTON' && tag !== 'A') {
          e.preventDefault();
          activateFocusedElement(active);
        } else if (keyCode === 23 && key !== 'Enter' && (tag === 'BUTTON' || tag === 'A')) {
          e.preventDefault();
          active.click();
        }
      }
    }
  }, true);

  // ── Boot & Dynamic DOM Wiring ─────────────────────────────────────────────
  function initTVUI() {
    applyTVClass();

    if (global.SCPanelApp) {
      document.querySelectorAll('[data-hide-in-native-app]').forEach(function (el) { el.style.display = 'none'; });
      document.querySelectorAll('[data-native-app-only]').forEach(function (el) { el.style.display = ''; });
    }

    injectVoiceControls();
    injectLoginServerButton();
    ensureFocusableNodes(document);

    if (isTVActive()) {
      setTimeout(function () {
        if (!document.activeElement || document.activeElement === document.body) {
          focusInitialForContext(document);
        }
      }, 150);
    }

    // Observe dynamic cards, shelves, episodes, player menus
    if (typeof MutationObserver === 'function' && document.body) {
      let mutScheduled = false;
      const mo = new MutationObserver(function () {
        if (mutScheduled) return;
        mutScheduled = true;
        global.requestAnimationFrame(function () {
          mutScheduled = false;
          ensureFocusableNodes(document);
          if (TVPlayer.isActive()) TVPlayer.syncState();
        });
      });
      mo.observe(document.body, { childList: true, subtree: true });
    }
  }

  document.addEventListener('shown.bs.modal', function (e) {
    const modal = e && e.target;
    if (!modal || !isTVActive()) return;
    if (modal.id === 'player-modal' || modal.id === 'stream-player-modal') {
      TVPlayer.ensureOverlay(modal);
      TVPlayer.showOsd(modal, true);
    } else {
      setTimeout(function () { focusInitialForContext(modal); }, 60);
    }
  });

  document.addEventListener('hidden.bs.modal', function (e) {
    const modal = e && e.target;
    if (!modal || !isTVActive()) return;
    if (modal.id === 'player-modal' || modal.id === 'stream-player-modal') {
      TVPlayer.hideOsd(modal);
    }
    setTimeout(function () { focusInitialForContext(document); }, 60);
  });

  global.addEventListener('hashchange', function () {
    if (!isTVActive()) return;
    setTimeout(function () {
      const active = document.activeElement;
      if (!active || active === document.body || !isElementVisible(active)) {
        focusInitialForContext(document);
      }
    }, 90);
  });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initTVUI);
  } else {
    initTVUI();
  }

  global.TVNav = {
    detectTVMode: detectTVMode,
    isTVActive: isTVActive,
    findNextCandidate: findNextCandidate,
    moveFocus: moveFocus,
    ensureFocusableNodes: ensureFocusableNodes,
    getCandidates: getCandidates,
    getActiveScope: getActiveScope,
    shouldAllowInputArrow: shouldAllowInputArrow,
    activateFocusedElement: activateFocusedElement,
  };
  global.TVPlayer = TVPlayer;
  global.TVVoice = {
    triggerVoiceInput: triggerVoiceInput,
  };
})(window);
