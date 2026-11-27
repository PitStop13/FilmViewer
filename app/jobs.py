import asyncio
import json
import logging
import os
import shutil
import threading
import time
import uuid
from collections import deque
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Optional

from app import db
from app.config import VIDEOS_DIR, TMP_DIR, get_settings
from app.progress import DownloadCancelledError, WebProgressBar


def _get_library_path(type_: str) -> str:
    """Return the configured library path for content type, or VIDEOS_DIR as fallback."""
    from app.routers.domain import _read_data
    for lib in _read_data().get("libraries", []):
        if lib.get("type") == type_:
            return lib["path"]
    return str(VIDEOS_DIR)

def _schedule_external_id(params: dict) -> Optional[str]:
    """The source id a scheduled entry's params carry, whatever its type."""
    value = params.get("id") or params.get("tv_id")
    return str(value) if value not in (None, "") else None


logger = logging.getLogger(__name__)

SCHEDULER_INTERVAL = 30  # seconds

# A failed download is run again this many times, this long after each failure,
# before it is shown as failed. The source refuses a request now and then and
# serves the same one a minute later; a configuration mistake just fails fast
# three more times, which costs nothing.
AUTO_RETRIES = 3
AUTO_RETRY_DELAY = 60  # seconds


class CancelEvent(threading.Event):
    """threading.Event with synchronous callback dispatch when set."""

    def __init__(self):
        super().__init__()
        self._callbacks = []

    def add_callback(self, cb):
        if self.is_set():
            try:
                cb()
            except Exception:
                pass
        else:
            self._callbacks.append(cb)

    def set(self):
        super().set()
        for cb in list(self._callbacks):
            try:
                cb()
            except Exception:
                pass


@dataclass
class DownloadJob:
    job_id: str
    title: str
    type: str  # "film" | "episode" | "anime"
    status: str  # "scheduled" | "queued" | "running" | "done" | "error" | "cancelled"
    created_at: datetime
    scheduled_at: Optional[datetime] = None
    schedule_id: Optional[str] = None
    error: Optional[str] = None
    output_path: Optional[str] = None
    progress: dict = field(default_factory=lambda: {
        "current": 0, "total": 0, "pct": 0, "speed": 0, "eta": None,
        "bytes_done": 0, "bytes_total": None, "bytes_total_estimated": True,
    })
    phases: list = field(default_factory=list)
    progress_queue: asyncio.Queue = field(default_factory=asyncio.Queue)
    cancel_event: CancelEvent = field(default_factory=CancelEvent)
    future: Optional[object] = field(default=None, repr=False)

    # Set when this job is one episode of a season or series asked for in one go,
    # so the notification can be a single summary instead of one per episode.
    batch_id: Optional[str] = None
    batch_kind: Optional[str] = None    # "season" | "series" | "anime_all"
    batch_label: Optional[str] = None   # computed once at submit, e.g. "Serie — Stagione 2"

    # Who asked for it. None in open mode, where there is no account to notify.
    user_id: Optional[int] = None

    # Kept as separate fields rather than parsed back out of `title`, which is
    # already a composed string ("Nome Serie S02E05") and would misparse the
    # first time a title itself contains something like S01.
    media_label: Optional[str] = None
    year: Optional[str] = None
    season: Optional[int] = None
    episode_number: Optional[str] = None
    # The title's id at its source (film id, series id, AnimeUnity id). What
    # the library registry files the finished download under, so the title can
    # be found again whatever its folder ends up being called.
    external_id: Optional[str] = None

    # What was handed to the executor, minus the arguments bound to this job
    # object (_JOB_BOUND_KWARGS). Kept so a failed job can be run again without
    # the client re-sending anything — the domain and the requester's identity
    # must not come from a request body.
    call: Optional[tuple] = field(default=None, repr=False)
    call_spec: Optional[tuple] = field(default=None, repr=False)
    _last_persist_at: float = field(default=0.0, repr=False)

    # Automatic retries used so far, and when the next one starts (None when
    # none is pending). The job keeps its id and stays non-terminal throughout:
    # listeners hear about it once, when it is finally done or failed.
    retries: int = 0
    retry_at: Optional[datetime] = None
    # Its ticket while it waits for a download slot (None otherwise): the
    # waiting jobs start in ticket order, so the frontend can number the line.
    queue_seq: Optional[int] = None


def _serialize_call_spec(type_: str, args: tuple, kwargs: dict) -> Optional[tuple[str, dict]]:
    """Convert an in-memory call tuple into a JSON-serializable (type, params) spec."""
    try:
        if type_ == "film" and len(args) >= 3:
            return ("film", {
                "id": args[0],
                "title": args[1],
                "domain": args[2],
                "year": kwargs.get("year"),
                "audio_languages": list(kwargs.get("audio_languages") or ["ita"]),
                "subtitle_languages": list(kwargs.get("subtitle_languages") or ["ita", "eng"]),
                "strict_audio": bool(kwargs.get("strict_audio", False)),
                "tmdb_id": kwargs.get("tmdb_id"),
            })
        if type_ == "episode" and len(args) >= 7:
            return ("episode", {
                "tv_id": args[0],
                "eps": args[1],
                "ep_index": args[2],
                "domain": args[3],
                "token": args[4],
                "tv_name": args[5],
                "season": args[6],
                "year": kwargs.get("year"),
                "audio_languages": list(kwargs.get("audio_languages") or ["ita"]),
                "subtitle_languages": list(kwargs.get("subtitle_languages") or ["ita", "eng"]),
                "strict_audio": bool(kwargs.get("strict_audio", False)),
                "tmdb_id": kwargs.get("tmdb_id"),
            })
    except Exception:
        return None
    return None


