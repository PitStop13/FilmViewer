/* StreamingCommunity Web Panel — page-files.js */
//
// The file manager: the library tree, search, drag-and-drop moves, and the
// built-in player.

// ── File Manager ───────────────────────────────────────────────────────────────

// Both containers the downloader writes. Gating the play button on .mp4 alone
// hid it on almost everything the panel produces, because a second audio track
// or an embedded subtitle has always made the output an MKV — and Chromium
// plays H.264 + AAC in Matroska, which is exactly what lands here.
const PLAYABLE_EXTENSIONS = ['.mp4', '.mkv'];

function isPlayable(name) {
  const lower = (name || '').toLowerCase();
  return PLAYABLE_EXTENSIONS.some((ext) => lower.endsWith(ext));
}

let _expandedFolders = new Set();
let _cachedTree = null;
let _selectedPaths = new Set();
let _draggedPaths = [];
let _allVisiblePaths = [];  // flat list of visible paths for shift-click range
let _lastSelectedIndex = -1;
let _fmSearchActive = false;
let _fmSearchTimeout = null;
let _currentRoot = 'videos';
let _rootsList = [];
let _moveModalCtx = null;   // { paths: string[], destRoot: string, destDirPath: string }

function _rootQuery(extra = {}) {
  const params = { ...extra };
  if (_currentRoot && _currentRoot !== 'videos') params.root = _currentRoot;
  return params;
}

function _rootQs() {
  return (_currentRoot && _currentRoot !== 'videos') ? `?root=${encodeURIComponent(_currentRoot)}` : '';
}

function _isDescendantOrSelf(destRoot, destDirPath, srcPaths) {
  if (destRoot !== _currentRoot) return false;
  return srcPaths.some(p => destDirPath === p || destDirPath.startsWith(p + '/'));
}

function _renderRootsBar() {
  const bar = document.getElementById('fm-roots-bar');
  if (!bar) return;
  if (!_rootsList || _rootsList.length <= 1) {
    bar.style.display = 'none';
    bar.innerHTML = '';
    return;
  }
  bar.style.display = 'flex';
  bar.innerHTML = _rootsList.map(r => {
    const active = r.id === _currentRoot ? 'active' : '';
    const icon = r.id === 'film' ? 'ti-movie' : (r.id === 'tv' ? 'ti-device-tv' : 'ti-folder-filled');
    return `<button type="button" class="fm-root-pill ${active}" data-fm-root="${escapeHtml(r.id)}" title="${escapeHtml(r.path)}">
      <i class="ti ${icon}"></i><span>${escapeHtml(r.label)}</span>
    </button>`;
  }).join('');
}

function selectFileRoot(rootId) {
  if (!rootId || rootId === _currentRoot) return;
  _currentRoot = rootId;
  _cachedTree = null;
  _selectedPaths.clear();
  _expandedFolders.clear();
  _lastSelectedIndex = -1;
  _renderRootsBar();
  if (typeof syncHash === 'function') syncHash();
  loadFiles();
}

