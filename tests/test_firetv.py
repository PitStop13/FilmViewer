"""Fire TV APK, web adaptation, D-Pad navigation, voice hooks, and weird-resolution E2E tests."""

import json
import os
import shutil
import socket
import subprocess
import tempfile
import threading
import time
import urllib.request
import zipfile
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parent.parent
STATIC_DIR = ROOT / "app" / "static"


# ── Static assets & APK integrity ──────────────────────────────────────────────

def test_firetv_apk_exists_and_is_valid_android_package():
    apk = STATIC_DIR / "filmviewer.apk"
    assert apk.exists(), "filmviewer.apk missing; build android-standalone"
    assert apk.stat().st_size > 1_000_000

    assert not (STATIC_DIR / "sc-panel.apk").exists(), "legacy sc-panel.apk should be removed"
    assert not (STATIC_DIR / "sc-panel-firetv.apk").exists(), "legacy sc-panel-firetv.apk should be removed"
    assert not (ROOT / "android-app").exists(), "legacy android-app dir should be removed"
    assert not (ROOT / "firetv-app").exists(), "legacy firetv-app dir should be removed"

    with zipfile.ZipFile(apk) as zf:
        names = set(zf.namelist())
        assert "AndroidManifest.xml" in names
        assert "classes.dex" in names
        assert "resources.arsc" in names
        assert any("tv_banner" in n for n in names), "Fire TV Leanback banner missing from APK"
        assert any(n.startswith("META-INF/") and (n.endswith(".RSA") or n.endswith(".DSA") or n.endswith(".EC")) for n in names), "APK signature missing"


def test_firetv_web_assets_served_and_versioned(client):
    from tests.conftest import enable_open_mode

    enable_open_mode()

    r_css = client.get("/static/css/firetv.css")
    assert r_css.status_code == 200
    assert "html.is-tv" in r_css.text

    r_js = client.get("/static/tv-mode.js")
    assert r_js.status_code == 200
    assert "TVNav" in r_js.text and "TVPlayer" in r_js.text

    r_apk = client.get("/static/filmviewer.apk")
    assert r_apk.status_code == 200
    assert r_apk.headers["content-type"] == "application/vnd.android.package-archive"

    home_html = client.get("/").text
    assert "/static/css/firetv.css?v=" in home_html
    assert "/static/tv-mode.js?v=" in home_html
    assert "filmviewer.apk" in home_html


def test_login_page_includes_firetv_assets_and_apk_link(client):
    body = client.get("/login").text
    assert "/static/css/firetv.css?v=" in body
    assert "/static/tv-mode.js?v=" in body
    assert "filmviewer.apk" in body
    assert "sc-panel.apk" not in body
    assert "sc-panel-firetv.apk" not in body


def test_firetv_java_unit_and_5s_ping_suite():
    gradlew = sorted(
        (Path.home() / ".gradle" / "wrapper" / "dists").glob("gradle-9.*/**/gradle.bat")
    )
    jbr = Path(r"C:\Program Files\Android\Android Studio\jbr")
    if not gradlew or not jbr.exists():
        pytest.skip("Gradle 9 or Android Studio JBR not installed")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(jbr)
    res = subprocess.run(
        [str(gradlew[0]), "testDebugUnitTest", "--no-daemon"],
        cwd=str(ROOT / "android-standalone"),
        env=env,
        capture_output=True,
        text=True,
        timeout=120,
    )
    assert res.returncode == 0, res.stdout + "\n" + res.stderr


def test_js_spatial_navigation_suite():
    node = shutil.which("node")
    if not node:
        pytest.skip("node not installed")
    res = subprocess.run(
        [node, str(ROOT / "tests" / "js" / "tv_mode_test.mjs")],
        capture_output=True,
        text=True,
        timeout=20,
    )
    assert res.returncode == 0, res.stdout + "\n" + res.stderr
    assert "ALL tv_mode_test.mjs CHECKS PASSED" in res.stdout


