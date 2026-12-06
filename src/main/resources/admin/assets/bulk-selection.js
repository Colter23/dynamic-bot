export function createBulkSelection() {
  let visibleIds = [];
  let active = false;
  const selectedIds = new Set();
  return {
    activate() {
      active = true;
    },
    deactivate() {
      active = false;
      selectedIds.clear();
    },
    get active() {
      return active;
    },
    setVisible(ids) {
      visibleIds = [...new Set((ids || []).map(String))];
    },
    reconcileAvailable(ids) {
      const available = new Set((ids || []).map(String));
      for (const id of selectedIds) if (!available.has(id)) selectedIds.delete(id);
    },
    toggle(id, selected) {
      const key = String(id);
      if (!visibleIds.includes(key)) return;
      if (selected) selectedIds.add(key);
      else selectedIds.delete(key);
    },
    select(id, selected, limit = Number.POSITIVE_INFINITY) {
      const key = String(id);
      if (!visibleIds.includes(key)) return false;
      if (selected && !selectedIds.has(key) && selectedIds.size >= limit) return false;
      if (selected) selectedIds.add(key);
      else selectedIds.delete(key);
      return true;
    },
    selectVisible(selected, limit = Number.POSITIVE_INFINITY) {
      if (selected) {
        for (const id of visibleIds) {
          if (selectedIds.has(id)) continue;
          if (selectedIds.size >= limit) break;
          selectedIds.add(id);
        }
      } else {
        visibleIds.forEach(id => selectedIds.delete(id));
      }
    },
    selectIds(ids) {
      const validIds = new Set(visibleIds);
      for (const id of ids || []) {
        const key = String(id);
        if (validIds.has(key)) selectedIds.add(key);
      }
    },
    replaceSelection(ids) {
      selectedIds.clear();
      for (const id of ids || []) selectedIds.add(String(id));
    },
    clear() {
      selectedIds.clear();
    },
    has(id) {
      return selectedIds.has(String(id));
    },
    ids() {
      return [...selectedIds];
    },
    get visibleCount() {
      return visibleIds.length;
    },
    get count() {
      return selectedIds.size;
    },
    get allSelected() {
      return visibleIds.length > 0 && visibleIds.every(id => selectedIds.has(id));
    },
    get someSelected() {
      return visibleIds.some(id => selectedIds.has(id)) && !visibleIds.every(id => selectedIds.has(id));
    },
    get unselectedVisibleCount() {
      return visibleIds.filter(id => !selectedIds.has(id)).length;
    },
    get selectedVisibleCount() {
      return visibleIds.filter(id => selectedIds.has(id)).length;
    },
  };
}

export function selectionCheckboxHtml(scope, id, selected, label, esc, attr) {
  if (!selectionModes[scope]?.active) return "";
  return `<label class="bulk-row-check" title="${attr(label)}" aria-label="选择${attr(label)}">
    <input type="checkbox" data-bulk-select="${attr(scope)}" data-id="${attr(id)}" aria-label="选择${attr(label)}"${selected ? " checked" : ""}>
    <span aria-hidden="true"></span>
  </label>`;
}

const selectionModes = Object.create(null);

export function registerBulkSelection(scope, selection) {
  selectionModes[scope] = selection;
}

export function selectionModeButtonHtml(scope, selection, attr) {
  const active = selection.active;
  return `<button type="button" class="secondary compact bulk-mode-toggle${active ? " is-active" : ""}" data-action="bulk-toggle-mode" data-scope="${attr(scope)}" aria-pressed="${active}" title="${active ? "取消多选" : "开启多选模式"}">
    <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><rect x="4" y="4" width="16" height="16" rx="3"/><path d="m8 12 2.5 2.5L16 9"/></svg>
    <span>${active ? "取消多选" : "多选"}</span>
  </button>`;
}