function setupFileManager() {
  // ── Drag & Drop (supports multi-drag) ──
  document.addEventListener('dragstart', (e) => {
    const row = e.target.closest('[data-drag-path]');
    if (!row) return;
    const path = row.dataset.dragPath;
    if (_selectedPaths.has(path) && _selectedPaths.size > 1) {
      _draggedPaths = [..._selectedPaths];
    } else {
      _draggedPaths = [path];
    }
    e.dataTransfer.effectAllowed = 'move';
    e.dataTransfer.setData('text/plain', _draggedPaths.join('\n'));
    _draggedPaths.forEach(p => {
      const el = document.querySelector(`[data-drag-path="${CSS.escape(p)}"]`);
      if (el) el.classList.add('dragging');
    });
  });
  document.addEventListener('dragend', () => {
    document.querySelectorAll('.dragging').forEach(el => el.classList.remove('dragging'));
    document.querySelectorAll('.drag-over').forEach(el => el.classList.remove('drag-over'));
    _draggedPaths = [];
  });
  document.addEventListener('dragover', (e) => {
    if (!e.target.closest('.fm-drop-zone')) return;
    e.preventDefault(); e.dataTransfer.dropEffect = 'move';
  });
  document.addEventListener('dragenter', (e) => {
    const zone = e.target.closest('.fm-drop-zone');
    if (!zone || !_draggedPaths.length) return;
    const dest = zone.dataset.dropPath;
    if (_draggedPaths.some(p => dest === p || dest.startsWith(p + '/'))) return;
    e.preventDefault();
    document.querySelectorAll('.drag-over').forEach(el => el.classList.remove('drag-over'));
    zone.classList.add('drag-over');
  });
  document.addEventListener('dragleave', (e) => {
    const zone = e.target.closest('.fm-drop-zone');
    if (zone && !zone.contains(e.relatedTarget)) zone.classList.remove('drag-over');
  });
  document.addEventListener('drop', (e) => {
    const zone = e.target.closest('.fm-drop-zone');
    if (!zone) return;
    e.preventDefault(); zone.classList.remove('drag-over');
    const destDirPath = zone.dataset.dropPath;
    if (!_draggedPaths.length || destDirPath === undefined) return;
    if (_draggedPaths.some(p => destDirPath === p || destDirPath.startsWith(p + '/'))) return;
    if (_draggedPaths.length > 1) {
      batchMoveToPath(_draggedPaths, destDirPath, _currentRoot);
    } else {
      const name = _draggedPaths[0].split(/[/\\]/).pop();
      moveToPath(_draggedPaths[0], name, destDirPath, _currentRoot);
    }
    _draggedPaths = [];
  });

  // ── Click handlers ──
  document.addEventListener('click', (e) => {
    const rootPill = e.target.closest('[data-fm-root]');
    if (rootPill) {
      selectFileRoot(rootPill.dataset.fmRoot);
      return;
    }

    const moveFolderItem = e.target.closest('.fm-move-folder-item');
    if (moveFolderItem && !moveFolderItem.disabled && _moveModalCtx) {
      _moveModalCtx.destRoot = moveFolderItem.dataset.destRoot;
      _moveModalCtx.destDirPath = moveFolderItem.dataset.destPath;
      document.querySelectorAll('#fm-move-folder-list .fm-move-folder-item').forEach(btn => btn.classList.remove('is-selected'));
      moveFolderItem.classList.add('is-selected');
      const confirmBtn = document.getElementById('fm-move-confirm-btn');
      if (confirmBtn) confirmBtn.disabled = false;
      return;
    }

    const check = e.target.closest('.fm-check');
    if (check) {
      e.stopPropagation();
      const path = check.dataset.selectPath;
      const idx = _allVisiblePaths.indexOf(path);
      if (e.shiftKey && _lastSelectedIndex >= 0 && idx >= 0) {
        const start = Math.min(_lastSelectedIndex, idx);
        const end = Math.max(_lastSelectedIndex, idx);
        for (let i = start; i <= end; i++) {
          _selectedPaths.add(_allVisiblePaths[i]);
        }
      } else {
        if (_selectedPaths.has(path)) _selectedPaths.delete(path);
        else _selectedPaths.add(path);
      }
      if (idx >= 0) _lastSelectedIndex = idx;
      syncSelectionUI();
      return;
    }

    const toggle = e.target.closest('.fm-toggle');
    if (toggle) {
      const path = toggle.dataset.folderPath;
      if (_expandedFolders.has(path)) _expandedFolders.delete(path);
      else _expandedFolders.add(path);
      if (_cachedTree) renderFileTree(_cachedTree);
      return;
    }
    const moveBtn = e.target.closest('[data-move-path]');
    if (moveBtn && moveBtn.closest('#files-left-pane')) {
      openMoveModal([moveBtn.dataset.movePath], moveBtn.dataset.moveName);
      return;
    }
    const renameBtn = e.target.closest('[data-rename-path]');
    if (renameBtn && renameBtn.closest('#files-left-pane')) {
      renamePath(renameBtn.dataset.renamePath, renameBtn.dataset.renameName); return;
    }
    const delBtn = e.target.closest('[data-delete-path]');
    if (delBtn && delBtn.closest('#files-left-pane')) {
      deletePath(delBtn.dataset.deletePath, delBtn.dataset.deleteName, !!delBtn.dataset.deleteDir); return;
    }
    const playBtn = e.target.closest('[data-play-path]');
    if (playBtn) playFile(playBtn.dataset.playPath, playBtn.dataset.playName);
  });

  // ── Batch toolbar buttons ──
  const batchMoveBtn = document.getElementById('fm-batch-move-btn');
  if (batchMoveBtn) batchMoveBtn.addEventListener('click', () => {
    if (!_selectedPaths.size) return;
    openMoveModal([..._selectedPaths], `${_selectedPaths.size} elementi selezionati`);
  });
  const batchDeleteBtn = document.getElementById('fm-batch-delete-btn');
  if (batchDeleteBtn) batchDeleteBtn.addEventListener('click', async () => {
    if (!_selectedPaths.size) return;
    if (!await scConfirm(`Eliminare ${_selectedPaths.size} elementi selezionati?`)) return;
    batchDeletePaths([..._selectedPaths]);
  });
  const deselectBtn = document.getElementById('fm-deselect-btn');
  if (deselectBtn) deselectBtn.addEventListener('click', () => {
    _selectedPaths.clear();
    _lastSelectedIndex = -1;
    syncSelectionUI();
  });

  // Built-in player modal listeners
  const playerModal = document.getElementById('player-modal');
  if (playerModal) {
    playerModal.addEventListener('hidden.bs.modal', stopPlayer);
    const closeBtn = playerModal.querySelector('[data-bs-dismiss="modal"]');
    if (closeBtn) closeBtn.addEventListener('click', stopPlayer);
  }
}

