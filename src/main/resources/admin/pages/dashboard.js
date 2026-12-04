let ctx;
let root;
let api;
let state;
let esc;
let attr;
let fmtTime;
let fmtBytes;
let fmtDuration;
let beginPageRequest;
let isCurrentPageRequest;
let invalidatePageRequests;
const highlightPointer = matchMedia("(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)");

function bindContext(nextCtx) {
  ctx = nextCtx;
  root = ctx.root;
  api = ctx.api;
  state = ctx.state;
  ({ esc, attr, fmtTime, fmtBytes, fmtDuration } = ctx.ui);
  beginPageRequest = ctx.beginPageRequest;
  isCurrentPageRequest = ctx.isCurrentPageRequest;
  invalidatePageRequests = ctx.invalidatePageRequests;
}

function pageRoot() {
  return root;
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  await loadDashboard(ctx.force);
  await maybeShowCommandBootstrap();
}

export function unmount() {
  invalidatePageRequests("dashboard");
}

export async function handleAction() {
  return false;
}

const BOOTSTRAP_MODAL_KEY = "dynamicBotCommandBootstrapShown";

/** 命令系统未初始化时，登录后弹一次验证码提示（每个后台会话只弹一次）。 */
async function maybeShowCommandBootstrap() {
  const dashboard = state.cache && state.cache.dashboard;
  if (!dashboard || dashboard.commandBootstrapStatus !== "PENDING") return;
  if (sessionStorage.getItem(BOOTSTRAP_MODAL_KEY) === "1") return;

  let info;
  try {
    info = await api("/command-bootstrap");
  } catch (_) {
    return;
  }
  if (!info || info.status !== "PENDING" || !info.code) return;
  sessionStorage.setItem(BOOTSTRAP_MODAL_KEY, "1");
  showCommandBootstrapModal(info);
}

function showCommandBootstrapModal(info) {
  const { openModal } = ctx.ui;
  const deadline = Date.now() + Number(info.remainingSeconds || 0) * 1000;
  let timer = null;

  openModal("命令系统未初始化", `
    <div>
      <p>还没有任何系统管理员。请用 QQ <strong>私聊</strong>机器人发送下面的验证码完成认领。</p>
      <div class="system-bootstrap-code">${esc(info.code)}</div>
      <p class="system-bootstrap-hint">剩余 <strong id="dashboardBootstrapCountdown">--:--</strong>；过期后可在「系统维护」页重新生成。</p>
    </div>
  `, null, {
    confirmHidden: true,
    cancelText: "关闭",
    cleanup: () => {
      if (timer) {
        clearInterval(timer);
        timer = null;
      }
    },
  });

  timer = setInterval(() => {
    const el = document.getElementById("dashboardBootstrapCountdown");
    if (!el) {
      clearInterval(timer);
      timer = null;
      return;
    }
    const remaining = Math.max(0, Math.round((deadline - Date.now()) / 1000));
    el.textContent = formatBootstrapCountdown(remaining);
    if (remaining <= 0) {
      clearInterval(timer);
      timer = null;
      el.textContent = "已过期";
    }
  }, 1000);
}

function formatBootstrapCountdown(seconds) {
  const total = Math.max(0, Math.round(Number(seconds || 0)));
  return `${String(Math.floor(total / 60)).padStart(2, "0")}:${String(total % 60).padStart(2, "0")}`;
}

