import { syncContentLayout } from "../assets/content-layout.js";

const DELIVERY_LIMIT = 160;
const INCOMING_LIMIT = 100;
const DEFAULT_AUTO_REFRESH_SECONDS = 30;
const AUTO_REFRESH_INTERVAL_SECONDS = [15, 30, 60, 120];
const DEFAULT_DELIVERY_FILTERS = {
  status: "",
  platformId: "",
  targetKind: "",
  targetId: "",
  messageKind: "",
  messageImportance: "",
  messageVisibility: "",
  messageRecordPolicy: "",
  sinkRouteId: "",
  sinkAccountId: "",
  result: "",
  q: "",
  limit: String(DELIVERY_LIMIT),
  includeInternal: false,
};
const DEFAULT_INCOMING_FILTERS = {
  recordPolicy: "",
  intent: "",
  platformId: "",
  targetKind: "",
  targetId: "",
  senderId: "",
  sourcePlugin: "",
  traceId: "",
  result: "",
  stage: "",
  commandPath: "",
  q: "",
  limit: String(INCOMING_LIMIT),
  includeTrace: false,
};

let ctx;
let root;
let api;
let state;
let query;
let handleError;
let esc;
let attr;
let fmtTime;
let fmtBytes;
let label;
let pill;
let cell;
let detailItem;
let prettyJson;
let renderTable;
let notify;
let openModal;
let closeModal;
let confirmDanger;
let platformTag;
let copyToClipboard;
let withButtonLoading;
let loadSubscriberTargets;
let loadSubscriberTargetPlatforms;
let messageTargetChoiceHtml;
let messageTargetSearchHtml;
let messageTargetToolbarHtml;
let applyTargetChoiceSearch;
let createMessageTargetCandidateController;
let bindTargetSourceToggles;
let messageAutoRefreshTimer = null;
const copyFeedbackTimers = new WeakMap();
const messageAdvOpen = { outbound: false, incoming: false };
const requestsByTab = { incoming: null, outbound: null };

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
    fmtBytes,
    label,
    pill,
    cell,
    detailItem,
    prettyJson,
    renderTable,
    notify,
    openModal,
    closeModal,
    confirmDanger,
    platformTag,
    copyToClipboard,
    withButtonLoading,
    loadSubscriberTargets,
    loadSubscriberTargetPlatforms,
    messageTargetChoiceHtml,
    messageTargetSearchHtml,
    messageTargetToolbarHtml,
    applyTargetChoiceSearch,
    createMessageTargetCandidateController,
    bindTargetSourceToggles,
  } = ctx.ui);
}

function pageRoot() {
  return root;
}

function pageQuery(selector) {
  return pageRoot().querySelector(selector);
}

function deliveryFilters() {
  if (!state.deliveryFilters) {
    state.deliveryFilters = { ...DEFAULT_DELIVERY_FILTERS };
  } else {
    state.deliveryFilters = { ...DEFAULT_DELIVERY_FILTERS, ...state.deliveryFilters };
  }
  return state.deliveryFilters;
}

function incomingFilters() {
  if (!state.incomingMessageFilters) {
    state.incomingMessageFilters = { ...DEFAULT_INCOMING_FILTERS };
  } else {
    state.incomingMessageFilters = { ...DEFAULT_INCOMING_FILTERS, ...state.incomingMessageFilters };
  }
  return state.incomingMessageFilters;
}

function activeMessageTab() {
  if (!state.messageActiveTab) state.messageActiveTab = "outbound";
  return state.messageActiveTab;
}

function messageAutoRefreshSettings() {
  if (!state.messageAutoRefresh) {
    state.messageAutoRefresh = {
      enabled: true,
      intervalSeconds: DEFAULT_AUTO_REFRESH_SECONDS,
    };
  }
  const intervalSeconds = Number(state.messageAutoRefresh.intervalSeconds || DEFAULT_AUTO_REFRESH_SECONDS);
  state.messageAutoRefresh.enabled = state.messageAutoRefresh.enabled !== false;
  state.messageAutoRefresh.intervalSeconds = AUTO_REFRESH_INTERVAL_SECONDS.includes(intervalSeconds)
    ? intervalSeconds
    : DEFAULT_AUTO_REFRESH_SECONDS;
  return state.messageAutoRefresh;
}

function syncPageLayout() {
  syncContentLayout(root, ctx.ui);
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  window.addEventListener("atelier-style-change", syncPageLayout);
  await loadMessagesPage(ctx.force);
}

export async function unmount(nextCtx) {
  window.removeEventListener("atelier-style-change", syncPageLayout);
  bindContext(nextCtx);
  stopMessageAutoRefresh();
  for (const tab of Object.keys(requestsByTab)) {
    requestsByTab[tab]?.abort();
    requestsByTab[tab] = null;
  }
  state.incomingLoading = false;
  state.deliveriesLoading = false;
  document.getElementById("content")?.classList.remove("content-messages");
  pageRoot()?.classList.remove("messages-page-host");
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "apply-delivery-filter") {
    await applyDeliveryFilter(button);
    return true;
  }
  if (action === "select-delivery-target") {
    await openMessageTargetFilterPicker("delivery", button);
    return true;
  }
  if (action === "reset-delivery-filter") {
    resetDeliveryFilterControls();
    await applyDeliveryFilter(button);
    return true;
  }
  if (action === "refresh-deliveries") {
    if (await refreshDeliveries(button)) notify("出站投递已刷新", false);
    return true;
  }
  if (action === "delivery-detail") {
    await openDeliveryDetail(id, button);
    return true;
  }
  if (action === "delivery-resend") {
    await resendDelivery(id, button);
    return true;
  }
  if (action === "set-message-tab") {
    await setMessageTab(id, button);
    return true;
  }
  if (action === "apply-incoming-filter") {
    await applyIncomingFilter(button);
    return true;
  }
  if (action === "select-incoming-target") {
    await openMessageTargetFilterPicker("incoming", button);
    return true;
  }
  if (action === "reset-incoming-filter") {
    resetIncomingFilterControls();
    await applyIncomingFilter(button);
    return true;
  }
  if (action === "refresh-incoming") {
    if (await refreshIncomingMessages(button)) notify("入站审计已刷新", false);
    return true;
  }
  if (action === "incoming-detail") {
    await openIncomingDetail(id, button);
    return true;
  }
  if (action === "toggle-delivery-adv-filter") {
    toggleMessageAdvPanel("outbound", button);
    return true;
  }
  if (action === "toggle-incoming-adv-filter") {
    toggleMessageAdvPanel("incoming", button);
    return true;
  }
  if (action === "copy-ops-value") {
    const val = button?.dataset.copyValue || id || "";
    if (val && copyToClipboard) {
      await copyToClipboard(val, button?.dataset.copyLabel || `已复制：${val}`);
      markCopiedButton(button);
    }
    return true;
  }
  return false;
}

function toggleMessageAdvPanel(scope, button) {
  messageAdvOpen[scope] = !messageAdvOpen[scope];
  const open = messageAdvOpen[scope];
  const panel = pageQuery(scope === "incoming" ? "#incomingAdvPanel" : "#deliveryAdvPanel");
  if (panel) panel.hidden = !open;
  if (button) button.setAttribute("aria-expanded", open ? "true" : "false");
}

function markCopiedButton(button) {
  if (!button?.classList) return;
  const prev = copyFeedbackTimers.get(button);
  if (prev) clearTimeout(prev);
  button.classList.add("is-copied");
  copyFeedbackTimers.set(button, setTimeout(() => {
    button.classList.remove("is-copied");
    copyFeedbackTimers.delete(button);
  }, 1400));
}

async function loadMessagesPage(force) {
  document.getElementById("content")?.classList.add("content-messages");
  pageRoot()?.classList.add("messages-page-host");
  renderLayout();
  bindDeliveryControls();
  bindIncomingControls();
  bindMessageAutoRefreshControls();
  renderActiveMessageTab();
  scheduleMessageAutoRefresh();
  await loadMessageTab(activeMessageTab(), null, force);
}

