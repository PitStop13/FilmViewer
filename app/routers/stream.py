import asyncio
import ipaddress
import logging
import os
import re
import threading
import time
from typing import Optional
from urllib.parse import parse_qs, quote_plus, unquote_plus, urljoin, urlparse, urlunparse
import uuid

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from fastapi.responses import StreamingResponse
from pydantic import BaseModel
import requests

from app.auth import models
from app.auth.deps import require
from app.auth.permissions import Permission
from app.config import configured_domain
from app.core import domain_recovery
from app.core.headers import get_headers
from app.core._shared import (
    _fetch_vixcloud_embed,
    _parse_content,
    _get_m3u8_url,
    _get_m3u8_key,
)
from app.core.film import _get_iframe as _get_film_iframe
from app.core.tv import (
    get_token as _get_tv_token,
    _get_iframe as _get_tv_iframe,
    get_info_season as _get_info_season,
    get_info_tv as _get_info_tv,
)
from app.core.page import get_domain_version

logger = logging.getLogger(__name__)

router = APIRouter(
    prefix="/api/stream",
    tags=["stream"],
    dependencies=[
        Depends(
            require(
                Permission.VIEW_LIBRARY,
                Permission.REQUEST,
                Permission.DOWNLOAD,
                mode="or",
            )
        )
    ],
)

_STREAM_SESSIONS: dict[str, dict] = {}
_STREAM_SESSIONS_LOCK = threading.Lock()
_STREAM_TTL = 4 * 3600  # 4 hours

_SEGMENT_CACHE: dict[str, tuple[float, bytes]] = {}
_SEGMENT_CACHE_LOCK = threading.Lock()
_MAX_SEGMENTS_CACHE = 250
_SEGMENT_TTL = 600.0  # 10 minutes

_TV_DEFAULT_EP_CACHE: dict[str, tuple[str, str, str]] = {}
_TV_DEFAULT_EP_LOCK = threading.Lock()


def _prefetch_key_bg(token: str, json_win_video, json_win_param, embed_referer: str):
    """Fetch encryption key in background immediately so /prepare returns with zero delay."""
    def _run():
        try:
            key_hex = _get_m3u8_key(json_win_video, json_win_param, embed_referer)
            session = _get_stream_session(token)
            if session and not session.get("key_hex"):
                session["key_hex"] = key_hex
        except Exception as e:
            logger.debug("Background key prefetch for token %s: %s", token, e)
    threading.Thread(target=_run, daemon=True).start()



def _register_allowed_host(session: dict, url: str) -> None:
    if not url:
        return
    try:
        host = (urlparse(url).hostname or "").lower().strip(".")
    except Exception:
        return
    if not host:
        return
    try:
        addr = ipaddress.ip_address(host)
        if addr.is_private or addr.is_loopback or addr.is_link_local or addr.is_reserved or addr.is_multicast or addr.is_unspecified:
            return
    except ValueError:
        pass
    session.setdefault("allowed_hosts", set()).add(host)


def _validate_stream_uri(url: str, session: dict) -> str:
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        raise HTTPException(status_code=400, detail="URL stream non valido")
    host = parsed.hostname.lower().strip(".")
    if host in ("localhost", "localhost.localdomain") or host.endswith((".local", ".internal", ".localhost", ".lan")):
        raise HTTPException(status_code=400, detail="Host stream non consentito")
    try:
        addr = ipaddress.ip_address(host)
        if addr.is_private or addr.is_loopback or addr.is_link_local or addr.is_reserved or addr.is_multicast or addr.is_unspecified:
            raise HTTPException(status_code=400, detail="Indirizzo stream non consentito")
    except ValueError:
        pass
    allowed = session.get("allowed_hosts") or set()
    if not any(host == h or host.endswith("." + h) for h in allowed):
        raise HTTPException(status_code=400, detail="Host stream non autorizzato per questa sessione")
    return url


def _create_stream_session(m3u8_url: str, referer: str, key_hex: Optional[str], meta: dict) -> str:
    token = uuid.uuid4().hex
    now = time.time()
    session_data = {
        "m3u8_url": m3u8_url,
        "referer": referer,
        "key_hex": key_hex,
        "meta": meta,
        "allowed_hosts": set(),
        "created_at": now,
        "expires_at": now + _STREAM_TTL,
    }
    _register_allowed_host(session_data, m3u8_url)
    _register_allowed_host(session_data, referer)
    with _STREAM_SESSIONS_LOCK:
        expired = [k for k, v in _STREAM_SESSIONS.items() if v.get("expires_at", 0) < now]
        for k in expired:
            _STREAM_SESSIONS.pop(k, None)
        _STREAM_SESSIONS[token] = session_data
    return token


