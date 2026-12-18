import { animateFilterResults } from "../assets/atelier-layout.js";

const $ = id => document.getElementById(id);

const LOG_LIMIT = 160;
const LOG_KEEP_LIMIT = 260;
const LOG_LEVELS = [
  ["", "全部级别", "全部"],
  ["ERROR,WARN", "错误与警告", "异常"],
  ["ERROR", "ERROR"],
  ["WARN", "WARN"],
  ["INFO", "INFO"],
  ["DEBUG", "DEBUG"],
];

let ctx;
let root;
let api;
let state;
let query;
let esc;
let attr;
let fmtTime;
let pill;
let renderTable;
let notify;
let withButtonLoading;
let handleError;
let logRequestSeq = 0;
const copyFeedbackTimers = new WeakMap();

function bindContext(nextCtx) {
  ctx = nextCtx;
  root = ctx.root;
  api = ctx.api;
  state = ctx.state;
  query = ctx.query;
  handleError = ctx.handleError;
  ({ esc, attr, fmtTime, pill, renderTable, notify, withButtonLoading } = ctx.ui);
}

function pageRoot() {
  return root;
}

function logFilters() {
  if (!state.logFilters) {
    state.logFilters = { level: "", logger: "", q: "" };
  }
  return state.logFilters;
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  await loadLogsPage(ctx.force);
}

export async function unmount(nextCtx) {
  bindContext(nextCtx);
  stopLogPolling();
  document.getElementById("content")?.classList.remove("content-logs");
  pageRoot()?.classList.remove("logs-page-host");
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "apply-log-filter") {
    await applyLogFilter(button);
    return true;
  }
  if (action === "log-quick-level") {
    $("logLevel").value = id;
    await applyLogFilter();
    return true;
  }
  if (action === "reset-log-filter") {
    resetLogFilterControls();
    await applyLogFilter(button);
    return true;
  }
  if (action === "refresh-logs") {
    await applyLogFilter(button);
    return true;
  }
  if (action === "toggle-log-pause") {
    state.logsPaused = !state.logsPaused;
    renderLogStatus();
    updateToolbarButtons();
    return true;
  }
  if (action === "toggle-log-auto-top") {
    state.logsAutoTop = state.logsAutoTop === false;
    if (state.logsAutoTop) scrollLogTableToTop();
    renderLogStatus();
    updateToolbarButtons();
    return true;
  }
  if (action === "copy-log-message" || action === "copy-log-logger") {
    await copyLogValue(action, id, button);
    return true;
  }
  return false;
}

async function loadLogsPage(force) {
  if (force) {
    state.logRows = [];
    state.logSince = 0;
  }
  document.getElementById("content")?.classList.add("content-logs");
  pageRoot()?.classList.add("logs-page-host");
  renderLayout();
  bindLogControls();
  renderLogs();
  await refreshLogs(true);
  startLogPolling();
}