async function openMoveModal(paths, label) {
  if (!paths || !paths.length) return;
  _moveModalCtx = { paths, destRoot: null, destDirPath: null };
  const titleEl = document.getElementById('fm-move-modal-title');
  const subEl = document.getElementById('fm-move-modal-sub');
  const listEl = document.getElementById('fm-move-folder-list');
  const confirmBtn = document.getElementById('fm-move-confirm-btn');
  if (titleEl) titleEl.innerHTML = `<i class="ti ti-folder-symlink me-2"></i>Sposta ${escapeHtml(label || '')}`;
  if (subEl) subEl.textContent = `Seleziona la cartella di destinazione per ${paths.length} ${paths.length === 1 ? 'elemento' : 'elementi'}:`;
  if (confirmBtn) confirmBtn.disabled = true;
  if (listEl) listEl.innerHTML = '<div class="text-center py-4 text-muted small"><div class="spinner-border spinner-border-sm me-2"></div>Caricamento cartelle...</div>';
  showModal('fm-move-modal');

  try {
    const roots = await api.get('/api/files/folders');
    if (!listEl) return;
    const htmlParts = [];
    for (const r of roots) {
      if (!r.exists) continue;
      const rootDisabled = _isDescendantOrSelf(r.id, '', paths) ? 'disabled' : '';
      htmlParts.push(`
        <button type="button" class="fm-move-folder-item fw-semibold" data-dest-root="${escapeHtml(r.id)}" data-dest-path="" ${rootDisabled}>
          <i class="ti ti-home text-primary"></i>
          <span>${escapeHtml(r.label)} (radice)</span>
        </button>
      `);
      const renderDirs = (dirs, depth) => {
        for (const d of dirs || []) {
          const disabled = _isDescendantOrSelf(r.id, d.path, paths) ? 'disabled' : '';
          htmlParts.push(`
            <button type="button" class="fm-move-folder-item" style="padding-left:${16 + depth * 18}px"
                    data-dest-root="${escapeHtml(r.id)}" data-dest-path="${escapeHtml(d.path)}" ${disabled}>
              <i class="ti ti-folder text-yellow"></i>
              <span class="text-truncate">${escapeHtml(d.name)}</span>
            </button>
          `);
          if (d.children && d.children.length) renderDirs(d.children, depth + 1);
        }
      };
      renderDirs(r.dirs, 1);
    }
    listEl.innerHTML = htmlParts.length ? htmlParts.join('') : '<div class="text-center py-4 text-muted small">Nessuna cartella disponibile</div>';
  } catch (e) {
    if (listEl) listEl.innerHTML = `<div class="text-danger text-center py-4 small">${escapeHtml(errText(e, 'Errore caricamento cartelle'))}</div>`;
  }
}

async function confirmMoveModal() {
  if (!_moveModalCtx || _moveModalCtx.destDirPath === null) return;
  const { paths, destRoot, destDirPath } = _moveModalCtx;
  hideModal('fm-move-modal');
  if (paths.length === 1) {
    const name = paths[0].split(/[/\\]/).pop();
    await moveToPath(paths[0], name, destDirPath, destRoot);
  } else {
    await batchMoveToPath(paths, destDirPath, destRoot);
  }
  _moveModalCtx = null;
}

function syncSelectionUI() {
  document.querySelectorAll('.fm-check').forEach(cb => {
    const path = cb.dataset.selectPath;
    cb.checked = _selectedPaths.has(path);
    const row = cb.closest('.fm-row');
    if (row) row.classList.toggle('fm-selected', _selectedPaths.has(path));
  });
  const bar = document.getElementById('fm-selection-bar');
  const count = document.getElementById('fm-selection-count');
  if (bar) bar.style.visibility = _selectedPaths.size ? '' : 'hidden';
  if (count) count.textContent = `${_selectedPaths.size} selezionat${_selectedPaths.size === 1 ? 'o' : 'i'}`;
}

function onFmSearchInput(value) {
  const clearBtn = document.getElementById('fm-search-clear');
  if (clearBtn) clearBtn.style.display = value ? '' : 'none';
  syncHash();
  clearTimeout(_fmSearchTimeout);
  if (!value || value.trim().length < 2) {
    if (_fmSearchActive) {
      _fmSearchActive = false;
      if (_cachedTree) renderFileTree(_cachedTree);
      else loadFiles();
    }
    return;
  }
  _fmSearchTimeout = setTimeout(() => searchFiles(value.trim()), 300);
}

