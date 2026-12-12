"""Tests for newly added persistence, multi-root file manager, MKV remux, and PWA features."""

import json
from datetime import datetime, timezone
from pathlib import Path

from app import config, db
from app.auth.permissions import Permission
from app.core import remux
from app.jobs import DownloadJob, JobManager
from app.requests import models as req_models
from app.routers import files as files_router
from tests.conftest import do_setup, enable_open_mode, make_user, session_for


def test_pwa_manifest_and_service_worker_publicly_accessible(client):
    res_manifest = client.get("/manifest.webmanifest")
    assert res_manifest.status_code == 200
    data = res_manifest.json()
    assert data["display"] == "standalone"
    assert len(data["icons"]) >= 2
    for icon in data["icons"]:
        icon_res = client.get(icon["src"])
        assert icon_res.status_code == 200

    res_sw = client.get("/sw.js")
    assert res_sw.status_code == 200
    assert "Service-Worker-Allowed" in res_sw.headers


def test_android_apk_publicly_downloadable(client):
    res = client.get("/static/filmviewer.apk")
    assert res.status_code == 200
    assert res.headers["content-type"].startswith("application/vnd.android.package-archive")
    assert res.content[:2] == b"PK"


def test_job_persistence_marks_interrupted_jobs_cancelled_and_rebuilds_call():
    jm1 = JobManager()
    job = DownloadJob(
        job_id="job-persist-1",
        title="Inception",
        type="film",
        status="running",
        created_at=datetime.now(timezone.utc),
        progress={"current": 5, "total": 10, "pct": 50, "speed": 123, "eta": 10},
        phases=["video", "joining", "audio_ita", "merging", "done"],
        media_label="Inception",
        year="2010",
        external_id="42",
        call_spec=("film", {
            "id": 42,
            "title": "Inception",
            "domain": "example.test",
            "year": "2010",
            "audio_languages": ["ita"],
            "subtitle_languages": ["ita"],
            "strict_audio": False,
            "tmdb_id": None,
        }),
    )
    jm1._persist_job(job)

    jm2 = JobManager()
    jm2.load_from_db()

    restored = jm2.get("job-persist-1")
    assert restored is not None
    assert restored.status == "cancelled"
    assert "riavvio" in (restored.error or "").lower()
    assert restored.progress["pct"] == 50
    assert restored.progress["speed"] == 0
    assert restored.call is not None

    # Dismiss removes from SQLite too
    assert jm2.dismiss("job-persist-1") is True
    row = db.query_one("SELECT * FROM download_jobs WHERE job_id = ?", ("job-persist-1",))
    assert row is None


def test_multi_root_file_manager_browse_folders_and_cross_root_move(client, tmp_path, monkeypatch):
    enable_open_mode()
    videos = tmp_path / "videos"
    films = tmp_path / "films"
    tv = tmp_path / "tv"
    videos.mkdir()
    films.mkdir()
    tv.mkdir()
    (videos / "movie.mp4").write_bytes(b"mp4data")
    (films / "Sci-Fi").mkdir()
    (tv / "Dark").mkdir()

    data_file = tmp_path / "data.json"
    data_file.write_text(json.dumps({
        "libraries": [
            {"type": "film", "path": str(films)},
            {"type": "tv", "path": str(tv)},
        ]
    }), encoding="utf-8")

    monkeypatch.setattr(files_router, "VIDEOS_DIR", videos)
    monkeypatch.setattr(files_router, "DATA_FILE", data_file)

    roots_res = client.get("/api/files/roots")
    assert roots_res.status_code == 200
    assert [r["id"] for r in roots_res.json()] == ["videos", "film", "tv"]

    folders_res = client.get("/api/files/folders")
    assert folders_res.status_code == 200
    film_entry = next(r for r in folders_res.json() if r["id"] == "film")
    assert [d["name"] for d in film_entry["dirs"]] == ["Sci-Fi"]

    film_tree = client.get("/api/files", params={"root": "film"})
    assert film_tree.status_code == 200
    assert [e["name"] for e in film_tree.json()] == ["Sci-Fi"]

    # Cross-root move from videos -> films/Sci-Fi
    move_res = client.post("/api/files/move", json={
        "path": "movie.mp4",
        "root": "videos",
        "dest_root": "film",
        "dest_dir_path": "Sci-Fi",
    })
    assert move_res.status_code == 200
    assert not (videos / "movie.mp4").exists()
    assert (films / "Sci-Fi" / "movie.mp4").exists()


def test_stream_mp4_endpoints_remux_mkv(client, tmp_path, monkeypatch, admin_credentials):
    do_setup(client, admin_credentials)
    videos = tmp_path / "videos"
    videos.mkdir()
    mkv_file = videos / "sample.mkv"
    mkv_file.write_bytes(b"FAKE_MKV")
    cached_mp4 = tmp_path / "cached.mp4"
    cached_mp4.write_bytes(b"FAKE_MP4")

    monkeypatch.setattr(files_router, "VIDEOS_DIR", videos)
    monkeypatch.setattr(remux, "ensure_mp4_for_playback", lambda src: cached_mp4)

    bob = make_user("bob", "jf-bob", int(Permission.VIEW_LIBRARY | Permission.REQUEST))
    client.cookies.clear()
    session_for(client, bob.id)

    res = client.get("/api/files/stream-mp4/sample.mkv")
    assert res.status_code == 200
    assert res.headers["content-type"].startswith("video/mp4")
    assert res.content == b"FAKE_MP4"

    req, _ = req_models.create(
        source="streamingcommunity",
        media_type="film",
        external_id="99",
        title="Sample",
        audio_languages=["ita"],
        subtitle_languages=[],
        requested_by=bob.id,
    )
    req_models.update_fields(req.id, status=req_models.COMPLETED, output_path=str(mkv_file))

    req_res = client.get(f"/api/requests/{req.id}/stream-mp4")
    assert req_res.status_code == 200
    assert req_res.headers["content-type"].startswith("video/mp4")
    assert req_res.content == b"FAKE_MP4"


def test_remux_helper_caches_and_uses_ffmpeg_fallback(tmp_path, monkeypatch):
    monkeypatch.setattr(remux, "TMP_DIR", tmp_path / "tmp")
    monkeypatch.setattr(remux, "get_ffmpeg_exe", lambda: "ffmpeg-fake")
    src = tmp_path / "video.mkv"
    src.write_bytes(b"MKVDATA")

    calls = []

    class FakeProc:
        def __init__(self, rc):
            self.returncode = rc
            self.stderr = "mov_text unsupported" if rc != 0 else ""

    def fake_run(cmd, capture_output=True, text=True, timeout=600):
        calls.append(cmd)
        out = Path(cmd[-1])
        if "-c:s" in cmd:
            return FakeProc(1)  # force -sn fallback
        out.write_bytes(b"MP4DATA")
        return FakeProc(0)

    monkeypatch.setattr(remux.subprocess, "run", fake_run)

    first = remux.ensure_mp4_for_playback(src)
    assert first.exists()
    assert first.read_bytes() == b"MP4DATA"
    assert len(calls) == 2  # first copy_subs=True failed, fallback -sn succeeded

    # Second call returns cached MP4 without invoking ffmpeg again
    second = remux.ensure_mp4_for_playback(src)
    assert second == first
    assert len(calls) == 2