def _get_stream_session(token: str) -> Optional[dict]:
    now = time.time()
    with _STREAM_SESSIONS_LOCK:
        session = _STREAM_SESSIONS.get(token)
        if not session:
            return None
        if session.get("expires_at", 0) < now:
            _STREAM_SESSIONS.pop(token, None)
            return None
        return session


_http_session: Optional[requests.Session] = None
_http_session_lock = threading.Lock()


_ORIGINAL_REQUESTS_GET = requests.get


def _get_http_session() -> requests.Session:
    global _http_session
    with _http_session_lock:
        if _http_session is None:
            _http_session = requests.Session()
            adapter = requests.adapters.HTTPAdapter(pool_connections=64, pool_maxsize=64, max_retries=2)
            _http_session.mount("https://", adapter)
            _http_session.mount("http://", adapter)
        return _http_session


def _http_get(url: str, **kwargs):
    if requests.get is not _ORIGINAL_REQUESTS_GET:
        return requests.get(url, **kwargs)
    return _get_http_session().get(url, **kwargs)


def _make_abs_url(base_url: str, rel_url: str) -> str:
    abs_url = urljoin(base_url, rel_url)
    base_parts = urlparse(base_url)
    abs_parts = urlparse(abs_url)
    if not abs_parts.query and base_parts.query:
        abs_parts = abs_parts._replace(query=base_parts.query)
        return urlunparse(abs_parts)
    return abs_url


def _sc_domain() -> str:
    domain = configured_domain()
    if not domain:
        raise HTTPException(status_code=409, detail="Nessun dominio StreamingCommunity configurato")
    return domain


class StreamPrepareRequest(BaseModel):
    content_type: str
    id: str
    slug: Optional[str] = ""
    episode_id: Optional[str] = None
    episode_number: Optional[str] = None
    age: Optional[str] = None


@router.get("/watch-info")
async def get_watch_info(
    request: Request,
    content_type: str = Query(..., alias="content_type"),
    id: str = Query(...),
    slug: str = Query(""),
    episode_id: Optional[str] = Query(None),
    episode_number: Optional[str] = Query(None),
    age: Optional[str] = Query(None),
):
    """Provide direct watch URL and embed player URL for online streaming."""
    c_type = (content_type or "").lower().strip()

    if c_type in ("movie", "film"):
        domain = _sc_domain()
        watch_url = f"https://{domain}/it/watch/{id}"
        embed_url = f"https://{domain}/it/iframe/{id}"
        return {
            "content_type": "movie",
            "id": id,
            "watch_url": watch_url,
            "embed_url": embed_url,
            "source_name": "StreamingCommunity",
        }

    if c_type in ("tv", "series"):
        domain = _sc_domain()
        if episode_id:
            watch_url = f"https://{domain}/it/watch/{id}?e={episode_id}"
            embed_url = f"https://{domain}/it/iframe/{id}?episode_id={episode_id}"
        else:
            watch_url = f"https://{domain}/it/titles/{id}-{slug}" if slug else f"https://{domain}/it/watch/{id}"
            embed_url = f"https://{domain}/it/iframe/{id}"
        return {
            "content_type": "tv",
            "id": id,
            "episode_id": episode_id,
            "watch_url": watch_url,
            "embed_url": embed_url,
            "source_name": "StreamingCommunity",
        }

    raise HTTPException(status_code=400, detail=f"Tipo di contenuto non valido: {content_type}")


