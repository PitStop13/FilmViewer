"""On-demand FFmpeg stream-copy remuxing (.mkv -> .mp4) for iOS / Safari."""

import hashlib
import logging
import os
import subprocess
import threading
from pathlib import Path

from app.config import TMP_DIR
from app.core.ffmpeg_path import get_ffmpeg_exe

logger = logging.getLogger(__name__)

_CACHE_DIR_NAME = "remux_cache"
_MAX_CACHE_FILES = 12
_MAX_CACHE_BYTES = 16 * 1024 * 1024 * 1024  # 16 GiB

_locks_guard = threading.Lock()
_key_locks: dict[str, threading.Lock] = {}


def _cache_dir() -> Path:
    d = TMP_DIR / _CACHE_DIR_NAME
    d.mkdir(parents=True, exist_ok=True)
    return d


def _lock_for(key: str) -> threading.Lock:
    with _locks_guard:
        lock = _key_locks.get(key)
        if lock is None:
            lock = threading.Lock()
            _key_locks[key] = lock
        return lock


def _cache_key(source: Path) -> str:
    st = source.stat()
    raw = f"{source.resolve()}:{st.st_mtime_ns}:{st.st_size}".encode("utf-8", errors="replace")
    return hashlib.sha256(raw).hexdigest()[:24]


def _prune_cache(keep: Path) -> None:
    """Keep cache directory within bounded file count and byte budget."""
    cdir = _cache_dir()
    files: list[tuple[float, int, Path]] = []
    total_bytes = 0
    for p in cdir.glob("*.mp4"):
        if p == keep or p.name.endswith(".tmp.mp4"):
            continue
        try:
            st = p.stat()
        except OSError:
            continue
        files.append((st.st_mtime, st.st_size, p))
        total_bytes += st.st_size

    # Evict oldest files first if over file count or byte budget.
    files.sort(key=lambda item: item[0])
    while files and (len(files) >= _MAX_CACHE_FILES or total_bytes > _MAX_CACHE_BYTES):
        _, size, old_path = files.pop(0)
        try:
            old_path.unlink(missing_ok=True)
            total_bytes -= size
        except OSError:
            pass


def _run_ffmpeg_remux(ffmpeg: str, src: Path, tmp_dst: Path, *, copy_subs: bool) -> subprocess.CompletedProcess:
    cmd = [
        ffmpeg,
        "-y",
        "-hide_banner",
        "-loglevel",
        "error",
        "-i",
        str(src),
        "-map",
        "0:v:0",
        "-map",
        "0:a?",
    ]
    if copy_subs:
        cmd += ["-map", "0:s?", "-c:v", "copy", "-c:a", "copy", "-c:s", "mov_text"]
    else:
        cmd += ["-sn", "-c:v", "copy", "-c:a", "copy"]
    cmd += ["-movflags", "+faststart", str(tmp_dst)]
    return subprocess.run(cmd, capture_output=True, text=True, timeout=600)


def ensure_mp4_for_playback(source: Path) -> Path:
    """Return a Safari-playable .mp4 path for *source* (remuxing MKV with -c copy if needed)."""
    if source.suffix.lower() == ".mp4":
        return source

    key = _cache_key(source)
    cached = _cache_dir() / f"{key}.mp4"
    if cached.exists() and cached.stat().st_size > 0:
        try:
            os.utime(cached, None)
        except OSError:
            pass
        return cached

    with _lock_for(key):
        if cached.exists() and cached.stat().st_size > 0:
            return cached

        ffmpeg = get_ffmpeg_exe()
        tmp_out = _cache_dir() / f"{key}.{threading.get_ident()}.tmp.mp4"
        try:
            res = _run_ffmpeg_remux(ffmpeg, source, tmp_out, copy_subs=True)
            if res.returncode != 0 or not tmp_out.exists() or tmp_out.stat().st_size == 0:
                logger.info(
                    "Subtitle remux fallback (-sn) for %s: %s",
                    source.name,
                    (res.stderr or "").strip()[:200],
                )
                tmp_out.unlink(missing_ok=True)
                res = _run_ffmpeg_remux(ffmpeg, source, tmp_out, copy_subs=False)
            if res.returncode != 0 or not tmp_out.exists() or tmp_out.stat().st_size == 0:
                raise RuntimeError(
                    f"FFmpeg remux failed ({res.returncode}): {(res.stderr or '').strip()[:300]}"
                )
            os.replace(tmp_out, cached)
            _prune_cache(cached)
            return cached
        finally:
            if tmp_out.exists():
                tmp_out.unlink(missing_ok=True)
