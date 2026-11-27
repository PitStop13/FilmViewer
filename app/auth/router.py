"""Authentication routes: status, session, login, setup, logout, current user."""

import logging

from fastapi import APIRouter, HTTPException, Request, Response
from fastapi.responses import JSONResponse
from pydantic import BaseModel

from app import __version__
from app.auth import models, session as sessions
from app.auth.deps import current_user
from app.config import COOKIE_SAMESITE, COOKIE_SECURE

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/api/auth", tags=["auth"])


class SetupRequest(BaseModel):
    username: str
    password: str


class LoginRequest(BaseModel):
    username: str
    password: str


def _set_session_cookie(response: Response, raw_token: str):
    response.set_cookie(
        sessions.SESSION_COOKIE,
        raw_token,
        max_age=int(sessions.SESSION_TTL.total_seconds()),
        httponly=True,
        samesite=COOKIE_SAMESITE,
        secure=COOKIE_SECURE,
        path="/",
    )


def _session_payload(user: models.User, csrf_token: str | None) -> dict:
    return {
        "user": user.to_public(),
        "csrf_token": csrf_token,
        "auth_enabled": not models.runtime_open_mode(),
        "version": __version__,
    }


@router.get("/status")
def auth_status():
    """Public: tells whether setup has been completed and auth mode."""
    if models.runtime_open_mode():
        return {"setup_done": True, "jellyfin_url": None, "auth_enabled": False}
    if not models.setup_done():
        return {
            "setup_done": False,
            "jellyfin_url": None,
            "auth_enabled": True,
            "users_count": 0,
        }
    return {
        "setup_done": True,
        "jellyfin_url": None,
        "auth_enabled": True,
        "users_count": models.count_users(),
    }



@router.post("/setup")
def setup_admin(body: SetupRequest, response: Response):
    """First-run setup: creates the primary administrator account."""
    if models.setup_done():
        raise HTTPException(status_code=400, detail="Setup già completato. Effettua il login.")


    username = (body.username or "").strip()
    password = (body.password or "").strip()

    if not username:
        raise HTTPException(status_code=422, detail="Nome utente obbligatorio")
    if len(password) < 4:
        raise HTTPException(status_code=422, detail="La password deve contenere almeno 4 caratteri")

    try:
        user = models.create_local_user(
            username=username,
            password=password,
            is_admin=True,
            parental_control="adult",
        )
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e))

    raw_token, csrf_token = sessions.create_session(user.id)
    _set_session_cookie(response, raw_token)
    logger.info("Admin user '%s' created successfully during setup", username)
    return _session_payload(user, csrf_token)


@router.post("/login")
def login(body: LoginRequest, response: Response):
    """Local user login with username and password.

    Non-admin users are locked after 10 consecutive wrong password attempts;
    administrators are never locked out.
    """
    username = (body.username or "").strip()
    password = (body.password or "").strip()

    if not username or not password:
        raise HTTPException(status_code=422, detail="Inserisci nome utente e password")

    user = models.get_user_by_username(username)
    if not user:
        logger.warning("Failed login attempt for unknown username '%s'", username)
        raise HTTPException(status_code=401, detail="Nome utente o password non corretti")

    if not user.enabled:
        if user.is_locked:
            logger.warning("Login attempt on locked non-admin user '%s'", username)
            return JSONResponse(
                {
                    "detail": (
                        f"Account bloccato dopo {models.MAX_FAILED_LOGIN_ATTEMPTS} tentativi errati. "
                        "Contatta un amministratore per sbloccarlo."
                    ),
                    "locked": True,
                    "attempts_used": user.failed_login_attempts,
                    "attempts_remaining": 0,
                    "max_attempts": models.MAX_FAILED_LOGIN_ATTEMPTS,
                },
                status_code=403,
            )
        logger.warning("Login attempt on disabled user '%s'", username)
        return JSONResponse(
            {
                "detail": "Account disabilitato. Contatta un amministratore.",
                "locked": True,
            },
            status_code=403,
        )

    if not models.verify_password(password, user.password_hash):
        if user.is_admin:
            logger.warning("Failed login attempt for admin '%s' (no lockout)", username)
            raise HTTPException(status_code=401, detail="Nome utente o password non corretti")

        attempts, locked = models.record_failed_login(user.id)
        remaining = max(0, models.MAX_FAILED_LOGIN_ATTEMPTS - attempts)
        logger.warning(
            "Failed login attempt for non-admin '%s': %d/%d (locked=%s)",
            username, attempts, models.MAX_FAILED_LOGIN_ATTEMPTS, locked,
        )
        if locked:
            return JSONResponse(
                {
                    "detail": (
                        f"Hai sbagliato la password {models.MAX_FAILED_LOGIN_ATTEMPTS} volte. "
                        "Il tuo account è stato bloccato: contatta un amministratore per riattivarlo."
                    ),
                    "locked": True,
                    "attempts_used": attempts,
                    "attempts_remaining": 0,
                    "max_attempts": models.MAX_FAILED_LOGIN_ATTEMPTS,
                },
                status_code=403,
            )
        return JSONResponse(
            {
                "detail": (
                    f"Password errata. Hai ancora {remaining} tentativ{'o' if remaining == 1 else 'i'} "
                    f"su {models.MAX_FAILED_LOGIN_ATTEMPTS} prima del blocco dell'account."
                ),
                "locked": False,
                "attempts_used": attempts,
                "attempts_remaining": remaining,
                "max_attempts": models.MAX_FAILED_LOGIN_ATTEMPTS,
            },
            status_code=401,
        )

    if user.failed_login_attempts:
        models.reset_failed_login(user.id)

    raw_token, csrf_token = sessions.create_session(user.id)
    _set_session_cookie(response, raw_token)
    models.touch_login(user.id, user.username, user.is_jellyfin_admin)
    logger.info("User '%s' logged in successfully", username)
    return _session_payload(user, csrf_token)


@router.post("/skip")
def skip_setup():
    """No-op kept for backwards compatibility."""
    return {"ok": True}


@router.post("/logout")
def logout(request: Request, response: Response):
    sessions.delete_session(request.cookies.get(sessions.SESSION_COOKIE, ""))
    response.delete_cookie(sessions.SESSION_COOKIE, path="/")
    return {"ok": True}


@router.get("/me")
def me(request: Request):
    user = current_user(request)
    return _session_payload(user, getattr(request.state, "csrf_token", None))


class ThemeRequest(BaseModel):
    theme: str


@router.put("/theme")
def set_user_theme(body: ThemeRequest, request: Request):
    """Save UI color theme preference for the current user."""
    theme = (body.theme or "default").strip().lower()
    if theme not in models.VALID_THEMES:
        raise HTTPException(status_code=400, detail=f"Tema non valido: {theme}")

    user = current_user(request)
    if user and user.id:
        models.update_user_theme(user.id, theme)

    return {"ok": True, "theme": theme}