export function selectionToolbarHtml(scope, selection, options, esc, attr) {
  const stateAction = options.states ? `<div class="bulk-action-group">
    <select data-bulk-state="${attr(scope)}" aria-label="批量状态">
      <option value="">更改状态…</option>${options.states.map(([value, text]) => `<option value="${attr(value)}">${esc(text)}</option>`).join("")}
    </select><button type="button" class="secondary compact" data-action="bulk-apply-state" data-scope="${attr(scope)}">应用</button>
  </div>` : "";
  const linkAction = options.linkModes ? `<div class="bulk-action-group">
    <select data-bulk-link-mode="${attr(scope)}" aria-label="批量链接解析">
      <option value="">链接解析…</option>${options.linkModes.map(([value, text]) => `<option value="${attr(value)}">${esc(text)}</option>`).join("")}
    </select><button type="button" class="secondary compact" data-action="bulk-apply-link-mode" data-scope="${attr(scope)}">应用</button>
  </div>` : "";
  return `<div class="bulk-selection-toolbar" data-bulk-toolbar="${attr(scope)}"${selection.active ? "" : " hidden"}>
    <div class="bulk-toolbar-summary">
      <strong><span data-bulk-count="${attr(scope)}">${selection.count}</span> 项已选</strong>
      <small data-bulk-visible-count="${attr(scope)}">当前筛选 ${selection.selectedVisibleCount}/${selection.visibleCount}</small>
    </div>
    <div class="bulk-toolbar-actions">
      ${stateAction}${linkAction}
      <button type="button" class="secondary compact bulk-select-visible" data-action="bulk-select-visible" data-scope="${attr(scope)}" title="选择当前筛选结果，最多 ${BULK_ACTION_LIMIT} 项"${selection.active ? "" : " hidden"}>全选当前筛选</button>
      <button type="button" class="secondary compact" data-action="bulk-clear-selection" data-scope="${attr(scope)}"${selection.count ? "" : " disabled"}>${esc(options.clearLabel || "清空")}</button>
      <button type="button" class="danger compact" data-action="bulk-delete" data-scope="${attr(scope)}" title="删除所选项目"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M3 6h18"/><path d="M8 6V4h8v2"/><path d="m19 6-1 14H6L5 6"/><path d="M10 11v5M14 11v5"/></svg><span>删除</span></button>
      <button type="button" class="bulk-toolbar-close" data-action="bulk-exit-mode" data-scope="${attr(scope)}" title="退出多选模式" aria-label="退出多选模式">×</button>
    </div>
  </div>`;
}

export function syncSelectionToolbar(root, scope, selection) {
  const toolbar = root.querySelector(`[data-bulk-toolbar="${CSS.escape(scope)}"]`);
  if (!toolbar) return;
  toolbar.hidden = !selection.active;
  const count = toolbar.querySelector(`[data-bulk-count="${CSS.escape(scope)}"]`);
  if (count) count.textContent = selection.count;
  const visibleCount = toolbar.querySelector(`[data-bulk-visible-count="${CSS.escape(scope)}"]`);
  if (visibleCount) visibleCount.textContent = `当前筛选 ${selection.selectedVisibleCount}/${selection.visibleCount}`;
  const visibleSelect = toolbar.querySelector(`[data-bulk-select-visible="${CSS.escape(scope)}"]`);
  if (visibleSelect) {
    visibleSelect.disabled = selection.visibleCount === 0 || selection.count >= BULK_ACTION_LIMIT;
    visibleSelect.setAttribute("aria-pressed", String(selection.allSelected));
    visibleSelect.title = `选择当前筛选结果，最多 ${BULK_ACTION_LIMIT} 项（${selection.unselectedVisibleCount} 项待选）`;
  }
  toolbar.querySelectorAll('button[data-action^="bulk-apply-"], button[data-action="bulk-delete"]').forEach(button => {
    button.disabled = selection.count === 0;
  });
  const clear = toolbar.querySelector('[data-action="bulk-clear-selection"]');
  if (clear) clear.disabled = selection.count === 0;
  toolbar.querySelectorAll("select[data-bulk-state], select[data-bulk-link-mode]").forEach(control => {
    control.disabled = selection.count === 0;
  });
  toolbar.querySelectorAll('[data-action="bulk-select-visible"]').forEach(button => {
    button.hidden = !selection.active;
    button.disabled = selection.unselectedVisibleCount === 0 || selection.count >= BULK_ACTION_LIMIT;
    button.setAttribute("aria-pressed", String(selection.allSelected));
    button.textContent = `全选当前筛选 (${selection.selectedVisibleCount}/${selection.visibleCount})`;
    button.classList.toggle("is-selected", selection.allSelected);
  });
}

export function syncBulkSelectionUi(root, scope, selection, rowSelector, modeRoot) {
  const modeButton = root.querySelector(`[data-action="bulk-toggle-mode"][data-scope="${CSS.escape(scope)}"]`);
  if (modeButton) {
    modeButton.classList.toggle("is-active", selection.active);
    modeButton.setAttribute("aria-pressed", String(selection.active));
    modeButton.title = selection.active ? "取消多选" : "开启多选模式";
    const text = modeButton.querySelector("span");
    if (text) text.textContent = selection.active ? "取消多选" : "多选";
  }
  (modeRoot || root).classList.toggle("is-bulk-mode", selection.active);
  root.querySelectorAll(`[data-bulk-select="${CSS.escape(scope)}"]`).forEach(input => {
    const row = input.closest(rowSelector);
    row?.classList.toggle("is-bulk-selected", selection.has(input.dataset.id));
  });
  root.querySelectorAll(`[data-action="bulk-select-visible"][data-scope="${CSS.escape(scope)}"]`).forEach(button => {
    button.hidden = !selection.active;
    button.disabled = selection.visibleCount === 0 || selection.count >= BULK_ACTION_LIMIT;
    button.setAttribute("aria-pressed", String(selection.allSelected));
    button.title = `选择当前筛选结果，最多 ${BULK_ACTION_LIMIT} 项（${selection.unselectedVisibleCount} 项待选）`;
  });
  syncSelectionToolbar(root, scope, selection);
}

export const BULK_ACTION_LIMIT = 100;