function clearFmSearch() {
  const input = document.getElementById('fm-search-input');
  if (input) input.value = '';
  syncHash();
  const clearBtn = document.getElementById('fm-search-clear');
  if (clearBtn) clearBtn.style.display = 'none';
  _fmSearchActive = false;
  if (_cachedTree) renderFileTree(_cachedTree);
  else loadFiles();
}

async function searchFiles(query) {
  const pane = document.getElementById('files-left-pane');
  if (!pane) return;
  _fmSearchActive = true;
  pane.innerHTML = '<div class="text-center py-4 text-muted" style="font-size:13px"><div class="spinner-border spinner-border-sm me-2"></div>Ricerca...</div>';
  try {
    renderSearchResults(await api.get('/api/files/search', _rootQuery({ q: query })), query);
  } catch (e) {
    pane.innerHTML = `<div class="text-danger text-center py-4 px-3">${escapeHtml(errText(e, 'Errore ricerca'))}</div>`;
  }
}

function renderSearchResults(results, query) {
  const pane = document.getElementById('files-left-pane');
  if (!pane) return;
  _allVisiblePaths = [];

  if (!results || !results.length) {
    pane.innerHTML = `<div class="text-muted text-center py-5" style="font-size:13px">
      <i class="ti ti-search-off" style="font-size:2em;display:block;margin-bottom:8px;opacity:.4"></i>
      Nessun risultato per <strong>${escapeHtml(query)}</strong>
    </div>`;
    return;
  }

  const dlQs = _rootQs();
  const frag = document.createDocumentFragment();
  results.forEach(item => {
    _allVisiblePaths.push(item.path);
    const row = document.createElement('div');
    row.className = 'fm-row';
    if (_selectedPaths.has(item.path)) row.classList.add('fm-selected');
    row.style.paddingLeft = '10px';
    row.setAttribute('draggable', 'true');
    row.dataset.dragPath = item.path;
    const checked = _selectedPaths.has(item.path) ? 'checked' : '';
    const parentPath = item.path.includes('/') ? item.path.substring(0, item.path.lastIndexOf('/')) : '';
    const pathMeta = parentPath
      ? `<span class="fm-meta" style="font-size:11px;opacity:.55;max-width:180px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap" title="${escapeHtml(parentPath)}">${escapeHtml(parentPath)}</span>`
      : '';
    if (item.type === 'directory') {
      row.classList.add('fm-drop-zone');
      row.dataset.dropPath = item.path;
      row.innerHTML = `
        <input type="checkbox" class="fm-check" data-select-path="${escapeHtml(item.path)}" ${checked}>
        <i class="ti ti-folder-filled text-yellow" style="flex-shrink:0"></i>
        <span class="fm-name">${escapeHtml(item.name)}</span>
        ${pathMeta}
        <div class="fm-actions">
          <button class="btn btn-sm btn-outline-secondary" data-move-path="${escapeHtml(item.path)}" data-move-name="${escapeHtml(item.name)}" title="Sposta"><i class="ti ti-folder-symlink"></i></button>
          <button class="btn btn-sm btn-outline-secondary" data-rename-path="${escapeHtml(item.path)}" data-rename-name="${escapeHtml(item.name)}"><i class="ti ti-pencil"></i></button>
          <button class="btn btn-sm btn-outline-danger" data-delete-path="${escapeHtml(item.path)}" data-delete-name="${escapeHtml(item.name)}" data-delete-dir="1"><i class="ti ti-trash"></i></button>
        </div>`;
    } else {
      const size = formatSize(item.size);
      const playable = isPlayable(item.name);
      row.innerHTML = `
        <input type="checkbox" class="fm-check" data-select-path="${escapeHtml(item.path)}" ${checked}>
        <i class="ti ${playable ? 'ti-movie text-red' : 'ti-file text-muted'}" style="flex-shrink:0"></i>
        <span class="fm-name">${escapeHtml(item.name)}</span>
        ${pathMeta}
        <span class="fm-meta">${size}</span>
        <div class="fm-actions">
          ${playable ? `<button class="btn btn-sm btn-outline-primary" data-play-path="${escapeHtml(item.path)}" data-play-name="${escapeHtml(item.name)}"><i class="ti ti-player-play"></i></button>` : ''}
          <button class="btn btn-sm btn-outline-secondary" data-move-path="${escapeHtml(item.path)}" data-move-name="${escapeHtml(item.name)}" title="Sposta"><i class="ti ti-folder-symlink"></i></button>
          <button class="btn btn-sm btn-outline-secondary" data-rename-path="${escapeHtml(item.path)}" data-rename-name="${escapeHtml(item.name)}"><i class="ti ti-pencil"></i></button>
          <a class="btn btn-sm btn-outline-secondary" href="/api/files/download/${encodeURI(item.path)}${dlQs}"><i class="ti ti-download"></i></a>
          <button class="btn btn-sm btn-outline-danger" data-delete-path="${escapeHtml(item.path)}" data-delete-name="${escapeHtml(item.name)}"><i class="ti ti-trash"></i></button>
        </div>`;
    }
    frag.appendChild(row);
  });

  const header = document.createElement('div');
  header.style.cssText = 'padding:6px 12px 5px;font-size:11px;color:var(--text-dim);border-bottom:1px solid var(--border)';
  header.textContent = `${results.length} risultat${results.length === 1 ? 'o' : 'i'} per "${query}"`;
  pane.innerHTML = '';
  pane.appendChild(header);
  pane.appendChild(frag);

  for (const p of _selectedPaths) {
    if (!_allVisiblePaths.includes(p)) _selectedPaths.delete(p);
  }
  syncSelectionUI();
}