function renderLayout() {
  const filters = logFilters();
  pageRoot().innerHTML = `
    <section class="page logs-page">
      <section class="atelier-only panel full at-island log-island-hero tone-ok" data-island-key="logs" data-island-mode="${attr(ctx.ui.getIslandMode("logs"))}">
        <div class="at-island-main">
          <div class="at-island-id">
            <span class="at-island-icon" aria-hidden="true"><svg class="ui-svg-icon" viewBox="0 0 24 24"><path d="m4 17 6-6-6-6m8 14h8"/></svg></span>
            <div class="at-island-head"><div class="at-island-title-row"><h2>实时日志</h2>
              <span class="at-island-stat"><b id="logLiveMode"></b><span id="logDockCount"></span></span>
            </div><span class="at-island-progress" aria-hidden="true"><i></i></span></div>
          </div>
          <div class="at-island-seg"><div class="log-level-chips" role="group" aria-label="日志级别">
            ${LOG_LEVELS.map(([value, title, compact]) => `<button type="button" class="log-level-chip" data-action="log-quick-level" data-id="${attr(value)}" title="${attr(title)}" aria-pressed="${filters.level === value}"><span>${esc(compact || title)}</span><b class="log-level-count" data-level-count="${attr(value)}" hidden>0</b></button>`).join("")}
          </div></div>
          <div class="at-island-actions">
            <div class="log-scroll-mode">
              <button type="button" class="compact filter-auto-top-button log-auto-top-button" data-action="toggle-log-auto-top" aria-describedby="logScrollHint"></button>
              <span id="logScrollHint" class="log-scroll-hint"></span>
            </div>
            <button type="button" class="compact filter-pause-button log-pause-button" data-action="toggle-log-pause"></button>
            <button type="button" class="at-island-icon-btn is-spin" data-action="refresh-logs" title="刷新日志" aria-label="刷新日志"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><path d="M21 3v6h-6"/></svg></button>
            ${ctx.ui.islandControlHtml("logs")}
          </div>
        </div>
      </section>
      <section class="panel full log-panel">
        <div class="panel-head log-panel-head classic-only">
          <div>
            <h2>实时日志</h2>
            <p>进程内实时日志流，支持级别快捷切换、模块与关键词筛选。</p>
          </div>
          <div class="log-head-right">
            <div class="ops-buffer-meter" id="logBufferMeter" hidden>
              <span class="ops-buffer-label" id="logBufferText"></span>
              <span class="ops-buffer-track" aria-hidden="true"><i id="logBufferFill" style="width:0%"></i></span>
            </div>
            <div id="logStatus" class="log-status"></div>
          </div>
        </div>
        <div class="entity-filter-bar log-filter-bar at-af-bar">
          <div class="entity-filter-main">
            <div class="log-level-chips classic-only" role="group" aria-label="日志级别">
              ${LOG_LEVELS.map(([value, title, compact]) => `<button type="button" class="log-level-chip" data-action="log-quick-level" data-id="${attr(value)}" title="${attr(title)}" aria-pressed="${filters.level === value}"><span>${esc(compact || title)}</span><b class="log-level-count" data-level-count="${attr(value)}" hidden>0</b></button>`).join("")}
            </div>
            <div class="entity-filter-controls at-af-strip">
              <select id="logLevel" class="log-level-select-sync" data-af-skip="true" aria-label="日志级别" data-log-filter="level">
                ${logLevelOptions(filters.level)}
              </select>
              <div class="at-af-group is-focal log-filter-inputs">
                <input id="logLogger" data-af-focal="true" data-af-label="模块" aria-label="日志模块" data-log-filter="logger" value="${attr(filters.logger)}" placeholder="模块 / logger">
                <input id="logQuery" data-af-focal="true" data-af-label="搜索" aria-label="日志关键词" data-log-filter="q" value="${attr(filters.q)}" placeholder="搜索日志关键词">
              </div>
              <button type="button" class="filter-apply-button compact" data-action="apply-log-filter">筛选</button>
              <button type="button" class="filter-clear-button compact log-clear-filter-button" data-action="reset-log-filter">清除</button>
            </div>
            <span id="logFilterSummary" class="entity-filter-summary"></span>
          </div>
          <div class="entity-filter-tools classic-only">
            <button type="button" class="filter-auto-top-button compact log-auto-top-button" data-action="toggle-log-auto-top"></button>
            <button type="button" class="filter-pause-button compact log-pause-button" data-action="toggle-log-pause"></button>
            <button type="button" class="filter-refresh-button compact" data-action="refresh-logs">刷新</button>
          </div>
        </div>
        <div class="log-table-region">
          <div id="logsTable" class="logs-table-host"></div>
        </div>
      </section>
    </section>`;
  updateToolbarButtons();
  renderLogStatus();
  ctx.ui.enhanceAdaptiveFilters(pageRoot());
}