async function loadDashboard(force) {
  const request = beginPageRequest("dashboard");
  if (force || !state.cache.dashboard) state.cache.dashboard = await api("/dashboard");
  if (!isCurrentPageRequest(request)) return;

  const data = state.cache.dashboard;
  const system = data.system || {};
  const deliveryCounts = countMap(data.deliveryStatusCounts);
  const deliveryHealth = normalizeDeliveryHealth(data.deliveryHealth, deliveryCounts);
  const recentWindowLabel = formatRecentWindow(deliveryHealth.recentWindowSeconds);
  const pluginCounts = countMap(data.pluginStateCounts);
  const plugins = data.plugins || [];
  const logins = data.platformLogins || [];
  const recentFailures = data.recentDeliveries || [];
  const recentLogs = data.recentLogs || [];

  const activePlugins = pluginCounts.ACTIVE || plugins.filter(item => item.state === "ACTIVE").length;
  const totalPlugins = pluginCounts.TOTAL || plugins.length;
  const failedPlugins = pluginCounts.FAILED || plugins.filter(item => item.state === "FAILED").length;
  const loginSuccess = logins.filter(item => item.status === "SUCCESS").length;
  const loginFailed = logins.filter(item => item.status !== "SUCCESS").length;
  const pendingDeliveries = deliveryHealth.pendingCount;
  const sendingDeliveries = deliveryHealth.sendingCount;
  const sentDeliveries = deliveryHealth.sentCount;
  const recentFailedDeliveries = deliveryHealth.recentFailedCount;
  const historicalFailedDeliveries = deliveryHealth.historicalFailedCount;
  const uncertainDeliveries = deliveryHealth.sendUnknownCount + deliveryHealth.partiallySentCount;
  const deliveryNeedsAttention = deliveryHealth.needsAttentionCount;
  const memoryPercent = memoryUsagePercent(system);
  const hasIssues = failedPlugins || loginFailed || deliveryNeedsAttention;
  const checks = totalPlugins + logins.length;
  const healthPct = checks ? Math.min(100, Math.round(100 * (activePlugins + loginSuccess) / checks)) : 0;

  pageRoot().innerHTML = `
    <section class="page dashboard-page dashboard-clean-page">
      <section class="panel dashboard-clean-hero at-island ${hasIssues ? "warn tone-warn" : "ok tone-ok"}" data-island-key="dashboard" data-island-mode="${ctx.ui.getIslandMode()}">
        <span class="dashboard-pointer-light" aria-hidden="true"></span>
        <div class="dashboard-clean-hero-main at-island-main">
          <span class="dashboard-kicker classic-only">运行总览</span>
          <h2 class="classic-only">${hasIssues ? "系统有项目需要处理" : "系统运行正常"}</h2>
          <p class="classic-only">刷新于 ${esc(fmtTime(data.generatedAtEpochMillis, true))}，已运行 ${esc(fmtDuration(system.uptimeMs))}。</p>
          <div class="at-island-id atelier-only">
            <span class="at-island-icon" aria-hidden="true">
              <svg class="ui-svg-icon" viewBox="0 0 24 24"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg>
            </span>
            <div class="at-island-head">
              <div class="at-island-title-row">
                <h2>${hasIssues ? "运行总览 · 需关注" : "运行总览"}</h2>
                <span class="at-island-stat" title="刷新于 ${attr(fmtTime(data.generatedAtEpochMillis, true))} · 已运行 ${attr(fmtDuration(system.uptimeMs))}">
                  <span class="live-pulse-dot${hasIssues ? " tone-warn" : ""}" aria-hidden="true"></span>
                  <b>${checks ? healthPct + "%" : "—"}</b>
                  <span>· 已运行 ${esc(fmtDuration(system.uptimeMs))}</span>
                </span>
              </div>
              <span class="at-island-progress" aria-hidden="true"><i style="width:${healthPct}%"></i></span>
            </div>
          </div>
          <div class="at-dock-tags atelier-only" aria-label="运行关键指标">
            <span class="at-dock-tag info" title="当前生效订阅关系"><span>订阅</span><b>${esc(data.subscriptionCount)}</b></span>
            <span class="at-dock-tag ok" title="已记录内容源发布者"><span>发布者</span><b>${esc(data.publisherCount)}</b></span>
            <span class="at-dock-tag info" title="可投递消息目标"><span>目标</span><b>${esc(data.subscriberCount)}</b></span>
            <span class="at-dock-tag ${memoryPercent >= 80 ? "warn" : "ok"}" title="堆内存 ${attr(fmtBytes(system.usedMemoryBytes))} / ${attr(fmtBytes(system.maxMemoryBytes))}"><span>堆内存</span><b>${memoryPercent}%</b></span>
          </div>
          <div class="dashboard-clean-actions at-island-actions">
            <button type="button" class="about-action primary at-island-icon-btn is-spin" data-action="refresh-current" aria-label="刷新仪表盘" title="刷新仪表盘">
              <span class="classic-only">刷新仪表盘</span>
              <svg class="atelier-only ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36M21 3v6h-6"/></svg>
            </button>
            <button type="button" class="about-action secondary" data-action="goto" data-page="system">系统维护</button>
            ${ctx.ui.islandControlHtml()}
          </div>
        </div>
        <div class="dashboard-clean-metrics classic-only">
          ${dashboardMetric("订阅关系", data.subscriptionCount, "当前订阅配置")}
          ${dashboardMetric("发布者", data.publisherCount, "已记录内容源")}
          ${dashboardMetric("消息目标", data.subscriberCount, "可投递目标")}
          ${dashboardMetric("堆内存", `${memoryPercent}%`, `${fmtBytes(system.usedMemoryBytes)} / ${fmtBytes(system.maxMemoryBytes)}`, memoryPercent >= 80 ? "warn" : "")}
        </div>
      </section>

      <section class="dashboard-clean-grid">
        ${summaryCard("插件状态", `${activePlugins}/${totalPlugins} 运行中`, failedPlugins ? `${failedPlugins} 个异常` : "全部正常", "plugins", [
          infoRow("已加载", `${totalPlugins} 个插件`),
          infoRow("运行中", `${activePlugins} 个`, activePlugins === totalPlugins ? "ok" : ""),
          infoRow("异常", `${failedPlugins} 个`, failedPlugins ? "bad" : "ok"),
        ], renderPluginSummary(plugins))}

        ${summaryCard("账号连接", `${loginSuccess}/${logins.length || 0} 已登录`, loginFailed ? `${loginFailed} 个未登录` : "状态正常", "login", [
          infoRow("来源账号", `${logins.length || 0} 个`),
          infoRow("已登录", `${loginSuccess} 个`, loginSuccess === logins.length ? "ok" : ""),
          infoRow("需处理", `${loginFailed} 个`, loginFailed ? "bad" : "ok"),
        ], renderLoginSummary(logins))}

        ${summaryCard("消息链路", deliveryQueueTitle(pendingDeliveries, sendingDeliveries), deliveryHealthSubtitle(deliveryHealth, recentWindowLabel), "messages", [
          infoRow("已发送", sentDeliveries, "ok"),
          infoRow("发送中", sendingDeliveries),
          infoRow("等待中", pendingDeliveries, pendingDeliveries ? "warn" : ""),
          infoRow("待确认", uncertainDeliveries, uncertainDeliveries ? "warn" : "ok"),
          infoRow(`${recentWindowLabel}失败`, recentFailedDeliveries, recentFailedDeliveries ? "bad" : "ok"),
          infoRow("历史失败", historicalFailedDeliveries),
        ], renderFailureSummary(recentFailures, recentWindowLabel))}

        ${summaryCard("系统环境", esc(fmtDuration(system.uptimeMs)), `启动于 ${fmtTime(system.startedAtEpochMillis, true)}`, "system", [
          infoRow("后台地址", `${system.webAdminHost}:${system.webAdminPort}`),
          infoRow("堆内存", `${memoryPercent}%`, memoryPercent >= 80 ? "warn" : "ok"),
          infoRow("Java", system.javaVersion || "-"),
          infoRow("系统", system.osName || "-"),
        ])}

        ${recentCard(recentLogs, recentFailures, recentWindowLabel)}
      </section>
    </section>`;
  bindHeaderHighlight(pageRoot().querySelector(".dashboard-clean-hero"));
}