function renderLayout() {
  const filters = deliveryFilters();
  const incoming = incomingFilters();
  const autoRefresh = messageAutoRefreshSettings();
  const islandMode = ctx.ui.getIslandMode("messages");
  pageRoot().innerHTML = `
    <section class="page messages-page">
      <section class="panel full atelier-only at-island message-island-hero tone-info" data-island-key="messages" data-island-mode="${attr(islandMode)}">
        <div class="at-island-main">
          <div class="at-island-id">
            <span class="at-island-icon" aria-hidden="true">
              <svg class="ui-svg-icon" viewBox="0 0 24 24"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>
            </span>
            <div class="at-island-head">
              <div class="at-island-title-row">
                <h2>消息链路</h2>
                <span id="messageIslandStat" class="at-island-stat">
                  <span class="live-pulse-dot" aria-hidden="true"></span>
                  <b>-</b>
                  <span>读取中</span>
                </span>
              </div>
              <span class="at-island-progress" aria-hidden="true"><i id="messageIslandBar" style="width:0%"></i></span>
            </div>
          </div>
          <div class="at-island-seg" data-layout-controls=".message-tab-bar"></div>
          <div class="at-island-actions">
            <div class="content-heading-actions" data-layout-controls=".message-auto-refresh-controls"></div>
            ${ctx.ui.islandControlHtml("messages")}
          </div>
        </div>
      </section>
      <section class="panel full message-panel">
        <div class="panel-head message-panel-head classic-only">
          <div class="message-tab-bar" role="tablist" aria-label="消息链路视图" data-motion-panels=".message-tab-view:not([hidden])">
            <button type="button" class="message-tab-button" data-message-tab="outbound" data-action="set-message-tab" data-id="outbound">
              <span>出站投递</span><small data-message-tab-count="outbound">-</small>
            </button>
            <button type="button" class="message-tab-button" data-message-tab="incoming" data-action="set-message-tab" data-id="incoming">
              <span>入站审计</span><small data-message-tab-count="incoming">-</small>
            </button>
          </div>
          <div class="message-panel-side">
            <div id="messagePageStatus" class="message-record-status"></div>
            <div class="message-auto-refresh-controls" aria-label="消息链路自动刷新">
              <label class="message-auto-refresh-toggle">
                <input id="messageAutoRefreshEnabled" type="checkbox"${autoRefresh.enabled ? " checked" : ""}>
                <span>自动刷新</span>
              </label>
              <select id="messageAutoRefreshInterval" aria-label="自动刷新间隔">
                ${messageAutoRefreshIntervalOptions(autoRefresh.intervalSeconds)}
              </select>
            </div>
          </div>
        </div>
        <div class="message-tab-view" data-message-tab-view="outbound">
          <div class="entity-filter-bar message-filter-bar">
            <div class="entity-filter-controls at-af-strip atelier-only">
              <div class="at-af-group is-focal" data-layout-controls="#deliveryFilterKeyword, #deliveryFilterTargetId"></div>
              <div class="at-af-group is-selects" data-layout-controls="select[data-delivery-filter]"><span class="at-af-group-tag">下拉筛选</span></div>
              <div class="at-af-group is-inputs" data-layout-controls="input[data-af-focal=false], .message-internal-toggle"><span class="at-af-group-tag">精确输入</span></div>
            </div>
            <div class="entity-filter-tools atelier-only" data-layout-controls=".entity-filter-summary, [data-action=select-delivery-target], [data-action=apply-delivery-filter], [data-action=reset-delivery-filter], .filter-refresh-button"></div>
            <div class="entity-filter-main classic-only">
              <div class="entity-filter-controls ops-filter-primary">
                <span class="entity-filter-title">筛选</span>
                <select id="deliveryFilterStatus" data-af-label="状态" aria-label="状态" data-delivery-filter="status">
                  ${deliveryStatusOptions(filters.status)}
                </select>
                <select id="deliveryFilterTargetKind" data-af-label="目标类型" aria-label="目标类型" data-delivery-filter="targetKind">
                  ${targetKindOptions(filters.targetKind)}
                </select>
                <select id="deliveryFilterMessageKind" data-af-label="消息类型" aria-label="消息类型" data-delivery-filter="messageKind">
                  ${messageKindOptions(filters.messageKind)}
                </select>
                <input id="deliveryFilterKeyword" data-af-label="搜索" aria-label="搜索" data-af-focal="true" data-delivery-filter="q" value="${attr(filters.q)}" placeholder="搜索消息 / 目标 / 路由 / 错误">
                <span class="message-target-filter-control">
                  <input id="deliveryFilterTargetId" data-af-label="目标 ID" aria-label="目标 ID" data-af-focal="true" data-delivery-filter="targetId" value="${attr(filters.targetId)}" placeholder="目标 ID">
                  <button type="button" class="secondary compact" data-action="select-delivery-target">选择目标</button>
                </span>
                <button type="button" class="ops-adv-toggle compact" data-action="toggle-delivery-adv-filter" aria-expanded="${messageAdvOpen.outbound ? "true" : "false"}" aria-controls="deliveryAdvPanel">
                  <span>高级筛选</span>
                  <b id="deliveryAdvBadge" class="ops-adv-badge" hidden>0</b>
                </button>
                <button type="button" class="filter-apply-button compact" data-action="apply-delivery-filter">筛选</button>
                <button type="button" class="filter-clear-button compact delivery-clear-filter-button" data-action="reset-delivery-filter">清除</button>
              </div>
              <div id="deliveryAdvPanel" class="ops-adv-panel"${messageAdvOpen.outbound ? "" : " hidden"}>
                <label class="ops-adv-field"><span>平台 ID</span><input id="deliveryFilterPlatform" data-af-label="平台" aria-label="平台" data-af-focal="false" data-delivery-filter="platformId" value="${attr(filters.platformId)}" placeholder="例如 qq / bilibili"></label>
                <label class="ops-adv-field"><span>重要度</span><select id="deliveryFilterImportance" data-af-label="重要度" aria-label="重要度" data-delivery-filter="messageImportance">${messageImportanceOptions(filters.messageImportance)}</select></label>
                <label class="ops-adv-field"><span>可见性</span><select id="deliveryFilterVisibility" data-af-label="可见性" aria-label="可见性" data-delivery-filter="messageVisibility">${messageVisibilityOptions(filters.messageVisibility)}</select></label>
                <label class="ops-adv-field"><span>记录策略</span><select id="deliveryFilterRecordPolicy" data-af-label="记录策略" aria-label="记录策略" data-delivery-filter="messageRecordPolicy">${messageRecordPolicyOptions(filters.messageRecordPolicy)}</select></label>
                <label class="ops-adv-field"><span>发送路由</span><input id="deliveryFilterRoute" data-af-label="路由" aria-label="路由" data-af-focal="false" data-delivery-filter="sinkRouteId" value="${attr(filters.sinkRouteId)}" placeholder="路由 ID"></label>
                <label class="ops-adv-field"><span>发送账号</span><input id="deliveryFilterAccount" data-af-label="账号" aria-label="账号" data-af-focal="false" data-delivery-filter="sinkAccountId" value="${attr(filters.sinkAccountId)}" placeholder="账号 ID"></label>
                <label class="ops-adv-field"><span>投递结果</span><select id="deliveryFilterResult" data-af-label="结果" aria-label="结果" data-delivery-filter="result">${deliveryResultOptions(filters.result)}</select></label>
                <label class="ops-adv-field"><span>显示条数</span><select id="deliveryFilterLimit" data-af-label="条数" aria-label="条数" data-af-default="160" data-delivery-filter="limit">${limitOptions(filters.limit)}</select></label>
                <div class="ops-adv-field ops-adv-field-toggle">
                  <span>临时消息</span>
                  <label class="message-internal-toggle">
                    <input id="deliveryFilterIncludeInternal" type="checkbox" data-delivery-filter="includeInternal"${filters.includeInternal ? " checked" : ""}>
                    <span>显示内部临时</span>
                  </label>
                </div>
              </div>
              <span id="deliveryFilterSummary" class="entity-filter-summary"></span>
            </div>
            <div class="entity-filter-tools classic-only">
              <button type="button" class="filter-refresh-button compact" data-action="refresh-deliveries">刷新</button>
            </div>
          </div>
          <div id="deliveryMetricStrip" class="ops-metric-strip"></div>
          <div class="message-table-region">
            <div id="deliveriesTable" class="messages-table-host"></div>
          </div>
        </div>
        <div class="message-tab-view" data-message-tab-view="incoming" hidden>
          <div class="entity-filter-bar message-filter-bar incoming-filter-bar">
            <div class="entity-filter-controls at-af-strip atelier-only">
              <div class="at-af-group is-focal" data-layout-controls="#incomingFilterKeyword, #incomingFilterCommand"></div>
              <div class="at-af-group is-selects" data-layout-controls="select[data-incoming-filter]"><span class="at-af-group-tag">下拉筛选</span></div>
              <div class="at-af-group is-inputs" data-layout-controls="input[data-af-focal=false], .message-internal-toggle"><span class="at-af-group-tag">精确输入</span></div>
            </div>
            <div class="entity-filter-tools atelier-only" data-layout-controls=".entity-filter-summary, [data-action=select-incoming-target], [data-action=apply-incoming-filter], [data-action=reset-incoming-filter], .filter-refresh-button"></div>
            <div class="entity-filter-main classic-only">
              <div class="entity-filter-controls ops-filter-primary">
                <span class="entity-filter-title">筛选</span>
                <select id="incomingFilterResult" data-af-label="结果" aria-label="结果" data-incoming-filter="result">
                  ${incomingResultOptions(incoming.result)}
                </select>
                <select id="incomingFilterIntent" data-af-label="意图" aria-label="意图" data-incoming-filter="intent">
                  ${incomingIntentOptions(incoming.intent)}
                </select>
                <select id="incomingFilterPolicy" data-af-label="记录策略" aria-label="记录策略" data-incoming-filter="recordPolicy">
                  ${incomingRecordPolicyOptions(incoming.recordPolicy)}
                </select>
                <input id="incomingFilterKeyword" data-af-label="搜索" aria-label="搜索" data-af-focal="true" data-incoming-filter="q" value="${attr(incoming.q)}" placeholder="搜索预览 / trace / 错误">
                <span class="message-target-filter-control">
                  <input id="incomingFilterTargetId" data-af-label="目标 ID" aria-label="目标 ID" data-af-focal="false" data-incoming-filter="targetId" value="${attr(incoming.targetId)}" placeholder="目标 ID">
                  <button type="button" class="secondary compact" data-action="select-incoming-target">选择目标</button>
                </span>
                <button type="button" class="ops-adv-toggle compact" data-action="toggle-incoming-adv-filter" aria-expanded="${messageAdvOpen.incoming ? "true" : "false"}" aria-controls="incomingAdvPanel">
                  <span>高级筛选</span>
                  <b id="incomingAdvBadge" class="ops-adv-badge" hidden>0</b>
                </button>
                <button type="button" class="filter-apply-button compact" data-action="apply-incoming-filter">筛选</button>
                <button type="button" class="filter-clear-button compact incoming-clear-filter-button" data-action="reset-incoming-filter">清除</button>
              </div>
              <div id="incomingAdvPanel" class="ops-adv-panel"${messageAdvOpen.incoming ? "" : " hidden"}>
                <label class="ops-adv-field"><span>平台 ID</span><input id="incomingFilterPlatform" data-af-label="平台" aria-label="平台" data-af-focal="false" data-incoming-filter="platformId" value="${attr(incoming.platformId)}" placeholder="例如 qq / onebot"></label>
                <label class="ops-adv-field"><span>目标类型</span><select id="incomingFilterTargetKind" data-af-label="目标类型" aria-label="目标类型" data-incoming-filter="targetKind">${targetKindOptions(incoming.targetKind)}</select></label>
                <label class="ops-adv-field"><span>发送者 ID</span><input id="incomingFilterSender" data-af-label="发送者" aria-label="发送者" data-af-focal="false" data-incoming-filter="senderId" value="${attr(incoming.senderId)}" placeholder="发送者 ID"></label>
                <label class="ops-adv-field"><span>来源插件</span><input id="incomingFilterPlugin" data-af-label="插件" aria-label="插件" data-af-focal="false" data-incoming-filter="sourcePlugin" value="${attr(incoming.sourcePlugin)}" placeholder="来源插件 ID"></label>
                <label class="ops-adv-field"><span>Trace ID</span><input id="incomingFilterTrace" data-af-label="Trace ID" aria-label="Trace ID" data-af-focal="false" data-incoming-filter="traceId" value="${attr(incoming.traceId)}" placeholder="traceId"></label>
                <label class="ops-adv-field"><span>处理阶段</span><select id="incomingFilterStage" data-af-label="阶段" aria-label="阶段" data-incoming-filter="stage">${incomingStageOptions(incoming.stage)}</select></label>
                <label class="ops-adv-field"><span>命令路径</span><input id="incomingFilterCommand" data-af-label="命令" aria-label="命令" data-af-focal="true" data-incoming-filter="commandPath" value="${attr(incoming.commandPath)}" placeholder="命令路径"></label>
                <label class="ops-adv-field"><span>显示条数</span><select id="incomingFilterLimit" data-af-label="条数" aria-label="条数" data-af-default="100" data-incoming-filter="limit">${limitOptions(incoming.limit)}</select></label>
                <div class="ops-adv-field ops-adv-field-toggle">
                  <span>追踪级别</span>
                  <label class="message-internal-toggle">
                    <input id="incomingFilterIncludeTrace" type="checkbox" data-incoming-filter="includeTrace"${incoming.includeTrace ? " checked" : ""}>
                    <span>显示全部 TRACE</span>
                  </label>
                </div>
              </div>
              <span id="incomingFilterSummary" class="entity-filter-summary"></span>
            </div>
            <div class="entity-filter-tools classic-only">
              <button type="button" class="filter-refresh-button compact" data-action="refresh-incoming">刷新</button>
            </div>
          </div>
          <div id="incomingMetricStrip" class="ops-metric-strip"></div>
          <div class="message-table-region">
            <div id="incomingMessagesTable" class="messages-table-host"></div>
          </div>
        </div>
      </section>
    </section>`;
  syncPageLayout();
  renderMessageStatus();
  updateDeliveryFilterButtons();
  updateIncomingFilterButtons();
}