# ── Headless Chrome/Edge CDP E2E Tests across weird TV resolutions ─────────────

def _find_browser_exe():
    candidates = [
        r"C:\Program Files\Google\Chrome\Application\chrome.exe",
        r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        shutil.which("chrome"),
        shutil.which("msedge"),
    ]
    for c in candidates:
        if c and Path(c).exists():
            return str(c)
    return None


def _free_port():
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class _CDPClient:
    """Minimal synchronous CDP WebSocket client using stdlib + websockets.sync."""

    def __init__(self, ws_url: str):
        from contextlib import ExitStack
        from websockets.sync.client import connect
        self._stack = ExitStack()
        self._ws = self._stack.enter_context(connect(ws_url, max_size=16 * 1024 * 1024, proxy=None))
        self._seq = 0

    def call(self, method: str, params: dict | None = None):
        self._seq += 1
        cid = self._seq
        self._ws.send(json.dumps({"id": cid, "method": method, "params": params or {}}))
        while True:
            raw = self._ws.recv(timeout=15)
            msg = json.loads(raw)
            if msg.get("id") == cid:
                if "error" in msg:
                    raise RuntimeError(f"CDP error on {method}: {msg['error']}")
                return msg.get("result", {})

    def eval(self, expr: str):
        res = self.call(
            "Runtime.evaluate",
            {
                "expression": f"(async () => {{ return ({expr}); }})()",
                "awaitPromise": True,
                "returnByValue": True,
            },
        )
        if "exceptionDetails" in res:
            raise AssertionError(f"JS exception: {res['exceptionDetails']}")
        return res.get("result", {}).get("value")

    def press_key(self, key: str, code: str, key_code: int):
        for typ in ("keyDown", "keyUp"):
            self.call(
                "Input.dispatchKeyEvent",
                {
                    "type": typ,
                    "key": key,
                    "code": code,
                    "windowsVirtualKeyCode": key_code,
                    "nativeVirtualKeyCode": key_code,
                },
            )

    def close(self):
        self._stack.close()


TV_VIEWPORTS = [
    ("720p_HD_TV", 1280, 720, 1.0),
    ("1080p_FHD_TV", 1920, 1080, 1.0),
    ("1080p_FireStick_2x_960x540", 960, 540, 2.0),
    ("720p_FireStick_2x_640x360", 640, 360, 2.0),
    ("Odd_854x480_1.5x", 854, 480, 1.5),
    ("Weird_4_3_1024x768", 1024, 768, 1.0),
    ("Tiny_4_3_800x600", 800, 600, 1.0),
    ("Odd_1366x768", 1366, 768, 1.0),
    ("Ultrawide_21_9_2560x1080", 2560, 1080, 1.0),
    ("4K_UHD_3840x2160", 3840, 2160, 1.0),
]