@router.get("/next-episode")
async def get_next_episode(
    request: Request,
    id: str = Query(...),
    slug: str = Query(""),
    season_number: int = Query(1),
    episode_number: Optional[int] = Query(None),
    episode_id: Optional[str] = Query(None),
):
    """Find the next episode for a TV series (same season or first episode of next season)."""
    def _resolve_next():
        domain = _sc_domain()
        version = get_domain_version(domain)
        token = _get_tv_token(int(id), domain)

        cur_season = int(season_number or 1)
        try:
            season_eps = _get_info_season(int(id), slug or "series", domain, version, token, cur_season)
        except Exception as e:
            logger.warning("Could not fetch season %s for TV %s: %s", cur_season, id, e)
            season_eps = []

        if not season_eps:
            return {"has_next": False, "next_episode": None}

        # Find current episode index
        cur_idx = -1
        if episode_id:
            for idx, ep in enumerate(season_eps):
                if str(ep.get("id")) == str(episode_id):
                    cur_idx = idx
                    break

        if cur_idx == -1 and episode_number is not None:
            for idx, ep in enumerate(season_eps):
                ep_n = ep.get("n")
                if ep_n is not None and int(ep_n) == int(episode_number):
                    cur_idx = idx
                    break

        # If not found, default to first episode
        if cur_idx == -1:
            cur_idx = 0

        # Check if there is another episode in this season
        if cur_idx + 1 < len(season_eps):
            next_ep = season_eps[cur_idx + 1]
            return {
                "has_next": True,
                "next_episode": {
                    "id": str(next_ep["id"]),
                    "episode_id": str(next_ep["id"]),
                    "episode_number": int(next_ep.get("n") or (cur_idx + 2)),
                    "season_number": cur_season,
                    "name": next_ep.get("name") or f"Episodio {next_ep.get('n') or (cur_idx + 2)}",
                    "episode_title": next_ep.get("name") or f"Episodio {next_ep.get('n') or (cur_idx + 2)}",
                    "still": next_ep.get("still"),
                    "duration": next_ep.get("duration"),
                },
            }

        # Current episode was the last of the season: check for next season
        try:
            seasons_count = _get_info_tv(int(id), slug or "series", version, domain)
        except Exception:
            seasons_count = cur_season

        if cur_season < seasons_count:
            next_season = cur_season + 1
            try:
                next_season_eps = _get_info_season(int(id), slug or "series", domain, version, token, next_season)
                if next_season_eps:
                    first_ep = next_season_eps[0]
                    return {
                        "has_next": True,
                        "next_episode": {
                            "id": str(first_ep["id"]),
                            "episode_id": str(first_ep["id"]),
                            "episode_number": int(first_ep.get("n") or 1),
                            "season_number": next_season,
                            "name": first_ep.get("name") or f"Episodio {first_ep.get('n') or 1}",
                            "episode_title": first_ep.get("name") or f"Episodio {first_ep.get('n') or 1}",
                            "still": first_ep.get("still"),
                            "duration": first_ep.get("duration"),
                        },
                    }
            except Exception as e:
                logger.warning("Could not fetch next season %s for TV %s: %s", next_season, id, e)

        return {"has_next": False, "next_episode": None}

    try:
        res = await asyncio.to_thread(_resolve_next)
        return res
    except Exception as e:
        logger.warning("Error resolving next episode for TV %s: %s", id, e)
        return {"has_next": False, "next_episode": None}