# Rebuilt for every attempt: each belongs to one job id.
_JOB_BOUND_KWARGS = ("temp_dir", "progress_factory", "cancel_event")


def _worth_retrying(exc: Exception) -> bool:
    """Everything but what no retry can fix.

    A missing audio track waits for a person to choose, and on the request path
    parks the request. A permission error is a deployment problem (#28): the
    same uid meets the same mode bits a minute later. Only on POSIX, though —
    on Windows a sharing violation (a file held open by Jellyfin or an
    antivirus) is also a PermissionError, carries a ``winerror``, and does go
    away. Never all of OSError: ``requests.ConnectionError`` is one too.
    """
    from app.core._shared import MissingAudioTrackError
    if isinstance(exc, MissingAudioTrackError):
        return False
    if isinstance(exc, PermissionError) and getattr(exc, "winerror", None) is None:
        return False
    return True


class DownloadSlots:
    """At most ``limit`` downloads at once, granted strictly in arrival order.

    Replaces a ``threading.BoundedSemaphore``, which promises nothing about
    which waiter goes next — so the "In attesa" list could not honestly say
    what starts next (#26). It also fixes what changing the limit did: the
    semaphore was *replaced*, leaving every job already waiting on the old one
    under the old limit while new jobs used the new, so going from 3 to 5 could
    run 8 at once. Here the limit changes in place, for everyone.

    A waiter leaves the line as soon as its job is cancelled instead of
    holding its place until a slot frees up.
    """

    def __init__(self, limit: int):
        self._cond = threading.Condition()
        self._limit = limit
        self._busy = 0
        self._line: deque = deque()
        self._tickets = 0

    def acquire(self, job: "DownloadJob", on_queued=None) -> bool:
        """Wait for a slot. False when the job was cancelled while waiting."""
        with self._cond:
            self._tickets += 1
            job.queue_seq = self._tickets
            self._line.append(job)
        if on_queued is not None:
            on_queued(job)
        with self._cond:
            try:
                while not (self._line[0] is job and self._busy < self._limit):
                    if job.cancel_event.is_set():
                        return False
                    self._cond.wait()
                if job.cancel_event.is_set():
                    return False
                self._busy += 1
                return True
            finally:
                self._line.remove(job)
                job.queue_seq = None
                # The next in line may now be at the head with a slot free.
                self._cond.notify_all()

    def release(self) -> None:
        with self._cond:
            self._busy -= 1
            self._cond.notify_all()

    def resize(self, limit: int) -> None:
        with self._cond:
            self._limit = limit
            self._cond.notify_all()

    def wake(self) -> None:
        """Let waiters re-check: a cancelled one leaves the line."""
        with self._cond:
            self._cond.notify_all()