async function loadFiles() {
  const pane = document.getElementById('files-left-pane');
  if (!pane) return;
  loadDiskUsage();
  api.get('/api/files/roots').then(roots => {
    _rootsList = Array.isArray(roots) ? roots : [];
    if (_rootsList.length && !_rootsList.some(r => r.id === _currentRoot)) {
      _currentRoot = 'videos';
    }
    _renderRootsBar();
  }).catch(() => {});

  const searchInput = document.getElementById('fm-search-input');
  if (_fmSearchActive && searchInput && searchInput.value.trim().length >= 2) {
    return searchFiles(searchInput.value.trim());
  }
  if (!_cachedTree) {
    let skeletonHtml = '';
    for (let i = 0; i < 5; i++) skeletonHtml += `<div class="skeleton skeleton-row"></div>`;
    pane.innerHTML = skeletonHtml;
  }
  try {
    const tree = await api.get('/api/files', _rootQuery());
    _cachedTree = tree;
    if (!tree || !tree.length) { pane.innerHTML = '<div class="text-muted text-center py-4">Nessun file trovato</div>'; return; }
    renderFileTree(tree);
  } catch (e) {
    pane.innerHTML = `<div class="text-danger text-center py-4">${escapeHtml(errText(e))}</div>`;
  }
}

function renderFileTree(tree) {
  const pane = document.getElementById('files-left-pane');
  if (!pane) return;
  _allVisiblePaths = [];
  const frag = document.createDocumentFragment();
  const rootZone = document.createElement('div');
  rootZone.className = 'fm-row fm-drop-zone fm-root-zone';
  rootZone.dataset.dropPath = '';
  rootZone.innerHTML = `<span style="min-width:14px;flex-shrink:0"></span>
    <i class="ti ti-home text-muted" style="flex-shrink:0"></i>
    <span class="fm-meta ms-1">radice</span>`;
  frag.appendChild(rootZone);
  renderTreeItems(tree, frag, 0);
  pane.innerHTML = '';
  pane.appendChild(frag);
  for (const p of _selectedPaths) {
    if (!_allVisiblePaths.includes(p)) _selectedPaths.delete(p);
  }
  syncSelectionUI();
}