@router.post("/prepare")
async def prepare_stream(req: StreamPrepareRequest, request: Request):
    c_type = (req.content_type or "").lower().strip()

    def _resolve():
        domain = _sc_domain()
        if c_type in ("movie", "film"):
            embed_content, embed_referer = _get_film_iframe(int(req.id), domain)
            json_win_video, json_win_param = _parse_content(embed_content, embed_referer)
            m3u8_url = _get_m3u8_url(json_win_video, json_win_param)
            token = _create_stream_session(m3u8_url, embed_referer, None, {
                "type": "movie", "id": req.id, "slug": req.slug
            })
            _prefetch_key_bg(token, json_win_video, json_win_param, embed_referer)
            return token, None, None, None
        elif c_type in ("tv", "series"):
            episode_id = req.episode_id
            episode_num = req.episode_number
            resolved_title = None

            # 1. If no episode_id was passed, check if the user was already watching this series
            if not episode_id:
                user = getattr(request.state, "user", None)
                user_id = getattr(user, "id", 0) if user else 0
                try:
                    from app.continue_watching import get_continue_watching_list
                    cw_list = get_continue_watching_list(user_id=user_id)
                    found_cw = next(
                        (
                            cw
                            for cw in cw_list
                            if str(cw.get("content_id")) == str(req.id)
                            and cw.get("content_type") in ("tv", "series")
                        ),
                        None,
                    )
                    if found_cw and found_cw.get("episode_id"):
                        episode_id = str(found_cw["episode_id"])
                        episode_num = str(found_cw.get("episode_number") or 1)
                        resolved_title = found_cw.get("episode_title")
                except Exception as ex:
                    logger.debug("Could not lookup continue watching for tv stream: %s", ex)

            # 2. Check in-memory default episode cache
            if not episode_id:
                with _TV_DEFAULT_EP_LOCK:
                    cached_ep = _TV_DEFAULT_EP_CACHE.get(str(req.id))
                    if cached_ep:
                        episode_id, episode_num, resolved_title = cached_ep

            # 3. If still no episode_id, auto-resolve Episode 1 from the title watch page
            if not episode_id:
                try:
                    import json
                    from bs4 import BeautifulSoup
                    watch_resp = _http_get(
                        f"https://{domain}/it/watch/{req.id}",
                        headers={"user-agent": get_headers()},
                        timeout=8,
                    )
                    if watch_resp.ok:
                        soup = BeautifulSoup(watch_resp.text, "lxml")
                        app_div = soup.find(id="app")
                        if app_div and app_div.get("data-page"):
                            p_data = json.loads(app_div["data-page"])
                            ep_data = p_data.get("props", {}).get("episode")
                            if ep_data and ep_data.get("id"):
                                episode_id = str(ep_data["id"])
                                episode_num = str(ep_data.get("number") or 1)
                                resolved_title = ep_data.get("name") or f"Episodio {episode_num}"
                                with _TV_DEFAULT_EP_LOCK:
                                    _TV_DEFAULT_EP_CACHE[str(req.id)] = (episode_id, episode_num, resolved_title)
                except Exception as ex:
                    logger.warning("Could not auto-resolve default episode from watch page: %s", ex)

            # 4. Fallback: query season 1
            if not episode_id:
                try:
                    from app.core.page import get_domain_version
                    from app.core.tv import get_info_season
                    version = get_domain_version(domain)
                    season_token = _get_tv_token(int(req.id), domain)
                    season_eps = get_info_season(int(req.id), req.slug or "series", domain, version, season_token, 1)
                    if season_eps and len(season_eps) > 0:
                        episode_id = str(season_eps[0]["id"])
                        episode_num = str(season_eps[0].get("n") or 1)
                        resolved_title = season_eps[0].get("name") or f"Episodio {episode_num}"
                        with _TV_DEFAULT_EP_LOCK:
                            _TV_DEFAULT_EP_CACHE[str(req.id)] = (episode_id, episode_num, resolved_title)
                except Exception as ex:
                    logger.warning("Could not auto-resolve season 1 episodes: %s", ex)

            if not episode_id:
                raise ValueError("Nessun episodio trovato per questa serie TV")

            sc_token = _get_tv_token(int(req.id), domain)
            embed_content, embed_referer = _get_tv_iframe(int(req.id), int(episode_id), domain, sc_token)
            json_win_video, json_win_param = _parse_content(embed_content, embed_referer)
            m3u8_url = _get_m3u8_url(json_win_video, json_win_param)
            token = _create_stream_session(m3u8_url, embed_referer, None, {
                "type": "tv", "id": req.id, "episode_id": episode_id, "slug": req.slug,
                "episode_number": episode_num, "episode_title": resolved_title,
            })
            _prefetch_key_bg(token, json_win_video, json_win_param, embed_referer)
            return token, episode_id, episode_num, resolved_title
        else:
            raise ValueError(f"Tipo di contenuto non supportato: {c_type}")

    try:
        token, ep_id, ep_num, ep_title = await asyncio.to_thread(_resolve)
    except Exception as e:
        err_msg = str(e).lower()
        is_conn_error = any(term in err_msg for term in (
            "connection refused", "failed to establish a new connection",
            "connection error", "connection reset", "name or service not known",
            "nodename nor servname provided", "max retries exceeded"
        ))
        if is_conn_error:
            logger.warning("Stream preparation failed with connection error (%s). Checking domain recovery...", e)
            try:
                rec_result = await asyncio.to_thread(domain_recovery.run_check, True)
                if rec_result.get("applied") or (rec_result.get("candidate") and domain_recovery.config.configured_domain() == rec_result.get("candidate")):
                    logger.info("New domain recovered (%s). Retrying stream preparation...", domain_recovery.config.configured_domain())
                    token, ep_id, ep_num, ep_title = await asyncio.to_thread(_resolve)
                else:
                    logger.error("Failed to prepare stream: %s", e, exc_info=True)
                    raise HTTPException(status_code=502, detail=f"Errore caricamento streaming: {str(e)}")
            except HTTPException:
                raise
            except Exception as retry_err:
                logger.error("Failed to prepare stream after domain check: %s", retry_err, exc_info=True)
                raise HTTPException(status_code=502, detail=f"Errore caricamento streaming: {str(retry_err)}")
        else:
            logger.error("Failed to prepare stream: %s", e, exc_info=True)
            raise HTTPException(status_code=502, detail=f"Errore caricamento streaming: {str(e)}")

    return {
        "stream_token": token,
        "master_url": f"/api/stream/hls/{token}/master.m3u8",
        "content_type": c_type,
        "id": req.id,
        "episode_id": ep_id,
        "episode_number": ep_num,
        "episode_title": ep_title,
    }