function bindHeaderHighlight(hero) {
  const light = hero.querySelector(".dashboard-pointer-light");
  let frame = 0;
  let clientX = 0;
  let clientY = 0;
  hero.addEventListener("pointermove", event => {
    if (event.pointerType === "touch" || !highlightPointer.matches || document.documentElement.dataset.uiStyle !== "atelier") return;
    clientX = event.clientX;
    clientY = event.clientY;
    if (frame) return;
    frame = requestAnimationFrame(() => {
      frame = 0;
      if (!hero.isConnected) return;
      const rect = hero.getBoundingClientRect();
      light.style.transform = `translate3d(${Math.round(clientX - rect.left)}px, ${Math.round(clientY - rect.top)}px, 0)`;
    });
  }, { passive: true });
  hero.addEventListener("pointerleave", () => {
    cancelAnimationFrame(frame);
    frame = 0;
  });
}

function countMap(rows) {
  return Object.fromEntries((rows || []).map(item => [item.state, item.count]));
}

function normalizeDeliveryHealth(health, counts) {
  if (health) {
    return {
      pendingCount: Number(health.pendingCount || 0),
      sendingCount: Number(health.sendingCount || 0),
      sentCount: Number(health.sentCount || 0),
      recentFailedCount: Number(health.recentFailedCount || 0),
      historicalFailedCount: Number(health.historicalFailedCount || 0),
      sendUnknownCount: Number(health.sendUnknownCount || 0),
      partiallySentCount: Number(health.partiallySentCount || 0),
      needsAttentionCount: Number(health.needsAttentionCount || 0),
      recentWindowSeconds: Number(health.recentWindowSeconds || 24 * 60 * 60),
    };
  }
  const failed = Number(counts.FAILED || 0);
  const unknown = Number(counts.SEND_UNKNOWN || 0);
  const partial = Number(counts.PARTIALLY_SENT || 0);
  return {
    pendingCount: Number(counts.PENDING || 0),
    sendingCount: Number(counts.SENDING || 0),
    sentCount: Number(counts.SENT || 0),
    recentFailedCount: failed,
    historicalFailedCount: 0,
    sendUnknownCount: unknown,
    partiallySentCount: partial,
    needsAttentionCount: failed + unknown + partial,
    recentWindowSeconds: 24 * 60 * 60,
  };
}