function renderTreeItems(items, container, depth) {
  const dlQs = _rootQs();
  items.forEach(item => {
    _allVisiblePaths.push(item.path);
    const row = document.createElement('div');
    row.className = 'fm-row';
    if (_selectedPaths.has(item.path)) row.classList.add('fm-selected');
    row.style.paddingLeft = `${8 + depth * 16}px`;
    row.setAttribute('draggable', 'true');
    row.dataset.dragPath = item.path;
    const checked = _selectedPaths.has(item.path) ? 'checked' : '';
    if (item.type === 'directory') {
      const expanded = _expandedFolders.has(item.path);
      row.classList.add('fm-drop-zone');
      row.dataset.dropPath = item.path;
      const actions = `
        <div class="fm-actions">
          <button class="btn btn-sm btn-outline-secondary" data-move-path="${escapeHtml(item.path)}" data-move-name="${escapeHtml(item.name)}" title="Sposta"><i class="ti ti-folder-symlink"></i></button>
          <button class="btn btn-sm btn-outline-secondary" data-rename-path="${escapeHtml(item.path)}" data-rename-name="${escapeHtml(item.name)}"><i class="ti ti-pencil"></i></button>
          <button class="btn btn-sm btn-outline-danger"
                  data-delete-path="${escapeHtml(item.path)}"
                  data-delete-name="${escapeHtml(item.name)}"
                  data-delete-dir="1"><i class="ti ti-trash"></i></button>
        </div>`;
      if (item.empty) {
        row.innerHTML = `
          <input type="checkbox" class="fm-check" data-select-path="${escapeHtml(item.path)}" ${checked}>
          <span style="min-width:22px;flex-shrink:0"></span>
          <i class="ti ti-folder text-muted" style="flex-shrink:0;opacity:0.45"></i>
          <span class="fm-name text-muted">${escapeHtml(item.name)}</span>
          ${actions}`;
        container.appendChild(row);
      } else {
        row.innerHTML = `
          <input type="checkbox" class="fm-check" data-select-path="${escapeHtml(item.path)}" ${checked}>
          <i class="ti ${expanded ? 'ti-chevron-down' : 'ti-chevron-right'} text-muted fm-toggle"
             data-folder-path="${escapeHtml(item.path)}"
             style="font-size:1em;cursor:pointer;min-width:22px;flex-shrink:0;padding:4px 3px;margin:-4px -3px"></i>
          <i class="ti ti-folder-filled text-yellow" style="flex-shrink:0"></i>
          <span class="fm-name">${escapeHtml(item.name)}</span>
          ${actions}`;
        container.appendChild(row);
        if (expanded && item.children) renderTreeItems(item.children, container, depth + 1);
      }
    } else {
      const size = formatSize(item.size);
      const playable = isPlayable(item.name);
      row.innerHTML = `
        <input type="checkbox" class="fm-check" data-select-path="${escapeHtml(item.path)}" ${checked}>
        <span style="min-width:14px;flex-shrink:0"></span>
        <i class="ti ${playable ? 'ti-movie text-red' : 'ti-file text-muted'}" style="flex-shrink:0"></i>
        <span class="fm-name">${escapeHtml(item.name)}</span>
        <span class="fm-meta">${size}</span>
        <div class="fm-actions">
          ${playable ? `<button class="btn btn-sm btn-outline-primary" data-play-path="${escapeHtml(item.path)}" data-play-name="${escapeHtml(item.name)}"><i class="ti ti-player-play"></i></button>` : ''}
          <button class="btn btn-sm btn-outline-secondary" data-move-path="${escapeHtml(item.path)}" data-move-name="${escapeHtml(item.name)}" title="Sposta"><i class="ti ti-folder-symlink"></i></button>
          <button class="btn btn-sm btn-outline-secondary" data-rename-path="${escapeHtml(item.path)}" data-rename-name="${escapeHtml(item.name)}"><i class="ti ti-pencil"></i></button>
          <a class="btn btn-sm btn-outline-secondary" href="/api/files/download/${encodeURI(item.path)}${dlQs}"><i class="ti ti-download"></i></a>
          <button class="btn btn-sm btn-outline-danger" data-delete-path="${escapeHtml(item.path)}" data-delete-name="${escapeHtml(item.name)}"><i class="ti ti-trash"></i></button>
        </div>`;
      container.appendChild(row);
    }
  });
}

async function moveToPath(sourcePath, name, destDirPath, destRoot = null) {
  try {
    await api.post('/api/files/move', {
      path: sourcePath,
      root: _currentRoot,
      dest_root: destRoot || _currentRoot,
      dest_dir_path: destDirPath,
    });
    showToast(`Spostato: ${name}`, 'success');
    loadFiles();
  } catch (e) { showToast(errText(e, 'Errore spostamento'), 'danger'); }
}

async function batchMoveToPath(paths, destDirPath, destRoot = null) {
  try {
    const data = await api.post('/api/files/move-batch', {
      paths,
      root: _currentRoot,
      dest_root: destRoot || _currentRoot,
      dest_dir_path: destDirPath,
    });
    const ok = data.results.filter(r => r.ok).length;
    const fail = data.results.filter(r => !r.ok).length;
    if (ok) showToast(`${ok} file spostati`, 'success');
    if (fail) showToast(`${fail} file non spostati`, 'danger');
    _selectedPaths.clear();
    loadFiles();
  } catch (e) { showToast('Errore di rete', 'danger'); }
}

async function batchDeletePaths(paths) {
  try {
    const data = await api.post('/api/files/delete-batch', { paths, root: _currentRoot });
    const ok = data.results.filter(r=>r.ok).length;
    const fail = data.results.filter(r=>!r.ok).length;
    if (ok) showToast(`${ok} file eliminati`,'success');
    if (fail) showToast(`${fail} file non eliminati`,'danger');
    _selectedPaths.clear();
    loadFiles();
  } catch(e) { showToast('Errore di rete','danger'); }
}

let _localNextFile = null;
let _localNextDismissed = false;
let _localNextCountdownTimer = null;
let _localNextRemainingSeconds = 10;

function _clearLocalNextCountdown() {
  if (_localNextCountdownTimer) {
    clearInterval(_localNextCountdownTimer);
    _localNextCountdownTimer = null;
  }
}

