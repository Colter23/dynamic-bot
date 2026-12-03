import { animateFilterResults } from "../assets/atelier-layout.js";

const AUTO_REFRESH_MS = 5000;

let ctx;
let root;
let api;
let state;
let query;
let handleError;
let esc;
let attr;
let fmtTime;
let label;
let pill;
let cell;
let detailItem;
let renderTable;
let notify;
let openModal;
let confirmDanger;
let withButtonLoading;
let beginPageRequest;
let isCurrentPageRequest;
let invalidatePageRequests;
let refreshTimer = null;

function bindContext(nextCtx) {
  ctx = nextCtx;
  root = ctx.root;
  api = ctx.api;
  state = ctx.state;
  query = ctx.query;
  handleError = ctx.handleError;
  ({
    esc,
    attr,
    fmtTime,
    label,
    pill,
    cell,
    detailItem,
    renderTable,
    notify,
    openModal,
    confirmDanger,
    withButtonLoading,
  } = ctx.ui);
  beginPageRequest = ctx.beginPageRequest;
  isCurrentPageRequest = ctx.isCurrentPageRequest;
  invalidatePageRequests = ctx.invalidatePageRequests;
}

function pageRoot() {
  return root;
}

function pageQuery(selector) {
  return pageRoot().querySelector(selector);
}

function taskFilters() {
  if (!state.taskFilters) {
    state.taskFilters = {
      ownerType: "",
      status: "",
      scheduleType: "",
      q: "",
    };
  }
  return state.taskFilters;
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  await loadTasksPage(ctx.force);
}

export async function unmount(nextCtx) {
  bindContext(nextCtx);
  stopAutoRefresh();
  invalidatePageRequests("tasks");
  state.tasksLoading = false;
  document.getElementById("content")?.classList.remove("content-tasks");
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "apply-task-filter") {
    applyTaskFilters();
    return true;
  }
  if (action === "task-quick-status") {
    const select = pageQuery("#taskFilterStatus");
    select.value = select.value === id ? "" : id;
    select.dispatchEvent(new Event("change", { bubbles: true }));
    return true;
  }
  if (action === "reset-task-filter") {
    resetTaskFilterControls();
    applyTaskFilters();
    return true;
  }
  if (action === "refresh-tasks") {
    await refreshTasks(button);
    notify("任务状态已刷新", false);
    return true;
  }
  if (action === "task-detail") {
    openTaskDetail(id);
    return true;
  }
  if (action === "task-start" || action === "task-stop" || action === "task-restart") {
    await operateTask(action, id, button);
    return true;
  }
  return false;
}

async function loadTasksPage(force) {
  const host = pageRoot();
  document.getElementById("content")?.classList.add("content-tasks");
  renderLayout();
  bindTaskControls();
  if (force || !state.cache.tasks) {
    await refreshTasks();
  } else {
    state.taskRows = state.cache.tasks.tasks || [];
    state.taskResponse = state.cache.tasks;
    renderTasks();
    renderTaskStatus();
  }
  if (state.page === "tasks" && pageRoot() === host && host.isConnected) startAutoRefresh();
}