@router.get("/hls/{token}/master.m3u8")
async def get_master_playlist(token: str):
    session = _get_stream_session(token)
    if not session:
        raise HTTPException(status_code=404, detail="Sessione di streaming non trovata o scaduta")

    if "master_content" in session:
        return Response(
            content=session["master_content"],
            media_type="application/vnd.apple.mpegurl",
            headers={
                "Access-Control-Allow-Origin": "*",
                "Cache-Control": "no-cache, no-store, must-revalidate",
            },
        )

    def _fetch():
        headers = {"user-agent": get_headers(), "referer": session["referer"]}
        url = session["m3u8_url"]
        r = _http_get(url, headers=headers, timeout=15)
        if r.status_code == 403:
            b1_url = url + ("&b=1" if "?" in url else "?b=1")
            r = _http_get(b1_url, headers=headers, timeout=15)
        r.raise_for_status()
        return r.text, r.url

    try:
        text, final_url = await asyncio.to_thread(_fetch)
    except Exception as e:
        logger.warning("Failed to fetch master M3U8: %s", e)
        raise HTTPException(status_code=502, detail="Errore nel recupero della playlist master")

    def _sub_media_uri(match):
        rel_uri = match.group(1)
        abs_uri = _make_abs_url(final_url, rel_uri)
        _register_allowed_host(session, abs_uri)
        proxy_uri = f"/api/stream/hls/{token}/variant.m3u8?uri={quote_plus(abs_uri)}"
        return f'URI="{proxy_uri}"'

    text = re.sub(r'URI="([^"]+)"', _sub_media_uri, text)

    lines = []
    for line in text.splitlines():
        line_s = line.strip()
        if line_s and not line_s.startswith("#"):
            abs_uri = _make_abs_url(final_url, line_s)
            _register_allowed_host(session, abs_uri)
            proxy_uri = f"/api/stream/hls/{token}/variant.m3u8?uri={quote_plus(abs_uri)}"
            lines.append(proxy_uri)
        else:
            lines.append(line)

    content = "\n".join(lines)
    session["master_content"] = content

    return Response(
        content=content,
        media_type="application/vnd.apple.mpegurl",
        headers={
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "no-cache, no-store, must-revalidate",
        },
    )


@router.get("/hls/{token}/variant.m3u8")
async def get_variant_playlist(token: str, uri: str = Query(...)):
    session = _get_stream_session(token)
    if not session:
        raise HTTPException(status_code=404, detail="Sessione di streaming non trovata o scaduta")

    abs_playlist_url = _validate_stream_uri(unquote_plus(uri), session)

    variant_cache = session.setdefault("variant_cache", {})
    if abs_playlist_url in variant_cache:
        return Response(
            content=variant_cache[abs_playlist_url],
            media_type="application/vnd.apple.mpegurl",
            headers={
                "Access-Control-Allow-Origin": "*",
                "Cache-Control": "no-cache, no-store, must-revalidate",
            },
        )

    def _fetch():
        headers = {"user-agent": get_headers(), "referer": session["referer"]}
        r = _http_get(abs_playlist_url, headers=headers, timeout=15)
        if r.status_code == 403:
            b1_url = abs_playlist_url + ("&b=1" if "?" in abs_playlist_url else "?b=1")
            r = _http_get(b1_url, headers=headers, timeout=15)
        r.raise_for_status()
        return r.text, r.url

    try:
        text, final_url = await asyncio.to_thread(_fetch)
    except Exception as e:
        logger.warning("Failed to fetch variant M3U8 (%s): %s", abs_playlist_url, e)
        raise HTTPException(status_code=502, detail="Errore nel recupero della playlist variante")

    key_proxy_url = f"/api/stream/hls/{token}/key"
    text = re.sub(r'URI="[^"]+"', f'URI="{key_proxy_url}"', text)

    lines = []
    for line in text.splitlines():
        line_s = line.strip()
        if line_s and not line_s.startswith("#"):
            abs_seg = _make_abs_url(final_url, line_s)
            _register_allowed_host(session, abs_seg)
            proxy_seg = f"/api/stream/hls/{token}/segment.ts?uri={quote_plus(abs_seg)}"
            lines.append(proxy_seg)
        else:
            lines.append(line)

    content = "\n".join(lines)
    variant_cache[abs_playlist_url] = content

    return Response(
        content=content,
        media_type="application/vnd.apple.mpegurl",
        headers={
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "no-cache, no-store, must-revalidate",
        },
    )