function _hideLocalNextOverlay() {
  _clearLocalNextCountdown();
  const el = document.getElementById('player-next-episode-overlay');
  if (el) el.style.display = 'none';
}

function _showLocalNextOverlay() {
  if (!_localNextFile || _localNextDismissed) return;
  const el = document.getElementById('player-next-episode-overlay');
  if (!el) return;
  if (el.style.display !== 'none' && el.style.display !== '') return;

  const titleEl = document.getElementById('player-next-ep-title');
  if (titleEl) titleEl.textContent = _localNextFile.name;
  el.style.display = 'block';
  el.classList.remove('anim-enter');
  void el.offsetWidth;
  el.classList.add('anim-enter');

  _clearLocalNextCountdown();
  const video = document.getElementById('video-player');
  const dur = video && video.duration;
  const cur = video && video.currentTime;
  let initSec = 15;
  if (dur && cur && isFinite(dur) && isFinite(cur) && dur > cur) {
    initSec = Math.max(1, Math.min(15, Math.ceil(dur - cur)));
  }
  _localNextRemainingSeconds = initSec;

  const countEl = document.getElementById('player-next-ep-countdown');
  const updateCount = () => {
    if (countEl) countEl.textContent = `Avvio in ${_localNextRemainingSeconds}s`;
  };
  updateCount();

  _localNextCountdownTimer = setInterval(() => {
    const v = document.getElementById('video-player');
    if (v && v.paused && !v.ended) return;
    if (_localNextDismissed) {
      _clearLocalNextCountdown();
      return;
    }
    _localNextRemainingSeconds--;
    updateCount();
    if (_localNextRemainingSeconds <= 0) {
      _clearLocalNextCountdown();
      _hideLocalNextOverlay();
      if (_localNextFile) {
        playFile(_localNextFile.path, _localNextFile.name);
      }
    }
  }, 1000);
}

function stopPlayer() {
  _hideLocalNextOverlay();
  _localNextFile = null;
  _localNextDismissed = false;
  const video = document.getElementById('video-player');
  if (video) {
    try {
      video.pause();
      video.currentTime = 0;
      video.removeAttribute('src');
      video.load();
    } catch (e) {}
    if (typeof resetVideoZoom === 'function') resetVideoZoom(video);
  }
}

function playFile(path, name) {
  _hideLocalNextOverlay();
  _localNextFile = null;
  _localNextDismissed = false;

  if (Array.isArray(_allVisiblePaths) && _allVisiblePaths.length > 0) {
    const idx = _allVisiblePaths.indexOf(path);
    if (idx >= 0 && idx + 1 < _allVisiblePaths.length) {
      for (let i = idx + 1; i < _allVisiblePaths.length; i++) {
        const nextP = _allVisiblePaths[i];
        if (isPlayable(nextP)) {
          const baseName = nextP.split(/[\\/]/).pop();
          _localNextFile = { path: nextP, name: baseName };
          break;
        }
      }
    }
  }

  const titleEl = document.getElementById('player-modal-title');
  if (titleEl) titleEl.textContent = name;
  const fsTitleEl = document.getElementById('player-fs-title');
  const fsSubEl = document.getElementById('player-fs-sub');
  if (fsTitleEl) fsTitleEl.textContent = name;
  if (fsSubEl) {
    fsSubEl.innerHTML = `<span class="player-fs-badge player-fs-badge-movie"><i class="ti ti-file me-1"></i>File Locale</span>`;
  }
  const video = document.getElementById('video-player');
  if (video) {
    const qs = _rootQs();
    const directUrl = `/api/files/stream/${encodeURI(path)}${qs}`;
    const mp4Url = `/api/files/stream-mp4/${encodeURI(path)}${qs}`;
    const isMkv = (path || '').toLowerCase().endsWith('.mkv');
    const preferMp4 = isMkv && typeof isSafariOrIOS === 'function' && isSafariOrIOS();
    let triedRemux = preferMp4;

    video.onerror = null;
    video.onerror = () => {
      if (isMkv && !triedRemux) {
        triedRemux = true;
        if (typeof showToast === 'function') {
          showToast('Conversione contenitore per compatibilità iOS/Safari...', 'info');
        }
        video.src = mp4Url;
        video.load();
        video.play().catch(() => {});
      }
    };

    if (typeof updatePlayerMediaSession === 'function') {
      updatePlayerMediaSession(video, { title: name, subtitle: 'File Locale' });
    }

    video.tabIndex = -1;
    video.src = preferMp4 ? mp4Url : directUrl;
    video.load();
    video.play().catch(() => {});
    if (document.activeElement && document.activeElement !== document.body) {
      try { document.activeElement.blur(); } catch (_) {}
    }

    let _localNextTriggered = false;
    const checkLocalNext = () => {
      if (!_localNextFile || _localNextTriggered) return;
      const cur = video.currentTime;
      const dur = video.duration;
      if (!dur || isNaN(dur) || dur <= 0 || !isFinite(dur)) return;
      if (!cur || isNaN(cur) || cur < 5) return;
      if (dur - cur <= 1 || video.ended) {
        _localNextTriggered = true;
        playFile(_localNextFile.path, _localNextFile.name);
      }
    };
    video.onended = () => {
      if (_localNextFile && !_localNextTriggered) {
        _localNextTriggered = true;
        playFile(_localNextFile.path, _localNextFile.name);
      }
    };
    video.ontimeupdate = checkLocalNext;
    video.onseeked = checkLocalNext;
  }
  showModal('player-modal');
}

