import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const tvModeSrc = fs.readFileSync(
  path.resolve(__dirname, '../../app/static/tv-mode.js'),
  'utf8'
);

function createMockWindow({ ua = 'Mozilla/5.0', search = '', fireTvBridge = null } = {}) {
  const classes = new Set();
  const listeners = {};
  const storage = new Map();

  const documentMock = {
    readyState: 'complete',
    documentElement: {
      classList: {
        add: (c) => classes.add(c),
        remove: (c) => classes.delete(c),
        toggle: (c, force) => {
          if (force === undefined) {
            if (classes.has(c)) classes.delete(c);
            else classes.add(c);
          } else if (force) {
            classes.add(c);
          } else {
            classes.delete(c);
          }
        },
        contains: (c) => classes.has(c),
      },
    },
    body: null,
    activeElement: null,
    addEventListener: (ev, fn) => {
      listeners[ev] = listeners[ev] || [];
      listeners[ev].push(fn);
    },
    querySelectorAll: () => [],
    querySelector: () => null,
    getElementById: () => null,
  };

  const windowMock = {
    location: { search, pathname: '/' },
    navigator: { userAgent: ua },
    localStorage: {
      getItem: (k) => (storage.has(k) ? storage.get(k) : null),
      setItem: (k, v) => storage.set(k, String(v)),
      removeItem: (k) => storage.delete(k),
    },
    SCPanelApp: fireTvBridge,
    SCFireTV: false,
    document: documentMock,
    addEventListener: () => {},
    requestAnimationFrame: (cb) => cb(),
    getComputedStyle: () => ({ display: 'block', visibility: 'visible', pointerEvents: 'auto' }),
  };
  windowMock.window = windowMock;

  const context = vm.createContext({
    window: windowMock,
    document: documentMock,
    navigator: windowMock.navigator,
    localStorage: windowMock.localStorage,
    URLSearchParams,
    Event: class Event { constructor(t) { this.type = t; } },
    CustomEvent: class CustomEvent { constructor(t, o) { this.type = t; this.detail = o?.detail; } },
    setTimeout: () => 0,
    clearTimeout: () => {},
  });

  vm.runInContext(tvModeSrc, context);
  return { win: windowMock, classes };
}

// 1. User-Agent & Bridge TV detection tests
{
  const fireStick = createMockWindow({
    ua: 'Mozilla/5.0 (Linux; Android 9; AFTMM Build/NS6295) AppleWebKit/537.36 Chrome/100.0',
  });
  assert.equal(fireStick.classes.has('is-tv'), true, 'Fire TV Stick AFTMM UA must enable TV mode');

  const nativeBridge = createMockWindow({
    ua: 'Mozilla/5.0 (Linux; Android 11)',
    fireTvBridge: { isFireTV: () => true },
  });
  assert.equal(nativeBridge.classes.has('is-tv'), true, 'Native SCPanelApp.isFireTV() must enable TV mode');

  const queryParam = createMockWindow({ ua: 'Mozilla/5.0 Chrome/120', search: '?tv=1' });
  assert.equal(queryParam.classes.has('is-tv'), true, '?tv=1 must enable TV mode');

  const phone = createMockWindow({
    ua: 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Mobile Safari/537.36',
  });
  assert.equal(phone.classes.has('is-tv'), false, 'Mobile phone UA must NOT enable TV mode');

  const desktop = createMockWindow({
    ua: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0.0.0 Safari/537.36',
  });
  assert.equal(desktop.classes.has('is-tv'), false, 'Desktop Chrome UA must NOT enable TV mode');
}

// 2. Spatial D-Pad navigation geometry tests (grid, ragged row, sidebar jump)
{
  const { win } = createMockWindow({ search: '?tv=1' });
  const { findNextCandidate, shouldAllowInputArrow } = win.TVNav;

  // Build a 3x2 grid + sidebar item on the left + ragged item on bottom-left
  const makeCard = (id, left, top, width = 160, height = 220) => ({
    id,
    rect: { left, top, width, height, right: left + width, bottom: top + height },
  });

  const sidebarHome = makeCard('sb-home', 20, 188, 180, 44);
  const sidebarFav = makeCard('sb-fav', 20, 260, 180, 44);

  const c1 = makeCard('c1', 260, 100);
  const c2 = makeCard('c2', 440, 100);
  const c3 = makeCard('c3', 620, 100);
  const c4 = makeCard('c4', 260, 350);
  const c5 = makeCard('c5', 440, 350);
  // Ragged row: no c6!

  const items = [sidebarHome, sidebarFav, c1, c2, c3, c4, c5].map((x) => ({
    el: { id: x.id },
    rect: x.rect,
  }));
  const byId = Object.fromEntries(items.map((x) => [x.el.id, x]));

  assert.equal(
    findNextCandidate(byId.c1.el, byId.c1.rect, 'right', items).id,
    'c2',
    'Right from c1 goes to c2'
  );
  assert.equal(
    findNextCandidate(byId.c2.el, byId.c2.rect, 'right', items).id,
    'c3',
    'Right from c2 goes to c3'
  );
  assert.equal(
    findNextCandidate(byId.c1.el, byId.c1.rect, 'down', items).id,
    'c4',
    'Down from c1 goes to c4'
  );
  assert.equal(
    findNextCandidate(byId.c2.el, byId.c2.rect, 'down', items).id,
    'c5',
    'Down from c2 goes to c5'
  );
  // Ragged row: pressing Down from c3 (col 3) should smoothly land on c5 (nearest card below)
  assert.equal(
    findNextCandidate(byId.c3.el, byId.c3.rect, 'down', items).id,
    'c5',
    'Down from c3 on ragged grid falls back to c5'
  );
  // Pressing Left from c1 enters sidebar
  assert.equal(
    findNextCandidate(byId.c1.el, byId.c1.rect, 'left', items).id,
    'sb-home',
    'Left from c1 enters sidebar'
  );
  // Pressing Right from sidebar returns to main grid
  assert.equal(
    findNextCandidate(byId['sb-home'].el, byId['sb-home'].rect, 'right', items).id,
    'c1',
    'Right from sidebar returns to c1'
  );
  // Pressing Down inside sidebar goes to next sidebar item
  assert.equal(
    findNextCandidate(byId['sb-home'].el, byId['sb-home'].rect, 'down', items).id,
    'sb-fav',
    'Down in sidebar goes to sb-fav'
  );

  // 3. Input boundary checks
  const midTextInput = { tagName: 'INPUT', type: 'text', value: 'dune', selectionStart: 2, selectionEnd: 2 };
  assert.equal(shouldAllowInputArrow(midTextInput, 'left'), false, 'Left inside text moves caret');
  assert.equal(shouldAllowInputArrow(midTextInput, 'right'), false, 'Right inside text moves caret');
  assert.equal(shouldAllowInputArrow(midTextInput, 'up'), true, 'Up from single-line input exits upward');
  assert.equal(shouldAllowInputArrow(midTextInput, 'down'), true, 'Down from single-line input exits downward');

  const startTextInput = { tagName: 'INPUT', type: 'text', value: 'dune', selectionStart: 0, selectionEnd: 0 };
  assert.equal(shouldAllowInputArrow(startTextInput, 'left'), true, 'Left at pos 0 exits input leftward');

  const endTextInput = { tagName: 'INPUT', type: 'text', value: 'dune', selectionStart: 4, selectionEnd: 4 };
  assert.equal(shouldAllowInputArrow(endTextInput, 'right'), true, 'Right at end of text exits input rightward');
}

console.log('ALL tv_mode_test.mjs CHECKS PASSED');
