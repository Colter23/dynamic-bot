import { animateFilterResults } from "../assets/atelier-layout.js";
import {
  BULK_ACTION_LIMIT,
  createBulkSelection,
  registerBulkSelection,
  selectionCheckboxHtml,
  selectionModeButtonHtml,
  selectionToolbarHtml,
  syncBulkSelectionUi,
  syncSelectionToolbar,
} from "../assets/bulk-selection.js";

const $ = id => document.getElementById(id);

let ctx;
let root;
let api;
let apiBlob;
let state;
let ui;
let invalidate;
let setPage;
let loadPage;
let handleError;
let hydrateMediaImages;
let query;
let esc;
let attr;
let fmtTime;
let fmtBytes;
let fmtDuration;
let label;
let eventLabel;
let pill;
let tags;
let cell;
let mediaImage;
let identity;
let identityMeta;
let platformTag;
let themeSwatch;
let renderTable;
let notify;
let openModal;
let closeModal;
let confirmDanger;
let withButtonLoading;
let loadingRow;
let uniqueValues;
let filterOptions;
let matchesExact;
let matchesAnyContains;
let linkParseModeLabel;
let linkParseModeOptions;
let loadSubscriberTargets;
let loadSubscriberTargetPlatforms;
let messageTargetChoiceHtml;
let messageTargetSearchHtml;
let messageTargetToolbarHtml;
let applyTargetChoiceSearch;
let filterExistingMessageTargets;
let createMessageTargetCandidateController;
let bindTargetSourceToggles;
let selectedTargetPriorityAccount;
let eventTypes;
let blockKinds;
let publisherKey;
let targetKey;
let policyEvents;
let mentionEvents;
let beginPageRequest;
let isCurrentPageRequest;
let invalidatePageRequests;

let subscriptionFilterTimer;
let createSubscriptionModalSeq = 0;
let subscriptionDetailSeq = 0;
let subQuickGlideReady = false;
let subViewGlideReady = false;
let lastHighlightedSubId = null;
let renderedSubscriptions = null;
const subscriptionSelection = createBulkSelection();
registerBulkSelection("subscriptions", subscriptionSelection);

function isAtelierStyle() {
  return document.documentElement.getAttribute("data-ui-style") === "atelier";
}

function activeSubViewMode() {
  if (!state.subViewMode) {
    try {
      const saved = localStorage.getItem("dynamicBotSubViewMode");
      if (["routes", "by-publisher", "by-target"].includes(saved)) state.subViewMode = saved;
    } catch (_) {}
  }
  return ["routes", "by-publisher", "by-target"].includes(state.subViewMode) ? state.subViewMode : "routes";
}

const subscriptionFilters = {
  quickPreset: "all",
  publisherPlatform: "",
  publisherKind: "",
  publisherId: "",
  subscriberPlatform: "",
  subscriberKind: "",
  subscriberId: "",
};

const PLATFORM_META = {
  bilibili: { name: "Bilibili", tone: "#fb7299" },
  twitter: { name: "X / Twitter", tone: "#38bdf8" },
  weibo: { name: "微博", tone: "#f59e0b" },
  qq: { name: "QQ / OneBot", tone: "#0ea5e9" },
  discord: { name: "Discord", tone: "#6366f1" },
};

const EVENT_DESCS = {
  DYNAMIC: "新动态、转发、专栏与图文",
  LIVE_STARTED: "主播开播第一时间推送",
  LIVE_ENDED: "直播结束发送下播通知",
};

function syncSubQuickGlide(instant = false) {
  const bar = document.querySelector("#topbarMeta .sub-quick-seg") || pageRoot()?.querySelector(".sub-quick-seg");
  const glide = bar?.querySelector("#subQuickGlide") || bar?.querySelector(".atelier-seg-glide");
  const active = bar?.querySelector(".sub-quick-btn.active");
  if (!ctx?.ui?.syncGlidePill || !bar || !glide || !active) return;
  const ok = ctx.ui.syncGlidePill(glide, bar, active, { axis: "x", instant: instant || !subQuickGlideReady });
  if (ok) subQuickGlideReady = true;
}

function syncSubViewGlide(instant = false) {
  const bar = pageRoot()?.querySelector("#subViewSeg");
  const glide = bar?.querySelector(".at-view-glide");
  const active = bar?.querySelector(".at-view-btn.active");
  if (!ctx?.ui?.syncGlidePill || !bar || !glide || !active) return;
  const ok = ctx.ui.syncGlidePill(glide, bar, active, { axis: "x", instant: instant || !subViewGlideReady });
  if (ok) subViewGlideReady = true;
}

function syncDialogGlide(bar, instant = false) {
  if (!bar || !ctx?.ui?.syncGlidePill) return;
  const glide = bar.querySelector(":scope > .at-dlg-glide");
  const active = bar.querySelector(":scope > .at-dlg-pill.active");
  if (!glide || !active) return;
  ctx.ui.syncGlidePill(glide, bar, active, { axis: "x", instant });
}

function onSubViewportSync(event) {
  if (!pageRoot()?.isConnected) return;
  if (event?.type === "atelier-style-change") {
    if (isAtelierStyle() && ctx?.ui?.enhanceAdaptiveFilters) ctx.ui.enhanceAdaptiveFilters(pageRoot());
    refreshSubscriptionTable(false);
  }
  syncSubQuickGlide(true);
  syncSubViewGlide(true);
}

function bindContext(nextCtx) {
  ctx = nextCtx;
  root = ctx.root;
  api = ctx.api;
  apiBlob = ctx.apiBlob;
  state = ctx.state;
  ui = ctx.ui;
  invalidate = ctx.invalidate;
  setPage = ctx.setPage;
  loadPage = ctx.loadPage;
  handleError = ctx.handleError;
  hydrateMediaImages = ctx.hydrateMediaImages;
  query = ctx.query;
  ({
    esc,
    attr,
    fmtTime,
    fmtBytes,
    fmtDuration,
    label,
    eventLabel,
    pill,
    tags,
    cell,
    mediaImage,
    identity,
    identityMeta,
    platformTag,
    themeSwatch,
    renderTable,
    notify,
    openModal,
    closeModal,
    confirmDanger,
    withButtonLoading,
    loadingRow,
    uniqueValues,
    filterOptions,
    matchesExact,
    matchesAnyContains,
    linkParseModeLabel,
    linkParseModeOptions,
    loadSubscriberTargets,
    loadSubscriberTargetPlatforms,
    messageTargetChoiceHtml,
    messageTargetSearchHtml,
    messageTargetToolbarHtml,
    applyTargetChoiceSearch,
    filterExistingMessageTargets,
    createMessageTargetCandidateController,
    bindTargetSourceToggles,
    selectedTargetPriorityAccount,
    eventTypes,
    blockKinds,
    publisherKey,
    targetKey,
    policyEvents,
    mentionEvents,
  } = ui);
  beginPageRequest = ctx.beginPageRequest;
  isCurrentPageRequest = ctx.isCurrentPageRequest;
  invalidatePageRequests = ctx.invalidatePageRequests;
}

function pageRoot() {
  return root;
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  subQuickGlideReady = false;
  window.addEventListener("resize", onSubViewportSync, { passive: true });
  window.addEventListener("atelier-style-change", onSubViewportSync);
  await loadSubscriptions(ctx.force);
  if (state.page !== "subscriptions" || pageRoot() !== nextCtx.root) return;
  if (state.pendingSubscriptionDraft) {
    const draft = state.pendingSubscriptionDraft;
    state.pendingSubscriptionDraft = null;
    await openCreateSubscription(draft);
  }
}