function formatRecentWindow(seconds) {
  const safeSeconds = Math.max(1, Number(seconds || 0));
  const hours = Math.round(safeSeconds / 3600);
  if (hours >= 24 && hours % 24 === 0) return `近${hours / 24}天`;
  if (hours >= 1) return `近${hours}小时`;
  return `近${Math.max(1, Math.round(safeSeconds / 60))}分钟`;
}

function deliveryQueueTitle(pending, sending) {
  const active = Number(pending || 0) + Number(sending || 0);
  return active ? `${active} 条待处理` : "队列空闲";
}

function deliveryHealthSubtitle(health, windowLabel) {
  if (health.needsAttentionCount) return `${health.needsAttentionCount} 条需关注`;
  if (health.historicalFailedCount) return `${health.historicalFailedCount} 条历史失败已归档`;
  return `${windowLabel}无失败`;
}

function memoryUsagePercent(system) {
  const used = Number(system.usedMemoryBytes || 0);
  const max = Math.max(Number(system.maxMemoryBytes || 1), 1);
  return Math.max(0, Math.min(100, Math.round((used / max) * 100)));
}

function dashboardMetric(title, value, hint, tone = "") {
  return `<div class="dashboard-clean-metric ${attr(tone)}">
    <span>${esc(title)}</span>
    <b>${esc(String(value ?? "-"))}</b>
    <small>${esc(String(hint || ""))}</small>
  </div>`;
}

