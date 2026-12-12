(function () {
  "use strict";

  // Whenever the user lands on /login (session expired, logged out, or fresh open),
  // any prior JAM room participation must die cleanly so re-logging in starts fresh.
  try {
    [sessionStorage, localStorage].forEach(function (store) {
      if (!store || typeof store.length !== "number") return;
      var rm = [];
      for (var i = 0; i < store.length; i++) {
        var k = store.key(i);
        if (k && k.indexOf("fv_jam_") === 0 &&
            (k.endsWith("_roomCode") || k.endsWith("_isHost") ||
             k === "fv_jam_room_code" || k === "fv_jam_is_host")) {
          rm.push(k);
        }
      }
      rm.forEach(function (k) { store.removeItem(k); });
    });
  } catch (_) {}

  const form = document.getElementById("auth-form");
  const usernameInput = document.getElementById("auth-username");
  const passwordInput = document.getElementById("auth-password");
  const confirmGroup = document.getElementById("confirm-pwd-group");
  const confirmInput = document.getElementById("auth-password-confirm");
  const alertBox = document.getElementById("auth-alert");
  const attemptsBox = document.getElementById("auth-attempts-box");
  const attemptsLabel = document.getElementById("auth-attempts-label");
  const attemptsCount = document.getElementById("auth-attempts-count");
  const attemptsBar = document.getElementById("auth-attempts-bar");
  const setupBanner = document.getElementById("setup-banner");
  const title = document.getElementById("auth-title");
  const hint = document.getElementById("auth-hint");
  const submitBtn = document.getElementById("btn-submit");
  const btnText = document.getElementById("btn-text");
  const btnSpinner = document.getElementById("btn-spinner");

  let isSetupMode = false;

  function showAttempts(body) {
    if (!attemptsBox || !body || typeof body.attempts_used !== "number") {
      if (attemptsBox) attemptsBox.style.display = "none";
      return;
    }
    const max = body.max_attempts || 10;
    const used = Math.min(max, Math.max(0, body.attempts_used));
    const rem = Math.max(0, typeof body.attempts_remaining === "number" ? body.attempts_remaining : (max - used));
    const pct = Math.round((used / max) * 100);
    const critical = !!body.locked || rem <= 3;

    attemptsBox.classList.toggle("is-critical", critical);
    attemptsBox.style.display = "block";
    if (attemptsLabel) {
      attemptsLabel.textContent = body.locked
        ? "Account bloccato per sicurezza"
        : `Tentativi rimasti prima del blocco: ${rem}`;
    }
    if (attemptsCount) {
      attemptsCount.textContent = `${used} / ${max}`;
    }
    if (attemptsBar) {
      attemptsBar.style.width = `${pct}%`;
    }
  }

  function showAlert(message, isInfo) {
    if (!message) {
      alertBox.style.display = "none";
      alertBox.textContent = "";
      alertBox.className = "auth-alert";
      return;
    }
    alertBox.textContent = message;
    alertBox.className = isInfo ? "auth-alert info" : "auth-alert";
    alertBox.style.display = "block";
  }

  function setSubmitting(loading) {
    submitBtn.disabled = loading;
    btnSpinner.style.display = loading ? "inline-block" : "none";
    if (loading) {
      btnText.textContent = isSetupMode ? "Configurazione in corso..." : "Accesso in corso...";
    } else {
      btnText.textContent = isSetupMode ? "Crea account e Accedi" : "Accedi";
    }
  }

  async function checkStatus() {
    try {
      const res = await fetch("/api/auth/status", { credentials: "same-origin" });
      if (!res.ok) return;
      const data = await res.json();
      if (!data.setup_done) {
        isSetupMode = true;
        setupBanner.style.display = "block";
        confirmGroup.style.display = "block";
        confirmInput.required = true;
        title.textContent = "Crea account Admin";
        hint.textContent = "Imposta le credenziali del proprietario del server per iniziare.";
        btnText.textContent = "Crea account e Accedi";
        document.title = "Configurazione Iniziale - FilmViewer";
      } else {
        isSetupMode = false;
        setupBanner.style.display = "none";
        confirmGroup.style.display = "none";
        confirmInput.required = false;
        title.textContent = "Accedi";
        hint.textContent = "Inserisci le tue credenziali per accedere al pannello.";
        btnText.textContent = "Accedi";
        document.title = "Accedi - FilmViewer";
      }
    } catch (e) {
      console.warn("Could not check auth status", e);
    }
  }

  function isEnterKey(e) {
    return e && (e.key === "Enter" || e.keyCode === 13 || e.keyCode === 66 || e.keyCode === 160);
  }

  if (usernameInput && passwordInput) {
    usernameInput.addEventListener("keydown", function (e) {
      if (isEnterKey(e)) {
        e.preventDefault();
        if (!(passwordInput.value || "").trim()) {
          passwordInput.focus();
        } else {
          submitAuthForm();
        }
      }
    });
    passwordInput.addEventListener("keydown", function (e) {
      if (isEnterKey(e)) {
        e.preventDefault();
        if (isSetupMode && confirmInput && !(confirmInput.value || "").trim()) {
          confirmInput.focus();
        } else {
          submitAuthForm();
        }
      }
    });
  }
  if (confirmInput) {
    confirmInput.addEventListener("keydown", function (e) {
      if (isEnterKey(e)) {
        e.preventDefault();
        submitAuthForm();
      }
    });
  }

  let isSubmitting = false;

  async function submitAuthForm() {
    if (isSubmitting) return;
    showAlert(null);
    showAttempts(null);

    const username = (usernameInput.value || "").trim();
    const password = (passwordInput.value || "").trim();

    if (!username) {
      showAlert("Inserisci il nome utente.");
      usernameInput.focus();
      return;
    }
    if (!password) {
      showAlert("Inserisci la password.");
      passwordInput.focus();
      return;
    }

    if (isSetupMode) {
      const confirmPwd = (confirmInput.value || "").trim();
      if (password.length < 4) {
        showAlert("La password deve contenere almeno 4 caratteri.");
        passwordInput.focus();
        return;
      }
      if (password !== confirmPwd) {
        showAlert("Le due password non corrispondono.");
        confirmInput.focus();
        return;
      }
    }

    if (document.activeElement && typeof document.activeElement.blur === "function") {
      try { document.activeElement.blur(); } catch (_) {}
    }

    isSubmitting = true;
    setSubmitting(true);

    try {
      const endpoint = isSetupMode ? "/api/auth/setup" : "/api/auth/login";
      const res = await fetch(endpoint, {
        method: "POST",
        credentials: "same-origin",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ username, password }),
      });

      const body = await res.json().catch(() => ({}));
      if (!res.ok) {
        const errorMsg = body.detail || (isSetupMode ? "Errore durante la configurazione" : "Nome utente o password non corretti");
        showAlert(errorMsg);
        showAttempts(body);
        setSubmitting(false);
        isSubmitting = false;
        return;
      }

      // Success! Save user theme and redirect to home
      if (body && body.user && body.user.theme) {
        try { localStorage.setItem("sc_theme", body.user.theme); } catch (e) {}
      }
      window.location.href = "/";
    } catch (err) {
      showAlert("Errore di connessione con il server. Riprova tra poco.");
      setSubmitting(false);
      isSubmitting = false;
    }
  }

  form.addEventListener("submit", function (e) {
    e.preventDefault();
    submitAuthForm();
  });

  checkStatus();
})();