function logLevelOptions(selected) {
  return LOG_LEVELS.map(([value, label]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(label)}</option>`).join("");
}

function bindLogControls() {
  pageRoot().querySelectorAll("[data-log-filter]").forEach(control => {
    control.onkeydown = event => {
      if (event.key === "Enter") {
        event.preventDefault();
        applyLogFilter().catch(handleError);
      }
    };
    control.oninput = updateToolbarButtons;
  });
  $("logLevel").onchange = () => applyLogFilter().catch(handleError);
}

async function applyLogFilter(button) {
  const changed = readFilterControls();
  pageRoot().querySelectorAll("[data-action='log-quick-level']").forEach(chip => {
    chip.setAttribute("aria-pressed", String(chip.dataset.id === logFilters().level));
  });
  updateToolbarButtons();
  state.logRows = [];
  state.logSince = 0;
  await refreshLogs(true, button, changed);
}

function readFilterControls() {
  const filters = logFilters();
  const next = {
    level: $("logLevel")?.value.trim() || "",
    logger: $("logLogger")?.value.trim() || "",
    q: $("logQuery")?.value.trim() || "",
  };
  const changed = Object.keys(next).some(key => filters[key] !== next[key]);
  Object.assign(filters, next);
  return changed;
}

function logFilterActiveFromControls() {
  const filters = logFilters();
  const level = $("logLevel")?.value.trim() || "";
  const logger = $("logLogger")?.value.trim() || "";
  const q = $("logQuery")?.value.trim() || "";
  return Boolean(level || logger || q || filters.level || filters.logger || filters.q);
}

function resetLogFilterControls() {
  if ($("logLevel")) $("logLevel").value = "";
  if ($("logLogger")) $("logLogger").value = "";
  if ($("logQuery")) $("logQuery").value = "";
  ctx.ui.syncAdaptiveFilters(pageRoot());
}

async function refreshLogs(force, button, filterChanged = false) {
  const seq = ++logRequestSeq;
  const filters = logFilters();
  const params = {
    level: filters.level,
    logger: filters.logger,
    q: filters.q,
    limit: LOG_LIMIT,
  };
  if (!force && state.logSince) params.since = state.logSince;

  state.logsLoading = true;
  renderLogStatus();

  try {
    await withButtonLoading(button, "刷新中...", async () => {
      const response = await api("/logs" + query(params));
      if (!isCurrentLogRequest(seq)) return;

      state.logSince = Math.max(Number(state.logSince || 0), Number(response.nextSince || 0));
      state.logCapacity = Number(response.capacity || 0);
      state.logRetainedCount = Number(response.retainedCount || 0);
      const entries = response.entries || [];
      if (force) {
        state.logRows = entries.slice(-LOG_KEEP_LIMIT);
      } else {
        const rows = state.logRows || [];
        const known = new Set(rows.map(row => row.seq));
        const fresh = entries.filter(row => !known.has(row.seq));
        if (!fresh.length) {
          renderLogSummary(rows.length);
          if (state.logsAutoTop !== false) scrollLogTableToTop();
          return;
        }
        state.logRows = rows.concat(fresh).slice(-LOG_KEEP_LIMIT);
      }
      // 轮询期间用户仍可滚动或切换模式，渲染前再读取位置。
      const autoTop = state.logsAutoTop !== false;
      const scrollState = autoTop ? null : currentLogScrollState();
      renderLogs();
      if (filterChanged) animateFilterResults(pageRoot().querySelector(".logs-table-wrap"));
      if (autoTop) {
        scrollLogTableToTop();
      } else if (scrollState) {
        restoreLogScrollState(scrollState);
      }
    });
  } finally {
    if (isCurrentLogRequest(seq)) {
      state.logsLoading = false;
      renderLogStatus();
    }
    updateToolbarButtons();
  }
}

function isCurrentLogRequest(seq) {
  return seq === logRequestSeq && state.page === "logs" && !!pageRoot()?.isConnected;
}

function compactLoggerName(name) {
  const raw = String(name || "").trim();
  if (!raw) return "-";
  if (raw.length <= 28) return raw;
  const parts = raw.split(".");
  if (parts.length <= 2) return raw;
  const tail = parts[parts.length - 1];
  const prefix = parts.slice(0, -1).map(segment => segment.slice(0, 1)).join(".");
  return `${prefix}.${tail}`;
}

function formatLogClock(epochMillis) {
  const ms = Number(epochMillis);
  if (!Number.isFinite(ms) || ms <= 0) return fmtTime ? fmtTime(epochMillis, true) : "-";
  const date = new Date(ms);
  const pad = (n, len = 2) => String(n).padStart(len, "0");
  return `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}.${pad(date.getMilliseconds(), 3)}`;
}

function renderLogs() {
  const target = $("logsTable");
  if (!target) return;
  const rows = (state.logRows || []).slice().reverse();
  renderLogSummary(rows.length);
  if (!rows.length) {
    target.innerHTML = `<div class="empty log-empty">暂无日志</div>`;
    return;
  }
  target.innerHTML = `<div class="table-wrap logs-table-wrap"><table class="logs-table"><thead><tr><th>时间</th><th>级别</th><th>模块</th><th>内容</th><th>操作</th></tr></thead><tbody>${
    rows.map(row => {
      const level = String(row.level || "").toUpperCase();
      const fullTime = fmtTime ? fmtTime(row.timestampEpochMillis, true) : formatLogClock(row.timestampEpochMillis);
      const compactClock = formatLogClock(row.timestampEpochMillis);
      const loggerFull = row.loggerName || "-";
      const loggerShort = compactLoggerName(loggerFull);
      return `<tr data-level="${attr(level)}">
        <td><span class="log-time mono" title="${attr(fullTime)}">${esc(compactClock)}</span></td>
        <td><span class="log-level-badge" data-level="${attr(level)}">${esc(level || "-")}</span></td>
        <td><button type="button" class="log-logger-btn" data-action="copy-log-logger" data-id="${attr(row.seq)}" title="${attr(`点击复制模块：${loggerFull}`)}">${esc(loggerShort)}</button></td>
        <td><div class="log-row${row.throwable ? " has-stack" : ""}" data-level="${attr(level)}"><div class="log-msg-main">${esc(row.message || "")}</div>${row.throwable ? `<pre class="log-msg-stack">${esc(row.throwable)}</pre>` : ""}</div></td>
        <td><div class="log-copy-actions">
          <button type="button" class="log-icon-btn" data-action="copy-log-message" data-id="${attr(row.seq)}" title="复制日志内容" aria-label="复制日志内容"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg></button>
          <button type="button" class="log-icon-btn logger" data-action="copy-log-logger" data-id="${attr(row.seq)}" title="复制模块名" aria-label="复制模块名"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M4 7h16M4 12h10M4 17h13"/></svg></button>
        </div></td>
      </tr>`;
    }).join("")
  }</tbody></table></div>`;
}

function logText(row) {
  return `${row.message || ""}${row.throwable ? "\n" + row.throwable : ""}`;
}

function renderLogSummary(visibleCount) {
  const summary = $("logFilterSummary");
  if (!summary) return;
  const capacity = Number(state.logCapacity || 0);
  const retained = Number(state.logRetainedCount || 0);
  const dockCount = $("logDockCount");
  if (dockCount) dockCount.textContent = capacity ? `· ${visibleCount}/${retained}` : `· ${visibleCount} 条`;
  summary.textContent = capacity > 0
    ? `显示 ${visibleCount} 条 / 缓冲 ${retained}/${capacity}`
    : `显示 ${visibleCount} 条`;
  const meter = $("logBufferMeter");
  const bufferText = $("logBufferText");
  const bufferFill = $("logBufferFill");
  if (meter && bufferText && bufferFill) {
    if (capacity > 0) {
      meter.hidden = false;
      const pct = Math.min(100, Math.max(0, Math.round((retained / capacity) * 100)));
      bufferText.textContent = `缓冲 ${retained}/${capacity}`;
      bufferFill.style.width = `${pct}%`;
    } else {
      meter.hidden = true;
    }
  }
  const counts = (state.logRows || []).reduce((acc, row) => {
    const lv = String(row.level || "").toUpperCase();
    acc[lv] = (acc[lv] || 0) + 1;
    return acc;
  }, {});
  const errWarn = (counts.ERROR || 0) + (counts.WARN || 0);
  pageRoot()?.querySelectorAll("[data-level-count]").forEach(node => {
    const key = node.dataset.levelCount;
    const count = key === "ERROR,WARN" ? errWarn : (key === "ERROR" ? (counts.ERROR || 0) : (key === "WARN" ? (counts.WARN || 0) : 0));
    node.textContent = String(count);
    node.hidden = count === 0;
  });
}

function renderLogStatus() {
  const target = $("logStatus");
  if (!target) return;
  const latest = (state.logRows || []).at(-1);
  const mode = state.logsPaused ? "已暂停" : "实时流";
  const modeTone = state.logsPaused ? "warn" : "ok";
  const island = pageRoot().querySelector(".log-island-hero");
  if (island) {
    island.classList.toggle("tone-ok", !state.logsPaused);
    island.classList.toggle("tone-warn", state.logsPaused);
  }
  const badge = $("logLiveMode");
  if (badge) {
    badge.textContent = state.logsLoading ? "正在读取" : mode;
    badge.title = latest ? `最近日志 ${fmtTime(latest.timestampEpochMillis, true)}` : mode;
  }
  target.innerHTML = `
    ${state.logsLoading ? '<span class="loading-spinner" aria-hidden="true"></span>' : `<span class="ops-live-dot tone-${modeTone}" aria-hidden="true"></span>`}
    <span class="pill ${modeTone}">${mode}</span>
    <span>${state.logsLoading ? "正在读取" : `最近 ${latest ? formatLogClock(latest.timestampEpochMillis) : "-"}`}</span>`;
}

function updateToolbarButtons() {
  pageRoot().querySelectorAll(".log-pause-button").forEach(pauseButton => {
    pauseButton.textContent = state.logsPaused ? "继续" : "暂停";
    pauseButton.dataset.paused = state.logsPaused ? "true" : "false";
  });
  const enabled = state.logsAutoTop !== false;
  pageRoot().querySelectorAll(".log-auto-top-button").forEach(autoTopButton => {
    if (autoTopButton.dataset.enabled === String(enabled)) return;
    autoTopButton.textContent = enabled ? "自动置顶" : "自由滚动";
    autoTopButton.title = enabled ? "切换到自由滚动" : "切换到自动置顶";
    autoTopButton.dataset.enabled = String(enabled);
  });
  const hint = $("logScrollHint");
  const description = enabled ? "刷新时回到顶部查看最新日志" : "刷新时保留当前阅读位置";
  if (hint && hint.textContent !== description) hint.textContent = description;
  const clearButton = pageRoot().querySelector(".log-clear-filter-button");
  if (clearButton) clearButton.disabled = !logFilterActiveFromControls();
}

function scrollLogTableToTop() {
  const wrap = pageRoot().querySelector(".logs-table-wrap");
  if (wrap) wrap.scrollTop = 0;
}

function currentLogScrollState() {
  const wrap = pageRoot().querySelector(".logs-table-wrap");
  if (!wrap) return null;
  const firstRow = wrap.querySelector("tbody tr");
  return {
    top: wrap.scrollTop,
    left: wrap.scrollLeft,
    height: wrap.scrollHeight,
    firstId: firstRow?.querySelector("[data-action='copy-log-message']")?.dataset.id,
    firstOffset: firstRow?.offsetTop,
  };
}

function restoreLogScrollState(previous) {
  const wrap = pageRoot().querySelector(".logs-table-wrap");
  if (!wrap || !previous) return;
  // 同次轮询可能新增首行并淘汰末行，优先用原首行定位。
  const previousFirst = previous.firstId && wrap.querySelector(
    `[data-action="copy-log-message"][data-id="${CSS.escape(previous.firstId)}"]`
  )?.closest("tr");
  const addedHeight = previousFirst ? previousFirst.offsetTop - previous.firstOffset : wrap.scrollHeight - previous.height;
  wrap.scrollTop = previous.top + addedHeight;
  wrap.scrollLeft = previous.left;
}

async function copyLogValue(action, id, button) {
  const row = (state.logRows || []).find(item => String(item.seq) === String(id));
  if (!row) throw new Error("日志记录不存在");
  const text = action === "copy-log-logger" ? (row.loggerName || "") : logText(row);
  await copyText(text);
  if (button?.classList) {
    const prev = copyFeedbackTimers.get(button);
    if (prev) clearTimeout(prev);
    button.classList.add("is-copied");
    copyFeedbackTimers.set(button, setTimeout(() => {
      button.classList.remove("is-copied");
      copyFeedbackTimers.delete(button);
    }, 1400));
  }
  notify(action === "copy-log-logger" ? "模块名已复制" : "日志内容已复制", false);
}

async function copyText(text) {
  if (navigator.clipboard?.writeText) {
    await navigator.clipboard.writeText(text);
    return;
  }
  const textarea = document.createElement("textarea");
  textarea.value = text;
  textarea.style.position = "fixed";
  textarea.style.left = "-9999px";
  document.body.appendChild(textarea);
  textarea.focus();
  textarea.select();
  document.execCommand("copy");
  textarea.remove();
}

function startLogPolling() {
  stopLogPolling(false);
  state.logTimer = setInterval(() => {
    if (!state.logsPaused && !state.logsLoading && state.page === "logs") {
      refreshLogs(false).catch(handleError);
    }
  }, 2500);
}

function stopLogPolling(invalidateRequest = true) {
  if (state.logTimer) clearInterval(state.logTimer);
  state.logTimer = null;
  state.logsLoading = false;
  if (invalidateRequest) logRequestSeq += 1;
}