function renderLayout() {
  const filters = taskFilters();
  pageRoot().innerHTML = `
    <section class="page tasks-page">
      <section class="panel full task-hero-panel classic-only">
        <div class="panel-head task-panel-head">
          <div>
            <h2>任务查看</h2>
            <p>查看主项目和插件任务，可按需停止、恢复或重启。</p>
          </div>
          <div id="taskStatus" class="task-record-status"></div>
        </div>
        <div id="taskSummary" class="task-summary-grid"></div>
      </section>
      <section class="atelier-only panel full at-island task-island tone-ok" data-island-key="tasks" data-island-mode="${attr(ctx.ui.getIslandMode("tasks"))}">
        <div class="at-island-main">
          <div class="at-island-id">
            <span class="at-island-icon" aria-hidden="true"><svg class="ui-svg-icon" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg></span>
            <div class="at-island-head">
              <div class="at-island-title-row"><h2>任务调度</h2><span id="taskIslandStat" class="at-island-stat"></span></div>
              <span class="at-island-progress" aria-hidden="true"><i id="taskIslandBar"></i></span>
            </div>
          </div>
          <div class="at-island-seg"><div class="task-quick-status" role="group" aria-label="按任务状态筛选">
            ${[["", "全部"], ["RUNNING", "运行中"], ["CANCELLED", "已停止"], ["FAILED", "失败"]].map(([value, text]) => `
              <button type="button" data-action="task-quick-status" data-id="${value}" aria-pressed="false">${text} <b>0</b></button>`).join("")}
          </div></div>
          <div class="at-island-actions">
            <button type="button" class="at-island-icon-btn is-spin" data-action="refresh-tasks" title="刷新任务状态" aria-label="刷新任务状态"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><path d="M21 3v6h-6"/></svg></button>
            ${ctx.ui.islandControlHtml("tasks")}
          </div>
        </div>
      </section>

      <section class="panel full task-table-panel">
        <div class="entity-filter-bar task-filter-bar at-af-bar">
          <div class="entity-filter-main">
            <span class="entity-filter-title classic-only">筛选</span>
            <div class="entity-filter-controls at-af-strip">
              <div class="at-af-group is-selects task-filter-selects">
              <span class="at-af-group-tag atelier-only">下拉筛选</span>
              <select id="taskFilterOwner" aria-label="任务来源" data-af-label="来源" data-task-filter="ownerType">
                ${ownerOptions(filters.ownerType)}
              </select>
              <select id="taskFilterStatus" aria-label="任务状态" data-af-label="状态" data-task-filter="status">
                ${statusOptions(filters.status)}
              </select>
              <select id="taskFilterSchedule" aria-label="任务调度方式" data-af-label="调度" data-task-filter="scheduleType">
                ${scheduleOptions(filters.scheduleType)}
              </select>
              </div>
              <div class="at-af-group is-focal task-filter-keyword"><input id="taskFilterKeyword" data-af-focal="true" data-af-label="搜索" aria-label="搜索任务" data-task-filter="q" value="${attr(filters.q)}" placeholder="名称 / 描述 / 插件 / 错误"></div>
              <button type="button" class="filter-apply-button compact" data-action="apply-task-filter">筛选</button>
              <button type="button" class="filter-clear-button compact task-clear-filter-button" data-action="reset-task-filter">清除筛选</button>
            </div>
            <span id="taskFilterSummary" class="entity-filter-summary"></span>
          </div>
          <div class="entity-filter-tools classic-only">
            <button type="button" class="filter-refresh-button compact" data-action="refresh-tasks">刷新</button>
          </div>
        </div>
        <div id="tasksTable" class="tasks-table-host"></div>
      </section>
    </section>`;
  renderTaskStatus();
  updateTaskFilterButtons();
  ctx.ui.enhanceAdaptiveFilters(pageRoot());
}