function deliveryStatusOptions(selected) {
  return [
    ["", "全部状态"],
    ["FAILED", "失败"],
    ["PENDING", "等待"],
    ["SENDING", "发送中"],
    ["SENT", "已发送"],
    ["SEND_UNKNOWN", "状态未知"],
    ["PARTIALLY_SENT", "部分发送"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function targetKindOptions(selected) {
  return [
    ["", "全部目标"],
    ["GROUP", "群组"],
    ["USER", "用户"],
    ["CHANNEL", "频道"],
    ["OTHER", "其他"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function messageKindOptions(selected) {
  return [
    ["", "全部消息"],
    ["NORMAL", "普通消息"],
    ["SOURCE_UPDATE", "订阅推送"],
    ["LINK_RESULT", "链接结果"],
    ["COMMAND_RESULT", "命令回复"],
    ["INTERACTION_REPLY", "交互回复"],
    ["PROGRESS", "进度提示"],
    ["SYSTEM_NOTIFICATION", "系统通知"],
    ["MANUAL", "手动消息"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function messageImportanceOptions(selected) {
  return [
    ["", "全部重要度"],
    ["HIGH", "高重要"],
    ["NORMAL", "普通"],
    ["LOW", "低重要"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function messageVisibilityOptions(selected) {
  return [
    ["", "全部可见性"],
    ["DEFAULT", "默认展示"],
    ["INTERNAL", "内部"],
    ["HIDDEN", "隐藏"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function messageRecordPolicyOptions(selected) {
  return [
    ["", "全部记录策略"],
    ["DURABLE", "持久记录"],
    ["TRANSIENT", "临时记录"],
    ["EPHEMERAL", "即时不记录"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function deliveryResultOptions(selected) {
  return [
    ["", "全部结果"],
    ["HAS_RECEIPT", "有回执"],
    ["NO_RECEIPT", "无回执"],
    ["HAS_ERROR", "有错误"],
    ["RETRY_SCHEDULED", "等待重试"],
    ["LOCKED", "发送锁定"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function incomingRecordPolicyOptions(selected) {
  return [
    ["", "默认审计视图"],
    ["AUDIT", "长期审计"],
    ["TRACE", "短期追踪"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function incomingIntentOptions(selected) {
  return [
    ["", "全部意图"],
    ["COMMAND", "命令"],
    ["LINK_TEXT", "链接文本"],
    ["PLAIN_TEXT", "普通文本"],
    ["NON_TEXT", "非文本"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function incomingResultOptions(selected) {
  return [
    ["", "全部处理结果"],
    ["FAILED", "失败"],
    ["REJECTED", "拒绝"],
    ["SUCCEEDED", "成功"],
    ["MATCHED", "已匹配"],
    ["IGNORED", "已忽略"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function incomingStageOptions(selected) {
  return [
    ["", "全部处理阶段"],
    ["COMMAND_PARSE", "命令解析"],
    ["COMMAND_EXECUTE", "命令执行"],
    ["LINK_PARSE", "链接解析"],
    ["PLUGIN_CONSUMER", "插件消费"],
  ].map(([value, text]) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`).join("");
}

function limitOptions(selected) {
  return [50, 100, 160, 200].map(value =>
    `<option value="${value}"${String(value) === String(selected) ? " selected" : ""}>最近 ${value} 条</option>`
  ).join("");
}

function messageAutoRefreshIntervalOptions(selected) {
  return AUTO_REFRESH_INTERVAL_SECONDS.map(value =>
    `<option value="${value}"${Number(selected) === value ? " selected" : ""}>每 ${value} 秒</option>`
  ).join("");
}

function bindDeliveryControls() {
  pageRoot().querySelectorAll("[data-delivery-filter]").forEach(control => {
    control.onkeydown = event => {
      if (event.key === "Enter") {
        event.preventDefault();
        applyDeliveryFilter().catch(handleError);
      }
    };
    control.oninput = updateDeliveryFilterButtons;
  });
  const status = pageQuery("#deliveryFilterStatus");
  const targetKind = pageQuery("#deliveryFilterTargetKind");
  const messageKind = pageQuery("#deliveryFilterMessageKind");
  const importance = pageQuery("#deliveryFilterImportance");
  const visibility = pageQuery("#deliveryFilterVisibility");
  const recordPolicy = pageQuery("#deliveryFilterRecordPolicy");
  const result = pageQuery("#deliveryFilterResult");
  const limit = pageQuery("#deliveryFilterLimit");
  const includeInternal = pageQuery("#deliveryFilterIncludeInternal");
  if (status) status.onchange = () => applyDeliveryFilter().catch(handleError);
  if (targetKind) targetKind.onchange = () => applyDeliveryFilter().catch(handleError);
  if (messageKind) messageKind.onchange = () => applyDeliveryFilter().catch(handleError);
  if (importance) importance.onchange = () => applyDeliveryFilter().catch(handleError);
  if (visibility) visibility.onchange = () => applyDeliveryFilter().catch(handleError);
  if (recordPolicy) recordPolicy.onchange = () => applyDeliveryFilter().catch(handleError);
  if (result) result.onchange = () => applyDeliveryFilter().catch(handleError);
  if (limit) limit.onchange = () => applyDeliveryFilter().catch(handleError);
  if (includeInternal) includeInternal.onchange = () => applyDeliveryFilter().catch(handleError);
}

function bindIncomingControls() {
  pageRoot().querySelectorAll("[data-incoming-filter]").forEach(control => {
    control.onkeydown = event => {
      if (event.key === "Enter") {
        event.preventDefault();
        applyIncomingFilter().catch(handleError);
      }
    };
    control.oninput = updateIncomingFilterButtons;
  });
  pageRoot()
    .querySelectorAll("#incomingFilterPolicy, #incomingFilterIntent, #incomingFilterTargetKind, #incomingFilterResult, #incomingFilterStage, #incomingFilterLimit, #incomingFilterIncludeTrace")
    .forEach(control => {
      control.onchange = () => applyIncomingFilter().catch(handleError);
    });
}

function bindMessageAutoRefreshControls() {
  const enabled = pageQuery("#messageAutoRefreshEnabled");
  const interval = pageQuery("#messageAutoRefreshInterval");
  if (enabled) {
    enabled.onchange = () => {
      const settings = messageAutoRefreshSettings();
      settings.enabled = !!enabled.checked;
      scheduleMessageAutoRefresh();
      renderMessageStatus();
    };
  }
  if (interval) {
    interval.onchange = () => {
      const settings = messageAutoRefreshSettings();
      settings.intervalSeconds = Number(interval.value || DEFAULT_AUTO_REFRESH_SECONDS);
      scheduleMessageAutoRefresh();
      renderMessageStatus();
    };
  }
}

async function setMessageTab(tab, button) {
  const next = tab === "incoming" ? "incoming" : "outbound";
  state.messageActiveTab = next;
  renderActiveMessageTab();
  renderMessageStatus();
  scheduleMessageAutoRefresh();
  await loadMessageTab(next, button);
}

async function loadMessageTab(tab, button, force = false) {
  if (tab === "incoming") {
    if (state.incomingRows && !force) {
      if (!pageQuery("#incomingMessagesTable").firstElementChild) renderIncomingMessages();
    } else if (!state.incomingLoading) {
      await refreshIncomingMessages(button);
    }
  } else if (state.deliveryRows && !force) {
    if (!pageQuery("#deliveriesTable").firstElementChild) renderDeliveries();
  } else if (!state.deliveriesLoading) {
    await refreshDeliveries(button);
  }
}

function renderActiveMessageTab() {
  const active = activeMessageTab();
  pageRoot().querySelectorAll("[data-message-tab]").forEach(button => {
    const selected = button.dataset.messageTab === active;
    button.classList.toggle("active", selected);
    button.setAttribute("aria-selected", selected ? "true" : "false");
  });
  pageRoot().querySelectorAll("[data-message-tab-view]").forEach(view => {
    view.hidden = view.dataset.messageTabView !== active;
    view.inert = view.hidden;
  });
  renderMessageTabCounts();
}

async function applyDeliveryFilter(button) {
  readDeliveryFilterControls();
  ctx.ui.syncAdaptiveFilters(root);
  updateDeliveryFilterButtons();
  await refreshDeliveries(button);
}

function readDeliveryFilterControls() {
  const filters = deliveryFilters();
  pageRoot().querySelectorAll("[data-delivery-filter]").forEach(control => {
    const key = control.dataset.deliveryFilter;
    if (!key) return;
    filters[key] = control.type === "checkbox" ? !!control.checked : (control.value || "").trim();
  });
  filters.limit = filters.limit || String(DELIVERY_LIMIT);
}

function deliveryFilterActiveFromControls() {
  const filters = deliveryFilters();
  const controlValues = { ...DEFAULT_DELIVERY_FILTERS };
  pageRoot().querySelectorAll("[data-delivery-filter]").forEach(control => {
    const key = control.dataset.deliveryFilter;
    if (!key) return;
    controlValues[key] = control.type === "checkbox" ? !!control.checked : (control.value || "").trim();
  });
  return filterObjectActive(controlValues) || filterObjectActive(filters);
}

function resetDeliveryFilterControls() {
  const filters = deliveryFilters();
  Object.assign(filters, DEFAULT_DELIVERY_FILTERS);
  pageRoot().querySelectorAll("[data-delivery-filter]").forEach(control => {
    const key = control.dataset.deliveryFilter;
    if (!key) return;
    if (control.type === "checkbox") {
      control.checked = !!DEFAULT_DELIVERY_FILTERS[key];
    } else {
      control.value = DEFAULT_DELIVERY_FILTERS[key] || "";
    }
  });
}

function filterObjectActive(filters) {
  return Object.entries(DEFAULT_DELIVERY_FILTERS).some(([key, value]) => {
    if (key === "limit") return String(filters[key] || String(DELIVERY_LIMIT)) !== String(value);
    if (typeof value === "boolean") return Boolean(filters[key]) !== value;
    return Boolean(filters[key]);
  });
}

async function applyIncomingFilter(button) {
  readIncomingFilterControls();
  ctx.ui.syncAdaptiveFilters(root);
  updateIncomingFilterButtons();
  await refreshIncomingMessages(button);
}

function readIncomingFilterControls() {
  const filters = incomingFilters();
  pageRoot().querySelectorAll("[data-incoming-filter]").forEach(control => {
    const key = control.dataset.incomingFilter;
    if (!key) return;
    filters[key] = control.type === "checkbox" ? !!control.checked : (control.value || "").trim();
  });
  filters.limit = filters.limit || String(INCOMING_LIMIT);
}

function incomingFilterActiveFromControls() {
  const filters = incomingFilters();
  const controlValues = { ...DEFAULT_INCOMING_FILTERS };
  pageRoot().querySelectorAll("[data-incoming-filter]").forEach(control => {
    const key = control.dataset.incomingFilter;
    if (!key) return;
    controlValues[key] = control.type === "checkbox" ? !!control.checked : (control.value || "").trim();
  });
  return incomingFilterObjectActive(controlValues) || incomingFilterObjectActive(filters);
}

function resetIncomingFilterControls() {
  const filters = incomingFilters();
  Object.assign(filters, DEFAULT_INCOMING_FILTERS);
  pageRoot().querySelectorAll("[data-incoming-filter]").forEach(control => {
    const key = control.dataset.incomingFilter;
    if (!key) return;
    if (control.type === "checkbox") {
      control.checked = !!DEFAULT_INCOMING_FILTERS[key];
    } else {
      control.value = DEFAULT_INCOMING_FILTERS[key] || "";
    }
  });
}

async function openMessageTargetFilterPicker(kind, button) {
  await withButtonLoading(button, "读取中...", async () => {
    const [existingTargets, targetPlatforms] = await Promise.all([
      loadSubscriberTargets(false).catch(() => []),
      loadSubscriberTargetPlatforms(false).catch(() => []),
    ]);
    const fallbackPlatforms = targetPlatforms.length ? targetPlatforms : [{ platformId: "qq", pluginName: "手动", supportedTypes: ["GROUP", "USER"] }];
    let targetController;
    openModal(kind === "incoming" ? "选择入站筛选目标" : "选择出站筛选目标", messageTargetFilterPickerHtml(kind, existingTargets, fallbackPlatforms), async () => {
      const target = collectMessageTargetFilterCandidate(targetController, existingTargets);
      if (!target) throw new Error("请选择消息目标");
      applyMessageTargetFilter(kind, target);
      closeModal();
      if (kind === "incoming") await applyIncomingFilter();
      else await applyDeliveryFilter();
    }, {
      size: "medium",
      confirmText: "使用目标",
    });
    targetController = bindMessageTargetFilterPicker(kind, existingTargets, fallbackPlatforms);
  });
}

function messageTargetFilterPickerHtml(kind, existingTargets, platforms) {
  return `<div class="form-grid message-target-picker-modal">
    <div class="field full">
      ${messageTargetToolbarHtml({
        tabsHtml: `<div class="subscription-mode-switch">
          <label class="subscription-mode-option">
            <input type="radio" name="messageTargetFilterMode" value="existing"${existingTargets.length ? " checked" : " disabled"}>
            <span>已有目标</span>
          </label>
          <label class="subscription-mode-option">
            <input type="radio" name="messageTargetFilterMode" value="candidate"${existingTargets.length ? "" : " checked"}>
            <span>从平台拉取</span>
          </label>
        </div>`,
        searchId: "messageTargetFilterSearch",
        searchPlaceholder: "搜索目标名称或 ID",
      })}
    </div>
    <div class="field full" id="messageExistingTargetBlock">
      <div id="messageExistingTargetList" class="target-choice-list">${existingTargets.length
        ? existingTargets.map((target, index) => messageTargetFilterChoiceHtml(target, index, "messageExistingTarget")).join("")
        : `<div class="empty">还没有消息目标，请切换到从平台拉取。</div>`}</div>
    </div>
    <div id="messageCandidateTargetBlock" class="form-grid field full">
      <div class="field"><label>目标平台</label><select id="messageTargetPlatform">${platforms.map(platform => `<option value="${attr(platform.platformId)}">${esc(platform.platformId)} · ${esc(platform.pluginName || platform.pluginId || "")}</option>`).join("")}</select></div>
      <div class="field"><label>目标类型</label><select id="messageTargetKind"></select></div>
      <div class="field full">
        <div class="field-head">
          <div class="field-title-line"><label>可用目标</label><span id="messageTargetStatus" class="field-inline-status"></span></div>
          <div class="row-actions"><button type="button" id="messageTargetRefresh" class="secondary compact choice-tool-button choice-refresh-button" hidden>获取</button></div>
        </div>
        <div id="messageCandidateTargetList" class="target-choice-list"></div>
      </div>
    </div>
  </div>`;
}

function bindMessageTargetFilterPicker(kind, existingTargets, platforms) {
  let targetController;
  const refreshMode = () => {
    const mode = selectedMessageTargetFilterMode();
    document.getElementById("messageExistingTargetBlock").hidden = mode !== "existing";
    document.getElementById("messageCandidateTargetBlock").hidden = mode !== "candidate";
    applyMessageTargetFilterPickerSearch();
  };
  document.querySelectorAll(`input[name="messageTargetFilterMode"]`).forEach(input => {
    input.onchange = refreshMode;
  });
  document.getElementById("messageTargetFilterSearch").oninput = () => {
    applyMessageTargetFilterPickerSearch();
    if (selectedMessageTargetFilterMode() === "candidate" && targetController.candidates().length) {
      setMessageTargetFilterStatus(messageTargetFilterStatusText(targetController.candidates().length));
    }
  };
  ctx.hydrateMediaImages(document.getElementById("messageExistingTargetList")).catch(handleError);
  targetController = createMessageTargetCandidateController({
    wrapId: "messageCandidateTargetBlock",
    listId: "messageCandidateTargetList",
    refreshId: "messageTargetRefresh",
    searchId: "messageTargetFilterSearch",
    fetchPromptId: "messageTargetFetchPrompt",
    inputName: "messageCandidateTarget",
    prefix: "messageCandidateTarget",
    inputType: "radio",
    multiple: false,
    useSelectionState: true,
    showSources: false,
    searchMode: "dom",
    platformId: () => document.getElementById("messageTargetPlatform").value,
    targetKind: () => document.getElementById("messageTargetKind").value,
    setStatus: setMessageTargetFilterStatus,
    renderCandidate: (target, index, checked) => messageTargetFilterChoiceHtml(target, index, "messageCandidateTarget", checked),
    onRender: applyMessageCandidateTargetSearch,
    handleError,
  });
  const refreshKinds = async () => {
    const platformId = document.getElementById("messageTargetPlatform").value;
    const platform = platforms.find(item => item.platformId === platformId);
    const kinds = platform && platform.supportedTypes && platform.supportedTypes.length
      ? platform.supportedTypes
      : ["GROUP", "USER", "CHANNEL", "OTHER"];
    document.getElementById("messageTargetKind").innerHTML = kinds.map(value => `<option value="${attr(value)}">${esc(label(value))}</option>`).join("");
    await targetController.showCachedOrPrompt();
  };
  document.getElementById("messageTargetPlatform").onchange = () => refreshKinds().then(() => {
    return null;
  }).catch(handleError);
  document.getElementById("messageTargetKind").onchange = () => targetController.showCachedOrPrompt().catch(handleError);
  document.getElementById("messageTargetRefresh").onclick = () => targetController.refresh(targetController.mode() !== "prompt").catch(handleError);
  refreshKinds().then(refreshMode).catch(handleError);
  return targetController;
}

function applyMessageTargetFilterPickerSearch() {
  const keyword = document.getElementById("messageTargetFilterSearch")?.value || "";
  applyTargetChoiceSearch("#messageExistingTargetList", keyword);
  applyMessageCandidateTargetSearch();
}

function applyMessageCandidateTargetSearch() {
  const keyword = document.getElementById("messageTargetFilterSearch")?.value || "";
  applyTargetChoiceSearch("#messageCandidateTargetList", keyword);
}

function messageTargetFilterChoiceHtml(target, index, inputName, checked = false) {
  return messageTargetChoiceHtml(target, index, {
    inputName,
    prefix: inputName,
    inputType: "radio",
    checked,
    showSources: false,
  });
}

function selectedMessageTargetFilterMode() {
  const input = document.querySelector(`input[name="messageTargetFilterMode"]:checked`);
  return input ? input.value : "candidate";
}

function collectMessageTargetFilterCandidate(targetController, existingTargets) {
  if (selectedMessageTargetFilterMode() === "existing") {
    const input = document.querySelector(`input[name="messageExistingTarget"]:checked`);
    return input ? existingTargets[Number(input.dataset.index)] || null : null;
  }
  return targetController?.selectedTargets()[0] || null;
}

function applyMessageTargetFilter(kind, target) {
  const prefix = kind === "incoming" ? "incoming" : "delivery";
  const platform = pageQuery(`#${prefix}FilterPlatform`);
  const targetKind = pageQuery(`#${prefix}FilterTargetKind`);
  const targetId = pageQuery(`#${prefix}FilterTargetId`);
  if (platform) platform.value = target.platformId || "";
  if (targetKind) targetKind.value = target.targetKind || "";
  if (targetId) targetId.value = target.externalId || "";
}

function setMessageTargetFilterStatus(text) {
  const node = document.getElementById("messageTargetStatus");
  if (node) node.textContent = text ? `· ${text}` : "";
}

function messageTargetFilterStatusText(total) {
  return `已加载 ${total} 个目标`;
}

function incomingFilterObjectActive(filters) {
  return Object.entries(DEFAULT_INCOMING_FILTERS).some(([key, value]) => {
    if (key === "limit") return String(filters[key] || String(INCOMING_LIMIT)) !== String(value);
    if (typeof value === "boolean") return Boolean(filters[key]) !== value;
    return Boolean(filters[key]);
  });
}

async function refreshIncomingMessages(button, options = {}) {
  if (state.page !== "messages") return false;
  if (options.readControls !== false) readIncomingFilterControls();
  const filters = incomingFilters();
  return refreshMessageRows("incoming", button, "/incoming-messages" + query({
    recordPolicy: filters.recordPolicy,
    intent: filters.intent,
    platformId: filters.platformId,
    targetKind: filters.targetKind,
    targetId: filters.targetId,
    senderId: filters.senderId,
    sourcePlugin: filters.sourcePlugin,
    traceId: filters.traceId,
    result: filters.result,
    stage: filters.stage,
    commandPath: filters.commandPath,
    q: filters.q,
    limit: filters.limit,
    includeTrace: filters.includeTrace ? "true" : "",
  }));
}

async function refreshDeliveries(button, options = {}) {
  if (state.page !== "messages") return false;
  if (options.readControls !== false) readDeliveryFilterControls();
  const filters = deliveryFilters();
  return refreshMessageRows("outbound", button, "/deliveries" + query({
    status: filters.status,
    platformId: filters.platformId,
    targetKind: filters.targetKind,
    targetId: filters.targetId,
    messageKind: filters.messageKind,
    messageImportance: filters.messageImportance,
    messageVisibility: filters.messageVisibility,
    messageRecordPolicy: filters.messageRecordPolicy,
    sinkRouteId: filters.sinkRouteId,
    sinkAccountId: filters.sinkAccountId,
    result: filters.result,
    q: filters.q,
    limit: filters.limit,
    includeInternal: filters.includeInternal ? "true" : "",
  }));
}

async function refreshMessageRows(tab, button, url) {
  const incoming = tab === "incoming";
  const loadingKey = incoming ? "incomingLoading" : "deliveriesLoading";
  const rowsKey = incoming ? "incomingRows" : "deliveryRows";
  const cacheKey = incoming ? "incomingMessages" : "deliveries";
  const table = pageQuery(incoming ? "#incomingMessagesTable" : "#deliveriesTable");
  if (!table?.isConnected || state.page !== "messages") return false;

  requestsByTab[tab]?.abort();
  const request = new AbortController();
  requestsByTab[tab] = request;
  state[loadingKey] = true;
  renderMessageStatus();
  try {
    return await withButtonLoading(button, "加载中...", async () => {
      const rows = (await api(url, { signal: request.signal })) || [];
      if (request.signal.aborted || !table.isConnected || state.page !== "messages") return false;
      const needsRender = !table.firstElementChild || JSON.stringify(rows) !== JSON.stringify(state[rowsKey]);
      state[rowsKey] = rows;
      state.cache[cacheKey] = rows;
      if (needsRender) {
        if (incoming) renderIncomingMessages();
        else renderDeliveries();
      }
      return true;
    });
  } catch (error) {
    if (request.signal.aborted) return false;
    throw error;
  } finally {
    if (requestsByTab[tab] === request) {
      requestsByTab[tab] = null;
      state[loadingKey] = false;
      if (table.isConnected && state.page === "messages") {
        renderMessageStatus();
        if (incoming) updateIncomingFilterButtons();
        else updateDeliveryFilterButtons();
      }
    }
  }
}

function renderDeliveries() {
  const target = pageQuery("#deliveriesTable");
  if (!target) return;
  const rows = state.deliveryRows || [];
  renderDeliverySummary(rows);
  updateDeliveryFilterButtons();
  if (rows.length === 0) {
    target.innerHTML = `<div class="empty message-empty">暂无出站投递记录</div>`;
    return;
  }
  const columns = [
    { title: "出站内容", render: row => messageCell(row) },
    { title: "发送目标", render: row => targetCell(row) },
    { title: "出站策略", render: row => messagePolicyCell(row) },
    { title: "投递状态", render: row => deliveryStatusCell(row) },
    { title: "路由与回执", render: row => routeReceiptCell(row) },
    { title: "时间", render: row => deliveryTimeCell(row) },
    { title: "操作", render: row => deliveryActions(row) },
  ];
  target.innerHTML = `<div class="table-wrap messages-table-wrap"><table class="messages-table"><thead><tr>${
    columns.map(col => `<th>${esc(col.title)}</th>`).join("")
  }</tr></thead><tbody>${
    rows.map(row => {
      const rowCls = row.status === "FAILED"
        ? "ops-row-bad"
        : (row.status === "SEND_UNKNOWN" || row.status === "PARTIALLY_SENT" ? "ops-row-warn" : "");
      return `<tr data-status="${attr(row.status || "")}"${rowCls ? ` class="${rowCls}"` : ""}>${
        columns.map(col => `<td>${col.render(row)}</td>`).join("")
      }</tr>`;
    }).join("")
  }</tbody></table></div>`;
}

function deliveryActions(row) {
  const actions = [`<button type="button" class="message-action-button" data-action="delivery-detail" data-id="${attr(row.id)}">详情</button>`];
  if (row.status === "SEND_UNKNOWN" || row.status === "FAILED") {
    actions.push(`<button type="button" class="message-action-button resend" data-action="delivery-resend" data-id="${attr(row.id)}">补发</button>`);
  }
  return `<div class="message-row-actions">${actions.join("")}</div>`;
}

function renderIncomingMessages() {
  const target = pageQuery("#incomingMessagesTable");
  if (!target) return;
  const rows = state.incomingRows || [];
  renderIncomingSummary(rows);
  updateIncomingFilterButtons();
  if (rows.length === 0) {
    target.innerHTML = `<div class="empty message-empty">暂无入站审计记录</div>`;
    return;
  }
  const columns = [
    { title: "入站内容", render: row => incomingMessageCell(row) },
    { title: "入口位置", render: row => incomingEndpointCell(row) },
    { title: "审计策略", render: row => incomingPolicyCell(row) },
    { title: "处理结果", render: row => incomingProcessingCell(row) },
    { title: "时间", render: row => incomingTimeCell(row) },
    { title: "操作", render: row => `<div class="message-row-actions"><button type="button" class="message-action-button" data-action="incoming-detail" data-id="${attr(row.traceId)}">详情</button></div>` },
  ];
  target.innerHTML = `<div class="table-wrap messages-table-wrap"><table class="messages-table incoming-messages-table"><thead><tr>${
    columns.map(col => `<th>${esc(col.title)}</th>`).join("")
  }</tr></thead><tbody>${
    rows.map(row => {
      const failed = hasIncomingFailure(row);
      return `<tr data-failed="${failed ? "true" : "false"}"${failed ? ' class="ops-row-bad"' : ""}>${
        columns.map(col => `<td>${col.render(row)}</td>`).join("")
      }</tr>`;
    }).join("")
  }</tbody></table></div>`;
}

function messageCell(row) {
  const title = compactValue(row.messagePreview || "无文本内容", 76);
  return `
    <div class="message-preview-cell">
      <span class="message-preview-meta">
        ${messageMetaTag(row.messageKind || "NORMAL", "")}
      </span>
      <span class="primary-line message-preview-title">${esc(title)}</span>
      <span class="sub-line">${esc(messageSubLine(row))}</span>
    </div>`;
}

function messageSubLine(row) {
  const parts = [];
  if (row.sourcePlugin) parts.push(`插件 ${compactValue(row.sourcePlugin, 22)}`);
  if (row.sourceUpdateKey) parts.push(`来源 ${compactValue(row.sourceUpdateKey, 34)}`);
  if (row.renderVariant) parts.push(`渲染 ${row.renderVariant}`);
  parts.push(`消息 ${compactValue(row.messageId, 28)}`);
  if (row.replyToMessageId) parts.push(`回复 ${compactValue(row.replyToMessageId, 22)}`);
  if (row.correlationId) parts.push(`关联 ${compactValue(row.correlationId, 24)}`);
  return parts.join(" · ");
}

function incomingMessageCell(row) {
  const title = compactValue(row.textPreview || row.segmentSummary || "无文本内容", 92);
  const parts = [];
  if (row.segmentSummary && row.segmentSummary !== row.textPreview) parts.push(row.segmentSummary);
  parts.push(`trace ${compactValue(row.traceId, 32)}`);
  if (row.platformMessageId) parts.push(`平台消息 ${compactValue(row.platformMessageId, 24)}`);
  if (row.replyToMessageId) parts.push(`回复 ${compactValue(row.replyToMessageId, 22)}`);
  if (row.sourceEventId) parts.push(`事件 ${compactValue(row.sourceEventId, 30)}`);
  return `
    <div class="message-preview-cell">
      <span class="message-preview-meta">
        ${messageMetaTag(row.intent, "")}
      </span>
      <span class="primary-line message-preview-title">${esc(title)}</span>
      <span class="sub-line mono">${esc(parts.join(" · "))}</span>
    </div>`;
}

function targetCell(row) {
  const name = row.targetName || row.targetId;
  const title = `${label(row.targetKind)} ${name}`;
  const suffix = targetSubLine(row);
  return `
    <div class="message-target-cell">
      <span class="message-target-title">${platformTag(row.platformId, row.platformId)}<span class="primary-line">${esc(title)}</span></span>
      <span class="sub-line">${esc(suffix || "-")}</span>
    </div>`;
}

function incomingEndpointCell(row) {
  const targetTitle = `${label(row.targetKind)} ${row.targetId}`;
  const parts = [];
  if (row.senderId) parts.push(`发送者 ${compactValue(row.senderId, 24)}`);
  if (row.botAccountId) parts.push(`Bot ${compactValue(row.botAccountId, 22)}`);
  if (row.sourcePlugin) parts.push(`插件 ${row.sourcePlugin}`);
  return `
    <div class="message-target-cell">
      <span class="message-target-title">${platformTag(row.platformId, row.platformId)}<span class="primary-line">${esc(targetTitle)}</span></span>
      <span class="sub-line">${esc(parts.join(" · ") || "-")}</span>
    </div>`;
}

function messagePolicyCell(row) {
  const tags = [
    row.messageImportance && row.messageImportance !== "NORMAL" ? messageMetaTag(row.messageImportance, "") : "",
    row.messageVisibility && row.messageVisibility !== "DEFAULT" ? messageMetaTag(row.messageVisibility, "") : "",
    row.messageRecordPolicy && row.messageRecordPolicy !== "DURABLE" ? messageMetaTag(row.messageRecordPolicy, "") : "",
  ].filter(Boolean).join("");
  const expires = row.messageRecordPolicy === "TRANSIENT" && row.transientExpiresAtEpochSeconds
    ? `<span class="sub-line">保留至 ${fmtTime(row.transientExpiresAtEpochSeconds)}</span>`
    : `<span class="sub-line">${row.messageRecordPolicy === "DURABLE" ? "持久记录" : "-"}</span>`;
  return `<div class="message-policy-cell">${tags || messageMetaTag("DEFAULT", "")}${expires}</div>`;
}

function hasIncomingFailure(row) {
  return Number(row.failedProcessingCount || 0) > 0 || row.lastProcessingResult === "FAILED";
}

function incomingPolicyCell(row) {
  const tags = [
    messageMetaTag(row.recordPolicy, ""),
    hasIncomingFailure(row) ? messageMetaTag("FAILED", "") : "",
  ].filter(Boolean).join("");
  const expires = row.expiresAtEpochSeconds
    ? `保留至 ${fmtTime(row.expiresAtEpochSeconds)}`
    : (row.recordPolicy === "AUDIT" ? "长期审计" : "-");
  return `<div class="message-policy-cell">${tags}<span class="sub-line">${esc(expires)}</span></div>`;
}

function incomingProcessingCell(row) {
  const result = row.lastProcessingResult || (row.processingCount > 0 ? "MATCHED" : "IGNORED");
  const error = row.failedProcessingCount > 0 ? `<span class="message-result bad">失败 ${Number(row.failedProcessingCount || 0)} 条</span>` : "";
  return `
    <div class="message-status-cell">
      <div class="message-status-line">${pill(result)}<span class="message-attempts">${Number(row.processingCount || 0)}</span></div>
      <span class="sub-line">处理记录 ${Number(row.processingCount || 0)} 条</span>
      ${error}
    </div>`;
}

function incomingTimeCell(row) {
  const parts = [];
  if (row.messageTimestampEpochSeconds) parts.push(`消息 ${fmtTime(row.messageTimestampEpochSeconds)}`);
  if (row.createdAtEpochSeconds && row.createdAtEpochSeconds !== row.receivedAtEpochSeconds) parts.push(`记录 ${fmtTime(row.createdAtEpochSeconds)}`);
  return `<span class="primary-line message-time">${esc(fmtTime(row.receivedAtEpochSeconds))}</span><span class="sub-line">${esc(parts.join(" · ") || "-")}</span>`;
}

function messageMetaTag(value, normalValue) {
  if (!value) return "";
  const cls = value === normalValue ? "" : ` ${messageMetaClass(value)}`;
  return `<span class="message-meta-tag${cls}">${esc(label(value))}</span>`;
}

function messageMetaClass(value) {
  if (["HIGH", "FAILED", "HIDDEN", "REJECTED"].includes(value)) return "bad";
  if (["LOW", "INTERNAL", "TRANSIENT", "TRACE", "PROGRESS", "LINK_RESULT", "INTERACTION_REPLY", "IGNORED", "PLAIN_TEXT", "NON_TEXT"].includes(value)) return "soft";
  if (["COMMAND", "LINK_TEXT", "AUDIT", "SOURCE_UPDATE", "COMMAND_RESULT", "SYSTEM_NOTIFICATION", "MANUAL", "SUCCEEDED", "MATCHED"].includes(value)) return "info";
  return "";
}

function deliveryStatusCell(row) {
  return `
    <div class="message-status-cell">
      <div class="message-status-line">${pill(row.status)}<span class="message-attempts">${Number(row.attempts || 0)}</span></div>
      <span class="sub-line">${esc(statusHint(row))}</span>
      ${row.lastError ? `<span class="message-result bad">${esc(compactValue(row.lastError, 96))}</span>` : ""}
    </div>`;
}

function routeReceiptCell(row) {
  const route = row.sinkRouteId ? `路由 ${compactValue(row.sinkRouteId, 28)}`
    : row.sinkAccountId ? `账号 ${compactValue(row.sinkAccountId, 28)}`
      : row.targetAccountId ? `目标账号 ${compactValue(row.targetAccountId, 28)}`
        : "未绑定发送路由";
  const parts = [];
  if (row.sinkMessageId) parts.push(`回执 ${compactValue(row.sinkMessageId, 32)}`);
  if (row.sinkRouteId && row.sinkAccountId) parts.push(`账号 ${compactValue(row.sinkAccountId, 24)}`);
  if (!row.sinkMessageId) parts.push(resultText(row));
  return cell(route, parts.join(" · ") || "无平台回执");
}

function deliveryTimeCell(row) {
  const parts = [];
  if (row.createdAtEpochSeconds && row.createdAtEpochSeconds !== row.updatedAtEpochSeconds) {
    parts.push(`创建 ${fmtTime(row.createdAtEpochSeconds)}`);
  }
  if (row.nextAttemptAtEpochSeconds) parts.push(`下次 ${fmtTime(row.nextAttemptAtEpochSeconds)}`);
  if (row.lockedUntilEpochSeconds) parts.push(`锁定 ${fmtTime(row.lockedUntilEpochSeconds)}`);
  return `<span class="primary-line message-time">${esc(fmtTime(row.updatedAtEpochSeconds))}</span><span class="sub-line">${esc(parts.join(" · ") || "-")}</span>`;
}

function targetSubLine(row) {
  const parts = [];
  if (row.targetName && row.targetName !== row.targetId) parts.push(`ID ${compactValue(row.targetId, 24)}`);
  if (row.targetScopeId) parts.push(`作用域 ${compactValue(row.targetScopeId, 24)}`);
  if (row.targetThreadId) parts.push(`线程 ${compactValue(row.targetThreadId, 24)}`);
  if (row.targetAccountId) parts.push(`目标账号 ${compactValue(row.targetAccountId, 24)}`);
  return parts.join(" · ");
}

function statusHint(row) {
  if (row.status === "FAILED") return row.lastError ? "有失败原因" : "无失败详情";
  if (row.status === "SENT") return row.sinkMessageId ? "已有平台回执" : "已完成";
  if (row.status === "SEND_UNKNOWN") return row.lastError ? "发送结果待确认" : "发送状态未知";
  if (row.status === "PARTIALLY_SENT") return row.lastError ? "部分成功，有失败原因" : "部分成功";
  if (row.status === "SENDING") return row.lockedUntilEpochSeconds ? `锁定至 ${fmtTime(row.lockedUntilEpochSeconds)}` : "正在发送";
  if (row.status === "PENDING") return row.nextAttemptAtEpochSeconds ? `下次 ${fmtTime(row.nextAttemptAtEpochSeconds)}` : "等待调度";
  return "-";
}

function resultText(row) {
  if (row.status === "FAILED") return row.lastError || "投递失败";
  if (row.status === "SENT") return row.sinkMessageId ? `回执：${row.sinkMessageId}` : "已发送";
  if (row.status === "SEND_UNKNOWN") return row.lastError || "平台响应超时或无响应，发送状态未知，未自动重试";
  if (row.status === "PARTIALLY_SENT") return row.lastError || "部分消息已发送，后续不再重试";
  if (row.status === "SENDING") return row.lockedUntilEpochSeconds ? `发送锁定至 ${fmtTime(row.lockedUntilEpochSeconds)}` : "发送中";
  if (row.status === "PENDING") return row.nextAttemptAtEpochSeconds ? `等待下次尝试：${fmtTime(row.nextAttemptAtEpochSeconds)}` : "等待投递队列调度";
  return "-";
}

function compactValue(value, maxLength) {
  const text = String(value || "").replace(/\s+/g, " ").trim();
  return text.length > maxLength ? text.slice(0, maxLength - 1) + "..." : text;
}

function opsMetricPill(labelText, value, tone = "") {
  return `<span class="ops-metric-pill${tone ? ` tone-${attr(tone)}` : ""}"><span>${esc(labelText)}</span><b>${esc(value)}</b></span>`;
}

function renderDeliverySummary(rows) {
  const summary = pageQuery("#deliveryFilterSummary");
  if (!summary) return;
  const counts = (rows || []).reduce((acc, row) => {
    acc[row.status] = (acc[row.status] || 0) + 1;
    return acc;
  }, {});
  const sent = counts.SENT || 0;
  const failed = counts.FAILED || 0;
  const unknown = counts.SEND_UNKNOWN || 0;
  const pending = counts.PENDING || 0;
  const sending = counts.SENDING || 0;
  const partial = counts.PARTIALLY_SENT || 0;
  const internal = rows.filter(row => row.messageVisibility === "INTERNAL" || row.messageRecordPolicy === "TRANSIENT").length;
  summary.textContent = `显示 ${rows.length} 条 · 失败 ${failed} · 未知 ${unknown} · 部分 ${partial} · 等待 ${pending} · 发送中 ${sending} · 内部/临时 ${internal}`;
  const strip = pageQuery("#deliveryMetricStrip");
  if (strip) {
    strip.innerHTML = [
      opsMetricPill("共显示", rows.length, "neutral"),
      opsMetricPill("已发送", sent, sent ? "ok" : ""),
      opsMetricPill("失败", failed, failed ? "bad" : ""),
      (unknown || partial) ? opsMetricPill("未知/部分", unknown + partial, "warn") : "",
      (pending || sending) ? opsMetricPill("队列中", pending + sending, "info") : "",
      internal ? opsMetricPill("内部/临时", internal, "") : "",
    ].filter(Boolean).join("");
  }
}

function renderIncomingSummary(rows) {
  const summary = pageQuery("#incomingFilterSummary");
  if (!summary) return;
  const audit = rows.filter(row => row.recordPolicy === "AUDIT").length;
  const trace = rows.filter(row => row.recordPolicy === "TRACE").length;
  const failed = rows.filter(hasIncomingFailure).length;
  const command = rows.filter(row => row.intent === "COMMAND").length;
  const link = rows.filter(row => row.intent === "LINK_TEXT").length;
  summary.textContent = `显示 ${rows.length} 条 · 审计 ${audit} · 追踪 ${trace} · 异常 ${failed} · 命令 ${command} · 链接 ${link}`;
  const strip = pageQuery("#incomingMetricStrip");
  if (strip) {
    strip.innerHTML = [
      opsMetricPill("共显示", rows.length, "neutral"),
      opsMetricPill("审计", audit, "info"),
      trace ? opsMetricPill("追踪", trace, "") : "",
      opsMetricPill("异常", failed, failed ? "bad" : ""),
      command ? opsMetricPill("命令", command, "ok") : "",
      link ? opsMetricPill("链接", link, "") : "",
    ].filter(Boolean).join("");
  }
}

function countActiveAdvFilters(scope) {
  const panel = pageQuery(scope === "incoming" ? "#incomingAdvPanel" : "#deliveryAdvPanel");
  if (!panel) return 0;
  const defaults = scope === "incoming" ? DEFAULT_INCOMING_FILTERS : DEFAULT_DELIVERY_FILTERS;
  const attrKey = scope === "incoming" ? "incomingFilter" : "deliveryFilter";
  let active = 0;
  panel.querySelectorAll(`[data-${scope === "incoming" ? "incoming" : "delivery"}-filter]`).forEach(control => {
    const key = control.dataset[attrKey];
    if (!key) return;
    if (control.type === "checkbox") {
      if (Boolean(control.checked) !== Boolean(defaults[key])) active += 1;
    } else if (key === "limit") {
      if (String(control.value || "") !== String(defaults[key])) active += 1;
    } else if (String(control.value || "").trim()) {
      active += 1;
    }
  });
  return active;
}

function updateDeliveryFilterButtons() {
  const clearButton = pageQuery(".delivery-clear-filter-button");
  if (clearButton) clearButton.disabled = !deliveryFilterActiveFromControls();
  const badge = pageQuery("#deliveryAdvBadge");
  if (badge) {
    const count = countActiveAdvFilters("outbound");
    badge.textContent = String(count);
    badge.hidden = count === 0;
  }
}

function updateIncomingFilterButtons() {
  const clearButton = pageQuery(".incoming-clear-filter-button");
  if (clearButton) clearButton.disabled = !incomingFilterActiveFromControls();
  const badge = pageQuery("#incomingAdvBadge");
  if (badge) {
    const count = countActiveAdvFilters("incoming");
    badge.textContent = String(count);
    badge.hidden = count === 0;
  }
}

function renderMessageStatus() {
  const target = pageQuery("#messagePageStatus");
  if (!target) return;
  const incoming = activeMessageTab() === "incoming";
  const records = incoming ? state.incomingRows : state.deliveryRows;
  const failures = (records || []).filter(incoming ? hasIncomingFailure : row => row.status === "FAILED").length;
  const loading = incoming ? state.incomingLoading : state.deliveriesLoading;
  const stat = pageQuery("#messageIslandStat");
  stat.querySelector("b").textContent = loading ? "读取中" : `${records?.length || 0} 条`;
  stat.lastElementChild.textContent = (incoming ? "入站" : "出站") + (failures ? ` · ${failures} 失败` : "");
  stat.querySelector(".live-pulse-dot").classList.toggle("tone-warn", failures > 0);
  pageQuery("#messageIslandBar").style.width = records?.length ? `${100 * (records.length - failures) / records.length}%` : "0%";
  renderMessageTabCounts();
  if (incoming) {
    const rows = state.incomingRows || [];
    const latest = rows[0];
    target.innerHTML = `
      ${state.incomingLoading ? '<span class="loading-spinner" aria-hidden="true"></span>' : ""}
      <span class="pill ${state.incomingLoading ? "warn" : "info"}">${state.incomingLoading ? "正在读取" : `入站 ${rows.length} 条`}</span>
      <span>${latest ? `最新接收 ${fmtTime(latest.receivedAtEpochSeconds)}` : "暂无入站审计"}</span>`;
    return;
  }
  const rows = state.deliveryRows || [];
  const latest = rows[0];
  target.innerHTML = `
    ${state.deliveriesLoading ? '<span class="loading-spinner" aria-hidden="true"></span>' : ""}
    <span class="pill ${state.deliveriesLoading ? "warn" : "info"}">${state.deliveriesLoading ? "正在读取" : `出站 ${rows.length} 条`}</span>
    <span>${latest ? `最新更新 ${fmtTime(latest.updatedAtEpochSeconds)}` : "暂无记录"}</span>`;
}

function renderMessageTabCounts() {
  const outboundCount = pageQuery('[data-message-tab-count="outbound"]');
  const incomingCount = pageQuery('[data-message-tab-count="incoming"]');
  if (outboundCount) {
    outboundCount.textContent = state.deliveriesLoading ? "..." : (Array.isArray(state.deliveryRows) ? String(state.deliveryRows.length) : "-");
  }
  if (incomingCount) {
    incomingCount.textContent = state.incomingLoading ? "..." : (Array.isArray(state.incomingRows) ? String(state.incomingRows.length) : "-");
  }
}

function scheduleMessageAutoRefresh() {
  stopMessageAutoRefresh();
  const settings = messageAutoRefreshSettings();
  if (!settings.enabled) return;
  messageAutoRefreshTimer = window.setInterval(() => {
    runMessageAutoRefresh().catch(handleError);
  }, settings.intervalSeconds * 1000);
}

function stopMessageAutoRefresh() {
  if (messageAutoRefreshTimer !== null) {
    window.clearInterval(messageAutoRefreshTimer);
    messageAutoRefreshTimer = null;
  }
}

async function runMessageAutoRefresh() {
  const settings = messageAutoRefreshSettings();
  if (!settings.enabled || document.hidden || state.page !== "messages" || !pageRoot()?.isConnected) return;
  if (document.getElementById("modalBackdrop")?.hidden === false) return;
  if (activeMessageTab() === "incoming") {
    if (!state.incomingLoading) await refreshIncomingMessages(null, { readControls: false });
  } else if (!state.deliveriesLoading) {
    await refreshDeliveries(null, { readControls: false });
  }
}

async function openDeliveryDetail(id, button) {
  const fallback = (state.deliveryRows || []).find(item => String(item.id) === String(id));
  if (!fallback) throw new Error("出站投递记录不存在");
  await withButtonLoading(button, "读取中...", async () => {
    const detail = await api(`/deliveries/${encodeURIComponent(id)}`);
    const row = detail.delivery || fallback;
    openModal("出站投递详情", renderDeliveryDetail(row, detail.message), null, {
      size: "wide",
      cancelText: "关闭",
    });
  });
}

async function resendDelivery(id, button) {
  const fallback = (state.deliveryRows || []).find(item => String(item.id) === String(id));
  if (!fallback) throw new Error("出站投递记录不存在");
  const detail = await withButtonLoading(button, "读取中...", async () => api(`/deliveries/${encodeURIComponent(id)}`));
  const row = detail.delivery || fallback;
  if (!detail.message) throw new Error("原始消息已被清理，无法补发");
  const confirmed = await confirmDanger("补发消息", "补发会创建新的手动出站记录。如果原消息其实已经送达，可能会造成重复推送。", {
    confirmText: "确认补发",
  });
  if (!confirmed) return;
  await withButtonLoading(button, "补发中...", async () => {
    const response = await api("/message-forwards", {
      method: "POST",
      body: JSON.stringify({
        targets: [{
          platformId: row.platformId,
          targetKind: row.targetKind,
          externalId: row.targetId,
          scopeId: row.targetScopeId || null,
          threadId: row.targetThreadId || null,
          accountId: row.targetAccountId || null,
        }],
        batches: Array.isArray(detail.message.batches) ? detail.message.batches : [],
      }),
    });
    notify(`已创建补发记录：${response.newDeliveryCount || 0} 条`, false);
    closeModal?.();
    await refreshDeliveries(null, { readControls: false });
  });
}

async function openIncomingDetail(traceId, button) {
  const fallback = (state.incomingRows || []).find(item => String(item.traceId) === String(traceId));
  if (!fallback) throw new Error("入站审计记录不存在");
  await withButtonLoading(button, "读取中...", async () => {
    const detail = await api(`/incoming-messages/${encodeURIComponent(traceId)}`);
    const row = detail.message || fallback;
    openModal("入站审计详情", renderIncomingDetail(row, detail.processing || [], detail.outboundDeliveries || []), null, {
      size: "wide",
      cancelText: "关闭",
    });
  });
}

function opsCopyChipHtml(kindLabel, value, copyLabel) {
  const text = String(value || "").trim();
  return `<button type="button" class="at-copy-chip" data-action="copy-ops-value" data-copy-value="${attr(text)}" data-copy-label="${attr(copyLabel || `已复制 ${kindLabel}`)}" title="${attr(text ? `点击复制 ${kindLabel}：${text}` : `暂无 ${kindLabel}`)}"${text ? "" : " disabled"}>
    <span class="at-copy-chip-kind">${esc(kindLabel)}</span>
    <span class="mono">${esc(text || "-")}</span>
    <span class="at-copy-chip-ico" aria-hidden="true">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
    </span>
  </button>`;
}

function renderDeliveryDetail(row, message) {
  const titleText = compactValue(row.messagePreview || "无文本内容", 96);
  const targetTitle = `${label(row.targetKind)} ${row.targetName || row.targetId || "-"}`;
  const rawJson = prettyJson(message, "未找到原始消息，可能已被历史清理任务移除。");
  return `
    <div class="delivery-detail">
      <div class="ops-detail-hero${row.status === "FAILED" ? " is-bad" : ""}">
        <div class="ops-detail-hero-top">
          <div class="ops-detail-hero-title">
            ${messageMetaTag(row.messageKind || "NORMAL", "")}
            <strong title="${attr(row.messagePreview || "")}">${esc(titleText)}</strong>
          </div>
          <div class="ops-detail-hero-status">
            ${pill(row.status)}
            <span class="ops-detail-attempts">尝试 ${Number(row.attempts || 0)} 次</span>
          </div>
        </div>
        <div class="ops-detail-hero-meta">
          ${platformTag(row.platformId, row.platformId)}
          <span class="ops-detail-hero-target">${esc(targetTitle)}</span>
          ${opsCopyChipHtml("消息 ID", row.messageId, `已复制消息 ID：${row.messageId || ""}`)}
          ${row.sinkMessageId ? opsCopyChipHtml("回执", row.sinkMessageId, `已复制回执：${row.sinkMessageId}`) : ""}
        </div>
      </div>
      <div class="plugin-detail-section">
        <h3>消息与策略</h3>
        <div class="plugin-detail-grid">
          ${detailItem("记录 ID", row.id)}
          ${detailItem("状态", label(row.status))}
          ${detailItem("消息类型", row.messageKind ? label(row.messageKind) : "-")}
          ${detailItem("重要度", row.messageImportance ? label(row.messageImportance) : "-")}
          ${detailItem("可见性", row.messageVisibility ? label(row.messageVisibility) : "-")}
          ${detailItem("记录策略", row.messageRecordPolicy ? label(row.messageRecordPolicy) : "-")}
          ${detailItem("来源插件", row.sourcePlugin || "-", true)}
          ${detailItem("渲染类型", row.renderVariant || "-")}
          ${detailItem("来源动态", row.sourceUpdateKey || "-", true)}
          ${detailItem("回复消息", row.replyToMessageId || "-", true)}
          ${detailItem("关联 ID", row.correlationId || "-", true)}
          ${detailItem("临时过期", row.transientExpiresAtEpochSeconds ? fmtTime(row.transientExpiresAtEpochSeconds) : "-")}
        </div>
      </div>
      <div class="plugin-detail-section">
        <h3>目标与路由</h3>
        <div class="plugin-detail-grid">
          ${detailItem("目标平台", row.platformId)}
          ${detailItem("目标类型", label(row.targetKind))}
          ${detailItem("目标名称", row.targetName || "-")}
          ${detailItem("目标 ID", row.targetId, true)}
          ${detailItem("发送路由", row.sinkRouteId || "-", true)}
          ${detailItem("发送账号", row.sinkAccountId || "-", true)}
          ${detailItem("目标作用域", row.targetScopeId || "-", true)}
          ${detailItem("目标线程", row.targetThreadId || "-", true)}
          ${detailItem("优先账号", row.targetAccountId || "-", true)}
          ${detailItem("目标地址", String(row.targetKey || "").replace(/\u001F/g, " / "), true)}
        </div>
      </div>
      <div class="plugin-detail-section">
        <h3>时间与调度</h3>
        <div class="plugin-detail-grid">
          ${detailItem("创建时间", fmtTime(row.createdAtEpochSeconds))}
          ${detailItem("更新时间", fmtTime(row.updatedAtEpochSeconds))}
          ${detailItem("下次尝试", row.nextAttemptAtEpochSeconds ? fmtTime(row.nextAttemptAtEpochSeconds) : "-")}
          ${detailItem("锁定至", row.lockedUntilEpochSeconds ? fmtTime(row.lockedUntilEpochSeconds) : "-")}
        </div>
      </div>
      <div class="plugin-detail-section">
        <div class="ops-section-head">
          <h3>错误信息</h3>
          ${row.lastError ? `<button type="button" class="ops-inline-copy-btn" data-action="copy-ops-value" data-copy-value="${attr(row.lastError)}" data-copy-label="错误信息已复制">复制错误</button>` : ""}
        </div>
        <pre class="delivery-error-text${row.lastError ? " has-error" : ""}">${esc(row.lastError || "无错误信息")}</pre>
      </div>
      <div class="plugin-detail-section">
        <div class="ops-section-head">
          <h3>原始消息</h3>
          ${message ? `<button type="button" class="ops-inline-copy-btn" data-action="copy-ops-value" data-copy-value="${attr(rawJson)}" data-copy-label="原始消息 JSON 已复制">复制 JSON</button>` : ""}
        </div>
        <pre class="delivery-json-text">${esc(rawJson)}</pre>
      </div>
    </div>`;
}

function renderIncomingDetail(row, processing, outboundDeliveries) {
  const titleText = compactValue(row.textPreview || row.segmentSummary || "无文本内容", 96);
  const endpointTitle = `${label(row.targetKind)} ${row.targetId || "-"}`;
  const failed = hasIncomingFailure(row);
  const result = row.lastProcessingResult || (row.processingCount > 0 ? "MATCHED" : "IGNORED");
  return `
    <div class="delivery-detail incoming-detail">
      <div class="ops-detail-hero${failed ? " is-bad" : ""}">
        <div class="ops-detail-hero-top">
          <div class="ops-detail-hero-title">
            ${messageMetaTag(row.intent, "")}
            ${messageMetaTag(row.recordPolicy, "")}
            <strong title="${attr(row.textPreview || "")}">${esc(titleText)}</strong>
          </div>
          <div class="ops-detail-hero-status">
            ${pill(result)}
            <span class="ops-detail-attempts">处理 ${Number(row.processingCount || 0)} 条</span>
          </div>
        </div>
        <div class="ops-detail-hero-meta">
          ${platformTag(row.platformId, row.platformId)}
          <span class="ops-detail-hero-target">${esc(endpointTitle)}</span>
          ${opsCopyChipHtml("Trace", row.traceId, `已复制 Trace ID：${row.traceId || ""}`)}
          ${row.senderId ? opsCopyChipHtml("发送者", row.senderId, `已复制发送者 ID：${row.senderId}`) : ""}
        </div>
      </div>
      <div class="plugin-detail-section">
        <h3>入站标识与来源</h3>
        <div class="plugin-detail-grid">
          ${detailItem("来源插件", row.sourcePlugin || "-", true)}
          ${detailItem("平台", row.platformId)}
          ${detailItem("Bot 账号", row.botAccountId || "-", true)}
          ${detailItem("目标类型", label(row.targetKind))}
          ${detailItem("目标 ID", row.targetId, true)}
          ${detailItem("目标地址", String(row.targetKey || "").replace(/\u001F/g, " / "), true)}
          ${detailItem("发送者", row.senderId || "-", true)}
          ${detailItem("平台消息", row.platformMessageId || "-", true)}
          ${detailItem("回复目标", row.replyToMessageId || "-", true)}
          ${detailItem("事件 ID", row.sourceEventId || "-", true)}
          ${detailItem("去重 Key", row.dedupeKey || "-", true)}
        </div>
      </div>
      <div class="plugin-detail-section">
        <h3>审计策略与载荷</h3>
        <div class="plugin-detail-grid">
          ${detailItem("意图", label(row.intent))}
          ${detailItem("记录策略", label(row.recordPolicy))}
          ${detailItem("保留秒数", row.retentionSeconds ?? "-")}
          ${detailItem("过期时间", row.expiresAtEpochSeconds ? fmtTime(row.expiresAtEpochSeconds) : "-")}
          ${detailItem("消息摘要", row.segmentSummary || "-")}
          ${detailItem("消息时间", row.messageTimestampEpochSeconds ? fmtTime(row.messageTimestampEpochSeconds) : "-")}
          ${detailItem("接收时间", fmtTime(row.receivedAtEpochSeconds))}
          ${detailItem("记录时间", fmtTime(row.createdAtEpochSeconds))}
          ${detailItem("原始格式", row.rawFormat || "-")}
          ${detailItem("原始大小", fmtBytes ? fmtBytes(row.rawPayloadSize || 0) : `${row.rawPayloadSize || 0} B`)}
          ${detailItem("原始 SHA-256", row.rawPayloadSha256 || "-", true)}
        </div>
      </div>
      <div class="plugin-detail-section">
        <div class="ops-section-head">
          <h3>文本预览</h3>
          ${row.textPreview ? `<button type="button" class="ops-inline-copy-btn" data-action="copy-ops-value" data-copy-value="${attr(row.textPreview)}" data-copy-label="文本预览已复制">复制文本</button>` : ""}
        </div>
        <pre class="delivery-error-text">${esc(row.textPreview || "无文本预览")}</pre>
      </div>
      <div class="plugin-detail-section">
        <h3>处理轨迹</h3>
        ${incomingProcessingTimeline(processing)}
      </div>
      <div class="plugin-detail-section">
        <h3>关联出站投递</h3>
        ${incomingRelatedDeliveries(outboundDeliveries)}
      </div>
    </div>`;
}

function incomingProcessingTimeline(processing) {
  const rows = processing || [];
  if (!rows.length) return `<div class="empty message-empty">暂无处理记录</div>`;
  return `<div class="incoming-processing-list">${rows.map(item => `
    <div class="incoming-processing-item ${item.result === "FAILED" || item.result === "REJECTED" ? "bad" : ""}">
      <div class="incoming-processing-head">
        <span>${esc(label(item.stage))}</span>
        ${pill(item.result)}
      </div>
      <div class="incoming-processing-meta">
        <span>处理器 ${esc(item.handlerId || "-")}</span>
        ${item.commandPath ? `<span>命令 ${esc(item.commandPath)}</span>` : ""}
        ${item.role ? `<span>角色 ${esc(item.role)}</span>` : ""}
        ${item.durationMs !== null && item.durationMs !== undefined ? `<span>耗时 ${esc(item.durationMs)} ms</span>` : ""}
        <span>${esc(fmtTime(item.createdAtEpochSeconds))}</span>
      </div>
      ${item.errorMessage ? `<pre class="incoming-processing-error">${esc(item.errorMessage)}</pre>` : ""}
    </div>`).join("")}</div>`;
}

function incomingRelatedDeliveries(deliveries) {
  const rows = deliveries || [];
  if (!rows.length) return `<div class="empty message-empty">暂无关联出站投递</div>`;
  return renderTable(rows, [
    { title: "消息", render: row => messageCell(row) },
    { title: "目标", render: row => targetCell(row) },
    { title: "状态", render: row => deliveryStatusCell(row) },
    { title: "回执", render: row => routeReceiptCell(row) },
    { title: "更新时间", render: row => `<span class="sub-line message-time">${fmtTime(row.updatedAtEpochSeconds)}</span>` },
  ]).replace('class="table-wrap"', 'class="table-wrap entity-detail-table-wrap incoming-related-table-wrap"');
}