function summaryCard(title, value, subtitle, page, rows, extra = "") {
  return `<article class="panel dashboard-clean-card">
    <div class="dashboard-clean-card-head">
      <div>
        <h2>${esc(title)}</h2>
        <p>${esc(subtitle || "")}</p>
      </div>
      <button type="button" class="secondary compact" data-action="goto" data-page="${attr(page)}">查看</button>
    </div>
    <div class="dashboard-clean-card-value">${value}</div>
    <div class="dashboard-clean-info-list">${rows.join("")}</div>
    ${extra ? `<div class="dashboard-clean-extra">${extra}</div>` : ""}
  </article>`;
}

function infoRow(name, value, tone = "") {
  return `<div class="dashboard-clean-info-row ${attr(tone)}">
    <span>${esc(name)}</span>
    <strong>${esc(String(value ?? "-"))}</strong>
  </div>`;
}

function renderPluginSummary(plugins) {
  if (!plugins.length) return `<div class="dashboard-clean-empty">暂无插件</div>`;
  const failed = plugins.filter(plugin => plugin.state === "FAILED");
  const rows = (failed.length ? failed : plugins).slice(0, 4);
  return `<div class="dashboard-clean-chip-list">${rows.map(plugin => {
    const tone = plugin.state === "ACTIVE" ? "ok" : plugin.state === "FAILED" ? "bad" : "warn";
    return `<span class="dashboard-clean-chip ${tone}">${esc(plugin.name)} · ${esc(plugin.state)}</span>`;
  }).join("")}</div>`;
}

function renderLoginSummary(items) {
  if (!items.length) return `<div class="dashboard-clean-empty">暂无源账号登录</div>`;
  const failed = items.filter(item => item.status !== "SUCCESS");
  const rows = (failed.length ? failed : items).slice(0, 4);
  return `<div class="dashboard-clean-chip-list">${rows.map(item => {
    const tone = item.status === "SUCCESS" ? "ok" : "bad";
    const name = item.account && item.account.name || item.message || item.platformId || "账号";
    return `<span class="dashboard-clean-chip ${tone}">${esc(item.platformId)} · ${esc(name)}</span>`;
  }).join("")}</div>`;
}

function renderFailureSummary(failures, windowLabel) {
  if (!failures.length) return `<div class="dashboard-clean-empty">${esc(windowLabel)}暂无失败投递</div>`;
  return `<div class="dashboard-clean-lines">${failures.slice(0, 3).map(row => `<div class="dashboard-clean-line bad">
    <strong>${esc(formatTargetKey(row.targetKey))}</strong>
    <span>${esc(row.lastError || row.messageId || "投递失败")}</span>
  </div>`).join("")}</div>`;
}

function recentCard(logs, failures, windowLabel) {
  const rows = [
    ...failures.slice(0, 3).map(item => ({ tone: "bad", title: formatTargetKey(item.targetKey), text: item.lastError || item.messageId || "投递失败" })),
    ...logs.slice(0, 5).map(item => ({ tone: item.level === "ERROR" ? "bad" : "warn", title: `${item.level} · ${item.loggerName}`, text: item.message })),
  ].slice(0, 6);

  return `<article class="panel dashboard-clean-card dashboard-clean-card-wide">
    <div class="dashboard-clean-card-head">
      <div>
        <h2>最近异常</h2>
        <p>聚合展示${esc(windowLabel)}投递失败和警告日志</p>
      </div>
      <button type="button" class="secondary compact" data-action="goto" data-page="logs">查看日志</button>
    </div>
    ${rows.length ? `<div class="dashboard-clean-lines">${rows.map(row => `<div class="dashboard-clean-line ${attr(row.tone)}">
      <strong>${esc(row.title || "-")}</strong>
      <span>${esc(row.text || "-")}</span>
    </div>`).join("")}</div>` : `<div class="dashboard-clean-empty">${esc(windowLabel)}暂无需要关注的异常</div>`}
  </article>`;
}

function formatTargetKey(value) {
  return String(value || "-").replace(//g, " / ");
}