async function renamePath(path, name) {
  const newName = await scPrompt(`Nuovo nome:`, name);
  if (!newName || newName === name) return;
  try {
    await api.post('/api/files/rename', { path, new_name: newName, root: _currentRoot });
    showToast(`Rinominato in: ${newName}`, 'success');
    loadFiles();
  } catch (e) { showToast(errText(e, 'Errore rinomina'), 'danger'); }
}

async function deletePath(path, name, isDir) {
  const msg = isDir ? `Eliminare la cartella "${name}" e tutto il suo contenuto?` : `Eliminare il file "${name}"?`;
  if (!await scConfirm(msg)) return;
  try {
    await api.del(`/api/files/delete/${encodeURI(path)}${_rootQs()}`);
    showToast(`Eliminato: ${name}`, 'success');
    loadFiles();
  } catch (e) { showToast(errText(e, 'Errore eliminazione'), 'danger'); }
}


// ── Spazio sul volume ────────────────────────────────────────────────────────
//
// Reported per volume, not per library: the libraries are almost always
// folders on one mount, and multiple identical bars said nothing. Where they
// genuinely differ, the fullest is the one shown — it is the one that will
// stop a download.
//
// This was a line of text in a card header. It is the single fact on this page
// that can stop the panel working, so it gets a bar, and the bar only takes a
// colour once the number means something.

async function loadDiskUsage() {
  const box = document.getElementById('fm-disk-usage');
  if (!box) return;
  try {
    renderDiskUsage(await api.get('/api/files/disk-usage'));
  } catch (e) { box.hidden = true; }
}

function renderDiskUsage(data) {
  const box = document.getElementById('fm-disk-usage');
  if (!box) return;
  const volumes = ((data && data.volumes) || []).filter(v => v.total > 0);
  if (!volumes.length) { box.hidden = true; return; }

  const worst = volumes.reduce((a, b) => (a.used / a.total >= b.used / b.total ? a : b));
  const pct = Math.min(100, Math.round(worst.used / worst.total * 100));
  box.hidden = false;
  const fill = document.getElementById('fm-disk-fill');
  fill.className = diskLevel(pct);
  fill.style.width = `${pct}%`;
  document.getElementById('fm-disk-free').textContent = fmtBytes(worst.free);
  document.getElementById('fm-disk-total').textContent =
    `di ${fmtBytes(worst.total)}${volumes.length > 1 ? ` · volume più pieno di ${volumes.length}` : ''}`;
  box.title = `${pct}% occupato — ${(worst.paths || []).join(', ')}`;
}


// ── Delegated handlers ───────────────────────────────────────────────────────

registerActions({
  'files:reload':      () => loadFiles(),
  'files:search':      (d, el) => onFmSearchInput(el.value),
  'files:clearSearch': () => clearFmSearch(),
  'files:confirmMove': () => confirmMoveModal(),
  'player:playLocalNextEp': () => {
    if (_localNextFile) playFile(_localNextFile.path, _localNextFile.name);
  },
  'player:dismissLocalNextEp': () => {
    _localNextDismissed = true;
    _hideLocalNextOverlay();
  },
});

document.addEventListener('DOMContentLoaded', () => {
  const pm = document.getElementById('player-modal');
  if (pm) {
    pm.addEventListener('hidden.bs.modal', () => {
      stopPlayer();
    });
  }
});


// The search term and active root live in the address.
registerPageHash('files', {
  read: () => {
    const value = document.getElementById('fm-search-input')?.value.trim() || '';
    return {
      params: {
        q: value.length >= 2 ? value : null,
        root: (_currentRoot && _currentRoot !== 'videos') ? _currentRoot : null,
      },
    };
  },
  apply: params => {
    _currentRoot = params.root || 'videos';
    _renderRootsBar();
    const input = document.getElementById('fm-search-input');
    if (input) input.value = params.q || '';
    const clearBtn = document.getElementById('fm-search-clear');
    if (clearBtn) clearBtn.style.display = params.q ? '' : 'none';
    _fmSearchActive = !!params.q;
  },
});