function ownerOptions(selected) {
  return [
    ["", "全部来源"],
    ["MAIN", "主项目"],
    ["PLUGIN", "插件"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function statusOptions(selected) {
  return [
    ["", "全部状态"],
    ["RUNNING", "运行中"],
    ["COMPLETED", "已完成"],
    ["CANCELLED", "已取消"],
    ["FAILED", "失败"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function scheduleOptions(selected) {
  return [
    ["", "全部调度"],
    ["FIXED_DELAY", "固定间隔"],
    ["CRON", "Cron"],
    ["ONCE", "一次性"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function bindTaskControls() {
  pageRoot().querySelectorAll("[data-task-filter]").forEach(control => {
    control.onkeydown = event => {
      if (event.key === "Enter") {
        event.preventDefault();
        applyTaskFilters();
      }
    };
    control.oninput = updateTaskFilterButtons;
    if (control.tagName === "SELECT") {
      control.onchange = applyTaskFilters;
    }
  });
}

function applyTaskFilters() {
  const filters = taskFilters();
  let changed = false;
  for (const control of pageRoot().querySelectorAll("[data-task-filter]")) {
    const key = control.dataset.taskFilter;
    const value = control.value.trim();
    if (filters[key] !== value) changed = true;
    filters[key] = value;
  }
  renderTasks(changed);
}

function taskFilterActiveFromControls() {
  return Object.values(taskFilters()).some(Boolean) ||
    Array.from(pageRoot().querySelectorAll("[data-task-filter]")).some(control => control.value.trim());
}

function resetTaskFilterControls() {
  pageRoot().querySelectorAll("[data-task-filter]").forEach(control => { control.value = ""; });
  ctx.ui.syncAdaptiveFilters(pageRoot());
}

async function refreshTasks(button) {
  const request = beginPageRequest("tasks");
  state.tasksLoading = true;
  renderTaskStatus();
  try {
    await withButtonLoading(button, "加载中...", async () => {
      const response = await api("/tasks");
      if (!isCurrentPageRequest(request)) return;
      const rows = response.tasks || [];
      const table = pageQuery("#tasksTable");
      const needsRender = !table?.firstElementChild || JSON.stringify(rows) !== JSON.stringify(state.taskRows);
      state.cache.tasks = response;
      state.taskResponse = response;
      state.taskRows = rows;
      if (needsRender) renderTasks();
    });
  } finally {
    if (isCurrentPageRequest(request)) {
      state.tasksLoading = false;
      renderTaskStatus();
      updateTaskFilterButtons();
    }
  }
}

function renderTasks(filterChanged = false) {
  const target = pageQuery("#tasksTable");
  if (!target) return;
  const rows = filteredTasks();
  renderTaskSummary();
  renderTaskFilterSummary(rows);
  updateTaskFilterButtons();
  if (rows.length === 0) {
    target.innerHTML = `<div class="empty task-empty">暂无任务</div>`;
    return;
  }
  target.innerHTML = renderTable(rows, [
    { title: "任务", render: row => cell(row.name || row.id, taskSubLine(row)) },
    { title: "来源", render: row => ownerCell(row) },
    { title: "调度", render: row => `<div class="task-schedule-cell"><span class="primary-line">${esc(scheduleLabel(row.scheduleType))}</span><span class="sub-line">${esc(scheduleSubLine(row))}</span></div>` },
    { title: "状态", render: row => `<div class="task-status-cell">${pill(row.status)}</div>` },
    { title: "下次运行", render: row => timeCell(row.nextRunAtMillis, true) },
    { title: "最近成功", render: row => timeCell(row.lastSuccessAtMillis, true) },
    { title: "次数", render: row => `<span class="task-run-count">${Number(row.runCount || 0)}</span>` },
    { title: "错误", render: row => `<span class="task-error-line ${row.lastErrorSummary ? "bad" : ""}">${esc(row.lastErrorSummary || "-")}</span>` },
    { title: "操作", render: row => taskActions(row) },
  ])
    .replace('class="table-wrap"', 'class="table-wrap tasks-table-wrap"')
    .replace("<table>", '<table class="tasks-table">');
  if (filterChanged) animateFilterResults(target.firstElementChild);
}

function filteredTasks() {
  const filters = taskFilters();
  return (state.taskRows || []).filter(row => {
    if (filters.ownerType && row.ownerType !== filters.ownerType) return false;
    if (filters.status && row.status !== filters.status) return false;
    if (filters.scheduleType && row.scheduleType !== filters.scheduleType) return false;
    if (filters.q) {
      const haystack = [
        row.id,
        row.name,
        row.description,
        row.ownerId,
        row.ownerName,
        row.scheduleText,
        row.lastErrorSummary,
      ].filter(Boolean).join(" ").toLowerCase();
      if (!haystack.includes(filters.q.toLowerCase())) return false;
    }
    return true;
  });
}

function taskSubLine(row) {
  const parts = [];
  parts.push(row.id);
  if (row.description) parts.push(row.description);
  return parts.join(" · ");
}

function scheduleSubLine(row) {
  const parts = [];
  if (row.scheduleText) parts.push(row.scheduleText);
  if (row.retryBackoffMillis) parts.push(`失败退避 ${formatMillis(row.retryBackoffMillis)}`);
  return parts.join(" · ") || "-";
}

function ownerCell(row) {
  const ownerType = row.ownerType === "MAIN" ? "主项目" : "插件";
  const sub = row.ownerType === "PLUGIN"
    ? `${row.ownerId}${row.pluginVersion ? ` · ${row.pluginVersion}` : ""}`
    : row.ownerId;
  return `<div class="task-owner-cell">
    <span class="pill ${row.ownerType === "MAIN" ? "info" : "ok"}">${esc(ownerType)}</span>
    <div>${cell(row.ownerName, sub)}</div>
  </div>`;
}

function timeCell(value, millis) {
  return `<span class="sub-line task-time">${value ? fmtTime(value, millis) : "-"}</span>`;
}

function taskActions(row) {
  const buttons = [];
  if (row.canStart) {
    buttons.push(`<button type="button" class="task-action-button start" data-action="task-start" data-id="${attr(row.key)}">恢复</button>`);
  }
  if (row.canStop) {
    buttons.push(`<button type="button" class="task-action-button stop" data-action="task-stop" data-id="${attr(row.key)}">停止</button>`);
  }
  if (row.canRestart) {
    buttons.push(`<button type="button" class="task-action-button restart" data-action="task-restart" data-id="${attr(row.key)}">重启</button>`);
  }
  buttons.push(`<button type="button" class="message-action-button" data-action="task-detail" data-id="${attr(row.key)}">详情</button>`);
  return `<div class="task-actions">${buttons.join("")}</div>`;
}

async function operateTask(action, key, button) {
  const row = (state.taskRows || []).find(item => item.key === key);
  if (!row) throw new Error("任务不存在");
  const operation = action.replace("task-", "");
  const taskTitle = row.name || row.id;
  if (operation === "stop") {
    const confirmed = await confirmDanger("停止任务", `确定停止任务 ${row.ownerName} / ${taskTitle} 吗？停止后可以在此页面恢复。`, {
      confirmText: "停止任务",
      confirmClass: "danger",
      size: "small",
    });
    if (!confirmed) return;
  }
  if (operation === "restart") {
    const confirmed = await confirmDanger("重启任务", `确定重启任务 ${row.ownerName} / ${taskTitle} 吗？当前等待中的轮次会被取消后重新开始。`, {
      confirmText: "重启任务",
      size: "small",
    });
    if (!confirmed) return;
  }

  await withButtonLoading(button, "处理中...", async () => {
    const result = await api(`/tasks/${operation}` + query({
      ownerType: row.ownerType,
      ownerId: row.ownerId,
      taskId: row.id,
    }), { method: "POST" });
    notify(result.message, false);
    await refreshTasks();
  });
}

function renderTaskSummary() {
  const target = pageQuery("#taskSummary");
  if (!target) return;
  const rows = state.taskRows || [];
  const counts = rows.reduce((acc, row) => {
    acc[row.status] = (acc[row.status] || 0) + 1;
    return acc;
  }, {});
  const running = counts.RUNNING || 0;
  const failed = counts.FAILED || 0;
  const island = pageQuery(".task-island");
  if (island) {
    island.classList.toggle("tone-ok", failed === 0);
    island.classList.toggle("tone-warn", failed > 0);
    const stat = pageQuery("#taskIslandStat");
    if (stat) stat.textContent = `${running}/${rows.length} · 运行中${failed ? ` · ${failed} 失败` : ""}`;
    const bar = pageQuery("#taskIslandBar");
    if (bar) bar.style.width = `${rows.length ? running * 100 / rows.length : 0}%`;
    island.querySelectorAll("[data-action='task-quick-status']").forEach(button => {
      const status = button.dataset.id;
      const count = button.querySelector("b");
      if (count) count.textContent = String(status ? counts[status] || 0 : rows.length);
      button.setAttribute("aria-pressed", String(status === taskFilters().status));
    });
  }
  target.innerHTML = `
    ${summaryCard("任务总数", rows.length, "主项目与插件任务", "info")}
    ${summaryCard("运行中", counts.RUNNING || 0, "正在调度或执行", "ok")}
    ${summaryCard("已停止", counts.CANCELLED || 0, "可在页面恢复", "warn")}
    ${summaryCard("失败", counts.FAILED || 0, "需要查看错误详情", counts.FAILED ? "bad" : "info")}`;
}

function summaryCard(title, value, sub, tone) {
  return `<div class="task-summary-card ${attr(tone)}">
    <span>${esc(title)}</span>
    <b>${esc(value)}</b>
    <small>${esc(sub)}</small>
  </div>`;
}

function renderTaskFilterSummary(rows) {
  const target = pageQuery("#taskFilterSummary");
  if (!target) return;
  const all = state.taskRows || [];
  target.textContent = `显示 ${rows.length} / ${all.length} 个任务`;
}

function updateTaskFilterButtons() {
  const clearButton = pageQuery(".task-clear-filter-button");
  if (clearButton) clearButton.disabled = !taskFilterActiveFromControls();
}

function renderTaskStatus() {
  const target = pageQuery("#taskStatus");
  if (!target) return;
  const rows = state.taskRows || [];
  const generatedAt = state.taskResponse?.generatedAtEpochMillis;
  target.innerHTML = `
    ${state.tasksLoading ? '<span class="loading-spinner" aria-hidden="true"></span>' : ""}
    <span class="pill ${state.tasksLoading ? "warn" : "info"}">${state.tasksLoading ? "正在读取" : `${rows.length} 个任务`}</span>
    <span>${generatedAt ? `更新时间 ${fmtTime(generatedAt, true)}` : "尚未读取"}</span>`;
}

function openTaskDetail(key) {
  const row = (state.taskRows || []).find(item => item.key === key);
  if (!row) throw new Error("任务不存在");
  openModal("任务详情", `
    <div class="task-detail">
      <div class="plugin-detail-grid">
        ${detailItem("任务名称", row.name || row.id)}
        ${detailItem("任务 ID", row.id, true)}
        ${detailItem("任务描述", row.description || "-")}
        ${detailItem("来源", row.ownerType === "MAIN" ? "主项目" : "插件")}
        ${detailItem("来源 ID", row.ownerId, true)}
        ${detailItem("来源名称", row.ownerName)}
        ${detailItem("调度类型", scheduleLabel(row.scheduleType))}
        ${detailItem("调度说明", row.scheduleText)}
        ${detailItem("状态", label(row.status))}
        ${detailItem("失败退避", row.retryBackoffMillis ? formatMillis(row.retryBackoffMillis) : "-")}
        ${detailItem("运行次数", row.runCount)}
        ${detailItem("下次运行", row.nextRunAtMillis ? fmtTime(row.nextRunAtMillis, true) : "-")}
        ${detailItem("最近运行", row.lastRunAtMillis ? fmtTime(row.lastRunAtMillis, true) : "-")}
        ${detailItem("最近成功", row.lastSuccessAtMillis ? fmtTime(row.lastSuccessAtMillis, true) : "-")}
      </div>
      <div class="plugin-detail-section">
        <h3>错误信息</h3>
        <pre class="delivery-error-text">${esc(row.lastErrorSummary || "无错误信息")}</pre>
      </div>
    </div>`, null, {
    size: "medium",
    cancelText: "关闭",
  });
}

function scheduleLabel(value) {
  const map = {
    ONCE: "一次性",
    FIXED_DELAY: "固定间隔",
    CRON: "Cron",
    UNKNOWN: "未知",
  };
  return map[value] || value || "-";
}

function formatMillis(value) {
  const millis = Number(value || 0);
  if (millis < 1000) return `${millis}ms`;
  const seconds = millis / 1000;
  if (seconds < 60) return `${trimNumber(seconds)} 秒`;
  const minutes = seconds / 60;
  if (minutes < 60) return `${trimNumber(minutes)} 分钟`;
  return `${trimNumber(minutes / 60)} 小时`;
}

function trimNumber(value) {
  return Number.isInteger(value) ? String(value) : value.toFixed(2).replace(/0+$/, "").replace(/\.$/, "");
}

function startAutoRefresh() {
  stopAutoRefresh();
  refreshTimer = window.setInterval(() => {
    if (document.hidden || state.page !== "tasks" || state.tasksLoading) return;
    refreshTasks().catch(handleError);
  }, AUTO_REFRESH_MS);
}

function stopAutoRefresh() {
  if (refreshTimer) window.clearInterval(refreshTimer);
  refreshTimer = null;
}