def test_firetv_e2e_browser_weird_resolutions_dpad_voice_and_player(
    client, admin_credentials, monkeypatch
):
    browser_exe = _find_browser_exe()
    if not browser_exe:
        pytest.skip("No Chrome/Edge binary found for headless E2E test")

    import uvicorn
    from app.core import home as core_home
    from app.routers import search as search_router
    from app.main import app

    # Stub source network calls so home shelves & search render rich real cards offline
    fake_items = [
        {"id": 100 + i, "name": f"Film Test {i}", "slug": f"film-test-{i}", "type": "movie", "score": "8.4", "release_date": "2025-01-01"}
        for i in range(1, 13)
    ]
    monkeypatch.setattr(
        core_home,
        "shelves",
        lambda *a, **kw: [
            {"key": "trending", "title": "In Tendenza", "category": "movie", "items": fake_items[:8]},
            {"key": "latest", "title": "Ultime Uscite", "category": "tv", "items": fake_items[4:]},
        ],
    )
    monkeypatch.setattr(search_router, "core_search", lambda *a, **kw: fake_items[:6])

    # Pre-configure domain so UI stays on Home instead of opening Settings
    from app import config
    config.update_data({"domain": "example.test", "version": "1.0"})

    # Setup real local admin user with password so /login authenticates via UI
    from app.auth import models as auth_models
    auth_models.set_setting(auth_models.SETTING_AUTH_MODE, "local")
    setup_res = client.post(
        "/api/auth/setup",
        json={"username": admin_credentials["username"], "password": admin_credentials["password"]},
    )
    assert setup_res.status_code == 200
    client.cookies.clear()

    server_port = _free_port()
    uv_config = uvicorn.Config(app, host="127.0.0.1", port=server_port, log_level="warning", lifespan="off")
    server = uvicorn.Server(uv_config)
    srv_thread = threading.Thread(target=server.run, daemon=True)
    srv_thread.start()

    no_proxy_opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    base_url = f"http://127.0.0.1:{server_port}"
    deadline = time.time() + 10
    while time.time() < deadline:
        try:
            with no_proxy_opener.open(f"{base_url}/api/auth/status", timeout=1) as r:
                if r.status == 200:
                    break
        except Exception:
            time.sleep(0.1)
    else:
        server.should_exit = True
        pytest.fail("Live uvicorn server did not start in time")

    cdp_port = _free_port()
    user_data_dir = tempfile.mkdtemp(prefix="fv_firetv_cdp_")
    proc = subprocess.Popen(
        [
            browser_exe,
            "--headless=new",
            "--disable-gpu",
            "--no-first-run",
            "--no-default-browser-check",
            f"--remote-debugging-port={cdp_port}",
            f"--user-data-dir={user_data_dir}",
            "about:blank",
        ],
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )

    cdp = None
    try:
        ws_url = None
        dl = time.time() + 10
        while time.time() < dl:
            try:
                with no_proxy_opener.open(f"http://127.0.0.1:{cdp_port}/json/list", timeout=1) as r:
                    targets = json.loads(r.read().decode())
                    page_targets = [t for t in targets if t.get("type") == "page"]
                    if page_targets:
                        ws_url = page_targets[0]["webSocketDebuggerUrl"]
                        break
            except Exception:
                time.sleep(0.15)
        assert ws_url, "Chrome/Edge CDP did not expose a page target"

        cdp = _CDPClient(ws_url)
        cdp.call("Page.enable")
        cdp.call("Runtime.enable")

        # 1. Verify Desktop/Normal mode does NOT activate is-tv
        cdp.call("Page.navigate", {"url": f"{base_url}/login"})
        time.sleep(0.5)
        assert cdp.eval("document.documentElement.classList.contains('is-tv')") is False

        # 2. Simulate Fire TV native bridge & open /login?tv=1 across odd viewport
        cdp.call(
            "Page.addScriptToEvaluateOnNewDocument",
            {
                "source": """
                    window.__voiceCalls = [];
                    window.__serverChangeCalls = 0;
                    window.SCPanelApp = {
                        isFireTV: () => true,
                        changeServer: () => { window.__serverChangeCalls++; },
                        startVoiceInput: (id, prompt) => { window.__voiceCalls.push({ id, prompt }); },
                    };
                """
            },
        )

        for label, vw, vh, dpr in TV_VIEWPORTS[:4]:
            cdp.call(
                "Emulation.setDeviceMetricsOverride",
                {"width": vw, "height": vh, "deviceScaleFactor": dpr, "mobile": False},
            )
            cdp.call("Page.navigate", {"url": f"{base_url}/login?tv=1"})
            time.sleep(0.45)

            metrics = cdp.eval("""
                (() => {
                    const card = document.querySelector('.auth-card');
                    const btn = document.getElementById('btn-submit');
                    const changeBtn = document.getElementById('tv-change-server-btn');
                    const voiceBtn = document.querySelector('.tv-voice-btn');
                    return {
                        isTv: document.documentElement.classList.contains('is-tv'),
                        scrollW: document.documentElement.scrollWidth,
                        innerW: window.innerWidth,
                        hasCard: !!card,
                        hasBtn: !!btn,
                        hasChangeServer: !!changeBtn,
                        hasVoiceBtn: !!voiceBtn,
                    };
                })()
            """)
            assert metrics["isTv"] is True, f"{label}: is-tv missing on /login"
            assert metrics["scrollW"] <= metrics["innerW"] + 2, f"{label}: horizontal overflow on /login ({metrics})"
            assert metrics["hasChangeServer"] is True, f"{label}: Cambia Server button missing on /login"
            assert metrics["hasVoiceBtn"] is True, f"{label}: Voice button missing on /login"

        # Test voice callback & Cambia Server on /login, then actually sign in via Enter on password
        cdp.eval("window.__onNativeVoiceResult('auth-username', '" + admin_credentials["username"] + "')")
        cdp.eval("document.getElementById('tv-change-server-btn').click()")
        assert cdp.eval("window.__serverChangeCalls") == 1
        cdp.eval(f"(() => {{ const p = document.getElementById('auth-password'); p.value = {json.dumps(admin_credentials['password'])}; p.focus(); }})()")
        cdp.press_key("Enter", "Enter", 13)

        # Wait for redirect to /
        dl = time.time() + 8
        while time.time() < dl:
            pathname = cdp.eval("window.location.pathname")
            if pathname == "/":
                break
            time.sleep(0.15)
        assert cdp.eval("window.location.pathname") == "/"
        time.sleep(0.7)

        # 3. Verify EVERY SINGLE weird & standard TV viewport on the main app!
        for label, vw, vh, dpr in TV_VIEWPORTS:
            cdp.call(
                "Emulation.setDeviceMetricsOverride",
                {"width": vw, "height": vh, "deviceScaleFactor": dpr, "mobile": False},
            )
            time.sleep(0.25)
            layout = cdp.eval("""
                (() => {
                    const sidebar = document.querySelector('aside.navbar');
                    const menu = document.getElementById('sidebar-menu');
                    const nav = document.querySelector('aside.navbar .navbar-nav');
                    const footer = document.querySelector('.sidebar-footer');
                    const bottomNav = document.getElementById('mobile-bottom-nav');
                    const cards = document.querySelectorAll('.result-card');
                    const sbStyle = sidebar ? getComputedStyle(sidebar) : null;
                    const bnStyle = bottomNav ? getComputedStyle(bottomNav) : null;
                    const menuRect = menu ? menu.getBoundingClientRect() : null;
                    const navRect = nav ? nav.getBoundingClientRect() : null;
                    const footRect = footer ? footer.getBoundingClientRect() : null;
                    return {
                        isTv: document.documentElement.classList.contains('is-tv'),
                        scrollW: document.documentElement.scrollWidth,
                        innerW: window.innerWidth,
                        sidebarDisplay: sbStyle ? sbStyle.display : null,
                        sidebarWidth: sidebar ? sidebar.getBoundingClientRect().width : 0,
                        menuLeft: menuRect ? menuRect.left : -1,
                        navBottom: navRect ? navRect.bottom : 0,
                        footerTop: footRect ? footRect.top : 0,
                        bottomNavDisplay: bnStyle ? bnStyle.display : null,
                        cardCount: cards.length,
                        voiceSearchBtn: !!document.querySelector('#page-search .tv-voice-btn'),
                    };
                })()
            """)
            assert layout["isTv"] is True, f"{label}: is-tv missing on main app"
            assert layout["bottomNavDisplay"] == "none", f"{label}: mobile bottom nav leaked onto TV ({layout})"
            assert layout["sidebarDisplay"] != "none" and layout["sidebarWidth"] >= 140, f"{label}: sidebar collapsed ({layout})"
            assert 0 <= layout["menuLeft"] < 10, f"{label}: sidebar menu wrapped off-screen ({layout})"
            assert layout["navBottom"] <= layout["footerTop"] + 1, f"{label}: sidebar nav overlapped footer ({layout})"
            assert layout["scrollW"] <= layout["innerW"] + 2, f"{label}: horizontal overflow ({layout})"
            assert layout["cardCount"] >= 8, f"{label}: shelves did not render cards"
            assert layout["voiceSearchBtn"] is True, f"{label}: voice button missing in search bar"

        # 4. Test D-Pad navigation + Voice Search + TV Player OSD + Back handling at 960x540 (1080p Fire TV)
        cdp.call(
            "Emulation.setDeviceMetricsOverride",
            {"width": 960, "height": 540, "deviceScaleFactor": 2.0, "mobile": False},
        )
        time.sleep(0.2)

        # Focus search input, navigate Down -> spotlight/categories/cards via D-Pad
        cdp.eval("document.getElementById('search-input').focus()")
        before_id = cdp.eval("document.activeElement?.id || document.activeElement?.className")
        cdp.press_key("ArrowDown", "ArrowDown", 40)
        time.sleep(0.1)
        after_down = cdp.eval("document.activeElement?.id || document.activeElement?.className")
        assert after_down and after_down != before_id, f"D-Pad Down did not move focus from {before_id}"

        # Voice search trigger & result
        cdp.eval("document.querySelector('#page-search .tv-voice-btn').click()")
        voice_calls = cdp.eval("window.__voiceCalls.length")
        assert voice_calls >= 1
        cdp.eval("window.__onNativeVoiceResult('search-input', 'Film Test')")
        time.sleep(0.4)
        grid_count = cdp.eval("document.querySelectorAll('#search-results .result-card').length")
        assert grid_count >= 1, "Voice search did not render search results"

        # Test TV Custom Video Player OSD & Remote keys
        cdp.eval("showModal('player-modal')")
        time.sleep(0.2)
        player_state = cdp.eval("""
            (() => {
                const modal = document.getElementById('player-modal');
                const osd = modal.querySelector('.tv-player-osd');
                const video = modal.querySelector('video');
                return {
                    isActive: window.TVPlayer.isActive(),
                    osdVisible: !!(osd && osd.classList.contains('is-visible')),
                    nativeControls: video ? video.controls : null,
                    hasPlayBtn: !!modal.querySelector('[data-tv-ctrl="play"]'),
                    hasZoomBtn: !!modal.querySelector('[data-tv-ctrl="zoom"]'),
                    hasCloseBtn: !!modal.querySelector('[data-tv-ctrl="close"]'),
                };
            })()
        """)
        assert player_state["isActive"] is True
        assert player_state["osdVisible"] is True
        assert player_state["nativeControls"] is False
        assert player_state["hasPlayBtn"] and player_state["hasZoomBtn"] and player_state["hasCloseBtn"]

        # Toggle zoom via TV OSD button -> video gets object-fit cover
        cdp.eval("document.querySelector('#player-modal [data-tv-ctrl=\"zoom\"]').click()")
        assert cdp.eval("document.querySelector('#player-modal video').classList.contains('player-zoom-fill')") is True

        # Back button closes player modal cleanly
        back_res = cdp.eval("window.__handleFireTVBack()")
        assert back_res == "handled"
        time.sleep(0.15)
        assert cdp.eval("window.TVPlayer.isActive()") is False

        # 5. Test Stream Player OSD Track Menus (Audio / Subtitles / Quality) + Media keys
        cdp.eval("""
            (() => {
                document.getElementById('stream-player-audio-menu').innerHTML =
                    '<li><button class="dropdown-item active" type="button">Italiano</button></li>' +
                    '<li><button class="dropdown-item" type="button">English</button></li>';
                document.getElementById('stream-player-subs-menu').innerHTML =
                    '<li><button class="dropdown-item active" type="button">Disattivati</button></li>' +
                    '<li><button class="dropdown-item" type="button">Italiano</button></li>';
                document.getElementById('stream-player-quality-menu').innerHTML =
                    '<li><button class="dropdown-item active" type="button">Auto</button></li>' +
                    '<li><button class="dropdown-item" type="button">1080p</button></li>';
                showModal('stream-player-modal');
            })()
        """)
        time.sleep(0.25)
        track_btns = cdp.eval("""
            (() => {
                const m = document.getElementById('stream-player-modal');
                return {
                    audioVis: getComputedStyle(m.querySelector('[data-tv-ctrl="audio"]')).display !== 'none',
                    subsVis: getComputedStyle(m.querySelector('[data-tv-ctrl="subs"]')).display !== 'none',
                    qualVis: getComputedStyle(m.querySelector('[data-tv-ctrl="quality"]')).display !== 'none',
                };
            })()
        """)
        assert track_btns["audioVis"] and track_btns["subsVis"] and track_btns["qualVis"]
        # Open Subtitles menu in TV OSD and select Italiano
        cdp.eval("document.querySelector('#stream-player-modal [data-tv-ctrl=\"subs\"]').click()")
        time.sleep(0.1)
        assert cdp.eval("document.querySelectorAll('#stream-player-modal .tv-player-menu-item').length") == 2
        cdp.eval("document.querySelectorAll('#stream-player-modal .tv-player-menu-item')[1].click()")
        time.sleep(0.1)
        assert cdp.eval("document.querySelector('#stream-player-modal .tv-player-menu-backdrop').classList.contains('is-open')") is False
        # Close stream player via Back
        assert cdp.eval("window.__handleFireTVBack()") == "handled"
        time.sleep(0.15)

        # Back from active search resets to home shelves, then Back at root returns 'exit'
        assert cdp.eval("window.__handleFireTVBack()") == "handled"
        time.sleep(0.2)
        assert cdp.eval("document.getElementById('search-input').value") == ""
        assert cdp.eval("window.__handleFireTVBack()") == "exit"

        # 6. Test secondary pages (favorites, downloads, files, settings) across extreme weird TV sizes
        for page_name in ["favorites", "downloads", "files", "settings"]:
            cdp.eval(f"navigate({json.dumps(page_name)})")
            time.sleep(0.25)
            for label, vw, vh, dpr in [("640x360", 640, 360, 2.0), ("960x540", 960, 540, 2.0), ("2560x1080", 2560, 1080, 1.0)]:
                cdp.call(
                    "Emulation.setDeviceMetricsOverride",
                    {"width": vw, "height": vh, "deviceScaleFactor": dpr, "mobile": False},
                )
                time.sleep(0.1)
                ov = cdp.eval("({ sw: document.documentElement.scrollWidth, iw: window.innerWidth })")
                assert ov["sw"] <= ov["iw"] + 2, f"{page_name} overflow at {label}: {ov}"

        # 7. Test __onFireTVResume(): keeps user when cookie valid, redirects to /login when session cleared
        cdp.eval("window.__onFireTVResume()")
        time.sleep(0.3)
        assert cdp.eval("window.location.pathname") == "/"
        cdp.call("Network.clearBrowserCookies")
        cdp.eval("window.__onFireTVResume()")
        dl = time.time() + 6
        while time.time() < dl:
            if cdp.eval("window.location.pathname") == "/login":
                break
            time.sleep(0.15)
        assert cdp.eval("window.location.pathname") == "/login"

    finally:
        if cdp is not None:
            try:
                cdp.close()
            except Exception:
                pass
        proc.terminate()
        try:
            proc.wait(timeout=5)
        except Exception:
            proc.kill()
        server.should_exit = True
        srv_thread.join(timeout=5)
        shutil.rmtree(user_data_dir, ignore_errors=True)