class JobManager:
    def __init__(self):
        self._jobs: dict[str, DownloadJob] = {}
        self._lock = threading.Lock()
        self._executor = ThreadPoolExecutor(max_workers=64)
        self._slots = DownloadSlots(get_settings().get("max_concurrent_downloads", 3))
        self._loop: Optional[asyncio.AbstractEventLoop] = None
        self._subscribers: list[asyncio.Queue] = []
        self._schedule_store = None  # set via set_schedule_store()
        self._listeners: list = []

    @staticmethod
    def _compute_phases(audio_languages: list) -> list:
        """Return the ordered list of phase names that will be emitted for this job."""
        steps = ["video", "joining"] + [f"audio_{l}" for l in (audio_languages or ["ita"])] + ["merging", "done"]
        return steps

    def update_max_concurrent(self, n: int):
        # In place: running downloads keep their slot, waiting ones get the new
        # limit too (see DownloadSlots).
        self._slots.resize(n)

    def set_loop(self, loop: asyncio.AbstractEventLoop):
        self._loop = loop
        loop.create_task(self._scheduler_loop())

    def set_schedule_store(self, store):
        from app.schedule import ScheduleStore
        self._schedule_store: Optional[ScheduleStore] = store

    def get(self, job_id: str) -> Optional[DownloadJob]:
        with self._lock:
            return self._jobs.get(job_id)

    def list_jobs(self) -> list[dict]:
        with self._lock:
            return [self._job_to_dict(j) for j in self._jobs.values()]

    def _job_to_dict(self, job: DownloadJob) -> dict:
        return {
            "job_id": job.job_id,
            "title": job.title,
            "type": job.type,
            "status": job.status,
            "created_at": job.created_at.isoformat(),
            "scheduled_at": job.scheduled_at.isoformat() if job.scheduled_at else None,
            "schedule_id": job.schedule_id,
            "error": job.error,
            "output_path": job.output_path,
            "progress": job.progress,
            "phases": job.phases,
            # user_id is deliberately absent: the jobs list is readable by anyone
            # who can download, and the field has no use in the interface.
            "batch_id": job.batch_id,
            "batch_kind": job.batch_kind,
            # Composed once at submit and carried, rather than left to the
            # client: ``title`` is already a composed string ("Nome Serie
            # S02E05"), and reparsing a group heading back out of it misreads
            # the first title that contains something like S01 itself.
            "batch_label": job.batch_label,
            "media_label": job.media_label,
            "season": job.season,
            "episode_number": job.episode_number,
            "year": job.year,
            "retries": job.retries,
            "queue_seq": job.queue_seq,
            "max_retries": AUTO_RETRIES,
            "retry_at": job.retry_at.isoformat() if job.retry_at else None,
        }

    # ── SQLite job persistence ─────────────────────────────────────────────────

    def _persist_job(self, job: DownloadJob) -> None:
        """Upsert a job's snapshot into SQLite. Best-effort: never breaks execution."""
        try:
            call_type, call_params = (job.call_spec if job.call_spec else (None, None))
            call_params_json = json.dumps(call_params) if call_params is not None else None
            now_iso = datetime.now(timezone.utc).isoformat()
            db.execute(
                """
                INSERT INTO download_jobs (
                    job_id, title, type, status, created_at, scheduled_at, schedule_id,
                    error, output_path, progress_json, phases_json, batch_id, batch_kind,
                    batch_label, user_id, media_label, year, season, episode_number,
                    external_id, call_type, call_params_json, retries, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(job_id) DO UPDATE SET
                    status = excluded.status,
                    scheduled_at = excluded.scheduled_at,
                    schedule_id = excluded.schedule_id,
                    error = excluded.error,
                    output_path = excluded.output_path,
                    progress_json = excluded.progress_json,
                    phases_json = excluded.phases_json,
                    call_type = COALESCE(excluded.call_type, download_jobs.call_type),
                    call_params_json = COALESCE(excluded.call_params_json, download_jobs.call_params_json),
                    retries = excluded.retries,
                    updated_at = excluded.updated_at
                """,
                (
                    job.job_id,
                    job.title,
                    job.type,
                    job.status,
                    job.created_at.isoformat(),
                    job.scheduled_at.isoformat() if job.scheduled_at else None,
                    job.schedule_id,
                    job.error,
                    job.output_path,
                    json.dumps(job.progress or {}),
                    json.dumps(job.phases or []),
                    job.batch_id,
                    job.batch_kind,
                    job.batch_label,
                    job.user_id,
                    job.media_label,
                    job.year,
                    job.season,
                    job.episode_number,
                    job.external_id,
                    call_type,
                    call_params_json,
                    job.retries,
                    now_iso,
                ),
            )
            job._last_persist_at = time.monotonic()
        except Exception as exc:
            logger.debug("Skipping job persist for %s: %s", job.job_id, exc)

    def _delete_persisted_job(self, job_id: str) -> None:
        try:
            db.execute("DELETE FROM download_jobs WHERE job_id = ?", (job_id,))
        except Exception as exc:
            logger.debug("Skipping persisted job delete for %s: %s", job_id, exc)

    def load_from_db(self) -> None:
        """Restore persisted jobs from SQLite on server startup.

        Jobs that were `running` or `queued` when the previous process exited
        are marked `cancelled` with `"Interrotto dal riavvio del server"` while
        keeping their `call_spec` and `TMP_DIR` segments so `retry()` can resume.
        """
        try:
            rows = db.query("SELECT * FROM download_jobs ORDER BY created_at ASC")
        except Exception as exc:
            logger.debug("Could not load download_jobs from DB: %s", exc)
            return

        for row in rows:
            job_id = row["job_id"]
            schedule_id = row["schedule_id"]
            if row["status"] == "scheduled":
                # Pending schedules are managed via ScheduleStore.
                continue

            with self._lock:
                if job_id in self._jobs:
                    continue

            try:
                created_raw = datetime.fromisoformat(row["created_at"])
                created_at = created_raw if created_raw.tzinfo else created_raw.replace(tzinfo=timezone.utc)
            except Exception:
                created_at = datetime.now(timezone.utc)

            scheduled_at = None
            if row["scheduled_at"]:
                try:
                    sa_raw = datetime.fromisoformat(row["scheduled_at"])
                    scheduled_at = sa_raw if sa_raw.tzinfo else sa_raw.replace(tzinfo=timezone.utc)
                except Exception:
                    scheduled_at = None

            try:
                progress = json.loads(row["progress_json"] or "{}")
            except Exception:
                progress = {}
            if not progress:
                progress = {
                    "current": 0, "total": 0, "pct": 0, "speed": 0, "eta": None,
                    "bytes_done": 0, "bytes_total": None, "bytes_total_estimated": True,
                }
            else:
                progress["speed"] = 0
                progress["bytes_speed"] = 0
                progress["eta"] = None

            try:
                phases = json.loads(row["phases_json"] or "[]")
            except Exception:
                phases = []

            status = row["status"]
            error = row["error"]
            if status in ("running", "queued"):
                status = "cancelled"
                error = "Interrotto dal riavvio del server"
                try:
                    db.execute(
                        "UPDATE download_jobs SET status = ?, error = ?, updated_at = ? WHERE job_id = ?",
                        (status, error, datetime.now(timezone.utc).isoformat(), job_id),
                    )
                except Exception:
                    pass

            job = DownloadJob(
                job_id=job_id,
                title=row["title"],
                type=row["type"],
                status=status,
                created_at=created_at,
                scheduled_at=scheduled_at,
                schedule_id=schedule_id,
                error=error,
                output_path=row["output_path"],
                progress=progress,
                phases=phases,
                batch_id=row["batch_id"],
                batch_kind=row["batch_kind"],
                batch_label=row["batch_label"],
                user_id=row["user_id"],
                media_label=row["media_label"],
                year=row["year"],
                season=row["season"],
                episode_number=row["episode_number"],
                external_id=row["external_id"],
                retries=int(row["retries"] or 0),
            )

            call_type = row["call_type"]
            call_params_json = row["call_params_json"]
            if call_type in ("film", "episode") and call_params_json:
                try:
                    params = json.loads(call_params_json)
                    job.call_spec = (call_type, params)
                    fn, args, kw = self._build_call(call_type, params, job)
                    job.call = (fn, args, {k: v for k, v in kw.items() if k not in _JOB_BOUND_KWARGS})
                except Exception as exc:
                    logger.debug("Could not rebuild call for job %s: %s", job_id, exc)

            with self._lock:
                self._jobs[job_id] = job

    # ── Global pub/sub ─────────────────────────────────────────────────────────

    def subscribe(self) -> asyncio.Queue:
        q: asyncio.Queue = asyncio.Queue(maxsize=256)
        self._subscribers.append(q)
        return q

    def unsubscribe(self, q: asyncio.Queue):
        try:
            self._subscribers.remove(q)
        except ValueError:
            pass

    def _broadcast(self, event: dict):
        """Thread-safe push to all global SSE subscribers."""
        if self._loop:
            asyncio.run_coroutine_threadsafe(self._fanout(event), self._loop)

    def broadcast(self, event: dict):
        """Public entry point for other modules pushing to the SSE stream."""
        self._broadcast(event)

    # ── Terminal-state listeners ───────────────────────────────────────────────

    def add_listener(self, callback):
        """Register a callback invoked when a job reaches a terminal state.

        Used by the request system to move a request to completed or failed
        without the job manager knowing that requests exist.
        """
        self._listeners.append(callback)

    def _notify_listeners(self, job: "DownloadJob"):
        for callback in list(self._listeners):
            try:
                callback(job)
            except Exception:
                logger.exception("Job listener failed for job %s", job.job_id)

    def _emit(self, job: "DownloadJob", event: dict):
        """Push a terminal/progress event to the job's own queue and to everyone.

        The loop is only set once the app has started; a job finishing before
        that (or in a test) must not leave an un-awaited coroutine behind.
        """
        if self._loop is not None:
            asyncio.run_coroutine_threadsafe(job.progress_queue.put(event), self._loop)
        else:
            logger.debug("No event loop bound; dropping %s for job %s",
                         event.get("type"), job.job_id)
        self._broadcast({**event, "job_id": job.job_id})

    async def _fanout(self, event: dict):
        """Push an event to every subscriber, dropping the oldest under pressure.

        A backgrounded tab, a slow proxy, or a season starting twenty downloads
        at once can all fill a queue. Dropping the *subscriber* there — which is
        what used to happen — left the browser holding an open connection nobody
        would ever write to again: the page looked live and silently stopped
        updating until it was reloaded. Discarding the oldest event instead
        costs a stale frame of progress and lets the next one repair the view.
        """
        for q in list(self._subscribers):
            while True:
                try:
                    q.put_nowait(event)
                    break
                except asyncio.QueueFull:
                    try:
                        q.get_nowait()
                    except asyncio.QueueEmpty:
                        # Drained from under us by its own reader; try again.
                        continue

    # ── Progress factory ───────────────────────────────────────────────────────

    def _make_progress_factory(self, job: DownloadJob):
        loop = self._loop
        manager = self
        # A bar covers one phase; a job spans several. Kept here because this
        # closure is the only thing that is per-job and sees every bar.
        bars: list = []

        def on_event(ev: dict):
            if ev.get("type") == "progress":
                job.progress = {
                    "current": ev["current"],
                    "total": ev["total"],
                    "pct": ev["pct"],
                    "speed": ev.get("speed", 0),
                    "bytes_speed": ev.get("bytes_speed", 0),
                    "eta": ev.get("eta"),
                    "bytes_done": ev.get("bytes_done", 0),
                    "bytes_total": ev.get("bytes_total"),
                    "bytes_total_estimated": ev.get("bytes_total_estimated", True),
                }
                if time.monotonic() - job._last_persist_at >= 2.0:
                    manager._persist_job(job)
            manager._broadcast({**ev, "job_id": job.job_id})

        def factory(**kwargs):
            total = kwargs.get("total", 0)
            phase = kwargs.get("phase")
            bar = WebProgressBar(total, job.progress_queue, loop, phase=phase, on_event=on_event)
            # Carry what the earlier phases already downloaded, so the readout
            # climbs across the whole job instead of restarting at each one.
            bar.prior_bytes = bars[-1].bytes_done if bars else 0
            bars.append(bar)
            return bar

        return factory

    # ── Scheduler loop ─────────────────────────────────────────────────────────

    async def _scheduler_loop(self):
        while True:
            await asyncio.sleep(SCHEDULER_INTERVAL)
            now = datetime.now(timezone.utc)
            with self._lock:
                jobs = list(self._jobs.values())
            for job in jobs:
                if job.status != "scheduled" or job.scheduled_at is None or job.schedule_id is None:
                    continue
                sa = job.scheduled_at
                if sa.tzinfo is None:
                    sa = sa.replace(tzinfo=timezone.utc)
                if sa > now:
                    continue
                if self._schedule_store is None:
                    continue
                entry = self._schedule_store.get_by_schedule_id(job.schedule_id)
                if entry is None:
                    continue
                logger.info("Scheduler firing job_id=%s schedule_id=%s", job.job_id, job.schedule_id)
                try:
                    self._fire_job(job, entry["type"], entry["params"])
                except Exception as e:
                    logger.error("Failed to fire scheduled job %s: %s", job.job_id, e)

    def _fire_job(self, job: DownloadJob, type_: str, params: dict):
        fn, args, kwargs = self._build_call(type_, params, job)
        with self._lock:
            job.status = "queued"
            if self._schedule_store is not None and job.schedule_id:
                self._schedule_store.mark_fired(job.schedule_id)
        self._broadcast({"type": "job_status", "job_id": job.job_id, "status": "queued"})
        self._remember_call(job, fn, args, kwargs)
        self._persist_job(job)
        self._executor.submit(self._run_download, job, fn, *args, **kwargs)

    def _build_call(self, type_: str, params: dict, job: DownloadJob):
        pf = self._make_progress_factory(job)
        td = str(TMP_DIR / job.job_id)
        if type_ == "film":
            from app.core.film import download_film
            return download_film, (params["id"], params["title"], params["domain"]), dict(
                output_dir=_get_library_path("film"), temp_dir=td, progress_factory=pf,
                year=params.get("year"), cancel_event=job.cancel_event,
                audio_languages=params.get("audio_languages", ["ita"]),
                subtitle_languages=params.get("subtitle_languages", ["ita", "eng"]),
                strict_audio=bool(params.get("strict_audio", False)),
                tmdb_id=params.get("tmdb_id"),
            )
        if type_ == "episode":
            from app.core.tv import download_episode
            return download_episode, (
                params["tv_id"], params["eps"], params["ep_index"],
                params["domain"], params["token"], params["tv_name"], params["season"],
            ), dict(
                output_dir=_get_library_path("tv"), temp_dir=td, progress_factory=pf,
                cancel_event=job.cancel_event, year=params.get("year"),
                audio_languages=params.get("audio_languages", ["ita"]),
                subtitle_languages=params.get("subtitle_languages", ["ita", "eng"]),
                strict_audio=bool(params.get("strict_audio", False)),
                tmdb_id=params.get("tmdb_id"),
            )
        raise ValueError(f"Unknown schedule type: {type_!r}")

    # ── Job lifecycle ──────────────────────────────────────────────────────────

    def fire_now(self, job_id: str) -> bool:
        job = self._jobs.get(job_id)
        if not job or job.status != "scheduled" or job.schedule_id is None:
            return False
        entry = self._schedule_store.get_by_schedule_id(job.schedule_id) if self._schedule_store else None
        if entry is None:
            return False
        self._fire_job(job, entry["type"], entry["params"])
        return True

    def cancel(self, job_id: str) -> bool:
        with self._lock:
            job = self._jobs.get(job_id)
            if not job or job.status not in ("scheduled", "queued", "running"):
                return False
            # A scheduled job was never handed to the executor, so _run_download
            # will never run for it and nothing else would ever tell listeners it
            # is over. Queued and running ones go through _run_download, which
            # notifies on every path.
            was_scheduled = job.status == "scheduled"
            job.cancel_event.set()
            job.status = "cancelled"
            job.error = "Fermato"
        self._slots.wake()
        self._persist_job(job)
        self._emit(job, {"type": "cancelled", "message": "Fermato"})
        if was_scheduled:
            self._notify_listeners(job)
        return True

    def dismiss(self, job_id: str) -> bool:
        """Remove a finished/cancelled job and clean it from the schedule store."""
        with self._lock:
            job = self._jobs.get(job_id)
            if not job or job.status not in ("done", "error", "cancelled"):
                return False
            del self._jobs[job_id]
        if self._schedule_store is not None:
            self._schedule_store.remove_by_job_id(job_id)
        self._delete_persisted_job(job_id)

        # Wait briefly for previous thread to finish unwinding if still alive
        if getattr(job, "future", None) is not None and not job.future.done():
            try:
                job.future.result(timeout=1.5)
            except Exception:
                pass

        self._broadcast({"type": "job_dismissed", "job_id": job_id})

        dirs_to_clean = {TMP_DIR / job_id}
        if getattr(job, "temp_dir", None):
            dirs_to_clean.add(Path(job.temp_dir))
        for td in dirs_to_clean:
            if td.exists():
                shutil.rmtree(td, ignore_errors=True)
                logger.info("Cleaned up temp dir on dismiss: %s", td)
        return True

    def retry(self, job_id: str) -> Optional[str]:
        """Run a failed or cancelled job again as a new job; returns the new job id.

        The failed entry goes away in the same step, so a second failure makes a
        fresh entry instead of a duplicate. The new job leaves the batch it came
        from: that batch counted this episode already, and closes (or has
        closed) on its own count — reporting into it again would close it early
        or land in a batch that no longer exists. A retry succeeding is
        therefore announced on its own.
        """
        with self._lock:
            old = self._jobs.get(job_id)
            if not old or old.status not in ("error", "cancelled") or old.call is None:
                return None
            del self._jobs[job_id]
        if self._schedule_store is not None:
            self._schedule_store.remove_by_job_id(job_id)
        self._delete_persisted_job(job_id)
        self._broadcast({"type": "job_dismissed", "job_id": job_id})

        # Wait briefly for previous thread to finish unwinding if still alive
        if getattr(old, "future", None) is not None and not old.future.done():
            try:
                old.future.result(timeout=1.5)
            except Exception:
                pass

        job = self._make_job(
            old.title, old.type, phases=list(old.phases),
            user_id=old.user_id, media_label=old.media_label, year=old.year,
            season=old.season, episode_number=old.episode_number,
            external_id=old.external_id,
        )
        if old.progress:
            job.progress = {
                **old.progress,
                "speed": 0,
                "bytes_speed": 0,
                "eta": None,
            }

        old_tmp = TMP_DIR / old.job_id
        new_tmp = TMP_DIR / job.job_id
        actual_temp_dir = new_tmp
        if old_tmp.exists():
            try:
                if new_tmp.exists():
                    shutil.rmtree(new_tmp, ignore_errors=True)
                old_tmp.rename(new_tmp)
                logger.info("Migrated temp dir for retry/resume: %s -> %s", old_tmp, new_tmp)
            except Exception as e:
                logger.warning("Could not rename temp dir %s to %s: %s; reusing old temp dir directly", old_tmp, new_tmp, e)
                actual_temp_dir = old_tmp

        fn, args, kwargs = old.call

        try:
            from app.config import configured_domain
            cur_domain = configured_domain()
            if cur_domain and args:
                args_list = list(args)
                if old.type == "film" and len(args_list) >= 3:
                    args_list[2] = cur_domain
                    args = tuple(args_list)
                elif old.type == "episode" and len(args_list) >= 5:
                    args_list[3] = cur_domain
                    try:
                        from app.core.tv import get_token
                        fresh_token = get_token(args_list[0], cur_domain)
                        if fresh_token:
                            args_list[4] = fresh_token
                    except Exception:
                        pass
                    args = tuple(args_list)
        except Exception as e:
            logger.warning("Could not refresh domain for retry: %s", e)

        return self._submit_job(
            job, fn, *args, **kwargs,
            temp_dir=str(actual_temp_dir),
            progress_factory=self._make_progress_factory(job),
            cancel_event=job.cancel_event,
        )

    @staticmethod
    def _remember_call(job: DownloadJob, fn, args, kwargs):
        clean_kw = {k: v for k, v in kwargs.items() if k not in _JOB_BOUND_KWARGS}
        job.call = (fn, args, clean_kw)
        spec = _serialize_call_spec(job.type, args, clean_kw)
        if spec is not None:
            job.call_spec = spec

    def _run_download(self, job: DownloadJob, fn, *args, **kwargs):
        # Listeners fire outside the semaphore: a listener does DB writes and
        # blocking HTTP (external notification channels), and holding a download
        # slot for that would cost real throughput. The outer try/finally makes
        # every path notify exactly once — including the job cancelled before it
        # ever started, which used to return early and notify nobody, leaving
        # anything counting completions waiting forever. An automatic retry is
        # not a path out: it loops here, so a batch still counts the episode
        # once, with its final outcome.
        try:
            while self._attempt(job, fn, args, kwargs):
                # The wait holds no download slot, and a cancel ends it at once.
                if job.cancel_event.wait(AUTO_RETRY_DELAY):
                    job.retry_at = None
                    job.status = "cancelled"
                    job.error = "Fermato"
                    self._persist_job(job)
                    self._emit(job, {"type": "cancelled", "message": "Fermato"})
                    return
                job.retry_at = None
                if "progress_factory" in kwargs:
                    # The factory carries byte totals from phase to phase; the
                    # failed attempt's must not count toward the new one.
                    kwargs = {**kwargs, "progress_factory": self._make_progress_factory(job)}
        finally:
            self._notify_listeners(job)

    def _attempt(self, job: DownloadJob, fn, args, kwargs) -> bool:
        """Run the download once. True when it failed and should run again."""
        if not self._slots.acquire(job, on_queued=self._announce_queued):
            job.status = "cancelled"
            job.error = "Fermato"
            self._persist_job(job)
            self._emit(job, {"type": "cancelled", "message": "Fermato"})
            return False
        try:
            job.status = "running"
            self._persist_job(job)
            self._broadcast({"type": "job_status", "job_id": job.job_id, "status": "running"})

            try:
                result = fn(*args, **kwargs)
                job.status = "done"
                job.output_path = result
                self._persist_job(job)
                self._emit(job, {"type": "done", "output_path": result})
            except DownloadCancelledError:
                job.status = "cancelled"
                job.error = "Fermato"
                self._persist_job(job)
                self._emit(job, {"type": "cancelled", "message": "Fermato"})
            except Exception as e:
                if job.retries < AUTO_RETRIES and _worth_retrying(e):
                    job.retries += 1
                    logger.warning("Job %s failed (%s); retry %d/%d in %ds",
                                   job.job_id, e, job.retries, AUTO_RETRIES, AUTO_RETRY_DELAY)
                    job.status = "queued"
                    job.error = str(e)
                    job.retry_at = datetime.now(timezone.utc) + timedelta(seconds=AUTO_RETRY_DELAY)
                    job.progress = {**job.progress, "current": 0, "pct": 0, "speed": 0,
                                    "eta": None, "bytes_done": 0}
                    self._persist_job(job)
                    self._broadcast({"type": "job_retrying", "job": self._job_to_dict(job)})
                    return True
                logger.exception(f"Job {job.job_id} failed: {e}")
                job.status = "error"
                job.error = str(e)
                self._persist_job(job)
                self._emit(job, {"type": "error", "message": str(e)})
            finally:
                if job.status == "done":
                    dirs_to_clean = {TMP_DIR / job.job_id}
                    if getattr(job, "temp_dir", None):
                        dirs_to_clean.add(Path(job.temp_dir))
                    for td in dirs_to_clean:
                        if td.exists():
                            shutil.rmtree(td, ignore_errors=True)
                            logger.info("Cleaned up temp dir: %s", td)
        finally:
            self._slots.release()
        return False

    def _announce_queued(self, job: DownloadJob) -> None:
        """A job joined the line for a slot — first time, or back from a retry
        wait. Its ticket is what orders the "In attesa" list."""
        self._broadcast({"type": "job_queued", "job_id": job.job_id, "queue_seq": job.queue_seq})

    def _submit_job(self, job: DownloadJob, fn, *args, **kwargs) -> str:
        with self._lock:
            self._jobs[job.job_id] = job
        if "temp_dir" in kwargs:
            job.temp_dir = kwargs["temp_dir"]
        self._remember_call(job, fn, args, kwargs)
        self._persist_job(job)
        self._broadcast({"type": "job_created", "job": self._job_to_dict(job)})
        job.future = self._executor.submit(self._run_download, job, fn, *args, **kwargs)
        return job.job_id

    def _make_job(self, title: str, type_: str, scheduled_at: Optional[datetime] = None,
                  schedule_id: Optional[str] = None, phases: list = None,
                  **meta) -> DownloadJob:
        """Build a job. ``meta`` carries the notification fields declared on
        DownloadJob (batch_id, user_id, season, …); unknown keys raise, which is
        the point — a typo must not silently vanish."""
        now = datetime.now(timezone.utc)
        sa = scheduled_at.replace(tzinfo=timezone.utc) if scheduled_at and scheduled_at.tzinfo is None else scheduled_at
        status = "scheduled" if sa and sa > now else "queued"
        return DownloadJob(
            job_id=str(uuid.uuid4()),
            title=title,
            type=type_,
            status=status,
            # Same instant `status` was decided against, and timezone-aware like
            # scheduled_at so the two stay comparable.
            created_at=now,
            scheduled_at=scheduled_at,
            schedule_id=schedule_id,
            phases=phases or [],
            **meta,
        )

    # ── Submit (immediate) ─────────────────────────────────────────────────────

    def submit_film(self, id_film: int, title: str, domain: str, year: str = None,
                    schedule_id: str = None,
                    audio_languages: list[str] = None,
                    subtitle_languages: list[str] = None,
                    strict_audio: bool = False,
                    user_id: int = None,
                    tmdb_id: int = None) -> str:
        from app.core.film import download_film

        job = self._make_job(title, "film", schedule_id=schedule_id,
                             phases=self._compute_phases(audio_languages or ["ita"]),
                             user_id=user_id, media_label=title, year=year,
                             external_id=str(id_film))
        return self._submit_job(
            job, download_film,
            id_film, title, domain,
            output_dir=_get_library_path("film"),
            temp_dir=str(TMP_DIR / job.job_id),
            progress_factory=self._make_progress_factory(job),
            year=year,
            cancel_event=job.cancel_event,
            audio_languages=audio_languages or ["ita"],
            subtitle_languages=subtitle_languages or ["ita", "eng"],
            strict_audio=strict_audio,
            tmdb_id=tmdb_id,
        )

    def submit_episode(self, tv_id: int, eps: list[dict], ep_index: int, domain: str,
                       token: str, tv_name: str, season: int, year: str = None,
                       schedule_id: str = None,
                       audio_languages: list[str] = None,
                       subtitle_languages: list[str] = None,
                       strict_audio: bool = False,
                       user_id: int = None, batch_id: str = None,
                       batch_kind: str = None, batch_label: str = None,
                       tmdb_id: int = None) -> str:
        from app.core.tv import download_episode, fmt_ep

        ep = eps[ep_index]
        title = f"{tv_name} S{season:02d}E{fmt_ep(ep['n'])}"
        job = self._make_job(title, "episode", schedule_id=schedule_id,
                             phases=self._compute_phases(audio_languages or ["ita"]),
                             user_id=user_id, batch_id=batch_id, batch_kind=batch_kind,
                             batch_label=batch_label, media_label=tv_name, year=year,
                             season=season, episode_number=str(ep["n"]),
                             external_id=str(tv_id))
        return self._submit_job(
            job, download_episode,
            tv_id, eps, ep_index, domain, token, tv_name, season,
            output_dir=_get_library_path("tv"),
            temp_dir=str(TMP_DIR / job.job_id),
            progress_factory=self._make_progress_factory(job),
            cancel_event=job.cancel_event,
            year=year,
            audio_languages=audio_languages or ["ita"],
            subtitle_languages=subtitle_languages or ["ita", "eng"],
            strict_audio=strict_audio,
            tmdb_id=tmdb_id,
        )

    # ── Schedule (future) ──────────────────────────────────────────────────────

    def schedule_film(self, id_film: int, title: str, domain: str,
                      scheduled_at: datetime, year: str = None,
                      audio_languages: list[str] = None,
                      subtitle_languages: list[str] = None,
                      user_id: int = None,
                      tmdb_id: int = None) -> str:
        params = {
            "id": id_film, "title": title, "domain": domain, "year": year,
            "audio_languages": audio_languages or ["ita"],
            "subtitle_languages": subtitle_languages or ["ita", "eng"],
            # Persisted with the schedule: the cache it came from will not
            # survive until the job fires.
            "tmdb_id": tmdb_id,
        }
        return self._add_schedule("film", scheduled_at, params, title,
                                  user_id=user_id, media_label=title, year=year)

    def schedule_episode(self, tv_id: int, eps: list[dict], ep_index: int, domain: str,
                         token: str, tv_name: str, season: int,
                         scheduled_at: datetime, year: str = None,
                         audio_languages: list[str] = None,
                         subtitle_languages: list[str] = None,
                         user_id: int = None, batch_id: str = None,
                         batch_kind: str = None, batch_label: str = None,
                         tmdb_id: int = None) -> str:
        from app.core.tv import fmt_ep
        ep = eps[ep_index]
        title = f"{tv_name} S{season:02d}E{fmt_ep(ep['n'])}"
        params = {
            "tv_id": tv_id, "eps": eps, "ep_index": ep_index,
            "domain": domain, "token": token, "tv_name": tv_name,
            "season": season, "year": year,
            "audio_languages": audio_languages or ["ita"],
            "subtitle_languages": subtitle_languages or ["ita", "eng"],
            "tmdb_id": tmdb_id,
        }
        return self._add_schedule("episode", scheduled_at, params, title,
                                  user_id=user_id, batch_id=batch_id, batch_kind=batch_kind,
                                  batch_label=batch_label, media_label=tv_name, year=year,
                                  season=season, episode_number=str(ep["n"]))

    def _add_schedule(self, type_: str, scheduled_at: datetime, params: dict, title: str,
                      **meta) -> str:
        if self._schedule_store is None:
            raise RuntimeError("ScheduleStore not configured")
        schedule_id = self._schedule_store.add(type_, scheduled_at, params)
        # Firing reuses this same job object, so notification metadata set here
        # survives until the download actually runs. It does not survive a
        # restart (load_scheduled_from_store rebuilds from the JSON params), and
        # neither does the in-memory batch it would belong to.
        meta.setdefault("external_id", _schedule_external_id(params))
        job = self._make_job(title, type_, scheduled_at=scheduled_at, schedule_id=schedule_id,
                             phases=self._compute_phases(params.get("audio_languages") or ["ita"]),
                             **meta)
        with self._lock:
            self._jobs[job.job_id] = job
        self._schedule_store.set_job_id(schedule_id, job.job_id)
        self._broadcast({"type": "job_created", "job": self._job_to_dict(job)})
        return job.job_id

    def load_scheduled_from_store(self):
        """Re-hydrate pending scheduled entries from the JSON store on startup."""
        if self._schedule_store is None:
            return
        for entry in self._schedule_store.list_all():
            if entry.get("fired"):
                continue  # already dispatched in a previous session — skip
            sid = entry["schedule_id"]
            type_ = entry["type"]
            if type_ not in ("film", "episode"):
                continue
            params = entry["params"]
            sa_raw = datetime.fromisoformat(entry["scheduled_at"])
            scheduled_at = sa_raw if sa_raw.tzinfo else sa_raw.replace(tzinfo=timezone.utc)
            title = params.get("title") or params.get("tv_name") or "?"
            # What the registry needs to file the download survives in the
            # params; the rest of the notification metadata does not.
            job = self._make_job(title, type_, scheduled_at=scheduled_at, schedule_id=sid,
                                 phases=self._compute_phases(params.get("audio_languages") or ["ita"]),
                                 media_label=title, year=params.get("year"),
                                 external_id=_schedule_external_id(params))
            with self._lock:
                self._jobs[job.job_id] = job
            self._schedule_store.set_job_id(sid, job.job_id)
            logger.info("Restored scheduled job %s (schedule_id=%s) for %s", job.job_id, sid, scheduled_at)


job_manager = JobManager()