export function unmount() {
  clearTimeout(subscriptionFilterTimer);
  renderedSubscriptions = null;
  subscriptionDetailSeq += 1;
  window.removeEventListener("resize", onSubViewportSync);
  window.removeEventListener("atelier-style-change", onSubViewportSync);
  subQuickGlideReady = false;
  subscriptionSelection.deactivate();
  invalidatePageRequests("subscriptions");
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "bulk-toggle-mode") {
    if (subscriptionSelection.active) subscriptionSelection.deactivate();
    else subscriptionSelection.activate();
    refreshSubscriptionTable(false);
    return true;
  }
  if (action.startsWith("bulk-")) {
    if (action === "bulk-exit-mode") {
      subscriptionSelection.deactivate();
      refreshSubscriptionTable(false);
      return true;
    }
    if (action === "bulk-select-visible") {
      subscriptionSelection.selectVisible(true, BULK_ACTION_LIMIT);
      syncSubscriptionBulkToolbar();
      return true;
    }
    if (action === "bulk-clear-selection") {
      subscriptionSelection.clear();
      syncSubscriptionBulkToolbar();
      return true;
    }
    await handleSubscriptionBulkAction(action, button);
    return true;
  }
  if (action === "set-sub-quick-preset") {
    const next = ["all", "live", "filtered", "mention"].includes(id) ? id : "all";
    if (next !== subscriptionFilters.quickPreset) {
      subscriptionFilters.quickPreset = next;
      document.querySelectorAll("[data-sub-quick]").forEach(btn => {
        const active = btn.dataset.subQuick === next;
        btn.classList.toggle("active", active);
        btn.setAttribute("aria-pressed", String(active));
      });
      syncSubQuickGlide(false);
    }
    refreshSubscriptionTable();
    return true;
  }
  if (action === "set-sub-view-mode") {
    const next = ["routes", "by-publisher", "by-target"].includes(id) ? id : "routes";
    if (next === activeSubViewMode()) return true;
    state.subViewMode = next;
    try { localStorage.setItem("dynamicBotSubViewMode", next); } catch (_) {}
    pageRoot().querySelectorAll("[data-sub-view]").forEach(btn => {
      const active = btn.dataset.subView === next;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncSubViewGlide(false);
    refreshSubscriptionTable(true);
    return true;
  }
  if (action === "create-subscription") {
    await openCreateSubscription();
    return true;
  }
  if (action === "create-sub-for-publisher") {
    await openCreateSubscription({ publisherId: Number(id) });
    return true;
  }
  if (action === "create-sub-for-target") {
    await openCreateSubscription({ subscriberId: Number(id) });
    return true;
  }
  if (action === "export-subscriptions") {
    await openSubscriptionExportModal();
    return true;
  }
  if (action === "import-subscriptions") {
    openSubscriptionImportModal();
    return true;
  }
  if (action === "subscription-detail") {
    await openSubscriptionDetail(id);
    return true;
  }
  if (action === "delete-subscription") {
    if (!(await confirmDanger("删除订阅", "确定删除这个订阅吗？该订阅下的动态过滤规则也会一并移除。", { confirmText: "删除" }))) return true;
    const result = await api(`/subscriptions/${id}`, { method: "DELETE" });
    invalidate("dashboard", "subscriptions", "publishers", "subscribers");
    await loadSubscriptions(true);
    notify(result.message, false);
    return true;
  }
  if (action === "add-filter") {
    openFilterRuleModal(id);
    return true;
  }
  if (action === "clear-filters" || action === "delete-filter") {
    const clearAll = action === "clear-filters";
    const subscriptionId = clearAll ? id : button.dataset.subscription;
    const sourcePage = pageRoot();
    const editDraft = captureSubscriptionEditDraft();
    const confirmed = clearAll
      ? await confirmDanger("清空过滤规则", "确定清空这个订阅的全部过滤规则吗？", { confirmText: "清空" })
      : await confirmDanger("删除过滤规则", "确定删除这条过滤规则吗？", { confirmText: "删除" });
    try {
      if (confirmed) {
        const path = clearAll ? `/subscriptions/${subscriptionId}/filter-rules` : `/filter-rules/${id}`;
        const result = await api(path, { method: "DELETE" });
        invalidate("subscriptions", "dashboard");
        await ensureSubscriptions(true);
        if (state.page === "subscriptions" && sourcePage === pageRoot()) refreshSubscriptionTable(false);
        notify(result?.message || (clearAll ? "过滤规则已清空" : "过滤规则已删除"), false);
      }
    } finally {
      if (state.page === "subscriptions" && sourcePage === pageRoot() && !state.modalSubmit) {
        await openSubscriptionDetail(subscriptionId, editDraft);
      }
    }
    return true;
  }
  return false;
}

async function ensureSubscriptions(force) {
  if (force || !state.cache.subscriptions) state.cache.subscriptions = await api("/subscriptions");
  return state.cache.subscriptions;
}

async function ensurePublisherPlatforms(force) {
  if (force || !state.cache.publisherPlatforms) {
    state.cache.publisherPlatforms = await api("/publisher-platforms").catch(() => []);
  }
  return state.cache.publisherPlatforms;
}

async function loadSubscriptions(force) {
  const request = beginPageRequest("subscriptions");
  const rows = await ensureSubscriptions(force);
  if (!isCurrentPageRequest(request)) return;
  subscriptionSelection.reconcileAvailable(rows.map(row => row.id));
  readSubscriptionFilters();
  normalizeSubscriptionFilters(rows);
  const filteredRows = filterSubscriptions(rows);
  subscriptionSelection.setVisible(filteredRows.map(row => row.id));
  const uniquePubs = new Set(rows.map(r => r.publisher && publisherKey(r.publisher)).filter(Boolean)).size;
  const uniqueTargets = new Set(rows.map(r => r.subscriber && targetKey(r.subscriber)).filter(Boolean)).size;
  const activeCount = rows.filter(isSubscriptionActive).length;
  const withLive = rows.filter(r => policyEvents(r.policy).some(isLiveSubscriptionEvent)).length;
  const withRules = rows.filter(r => (r.filterRules || []).length > 0).length;
  const withMention = rows.filter(r => mentionEvents(r.policy).length > 0).length;
  const preset = subscriptionFilters.quickPreset || "all";
  const viewMode = activeSubViewMode();
  const islandMode = ctx.ui.getIslandMode ? ctx.ui.getIslandMode("subscriptions", "island") : "island";
  if (ctx.ui.setTopbarContext) {
    ctx.ui.setTopbarContext({
      tone: activeCount === rows.length && rows.length > 0 ? "ok" : "info",
      badgeHtml: `<span class="live-pulse-dot${activeCount > 0 ? "" : " is-idle"}" aria-hidden="true"></span><b>${activeCount}/${rows.length} 生效</b>`,
      controlsHtml: `
        <div class="entities-seg-bar sub-quick-seg at-topbar-seg" role="group" aria-label="快捷筛选">
          <div class="atelier-seg-glide" id="subQuickGlide" aria-hidden="true"></div>
          <button type="button" class="entities-seg-btn sub-quick-btn${preset === "all" ? " active" : ""}" data-sub-quick="all" data-action="set-sub-quick-preset" data-id="all" aria-pressed="${preset === "all"}">全部 <small>${rows.length}</small></button>
          <button type="button" class="entities-seg-btn sub-quick-btn${preset === "live" ? " active" : ""}" data-sub-quick="live" data-action="set-sub-quick-preset" data-id="live" aria-pressed="${preset === "live"}">含直播 <small>${withLive}</small></button>
          <button type="button" class="entities-seg-btn sub-quick-btn${preset === "filtered" ? " active" : ""}" data-sub-quick="filtered" data-action="set-sub-quick-preset" data-id="filtered" aria-pressed="${preset === "filtered"}">含过滤 <small>${withRules}</small></button>
          <button type="button" class="entities-seg-btn sub-quick-btn${preset === "mention" ? " active" : ""}" data-sub-quick="mention" data-action="set-sub-quick-preset" data-id="mention" aria-pressed="${preset === "mention"}">@全体 <small>${withMention}</small></button>
        </div>`,
    });
  }
  subQuickGlideReady = false;
  subViewGlideReady = false;
  pageRoot().innerHTML = `
    <section class="page subscriptions-page">
      <section class="panel full atelier-only at-island at-dock-eliminated subscriptions-hero tone-info" data-island-key="subscriptions" data-island-mode="${attr(islandMode)}">
        <div class="at-island-main">
          <div class="at-island-id">
            <span class="at-island-icon" aria-hidden="true">
              <svg class="ui-svg-icon" viewBox="0 0 24 24"><path d="M4 11a9 9 0 0 1 9 9"/><path d="M4 4a16 16 0 0 1 16 16"/><circle cx="5" cy="19" r="1"/></svg>
            </span>
            <div class="at-island-head">
              <div class="at-island-title-row">
                <h2>订阅管理</h2>
              </div>
              <span class="at-island-progress" aria-hidden="true"><i style="width:100%"></i></span>
            </div>
          </div>
          <div class="at-dock-tags" aria-label="订阅关键指标">
            <span class="at-dock-tag info" title="已生效订阅关系"><span>订阅</span><b>${rows.length}</b></span>
            <span class="at-dock-tag ok" title="覆盖内容源发布者"><span>发布者</span><b>${uniquePubs}</b></span>
            <span class="at-dock-tag info" title="群组 / 频道投递目标"><span>目标</span><b>${uniqueTargets}</b></span>
          </div>
          <div class="at-island-seg">
            <div class="entities-seg-bar sub-quick-seg" role="group" aria-label="快捷筛选">
              <div class="atelier-seg-glide" aria-hidden="true"></div>
              <button type="button" class="entities-seg-btn sub-quick-btn${preset === "all" ? " active" : ""}" data-sub-quick="all" data-action="set-sub-quick-preset" data-id="all" aria-pressed="${preset === "all"}">全部 <small>${rows.length}</small></button>
              <button type="button" class="entities-seg-btn sub-quick-btn${preset === "live" ? " active" : ""}" data-sub-quick="live" data-action="set-sub-quick-preset" data-id="live" aria-pressed="${preset === "live"}">含直播 <small>${withLive}</small></button>
              <button type="button" class="entities-seg-btn sub-quick-btn${preset === "filtered" ? " active" : ""}" data-sub-quick="filtered" data-action="set-sub-quick-preset" data-id="filtered" aria-pressed="${preset === "filtered"}">含过滤 <small>${withRules}</small></button>
              <button type="button" class="entities-seg-btn sub-quick-btn${preset === "mention" ? " active" : ""}" data-sub-quick="mention" data-action="set-sub-quick-preset" data-id="mention" aria-pressed="${preset === "mention"}">@全体 <small>${withMention}</small></button>
            </div>
          </div>
          <div class="at-island-actions">
            <button class="secondary compact subscription-export-button" data-action="export-subscriptions">导出</button>
            <button class="secondary compact subscription-import-button" data-action="import-subscriptions">导入</button>
            <button class="add-button compact" data-action="create-subscription">+ 添加订阅</button>
          </div>
        </div>
      </section>
      <section class="panel full subscriptions-table-panel">
        <div class="panel-head subscriptions-panel-head">
          <div>
            <h2>订阅关系</h2>
            <p>按发布者或消息目标快速筛选，支持批量导入导出。</p>
          </div>
          <div class="row-actions">
            <button class="secondary subscription-export-button" data-action="export-subscriptions">导出</button>
            <button class="secondary subscription-import-button" data-action="import-subscriptions">导入/批量订阅</button>
            <button class="add-button" data-action="create-subscription">添加订阅</button>
          </div>
        </div>
        ${subscriptionFilterBar(rows, filteredRows)}
        ${subscriptionBulkToolbarHtml()}
        <div id="subscriptionTable">${subscriptionTableHtml(filteredRows, subscriptionDisplayMode())}</div>
      </section>
    </section>`;
  subscriptionSelection.setVisible(filteredRows.map(row => row.id));
  renderedSubscriptions = { rows: filteredRows, mode: subscriptionDisplayMode(), source: rows, bulkMode: subscriptionSelection.active };
  bindSubscriptionFilters();
  bindSubscriptionBulkSelection();
  syncSubscriptionBulkToolbar();
  if (ctx.ui.enhanceAdaptiveFilters) ctx.ui.enhanceAdaptiveFilters(pageRoot());
  requestAnimationFrame(() => {
    syncSubQuickGlide(true);
    syncSubViewGlide(true);
  });
  if (lastHighlightedSubId) {
    const id = lastHighlightedSubId;
    lastHighlightedSubId = null;
    const card = pageRoot().querySelector(`[data-sub-route-id="${id}"]`);
    const row = card || pageRoot().querySelector(`[data-action="subscription-detail"][data-id="${id}"]`)?.closest("tr");
    if (row) {
      row.classList.add("at-row-flash");
      setTimeout(() => row.classList.remove("at-row-flash"), 1400);
    }
  }
  await hydrateMediaImages($("content"));
}

function isSubscriptionActive(subscription) {
  return String(subscription?.state || "ACTIVE").toUpperCase() === "ACTIVE";
}

function subscriptionStatusTag(stateValue) {
  const active = String(stateValue || "ACTIVE").toUpperCase() === "ACTIVE";
  return `<span class="at-sub-status-tag ${active ? "is-active" : "is-paused"}" title="${active ? "该订阅正在自动推送" : "该订阅已停用，暂不推送"}">
    <i class="at-sub-status-dot" aria-hidden="true"></i>
    <span>${active ? "生效中" : "已停用"}</span>
  </span>`;
}

function subscriptionStateEditorHtml(stateValue) {
  const active = String(stateValue || "ACTIVE").toUpperCase() === "ACTIVE";
  return `<select id="editSubscriptionState" class="at-dlg-native-sync" aria-label="订阅状态">
    <option value="ACTIVE"${active ? " selected" : ""}>启用订阅</option>
    <option value="DISABLED"${active ? "" : " selected"}>停用订阅</option>
  </select>
  <div class="at-dlg-pills" id="editSubscriptionStatePills" role="group" aria-label="订阅状态">
    <span class="at-dlg-glide" aria-hidden="true"></span>
    <button type="button" class="at-dlg-pill tone-ok${active ? " active" : ""}" data-subscription-state="ACTIVE" aria-pressed="${active}">启用订阅</button>
    <button type="button" class="at-dlg-pill tone-warn${active ? "" : " active"}" data-subscription-state="DISABLED" aria-pressed="${!active}">停用订阅</button>
  </div>`;
}

function bindSubscriptionStatePills() {
  const select = $("editSubscriptionState");
  const stateBar = $("editSubscriptionStatePills");
  if (!select || !stateBar) return;
  const description = $("editSubscriptionStateDescription");
  const sync = value => {
    select.value = value;
    stateBar.querySelectorAll("[data-subscription-state]").forEach(button => {
      const active = button.dataset.subscriptionState === value;
      button.classList.toggle("active", active);
      button.setAttribute("aria-pressed", String(active));
    });
    if (description) {
      description.textContent = value === "ACTIVE"
        ? "按下方事件与过滤规则推送"
        : "保留配置，暂不推送消息";
    }
    syncDialogGlide(stateBar, false);
  };
  select.onchange = () => sync(select.value);
  stateBar.querySelectorAll("[data-subscription-state]").forEach(button => {
    button.onclick = () => sync(button.dataset.subscriptionState);
  });
}

function fmtCompactTime(epochSec) {
  if (!epochSec) return "-";
  const d = new Date(Number(epochSec) * 1000);
  if (Number.isNaN(d.getTime())) return "-";
  const pad = n => String(n).padStart(2, "0");
  return `${d.getMonth() + 1}/${d.getDate()} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function routeFilterPillHtml(subscription) {
  const rules = subscription.filterRules || [];
  const summary = filterRuleSummary(rules);
  if (!summary.total) {
    return `<button type="button" class="at-route-filter-pill is-direct" data-action="subscription-detail" data-id="${subscription.id}" title="未配置过滤规则，动态直接投递；点击编辑">直接投递</button>`;
  }
  const preview = rules.slice(0, 3).map(r => `${filterRuleAction(r) === "ALLOW" ? "白" : "黑"}:${filterConditionText(r.condition)}`).join(" / ");
  const badges = [];
  if (summary.block) badges.push(`<span class="at-fc-badge block">黑 ${summary.block}</span>`);
  if (summary.allow) badges.push(`<span class="at-fc-badge allow">白 ${summary.allow}</span>`);
  return `<button type="button" class="at-route-filter-pill has-rules" data-action="subscription-detail" data-id="${subscription.id}" title="${attr(preview)}">
    ${badges.join("")}
  </button>`;
}

function subscriptionRouteListHtml(rows) {
  if (!rows.length) {
    return `<div class="at-dir-empty">
      <p>没有匹配的订阅路由</p>
      <button type="button" class="primary compact" data-action="create-subscription">+ 创建第一条订阅</button>
    </div>`;
  }
  return `<div class="at-route-list">${rows.map((s, idx) => {
    const pub = s.publisher || {};
    const tgt = s.subscriber || {};
    const mentions = mentionEvents(s.policy);
    const active = isSubscriptionActive(s);
  return `<article class="at-route-card${active ? "" : " is-paused"}" data-sub-route-id="${s.id}" style="--stagger:${Math.min(idx, 10)}">
      <div class="at-route-bridge">
        <div class="at-route-end is-pub">
          ${subscriptionCheckbox(s)}
          ${mediaImage(pub.avatarUri, "avatar at-route-avatar", pub.platformId, "AVATAR")}
          <div class="at-route-end-copy">
            <strong title="${attr(pub.name || pub.externalId)}">${esc(pub.name || pub.externalId || "-")}</strong>
            <span class="at-route-sub">${platformTag(pub.platformId, pub.platformId)}<span class="mono" title="${attr(pub.externalId || "-")}">${esc(pub.externalId || "-")}</span></span>
          </div>
        </div>
        <span class="at-route-connector" aria-hidden="true">
          <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><line x1="4" y1="12" x2="20" y2="12"/><polyline points="14 6 20 12 14 18"/></svg>
        </span>
        <div class="at-route-end is-tgt">
          ${mediaImage(tgt.avatarUri, "avatar at-route-avatar", tgt.platformId, "AVATAR")}
          <div class="at-route-end-copy">
            <strong title="${attr(tgt.name || tgt.externalId)}">${esc(tgt.name || tgt.externalId || "-")}</strong>
            <span class="at-route-sub">${platformTag(tgt.platformId, tgt.platformId)}<span>${esc(label(tgt.targetKind))}</span><span class="mono" title="${attr(tgt.externalId || "-")}">${esc(tgt.externalId || "-")}</span></span>
          </div>
        </div>
      </div>

      <div class="at-route-policy">
        ${styledEventTags(s.policy)}
        ${mentions.length ? `<span class="pill at-mention-pill">@全体 · ${mentions.map(eventLabel).join("/")}</span>` : ""}
        ${routeFilterPillHtml(s)}
      </div>

      <div class="at-route-actions">
        ${subscriptionStatusTag(s.state)}<span class="at-route-time mono" title="更新时间 ${attr(fmtTime(s.updatedAtEpochSeconds))}">${esc(fmtCompactTime(s.updatedAtEpochSeconds))}</span>
        <button type="button" class="at-ghost-act" data-action="subscription-detail" data-id="${s.id}">编辑</button>
        <button type="button" class="at-ghost-act is-danger" data-action="delete-subscription" data-id="${s.id}">删除</button>
      </div>
    </article>`;
  }).join("")}</div>`;
}

function subscriptionGroupedHtml(rows, groupBy) {
  if (!rows.length) {
    return `<div class="at-dir-empty"><p>没有匹配的订阅路由</p></div>`;
  }
  const byPub = groupBy === "by-publisher";
  const map = new Map();
  rows.forEach(row => {
    const entity = byPub ? row.publisher : row.subscriber;
    const key = entity ? String(entity.id || (byPub ? publisherKey(entity) : targetKey(entity))) : "unknown";
    if (!map.has(key)) map.set(key, { entity: entity || {}, items: [] });
    map.get(key).items.push(row);
  });
  const groups = Array.from(map.values());
  return `<div class="at-group-grid">${groups.map((group, gIdx) => {
    const head = group.entity;
    const headType = byPub ? label(head.kind) : label(head.targetKind);
    const addAction = byPub ? "create-sub-for-publisher" : "create-sub-for-target";
    const addLabel = byPub ? "+ 添加目标" : "+ 添加发布者";
    const countCopy = byPub ? `推送至 ${group.items.length} 个目标` : `订阅 ${group.items.length} 位发布者`;
    return `<section class="at-group-card" style="--stagger:${Math.min(gIdx, 8)}">
      <header class="at-group-head">
        <div class="at-group-head-id">
          ${mediaImage(head.avatarUri, "avatar at-group-avatar", head.platformId, "AVATAR")}
          <div class="at-group-head-copy">
            <div class="at-group-title-line">
              <strong title="${attr(head.name || head.externalId)}">${esc(head.name || head.externalId || "-")}</strong>
              ${platformTag(head.platformId, head.platformId)}
            </div>
            <span class="at-group-meta">
              <span class="at-meta-kind">${esc(headType)}</span>
              <span class="at-meta-sep" aria-hidden="true">·</span>
              <span class="mono at-uid-ellipsis" title="${attr(head.externalId || "-")}">${esc(head.externalId || "-")}</span>
              <span class="at-meta-sep" aria-hidden="true">·</span>
              <b>${esc(countCopy)}</b>
            </span>
          </div>
        </div>
        ${head.id ? `<button type="button" class="entity-subscribe-btn compact" data-action="${addAction}" data-id="${head.id}">${esc(addLabel)}</button>` : ""}
      </header>
      <div class="at-group-items">
        ${group.items.map(s => {
          const peer = (byPub ? s.subscriber : s.publisher) || {};
          const peerType = byPub ? label(peer.targetKind) : label(peer.kind);
          const mentions = mentionEvents(s.policy);
          const active = isSubscriptionActive(s);
          return `<div class="at-group-item${active ? "" : " is-paused"}" data-sub-route-id="${s.id}">
            <div class="at-group-peer">
              ${subscriptionCheckbox(s)}
              ${mediaImage(peer.avatarUri, "avatar at-group-peer-avatar", peer.platformId, "AVATAR")}
              <div class="at-group-peer-copy">
                <div class="at-group-peer-title">
                  <strong title="${attr(peer.name || peer.externalId)}">${esc(peer.name || peer.externalId || "-")}</strong>
                  ${platformTag(peer.platformId, peer.platformId)}
                </div>
                <span class="at-group-peer-sub">
                  <span class="at-meta-kind">${esc(peerType)}</span>
                  <span class="at-meta-sep" aria-hidden="true">·</span>
                  <span class="mono at-uid-ellipsis" title="${attr(peer.externalId || "-")}">${esc(peer.externalId || "-")}</span>
                </span>
              </div>
            </div>
            <div class="at-group-item-policy">
              ${styledEventTags(s.policy)}
              ${mentions.length ? `<span class="pill at-mention-pill">@全体</span>` : ""}
              ${routeFilterPillHtml(s)}
            </div>
            <div class="at-group-item-acts">
              ${subscriptionStatusTag(s.state)}
              <button type="button" class="at-ghost-act" data-action="subscription-detail" data-id="${s.id}">编辑</button>
              <button type="button" class="at-ghost-act is-danger" data-action="delete-subscription" data-id="${s.id}">删除</button>
            </div>
          </div>`;
        }).join("")}
      </div>
    </section>`;
  }).join("")}</div>`;
}

function styledEventTags(policy) {
  const events = policyEvents(policy);
  return `<span class="tag-list at-event-tags">${events.map(ev => {
    const cls = ev === "LIVE_STARTED" ? "ok is-live-chip" : ev === "DYNAMIC" ? "info" : "muted";
    const dot = ev === "LIVE_STARTED" ? `<i class="at-chip-live-dot" aria-hidden="true"></i>` : "";
    return `<span class="pill ${cls}">${dot}${esc(eventLabel(ev))}</span>`;
  }).join("")}</span>`;
}

function styledMentionTags(policy) {
  const events = mentionEvents(policy);
  if (!events.length) return `<span class="sub-line at-muted-dash">—</span>`;
  return `<span class="tag-list">${events.map(ev => `<span class="pill at-mention-pill">@全体 · ${esc(eventLabel(ev))}</span>`).join("")}</span>`;
}

function subscriptionDisplayMode() {
  return isAtelierStyle() ? activeSubViewMode() : "classic";
}

function subscriptionTableHtml(rows, mode) {
  if (mode !== "classic") {
    if (mode === "by-publisher" || mode === "by-target") {
      return subscriptionGroupedHtml(rows, mode);
    }
    return subscriptionRouteListHtml(rows);
  }
  return renderTable(rows, [
    { title: "发布者", render: s => `<div class="bulk-identity-cell">${subscriptionSelection.active ? subscriptionCheckbox(s) : ""}${subscriptionPublisherCell(s.publisher)}</div>` },
    { title: "消息目标", render: s => subscriptionTargetCell(s.subscriber) },
    { title: "接收事件", render: s => styledEventTags(s.policy) },
    { title: "@全体", render: s => styledMentionTags(s.policy) },
    { title: "动态过滤", render: s => subscriptionFilterSummaryCell(s) },
    { title: "状态", render: s => subscriptionStatusTag(s.state) },
    { title: "更新时间", render: s => `<span class="sub-line">${fmtTime(s.updatedAtEpochSeconds)}</span>` },
    { title: "操作", render: s => `<div class="row-actions"><button class="secondary compact" data-action="subscription-detail" data-id="${s.id}">编辑</button><button class="danger compact" data-action="delete-subscription" data-id="${s.id}">删除</button></div>` },
  ]);
}

function subscriptionCheckbox(subscription) {
  const publisher = subscription.publisher || {};
  const target = subscription.subscriber || {};
  const name = `${publisher.name || publisher.externalId || "发布者"} -> ${target.name || target.externalId || "消息目标"}`;
  const checkbox = selectionCheckboxHtml("subscriptions", subscription.id, subscriptionSelection.has(subscription.id), name, esc, attr);
  return checkbox;
}

function subscriptionBulkToolbarHtml() {
  return selectionToolbarHtml("subscriptions", subscriptionSelection, {
    states: [["ACTIVE", "启用订阅"], ["DISABLED", "停用订阅"]],
    clearLabel: "清空",
  }, esc, attr);
}

function bindSubscriptionBulkSelection() {
  const table = $("subscriptionTable");
  table?.querySelectorAll('[data-bulk-select="subscriptions"]').forEach(input => {
    input.onchange = () => {
      const added = subscriptionSelection.select(input.dataset.id, input.checked, BULK_ACTION_LIMIT);
      if (input.checked && !added) {
        input.checked = false;
        notify(`单次最多选择 ${BULK_ACTION_LIMIT} 条订阅`, true);
        return;
      }
      syncSubscriptionBulkToolbar();
    };
  });
  table?.querySelectorAll('[data-sub-route-id]').forEach(row => {
    row.onclick = event => {
      if (!subscriptionSelection.active || event.target.closest('button, a, input, label, select, textarea, [data-action]')) return;
      const checkbox = row.querySelector('[data-bulk-select="subscriptions"]');
      if (!checkbox) return;
      const nextSelected = !subscriptionSelection.has(checkbox.dataset.id);
      const added = subscriptionSelection.select(checkbox.dataset.id, nextSelected, BULK_ACTION_LIMIT);
      if (nextSelected && !added) {
        notify(`单次最多选择 ${BULK_ACTION_LIMIT} 条订阅`, true);
        return;
      }
      checkbox.checked = nextSelected;
      syncSubscriptionBulkToolbar();
    };
  });
}

function syncSubscriptionBulkToolbar() {
  const selection = subscriptionSelection;
  const root = pageRoot();
  syncBulkSelectionUi(root, "subscriptions", selection, '[data-sub-route-id], tbody tr');
  pageRoot().querySelectorAll('[data-bulk-select="subscriptions"]').forEach(input => {
    input.checked = subscriptionSelection.has(input.dataset.id);
  });
  syncSelectionToolbar(root, "subscriptions", selection);
}

async function handleSubscriptionBulkAction(action) {
  const ids = subscriptionSelection.ids().map(Number);
  if (action === "bulk-clear-selection") {
    subscriptionSelection.clear();
    $("subscriptionTable")?.querySelectorAll('[data-bulk-select="subscriptions"]').forEach(input => { input.checked = false; });
    syncSubscriptionBulkToolbar();
    return;
  }
  if (!ids.length) return;
  if (ids.length > BULK_ACTION_LIMIT) {
    notify(`单次最多操作 ${BULK_ACTION_LIMIT} 条订阅，请清空选择后分批执行`, true);
    return;
  }
  let payload;
  const failedRows = (state.cache.subscriptions || []).filter(row => subscriptionSelection.has(row.id));
  if (action === "bulk-apply-state") {
    const stateValue = pageRoot().querySelector('[data-bulk-state="subscriptions"]')?.value;
    if (!stateValue) {
      notify("请先选择要应用的订阅状态", true);
      return;
    }
    payload = { subscriptionIds: ids, action: "SET_STATE", state: stateValue };
  } else if (action === "bulk-delete") {
    if (!(await confirmDanger("批量删除订阅", `确定删除所选 ${ids.length} 条订阅及其动态过滤规则吗？`, { confirmText: `删除 ${ids.length} 项` }))) return;
    payload = { subscriptionIds: ids, action: "DELETE" };
  } else {
    return;
  }
  const button = pageRoot().querySelector(`[data-action="${action}"]`);
  await withButtonLoading(button, "处理中...", async () => {
    const result = await api("/subscriptions/batch", { method: "POST", body: JSON.stringify(payload) });
    const failedIds = new Set((result.failures || []).map(item => Number(item.id)));
    subscriptionSelection.clear();
    subscriptionSelection.replaceSelection([...failedIds]);
    invalidate("subscriptions", "dashboard", "publishers", "subscribers");
    await loadSubscriptions(true);
    if (result.failures?.length) {
      const details = result.failures.slice(0, 3).map(item => {
        const row = failedRows.find(candidate => Number(candidate.id) === Number(item.id));
        const name = `${row?.publisher?.name || row?.publisher?.externalId || "发布者"} -> ${row?.subscriber?.name || row?.subscriber?.externalId || "消息目标"}`;
        return `${name}：${item.message}`;
      });
      notify(`${result.message}。失败项已保留选择，可调整后重试：${details.join("；")}`, true);
    } else {
      const message = [result.message, ...(result.warnings || [])].filter(Boolean).join("；");
      notify(message, !!result.warnings?.length);
    }
  });
}

function subscriptionFilterSummaryCell(subscription) {
  const summary = filterRuleSummary(subscription.filterRules || []);
  if (!summary.total) {
    return `<button type="button" class="at-filter-cell-btn is-direct" data-action="subscription-detail" data-id="${subscription.id}" title="点击配置动态内容过滤规则">
      <span class="at-fc-badge direct">直接投递</span>
    </button>`;
  }
  const pills = [];
  if (summary.block) pills.push(`<span class="at-fc-badge block">黑 ${summary.block}</span>`);
  if (summary.allow) pills.push(`<span class="at-fc-badge allow">白 ${summary.allow}</span>`);
  const detail = summary.allow ? "黑名单优先 · 命中白名单放行" : "命中黑名单即阻止";
  return `<button type="button" class="at-filter-cell-btn" data-action="subscription-detail" data-id="${subscription.id}" title="${attr(detail)}">
    <span class="at-fc-badges">${pills.join("")}</span>
    <span class="sub-line">${esc(detail)}</span>
  </button>`;
}

function filterRuleSummary(rules) {
  const values = rules || [];
  return {
    total: values.length,
    block: values.filter(rule => filterRuleAction(rule) === "BLOCK").length,
    allow: values.filter(rule => filterRuleAction(rule) === "ALLOW").length,
  };
}

function filterRuleAction(rule) {
  return (rule && rule.action) || "BLOCK";
}

function subscriptionPublisherCell(publisher) {
  if (!publisher) return identity("-", "-", null);
  return subscriptionEntityCell(
    publisher.name,
    publisher.avatarUri,
    publisher.platformId,
    "AVATAR",
    publisher.platformId,
    label(publisher.kind),
    publisher.externalId,
  );
}

function subscriptionTargetCell(target) {
  if (!target) return identity("-", "-", null);
  return subscriptionEntityCell(
    target.name,
    target.avatarUri,
    target.platformId,
    "AVATAR",
    target.platformId,
    label(target.targetKind),
    target.externalId,
  );
}

function subscriptionEntityCell(name, image, mediaPlatform, mediaKind, platformId, typeText, externalId) {
  return identityMeta(name, image, mediaPlatform, mediaKind, platformId, typeText, externalId);
}

function subscriptionFilterBar(rows, filteredRows) {
  const active = subscriptionFilterActive();
  const viewMode = activeSubViewMode();
  const publisherPlatforms = uniqueValues(rows, row => row.publisher && row.publisher.platformId);
  const publisherKinds = uniqueValues(rows, row => row.publisher && row.publisher.kind);
  const subscriberPlatforms = uniqueValues(rows, row => row.subscriber && row.subscriber.platformId);
  const subscriberKinds = uniqueValues(rows, row => row.subscriber && row.subscriber.targetKind);
  subscriptionSelection.setVisible(filteredRows.map(row => row.id));

  return `<div class="entity-filter-bar at-section-topbar is-subscription subscription-entity-filter">
    <div class="at-sec-bar-brand">
      <span class="at-sec-bar-icon" aria-hidden="true">
        <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><path d="M4 11a9 9 0 0 1 9 9"/><path d="M4 4a16 16 0 0 1 16 16"/><circle cx="5" cy="19" r="1"/></svg>
      </span>
      <h2>订阅路由</h2>
      <span class="at-sec-bar-count mono">${rows.length}</span>
    </div>
    <span class="entity-filter-title">筛选</span>
    <div class="entity-filter-controls">
      <div class="at-af-group is-focal">
        <input data-af-focal="true" data-af-label="发布者" data-subscription-filter="publisherId" value="${attr(subscriptionFilters.publisherId)}" placeholder="搜索发布者名称或 UID">
        <input data-af-focal="true" data-af-label="目标" data-subscription-filter="subscriberId" value="${attr(subscriptionFilters.subscriberId)}" placeholder="搜索目标群组或频道">
      </div>
      <div class="at-af-group is-selects">
        <span class="at-af-group-tag">下拉筛选</span>
        <select data-af-label="发布者平台" data-subscription-filter="publisherPlatform">${filterOptions("发布者平台", publisherPlatforms, subscriptionFilters.publisherPlatform)}</select>
        <select data-af-label="发布者类型" data-subscription-filter="publisherKind">${filterOptions("发布者类型", publisherKinds, subscriptionFilters.publisherKind, label)}</select>
        <select data-af-label="目标平台" data-subscription-filter="subscriberPlatform">${filterOptions("目标平台", subscriberPlatforms, subscriptionFilters.subscriberPlatform)}</select>
        <select data-af-label="目标类型" data-subscription-filter="subscriberKind">${filterOptions("目标类型", subscriberKinds, subscriptionFilters.subscriberKind, label)}</select>
      </div>
    </div>
    <div class="entity-filter-tools">
      ${selectionModeButtonHtml("subscriptions", subscriptionSelection, attr)}
      <span class="entity-filter-summary" data-subscription-filter-summary>${filteredRows.length} / ${rows.length}</span>
      <button type="button" class="entity-filter-clear" data-subscription-filter-reset${active ? "" : " disabled"}>清除</button>
      <span class="at-sec-tools-sep" aria-hidden="true"></span>
      <div class="at-view-seg at-sec-layout-seg" id="subViewSeg" role="group" aria-label="订阅视图">
        <span class="at-view-glide" aria-hidden="true"></span>
      <button type="button" class="at-view-btn${viewMode === "routes" ? " active" : ""}" data-sub-view="routes" data-action="set-sub-view-mode" data-id="routes" aria-pressed="${viewMode === "routes"}">路由</button>
      <button type="button" class="at-view-btn${viewMode === "by-publisher" ? " active" : ""}" data-sub-view="by-publisher" data-action="set-sub-view-mode" data-id="by-publisher" aria-pressed="${viewMode === "by-publisher"}">按发布者</button>
      <button type="button" class="at-view-btn${viewMode === "by-target" ? " active" : ""}" data-sub-view="by-target" data-action="set-sub-view-mode" data-id="by-target" aria-pressed="${viewMode === "by-target"}">按目标</button>
      </div>
      <span class="at-sec-tools-sep" aria-hidden="true"></span>
      <div class="at-sec-action-group">
        <button type="button" class="at-ghost-act at-sec-sub-act" data-action="export-subscriptions" title="导出订阅配置">导出</button>
        <button type="button" class="at-ghost-act at-sec-sub-act" data-action="import-subscriptions" title="导入或批量订阅">导入</button>
        <button type="button" class="add-button compact at-sec-add-btn" data-action="create-subscription">+ 添加订阅</button>
      </div>
    </div>
  </div>`;
}

function bindSubscriptionFilters() {
  pageRoot().querySelectorAll("[data-subscription-filter]").forEach(control => {
    if (control.tagName === "INPUT") {
      control.oninput = () => {
        clearTimeout(subscriptionFilterTimer);
        subscriptionFilterTimer = setTimeout(refreshSubscriptionTable, 180);
      };
      control.onkeydown = event => {
        if (event.key !== "Enter") return;
        refreshSubscriptionTable();
      };
    } else {
      control.onchange = () => refreshSubscriptionTable();
    }
  });
  const reset = pageRoot().querySelector("[data-subscription-filter-reset]");
  if (reset) {
    reset.onclick = () => {
      subscriptionFilters.quickPreset = "all";
      subscriptionFilters.publisherPlatform = "";
      subscriptionFilters.publisherKind = "";
      subscriptionFilters.publisherId = "";
      subscriptionFilters.subscriberPlatform = "";
      subscriptionFilters.subscriberKind = "";
      subscriptionFilters.subscriberId = "";
      pageRoot().querySelectorAll("[data-subscription-filter]").forEach(control => control.value = "");
      document.querySelectorAll("[data-sub-quick]").forEach(btn => {
        const active = btn.dataset.subQuick === "all";
        btn.classList.toggle("active", active);
        btn.setAttribute("aria-pressed", active ? "true" : "false");
      });
      syncSubQuickGlide(false);
      if (ctx.ui.syncAdaptiveFilters) ctx.ui.syncAdaptiveFilters(pageRoot());
      refreshSubscriptionTable();
    };
  }
}

function readSubscriptionFilters() {
  clearTimeout(subscriptionFilterTimer);
  pageRoot().querySelectorAll("[data-subscription-filter]").forEach(control => {
    subscriptionFilters[control.dataset.subscriptionFilter] = control.value.trim();
  });
}

function refreshSubscriptionTable(animate = true) {
  const table = $("subscriptionTable");
  if (!table) return;
  readSubscriptionFilters();
  const rows = state.cache.subscriptions || [];
  const filteredRows = filterSubscriptions(rows);
  const mode = subscriptionDisplayMode();
  subscriptionSelection.setVisible(filteredRows.map(row => row.id));
  if (renderedSubscriptions?.source !== rows) {
    const count = String(rows.filter(row => row.filterRules?.length).length);
    document.querySelectorAll('[data-sub-quick="filtered"] small').forEach(node => {
      if (node.textContent !== count) node.textContent = count;
    });
  }
  const unchanged = renderedSubscriptions?.mode === mode &&
    renderedSubscriptions.bulkMode === subscriptionSelection.active &&
    renderedSubscriptions.rows.length === filteredRows.length &&
    filteredRows.every((row, index) => row === renderedSubscriptions.rows[index]);
  if (!unchanged) {
    table.innerHTML = subscriptionTableHtml(filteredRows, mode);
    if (animate) animateFilterResults(table);
    hydrateMediaImages(table).catch(handleError);
    bindSubscriptionBulkSelection();
  }
  syncSubscriptionBulkToolbar();
  renderedSubscriptions = { rows: filteredRows, mode, source: rows, bulkMode: subscriptionSelection.active };
  const summary = pageRoot().querySelector("[data-subscription-filter-summary]");
  const summaryText = `${filteredRows.length} / ${rows.length}`;
  if (summary && summary.textContent !== summaryText) summary.textContent = summaryText;
  const reset = pageRoot().querySelector("[data-subscription-filter-reset]");
  if (reset) reset.disabled = !subscriptionFilterActive();
}

function filterSubscriptions(rows) {
  const preset = subscriptionFilters.quickPreset || "all";
  return (rows || []).filter(row => {
    const publisher = row.publisher || {};
    const subscriber = row.subscriber || {};
    if (preset === "live" && !policyEvents(row.policy).some(isLiveSubscriptionEvent)) return false;
    if (preset === "filtered" && !(row.filterRules || []).length) return false;
    if (preset === "mention" && !mentionEvents(row.policy).length) return false;
    return matchesExact(publisher.platformId, subscriptionFilters.publisherPlatform) &&
      matchesExact(publisher.kind, subscriptionFilters.publisherKind) &&
      matchesAnyContains([publisher.externalId, publisher.name], subscriptionFilters.publisherId) &&
      matchesExact(subscriber.platformId, subscriptionFilters.subscriberPlatform) &&
      matchesExact(subscriber.targetKind, subscriptionFilters.subscriberKind) &&
      matchesAnyContains([subscriber.externalId, subscriber.name], subscriptionFilters.subscriberId);
  });
}

function normalizeSubscriptionFilters(rows) {
  normalizeSubscriptionFilter("publisherPlatform", uniqueValues(rows, row => row.publisher && row.publisher.platformId));
  normalizeSubscriptionFilter("publisherKind", uniqueValues(rows, row => row.publisher && row.publisher.kind));
  normalizeSubscriptionFilter("subscriberPlatform", uniqueValues(rows, row => row.subscriber && row.subscriber.platformId));
  normalizeSubscriptionFilter("subscriberKind", uniqueValues(rows, row => row.subscriber && row.subscriber.targetKind));
}

function normalizeSubscriptionFilter(key, values) {
  if (subscriptionFilters[key] && !values.includes(subscriptionFilters[key])) subscriptionFilters[key] = "";
}

function subscriptionFilterActive() {
  return subscriptionFilters.quickPreset !== "all" || Boolean(
    subscriptionFilters.publisherPlatform ||
    subscriptionFilters.publisherKind ||
    subscriptionFilters.publisherId ||
    subscriptionFilters.subscriberPlatform ||
    subscriptionFilters.subscriberKind ||
    subscriptionFilters.subscriberId
  );
}

async function openSubscriptionExportModal() {
  const rows = await ensureSubscriptions(false);
  const filteredRows = filterSubscriptions(rows);
  const filteredDisabled = filteredRows.length === 0;
  openModal("导出订阅", `
    <div class="subscription-transfer at-dlg-flow">
      <section class="panel full subscription-transfer-card at-dlg-card">
        <div class="at-dlg-section">
          <div class="at-dlg-label-row">
            <label>选择导出范围</label>
            <span class="at-dlg-subhint">仅含订阅关系、事件策略与动态过滤规则</span>
          </div>
          <div class="subscription-export-options at-scope-grid">
            <label class="target-choice at-pick-card is-selected" data-export-scope-card>
              <input type="radio" name="subscriptionExportScope" value="all" checked>
              <span class="at-pick-body">
                <span class="at-pick-top">
                  <strong class="at-pick-name">全部订阅</strong>
                  <span class="at-dlg-count-badge">${rows.length} 条</span>
                </span>
                <span class="at-pick-bio">导出当前系统内所有已生效订阅关系</span>
              </span>
              <span class="at-pick-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
            </label>
            <label class="target-choice at-pick-card${filteredDisabled ? " disabled" : ""}" data-export-scope-card>
              <input type="radio" name="subscriptionExportScope" value="filtered"${filteredDisabled ? " disabled" : ""}>
              <span class="at-pick-body">
                <span class="at-pick-top">
                  <strong class="at-pick-name">当前筛选结果</strong>
                  <span class="at-dlg-count-badge">${filteredRows.length} 条</span>
                </span>
                <span class="at-pick-bio">${filteredDisabled ? "当前筛选无匹配记录" : "仅导出列表中筛选出的订阅关系"}</span>
              </span>
              <span class="at-pick-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
            </label>
          </div>
          <div class="inline-note">导出文件不含头像与头图缓存；再次导入时将由对应插件重新拉取。</div>
        </div>
      </section>
    </div>
  `, async () => {
    const scope = document.querySelector(`input[name="subscriptionExportScope"]:checked`)?.value || "all";
    const ids = scope === "filtered" ? filteredRows.map(row => row.id) : null;
    const payload = ids ? { subscriptionIds: ids } : {};
    const documentData = await api("/subscriptions/export", {
      method: "POST",
      body: JSON.stringify(payload),
    });
    downloadJson(
      documentData,
      `dynamic-bot-subscriptions-${formatDownloadTimestamp(new Date())}.json`,
    );
    closeModal();
    notify(scope === "filtered" ? "当前筛选结果已导出" : "全部订阅已导出", false);
  }, { size: "medium", confirmText: "下载 JSON" });

  document.querySelectorAll(`input[name="subscriptionExportScope"]`).forEach(radio => {
    radio.onchange = () => {
      document.querySelectorAll("[data-export-scope-card]").forEach(card => {
        card.classList.toggle("is-selected", !!card.querySelector("input:checked"));
      });
    };
  });
}

function openSubscriptionImportModal() {
  openModal("导入 / 批量订阅", `
    <div class="subscription-transfer at-dlg-flow">
      <section class="panel full subscription-transfer-card at-dlg-card">
        <div class="at-dlg-section">
          <div class="at-dlg-label-row">
            <label for="subscriptionImportFormat">导入格式</label>
            <span class="at-dlg-subhint">支持新版 JSON 与旧版 Mirai YAML</span>
          </div>
          <select id="subscriptionImportFormat" class="at-dlg-native-sync">
            <option value="JSON">dynamic-bot JSON</option>
            <option value="LEGACY_DYNAMIC_YAML">bilibili-dynamic-mirai-plugin YAML</option>
          </select>
          <div class="at-dlg-pills" id="subImportFormatPills" role="group" aria-label="导入格式">
            <span class="at-dlg-glide" aria-hidden="true"></span>
            <button type="button" class="at-dlg-pill active" data-import-fmt="JSON" aria-pressed="true">dynamic-bot JSON</button>
            <button type="button" class="at-dlg-pill" data-import-fmt="LEGACY_DYNAMIC_YAML" aria-pressed="false">旧版 Mirai YAML</button>
          </div>
        </div>

        <div class="at-dlg-section">
          <label class="at-dropzone" id="subImportDropzone" for="subscriptionImportFile">
            <input type="file" id="subscriptionImportFile" accept="application/json,.json,.yml,.yaml" class="at-dropzone-input">
            <span class="at-dropzone-ico" aria-hidden="true">
              <svg class="ui-svg-icon" viewBox="0 0 24 24"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>
            </span>
            <span class="at-dropzone-copy">
              <strong id="subImportFileName">点击选择或拖拽导入文件到此处</strong>
              <span>支持 .json / .yml / .yaml 文件，也可直接在下方粘贴文本</span>
            </span>
          </label>
        </div>

        <div class="at-dlg-section">
          <div class="at-dlg-label-row">
            <label id="subscriptionImportTextLabel" for="subscriptionImportText">粘贴 JSON</label>
          </div>
          <textarea id="subscriptionImportText" class="subscription-import-text" placeholder="可以粘贴导出的 dynamic-bot 订阅 JSON"></textarea>
        </div>

        <div class="at-dlg-dual-row">
          <div class="publisher-follow-option at-toggle-card is-active" id="subImportFetchCard">
            <div class="publisher-follow-copy">
              <strong>拉取资料</strong>
              <span>同步发布者头像与目标名称</span>
            </div>
            <label class="config-switch-control" for="subscriptionImportFetchProfiles">
              <input type="checkbox" id="subscriptionImportFetchProfiles" checked>
              <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
            </label>
          </div>
          <div class="publisher-follow-option at-toggle-card is-active" id="subImportFollowCard">
            <div class="publisher-follow-copy">
              <strong>自动关注发布者</strong>
              <span>导入后在源平台关注对应账号</span>
            </div>
            <label class="config-switch-control" for="subscriptionImportAutoFollow">
              <input type="checkbox" id="subscriptionImportAutoFollow" checked>
              <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
            </label>
          </div>
        </div>

        <div id="subscriptionImportSummary" class="batch-result" hidden></div>
        <div id="subscriptionImportNote" class="inline-note">导入不是全局事务：单条失败不会影响其他订阅。</div>
      </section>
      <div id="subscriptionImportResult" class="batch-result" hidden></div>
    </div>
  `, async () => {
    const result = await submitSubscriptionImport();
    invalidate("dashboard", "subscriptions", "publishers", "subscribers");
    await loadSubscriptions(true);
    const warningLines = subscriptionImportWarnings(result);
    if (result.failed > 0 || warningLines.length) {
      renderSubscriptionImportResult(result);
    }
    if (result.failed > 0) {
      throw new Error(`导入完成，但有 ${result.failed} 条失败`);
    }
    if (warningLines.length) {
      notify("导入完成，存在提示信息，请查看结果明细", false);
      return;
    }
    closeModal();
    notify(`导入完成：创建 ${result.created}，更新 ${result.updated}`, false);
  }, { size: "subscription", confirmText: "开始导入" });

  const fileInput = $("subscriptionImportFile");
  const textInput = $("subscriptionImportText");
  const formatSelect = $("subscriptionImportFormat");
  const fmtBar = $("subImportFormatPills");
  const dropzone = $("subImportDropzone");
  const refreshSummary = () => renderSubscriptionImportSummary();

  const loadFile = async file => {
    if (!file) return;
    $("subImportFileName").textContent = `已加载：${file.name}`;
    dropzone?.classList.add("has-file");
    if (/\.(ya?ml)$/i.test(file.name)) {
      formatSelect.value = "LEGACY_DYNAMIC_YAML";
      syncFormatPills("LEGACY_DYNAMIC_YAML", true);
    } else if (/\.json$/i.test(file.name)) {
      formatSelect.value = "JSON";
      syncFormatPills("JSON", true);
    }
    textInput.value = await file.text();
    refreshSummary();
  };

  const syncFormatPills = (fmt, animate = true) => {
    fmtBar?.querySelectorAll("[data-import-fmt]").forEach(b => {
      const active = b.dataset.importFmt === fmt;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(fmtBar, !animate);
    refreshSubscriptionImportFormatUi();
    refreshSummary();
  };

  fmtBar?.querySelectorAll("[data-import-fmt]").forEach(btn => {
    btn.onclick = () => {
      formatSelect.value = btn.dataset.importFmt;
      syncFormatPills(btn.dataset.importFmt, true);
    };
  });

  fileInput.onchange = () => loadFile(fileInput.files && fileInput.files[0]);
  if (dropzone) {
    ["dragenter", "dragover"].forEach(ev => dropzone.addEventListener(ev, e => {
      e.preventDefault();
      dropzone.classList.add("is-dragover");
    }));
    ["dragleave", "drop"].forEach(ev => dropzone.addEventListener(ev, e => {
      e.preventDefault();
      dropzone.classList.remove("is-dragover");
    }));
    dropzone.addEventListener("drop", e => {
      const file = e.dataTransfer?.files?.[0];
      if (file) loadFile(file);
    });
  }
  formatSelect.onchange = () => syncFormatPills(formatSelect.value, true);
  textInput.oninput = refreshSummary;
  $("subscriptionImportFetchProfiles").onchange = () => {
    $("subImportFetchCard")?.classList.toggle("is-active", $("subscriptionImportFetchProfiles").checked);
    refreshSummary();
  };
  $("subscriptionImportAutoFollow").onchange = () => {
    $("subImportFollowCard")?.classList.toggle("is-active", $("subscriptionImportAutoFollow").checked);
  };
  refreshSubscriptionImportFormatUi();
  requestAnimationFrame(() => syncDialogGlide(fmtBar, true));
}

async function submitSubscriptionImport() {
  const format = subscriptionImportFormat();
  if (format === "LEGACY_DYNAMIC_YAML") {
    const content = subscriptionImportRawText();
    return api("/subscriptions/import/legacy-dynamic-yaml", {
      method: "POST",
      body: JSON.stringify({ content, importOptions: subscriptionImportOptions() }),
    });
  }
  const parsedDocument = parseSubscriptionImportText();
  const documentData = withSubscriptionImportOptions(parsedDocument);
  return api("/subscriptions/import", {
    method: "POST",
    body: JSON.stringify(documentData),
  });
}

function subscriptionImportFormat() {
  return $("subscriptionImportFormat")?.value || "JSON";
}

function subscriptionImportRawText() {
  const text = $("subscriptionImportText")?.value.trim();
  if (!text) throw new Error("请先选择文件或粘贴导入内容");
  return text;
}

function refreshSubscriptionImportFormatUi() {
  const legacy = subscriptionImportFormat() === "LEGACY_DYNAMIC_YAML";
  const labelNode = $("subscriptionImportTextLabel");
  const input = $("subscriptionImportText");
  const note = $("subscriptionImportNote");
  if (labelNode) labelNode.textContent = legacy ? "粘贴旧版 YAML" : "粘贴 JSON";
  if (input) input.placeholder = legacy
    ? "粘贴 bilibili-dynamic-mirai-plugin 的订阅 YAML"
    : "可以粘贴导出的 dynamic-bot 订阅 JSON";
  if (note) note.textContent = legacy
    ? "旧版 mirai YAML 会导入 dynamic 订阅、过滤和群 @全体；dynamic.0 会作为全局联系人展开。"
    : "导入不是全局事务：单条失败不会影响其他订阅。";
}

function parseSubscriptionImportText() {
  const text = subscriptionImportRawText();
  let documentData;
  try {
    documentData = JSON.parse(text);
  } catch (error) {
    throw new Error("JSON 格式无效，请检查后重试");
  }
  if (!documentData || documentData.schemaVersion !== 2 || !Array.isArray(documentData.subscriptions)) {
    throw new Error("订阅导入文件格式无效");
  }
  return documentData;
}

function withPublisherLookupMode(documentData, mode) {
  return {
    ...documentData,
    subscriptions: (documentData.subscriptions || []).map(item => ({
      ...item,
      publisherLookupMode: item.publisherLookupMode || mode,
    })),
  };
}

function withSubscriptionImportOptions(documentData) {
  const { fetchProfiles, autoFollowPublishers } = subscriptionImportOptions();
  const next = {
    ...documentData,
    importOptions: {
      ...(documentData.importOptions || {}),
      fetchProfiles,
      autoFollowPublishers,
    },
  };
  return fetchProfiles ? next : withPublisherLookupMode(next, "PLACEHOLDER");
}

function subscriptionImportOptions() {
  return {
    fetchProfiles: $("subscriptionImportFetchProfiles")?.checked !== false,
    autoFollowPublishers: $("subscriptionImportAutoFollow")?.checked !== false,
  };
}

function renderSubscriptionImportSummary() {
  const node = $("subscriptionImportSummary");
  if (!node) return;
  if (subscriptionImportFormat() === "LEGACY_DYNAMIC_YAML") {
    const text = $("subscriptionImportText")?.value.trim();
    if (!text) {
      node.hidden = true;
      node.innerHTML = "";
      node.classList.remove("error");
      return;
    }
    const summary = summarizeLegacyDynamicYamlText(text);
    node.hidden = false;
    node.classList.toggle("error", !!summary.error);
    node.innerHTML = summary.error
      ? `<strong>${esc(summary.error)}</strong>`
      : `<strong>旧版 YAML 待导入</strong><ul>
          <li>预计订阅 ${summary.subscriptionCount} 条，发布者 ${summary.publisherCount} 个，QQ 群 ${summary.groupCount} 个，QQ 好友 ${summary.userCount} 个</li>
          <li>dynamic.0 会展开到每个发布者；旧名称和主题色会作为占位资料导入</li>
        </ul>`;
    return;
  }
  const raw = $("subscriptionImportText")?.value.trim();
  if (!raw) {
    node.hidden = true;
    node.innerHTML = "";
    node.classList.remove("error");
    return;
  }
  let documentData;
  try {
    documentData = parseSubscriptionImportText();
  } catch (error) {
    node.hidden = false;
    node.classList.add("error");
    node.innerHTML = `<strong>${esc(error.message || String(error))}</strong>`;
    return;
  }
  const summary = summarizeSubscriptionDocument(documentData);
  node.hidden = false;
  node.classList.remove("error");
  node.innerHTML = `<strong>解析成功</strong><ul>
    <li>订阅 ${summary.subscriptionCount} 条，发布者 ${summary.publisherCount} 个，消息目标 ${summary.targetCount} 个</li>
    <li>动态过滤规则 ${summary.filterRuleCount} 条</li>
    <li>${$("subscriptionImportFetchProfiles")?.checked === false ? "不会拉取资料，缺失的发布者和目标会使用 ID 占位" : "会批量拉取发布者和目标资料"}</li>
    <li>导入后已有订阅会更新规则，并替换对应过滤规则</li>
    <li>新发布者会恢复导入的绘图布局和主题色，已有发布者保留本地设置</li>
  </ul>`;
}

function summarizeLegacyDynamicYamlText(text) {
  const lines = String(text || "").split(/\r?\n/);
  let inDynamic = false;
  let currentUid = "";
  let inContacts = false;
  const publisherIds = new Set();
  const contactsByUid = new Map();
  const groupIds = new Set();
  const userIds = new Set();
  for (const line of lines) {
    if (/^dynamic\s*:\s*$/.test(line)) {
      inDynamic = true;
      currentUid = "";
      inContacts = false;
      continue;
    }
    if (!inDynamic) continue;
    const topLevel = /^([^\s#][^:]*):\s*$/.exec(line);
    if (topLevel && topLevel[1] !== "dynamic") break;
    const uidMatch = /^\s{2}([0-9]+)\s*:\s*$/.exec(line);
    if (uidMatch) {
      currentUid = uidMatch[1];
      inContacts = false;
      if (currentUid !== "0") publisherIds.add(currentUid);
      if (!contactsByUid.has(currentUid)) contactsByUid.set(currentUid, new Set());
      continue;
    }
    if (!currentUid) continue;
    if (/^\s{4}contacts\s*:\s*$/.test(line)) {
      inContacts = true;
      continue;
    }
    if (inContacts) {
      const contactMatch = /^\s{6}-\s*['"]?(-?\d+)['"]?\s*$/.exec(line);
      if (contactMatch) {
        const contact = contactMatch[1];
        const targetId = contact.replace(/^-/, "");
        if (!targetId) continue;
        contactsByUid.get(currentUid)?.add(contact);
      } else if (/^\s{4}\S/.test(line)) {
        inContacts = false;
      }
    }
  }
  let subscriptionCount = 0;
  const globalContacts = contactsByUid.get("0") || new Set();
  publisherIds.forEach(uid => {
    const contacts = new Set([...(globalContacts || []), ...((contactsByUid.get(uid) || new Set()))]);
    contacts.forEach(contact => {
      const targetId = contact.replace(/^-/, "");
      if (!targetId) return;
      subscriptionCount += 1;
      if (contact.startsWith("-")) groupIds.add(targetId); else userIds.add(targetId);
    });
  });
  if (!publisherIds.size || !subscriptionCount) {
    return { error: "没有识别到可导入的 dynamic 订阅" };
  }
  return {
    subscriptionCount,
    publisherCount: publisherIds.size,
    groupCount: groupIds.size,
    userCount: userIds.size,
  };
}

function summarizeSubscriptionDocument(documentData) {
  const subscriptions = Array.isArray(documentData.subscriptions) ? documentData.subscriptions : [];
  const publishers = new Set();
  const targets = new Set();
  let filterRuleCount = 0;
  subscriptions.forEach(item => {
    const publisher = item.publisher || {};
    const target = item.target || {};
    publishers.add([publisher.platformId, publisher.kind || "USER", publisher.externalId].join(":"));
    targets.add([target.platformId, target.targetKind, target.externalId, target.scopeId || "", target.threadId || ""].join(":"));
    filterRuleCount += Array.isArray(item.filterRules) ? item.filterRules.length : 0;
  });
  return {
    subscriptionCount: subscriptions.length,
    publisherCount: publishers.size,
    targetCount: targets.size,
    filterRuleCount,
  };
}

function renderSubscriptionImportResult(result) {
  const node = $("subscriptionImportResult");
  if (!node) return;
  const failedItems = (result.items || []).filter(item => item.status === "FAILED");
  const warningLines = subscriptionImportWarnings(result).slice(0, 12);
  node.hidden = false;
  node.classList.toggle("error", failedItems.length > 0);
  node.classList.toggle("success", failedItems.length === 0);
  node.innerHTML = `<strong>导入结果：创建 ${result.created}，更新 ${result.updated}，失败 ${result.failed}</strong>${
    failedItems.length || warningLines.length
      ? `<ul>${warningLines.map(line => `<li>${esc(line)}</li>`).join("")}${failedItems.map(item =>
        `<li>第 ${Number(item.index) + 1} 条：${esc(item.message || "导入失败")}</li>`
      ).join("")}</ul>`
      : ""
  }`;
}

function subscriptionImportWarnings(result) {
  const warnings = [...(result.warnings || [])];
  (result.items || []).forEach(item => {
    (item.warnings || []).forEach(line => {
      warnings.push(`第 ${Number(item.index) + 1} 条：${line}`);
    });
  });
  return warnings;
}

async function importSubscriptionDocument(documentData) {
  const result = await api("/subscriptions/import", {
    method: "POST",
    body: JSON.stringify(documentData),
  });
  invalidate("dashboard", "subscriptions", "publishers", "subscribers");
  await loadSubscriptions(true);
  return result;
}

function downloadJson(data, filename) {
  const blob = new Blob([JSON.stringify(data, null, 2)], { type: "application/json;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 0);
}

function formatDownloadTimestamp(date) {
  const pad = value => String(value).padStart(2, "0");
  return `${date.getFullYear()}${pad(date.getMonth() + 1)}${pad(date.getDate())}-${pad(date.getHours())}${pad(date.getMinutes())}${pad(date.getSeconds())}`;
}

function parseManualIds(raw) {
  const seen = new Set();
  const ids = [];
  String(raw || "")
    .split(/[\s,，、;；]+/)
    .map(s => s.trim())
    .filter(Boolean)
    .forEach(id => {
      if (seen.has(id)) return;
      seen.add(id);
      ids.push(id);
    });
  return ids;
}

function filterRuleComposerHtml(prefix, { editable = false } = {}) {
  return `
    <div class="at-rule-composer at-rf-workbench" id="${attr(prefix)}FilterComposer" data-rule-composer="${attr(prefix)}" data-rf-tone="block">
      <div class="at-rf-upper">
        <div class="at-rf-upper-left">
          <span class="at-rf-tier-lbl"><i class="at-rf-step">1</i>策略</span>
          <select id="${attr(prefix)}FilterAction" class="at-dlg-native-sync">
            <option value="BLOCK">黑名单</option>
            <option value="ALLOW">白名单</option>
          </select>
          <div class="at-dlg-pills at-compact-pills at-rule-action-pills" id="${attr(prefix)}FilterActionPills" role="group" aria-label="过滤名单策略">
            <span class="at-dlg-glide" aria-hidden="true"></span>
            <button type="button" class="at-dlg-pill tone-bad active" data-rf-action="BLOCK" aria-pressed="true">黑名单 · 阻止</button>
            <button type="button" class="at-dlg-pill tone-ok" data-rf-action="ALLOW" aria-pressed="false">白名单 · 放行</button>
          </div>
        </div>
        <span class="at-rf-tier-hint" id="${attr(prefix)}FilterActionHint">命中即拦截投递</span>
      </div>

      <div class="at-rf-cascade-stem" aria-hidden="true">
        <span class="at-rf-cascade-arrow">
          <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="6 9 12 15 18 9"/></svg>
        </span>
      </div>

      <div class="at-rf-subarea" id="${attr(prefix)}FilterSubarea">
        ${editable ? `<div class="at-rf-edit-banner" id="${attr(prefix)}FilterEditBanner" hidden>
          <span class="at-rf-edit-label">
            <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z"/></svg>
            <span id="${attr(prefix)}FilterEditSummary">正在编辑规则</span>
          </span>
          <button type="button" class="at-rf-edit-cancel" id="${attr(prefix)}FilterEditCancel">取消编辑</button>
        </div>` : ""}

        <div class="at-rf-subhead">
          <div class="at-rf-subhead-tabs">
            <select id="${attr(prefix)}FilterType" class="at-dlg-native-sync">
              <option value="HAS_ELEMENT">内容元素</option>
              <option value="TEXT_MATCH">文本匹配</option>
            </select>
            <select id="${attr(prefix)}FilterMatchMode" class="at-dlg-native-sync">
              <option value="CONTAINS">包含关键词</option>
              <option value="REGEX">正则表达式</option>
            </select>
            <div class="at-dlg-pills at-compact-pills at-rule-mode-pills" id="${attr(prefix)}FilterModePills" role="group" aria-label="匹配方式">
              <span class="at-dlg-glide" aria-hidden="true"></span>
              <button type="button" class="at-dlg-pill active" data-rf-mode="ELEMENT" aria-pressed="true">内容元素</button>
              <button type="button" class="at-dlg-pill" data-rf-mode="CONTAINS" aria-pressed="false">关键词</button>
              <button type="button" class="at-dlg-pill" data-rf-mode="REGEX" aria-pressed="false">正则表达式</button>
            </div>
          </div>
          <span class="at-rf-sub-scope-tag" id="${attr(prefix)}FilterSubScope">新增至黑名单</span>
        </div>

        <div class="at-rf-subbody" id="${attr(prefix)}FilterSubbody">
          <div id="${attr(prefix)}FilterElementWrap" class="at-element-quick-grid">
            <div class="at-dlg-native-sync at-classic-el-row">
              <select id="${attr(prefix)}FilterElement">${blockKinds.map(([v, t]) => `<option value="${v}">${t}</option>`).join("")}</select>
              <button type="button" class="secondary compact" id="${attr(prefix)}FilterElementAdd">添加元素规则</button>
            </div>
            <div class="at-element-chips" id="${attr(prefix)}FilterElementChips">
              ${blockKinds.map(([v, t]) => `<button type="button" class="at-element-chip" data-rf-el="${attr(v)}"><i class="at-el-ico">+</i><span>${esc(t)}</span></button>`).join("")}
            </div>
            ${editable ? `<div class="at-rf-el-edit-bar" id="${attr(prefix)}FilterElEditBar" hidden>
              <span class="at-rf-tier-hint">已选元素：<b id="${attr(prefix)}FilterElSelectedText">${esc(blockKinds[0]?.[1] || "")}</b></span>
              <button type="button" class="primary compact at-rule-add-btn" id="${attr(prefix)}FilterElSave">保存修改</button>
            </div>` : ""}
          </div>

          <div id="${attr(prefix)}FilterTextWrap" class="at-rule-text-wrap" hidden>
            <div class="at-rule-text-row">
              <input id="${attr(prefix)}FilterText" placeholder="输入关键词，按 Enter 添加" autocomplete="off">
              <button type="button" class="at-case-toggle is-on" id="${attr(prefix)}FilterIgnoreCase" title="当前：忽略大小写（点击切换）" aria-pressed="true">Aa</button>
              <button type="button" class="secondary compact at-rule-add-btn" id="${attr(prefix)}FilterAdd">+ 添加至黑名单</button>
            </div>
          </div>
        </div>
      </div>
    </div>`;
}

function wireFilterRuleComposer(prefix, handlers) {
  const onSave = typeof handlers === "function" ? handlers : handlers?.onSave;
  const onAfterSave = typeof handlers === "object" ? handlers?.onAfterSave : null;
  const onCancelEdit = typeof handlers === "object" ? handlers?.onCancelEdit : null;
  const onError = typeof handlers === "object" ? handlers?.onError : null;

  const composer = $(`${prefix}FilterComposer`);
  const subScope = $(`${prefix}FilterSubScope`);
  const subBody = $(`${prefix}FilterSubbody`);
  const editBanner = $(`${prefix}FilterEditBanner`);
  const editSummary = $(`${prefix}FilterEditSummary`);
  const editCancelBtn = $(`${prefix}FilterEditCancel`);
  const actionSelect = $(`${prefix}FilterAction`);
  const actionHint = $(`${prefix}FilterActionHint`);
  const typeSelect = $(`${prefix}FilterType`);
  const matchModeSelect = $(`${prefix}FilterMatchMode`);
  const actionBar = $(`${prefix}FilterActionPills`);
  const modeBar = $(`${prefix}FilterModePills`);
  const elementWrap = $(`${prefix}FilterElementWrap`);
  const elementSelect = $(`${prefix}FilterElement`);
  const elementChips = $(`${prefix}FilterElementChips`);
  const elementEditBar = $(`${prefix}FilterElEditBar`);
  const elementSelectedText = $(`${prefix}FilterElSelectedText`);
  const elementSaveBtn = $(`${prefix}FilterElSave`);
  const textWrap = $(`${prefix}FilterTextWrap`);
  const textInput = $(`${prefix}FilterText`);
  const caseToggle = $(`${prefix}FilterIgnoreCase`);
  const addBtn = $(`${prefix}FilterAdd`);

  let currentMode = "ELEMENT";
  let ignoreCase = true;
  let editingKey = null;
  let selectedElKind = blockKinds[0]?.[0] || "TEXT";
  let existingRules = [];

  const syncToneAndCta = () => {
    const isAllow = actionSelect.value === "ALLOW";
    const isEditing = editingKey !== null;
    if (composer) {
      composer.setAttribute("data-rf-tone", isEditing ? "edit" : (isAllow ? "allow" : "block"));
    }
    if (subScope) {
      subScope.textContent = isEditing
        ? (isAllow ? "编辑 → 白名单" : "编辑 → 黑名单")
        : (isAllow ? "新增至白名单" : "新增至黑名单");
    }
    if (addBtn) {
      addBtn.textContent = isEditing ? "保存修改" : (isAllow ? "+ 添加至白名单" : "+ 添加至黑名单");
      addBtn.classList.toggle("primary", isEditing);
      addBtn.classList.toggle("secondary", !isEditing);
    }
  };

  const updateActionUi = (animate = true) => {
    const val = actionSelect.value === "ALLOW" ? "ALLOW" : "BLOCK";
    actionSelect.value = val;
    if (actionHint) actionHint.textContent = val === "ALLOW" ? "仅放行命中白名单的动态" : "命中即拦截投递";
    actionBar?.querySelectorAll("[data-rf-action]").forEach(btn => {
      const active = btn.dataset.rfAction === val;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(actionBar, !animate);
    syncToneAndCta();
    syncElementChipsState();
  };

  const updateCaseUi = () => {
    if (!caseToggle) return;
    caseToggle.classList.toggle("is-on", ignoreCase);
    caseToggle.setAttribute("aria-pressed", ignoreCase ? "true" : "false");
    caseToggle.title = ignoreCase ? "当前：忽略大小写（点击切换为区分大小写）" : "当前：区分大小写（点击切换为忽略大小写）";
  };

  const syncElementChipsState = () => {
    const curAction = actionSelect.value === "ALLOW" ? "ALLOW" : "BLOCK";
    const addedSet = new Set(
      (existingRules || [])
        .filter(r => filterRuleAction(r) === curAction && r?.condition?.type === "HAS_ELEMENT")
        .map(r => r.condition.kind)
    );
    elementChips?.querySelectorAll("[data-rf-el]").forEach(chip => {
      const kind = chip.dataset.rfEl;
      const isEditingSelected = editingKey !== null && currentMode === "ELEMENT" && selectedElKind === kind;
      const isAdded = editingKey === null && addedSet.has(kind);
      chip.classList.toggle("is-selected", isEditingSelected);
      chip.classList.toggle("is-added", isAdded);
      const ico = chip.querySelector(".at-el-ico");
      if (ico) ico.textContent = isEditingSelected || isAdded ? "✓" : "+";
    });
    if (elementSelectedText) elementSelectedText.textContent = label(selectedElKind);
  };

  const updateModeUi = (mode, animate = true) => {
    const changed = currentMode !== mode;
    currentMode = ["ELEMENT", "CONTAINS", "REGEX"].includes(mode) ? mode : "ELEMENT";
    const isElement = currentMode === "ELEMENT";
    typeSelect.value = isElement ? "HAS_ELEMENT" : "TEXT_MATCH";
    if (!isElement && matchModeSelect) matchModeSelect.value = currentMode;
    elementWrap.hidden = !isElement;
    textWrap.hidden = isElement;
    if (elementEditBar) elementEditBar.hidden = !(isElement && editingKey !== null);
    if (textInput) {
      textInput.classList.toggle("mono", currentMode === "REGEX");
      textInput.placeholder = currentMode === "REGEX"
        ? "输入正则表达式，如 ^(转抽|抽奖)"
        : "输入需匹配的关键词，按 Enter 添加";
    }
    modeBar?.querySelectorAll("[data-rf-mode]").forEach(btn => {
      const active = btn.dataset.rfMode === currentMode;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(modeBar, !animate);
    if (animate && changed && subBody) {
      subBody.classList.remove("at-subbody-swap");
      subBody.getBoundingClientRect();
      subBody.classList.add("at-subbody-swap");
    }
    syncElementChipsState();
    if (!isElement && animate) textInput?.focus();
  };

  const setEditingUi = (key, rule) => {
    editingKey = key;
    const isEditing = key !== null;
    composer?.classList.toggle("is-editing", isEditing);
    if (editBanner) editBanner.hidden = !isEditing;
    if (elementEditBar) elementEditBar.hidden = !(isEditing && currentMode === "ELEMENT");
    if (isEditing && rule) {
      const act = filterRuleAction(rule) === "ALLOW" ? "ALLOW" : "BLOCK";
      actionSelect.value = act;
      updateActionUi(true);
      const cond = rule.condition || {};
      if (cond.type === "HAS_ELEMENT") {
        selectedElKind = cond.kind || blockKinds[0]?.[0] || "TEXT";
        if (elementSelect) elementSelect.value = selectedElKind;
        updateModeUi("ELEMENT", true);
      } else {
        const mode = (cond.type === "TEXT_REGEX" || String(cond.mode || "").toUpperCase() === "REGEX") ? "REGEX" : "CONTAINS";
        ignoreCase = cond.ignoreCase !== undefined ? !!cond.ignoreCase : mode !== "REGEX";
        updateCaseUi();
        if (textInput) textInput.value = cond.text || cond.value || cond.pattern || "";
        updateModeUi(mode, true);
      }
      if (editSummary) {
        editSummary.textContent = `正在编辑：${act === "ALLOW" ? "白名单" : "黑名单"} · ${filterConditionText(rule.condition)}`;
      }
    }
    syncToneAndCta();
    syncElementChipsState();
  };

  const cancelEdit = (notifyParent = true) => {
    if (editingKey === null) return;
    setEditingUi(null, null);
    if (textInput) textInput.value = "";
    if (notifyParent && onCancelEdit) onCancelEdit();
  };

  const commitRule = async rule => {
    if (!onSave) return;
    const keyBefore = editingKey;
    await onSave(rule, keyBefore);
    if (keyBefore !== null) {
      setEditingUi(null, null);
      if (onAfterSave) onAfterSave(rule, keyBefore);
    }
    if (textInput && currentMode !== "ELEMENT") {
      textInput.value = "";
      if (keyBefore === null) textInput.focus();
    }
  };

  actionBar?.querySelectorAll("[data-rf-action]").forEach(btn => {
    btn.onclick = () => {
      actionSelect.value = btn.dataset.rfAction;
      updateActionUi(true);
    };
  });

  modeBar?.querySelectorAll("[data-rf-mode]").forEach(btn => {
    btn.onclick = () => {
      const next = btn.dataset.rfMode;
      if (editingKey === null) {
        ignoreCase = next !== "REGEX";
        updateCaseUi();
      }
      updateModeUi(next, true);
    };
  });

  if (caseToggle) {
    caseToggle.onclick = () => {
      ignoreCase = !ignoreCase;
      updateCaseUi();
    };
  }

  if (editCancelBtn) {
    editCancelBtn.onclick = () => cancelEdit(true);
  }

  elementChips?.querySelectorAll("[data-rf-el]").forEach(chip => {
    chip.onclick = async () => {
      try {
        selectedElKind = chip.dataset.rfEl;
        if (elementSelect) elementSelect.value = selectedElKind;
        if (editingKey !== null) {
          syncElementChipsState();
          return;
        }
        await commitRule({
          action: actionSelect.value || "BLOCK",
          condition: { type: "HAS_ELEMENT", kind: selectedElKind },
        });
        chip.classList.remove("at-pop");
        chip.getBoundingClientRect();
        chip.classList.add("at-pop");
      } catch (err) {
        if (onError) onError(err);
      }
    };
  });

  if (elementSaveBtn) {
    elementSaveBtn.onclick = async () => {
      try {
        await commitRule({
          action: actionSelect.value || "BLOCK",
          condition: { type: "HAS_ELEMENT", kind: selectedElKind },
        });
      } catch (err) {
        if (onError) onError(err);
      }
    };
  }

  const submitTextRule = async () => {
    try {
      const text = textInput.value.trim();
      if (!text) throw new Error(currentMode === "REGEX" ? "请填写正则表达式" : "请填写过滤关键词");
      // The server validates and evaluates rules with the JVM regex dialect.
      const mode = currentMode === "REGEX" ? "REGEX" : "CONTAINS";
      await commitRule({
        action: actionSelect.value || "BLOCK",
        condition: { type: "TEXT_MATCH", mode, text, ignoreCase },
      });
    } catch (err) {
      if (onError) onError(err);
    }
  };

  const elAddBtn = $(`${prefix}FilterElementAdd`);
  if (elAddBtn) {
    elAddBtn.onclick = async () => {
      try {
        const kind = elementSelect?.value || "TEXT";
        await commitRule({
          action: actionSelect.value || "BLOCK",
          condition: { type: "HAS_ELEMENT", kind },
        });
      } catch (err) {
        if (onError) onError(err);
      }
    };
  }

  if (addBtn) addBtn.onclick = submitTextRule;
  if (textInput) {
    textInput.onkeydown = event => {
      if (event.isComposing) {
        event.stopPropagation();
        return;
      }
      if (event.key === "Escape" && editingKey !== null) {
        event.preventDefault();
        event.stopPropagation();
        cancelEdit(true);
        return;
      }
      if (event.key !== "Enter") return;
      event.preventDefault();
      submitTextRule();
    };
  }
  typeSelect.onchange = () => updateModeUi(typeSelect.value === "HAS_ELEMENT" ? "ELEMENT" : (matchModeSelect?.value || "CONTAINS"), true);
  if (matchModeSelect) {
    matchModeSelect.onchange = () => {
      if (typeSelect.value === "TEXT_MATCH") updateModeUi(matchModeSelect.value, true);
    };
  }

  updateCaseUi();
  updateActionUi(false);
  updateModeUi("ELEMENT", false);
  requestAnimationFrame(() => {
    syncDialogGlide(actionBar, true);
    syncDialogGlide(modeBar, true);
  });

  return {
    startEdit(key, rule) {
      setEditingUi(key, rule);
    },
    cancelEdit,
    syncExistingRules(rules) {
      existingRules = Array.isArray(rules) ? rules : [];
      syncElementChipsState();
    },
    getEditingKey() {
      return editingKey;
    },
  };
}

async function openCreateSubscription(preselect = null) {
  const modalSeq = ++createSubscriptionModalSeq;
  const sourcePage = pageRoot();
  let modalClosed = false;
  const isModalActive = () => !modalClosed && createSubscriptionModalSeq === modalSeq && !!$("subNewTargetCandidateList");
  await ensureSubscriptions(false);
  if (!state.cache.publishers) state.cache.publishers = await api("/publishers");
  const existingTargets = await loadSubscriberTargets(false);
  const targetPlatforms = await loadSubscriberTargetPlatforms(false);
  const fallbackTargets = targetPlatforms.length ? targetPlatforms : [{ platformId: "qq", pluginName: "手动", supportedTypes: ["GROUP", "USER"] }];
  const publisherPlatforms = await ensurePublisherPlatforms(false);
  if (state.page !== "subscriptions" || sourcePage !== pageRoot() || modalSeq !== createSubscriptionModalSeq) return;
  const pubPlatRows = publisherPlatforms.length ? publisherPlatforms : [{ platformId: "bilibili", pluginName: "Bilibili", supportsLive: true }];
  const existingPublishers = state.cache.publishers || [];
  const targetMode = existingTargets.length ? "existing" : "new";
  const publisherMode = existingPublishers.length ? "existing" : "new";
  const initialPublisherPlatform = publisherMode === "existing" ? "" : pubPlatRows[0]?.platformId;
  const initialSupportsLive = publisherPlatformSupportsLive(initialPublisherPlatform);
  let targetController;
  let publisherCandidates = [];
  let createFilterRules = [];

  openModal("添加订阅", `
    <div class="subscription-create subscription-create-subscription at-sub-composer at-sub-allinone">
      <div class="at-binding-bar" id="subBindingPreview" aria-live="polite"></div>

      <div class="at-sub-board">
        <section class="at-sub-quad is-pub">
          <div class="at-pane-head">
            <div class="at-pane-title">
              <span class="at-pane-step">1</span>
              <h2>选择发布者</h2>
              <span class="at-selected-pill" id="subPubCountPill" hidden>0</span>
            </div>
            <div class="at-pane-head-tools">
              <div class="at-dlg-pills at-compact-pills" id="subPubModePills" role="group" aria-label="发布者来源">
                <span class="at-dlg-glide" aria-hidden="true"></span>
                <button type="button" class="at-dlg-pill${publisherMode === "existing" ? " active" : ""}" data-sub-pub-mode="existing"${existingPublishers.length === 0 ? " disabled" : ""}>已有 (${existingPublishers.length})</button>
                <button type="button" class="at-dlg-pill${publisherMode === "new" ? " active" : ""}" data-sub-pub-mode="new">新增发布者</button>
              </div>
              <button type="button" class="secondary compact choice-tool-button choice-clear-button" id="subExistingPublisherClear">清空</button>
            </div>
            <div class="at-dlg-native-sync">
              ${subscriptionModeSwitch("subPublisherMode", [
                { value: "existing", text: "已有发布者", checked: publisherMode === "existing", disabled: existingPublishers.length === 0 },
                { value: "new", text: "新增发布者", checked: publisherMode === "new" },
              ])}
            </div>
          </div>

          <div id="subExistingPublisherBlock" class="at-pane-body">
            <div class="at-pane-search">
              <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
              <input id="subPublisherSearch" placeholder="筛选已有发布者名称或 UID…" autocomplete="off">
            </div>
            <div id="subExistingPublisherList" class="target-choice-list at-choice-scroll">${existingPublishers.length
              ? existingPublishers.map((publisher, index) => existingPublisherChoiceHtml(publisher, index, Number(preselect?.publisherId) === Number(publisher.id))).join("")
              : `<div class="empty">还没有发布者，请切换到「新增发布者」。</div>`}</div>
          </div>

          <div id="subNewPublisherBlock" class="at-pane-body publisher-create-form" hidden>
            <select id="subNewPublisherPlatform" class="at-dlg-native-sync">${pubPlatRows.map(p => `<option value="${attr(p.platformId)}">${esc(p.platformId)} · ${esc(p.pluginName || p.pluginId || "")}</option>`).join("")}</select>
            <div class="at-dlg-pills at-compact-pills" id="subNewPubPlatPills" role="group" aria-label="发布者平台">
              <span class="at-dlg-glide" aria-hidden="true"></span>
              ${pubPlatRows.map((p, idx) => {
                const info = PLATFORM_META[p.platformId] || { name: p.platformId, tone: "#0ea5e9" };
                return `<button type="button" class="at-dlg-pill${idx === 0 ? " active" : ""}" data-sub-new-pub-plat="${attr(p.platformId)}"><i class="at-plat-dot" style="--dot:${attr(info.tone)}"></i><span>${esc(info.name)}</span></button>`;
              }).join("")}
            </div>
            <div class="at-omni-search publisher-search-row">
              <span class="at-omni-ico" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg></span>
              <input id="subNewPublisherId" placeholder="输入 UID 直接创建，或输入昵称按 Enter 搜索" autocomplete="off">
              <button type="button" class="publisher-search-button at-omni-btn" id="subNewPublisherSearch">搜索</button>
            </div>
            <div id="subNewPublisherResultWrap" hidden>
              <div class="at-dlg-label-row">
                <label>搜索结果</label>
                <button type="button" class="secondary compact choice-tool-button choice-clear-button" id="subNewPublisherResultClear">清空选中</button>
              </div>
              <div id="subNewPublisherResultList" class="target-choice-list at-choice-scroll is-short"></div>
            </div>
            <span id="subNewPublisherStatus" class="inline-note">填写 UID 将自动查询资料；输入用户名请先搜索选择。</span>
          </div>
        </section>

        <section class="at-sub-quad is-tgt">
          <div class="at-pane-head">
            <div class="at-pane-title">
              <span class="at-pane-step">2</span>
              <h2>选择消息目标</h2>
              <span class="at-selected-pill" id="subTargetCountPill" hidden>0</span>
            </div>
            <div class="at-pane-head-tools">
              <div class="at-dlg-pills at-compact-pills" id="subTgtModePills" role="group" aria-label="目标来源">
                <span class="at-dlg-glide" aria-hidden="true"></span>
                <button type="button" class="at-dlg-pill${targetMode === "existing" ? " active" : ""}" data-sub-tgt-mode="existing"${existingTargets.length === 0 ? " disabled" : ""}>已有 (${existingTargets.length})</button>
                <button type="button" class="at-dlg-pill${targetMode === "new" ? " active" : ""}" data-sub-tgt-mode="new">新增目标</button>
              </div>
              <button type="button" class="secondary compact choice-tool-button choice-clear-button" id="subTargetClear">清空</button>
            </div>
            <div class="at-dlg-native-sync">
              ${subscriptionModeSwitch("subTargetMode", [
                { value: "existing", text: "已有目标", checked: targetMode === "existing", disabled: existingTargets.length === 0 },
                { value: "new", text: "新增目标", checked: targetMode === "new" },
              ])}
            </div>
          </div>

          <div class="at-pane-search">
            <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
            <input id="subTargetSearch" placeholder="筛选群组、频道名称或 ID…" autocomplete="off">
          </div>

          <div id="subExistingTargetBlock" class="at-pane-body">
            <div id="subExistingTargetList" class="target-choice-list at-choice-scroll">${existingTargets.length
              ? existingTargets.map((target, index) => existingTargetChoiceHtml(target, index, Number(preselect?.subscriberId) === Number(target.id))).join("")
              : `<div class="empty">还没有消息目标，请切换到「新增目标」。</div>`}</div>
          </div>

          <div id="subNewTargetBlock" class="at-pane-body" hidden>
            <div class="at-inline-pill-pair">
              <select id="subNewTargetPlatform" class="at-dlg-native-sync">${fallbackTargets.map(p => `<option value="${attr(p.platformId)}">${esc(p.platformId)} · ${esc(p.pluginName || p.pluginId || "")}</option>`).join("")}</select>
              <div class="at-dlg-pills at-compact-pills" id="subNewTgtPlatPills">
                <span class="at-dlg-glide" aria-hidden="true"></span>
                ${fallbackTargets.map((p, idx) => {
                  const info = PLATFORM_META[p.platformId] || { name: p.platformId, tone: "#0ea5e9" };
                  return `<button type="button" class="at-dlg-pill${idx === 0 ? " active" : ""}" data-sub-new-tgt-plat="${attr(p.platformId)}"><i class="at-plat-dot" style="--dot:${attr(info.tone)}"></i><span>${esc(info.name)}</span></button>`;
                }).join("")}
              </div>
              <select id="subNewTargetKind" class="at-dlg-native-sync"></select>
              <div class="at-dlg-pills at-compact-pills" id="subNewTgtKindPills">
                <span class="at-dlg-glide" aria-hidden="true"></span>
              </div>
            </div>
            <div id="subNewTargetCandidateWrap">
              <div class="at-dlg-label-row">
                <span id="subNewTargetStatus" class="field-inline-status"></span>
                <div class="row-actions" id="subNewTargetCandidateActions">
                  <button type="button" class="secondary compact choice-tool-button choice-refresh-button" id="subNewTargetRefresh" hidden>获取</button>
                  <button type="button" class="secondary compact choice-tool-button" id="subNewTargetSelectAll" hidden>全选</button>
                  <button type="button" class="secondary compact choice-tool-button choice-clear-button" id="subNewTargetClearAll" hidden>清空</button>
                  <button type="button" class="secondary compact choice-tool-button" id="subNewTargetManualToggle">手动填写</button>
                </div>
              </div>
              <div id="subNewTargetCandidateList" class="target-choice-list at-choice-scroll is-short"></div>
            </div>
            <div class="at-compact-lp-row">
              <label for="subNewTargetLinkParse">链接解析</label>
              <select id="subNewTargetLinkParse">${linkParseModeOptions("INHERIT")}</select>
            </div>
          </div>
        </section>

        <section class="at-sub-quad is-policy">
          <div class="at-pane-head">
            <div class="at-pane-title">
              <span class="at-pane-step">3</span>
              <h2>接收事件与 @全体</h2>
            </div>
            <div class="at-policy-presets">
              <button type="button" class="at-quick-chip" data-policy-preset="dynamic">仅动态</button>
              <button type="button" class="at-quick-chip" data-policy-preset="live">动态+开播</button>
              <button type="button" class="at-quick-chip" data-policy-preset="all-mention">全量+@全体</button>
            </div>
          </div>
          ${policyForm("subPolicy", null, "GROUP", initialSupportsLive)}
        </section>

        <section class="at-sub-quad is-filter">
          <div class="at-pane-head">
            <div class="at-pane-title">
              <span class="at-pane-step">4</span>
              <h2>动态内容过滤</h2>
              <span class="at-dlg-count-badge" id="subCreateFilterCount">0 条</span>
            </div>
            <button type="button" class="secondary compact" id="subCreateFilterClear" disabled>清空</button>
          </div>
          ${filterRuleComposerHtml("subCreate", { editable: true })}
          <div id="subCreateFilterList" class="create-filter-list"></div>
        </section>
      </div>

      <div id="subCreateResult" class="batch-result" hidden></div>
    </div>
  `, async () => {
    setCreateSubscriptionResult("");
    const selectedTargets = collectCreateSubscriptionTargets(targetController);
    const selectedPublishers = collectCreateSubscriptionPublishers(publisherCandidates);
    if (selectedPublishers.length === 0) throw new Error("请选择发布者；如果填写的是用户名，请先搜索并选择结果");
    if (selectedTargets.length === 0) throw new Error("请选择或填写至少一个消息目标");
    if (selectedPublishers.length > 1 && selectedTargets.length > 1) {
      throw new Error("消息目标和发布者不能同时多选，请只批量选择其中一侧");
    }
    const documentData = buildCreateSubscriptionImportDocument(
      selectedPublishers,
      selectedTargets,
      collectPolicy("subPolicy"),
      createFilterRules,
    );
    if (documentData.subscriptions.length === 0) {
      throw new Error("选择的订阅组合都已经存在，无需重复创建");
    }
    const result = await importSubscriptionDocument(documentData);
    const failures = (result.items || [])
      .filter(item => item.status === "FAILED")
      .map(item => `第 ${Number(item.index) + 1} 条订阅：${item.message || "创建失败"}`);
    if (failures.length) {
      setCreateSubscriptionResult(`已创建 ${result.created} 个订阅，更新 ${result.updated} 个订阅，失败 ${failures.length} 个。`, failures, true);
      throw new Error(`批量订阅部分失败：失败 ${failures.length} 个`);
    }
    const warningLines = subscriptionImportWarnings(result);
    if (warningLines.length) {
      setCreateSubscriptionResult(`已创建 ${result.created} 个订阅，更新 ${result.updated} 个订阅，存在 ${warningLines.length} 条提示。`, warningLines.slice(0, 8), false);
      setCreateSubscriptionFooterMessage("订阅已处理，存在提示信息");
      notify("订阅已处理，存在提示信息", false);
      return;
    }
    if (state.cache.subscriptions?.[0]?.id) lastHighlightedSubId = Number(state.cache.subscriptions[0].id);
    closeModal();
    notify(`订阅已处理：创建 ${result.created}，更新 ${result.updated}`, false);
  }, {
    size: "subscription subscription-create-modal",
    confirmText: "创建订阅",
    loadingText: "创建中...",
    cleanup: () => {
      modalClosed = true;
    },
  });

  const policyUpdater = wirePolicyForm(
    "subPolicy",
    currentCreateSubscriptionTargetKind,
    currentCreateSubscriptionLiveSupport,
  );

  document.querySelectorAll("[data-policy-preset]").forEach(btn => {
    btn.onclick = () => {
      applyPolicyPreset("subPolicy", btn.dataset.policyPreset, policyUpdater);
      btn.classList.remove("at-pop");
      btn.getBoundingClientRect();
      btn.classList.add("at-pop");
    };
  });

  const syncSelections = (changedSide = "", changedInput = null) => {
    syncCreateSubscriptionSelections(targetController, publisherCandidates, changedSide, changedInput);
    policyUpdater();
  };

  bindCreateSubscriptionMode(syncSelections);
  bindCreateSubscriptionSelectionInputs(syncSelections);

  const pubModeBar = $("subPubModePills");
  const tgtModeBar = $("subTgtModePills");
  const newPubPlatBar = $("subNewPubPlatPills");
  const newTgtPlatBar = $("subNewTgtPlatPills");
  const newTgtKindBar = $("subNewTgtKindPills");

  pubModeBar?.querySelectorAll("[data-sub-pub-mode]").forEach(btn => {
    btn.onclick = () => {
      if (btn.disabled) return;
      const val = btn.dataset.subPubMode;
      const radio = document.querySelector(`input[name="subPublisherMode"][value="${val}"]`);
      if (radio) {
        radio.checked = true;
        radio.dispatchEvent(new Event("change", { bubbles: true }));
      }
      pubModeBar.querySelectorAll("[data-sub-pub-mode]").forEach(b => b.classList.toggle("active", b.dataset.subPubMode === val));
      syncDialogGlide(pubModeBar, false);
      if (val === "new") requestAnimationFrame(() => syncDialogGlide(newPubPlatBar, true));
    };
  });

  tgtModeBar?.querySelectorAll("[data-sub-tgt-mode]").forEach(btn => {
    btn.onclick = () => {
      if (btn.disabled) return;
      const val = btn.dataset.subTgtMode;
      const radio = document.querySelector(`input[name="subTargetMode"][value="${val}"]`);
      if (radio) {
        radio.checked = true;
        radio.dispatchEvent(new Event("change", { bubbles: true }));
      }
      tgtModeBar.querySelectorAll("[data-sub-tgt-mode]").forEach(b => b.classList.toggle("active", b.dataset.subTgtMode === val));
      syncDialogGlide(tgtModeBar, false);
      if (val === "new") {
        requestAnimationFrame(() => {
          syncDialogGlide(newTgtPlatBar, true);
          syncDialogGlide(newTgtKindBar, true);
        });
      }
    };
  });

  newPubPlatBar?.querySelectorAll("[data-sub-new-pub-plat]").forEach(btn => {
    btn.onclick = () => {
      const val = btn.dataset.subNewPubPlat;
      $("subNewPublisherPlatform").value = val;
      newPubPlatBar.querySelectorAll("[data-sub-new-pub-plat]").forEach(b => b.classList.toggle("active", b.dataset.subNewPubPlat === val));
      syncDialogGlide(newPubPlatBar, false);
      $("subNewPublisherPlatform").dispatchEvent(new Event("change", { bubbles: true }));
    };
  });

  const renderNewTargetKindPills = (kinds, activeKind) => {
    if (!newTgtKindBar) return;
    newTgtKindBar.innerHTML = `<span class="at-dlg-glide" aria-hidden="true"></span>` +
      kinds.map(kind => `<button type="button" class="at-dlg-pill${kind === activeKind ? " active" : ""}" data-sub-new-tgt-kind="${attr(kind)}">${esc(label(kind))}</button>`).join("");
    newTgtKindBar.querySelectorAll("[data-sub-new-tgt-kind]").forEach(btn => {
      btn.onclick = () => {
        const val = btn.dataset.subNewTgtKind;
        $("subNewTargetKind").value = val;
        newTgtKindBar.querySelectorAll("[data-sub-new-tgt-kind]").forEach(b => b.classList.toggle("active", b.dataset.subNewTgtKind === val));
        syncDialogGlide(newTgtKindBar, false);
        targetController.showCachedOrPrompt().catch(handleError);
        policyUpdater();
      };
    });
    requestAnimationFrame(() => syncDialogGlide(newTgtKindBar, true));
  };

  const refreshTargetKinds = async (animate = true) => {
    if (!isModalActive()) return;
    const platformId = $("subNewTargetPlatform").value;
    newTgtPlatBar?.querySelectorAll("[data-sub-new-tgt-plat]").forEach(b => b.classList.toggle("active", b.dataset.subNewTgtPlat === platformId));
    syncDialogGlide(newTgtPlatBar, !animate);
    const platform = fallbackTargets.find(item => item.platformId === platformId);
    const kinds = platform && platform.supportedTypes && platform.supportedTypes.length
      ? platform.supportedTypes
      : ["GROUP", "USER", "CHANNEL", "OTHER"];
    if (!isModalActive()) return;
    $("subNewTargetKind").innerHTML = kinds.map(kind => `<option value="${attr(kind)}">${esc(label(kind))}</option>`).join("");
    renderNewTargetKindPills(kinds, kinds[0]);
    policyUpdater();
    await targetController.showCachedOrPrompt();
  };

  newTgtPlatBar?.querySelectorAll("[data-sub-new-tgt-plat]").forEach(btn => {
    btn.onclick = () => {
      $("subNewTargetPlatform").value = btn.dataset.subNewTgtPlat;
      refreshTargetKinds(true).catch(handleError);
    };
  });

  targetController = createMessageTargetCandidateController({
    isActive: isModalActive,
    wrapId: "subNewTargetCandidateWrap",
    actionsId: "subNewTargetCandidateActions",
    listId: "subNewTargetCandidateList",
    refreshId: "subNewTargetRefresh",
    selectAllId: "subNewTargetSelectAll",
    clearAllId: "subNewTargetClearAll",
    manualToggleId: "subNewTargetManualToggle",
    searchId: "subTargetSearch",
    fetchPromptId: "subNewTargetFetchPrompt",
    manualInputId: "subNewTargetManual",
    inputName: "subNewTargetCandidate",
    prefix: "subNewTarget",
    useSelectionState: true,
    searchMode: "dom",
    platformId: () => $("subNewTargetPlatform").value,
    targetKind: () => $("subNewTargetKind").value,
    filterCandidates: items => filterExistingMessageTargets(items, existingTargets),
    emptyText: "该分类下所有在线目标都已添加",
    cachedEmptyStatus: items => items.length ? "无可添加目标" : "无目标",
    loadedEmptyStatus: items => items.length ? "无可添加目标" : "未获取到目标",
    filteredEmptyStatus: "无可添加目标",
    manualOptions: {
      label: "目标 ID（支持多个，用逗号/空格/换行分隔）",
      placeholder: "填写一个或多个目标 ID",
      note: "手动目标不指定优先账号，发送时使用全局路由。",
    },
    setStatus: setCreateSubscriptionTargetStatus,
    renderCandidate: subscriptionTargetChoiceHtml,
    onPrompt: () => syncSelections("target"),
    onManual: () => syncSelections("target"),
    onManualInput: () => syncSelections("target"),
    onRender: () => syncSelections("target"),
    onEmpty: () => syncSelections("target"),
    onError: () => syncSelections("target"),
    onSelectionChange: () => syncSelections("target"),
    bindInputs: (list, targets, controllerState) => {
      bindCreateSubscriptionSelectionInputs(syncSelections);
      list.querySelectorAll(`input[name="subNewTargetCandidate"]`).forEach(input => {
        input.onchange = event => {
          controllerState.selectionState?.remember(controllerState.visibleCandidates, "subNewTargetCandidate", "subNewTarget");
          syncSelections("target", event.currentTarget);
        };
      });
      applyCreateSubscriptionTargetSearch();
    },
    handleError,
  });

  const searchPublisher = async () => {
    if (!isModalActive()) return;
    const platformId = $("subNewPublisherPlatform").value.trim();
    const queryText = $("subNewPublisherId").value.trim();
    if (!platformId) throw new Error("没有可用的发布者平台");
    if (!queryText) throw new Error("请填写发布者 UID 或用户名");
    publisherCandidates = [];
    setCreateSubscriptionPublisherLoading("正在搜索发布者...");
    const result = await api(`/publisher-search?platformId=${encodeURIComponent(platformId)}&q=${encodeURIComponent(queryText)}`);
    if (!isModalActive()) return;
    publisherCandidates = Array.isArray(result) ? result : [];
    if (publisherCandidates.length) {
      $("subNewPublisherResultWrap").hidden = false;
      $("subNewPublisherResultList").innerHTML = publisherCandidates
        .map((publisher, index) => subscriptionPublisherCandidateHtml(publisher, index, index === 0))
        .join("");
      applyCreateSubscriptionPublisherSearch();
      bindCreateSubscriptionSelectionInputs(syncSelections);
      await hydrateMediaImages($("subNewPublisherResultList"));
      if (!isModalActive()) return;
      $("subNewPublisherStatus").textContent = `已找到 ${publisherCandidates.length} 位发布者，已选中首位`;
      syncSelections("publisher");
    } else {
      $("subNewPublisherResultWrap").hidden = false;
      $("subNewPublisherResultList").innerHTML = `<div class="empty">未找到发布者</div>`;
      $("subNewPublisherStatus").textContent = "未找到发布者，请确认 UID 或关键词后重试";
      syncSelections("publisher");
    }
  };

  $("subNewTargetPlatform").onchange = () => refreshTargetKinds(true).catch(handleError);
  $("subNewTargetKind").onchange = () => targetController.showCachedOrPrompt().catch(handleError);
  $("subNewTargetRefresh").onclick = () => targetController.refresh(targetController.mode() !== "prompt").catch(handleError);
  $("subNewTargetManualToggle").onclick = () => {
    if (targetController.mode() === "manual") {
      if (targetController.candidates().length) targetController.renderCandidates().catch(handleError);
      else targetController.showPrompt();
    } else {
      targetController.showManual();
    }
  };
  $("subTargetSearch").oninput = () => {
    if (selectedSubscriptionMode("subTargetMode") === "existing") {
      applyCreateSubscriptionExistingTargetSearch();
    } else {
      targetController.search();
      setCreateSubscriptionTargetStatus(targetController.candidates().length
        ? `已加载 ${targetController.candidates().length} 个目标`
        : targetController.mode() === "manual" ? "手动填写目标 ID" : "");
    }
    syncSelections("target");
  };
  $("subPublisherSearch").oninput = () => {
    applyCreateSubscriptionPublisherSearch();
    syncSelections("publisher");
  };
  $("subTargetClear").onclick = () => {
    if (selectedSubscriptionMode("subTargetMode") === "existing") {
      document.querySelectorAll(`input[name="subExistingTarget"]`).forEach(input => input.checked = false);
    } else if (targetController.mode() === "manual" && $("subNewTargetManual")) {
      $("subNewTargetManual").value = "";
    } else {
      targetController.setChecked(false);
    }
    syncSelections("target");
  };
  $("subNewTargetSelectAll").onclick = () => targetController.setChecked(true);
  $("subNewTargetClearAll").onclick = () => targetController.setChecked(false);
  $("subExistingPublisherClear").onclick = () => {
    document.querySelectorAll(`input[name="subExistingPublisher"]`).forEach(input => input.checked = false);
    document.querySelectorAll(`input[name="subNewPublisherCandidate"]`).forEach(input => input.checked = false);
    publisherCandidates = [];
    $("subNewPublisherResultWrap").hidden = true;
    $("subNewPublisherResultList").innerHTML = "";
    $("subNewPublisherId").value = "";
    $("subNewPublisherStatus").textContent = "填写 UID 将自动查询资料；输入用户名请先搜索选择。";
    applyCreateSubscriptionPublisherSearch();
    syncSelections("publisher");
  };
  $("subNewPublisherResultClear").onclick = () => {
    document.querySelectorAll(`input[name="subNewPublisherCandidate"]`).forEach(input => input.checked = false);
    syncSelections("publisher");
  };
  $("subNewPublisherSearch").onclick = () => searchPublisher().catch(error => {
    if (!isModalActive()) return;
    $("subNewPublisherResultWrap").hidden = true;
    $("subNewPublisherStatus").textContent = error.message || String(error);
    syncSelections("publisher");
  });
  $("subNewPublisherId").onkeydown = event => {
    if (event.key !== "Enter") return;
    event.preventDefault();
    searchPublisher().catch(error => {
      if (!isModalActive()) return;
      $("subNewPublisherResultWrap").hidden = true;
      $("subNewPublisherStatus").textContent = error.message || String(error);
      syncSelections("publisher");
    });
  };
  $("subNewPublisherId").oninput = () => {
    publisherCandidates = [];
    $("subNewPublisherResultWrap").hidden = true;
    $("subNewPublisherStatus").textContent = "填写 UID 将自动查询资料；输入用户名请先搜索选择。";
    syncSelections("publisher");
  };
  $("subNewPublisherPlatform").onchange = () => {
    if (!isModalActive()) return;
    publisherCandidates = [];
    $("subNewPublisherResultWrap").hidden = true;
    $("subNewPublisherStatus").textContent = "填写 UID 将自动查询资料；输入用户名请先搜索选择。";
    syncSelections("publisher");
  };

  let createFilterComposer = null;
  const renderCreateFilters = (animateKey = null) => {
    const list = $("subCreateFilterList");
    if (!list) return;
    const editingIdx = createFilterComposer ? createFilterComposer.getEditingKey() : null;
    list.innerHTML = renderCreateSubscriptionFilterList(createFilterRules, { animateKey, editingKey: editingIdx });
    const countNode = $("subCreateFilterCount");
    if (countNode) countNode.textContent = `${createFilterRules.length} 条`;
    const clearBtn = $("subCreateFilterClear");
    if (clearBtn) clearBtn.disabled = createFilterRules.length === 0;
    createFilterComposer?.syncExistingRules(createFilterRules);

    list.querySelectorAll("[data-create-filter-edit]").forEach(btn => {
      btn.onclick = event => {
        if (event.target.closest?.("[data-create-filter-remove]")) return;
        const idx = Number(btn.dataset.createFilterEdit);
        const rule = createFilterRules[idx];
        if (!rule) return;
        createFilterComposer?.startEdit(idx, rule);
        renderCreateFilters(null);
      };
    });

    list.querySelectorAll("[data-create-filter-remove]").forEach(button => {
      button.onclick = event => {
        event.stopPropagation();
        const idx = Number(button.dataset.createFilterRemove);
        const editingIdx = createFilterComposer?.getEditingKey() ?? null;
        if (editingIdx !== null && idx <= editingIdx) createFilterComposer.cancelEdit(false);
        createFilterRules.splice(idx, 1);
        renderCreateFilters();
      };
    });
  };

  createFilterComposer = wireFilterRuleComposer("subCreate", {
    onSave: (rule, editingIdx) => {
      const nextKey = createFilterRuleKey(rule);
      const duplicate = createFilterRules.some((item, i) => i !== editingIdx && createFilterRuleKey(item) === nextKey);
      if (duplicate) throw new Error("这条过滤规则已经存在");
      if (editingIdx !== null && editingIdx >= 0 && editingIdx < createFilterRules.length) {
        createFilterRules[editingIdx] = rule;
      } else {
        createFilterRules.push(rule);
        renderCreateFilters(createFilterRules.length - 1);
      }
      setCreateSubscriptionFooterMessage("");
    },
    onAfterSave: (_rule, editedIdx) => renderCreateFilters(editedIdx),
    onCancelEdit: () => renderCreateFilters(null),
    onError: err => setCreateSubscriptionFooterMessage(err.message || String(err), true),
  });

  $("subCreateFilterClear").onclick = () => {
    createFilterComposer?.cancelEdit(false);
    createFilterRules = [];
    renderCreateFilters(null);
  };
  renderCreateFilters(null);
  await hydrateMediaImages($("modalBody"));
  syncSelections();
  await refreshTargetKinds(false);
  requestAnimationFrame(() => {
    syncDialogGlide(pubModeBar, true);
    syncDialogGlide(tgtModeBar, true);
    syncDialogGlide(newPubPlatBar, true);
  });
}

const POLICY_PRESET_MAP = {
  dynamic: { events: ["DYNAMIC"], mentions: [] },
  live: { events: ["DYNAMIC", "LIVE_STARTED"], mentions: [] },
  "all-mention": { events: ["DYNAMIC", "LIVE_STARTED", "LIVE_ENDED"], mentions: ["LIVE_STARTED"] },
};

function applyPolicyPreset(prefix, preset, updater) {
  const cfg = POLICY_PRESET_MAP[preset];
  if (!cfg) return;
  eventTypes.forEach(([value]) => {
    const ev = document.querySelector(`input[name="${prefix}-event"][value="${value}"]`);
    const mn = document.querySelector(`input[name="${prefix}-mention"][value="${value}"]`);
    if (ev && !ev.disabled) ev.checked = cfg.events.includes(value);
    if (mn) mn.checked = cfg.mentions.includes(value);
  });
  if (updater) updater();
}

function syncPolicyPresetButtons(prefix) {
  const attrName = prefix === "editPolicy" ? "data-edit-preset" : "data-policy-preset";
  const btns = document.querySelectorAll(`[${attrName}]`);
  if (!btns.length) return;
  const activeEvents = Array.from(document.querySelectorAll(`input[name="${prefix}-event"]:checked`))
    .filter(n => !n.disabled).map(n => n.value).sort().join(",");
  const activeMentions = Array.from(document.querySelectorAll(`input[name="${prefix}-mention"]:checked`))
    .filter(n => !n.disabled).map(n => n.value).sort().join(",");
  btns.forEach(btn => {
    const key = btn.getAttribute(attrName);
    const cfg = POLICY_PRESET_MAP[key];
    const match = !!cfg
      && cfg.events.slice().sort().join(",") === activeEvents
      && cfg.mentions.slice().sort().join(",") === activeMentions;
    btn.classList.toggle("is-active", match);
    btn.setAttribute("aria-pressed", match ? "true" : "false");
  });
}

function subscriptionModeSwitch(name, options) {
  return `<div class="subscription-mode-switch">${options.map(option => `<label class="subscription-mode-option">
    <input type="radio" name="${attr(name)}" value="${attr(option.value)}"${option.checked ? " checked" : ""}${option.disabled ? " disabled" : ""}>
    <span>${esc(option.text)}</span>
  </label>`).join("")}</div>`;
}

function bindCreateSubscriptionMode(selectionUpdater) {
  const refresh = () => {
    const targetMode = selectedSubscriptionMode("subTargetMode");
    const publisherMode = selectedSubscriptionMode("subPublisherMode");
    $("subExistingTargetBlock").hidden = targetMode !== "existing";
    $("subNewTargetBlock").hidden = targetMode !== "new";
    $("subExistingPublisherBlock").hidden = publisherMode !== "existing";
    $("subNewPublisherBlock").hidden = publisherMode !== "new";
    applyCreateSubscriptionExistingTargetSearch();
    applyCreateSubscriptionTargetSearch();
    applyCreateSubscriptionPublisherSearch();
    selectionUpdater("mode");
  };
  document.querySelectorAll(`input[name="subTargetMode"], input[name="subPublisherMode"]`).forEach(input => input.onchange = refresh);
  refresh();
}

function selectedSubscriptionMode(name) {
  const input = document.querySelector(`input[name="${name}"]:checked`);
  return input ? input.value : "";
}

function currentCreateSubscriptionTargetKind() {
  if (selectedSubscriptionMode("subTargetMode") === "existing") {
    const targets = Array.from(document.querySelectorAll(`input[name="subExistingTarget"]:checked`))
      .map(input => (state.cache.subscribers || [])[Number(input.dataset.index)])
      .filter(Boolean);
    if (!targets.length) return "GROUP";
    return targets.every(target => target.targetKind === "GROUP") ? "GROUP" : "OTHER";
  }
  const kindSelect = $("subNewTargetKind");
  return kindSelect && kindSelect.value || "OTHER";
}

function currentCreateSubscriptionPublisherPlatform() {
  if (selectedSubscriptionMode("subPublisherMode") === "existing") {
    const input = document.querySelector(`input[name="subExistingPublisher"]:checked`);
    const publisher = input ? (state.cache.publishers || [])[Number(input.dataset.index)] : null;
    return publisher && publisher.platformId || "";
  }
  const platformSelect = $("subNewPublisherPlatform");
  return platformSelect && platformSelect.value || "";
}

function currentCreateSubscriptionLiveSupport() {
  if (selectedSubscriptionMode("subPublisherMode") !== "existing") {
    return publisherPlatformSupportsLive(currentCreateSubscriptionPublisherPlatform());
  }
  const publishers = Array.from(document.querySelectorAll(`input[name="subExistingPublisher"]:checked`))
    .map(input => (state.cache.publishers || [])[Number(input.dataset.index)])
    .filter(Boolean);
  if (!publishers.length) return true;
  const supportValues = publishers.map(publisher => publisherPlatformSupportsLive(publisher.platformId));
  if (supportValues.some(value => value === false)) return false;
  if (supportValues.every(value => value === true)) return true;
  return null;
}

function setCreateSubscriptionTargetStatus(text) {
  if (!$("subNewTargetStatus")) return;
  $("subNewTargetStatus").textContent = text ? text : "";
}

function setCreateSubscriptionResult(summary, details = [], isError = false) {
  const node = $("subCreateResult");
  if (!node) return;
  if (!summary) {
    node.hidden = true;
    node.innerHTML = "";
    node.classList.remove("error");
    return;
  }
  node.hidden = false;
  node.classList.toggle("error", !!isError);
  node.innerHTML = `<strong>${esc(summary)}</strong>${details.length
    ? `<ul>${details.map(detail => `<li>${esc(detail)}</li>`).join("")}</ul>`
    : ""}`;
}

function bindCreateSubscriptionSelectionInputs(selectionUpdater) {
  [
    ["subExistingTarget", "target"],
    ["subNewTargetCandidate", "target"],
    ["subExistingPublisher", "publisher"],
    ["subNewPublisherCandidate", "publisher"],
  ].forEach(([name, side]) => {
    document.querySelectorAll(`input[name="${name}"]`).forEach(input => {
      input.onchange = event => selectionUpdater(side, event.currentTarget);
    });
  });
}

function syncCreateSubscriptionSelections(targetController, publisherCandidates, changedSide = "", changedInput = null) {
  enforceCreateSubscriptionSelectionLimit(targetController, publisherCandidates, changedSide, changedInput);
  let selectedTargets = collectCreateSubscriptionTargets(targetController);
  let selectedPublishers = collectCreateSubscriptionPublishers(publisherCandidates);
  updateExistingSubscriptionChoiceVisibility(selectedTargets, selectedPublishers);
  selectedTargets = collectCreateSubscriptionTargets(targetController);
  selectedPublishers = collectCreateSubscriptionPublishers(publisherCandidates);
  updateCreateSubscriptionChoiceDisabled(selectedTargets, selectedPublishers);
  syncChoiceSelectedClasses();
  updateBindingPreview(selectedPublishers, selectedTargets, targetController, publisherCandidates);
  updateCreateSubscriptionSelectionHint(selectedTargets, selectedPublishers);
}

function syncChoiceSelectedClasses() {
  document.querySelectorAll(".at-sub-composer .target-choice").forEach(choice => {
    const input = choice.querySelector('input[type="checkbox"], input[type="radio"]');
    if (input) choice.classList.toggle("is-selected", input.checked);
  });
}

function updateBindingPreview(selectedPublishers, selectedTargets, targetController, publisherCandidates) {
  const bar = $("subBindingPreview");
  const pubPill = $("subPubCountPill");
  const tgtPill = $("subTargetCountPill");
  if (pubPill) {
    pubPill.hidden = !selectedPublishers.length;
    pubPill.textContent = `已选 ${selectedPublishers.length}`;
  }
  if (tgtPill) {
    tgtPill.hidden = !selectedTargets.length;
    tgtPill.textContent = `已选 ${selectedTargets.length}`;
  }
  if (!bar) return;

  const ready = selectedPublishers.length > 0 && selectedTargets.length > 0;
  const total = selectedPublishers.length * selectedTargets.length;
  const existed = countExistingSubscriptionPairs(selectedTargets, selectedPublishers);
  const creatable = Math.max(0, total - existed);
  bar.classList.toggle("is-ready", ready && creatable > 0);

  const pubChips = selectedPublishers.length
    ? selectedPublishers.slice(0, 2).map(p => `<span class="at-bind-chip is-pub"><b>${esc(p.label || p.externalId)}</b></span>`).join("") +
      (selectedPublishers.length > 2 ? `<span class="at-bind-more">+${selectedPublishers.length - 2}</span>` : "")
    : `<span class="at-bind-placeholder">待选发布者</span>`;

  const tgtChips = selectedTargets.length
    ? selectedTargets.slice(0, 2).map(t => `<span class="at-bind-chip is-tgt"><b>${esc(t.label || t.externalId)}</b></span>`).join("") +
      (selectedTargets.length > 2 ? `<span class="at-bind-more">+${selectedTargets.length - 2}</span>` : "")
    : `<span class="at-bind-placeholder">待选消息目标</span>`;

  const batchNote = selectedTargets.length > 1
    ? `<span class="at-bind-mode">1 发布者 → 多目标</span>`
    : selectedPublishers.length > 1
    ? `<span class="at-bind-mode">多发布者 → 1 目标</span>`
    : "";

  const resultBadge = !ready
    ? `<span class="at-bind-stat muted">请选择两侧对象</span>`
    : creatable > 0
    ? `<span class="at-bind-stat ok">将创建 <b>${creatable}</b> 条${existed ? ` · 跳过 ${existed} 条已有` : ""}</span>`
    : `<span class="at-bind-stat warn">所选组合均已存在</span>`;

  bar.innerHTML = `
    <div class="at-bind-side">${pubChips}</div>
    <span class="at-bind-arrow" aria-hidden="true">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><line x1="4" y1="12" x2="20" y2="12"/><polyline points="14 6 20 12 14 18"/></svg>
    </span>
    <div class="at-bind-side">${tgtChips}</div>
    <div class="at-bind-meta">${batchNote}${resultBadge}</div>`;

  const confirmBtn = $("modalConfirm");
  if (confirmBtn && !state.modalBusy) {
    confirmBtn.textContent = creatable > 1 ? `批量创建 (${creatable} 条)` : "创建订阅";
  }
}

function enforceCreateSubscriptionSelectionLimit(targetController, publisherCandidates, changedSide, changedInput) {
  const selectedTargets = collectCreateSubscriptionTargets(targetController);
  const selectedPublishers = collectCreateSubscriptionPublishers(publisherCandidates);
  if (selectedTargets.length <= 1 || selectedPublishers.length <= 1) return;
  if (changedSide === "publisher") {
    clampCreateSubscriptionTargetSelection(changedInput);
  } else {
    clampCreateSubscriptionPublisherSelection(changedInput);
  }
}

function clampCreateSubscriptionTargetSelection(changedInput = null) {
  if (selectedSubscriptionMode("subTargetMode") !== "existing") {
    clampCheckedInputs("subNewTargetCandidate", changedInput);
    return;
  }
  clampCheckedInputs("subExistingTarget", changedInput);
}

function clampCreateSubscriptionPublisherSelection(changedInput = null) {
  if (selectedSubscriptionMode("subPublisherMode") === "existing") {
    clampCheckedInputs("subExistingPublisher", changedInput);
  }
}

function clampCheckedInputs(name, changedInput = null) {
  const checked = Array.from(document.querySelectorAll(`input[name="${name}"]:checked`));
  if (checked.length <= 1) return;
  const keep = checked.includes(changedInput) ? changedInput : checked[0];
  checked.forEach(input => {
    if (input !== keep) input.checked = false;
  });
}

function updateExistingSubscriptionChoiceVisibility(selectedTargets, selectedPublishers) {
  const pairs = existingSubscriptionPairSet();
  const publisherIds = selectedPublishers.map(publisher => publisher.publisherId).filter(Boolean);
  updateSubscriptionChoiceVisibilitySide({
    selector: "[data-sub-existing-target-id]",
    inputName: "subExistingTarget",
    oppositeIds: publisherIds,
    isFullyDuplicated: (targetId, publisherId) => pairs.has(subscriptionPairKey(targetId, publisherId)),
    idOf: choice => Number(choice.dataset.subExistingTargetId),
  });

  const targetIds = selectedTargets.map(target => target.subscriberId).filter(Boolean);
  updateSubscriptionChoiceVisibilitySide({
    selector: "[data-sub-existing-publisher-id]",
    inputName: "subExistingPublisher",
    oppositeIds: targetIds,
    isFullyDuplicated: (publisherId, targetId) => pairs.has(subscriptionPairKey(targetId, publisherId)),
    idOf: choice => Number(choice.dataset.subExistingPublisherId),
  });
}

function updateSubscriptionChoiceVisibilitySide(options) {
  const hasOppositeSelection = options.oppositeIds.length > 0;
  document.querySelectorAll(options.selector).forEach(choice => {
    const input = choice.querySelector(`input[name="${options.inputName}"]`);
    const dupTag = choice.querySelector(".at-dup-tag");
    if (!hasOppositeSelection) {
      choice.classList.remove("is-already-subscribed");
      if (dupTag) dupTag.hidden = true;
      return;
    }
    const ownId = options.idOf(choice);
    const fullyDuplicated = options.oppositeIds.every(oppositeId =>
      options.isFullyDuplicated(ownId, oppositeId)
    );
    const showDup = fullyDuplicated && !(input && input.checked);
    choice.classList.toggle("is-already-subscribed", showDup);
    if (dupTag) dupTag.hidden = !showDup;
  });
}

function updateCreateSubscriptionChoiceDisabled(selectedTargets, selectedPublishers) {
  const targetMulti = selectedTargets.length > 1;
  const publisherMulti = selectedPublishers.length > 1;
  const publisherLocked = targetMulti && selectedPublishers.length >= 1;
  const targetLocked = publisherMulti && selectedTargets.length >= 1;
  setChoiceInputsDisabled("subExistingPublisher", publisherLocked);
  setChoiceInputsDisabled("subExistingTarget", targetLocked);
  setChoiceInputsDisabled("subNewTargetCandidate", targetLocked);
}

function setChoiceInputsDisabled(name, lockUnselected) {
  document.querySelectorAll(`input[name="${name}"]`).forEach(input => {
    const choice = input.closest(".target-choice");
    const dup = !!choice?.classList.contains("is-already-subscribed");
    const disabled = (!!lockUnselected && !input.checked) || (dup && !input.checked);
    input.disabled = disabled;
    if (choice) choice.classList.toggle("disabled", disabled);
  });
}

function updateCreateSubscriptionSelectionHint(selectedTargets, selectedPublishers) {
  const node = $("modalMessage");
  if (!node) return;
  node.classList.remove("error");
  if (!selectedTargets.length || !selectedPublishers.length) {
    node.textContent = "请分别选择发布者与消息目标";
    return;
  }
  const total = selectedTargets.length * selectedPublishers.length;
  const existed = countExistingSubscriptionPairs(selectedTargets, selectedPublishers);
  const creatable = Math.max(0, total - existed);
  node.textContent = `将新增 ${creatable} 个订阅组合${existed ? `，跳过 ${existed} 个已有组合` : ""}`;
}

function setCreateSubscriptionFooterMessage(message, isError = false) {
  const node = $("modalMessage");
  if (!node) return;
  node.textContent = message || "";
  node.classList.toggle("error", !!isError);
  if (isError && message) {
    node.classList.remove("at-shake");
    node.getBoundingClientRect();
    node.classList.add("at-shake");
  }
}

function applyCreateSubscriptionExistingTargetSearch() {
  applyTargetChoiceSearch("#subExistingTargetList", $("subTargetSearch")?.value || "");
}

function applyCreateSubscriptionTargetSearch() {
  if (document.querySelector("#subNewTargetCandidateList .target-choice")) {
    applyTargetChoiceSearch("#subNewTargetCandidateList", $("subTargetSearch")?.value || "");
  }
}

function applyCreateSubscriptionPublisherSearch() {
  const keyword = $("subPublisherSearch")?.value || "";
  applyTargetChoiceSearch("#subExistingPublisherList", keyword);
  if (document.querySelector("#subNewPublisherResultList .target-choice")) {
    applyTargetChoiceSearch("#subNewPublisherResultList", keyword);
  }
}

function existingTargetChoiceHtml(target, index, checked) {
  const title = target.name || target.externalId;
  const searchText = [target.externalId, title, target.platformId].filter(Boolean).join(" ").toLowerCase();
  return `<label class="target-choice at-pick-card${checked ? " is-selected" : ""}" data-sub-existing-target-id="${attr(target.id)}" data-target-search="${attr(searchText)}">
    <input type="checkbox" name="subExistingTarget" value="${attr(target.id)}" data-index="${attr(index)}"${checked ? " checked" : ""}>
    ${mediaImage(target.avatarUri, "target-choice-avatar", target.platformId, "AVATAR")}
    <span class="at-pick-body">
      <span class="at-pick-top">
        ${platformTag(target.platformId, target.platformId)}
        <strong class="at-pick-name">${esc(title)}</strong>
        <span class="at-dup-tag" hidden>已订阅</span>
      </span>
      <span class="at-pick-bio">${esc(label(target.targetKind))} · <span class="mono">${esc(target.externalId || "-")}</span>${target.accountId ? ` · 优先 ${esc(target.accountId)}` : ""}</span>
    </span>
    <span class="at-pick-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
  </label>`;
}

function existingPublisherChoiceHtml(publisher, index, checked) {
  const title = publisher.name || publisher.externalId;
  const searchText = [publisher.externalId, title, publisher.platformId].filter(Boolean).join(" ").toLowerCase();
  return `<label class="target-choice at-pick-card${checked ? " is-selected" : ""}" data-sub-existing-publisher-id="${attr(publisher.id)}" data-target-search="${attr(searchText)}">
    <input type="checkbox" name="subExistingPublisher" value="${attr(publisher.id)}" data-index="${attr(index)}"${checked ? " checked" : ""}>
    ${mediaImage(publisher.avatarUri, "target-choice-avatar", publisher.platformId, "AVATAR")}
    <span class="at-pick-body">
      <span class="at-pick-top">
        ${platformTag(publisher.platformId, publisher.platformId)}
        <strong class="at-pick-name">${esc(title)}</strong>
        <span class="at-dup-tag" hidden>已订阅</span>
      </span>
      <span class="at-pick-bio">${esc(label(publisher.kind))} · <span class="mono">${esc(publisher.externalId || "-")}</span></span>
    </span>
    <span class="at-pick-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
  </label>`;
}

function subscriptionTargetChoiceHtml(target, index, checked) {
  return messageTargetChoiceHtml(target, index, {
    inputName: "subNewTargetCandidate",
    prefix: "subNewTarget",
    inputType: "checkbox",
    checked,
  });
}

function buildCreateSubscriptionImportDocument(publishers, targets, policy, filterRules = []) {
  const subscriptions = [];
  const existingPairs = existingSubscriptionPairSet();
  const addedPairs = new Set();
  publishers.forEach(publisher => {
    targets.forEach(target => {
      const existingPair = publisher.publisherId && target.subscriberId
        ? subscriptionPairKey(target.subscriberId, publisher.publisherId)
        : "";
      if (existingPair && existingPairs.has(existingPair)) return;
      const dedupeKey = createSubscriptionImportPairKey(publisher, target);
      if (addedPairs.has(dedupeKey)) return;
      addedPairs.add(dedupeKey);
      subscriptions.push({
        publisher: {
          platformId: publisher.platformId,
          kind: publisher.kind || "USER",
          externalId: publisher.externalId,
        },
        target: {
          platformId: target.platformId,
          targetKind: target.targetKind,
          externalId: target.externalId,
          scopeId: target.scopeId || null,
          threadId: target.threadId || null,
          accountId: target.accountId || null,
        },
        policy,
        filterRules,
        linkParseTriggerMode: target.linkParseTriggerMode || null,
        publisherLookupMode: publisher.publisherLookupMode || null,
      });
    });
  });
  return {
    schemaVersion: 2,
    exportedAtEpochSeconds: Math.floor(Date.now() / 1000),
    subscriptions,
  };
}

function collectCreateSubscriptionTargets(targetController) {
  if (selectedSubscriptionMode("subTargetMode") === "existing") {
    return Array.from(document.querySelectorAll(`input[name="subExistingTarget"]:checked`))
      .map(input => (state.cache.subscribers || [])[Number(input.dataset.index)])
      .filter(Boolean)
      .map(target => ({
        subscriberId: target.id,
        platformId: target.platformId,
        targetKind: target.targetKind,
        externalId: target.externalId,
        scopeId: target.scopeId,
        threadId: target.threadId,
        accountId: target.accountId,
        linkParseTriggerMode: target.linkParseTriggerMode,
        label: target.name || target.externalId,
      }));
  }
  const platformId = $("subNewTargetPlatform").value.trim();
  const targetKind = $("subNewTargetKind").value;
  const linkParseTriggerMode = subscriptionTargetLinkParseMode();
  if ($("subNewTargetManual")) {
    return parseManualIds($("subNewTargetManual").value).map(externalId => ({
      platformId,
      targetKind,
      externalId,
      label: externalId,
      linkParseTriggerMode,
    }));
  }
  if (!targetController || targetController.candidates().length === 0 || $("subNewTargetCandidateWrap").hidden) return [];
  return targetController.selectedTargets()
    .map(target => ({
      platformId,
      targetKind,
      externalId: target.externalId,
      scopeId: target.scopeId,
      threadId: target.threadId,
      accountId: target.accountId,
      label: target.name || target.externalId,
      linkParseTriggerMode,
    }));
}

function subscriptionTargetLinkParseMode() {
  const select = $("subNewTargetLinkParse");
  const mode = select && select.value;
  return mode && mode !== "INHERIT" ? mode : undefined;
}

function setCreateSubscriptionPublisherLoading(text) {
  if (!$("subNewPublisherResultList")) return;
  $("subNewPublisherResultWrap").hidden = false;
  $("subNewPublisherResultList").innerHTML = loadingRow(text);
  $("subNewPublisherStatus").textContent = text;
}

function subscriptionPublisherCandidateHtml(publisher, index, checked) {
  const title = publisher.name || publisher.externalId;
  const searchText = [publisher.externalId, title].filter(Boolean).join(" ").toLowerCase();
  return `<label class="target-choice at-pick-card${checked ? " is-selected" : ""}" style="--stagger:${Math.min(index, 6)}" data-target-search="${attr(searchText)}">
    <input type="radio" name="subNewPublisherCandidate" value="${attr(publisher.externalId)}" data-index="${attr(index)}"${checked ? " checked" : ""}>
    ${mediaImage(publisher.avatarUri, "target-choice-avatar", publisher.platformId, "AVATAR")}
    <span class="at-pick-body">
      <span class="at-pick-top">
        <strong class="at-pick-name">${esc(title)}</strong>
        <span class="at-pick-uid mono" title="${attr(publisher.externalId)}">${esc(publisher.externalId)}</span>
      </span>
      <span class="at-pick-bio">${esc(publisher.bio || label(publisher.kind))}</span>
    </span>
    <span class="at-pick-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
  </label>`;
}

function collectCreateSubscriptionPublishers(candidates) {
  if (selectedSubscriptionMode("subPublisherMode") === "existing") {
    return Array.from(document.querySelectorAll(`input[name="subExistingPublisher"]:checked`))
      .map(input => (state.cache.publishers || [])[Number(input.dataset.index)])
      .filter(Boolean)
      .map(publisher => ({
        publisherId: publisher.id,
        platformId: publisher.platformId,
        kind: publisher.kind || "USER",
        externalId: publisher.externalId,
        label: publisher.name || publisher.externalId,
        publisherLookupMode: "VERIFY",
      }));
  }
  const selected = !$("subNewPublisherResultWrap").hidden
    ? document.querySelector(`input[name="subNewPublisherCandidate"]:checked`)
    : null;
  const candidate = selected ? candidates[Number(selected.dataset.index)] : null;
  const platformId = $("subNewPublisherPlatform").value.trim();
  const inputExternalId = $("subNewPublisherId").value.trim();
  if (!candidate && inputExternalId && !isLikelyPublisherUid(inputExternalId)) {
    return [];
  }
  const externalId = candidate ? candidate.externalId : inputExternalId;
  if (!platformId || !externalId) return [];
  return [{
    platformId,
    kind: candidate && candidate.kind || "USER",
    externalId,
    label: candidate && candidate.name || externalId,
    publisherLookupMode: "VERIFY",
  }];
}

function subscriptionPairKey(subscriberId, publisherId) {
  return `${subscriberId}\u001F${publisherId}`;
}

function existingSubscriptionPairSet() {
  return new Set((state.cache.subscriptions || [])
    .filter(subscription => subscription && subscription.subscriberId != null && subscription.publisherId != null)
    .map(subscription => subscriptionPairKey(subscription.subscriberId, subscription.publisherId)));
}

function countExistingSubscriptionPairs(targets, publishers) {
  const pairs = existingSubscriptionPairSet();
  return targets.reduce((count, target) => count + publishers.filter(publisher =>
    target.subscriberId && publisher.publisherId && pairs.has(subscriptionPairKey(target.subscriberId, publisher.publisherId))
  ).length, 0);
}

function createSubscriptionImportPairKey(publisher, target) {
  return [
    publisher.platformId,
    publisher.kind || "USER",
    publisher.externalId,
    target.platformId,
    target.targetKind,
    target.externalId,
    target.scopeId || "",
    target.threadId || "",
    target.accountId || "",
  ].join("\u001F");
}

function isLikelyPublisherUid(value) {
  return /^\d+$/.test((value || "").trim());
}

function publisherPlatformSupportsLive(platformId) {
  const normalized = (platformId || "").trim().toLowerCase();
  if (!normalized) return null;
  const platform = (state.cache.publisherPlatforms || []).find(item =>
    String(item.platformId || "").toLowerCase() === normalized
  );
  if (!platform) return null;
  return !!(platform && (platform.supportsLive || (platform.capabilities || []).includes("LIVE_SOURCE")));
}

function isLiveSubscriptionEvent(value) {
  return value === "LIVE_STARTED" || value === "LIVE_ENDED";
}

function policyForm(prefix, policy, targetKind, supportsLive = true) {
  const selectedEvents = new Set(Array.isArray(policy?.enabledEvents) ? policy.enabledEvents : policyEvents(policy));
  const selectedMentions = new Set(mentionEvents(policy));
  const groupTarget = targetKind === "GROUP";
  const liveKnownUnsupported = supportsLive === false;
  return `<div class="rule-matrix at-event-matrix">
    ${eventTypes.map(([value, text]) => {
      const eventAllowed = !liveKnownUnsupported || !isLiveSubscriptionEvent(value);
      const enabled = eventAllowed && selectedEvents.has(value);
      const mention = eventAllowed && selectedMentions.has(value);
      const mentionEnabled = groupTarget && enabled && eventAllowed;
      return `<div class="rule-row at-event-card${enabled ? " is-enabled" : ""}${eventAllowed ? "" : " rule-row-disabled"}">
        <label class="at-event-main">
          <input type="checkbox" name="${prefix}-event" value="${value}"${enabled ? " checked" : ""}${eventAllowed ? "" : " disabled"}>
          <span class="at-event-check" aria-hidden="true"><svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg></span>
          <span class="at-event-copy">
            <strong>${esc(text)}${eventAllowed ? "" : `<span class="rule-note">平台不支持</span>`}</strong>
            <small>${esc(EVENT_DESCS[value] || "")}</small>
          </span>
        </label>
        <label class="at-mention-toggle${mention ? " is-on" : ""}${mentionEnabled ? "" : " is-disabled"}" title="${groupTarget ? "推送时在群内 @全体成员" : "@全体仅对群目标生效"}">
          <input type="checkbox" name="${prefix}-mention" value="${value}"${mention ? " checked" : ""}${mentionEnabled ? "" : " disabled"}>
          <span>@全体</span>
        </label>
      </div>`;
    }).join("")}
  </div>
  <div class="inline-note policy-live-hint" data-policy-live-hint="${attr(prefix)}"${liveKnownUnsupported ? "" : " hidden"}>当前发布者平台不支持开播和下播订阅。</div>`;
}

function wirePolicyForm(prefix, targetKindProvider, liveSupportProvider = () => true) {
  const update = () => {
    const groupTarget = targetKindProvider() === "GROUP";
    const liveKnownUnsupported = liveSupportProvider() === false;
    eventTypes.forEach(([value]) => {
      const eventNode = document.querySelector(`input[name="${prefix}-event"][value="${value}"]`);
      const mentionNode = document.querySelector(`input[name="${prefix}-mention"][value="${value}"]`);
      if (!eventNode || !mentionNode) return;
      const eventAllowed = !liveKnownUnsupported || !isLiveSubscriptionEvent(value);
      eventNode.disabled = !eventAllowed;
      if (eventNode.disabled) eventNode.checked = false;
      mentionNode.disabled = !eventAllowed || !groupTarget || !eventNode.checked;
      if (mentionNode.disabled) mentionNode.checked = false;
      const row = eventNode.closest(".rule-row");
      if (row) {
        row.classList.toggle("rule-row-disabled", !eventAllowed);
        row.classList.toggle("is-enabled", eventNode.checked && eventAllowed);
      }
      const mentionWrap = mentionNode.closest(".at-mention-toggle");
      if (mentionWrap) {
        mentionWrap.classList.toggle("is-disabled", mentionNode.disabled);
        mentionWrap.classList.toggle("is-on", mentionNode.checked && !mentionNode.disabled);
      }
    });
    const hint = document.querySelector(`[data-policy-live-hint="${prefix}"]`);
    if (hint) hint.hidden = !liveKnownUnsupported;
    syncPolicyPresetButtons(prefix);
  };
  document.querySelectorAll(`input[name="${prefix}-event"], input[name="${prefix}-mention"]`).forEach(node => {
    node.onchange = update;
  });
  update();
  return update;
}

function collectPolicy(prefix, { allowEmpty = false } = {}) {
  const enabledEvents = Array.from(document.querySelectorAll(`input[name="${prefix}-event"]:checked`))
    .filter(item => !item.disabled)
    .map(item => item.value);
  const mentionAllEvents = Array.from(document.querySelectorAll(`input[name="${prefix}-mention"]:checked`))
    .filter(item => !item.disabled && enabledEvents.includes(item.value))
    .map(item => item.value);
  if (!allowEmpty && enabledEvents.length === 0) throw new Error("至少选择一种接收事件");
  return { enabledEvents, mentionAllEvents };
}

function captureSubscriptionEditDraft() {
  return {
    policy: collectPolicy("editPolicy", { allowEmpty: true }),
    state: $("editSubscriptionState")?.value || null,
  };
}

async function openSubscriptionDetail(id, draft = null) {
  const detailSeq = ++subscriptionDetailSeq;
  const previousSubmit = state.modalSubmit;
  const subscriptions = await ensureSubscriptions(false);
  await ensurePublisherPlatforms(false);
  if (state.page !== "subscriptions" || detailSeq !== subscriptionDetailSeq || previousSubmit !== state.modalSubmit) return;
  const subscription = subscriptions.find(item => Number(item.id) === Number(id));
  if (!subscription) throw new Error("未找到订阅");
  const pub = subscription.publisher || {};
  const tgt = subscription.subscriber || {};
  const targetKind = tgt.targetKind || "OTHER";
  const supportsLive = publisherPlatformSupportsLive(pub.platformId);
  const rules = subscription.filterRules || [];
  const editState = draft?.state || subscription.state;

  openModal("编辑订阅", `
    <div class="at-sheet-flow">
      <div class="at-sub-bridge-banner">
        <div class="at-bridge-node">
          ${mediaImage(pub.avatarUri, "avatar at-bridge-avatar", pub.platformId, "AVATAR")}
          <div class="at-bridge-copy">
            <span class="at-bridge-role">发布者 ${platformTag(pub.platformId, pub.platformId)}</span>
            <strong>${esc(pub.name || pub.externalId || "-")}</strong>
            <span class="mono" title="${attr(pub.externalId || "-")}">${esc(pub.externalId || "-")}</span>
          </div>
        </div>
        <span class="at-bridge-arrow" aria-hidden="true">
          <svg class="ui-svg-icon" viewBox="0 0 24 24"><line x1="4" y1="12" x2="20" y2="12"/><polyline points="14 6 20 12 14 18"/></svg>
        </span>
        <div class="at-bridge-node">
          ${mediaImage(tgt.avatarUri, "avatar at-bridge-avatar", tgt.platformId, "AVATAR")}
          <div class="at-bridge-copy">
            <span class="at-bridge-role">消息目标 ${platformTag(tgt.platformId, tgt.platformId)}</span>
            <strong>${esc(tgt.name || tgt.externalId || "-")}</strong>
            <span class="mono" title="${attr(tgt.externalId || "-")}">${esc(label(tgt.targetKind))} · ${esc(tgt.externalId || "-")}</span>
          </div>
        </div>
      </div>

      <div class="at-sub-state-bar">
        <div class="at-sub-state-copy">
          <strong>订阅状态</strong>
          <span id="editSubscriptionStateDescription">${isSubscriptionActive({ state: editState }) ? "按下方事件与过滤规则推送" : "保留配置，暂不推送消息"}</span>
        </div>
        <div class="at-sub-state-controls">
          ${subscriptionStateEditorHtml(editState)}
        </div>
      </div>

      <section class="at-sheet-section">
        <div class="at-pane-head">
          <div class="at-pane-title"><h2>接收事件与 @全体</h2></div>
          <div class="at-policy-presets">
            <button type="button" class="at-quick-chip" data-edit-preset="dynamic">仅动态</button>
            <button type="button" class="at-quick-chip" data-edit-preset="live">动态+开播</button>
            <button type="button" class="at-quick-chip" data-edit-preset="all-mention">全量+@全体</button>
          </div>
        </div>
        ${policyForm("editPolicy", draft?.policy || subscription.policy, targetKind, supportsLive)}
      </section>

      <section class="at-sheet-section">
        <div class="at-pane-head">
          <div class="at-pane-title">
            <h2>动态内容过滤</h2>
            <span class="at-dlg-count-badge" id="editFilterCountBadge">${rules.length} 条</span>
          </div>
          <button type="button" class="danger compact" id="editFilterClearBtn" data-action="clear-filters" data-id="${subscription.id}"${rules.length ? "" : " disabled"}>清空规则</button>
        </div>
        ${filterRuleComposerHtml("editSub")}
        <div id="filterList">${renderFilterList(subscription)}</div>
      </section>
    </div>
  `, async () => {
    await api(`/subscriptions/${subscription.id}`, {
      method: "PATCH",
      body: JSON.stringify({
        policy: collectPolicy("editPolicy"),
        state: $("editSubscriptionState").value,
      }),
    });
    lastHighlightedSubId = Number(subscription.id);
    closeModal();
    invalidate("dashboard", "subscriptions");
    await loadSubscriptions(true);
    notify("订阅已保存", false);
  }, {
    size: "drawer-wide",
    drawer: true,
    confirmText: "保存订阅",
  });

  bindSubscriptionStatePills();
  requestAnimationFrame(() => syncDialogGlide($("editSubscriptionStatePills"), true));
  const updater = wirePolicyForm("editPolicy", () => targetKind, () => supportsLive);
  document.querySelectorAll("[data-edit-preset]").forEach(btn => {
    btn.onclick = () => {
      applyPolicyPreset("editPolicy", btn.dataset.editPreset, updater);
      btn.classList.remove("at-pop");
      btn.getBoundingClientRect();
      btn.classList.add("at-pop");
    };
  });

  const filterList = $("filterList");
  const countBadge = $("editFilterCountBadge");
  const clearButton = $("editFilterClearBtn");
  const composer = wireFilterRuleComposer("editSub", {
    onSave: async rule => {
      const created = await api(`/subscriptions/${subscription.id}/filter-rules`, {
        method: "POST",
        body: JSON.stringify(rule),
      });
      invalidate("subscriptions", "dashboard");
      const updatedList = await ensureSubscriptions(true);
      const updatedSub = updatedList.find(item => Number(item.id) === Number(subscription.id));
      if (updatedSub) syncFilterList(updatedSub, created.id);
      refreshSubscriptionTable();
      if (filterList.isConnected) setCreateSubscriptionFooterMessage("");
      notify("过滤规则已添加", false);
    },
    onError: err => {
      if (filterList.isConnected) setCreateSubscriptionFooterMessage(err.message || String(err), true);
    },
  });

  function syncFilterList(updatedSub, animateKey = null) {
    if (!filterList.isConnected || Number(updatedSub.id) !== Number(subscription.id)) return;
    const nextRules = updatedSub.filterRules || [];
    filterList.innerHTML = renderFilterList(updatedSub, animateKey);
    countBadge.textContent = `${nextRules.length} 条`;
    clearButton.disabled = !nextRules.length;
    composer.syncExistingRules(nextRules);
  }
  composer.syncExistingRules(rules);
  await hydrateMediaImages($("modalBody"));
}

function filterConditionShortTag(condition) {
  if (!condition) return "规则";
  if (condition.type === "HAS_ELEMENT") return "元素";
  if (condition.type === "TEXT_REGEX" || String(condition.mode || "").toUpperCase() === "REGEX") return "正则";
  return "关键词";
}

function filterConditionValueOnly(condition) {
  if (!condition) return "-";
  if (condition.type === "HAS_ELEMENT") return label(condition.kind);
  if (condition.type === "TEXT_MATCH") return condition.text || "";
  if (condition.type === "TEXT_CONTAINS") return condition.value || "";
  if (condition.type === "TEXT_REGEX") return condition.pattern || "";
  return JSON.stringify(condition);
}

function renderGroupedFilterChips(entries, options = {}) {
  const { emptyText, isCreate = false, subscriptionId = null, animateKey = null, editingKey = null } = options;
  if (!entries.length) {
    return `<div class="empty create-filter-empty">${esc(emptyText || "暂无过滤规则，动态将直接投递")}</div>`;
  }
  const blockEntries = entries.filter(e => filterRuleAction(e.rule) !== "ALLOW");
  const allowEntries = entries.filter(e => filterRuleAction(e.rule) === "ALLOW");
  const editSvg = `<svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 20h9"/><path d="M16.5 3.5a2.12 2.12 0 1 1 3 3L7 19l-4 1 1-4Z"/></svg>`;

  const renderChip = ({ key, rule }) => {
    const isAllow = filterRuleAction(rule) === "ALLOW";
    const cond = rule.condition || {};
    const isRegex = cond.type === "TEXT_REGEX" || String(cond.mode || "").toUpperCase() === "REGEX";
    const isText = cond.type !== "HAS_ELEMENT";
    const popClass = animateKey !== null && String(animateKey) === String(key) ? " at-chip-enter" : "";
    const editingClass = editingKey !== null && String(editingKey) === String(key) ? " is-editing" : "";
    const editAttrs = isCreate
      ? ` data-create-filter-edit="${attr(key)}" title="点击编辑此过滤规则"`
      : ` title="${attr(filterConditionText(cond))}"`;
    const delBtn = isCreate
      ? `<button type="button" class="at-rule-chip-del" data-create-filter-remove="${attr(key)}" title="移除规则" aria-label="移除规则">×</button>`
      : `<button type="button" class="at-rule-chip-del" data-action="delete-filter" data-id="${attr(key)}" data-subscription="${attr(subscriptionId)}" title="删除规则" aria-label="删除规则">×</button>`;
    const caseBadge = isText && cond.ignoreCase === false
      ? `<span class="at-rule-case-flag" title="区分大小写">Aa</span>`
      : "";
    return `<div class="at-rule-chip ${isAllow ? "is-allow" : "is-block"}${popClass}${editingClass}" data-filter-rule-row${editAttrs}>
      <span class="at-rule-chip-type">${esc(filterConditionShortTag(cond))}</span>
      <strong class="at-rule-chip-val${isRegex ? " mono" : ""}">${esc(filterConditionValueOnly(cond))}</strong>
      ${caseBadge}
      ${isCreate ? `<span class="at-rule-chip-edit-ico" aria-hidden="true">${editSvg}</span>` : ""}
      ${delBtn}
    </div>`;
  };

  const renderLane = (tone, title, items) => {
    if (!items.length) return "";
    return `<div class="at-rule-lane is-${tone}">
      <div class="at-rule-lane-head">
        <span class="at-rule-lane-dot" aria-hidden="true"></span>
        <span class="at-rule-lane-title">${esc(title)}</span>
        <span class="at-rule-lane-count mono">${items.length}</span>
      </div>
      <div class="at-rule-chip-list">${items.map(renderChip).join("")}</div>
    </div>`;
  };

  return `<div class="at-rule-lanes">
    ${renderLane("block", "黑名单 · 阻止", blockEntries)}
    ${renderLane("allow", "白名单 · 放行", allowEntries)}
  </div>`;
}

function renderFilterList(subscription, animateKey = null) {
  const entries = (subscription.filterRules || []).map(rule => ({ key: rule.id, rule }));
  return renderGroupedFilterChips(entries, {
    emptyText: "暂无过滤规则，动态将直接投递 · 点击上方规则快速添加",
    isCreate: false,
    subscriptionId: subscription.id,
    animateKey,
  });
}

function filterConditionTypeText(condition) {
  if (!condition) return "-";
  if (condition.type === "HAS_ELEMENT") return "内容元素";
  if (condition.type === "TEXT_MATCH" || condition.type === "TEXT_CONTAINS" || condition.type === "TEXT_REGEX") return "文本匹配";
  return condition.type || "-";
}

function filterConditionText(condition) {
  if (!condition) return "-";
  if (condition.type === "HAS_ELEMENT") return label(condition.kind);
  if (condition.type === "TEXT_MATCH") return `${textMatchModeText(condition.mode)}：${condition.text || ""}`;
  if (condition.type === "TEXT_CONTAINS") return `包含关键词：${condition.value || ""}`;
  if (condition.type === "TEXT_REGEX") return `正则表达式：${condition.pattern || ""}`;
  return condition.type || JSON.stringify(condition);
}

function textMatchModeText(mode) {
  return String(mode || "CONTAINS").toUpperCase() === "REGEX" ? "正则" : "包含";
}

function renderCreateSubscriptionFilterList(rules, options = {}) {
  const opts = typeof options === "boolean"
    ? { animateKey: options ? (rules.length - 1) : null }
    : options;
  const entries = (rules || []).map((rule, index) => ({ key: index, rule }));
  return renderGroupedFilterChips(entries, {
    emptyText: "暂无过滤规则 · 点击上方元素快捷添加或输入关键词，点击已有规则可原地编辑",
    isCreate: true,
    animateKey: opts.animateKey ?? null,
    editingKey: opts.editingKey ?? null,
  });
}

function createFilterRuleKey(rule) {
  return JSON.stringify(rule || {});
}

function openFilterRuleModal(subscriptionId) {
  openModal("添加过滤规则", `
    <div class="form-grid">
      <div class="field"><label>名单</label><select id="filterAction"><option value="BLOCK">黑名单</option><option value="ALLOW">白名单</option></select></div>
      <div class="field"><label>类型</label><select id="filterType"><option value="HAS_ELEMENT">内容元素</option><option value="TEXT_MATCH">文本匹配</option></select></div>
      <div class="field" id="filterElementWrap"><label>元素</label><select id="filterElement">${blockKinds.map(([v, t]) => `<option value="${v}">${t}</option>`).join("")}</select></div>
      <div class="field" id="filterMatchModeWrap" hidden><label>方式</label><select id="filterMatchMode"><option value="CONTAINS">包含关键词</option><option value="REGEX">正则表达式</option></select></div>
      <div class="field full" id="filterTextWrap" hidden><label>内容</label><input id="filterText"></div>
    </div>
  `, async () => {
    const type = $("filterType").value;
    let condition;
    if (type === "HAS_ELEMENT") {
      condition = { type, kind: $("filterElement").value };
    } else {
      const text = $("filterText").value.trim();
      if (!text) throw new Error("请填写过滤内容");
      const mode = ($("filterMatchMode")?.value || "CONTAINS").toUpperCase();
      condition = { type: "TEXT_MATCH", mode, text, ignoreCase: mode !== "REGEX" };
    }
    const action = $("filterAction").value || "BLOCK";
    await api(`/subscriptions/${subscriptionId}/filter-rules`, { method: "POST", body: JSON.stringify({ action, condition }) });
    closeModal();
    invalidate("subscriptions", "dashboard");
    await loadSubscriptions(true);
    await openSubscriptionDetail(subscriptionId);
    notify("过滤规则已添加", false);
  }, { size: "small" });
  const refresh = () => {
    const type = $("filterType").value;
    $("filterElementWrap").hidden = type !== "HAS_ELEMENT";
    $("filterMatchModeWrap").hidden = type !== "TEXT_MATCH";
    $("filterTextWrap").hidden = type !== "TEXT_MATCH";
  };
  $("filterType").onchange = refresh;
  refresh();
}