@router.get("/hls/{token}/key")
async def get_stream_key(token: str):
    session = _get_stream_session(token)
    if not session:
        raise HTTPException(status_code=404, detail="Sessione di streaming non trovata o scaduta")

    key_hex = session.get("key_hex")
    if not key_hex:
        # Await background prefetch briefly if already in-flight
        for _ in range(15):
            await asyncio.sleep(0.1)
            key_hex = session.get("key_hex")
            if key_hex:
                break

    if not key_hex:
        def _fetch_key():
            referer = session.get("referer", "")
            ref_parsed = urlparse(referer) if referer else None
            host = ref_parsed.netloc if (ref_parsed and ref_parsed.netloc) else "vixcloud.co"
            scheme = ref_parsed.scheme if (ref_parsed and ref_parsed.scheme) else "https"
            url = f"{scheme}://{host}/storage/enc.key"
            headers = {"user-agent": get_headers(), "referer": referer}
            r = _http_get(url, headers=headers, timeout=15)
            r.raise_for_status()
            return r.content

        try:
            key_bytes = await asyncio.to_thread(_fetch_key)
            session["key_hex"] = key_bytes.hex()
        except Exception as e:
            logger.error("Failed to fetch encryption key: %s", e)
            raise HTTPException(status_code=502, detail="Impossibile ottenere la chiave di decifrazione")
    else:
        try:
            key_bytes = bytes.fromhex(key_hex)
        except Exception:
            raise HTTPException(status_code=500, detail="Chiave di decifrazione non valida")

    return Response(
        content=key_bytes,
        media_type="application/octet-stream",
        headers={
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "public, max-age=3600",
        },
    )


@router.get("/hls/{token}/segment.ts")
async def get_stream_segment(token: str, uri: str = Query(...)):
    session = _get_stream_session(token)
    if not session:
        raise HTTPException(status_code=404, detail="Sessione di streaming non trovata o scaduta")

    abs_seg_url = _validate_stream_uri(unquote_plus(uri), session)

    now = time.time()
    with _SEGMENT_CACHE_LOCK:
        cached = _SEGMENT_CACHE.get(abs_seg_url)
        if cached and (now - cached[0] < _SEGMENT_TTL):
            return Response(
                content=cached[1],
                media_type="video/mp2t",
                headers={
                    "Access-Control-Allow-Origin": "*",
                    "Cache-Control": "public, max-age=86400",
                },
            )

    client = _get_http_session()
    headers = {"user-agent": get_headers(), "referer": session["referer"]}

    def _request():
        for attempt in range(3):
            try:
                r = client.get(abs_seg_url, headers=headers, timeout=(5, 20))
                if r.ok:
                    data = r.content
                    with _SEGMENT_CACHE_LOCK:
                        cur_time = time.time()
                        if len(_SEGMENT_CACHE) >= _MAX_SEGMENTS_CACHE:
                            expired = [k for k, v in _SEGMENT_CACHE.items() if (cur_time - v[0]) >= _SEGMENT_TTL]
                            for k in expired:
                                _SEGMENT_CACHE.pop(k, None)
                            if len(_SEGMENT_CACHE) >= _MAX_SEGMENTS_CACHE:
                                oldest_key = min(_SEGMENT_CACHE.keys(), key=lambda k: _SEGMENT_CACHE[k][0])
                                _SEGMENT_CACHE.pop(oldest_key, None)
                        _SEGMENT_CACHE[abs_seg_url] = (cur_time, data)
                    return data
            except Exception:
                if attempt == 2:
                    raise
                time.sleep(0.2)
        raise RuntimeError(f"Impossibile scaricare segmento: HTTP {r.status_code if 'r' in locals() else 'error'}")

    try:
        content = await asyncio.to_thread(_request)
    except Exception as e:
        logger.warning("Segment fetch failed for %s: %s", abs_seg_url, e)
        raise HTTPException(status_code=502, detail="Errore nel recupero del segmento video")

    return Response(
        content=content,
        media_type="video/mp2t",
        headers={
            "Access-Control-Allow-Origin": "*",
            "Cache-Control": "public, max-age=86400",
        },
    )

