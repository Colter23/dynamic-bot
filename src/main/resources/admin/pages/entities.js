import { animateFilterResults } from "../assets/atelier-layout.js";
import {
  createBulkSelection,
  registerBulkSelection,
  BULK_ACTION_LIMIT,
  selectionCheckboxHtml,
  selectionModeButtonHtml,
  selectionToolbarHtml,
  syncBulkSelectionUi,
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
let detailItem;
let loadingRow;
let renderTable;
let notify;
let copyToClipboard;
let openModal;
let closeModal;
let confirmDanger;
let withButtonLoading;
let uniqueValues;
let filterOptions;
let linkParseModeLabel;
let linkParseModeOptions;
let linkParsePluginModeOptions;
let loadSubscriberTargets;
let loadSubscriberTargetPlatforms;
let loadLinkParseResolvers;
let loadPublisherPlatforms;
let loadDrawLayouts;
let messageTargetChoiceHtml;
let messageTargetSearchHtml;
let messageTargetToolbarHtml;
let filterExistingMessageTargets;
let createMessageTargetCandidateController;
let bindTargetSourceToggles;
let eventTypes;
let blockKinds;
let publisherKey;
let targetKey;
let policyEvents;
let mentionEvents;
let beginPageRequest;
let isCurrentPageRequest;
let invalidatePageRequests;

const copyChipTimers = new WeakMap();

const entityFilters = {
  publisherPlatform: "",
  publisherState: "",
  publisherQuery: "",
  subscriberPlatform: "",
  subscriberState: "",
  subscriberQuery: "",
};

const PLATFORM_META = {
  bilibili: { name: "Bilibili", tone: "#fb7299", hint: "动态与直播" },
  twitter: { name: "X / Twitter", tone: "#38bdf8", hint: "推文动态" },
  weibo: { name: "微博", tone: "#f59e0b", hint: "微博动态" },
  qq: { name: "QQ / OneBot", tone: "#0ea5e9", hint: "群组与私聊" },
  discord: { name: "Discord", tone: "#6366f1", hint: "频道与私信" },
};

const LINK_PARSE_DESCS = {
  INHERIT: "跟随主配置中的全局回退触发方式",
  DISABLED: "忽略所有链接，不触发解析卡片",
  MENTION_ONLY: "消息中同时 @bot 才解析链接",
  ALWAYS: "检测到支持的链接即自动解析回复",
};

const THEME_PRESETS = [
  { name: "樱花粉蓝", colors: "#FE65A6;#BFFAFF" },
  { name: "海盐青碧", colors: "#14B8A6;#38BDF8" },
  { name: "极光紫靛", colors: "#7F52FF;#38BDF8" },
  { name: "暖阳琥珀", colors: "#F59E0B;#FB7185" },
];

let createPublisherModalSeq = 0;
let createSubscriberModalSeq = 0;
let entityTabGlideReady = false;
const sectionLayoutGlideReady = { publisher: false, subscriber: false };
const entityFilterTimers = {};
const renderedSections = new WeakMap();
const entityMediaObservers = new Map();
let lastHighlightedEntity = null;
const entitySelections = { publisher: createBulkSelection(), subscriber: createBulkSelection() };
registerBulkSelection("publisher", entitySelections.publisher);
registerBulkSelection("subscriber", entitySelections.subscriber);

function isAtelierStyle() {
  return document.documentElement.getAttribute("data-ui-style") === "atelier";
}

function activeSectionLayout(scope) {
  const key = scope === "subscriber" ? "subscriberLayoutMode" : "publisherLayoutMode";
  const storageKey = scope === "subscriber" ? "dynamicBotEntitySubLayout" : "dynamicBotEntityPubLayout";
  if (!state[key]) {
    try {
      const saved = localStorage.getItem(storageKey);
      if (saved === "rows" || saved === "cards") state[key] = saved;
    } catch (_) {}
  }
  return state[key] === "rows" ? "rows" : "cards";
}

function syncEntityTabGlide(instant = false) {
  const bar = document.querySelector("#topbarMeta .entities-seg-bar") || pageRoot()?.querySelector(".entities-seg-bar");
  const pillEl = bar?.querySelector("#entityTabGlide") || bar?.querySelector(".atelier-seg-glide");
  const active = bar?.querySelector(".entities-seg-btn.active");
  if (!ctx?.ui?.syncGlidePill) return;
  const ok = ctx.ui.syncGlidePill(pillEl, bar, active, { axis: "x", instant: instant || !entityTabGlideReady });
  if (ok) entityTabGlideReady = true;
}

function syncSectionLayoutGlide(scope, instant = false) {
  const bar = pageRoot()?.querySelector(`#entityLayoutSeg-${scope}`);
  const glide = bar?.querySelector(".at-view-glide");
  const active = bar?.querySelector(".at-view-btn.active");
  if (!ctx?.ui?.syncGlidePill || !bar || !glide || !active) return;
  const ok = ctx.ui.syncGlidePill(glide, bar, active, { axis: "x", instant: instant || !sectionLayoutGlideReady[scope] });
  if (ok) sectionLayoutGlideReady[scope] = true;
}

function syncAllSectionLayoutGlides(instant = false) {
  syncSectionLayoutGlide("publisher", instant);
  syncSectionLayoutGlide("subscriber", instant);
}

function onEntityViewportSync(event) {
  if (!pageRoot()?.isConnected) return;
  if (event?.type === "atelier-style-change") {
    if (isAtelierStyle() && ctx?.ui?.enhanceAdaptiveFilters) ctx.ui.enhanceAdaptiveFilters(pageRoot());
    applyEntityViewTab(false);
  }
  syncEntityTabGlide(true);
  syncAllSectionLayoutGlides(true);
}

function activeEntityTab() {
  return ["all", "publishers", "subscribers"].includes(state.entityViewTab) ? state.entityViewTab : "all";
}

function applyEntityViewTab(animate = false) {
  const active = activeEntityTab();
  document.querySelectorAll("[data-entity-tab]").forEach(btn => {
    const selected = btn.dataset.entityTab === active;
    btn.classList.toggle("active", selected);
    btn.setAttribute("aria-selected", selected ? "true" : "false");
  });
  const atelier = isAtelierStyle();
  const pubPanel = pageRoot().querySelector("#entitiesPublishersSection");
  const subPanel = pageRoot().querySelector("#entitiesSubscribersSection");
  for (const [scope, panel, hidden] of [
    ["publisher", pubPanel, atelier && active === "subscribers"],
    ["subscriber", subPanel, atelier && active === "publishers"],
  ]) {
    if (!panel) continue;
    const wasHidden = panel.hidden;
    panel.hidden = hidden;
    if (!hidden) {
      refreshEntitySectionTable(scope, false);
      if (animate && wasHidden) animateFilterResults(panel);
    }
  }
  requestAnimationFrame(() => {
    syncEntityTabGlide(!animate || !entityTabGlideReady);
    syncAllSectionLayoutGlides(true);
  });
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
    detailItem,
    loadingRow,
    renderTable,
    notify,
    copyToClipboard,
    openModal,
    closeModal,
    confirmDanger,
    withButtonLoading,
    uniqueValues,
    filterOptions,
    linkParseModeLabel,
    linkParseModeOptions,
    linkParsePluginModeOptions,
    loadSubscriberTargets,
    loadSubscriberTargetPlatforms,
    loadLinkParseResolvers,
    loadPublisherPlatforms,
    loadDrawLayouts,
    messageTargetChoiceHtml,
    messageTargetSearchHtml,
    messageTargetToolbarHtml,
    filterExistingMessageTargets,
    createMessageTargetCandidateController,
    bindTargetSourceToggles,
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
  entityTabGlideReady = false;
  window.addEventListener("resize", onEntityViewportSync, { passive: true });
  window.addEventListener("atelier-style-change", onEntityViewportSync);
  await loadEntities(ctx.force);
}

export function unmount() {
  Object.values(entityFilterTimers).forEach(timer => clearTimeout(timer));
  disconnectEntityMedia();
  window.removeEventListener("resize", onEntityViewportSync);
  window.removeEventListener("atelier-style-change", onEntityViewportSync);
  entityTabGlideReady = false;
  entitySelections.publisher.deactivate();
  entitySelections.subscriber.deactivate();
  invalidatePageRequests("entities");
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "set-entity-tab") {
    const next = ["all", "publishers", "subscribers"].includes(id) ? id : "all";
    const changed = next !== activeEntityTab();
    state.entityViewTab = next;
    applyEntityViewTab(changed);
    return true;
  }
  if (action === "set-section-layout") {
    const scope = button?.dataset.scope === "subscriber" ? "subscriber" : "publisher";
    const next = id === "rows" ? "rows" : "cards";
    if (next === activeSectionLayout(scope)) return true;
    state[scope === "subscriber" ? "subscriberLayoutMode" : "publisherLayoutMode"] = next;
    try { localStorage.setItem(scope === "subscriber" ? "dynamicBotEntitySubLayout" : "dynamicBotEntityPubLayout", next); } catch (_) {}
    const bar = pageRoot().querySelector(`#entityLayoutSeg-${scope}`);
    bar?.querySelectorAll("[data-section-layout]").forEach(btn => {
      const selected = btn.dataset.sectionLayout === next;
      btn.classList.toggle("active", selected);
      btn.setAttribute("aria-pressed", selected ? "true" : "false");
    });
    syncSectionLayoutGlide(scope, false);
    refreshEntitySectionTable(scope, true);
    return true;
  }
  if (action === "bulk-toggle-mode") {
    toggleEntitySelectionMode(button?.dataset.scope === "subscriber" ? "subscriber" : "publisher");
    return true;
  }
  if (action.startsWith("bulk-")) {
    await handleEntityBulkAction(action, button);
    return true;
  }
  if (action === "copy-entity-id") {
    const val = button?.dataset.copyValue || id || "";
    if (val) {
      await copyToClipboard(val, `已复制 ID：${val}`);
      if (button?.classList) {
        const prevTimer = copyChipTimers.get(button);
        if (prevTimer) clearTimeout(prevTimer);
        button.classList.add("is-copied");
        copyChipTimers.set(button, setTimeout(() => {
          button.classList.remove("is-copied");
          copyChipTimers.delete(button);
        }, 1400));
      }
    }
    return true;
  }
  if (action === "quick-subscribe-publisher") {
    closeModal(true);
    state.pendingSubscriptionDraft = { publisherId: Number(id) };
    await setPage("subscriptions");
    return true;
  }
  if (action === "quick-subscribe-subscriber") {
    closeModal(true);
    state.pendingSubscriptionDraft = { subscriberId: Number(id) };
    await setPage("subscriptions");
    return true;
  }
  if (action === "edit-publisher") {
    await openEditPublisher(id);
    return true;
  }
  if (action === "publisher-detail") {
    await openPublisherDetail(id);
    return true;
  }
  if (action === "publisher-subscriptions") {
    await openPublisherSubscriptions(id);
    return true;
  }
  if (action === "publisher-live") {
    await openPublisherLive(id);
    return true;
  }
  if (action === "create-publisher") {
    await openCreatePublisher();
    return true;
  }
  if (action === "create-subscriber") {
    await openCreateSubscriber();
    return true;
  }
  if (action === "edit-subscriber") {
    await openEditSubscriber(id);
    return true;
  }
  if (action === "subscriber-detail") {
    await openSubscriberDetail(id);
    return true;
  }
  if (action === "subscriber-subscriptions") {
    await openSubscriberSubscriptions(id);
    return true;
  }
  if (action === "delete-publisher") {
    if (!(await confirmDanger("删除发布者", "确定删除这个发布者及关联订阅吗？相关订阅也会一并移除。", { confirmText: "删除" }))) return true;
    const result = await api(`/publishers/${id}`, { method: "DELETE" });
    invalidate("dashboard", "publishers", "subscriptions");
    await loadEntities(true);
    notify(result.message, false);
    return true;
  }
  if (action === "refresh-publisher-profile") {
    if (!(await confirmDanger(
      "刷新发布者资料",
      "确定刷新这个发布者资料吗？名称、头像、头图和挂件会被平台资料覆盖，发布者主题也会重新生成。",
      { confirmText: "刷新资料" },
    ))) return true;
    button?.classList.add("is-spinning");
    try {
      await api(`/publishers/${id}/refresh-profile`, { method: "POST" });
      lastHighlightedEntity = { scope: "publisher", id: Number(id) };
      invalidate("dashboard", "publishers", "subscriptions");
      await loadEntities(true);
      notify("发布者资料已刷新", false);
    } finally {
      button?.classList.remove("is-spinning");
    }
    return true;
  }
  if (action === "delete-subscriber") {
    if (!(await confirmDanger("删除消息目标", "确定删除这个消息目标及关联订阅吗？相关订阅也会一并移除。", { confirmText: "删除" }))) return true;
    const result = await api(`/subscribers/${id}`, { method: "DELETE" });
    invalidate("dashboard", "subscribers", "subscriptions");
    await loadEntities(true);
    notify(result.message, false);
    return true;
  }
  if (action === "refresh-subscriber-profile") {
    if (!(await confirmDanger(
      "刷新消息目标资料",
      "确定刷新这个消息目标资料吗？名称和头像会被平台资料覆盖。",
      { confirmText: "刷新资料" },
    ))) return true;
    button?.classList.add("is-spinning");
    try {
      await api(`/subscribers/${id}/refresh-profile`, { method: "POST" });
      lastHighlightedEntity = { scope: "subscriber", id: Number(id) };
      invalidate("dashboard", "subscribers", "subscriptions");
      await loadEntities(true);
      notify("消息目标资料已刷新", false);
    } finally {
      button?.classList.remove("is-spinning");
    }
    return true;
  }
  return false;
}

function entityStateText(value) {
  const map = { ACTIVE: "启用", DISABLED: "停用" };
  return map[value] || value || "-";
}

function entityStateOptions(selected) {
  return ["ACTIVE", "DISABLED"].map(value =>
    `<option value="${value}"${value === selected ? " selected" : ""}>${esc(entityStateText(value))}</option>`
  ).join("");
}

function entityStatePill(value) {
  return `<span class="pill ${value === "ACTIVE" ? "ok" : "bad"}">${esc(entityStateText(value))}</span>`;
}

function subscriberStateText(value) {
  const map = {
    ACTIVE: "正常",
    DELIVERY_PAUSED: "暂停投递",
    BLOCKED: "黑名单",
    DISABLED: "暂停投递",
  };
  return map[value] || value || "-";
}

function subscriberStateOptions(selected) {
  const normalized = selected === "DISABLED" ? "DELIVERY_PAUSED" : selected;
  return ["ACTIVE", "DELIVERY_PAUSED", "BLOCKED"].map(value =>
    `<option value="${value}"${value === normalized ? " selected" : ""}>${esc(subscriberStateText(value))}</option>`
  ).join("");
}

function subscriberStatePill(value) {
  const normalized = value === "DISABLED" ? "DELIVERY_PAUSED" : value;
  const klass = normalized === "ACTIVE" ? "ok" : normalized === "DELIVERY_PAUSED" ? "warn" : "bad";
  return `<span class="pill ${klass}">${esc(subscriberStateText(value))}</span>`;
}

function normalizedLinkParsePlatformModes(raw) {
  if (!raw || typeof raw !== "object") return {};
  const entries = Object.entries(raw)
    .map(([key, value]) => [String(key || "").trim().toLowerCase(), String(value || "").trim().toUpperCase()])
    .filter(([key, value]) => key && value && value !== "INHERIT")
    .sort((a, b) => a[0].localeCompare(b[0]));
  return Object.fromEntries(entries);
}

function linkParseResolverStateText(stateValue) {
  const normalized = String(stateValue || "").toUpperCase();
  if (!normalized || normalized === "ACTIVE") return "";
  if (normalized === "MISSING") return "未加载";
  return label(normalized);
}

function mergeLinkParseResolverRows(resolvers, configuredModes, publisherPlatforms = [], configuredDrawLayouts = {}) {
  const byPlatform = new Map();
  (resolvers || []).forEach(resolver => {
    const platformId = String(resolver && resolver.platformId || "").trim().toLowerCase();
    if (!platformId) return;
    byPlatform.set(platformId, {
      platformId,
      pluginId: resolver.pluginId || platformId,
      pluginName: resolver.pluginName || platformId,
      pluginState: resolver.pluginState || "ACTIVE",
      supportsLinkParse: true,
    });
  });
  (publisherPlatforms || []).forEach(platform => {
    const platformId = String(platform && platform.platformId || "").trim().toLowerCase();
    if (!platformId) return;
    if (!byPlatform.has(platformId)) {
      byPlatform.set(platformId, {
        platformId,
        pluginId: platform.pluginId || platformId,
        pluginName: platform.pluginName || platformId,
        pluginState: platform.pluginState || "ACTIVE",
        supportsLinkParse: false,
      });
    }
  });
  Object.keys(configuredModes || {}).forEach(platformId => {
    if (!byPlatform.has(platformId)) {
      byPlatform.set(platformId, {
        platformId,
        pluginId: platformId,
        pluginName: "未加载插件",
        pluginState: "MISSING",
        supportsLinkParse: true,
      });
    }
  });
  Object.keys(configuredDrawLayouts || {}).forEach(platformId => {
    if (!byPlatform.has(platformId)) {
      byPlatform.set(platformId, {
        platformId,
        pluginId: platformId,
        pluginName: "未加载插件",
        pluginState: "MISSING",
        supportsLinkParse: false,
      });
    }
  });
  return Array.from(byPlatform.values()).sort((a, b) => a.platformId.localeCompare(b.platformId));
}

function normalizedDrawPlatformLayouts(raw) {
  const result = {};
  if (!raw || typeof raw !== "object") return result;
  Object.entries(raw).forEach(([key, value]) => {
    const platformId = String(key || "").trim().toLowerCase();
    const layout = String(value || "").trim();
    if (platformId && layout && layout.toUpperCase() !== "INHERIT") {
      result[platformId] = layout;
    }
  });
  return result;
}

function drawLayoutDisplayName(layoutId, drawLayoutOptions) {
  const id = String(layoutId || "").trim();
  if (!id) return "";
  const layouts = drawLayoutOptions?.layouts || state?.cache?.drawLayouts?.layouts || [];
  const match = layouts.find(item => item.id === id);
  return match?.name || id;
}

function drawLayoutSelectOptionsHtml(selectedLayout, drawLayoutOptions) {
  const currentId = drawLayoutOptions?.currentLayout || "default";
  const layouts = Array.isArray(drawLayoutOptions?.layouts) ? drawLayoutOptions.layouts : [];
  const selected = String(selectedLayout || "").trim();
  const globalName = drawLayoutDisplayName(currentId, drawLayoutOptions) || currentId;
  const options = [`<option value=""${!selected ? " selected" : ""}>跟随全局设置（${esc(globalName)}）</option>`];
  const seen = new Set();
  layouts.forEach(item => {
    seen.add(item.id);
    options.push(`<option value="${attr(item.id)}"${item.id === selected ? " selected" : ""}>${esc(item.name || item.id)}</option>`);
  });
  if (selected && !seen.has(selected)) {
    options.push(`<option value="${attr(selected)}" selected>${esc(`${selected}（不可用）`)}</option>`);
  }
  return options.join("");
}

function linkParsePlatformSectionHtml(rows, configuredModes, inheritSelectLabel, prefix, drawLayoutOptions = null, configuredDrawLayouts = {}) {
  const modes = ["INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS"];
  const withDrawLayout = drawLayoutOptions != null;
  const hasModeOverrides = Object.keys(configuredModes || {}).length > 0;
  const hasDrawOverrides = withDrawLayout && Object.keys(configuredDrawLayouts || {}).length > 0;
  const hasOverrides = hasModeOverrides || hasDrawOverrides;
  const resetId = `${prefix}PlatformReset`;
  if (!rows.length) {
    return `<div class="at-sheet-section at-lp-platform-section">
      <div class="at-dlg-label-row">
        <label>按插件单独设置</label>
        <span class="at-dlg-subhint">${withDrawLayout ? "针对单个插件覆盖链接解析规则或绘图主题" : "针对单个链接解析插件覆盖默认规则"}</span>
      </div>
      <div class="at-lp-platform-empty">${withDrawLayout ? "当前未加载可用的来源或链接解析插件" : "当前未加载支持链接解析的插件"}</div>
    </div>`;
  }
  return `<div class="at-sheet-section at-lp-platform-section">
    <div class="at-dlg-label-row">
      <label>按插件单独设置</label>
      <button type="button" class="secondary compact" id="${attr(resetId)}"${hasOverrides ? "" : " disabled"}>全部恢复默认</button>
    </div>
    <span class="inline-note">${withDrawLayout ? "仅对选定插件生效，未单独设置的插件沿用上方默认触发方式和全局绘图主题。" : "仅对选定插件生效，例如 Bilibili 设为匹配即解析、小黑盒设为必须 @bot；未单独设置的插件沿用上方默认触发方式。"}</span>
    <div class="at-lp-platform-list">
      ${rows.map(row => {
        const supportsLinkParse = row.supportsLinkParse !== false;
        const selected = configuredModes[row.platformId] || "INHERIT";
        const selectedLayout = withDrawLayout ? (configuredDrawLayouts[row.platformId] || "") : "";
        const overridden = (supportsLinkParse && selected !== "INHERIT") || Boolean(selectedLayout);
        const stateText = linkParseResolverStateText(row.pluginState);
        if (!withDrawLayout) {
          return `<div class="at-lp-platform-row${overridden ? " is-overridden" : ""}" data-link-parse-platform-row="${attr(row.platformId)}">
            <div class="at-lp-platform-meta">
              ${platformTag(row.platformId, row.platformId)}
              <span class="at-lp-platform-name" title="${attr(`${row.pluginName} (${row.pluginId})`)}">${esc(row.pluginName)}</span>
              ${stateText ? `<span class="at-lp-platform-state">${esc(stateText)}</span>` : ""}
            </div>
            <select class="at-dlg-native-sync at-lp-platform-select" data-link-parse-platform="${attr(row.platformId)}" aria-label="${attr(`${row.pluginName} 链接解析触发方式`)}">
              ${linkParsePluginModeOptions(selected, inheritSelectLabel)}
            </select>
            <div class="at-dlg-pills at-dlg-pills-wrap at-compact-pills at-lp-platform-pills" data-lp-platform-pills="${attr(row.platformId)}" role="group" aria-label="${attr(`${row.pluginName} 链接解析触发方式`)}">
              <span class="at-dlg-glide" aria-hidden="true"></span>
              ${modes.map(mode => {
                const pillText = mode === "INHERIT" ? "跟随默认" : linkParseModeLabel(mode);
                const active = mode === selected;
                return `<button type="button" class="at-dlg-pill${active ? " active" : ""}" data-lp-platform-mode="${attr(mode)}" aria-pressed="${active ? "true" : "false"}">${esc(pillText)}</button>`;
              }).join("")}
            </div>
          </div>`;
        }
        return `<div class="at-lp-platform-row has-draw-layout${overridden ? " is-overridden" : ""}" data-link-parse-platform-row="${attr(row.platformId)}">
          <div class="at-lp-platform-meta">
            ${platformTag(row.platformId, row.platformId)}
            <span class="at-lp-platform-name" title="${attr(`${row.pluginName} (${row.pluginId})`)}">${esc(row.pluginName)}</span>
            ${stateText ? `<span class="at-lp-platform-state">${esc(stateText)}</span>` : ""}
          </div>
          <div class="at-lp-platform-controls">
            ${supportsLinkParse ? `<div class="at-lp-platform-control">
              <span class="at-lp-control-label">链接解析</span>
              <select class="at-dlg-native-sync at-lp-platform-select" data-link-parse-platform="${attr(row.platformId)}" aria-label="${attr(`${row.pluginName} 链接解析触发方式`)}">
                ${linkParsePluginModeOptions(selected, inheritSelectLabel)}
              </select>
              <div class="at-dlg-pills at-dlg-pills-wrap at-compact-pills at-lp-platform-pills" data-lp-platform-pills="${attr(row.platformId)}" role="group" aria-label="${attr(`${row.pluginName} 链接解析触发方式`)}">
                <span class="at-dlg-glide" aria-hidden="true"></span>
                ${modes.map(mode => {
                  const pillText = mode === "INHERIT" ? "跟随默认" : linkParseModeLabel(mode);
                  const active = mode === selected;
                  return `<button type="button" class="at-dlg-pill${active ? " active" : ""}" data-lp-platform-mode="${attr(mode)}" aria-pressed="${active ? "true" : "false"}">${esc(pillText)}</button>`;
                }).join("")}
              </div>
            </div>` : ""}
            <div class="at-lp-platform-control at-lp-draw-control">
              <span class="at-lp-control-label">绘图主题</span>
              <select class="at-lp-draw-layout-select" data-draw-layout-platform="${attr(row.platformId)}" aria-label="${attr(`${row.pluginName} 绘图主题`)}">
                ${drawLayoutSelectOptionsHtml(selectedLayout, drawLayoutOptions)}
              </select>
            </div>
          </div>
        </div>`;
      }).join("")}
    </div>
  </div>`;
}

function bindLinkParsePlatformSection(container, options = {}) {
  if (!container) return { syncDefaultDisplay() {}, syncGlides() {} };
  const resetButton = options.resetId ? container.querySelector(`#${options.resetId}`) : null;
  const rows = Array.from(container.querySelectorAll("[data-link-parse-platform-row]"));

  const isRowOverridden = row => {
    const modeSelect = row.querySelector("[data-link-parse-platform]");
    const drawSelect = row.querySelector("[data-draw-layout-platform]");
    return Boolean((modeSelect && modeSelect.value !== "INHERIT") || (drawSelect && drawSelect.value));
  };

  const syncRowVisual = (row, mode, instant = false) => {
    const select = row.querySelector("[data-link-parse-platform]");
    if (mode !== undefined && select && select.value !== mode) select.value = mode;
    const activeMode = select ? (select.value || "INHERIT") : "INHERIT";
    const bar = row.querySelector("[data-lp-platform-pills]");
    if (bar && mode !== undefined) {
      bar.querySelectorAll("[data-lp-platform-mode]").forEach(btn => {
        const active = btn.dataset.lpPlatformMode === activeMode;
        btn.classList.toggle("active", active);
        btn.setAttribute("aria-pressed", active ? "true" : "false");
      });
      syncDialogGlide(bar, instant);
    }
    row.classList.toggle("is-overridden", isRowOverridden(row));
  };

  const refreshResetButton = () => {
    if (!resetButton) return;
    resetButton.disabled = !rows.some(isRowOverridden);
  };

  rows.forEach(row => {
    const select = row.querySelector("[data-link-parse-platform]");
    const bar = row.querySelector("[data-lp-platform-pills]");
    const drawSelect = row.querySelector("[data-draw-layout-platform]");
    if (select) {
      select.onchange = () => {
        syncRowVisual(row, select.value || "INHERIT", false);
        refreshResetButton();
      };
    }
    if (bar) {
      bar.querySelectorAll("[data-lp-platform-mode]").forEach(btn => {
        btn.onclick = () => {
          const mode = btn.dataset.lpPlatformMode || "INHERIT";
          syncRowVisual(row, mode, false);
          refreshResetButton();
        };
      });
    }
    if (drawSelect) {
      drawSelect.onchange = () => {
        syncRowVisual(row, undefined, false);
        refreshResetButton();
      };
    }
  });

  if (resetButton) {
    resetButton.onclick = () => {
      rows.forEach(row => {
        const drawSelect = row.querySelector("[data-draw-layout-platform]");
        if (drawSelect) drawSelect.value = "";
        syncRowVisual(row, "INHERIT", false);
      });
      refreshResetButton();
    };
  }

  const syncDefaultDisplay = selectedDefault => {
    const inheritLabel = typeof options.resolveInheritLabel === "function"
      ? options.resolveInheritLabel(selectedDefault)
      : "跟随目标默认";
    rows.forEach(row => {
      const select = row.querySelector("[data-link-parse-platform]");
      const inheritOpt = select && select.querySelector('option[value="INHERIT"]');
      if (inheritOpt) inheritOpt.textContent = inheritLabel;
    });
  };

  const syncGlides = (instant = true) => {
    rows.forEach(row => {
      const bar = row.querySelector("[data-lp-platform-pills]");
      if (bar) syncDialogGlide(bar, instant);
    });
  };

  refreshResetButton();
  return { syncDefaultDisplay, syncGlides };
}

function collectLinkParsePlatformModes(container) {
  const result = {};
  if (!container) return result;
  container.querySelectorAll("[data-link-parse-platform]").forEach(select => {
    const platformId = String(select.dataset.linkParsePlatform || "").trim().toLowerCase();
    const mode = String(select.value || "").trim().toUpperCase();
    if (platformId && mode && mode !== "INHERIT") {
      result[platformId] = mode;
    }
  });
  return result;
}

function collectDrawPlatformLayouts(container) {
  const result = {};
  if (!container) return result;
  container.querySelectorAll("[data-draw-layout-platform]").forEach(select => {
    const platformId = String(select.dataset.drawLayoutPlatform || "").trim().toLowerCase();
    const layout = String(select.value || "").trim();
    if (platformId && layout && layout.toUpperCase() !== "INHERIT") {
      result[platformId] = layout;
    }
  });
  return result;
}

function linkParseCell(target) {
  const source = target.linkParseConfigSource === "CUSTOM" ? "当前目标配置" : "全局回退";
  const modeOverrides = Object.entries(normalizedLinkParsePlatformModes(target.linkParsePlatformModes));
  const drawOverrides = Object.entries(normalizedDrawPlatformLayouts(target.drawPlatformLayouts));
  if (!modeOverrides.length && !drawOverrides.length) {
    return cell(linkParseModeLabel(target.effectiveLinkParseTriggerMode), source);
  }
  const overrideItems = [
    ...modeOverrides.map(([platformId, mode]) => ({
      text: `${platformId} · ${linkParseModeLabel(mode)}`,
      title: `${platformId} 链接解析: ${linkParseModeLabel(mode)}`,
    })),
    ...drawOverrides.map(([platformId, layout]) => ({
      text: `${platformId} · ${drawLayoutDisplayName(layout)}`,
      title: `${platformId} 绘图主题: ${drawLayoutDisplayName(layout)}`,
    })),
  ];
  const fullTitle = overrideItems.map(item => item.title).join("；");
  const visible = overrideItems.slice(0, 2);
  const rest = overrideItems.length - visible.length;
  const tagsHtml = `<div class="link-parse-override-tags" title="${attr(fullTitle)}">${
    visible.map(item => `<span class="link-parse-override-tag">${esc(item.text)}</span>`).join("")
  }${rest > 0 ? `<span class="link-parse-override-tag more">+${rest}</span>` : ""}</div>`;
  const pluginCount = new Set([...modeOverrides.map(([p]) => p), ...drawOverrides.map(([p]) => p)]).size;
  return `<div class="cell-stack">
    <span class="primary-line">${esc(linkParseModeLabel(target.effectiveLinkParseTriggerMode))}</span>
    <span class="sub-line">${esc(source)} · ${pluginCount} 个插件覆盖</span>
    ${tagsHtml}
  </div>`;
}

function filterEntityRows(rows, platform, stateValue, keyword) {
  const tokens = String(keyword || "").trim().toLowerCase().split(/\s+/).filter(Boolean);
  return (rows || []).filter(row => {
    if (platform && row.platformId !== platform) return false;
    if (stateValue && row.state !== stateValue) return false;
    if (tokens.length) {
      const hay = [row.name, row.externalId, row.platformId, row.kind, row.targetKind].filter(Boolean).join(" ").toLowerCase();
      if (!tokens.every(token => hay.includes(token))) return false;
    }
    return true;
  });
}

function normalizeEntityFilters(scope, rows) {
  const platformKey = `${scope}Platform`;
  if (entityFilters[platformKey] && !uniqueValues(rows, "platformId").includes(entityFilters[platformKey])) {
    entityFilters[platformKey] = "";
  }
}

function entityFilterActive(scope) {
  return Boolean(entityFilters[`${scope}Platform`] || entityFilters[`${scope}State`] || entityFilters[`${scope}Query`]);
}

function sectionLayoutSwitchHtml(scope) {
  const mode = activeSectionLayout(scope);
  const labelText = scope === "subscriber" ? "消息目标展示形式" : "发布者展示形式";
  return `<div class="at-view-seg at-sec-layout-seg" id="entityLayoutSeg-${attr(scope)}" role="group" aria-label="${attr(labelText)}">
    <span class="at-view-glide" aria-hidden="true"></span>
    <button type="button" class="at-view-btn${mode === "cards" ? " active" : ""}" data-section-layout="cards" data-scope="${attr(scope)}" data-action="set-section-layout" data-id="cards" title="卡片视图" aria-pressed="${mode === "cards"}">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></svg>
      <span>卡片</span>
    </button>
    <button type="button" class="at-view-btn${mode === "rows" ? " active" : ""}" data-section-layout="rows" data-scope="${attr(scope)}" data-action="set-section-layout" data-id="rows" title="列表视图" aria-pressed="${mode === "rows"}">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><line x1="4" y1="6" x2="20" y2="6"/><line x1="4" y1="12" x2="20" y2="12"/><line x1="4" y1="18" x2="20" y2="18"/></svg>
      <span>列表</span>
    </button>
  </div>`;
}

function entityFilterBar(scope, rows) {
  const isSub = scope === "subscriber";
  const platformKey = `${scope}Platform`;
  const stateKey = `${scope}State`;
  const queryKey = `${scope}Query`;
  const stateDefaults = isSub ? ["ACTIVE", "DELIVERY_PAUSED", "BLOCKED"] : ["ACTIVE", "DISABLED"];
  const stateText = isSub ? subscriberStateText : entityStateText;
  const placeholder = isSub ? "搜索目标名称 / 群号 / 频道 ID" : "搜索发布者名称 / UID";
  const visible = filterEntityRows(rows, entityFilters[platformKey], entityFilters[stateKey], entityFilters[queryKey]);
  entitySelections[scope].setVisible(visible.map(item => item.id));
  const selection = entitySelections[scope];
  const secTitle = isSub ? "消息目标" : "发布者";
  const secIcon = isSub
    ? `<svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/></svg>`
    : `<svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/></svg>`;
  return `<div class="entity-filter-bar at-section-topbar${isSub ? " is-target" : " is-publisher"}" data-entity-filter-bar="${attr(scope)}">
    <div class="at-sec-bar-brand">
      <span class="at-sec-bar-icon" aria-hidden="true">${secIcon}</span>
      <h2>${esc(secTitle)}</h2>
      <span class="at-sec-bar-count mono">${rows.length}</span>
    </div>
    <span class="entity-filter-title">筛选</span>
    <div class="entity-filter-controls">
      <div class="at-af-group is-focal">
        <input data-af-focal="true" data-af-label="${isSub ? "搜索目标" : "搜索发布者"}" data-entity-search="${attr(queryKey)}" data-entity-scope="${attr(scope)}" value="${attr(entityFilters[queryKey])}" placeholder="${attr(placeholder)}" autocomplete="off">
      </div>
      <div class="at-af-group is-selects">
        <span class="at-af-group-tag">下拉筛选</span>
        <select data-af-label="平台" data-entity-filter="${attr(platformKey)}" data-entity-filter-scope="${attr(scope)}" data-entity-scope="${attr(scope)}">${filterOptions("全部平台", uniqueValues(rows, "platformId"), entityFilters[platformKey])}</select>
        <select data-af-label="状态" data-entity-filter="${attr(stateKey)}" data-entity-filter-scope="${attr(scope)}" data-entity-scope="${attr(scope)}">${filterOptions("全部状态", uniqueValues(rows, "state", stateDefaults), entityFilters[stateKey], stateText)}</select>
      </div>
    </div>
    <div class="entity-filter-tools">
      <span class="entity-filter-summary" data-entity-summary="${attr(scope)}"></span>
      ${selectionModeButtonHtml(scope, selection, attr)}
      <button type="button" class="entity-filter-clear" data-entity-filter-reset="${attr(scope)}"${entityFilterActive(scope) ? "" : " disabled"}>清除</button>
      <span class="at-sec-tools-sep" aria-hidden="true"></span>
      ${sectionLayoutSwitchHtml(scope)}
      <button type="button" class="${isSub ? "primary" : "secondary"} compact at-sec-add-btn" data-action="${isSub ? "create-subscriber" : "create-publisher"}">${isSub ? "+ 消息目标" : "+ 发布者"}</button>
    </div>
  </div>`;
}

function entityBulkToolbarHtml(scope) {
  const selection = entitySelections[scope];
  const states = scope === "publisher"
    ? [["ACTIVE", "启用监测"], ["DISABLED", "停用监测"]]
    : [["ACTIVE", "正常投递"], ["DELIVERY_PAUSED", "暂停投递"], ["BLOCKED", "加入黑名单"]];
  const linkModes = scope === "subscriber"
    ? [["INHERIT", "使用全局回退"], ["DISABLED", "关闭链接解析"], ["MENTION_ONLY", "仅 @bot 时解析"], ["ALWAYS", "始终解析"]]
    : null;
  return selectionToolbarHtml(scope, selection, { states, linkModes, clearLabel: "清空" }, esc, attr);
}

function syncEntitySelectionUi(scope) {
  const host = scope === "publisher" ? $("entityPublisherTableHost") : $("entitySubscriberTableHost");
  const root = pageRoot();
  syncBulkSelectionUi(
    root,
    scope,
    entitySelections[scope],
    '[data-entity-card], tbody tr',
    host?.closest(".at-dir-section"),
  );
}

function entityCheckbox(scope, item) {
  const name = item.name || item.externalId || `#${item.id}`;
  return selectionCheckboxHtml(scope, item.id, entitySelections[scope].has(item.id), name, esc, attr);
}

function renderEntityCheckbox(scope, item) {
  return entityCheckbox(scope, item);
}

function bindEntityBulkSelection(scope, host) {
  host.querySelectorAll(`[data-bulk-select="${scope}"]`).forEach(input => {
    input.onchange = () => {
      const selection = entitySelections[scope];
      const added = selection.select(input.dataset.id, input.checked, BULK_ACTION_LIMIT);
      if (input.checked && !added) {
        input.checked = false;
        notify(`单次最多选择 ${BULK_ACTION_LIMIT} 项`, true);
        return;
      }
      syncEntityBulkCheckboxes(scope);
    };
  });
  host.querySelectorAll('[data-entity-card], tbody tr').forEach(row => {
    row.onclick = event => {
      const selection = entitySelections[scope];
      if (!selection.active || event.target.closest('button, a, input, label, select, textarea, [data-action]')) return;
      const checkbox = row.querySelector(`[data-bulk-select="${scope}"]`);
      if (!checkbox) return;
      const nextSelected = !selection.has(checkbox.dataset.id);
      const added = selection.select(checkbox.dataset.id, nextSelected, BULK_ACTION_LIMIT);
      if (nextSelected && !added) {
        notify(`单次最多选择 ${BULK_ACTION_LIMIT} 项`, true);
        return;
      }
      checkbox.checked = nextSelected;
      syncEntityBulkCheckboxes(scope);
    };
  });
}

async function handleEntityBulkAction(action, button) {
  const scope = button.dataset.scope;
  if (!entitySelections[scope]) return;
  const selection = entitySelections[scope];
  if (action === "bulk-exit-mode") {
    selection.deactivate();
    refreshEntitySectionTable("publisher", false);
    refreshEntitySectionTable("subscriber", false);
    return;
  }
  if (action === "bulk-select-visible") {
    selection.selectVisible(true, BULK_ACTION_LIMIT);
    syncEntityBulkCheckboxes(scope);
    return;
  }
  if (action === "bulk-clear-selection") {
    selection.clear();
    syncEntityBulkCheckboxes(scope);
    return;
  }
  const ids = selection.ids().map(Number);
  if (!ids.length) return;
  if (ids.length > BULK_ACTION_LIMIT) {
    notify(`单次最多操作 ${BULK_ACTION_LIMIT} 项，请清空选择后分批执行`, true);
    return;
  }
  if (action !== "bulk-delete" && action !== "bulk-apply-state" && action !== "bulk-apply-link-mode") return;
  const sourceRows = scope === "publisher" ? state.cache.publishers : state.cache.subscribers;
  const selectedRows = (sourceRows || []).filter(row => selection.has(row.id));
  if (action === "bulk-delete") {
    const noun = scope === "publisher" ? "发布者" : "消息目标";
    const cascade = scope === "publisher"
      ? "所选发布者及其关联订阅、检测状态和绘图主题都会被删除。"
      : "所选消息目标及其关联订阅和单独的链接解析设置都会被删除。";
    const names = selectedRows.slice(0, 8).map(row => row.name || row.externalId || `#${row.id}`);
    const more = ids.length > names.length ? `等 ${ids.length} 项` : "";
    if (!(await confirmDanger(`批量删除${noun}`, `确认删除：${names.join("、")}${more}。${cascade}`, { confirmText: `删除 ${ids.length} 项` }))) return;
  }
  if (action === "bulk-apply-state" || action === "bulk-apply-link-mode") {
    const control = pageRoot().querySelector(action === "bulk-apply-state"
      ? `[data-bulk-state="${scope}"]`
      : `[data-bulk-link-mode="${scope}"]`);
    if (!control?.value) {
      notify("请先选择要应用的批量设置", true);
      return;
    }
    if (action === "bulk-apply-link-mode" && control.value === "INHERIT" &&
        !(await confirmDanger("清除单独的链接解析设置", `将清除所选 ${ids.length} 个消息目标的单独设置，使其使用全局回退。`, { confirmText: "清除并应用" }))) return;
  }
  await withButtonLoading(button, "处理中...", async () => {
    const endpoint = scope === "publisher" ? "/publishers/batch" : "/subscribers/batch";
    const payload = action === "bulk-delete"
      ? { ids, action: "DELETE" }
      : action === "bulk-apply-state"
        ? { ids, action: "SET_STATE", state: pageRoot().querySelector(`[data-bulk-state="${scope}"]`).value }
        : { ids, action: "SET_LINK_PARSE", linkParseTriggerMode: pageRoot().querySelector(`[data-bulk-link-mode="${scope}"]`).value };
    const result = await api(endpoint, { method: "POST", body: JSON.stringify(payload) });
    selection.clear();
    const failedIds = (result.failures || []).map(failure => String(failure.id));
    const failedRows = selectedRows.filter(row => failedIds.includes(String(row.id)));
    selection.replaceSelection(failedIds);
    invalidate("dashboard", "subscriptions", "publishers", "subscribers");
    await loadEntities(true);
    syncEntityBulkCheckboxes(scope);
    const message = [result.message, ...(result.warnings || [])].filter(Boolean).join("；");
    if (result.failures?.length) {
      const details = result.failures.slice(0, 3).map(failure => {
        const name = failedRows.find(row => String(row.id) === String(failure.id));
        return `${name?.name || failure.id}：${failure.message}`;
      });
      notify(`${message}。失败项已保留选择，可调整后重试：${details.join("；")}`, true);
    } else {
      notify(message || (action === "bulk-delete" ? `已删除 ${ids.length} 项` : `已更新 ${ids.length} 项`), !!result.warnings?.length);
    }
  });
}

function toggleEntitySelectionMode(scope) {
  const selection = entitySelections[scope];
  if (selection.active) selection.deactivate();
  else {
    entitySelections[scope === "publisher" ? "subscriber" : "publisher"].deactivate();
    selection.activate();
  }
  refreshEntitySectionTable("publisher", false);
  refreshEntitySectionTable("subscriber", false);
  syncEntitySelectionUi("publisher");
  syncEntitySelectionUi("subscriber");
}

function fmtShortDate(epochSec) {
  if (!epochSec) return "-";
  const d = new Date(Number(epochSec) * 1000);
  if (Number.isNaN(d.getTime())) return "-";
  return `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()}`;
}

function entityCopyIdChip(externalId, kindLabel) {
  const idText = externalId || "-";
  return `<button type="button" class="at-inline-id" data-action="copy-entity-id" data-copy-value="${attr(externalId || "")}" title="${attr(`点击复制 ID：${idText}`)}">
    <span>${esc(kindLabel)}</span>
    <span class="mono">${esc(idText)}</span>
    <svg class="ui-svg-icon sm at-inline-copy-ico" viewBox="0 0 24 24" aria-hidden="true"><rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
  </button>`;
}

function priorityAccountChip(accountId) {
  return accountId
    ? `<span class="at-priority-chip mono" title="${attr(`优先发送账号：${accountId}`)}">优先 ${esc(accountId)}</span>`
    : "";
}

function publisherActionsHtml(p) {
  return `<div class="at-card-foot-primary"><div class="at-card-icon-actions entity-item-actions">
      <button type="button" class="entity-refresh-button at-ghost-act" data-action="refresh-publisher-profile" data-id="${p.id}" title="刷新资料" aria-label="刷新资料"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/></svg></button>
      <button type="button" class="at-ghost-act" data-action="publisher-detail" data-id="${p.id}">详情</button>
      <button type="button" class="at-ghost-act" data-action="edit-publisher" data-id="${p.id}">编辑</button>
      <button type="button" class="at-ghost-act is-danger" data-action="delete-publisher" data-id="${p.id}">删除</button>
    </div><div class="at-card-subscribe-action"><button type="button" class="entity-subscribe-btn compact" data-action="quick-subscribe-publisher" data-id="${p.id}" title="为此发布者添加订阅">+ 订阅</button></div></div>`;
}

function subscriberActionsHtml(s) {
  return `<div class="at-card-foot-primary"><div class="at-card-icon-actions entity-item-actions">
      <button type="button" class="entity-refresh-button at-ghost-act" data-action="refresh-subscriber-profile" data-id="${s.id}" title="刷新资料" aria-label="刷新资料"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/></svg></button>
      <button type="button" class="at-ghost-act" data-action="subscriber-detail" data-id="${s.id}">详情</button>
      <button type="button" class="at-ghost-act" data-action="edit-subscriber" data-id="${s.id}">编辑</button>
      <button type="button" class="at-ghost-act is-danger" data-action="delete-subscriber" data-id="${s.id}">删除</button>
    </div><div class="at-card-subscribe-action"><button type="button" class="entity-subscribe-btn compact" data-action="quick-subscribe-subscriber" data-id="${s.id}" title="为此目标添加订阅">+ 订阅</button></div></div>`;
}

function publisherDirectoryCardsHtml(filteredPublishers) {
  if (!filteredPublishers.length) {
    return `<div class="at-dir-empty">
      <p>没有匹配的发布者</p>
      <button type="button" class="secondary compact" data-action="create-publisher">+ 添加发布者</button>
    </div>`;
  }
  return `<div class="at-pub-grid">${filteredPublishers.map((p, idx) => {
    const info = platformLabelInfo(p.platformId);
    const isDisabled = p.state !== "ACTIVE";
    const isLive = (p.liveStatuses || []).some(s => String(s.status || "").toUpperCase() === "OPEN");
    return `<article class="at-pub-card${isDisabled ? " is-disabled" : ""}${isLive ? " is-live-now" : ""}" data-entity-card="publisher:${p.id}" style="--stagger:${Math.min(idx, 10)};--plat-tone:${attr(info.tone)}">
      <div class="at-pub-cover">
        ${p.bannerUri
          ? mediaImage(p.bannerUri, "at-pub-cover-img", p.platformId, "COVER")
          : `<div class="at-pub-cover-fallback"></div>`}
        <div class="at-pub-cover-scrim"></div>
        <div class="at-pub-cover-top">
          ${platformTag(p.platformId, p.platformId)}
          <div class="at-pub-cover-badges">
            ${isDisabled ? `<span class="pill bad">已停用</span>` : ""}
            ${publisherLiveStatusCell(p)}
          </div>
        </div>
      </div>
      <div class="at-pub-body">
        <div class="at-pub-head">
          ${renderEntityCheckbox("publisher", p)}
          <div class="at-pub-avatar-wrap">
            ${mediaImage(p.avatarUri, "avatar at-pub-avatar", p.platformId, "AVATAR")}
          </div>
          <div class="at-pub-id-copy">
            <strong class="at-pub-name" title="${attr(p.name || p.externalId)}">${esc(p.name || p.externalId || "-")}</strong>
            ${entityCopyIdChip(p.externalId, label(p.kind))}
          </div>
          ${subscriptionCountButton("publisher-subscriptions", p.id, p.subscriptionCount, "查看关联订阅")}
        </div>
        <div class="at-pub-theme-row">
          <span class="at-pub-theme-label">卡片主题</span>
          <div class="at-pub-theme-slot">${themeSwatch(p.drawTheme)}</div>
          <span class="at-pub-date mono" title="创建时间 ${attr(fmtTime(p.createTime))}">${esc(fmtShortDate(p.createTime))}</span>
        </div>
      </div>
      <footer class="at-card-foot">
        ${publisherActionsHtml(p)}
      </footer>
    </article>`;
  }).join("")}</div>`;
}

function publisherDirectoryRowsHtml(filteredPublishers) {
  if (!filteredPublishers.length) {
    return `<div class="at-dir-empty"><p>没有匹配的发布者</p></div>`;
  }
  return `<div class="at-dir-list">${filteredPublishers.map((p, idx) => {
    const isDisabled = p.state !== "ACTIVE";
    const isLive = (p.liveStatuses || []).some(s => String(s.status || "").toUpperCase() === "OPEN");
    return `<article class="at-dir-row at-pub-row${isDisabled ? " is-disabled" : ""}${isLive ? " is-live-now" : ""}" data-entity-card="publisher:${p.id}" style="--stagger:${Math.min(idx, 10)}">
      <div class="at-row-identity">
        ${renderEntityCheckbox("publisher", p)}
        ${mediaImage(p.avatarUri, "avatar at-row-avatar", p.platformId, "AVATAR")}
        <div class="at-row-id-copy">
          <div class="at-row-title-line">
            <strong>${esc(p.name || p.externalId || "-")}</strong>
            ${platformTag(p.platformId, p.platformId)}
            ${isDisabled ? `<span class="pill bad">已停用</span>` : ""}
          </div>
          ${entityCopyIdChip(p.externalId, label(p.kind))}
        </div>
      </div>
      <div class="at-row-visual">
        ${p.bannerUri ? mediaImage(p.bannerUri, "header-image at-row-banner", p.platformId, "COVER") : `<span class="at-row-muted">无头图</span>`}
        ${themeSwatch(p.drawTheme)}
      </div>
      <div class="at-row-meta">
        ${publisherLiveStatusCell(p)}
        ${subscriptionCountButton("publisher-subscriptions", p.id, p.subscriptionCount, "查看关联订阅")}
      </div>
      <div class="at-row-actions-dock entity-row-actions-dock">
        ${publisherActionsHtml(p)}
      </div>
    </article>`;
  }).join("")}</div>`;
}

function subscriberStatusBadgeHtml(stateValue) {
  const normalized = stateValue === "DISABLED" ? "DELIVERY_PAUSED" : String(stateValue || "ACTIVE");
  const tone = normalized === "ACTIVE" ? "ok" : normalized === "DELIVERY_PAUSED" ? "warn" : "bad";
  const text = subscriberStateText(normalized);
  return `<span class="at-tgt-state-pill is-${tone}" title="投递状态：${attr(text)}">
    <i class="at-tgt-state-dot" aria-hidden="true"></i>
    <span>${esc(text)}</span>
  </span>`;
}

function linkParseBadgeHtml(target) {
  const modeText = linkParseModeLabel(target.effectiveLinkParseTriggerMode);
  const custom = target.linkParseConfigSource === "CUSTOM";
  const modeCode = String(target.effectiveLinkParseTriggerMode || "DISABLED");
  const modeOverrides = Object.entries(normalizedLinkParsePlatformModes(target.linkParsePlatformModes));
  const drawOverrides = Object.entries(normalizedDrawPlatformLayouts(target.drawPlatformLayouts));
  const overrideCount = new Set([...modeOverrides.map(([p]) => p), ...drawOverrides.map(([p]) => p)]).size;
  const tone = modeCode === "ALWAYS" ? "is-always" : modeCode === "MENTION_ONLY" ? "is-mention" : "is-off";
  const summaryParts = [];
  if (modeOverrides.length) {
    summaryParts.push(`链接解析覆盖：${modeOverrides.map(([platformId, mode]) => `${platformId}=${linkParseModeLabel(mode)}`).join("，")}`);
  }
  if (drawOverrides.length) {
    summaryParts.push(`绘图主题覆盖：${drawOverrides.map(([platformId, layout]) => `${platformId}=${drawLayoutDisplayName(layout)}`).join("，")}`);
  }
  const overrideSummary = summaryParts.length ? `；${summaryParts.join("；")}` : "";
  return `<span class="at-lp-chip ${tone}" title="链接解析策略：${attr(modeText)}（${custom ? "自定义" : "全局回退"}）${attr(overrideSummary)}">
    <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/></svg>
    <b>${esc(modeText)}</b>
    <small>${custom ? "自定义" : "全局"}</small>
    ${overrideCount ? `<small class="is-plugin-override">+${overrideCount} 插件</small>` : ""}
  </span>`;
}

function subscriberDirectoryCardsHtml(filteredSubscribers) {
  if (!filteredSubscribers.length) {
    return `<div class="at-dir-empty">
      <p>没有匹配的消息目标</p>
      <button type="button" class="secondary compact" data-action="create-subscriber">+ 添加消息目标</button>
    </div>`;
  }
  return `<div class="at-tgt-grid">${filteredSubscribers.map((s, idx) => {
    const info = platformLabelInfo(s.platformId);
    const normalizedState = s.state === "DISABLED" ? "DELIVERY_PAUSED" : String(s.state || "ACTIVE");
    const stateCls = normalizedState === "ACTIVE" ? "is-active" : normalizedState === "DELIVERY_PAUSED" ? "is-paused" : "is-blocked";
    return `<article class="at-tgt-card at-tgt-tile ${stateCls}" data-entity-card="subscriber:${s.id}" style="--stagger:${Math.min(idx, 10)};--plat-tone:${attr(info.tone)}">
      <div class="at-tgt-tile-top">
        ${renderEntityCheckbox("subscriber", s)}
        ${mediaImage(s.avatarUri, "avatar at-tgt-tile-avatar", s.platformId, "AVATAR")}
        <div class="at-tgt-id-copy">
          <div class="at-tgt-title-line">
            <strong title="${attr(s.name || s.externalId)}">${esc(s.name || s.externalId || "-")}</strong>
            ${platformTag(s.platformId, s.platformId)}
            ${subscriberStatusBadgeHtml(s.state)}
          </div>
          <div class="at-tgt-sub-line">
            ${entityCopyIdChip(s.externalId, label(s.targetKind))}
            ${priorityAccountChip(s.accountId)}
          </div>
        </div>
      </div>
      <div class="at-tgt-status-strip">
        ${linkParseBadgeHtml(s)}
        ${subscriptionCountButton("subscriber-subscriptions", s.id, s.subscriptionCount, "查看订阅发布者")}
      </div>
      <footer class="at-card-foot at-tgt-tile-foot">
        ${subscriberActionsHtml(s)}
      </footer>
    </article>`;
  }).join("")}</div>`;
}

function subscriberDirectoryRowsHtml(filteredSubscribers) {
  if (!filteredSubscribers.length) {
    return `<div class="at-dir-empty"><p>没有匹配的消息目标</p></div>`;
  }
  return `<div class="at-dir-list">${filteredSubscribers.map((s, idx) => {
    const normalizedState = s.state === "DISABLED" ? "DELIVERY_PAUSED" : String(s.state || "ACTIVE");
    const stateCls = normalizedState === "ACTIVE" ? "is-active" : normalizedState === "DELIVERY_PAUSED" ? "is-paused" : "is-blocked";
    return `<article class="at-dir-row at-tgt-row ${stateCls}" data-entity-card="subscriber:${s.id}" style="--stagger:${Math.min(idx, 10)}">
      <div class="at-row-identity">
        ${renderEntityCheckbox("subscriber", s)}
        ${mediaImage(s.avatarUri, "avatar at-row-avatar", s.platformId, "AVATAR")}
        <div class="at-row-id-copy">
          <div class="at-row-title-line">
            <strong>${esc(s.name || s.externalId || "-")}</strong>
            ${platformTag(s.platformId, s.platformId)}
          </div>
          <div class="at-tgt-sub-line">
            ${entityCopyIdChip(s.externalId, label(s.targetKind))}
            ${priorityAccountChip(s.accountId)}
          </div>
        </div>
      </div>
      <div class="at-row-status-col">
        ${subscriberStatusBadgeHtml(s.state)}
        ${linkParseBadgeHtml(s)}
      </div>
      <div class="at-row-meta">
        ${subscriptionCountButton("subscriber-subscriptions", s.id, s.subscriptionCount, "查看订阅发布者")}
        <span class="at-pub-date mono">${esc(fmtShortDate(s.createTime))}</span>
      </div>
      <div class="at-row-actions-dock entity-row-actions-dock">
        ${subscriberActionsHtml(s)}
      </div>
    </article>`;
  }).join("")}</div>`;
}

function publishersTableHtml(filteredPublishers) {
  if (isAtelierStyle()) {
    return activeSectionLayout("publisher") === "rows"
      ? publisherDirectoryRowsHtml(filteredPublishers)
      : publisherDirectoryCardsHtml(filteredPublishers);
  }
  return renderTable(filteredPublishers, [
    { title: "平台", render: p => platformTag(p.platformId, p.platformId) },
    { title: "发布者", render: p => `<div class="bulk-identity-cell">${entitySelections.publisher.active ? entityCheckbox("publisher", p) : ""}${entityPublisherCell(p)}</div>` },
    { title: "头图", render: p => p.bannerUri ? mediaImage(p.bannerUri, "header-image", p.platformId, "COVER") : `<span class="sub-line">-</span>` },
    { title: "主题", render: p => themeSwatch(p.drawTheme) },
    { title: "直播状态", render: p => publisherLiveStatusCell(p) },
    { title: "订阅", render: p => subscriptionCountButton("publisher-subscriptions", p.id, p.subscriptionCount, "查看订阅用户") },
    { title: "状态", render: p => entityStatePill(p.state) },
    { title: "创建时间", render: p => `<span class="sub-line">${fmtTime(p.createTime)}</span>` },
    { title: "操作", render: p => `<div class="row-actions entity-row-actions">
      <button type="button" class="entity-refresh-button icon-button" data-action="refresh-publisher-profile" data-id="${p.id}" title="刷新资料" aria-label="刷新资料"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/></svg></button>
      <button type="button" class="entity-subscribe-btn compact" data-action="quick-subscribe-publisher" data-id="${p.id}" title="为此发布者添加订阅">+ 订阅</button>
      <button type="button" class="entity-detail-button compact" data-action="publisher-detail" data-id="${p.id}">详情</button>
      <button type="button" class="secondary compact" data-action="edit-publisher" data-id="${p.id}">编辑</button>
      <button type="button" class="danger compact" data-action="delete-publisher" data-id="${p.id}">删除</button>
    </div>` },
  ]);
}

function subscribersTableHtml(filteredSubscribers) {
  if (isAtelierStyle()) {
    return activeSectionLayout("subscriber") === "rows"
      ? subscriberDirectoryRowsHtml(filteredSubscribers)
      : subscriberDirectoryCardsHtml(filteredSubscribers);
  }
  return renderTable(filteredSubscribers, [
    { title: "平台", render: s => platformTag(s.platformId, s.platformId) },
    { title: "目标", render: s => `<div class="bulk-identity-cell">${entitySelections.subscriber.active ? entityCheckbox("subscriber", s) : ""}${entitySubscriberCell(s)}</div>` },
    { title: "链接解析", render: s => linkParseCell(s) },
    { title: "订阅", render: s => subscriptionCountButton("subscriber-subscriptions", s.id, s.subscriptionCount, "查看订阅发布者") },
    { title: "状态", render: s => subscriberStatePill(s.state) },
    { title: "创建时间", render: s => `<span class="sub-line">${fmtTime(s.createTime)}</span>` },
    { title: "操作", render: s => `<div class="row-actions entity-row-actions">
      <button type="button" class="entity-refresh-button icon-button" data-action="refresh-subscriber-profile" data-id="${s.id}" title="刷新资料" aria-label="刷新资料"><svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><path d="M21 12a9 9 0 1 1-2.64-6.36"/><polyline points="21 3 21 9 15 9"/></svg></button>
      <button type="button" class="entity-subscribe-btn compact" data-action="quick-subscribe-subscriber" data-id="${s.id}" title="为此目标添加订阅">+ 订阅</button>
      <button type="button" class="entity-detail-button compact" data-action="subscriber-detail" data-id="${s.id}">详情</button>
      <button type="button" class="secondary compact" data-action="edit-subscriber" data-id="${s.id}">编辑</button>
      <button type="button" class="danger compact" data-action="delete-subscriber" data-id="${s.id}">删除</button>
    </div>` },
  ]);
}

function disconnectEntityMedia() {
  for (const observer of entityMediaObservers.values()) observer.disconnect();
  entityMediaObservers.clear();
}

function loadEntitySectionMedia(host) {
  entityMediaObservers.get(host)?.disconnect();
  entityMediaObservers.delete(host);
  const rows = host.querySelectorAll("article[data-entity-card], tbody tr");
  if (rows.length < 24 || typeof IntersectionObserver === "undefined") {
    hydrateMediaImages(host).catch(handleError);
    return;
  }
  const observer = new IntersectionObserver(entries => {
    for (const { target, isIntersecting } of entries) {
      if (!isIntersecting || !target.isConnected) continue;
      observer.unobserve(target);
      hydrateMediaImages(target).catch(handleError);
    }
  }, { root: $("content"), rootMargin: "240px 0px" });
  entityMediaObservers.set(host, observer);
  for (const row of rows) observer.observe(row);
}

function refreshEntitySectionTable(scope, animate = true) {
  const isSub = scope === "subscriber";
  const host = pageRoot().querySelector(isSub ? "#entitySubscriberTableHost" : "#entityPublisherTableHost");
  if (!host || host.closest("[hidden]")) return;
  const allRows = isSub ? (state.cache.subscribers || []) : (state.cache.publishers || []);
  const platform = entityFilters[`${scope}Platform`];
  const stateValue = entityFilters[`${scope}State`];
  const keyword = entityFilters[`${scope}Query`];
  const layout = isAtelierStyle() ? activeSectionLayout(scope) : "classic";
  const signature = JSON.stringify([layout, platform, stateValue, keyword, entitySelections[scope].active]);
  const previous = renderedSections.get(host);
  if (previous?.rows === allRows && previous.signature === signature) {
    const visible = filterEntityRows(allRows, platform, stateValue, keyword);
    entitySelections[scope].setVisible(visible.map(item => item.id));
    syncEntitySelectionUi(scope);
    return;
  }

  const filtered = filterEntityRows(allRows, platform, stateValue, keyword);
  const selection = entitySelections[scope];
  selection.setVisible(filtered.map(item => item.id));
  const stateControl = pageRoot().querySelector(`[data-bulk-state="${scope}"]`);
  const linkControl = pageRoot().querySelector(`[data-bulk-link-mode="${scope}"]`);
  const savedState = stateControl?.value || "";
  const savedLink = linkControl?.value || "";
  host.innerHTML = isSub ? subscribersTableHtml(filtered) : publishersTableHtml(filtered);
  if (stateControl) pageRoot().querySelector(`[data-bulk-state="${scope}"]`).value = savedState;
  if (linkControl) pageRoot().querySelector(`[data-bulk-link-mode="${scope}"]`).value = savedLink;
  renderedSections.set(host, { rows: allRows, signature });
  if (animate) animateFilterResults(host);
  loadEntitySectionMedia(host);
  const summary = pageRoot().querySelector(`[data-entity-summary="${scope}"]`);
  if (summary) summary.textContent = `${filtered.length} / ${allRows.length}`;
  const reset = pageRoot().querySelector(`[data-entity-filter-reset="${scope}"]`);
  if (reset) reset.disabled = !entityFilterActive(scope);
  bindEntityBulkSelection(scope, host);
  host.querySelectorAll(`[data-bulk-select="${scope}"]`).forEach(input => {
    input.checked = selection.has(input.dataset.id);
  });
  syncEntitySelectionUi(scope);
}

function syncEntityBulkCheckboxes(scope) {
  const selection = entitySelections[scope];
  const host = pageRoot().querySelector(scope === "subscriber" ? "#entitySubscriberTableHost" : "#entityPublisherTableHost");
  host?.querySelectorAll(`[data-bulk-select="${scope}"]`).forEach(input => {
    input.checked = selection.has(input.dataset.id);
  });
  syncEntitySelectionUi(scope);
}

function bindEntityFilters() {
  pageRoot().querySelectorAll("[data-entity-filter]").forEach(select => {
    select.onchange = () => {
      entityFilters[select.dataset.entityFilter] = select.value;
      refreshEntitySectionTable(select.dataset.entityScope);
    };
  });
  pageRoot().querySelectorAll("[data-entity-search]").forEach(input => {
    const scope = input.dataset.entityScope;
    const apply = () => {
      if (!input.isConnected) return;
      entityFilters[input.dataset.entitySearch] = input.value.trim();
      refreshEntitySectionTable(scope);
    };
    input.oninput = () => {
      clearTimeout(entityFilterTimers[scope]);
      entityFilterTimers[scope] = setTimeout(apply, 150);
    };
    input.onkeydown = event => {
      if (event.key !== "Enter") return;
      clearTimeout(entityFilterTimers[scope]);
      apply();
    };
  });
  pageRoot().querySelectorAll("[data-entity-filter-reset]").forEach(button => {
    button.onclick = () => {
      const scope = button.dataset.entityFilterReset;
      clearTimeout(entityFilterTimers[scope]);
      entityFilters[`${scope}Platform`] = "";
      entityFilters[`${scope}State`] = "";
      entityFilters[`${scope}Query`] = "";
      const bar = pageRoot().querySelector(`[data-entity-filter-bar="${scope}"]`);
      if (bar) {
        bar.querySelectorAll("select, input").forEach(ctrl => { ctrl.value = ""; });
        if (ctx.ui.syncAdaptiveFilters) ctx.ui.syncAdaptiveFilters(bar);
      }
      refreshEntitySectionTable(scope);
    };
  });
}

async function loadEntities(force) {
  const request = beginPageRequest("entities");
  const [publishers, subscribers] = await Promise.all([
    force || !state.cache.publishers ? api("/publishers") : state.cache.publishers,
    force || !state.cache.subscribers ? api("/subscribers") : state.cache.subscribers,
    loadDrawLayouts(force),
  ]);
  if (!isCurrentPageRequest(request)) return;
  entitySelections.publisher.reconcileAvailable(publishers.map(row => row.id));
  entitySelections.subscriber.reconcileAvailable(subscribers.map(row => row.id));
  entitySelections.publisher.setVisible(filterEntityRows(
    publishers,
    entityFilters.publisherPlatform,
    entityFilters.publisherState,
    entityFilters.publisherQuery,
  ).map(row => row.id));
  entitySelections.subscriber.setVisible(filterEntityRows(
    subscribers,
    entityFilters.subscriberPlatform,
    entityFilters.subscriberState,
    entityFilters.subscriberQuery,
  ).map(row => row.id));
  state.cache.publishers = publishers;
  state.cache.subscribers = subscribers;
  normalizeEntityFilters("publisher", publishers);
  normalizeEntityFilters("subscriber", subscribers);
  const liveCount = publishers.filter(p => (p.liveStatuses || []).some(s => String(s.status || "").toUpperCase() === "OPEN")).length;
  const activeTargets = subscribers.filter(s => s.state === "ACTIVE").length;
  const viewTab = activeEntityTab();
  const activePct = Math.round((activeTargets / Math.max(1, subscribers.length)) * 100);
  const islandMode = ctx.ui.getIslandMode ? ctx.ui.getIslandMode("entities", "island") : "island";
  if (ctx.ui.setTopbarContext) {
    ctx.ui.setTopbarContext({
      tone: liveCount > 0 ? "ok" : "info",
      badgeHtml: `<span class="live-pulse-dot${liveCount > 0 ? "" : " is-idle"}" aria-hidden="true"></span><b>${liveCount} 直播</b>`,
      controlsHtml: `
        <div class="entities-seg-bar at-topbar-seg" role="tablist" aria-label="显示区域">
          <div class="atelier-seg-glide" id="entityTabGlide" aria-hidden="true"></div>
          <button type="button" class="entities-seg-btn${viewTab === "all" ? " active" : ""}" data-entity-tab="all" data-action="set-entity-tab" data-id="all" aria-selected="${viewTab === "all"}">全部</button>
          <button type="button" class="entities-seg-btn${viewTab === "publishers" ? " active" : ""}" data-entity-tab="publishers" data-action="set-entity-tab" data-id="publishers" aria-selected="${viewTab === "publishers"}">发布者 <small>${publishers.length}</small></button>
          <button type="button" class="entities-seg-btn${viewTab === "subscribers" ? " active" : ""}" data-entity-tab="subscribers" data-action="set-entity-tab" data-id="subscribers" aria-selected="${viewTab === "subscribers"}">消息目标 <small>${subscribers.length}</small></button>
        </div>`,
    });
  }
  entityTabGlideReady = false;
  sectionLayoutGlideReady.publisher = false;
  sectionLayoutGlideReady.subscriber = false;
  disconnectEntityMedia();
  pageRoot().innerHTML = `
    <section class="page entities-page">
      <section class="panel full atelier-only at-island at-dock-eliminated entities-hero tone-ok" data-island-key="entities" data-island-mode="${attr(islandMode)}">
        <div class="at-island-main">
          <div class="at-island-id">
            <span class="at-island-icon" aria-hidden="true">
              <svg class="ui-svg-icon" viewBox="0 0 24 24"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/></svg>
            </span>
            <div class="at-island-head">
              <div class="at-island-title-row">
                <h2>发布者与目标</h2>
                <span class="at-island-stat">
                  <span class="live-pulse-dot" aria-hidden="true"></span>
                  <b>${liveCount} 直播</b>
                </span>
              </div>
              <span class="at-island-progress" aria-hidden="true"><i style="width:${activePct}%"></i></span>
            </div>
          </div>
          <div class="at-dock-tags" aria-label="发布者与目标摘要">
            <span class="at-dock-tag info" title="已收录内容源"><span>发布者</span><b>${publishers.length}</b></span>
            <span class="at-dock-tag info" title="群组 / 频道 / 私聊"><span>目标</span><b>${subscribers.length}</b></span>
            <span class="at-dock-tag ok" title="正常接收推送目标"><span>活跃</span><b>${activeTargets}</b></span>
          </div>
          <div class="at-island-seg">
            <div class="entities-seg-bar" role="tablist" aria-label="视图切换">
              <div class="atelier-seg-glide" aria-hidden="true"></div>
              <button type="button" class="entities-seg-btn${viewTab === "all" ? " active" : ""}" data-entity-tab="all" data-action="set-entity-tab" data-id="all">全部</button>
              <button type="button" class="entities-seg-btn${viewTab === "publishers" ? " active" : ""}" data-entity-tab="publishers" data-action="set-entity-tab" data-id="publishers">发布者 <small>${publishers.length}</small></button>
              <button type="button" class="entities-seg-btn${viewTab === "subscribers" ? " active" : ""}" data-entity-tab="subscribers" data-action="set-entity-tab" data-id="subscribers">消息目标 <small>${subscribers.length}</small></button>
            </div>
          </div>
          <div class="at-island-actions">
            <button type="button" class="secondary compact" data-action="create-publisher">+ 发布者</button>
            <button type="button" class="primary compact" data-action="create-subscriber">+ 消息目标</button>
          </div>
        </div>
      </section>
      <section id="entitiesPublishersSection" class="panel full at-dir-section"${isAtelierStyle() && viewTab === "subscribers" ? " hidden" : ""}>
        <div class="panel-head at-dir-section-head">
          <div class="at-dir-heading">
            <h2>发布者</h2>
            <span class="at-dir-count">${publishers.length}</span>
          </div>
          <button class="add-button at-classic-only-add" data-action="create-publisher">添加</button>
        </div>
        ${entityFilterBar("publisher", publishers)}
        ${entityBulkToolbarHtml("publisher")}
        <div id="entityPublisherTableHost" class="entity-table entity-publisher-table"></div>
      </section>
      <section id="entitiesSubscribersSection" class="panel full at-dir-section"${isAtelierStyle() && viewTab === "publishers" ? " hidden" : ""}>
        <div class="panel-head at-dir-section-head">
          <div class="at-dir-heading">
            <h2>消息目标</h2>
            <span class="at-dir-count">${subscribers.length}</span>
          </div>
          <button class="add-button at-classic-only-add" data-action="create-subscriber">添加</button>
        </div>
        ${entityFilterBar("subscriber", subscribers)}
        ${entityBulkToolbarHtml("subscriber")}
        <div id="entitySubscriberTableHost" class="entity-table entity-subscriber-table"></div>
      </section>
    </section>`;
  bindEntityFilters();
  refreshEntitySectionTable("publisher", false);
  refreshEntitySectionTable("subscriber", false);
  if (ctx.ui.enhanceAdaptiveFilters) ctx.ui.enhanceAdaptiveFilters(pageRoot());
  requestAnimationFrame(() => {
    syncEntityTabGlide(true);
    syncAllSectionLayoutGlides(true);
  });
  if (lastHighlightedEntity) {
    const marker = lastHighlightedEntity;
    lastHighlightedEntity = null;
    const card = pageRoot().querySelector(`[data-entity-card="${marker.scope}:${marker.id}"]`);
    const selector = marker.scope === "publisher"
      ? `[data-action="edit-publisher"][data-id="${marker.id}"]`
      : `[data-action="edit-subscriber"][data-id="${marker.id}"]`;
    const targetNode = card || pageRoot().querySelector(selector)?.closest("tr");
    if (targetNode) {
      targetNode.classList.add("at-row-flash");
      setTimeout(() => targetNode.classList.remove("at-row-flash"), 1400);
    }
  }
}

function entityPublisherCell(publisher) {
  if (!publisher) return identity("-", "-", null);
  return identityMeta(
    publisher.name,
    publisher.avatarUri,
    publisher.platformId,
    "AVATAR",
    publisher.platformId,
    label(publisher.kind),
    publisher.externalId,
    { showPlatform: false },
  );
}

function subscriptionCountButton(action, id, count, title) {
  const value = Number(count || 0);
  return `<button type="button" class="entity-subscription-button" data-action="${attr(action)}" data-id="${attr(id)}" title="${attr(title)}">
    <strong>${value}</strong><span>条</span>
  </button>`;
}

function publisherLiveStatusCell(publisher) {
  const liveSubscriptionCount = Number(publisher.liveSubscriptionCount || 0);
  if (liveSubscriptionCount <= 0) {
    return `<span class="entity-live-empty" title="启用开播或下播订阅后显示状态">
      <span class="entity-live-dot"></span>
      <span class="entity-live-text">未订阅直播</span>
    </span>`;
  }
  const status = (publisher.liveStatuses || [])[0];
  if (!status) {
    return liveStatusButton(publisher.id, "WAITING", "待检测", `${liveSubscriptionCount} 个直播订阅`);
  }
  const statusValue = String(status.status || "").toUpperCase();
  const observed = status.lastObservedAtEpochSeconds ? `最后观察：${fmtTime(status.lastObservedAtEpochSeconds)}` : "尚未记录观察时间";
  return liveStatusButton(
    publisher.id,
    statusValue,
    liveStatusLabel(statusValue),
    `${observed}；${liveSubscriptionCount} 个直播订阅`,
  );
}

function liveStatusLabel(status) {
  const map = {
    OPEN: "直播中",
    CLOSE: "未开播",
    ROUND: "轮播中",
    WAITING: "待检测",
  };
  return map[status] || label(status);
}

function liveStatusClass(status) {
  const map = {
    OPEN: "is-live",
    CLOSE: "is-offline",
    ROUND: "is-round",
    WAITING: "is-waiting",
  };
  return map[status] || "is-unknown";
}

function liveStatusButton(id, status, text, title) {
  return `<button type="button" class="entity-live-button ${liveStatusClass(status)}" data-action="publisher-live" data-id="${attr(id)}" title="${attr(title || "查看直播状态与记录")}">
    <span class="entity-live-dot"></span>
    <span class="entity-live-text">${esc(text || "-")}</span>
  </button>`;
}

function entitySubscriberCell(target) {
  if (!target) return identity("-", "-", null);
  return identityMeta(
    target.name,
    target.avatarUri,
    target.platformId,
    "AVATAR",
    target.platformId,
    label(target.targetKind),
    target.externalId,
    { showPlatform: false },
  );
}

function entityBannerHue(value) {
  let hash = 0;
  String(value || "").split("").forEach(char => {
    hash = ((hash << 5) - hash) + char.charCodeAt(0);
    hash |= 0;
  });
  return Math.abs(hash) % 360;
}

function entityBannerGlyph(name, fallback = "#") {
  const text = String(name || "").trim();
  const first = text ? Array.from(text)[0] : "";
  if (!first) return fallback;
  return /^[a-z]$/.test(first) ? first.toUpperCase() : first;
}

function modalEntityBannerHtml(item, kind = "publisher") {
  const isSub = kind === "subscriber";
  const displayName = item.name || item.externalId || "-";
  const externalId = String(item.externalId || "").trim();
  const typeLabel = label(isSub ? item.targetKind : item.kind);
  const statusPill = isSub ? subscriberStatePill(item.state) : entityStatePill(item.state);
  const hue = entityBannerHue(item.platformId || displayName);
  const glyph = entityBannerGlyph(item.name || item.externalId, isSub ? "T" : "P");
  const avatarHtml = item.avatarUri
    ? mediaImage(item.avatarUri, "avatar at-dlg-identity-avatar", item.platformId, "AVATAR")
    : "";
  return `<div class="at-dlg-identity" style="--entity-hue:${hue}">
    <div class="at-dlg-identity-avatar-frame${avatarHtml ? "" : " is-fallback"}">
      <span class="at-dlg-identity-avatar-glyph" aria-hidden="true">${esc(glyph)}</span>
      ${avatarHtml}
    </div>
    <div class="at-dlg-identity-main">
      <div class="at-dlg-identity-top">
        <strong class="at-dlg-identity-name" title="${attr(displayName)}">${esc(displayName)}</strong>
        <span class="at-dlg-identity-status">${statusPill}</span>
      </div>
      <div class="at-dlg-identity-meta">
        ${platformTag(item.platformId, item.platformId)}
        <button type="button" class="at-copy-chip" data-action="copy-entity-id" data-copy-value="${attr(externalId)}" title="${attr(externalId ? `点击复制 ID：${externalId}` : "暂无 ID")}"${externalId ? "" : " disabled"}>
          <span class="at-copy-chip-kind">${esc(typeLabel)}</span>
          <span class="mono">${esc(externalId || "-")}</span>
          <span class="at-copy-chip-ico" aria-hidden="true">
            <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><rect x="9" y="9" width="13" height="13" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/></svg>
          </span>
        </button>
      </div>
    </div>
  </div>`;
}

async function openPublisherDetail(id) {
  state.cache.publishers = await api("/publishers");
  const item = state.cache.publishers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("发布者不存在");
  const cursors = item.cursors || [];
  openModal("发布者详情", `
    <div class="entity-detail">
      ${modalEntityBannerHtml(item, "publisher")}
      <div class="plugin-detail-grid">
        ${detailItem("数据库 ID", item.id)}
        ${detailItem("平台", item.platformId)}
        ${detailItem("类型", label(item.kind))}
        ${detailItem("发布者 ID", item.externalId, true)}
        ${detailItem("状态", entityStateText(item.state))}
        ${detailItem("订阅数量", item.subscriptionCount || 0)}
        ${detailItem("创建用户", item.createUser)}
        ${detailItem("创建时间", fmtTime(item.createTime))}
        ${detailItem("头像角标", item.avatarBadgeKey || "-", true)}
        ${detailItem("挂件 URI", item.pendantUri || "-", true)}
      </div>
      <section class="plugin-detail-section">
        <div class="entity-detail-head">
          <h3>源游标</h3>
          <span class="entity-detail-count">${cursors.length} 条</span>
        </div>
        ${renderPublisherCursors(cursors)}
      </section>
    </div>
  `, null, {
    size: "drawer-wide",
    drawer: true,
    cancelText: "关闭",
  });
  await hydrateMediaImages($("modalBody"));
}

async function openPublisherLive(id) {
  state.cache.publishers = await api("/publishers");
  const item = state.cache.publishers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("发布者不存在");
  const liveStatuses = item.liveStatuses || [];
  const liveRecords = item.liveRecords || [];
  openModal("直播状态与记录", `
    <div class="entity-live-modal">
      ${liveModalSummary(item, liveStatuses.length, liveRecords.length)}
      <section class="plugin-detail-section">
        <div class="entity-detail-head">
          <h3>直播状态</h3>
          <span class="entity-detail-count">${liveStatuses.length} 条</span>
        </div>
        ${renderPublisherLiveStatuses(liveStatuses, item.platformId)}
      </section>
      <section class="plugin-detail-section">
        <div class="entity-detail-head">
          <h3>直播记录</h3>
          <span class="entity-detail-count">${liveRecords.length} 条</span>
        </div>
        ${renderPublisherLiveRecords(liveRecords, item.platformId)}
      </section>
    </div>
  `, null, {
    size: "drawer-wide",
    drawer: true,
    cancelText: "关闭",
  });
  await hydrateMediaImages($("modalBody"));
}

async function openPublisherSubscriptions(id) {
  if (!state.cache.publishers) state.cache.publishers = await api("/publishers");
  const item = state.cache.publishers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("发布者不存在");
  const relatedSubscriptions = (await loadEntitySubscriptions())
    .filter(row => Number(row.publisherId) === Number(id))
    .sort((a, b) => Number(b.updatedAtEpochSeconds || 0) - Number(a.updatedAtEpochSeconds || 0));
  openModal("关联订阅目标", `
    <div class="entity-relation-modal">
      <div class="at-relation-head-bar">
        ${relationModalSummary(entityPublisherCell(item), relatedSubscriptions.length, "正在接收这个发布者动态或直播事件的消息目标")}
        <button type="button" class="primary compact" data-action="quick-subscribe-publisher" data-id="${item.id}">+ 新增订阅目标</button>
      </div>
      ${renderPublisherSubscriberRelations(relatedSubscriptions)}
    </div>
  `, null, {
    size: "drawer-wide",
    drawer: true,
    cancelText: "关闭",
  });
  await hydrateMediaImages($("modalBody"));
}

async function openSubscriberSubscriptions(id) {
  if (!state.cache.subscribers) state.cache.subscribers = await api("/subscribers");
  const item = state.cache.subscribers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("消息目标不存在");
  const relatedSubscriptions = (await loadEntitySubscriptions())
    .filter(row => Number(row.subscriberId) === Number(id))
    .sort((a, b) => Number(b.updatedAtEpochSeconds || 0) - Number(a.updatedAtEpochSeconds || 0));
  openModal("已订阅的发布者", `
    <div class="entity-relation-modal">
      <div class="at-relation-head-bar">
        ${relationModalSummary(entitySubscriberCell(item), relatedSubscriptions.length, "这个消息目标当前订阅的发布者")}
        <button type="button" class="primary compact" data-action="quick-subscribe-subscriber" data-id="${item.id}">+ 新增订阅发布者</button>
      </div>
      ${renderSubscriberPublisherRelations(relatedSubscriptions)}
    </div>
  `, null, {
    size: "drawer-wide",
    drawer: true,
    cancelText: "关闭",
  });
  await hydrateMediaImages($("modalBody"));
}

async function loadEntitySubscriptions() {
  if (!state.cache.subscriptions) {
    state.cache.subscriptions = await api("/subscriptions");
  }
  return state.cache.subscriptions || [];
}

function relationModalSummary(entityHtml, count, description) {
  return `<div class="entity-relation-summary">
    <div class="entity-relation-subject">${entityHtml}</div>
    <div class="entity-relation-count">
      <strong>${Number(count || 0)}</strong>
      <span>${esc(description)}</span>
    </div>
  </div>`;
}

function liveModalSummary(publisher, statusCount, recordCount) {
  return `<div class="entity-live-summary">
    <div class="entity-relation-subject">${entityPublisherCell(publisher)}</div>
    <div class="entity-live-counts">
      <span><strong>${Number(statusCount || 0)}</strong> 状态</span>
      <span><strong>${Number(recordCount || 0)}</strong> 记录</span>
      <small>${Number(publisher.liveSubscriptionCount || 0)} 个直播订阅</small>
    </div>
  </div>`;
}

function renderPublisherSubscriberRelations(rows) {
  if (!rows.length) return entityDetailEmpty(
    "暂无订阅用户",
    "这个发布者还没有绑定任何消息目标，点击右上角「+ 新增订阅目标」即可快速创建。"
  );
  return `<div class="entity-detail-table-wrap">
    <table class="entity-detail-table subscription-relations">
      <thead><tr><th>消息目标</th><th>接收事件</th><th>@全体</th><th>动态过滤</th><th>状态</th><th>更新时间</th></tr></thead>
      <tbody>${rows.map(row => `<tr>
        <td>${entitySubscriberCell(row.subscriber)}</td>
        <td>${subscriptionEventTags(row.policy)}</td>
        <td>${subscriptionMentionTags(row.policy)}</td>
        <td>${subscriptionFilterCell(row)}</td>
        <td>${entityStatePill(row.state)}</td>
        <td><span class="sub-line">${fmtTime(row.updatedAtEpochSeconds)}</span></td>
      </tr>`).join("")}</tbody>
    </table>
  </div>`;
}

function renderSubscriberPublisherRelations(rows) {
  if (!rows.length) return entityDetailEmpty(
    "暂无订阅发布者",
    "这个消息目标还没有绑定任何发布者，点击右上角「+ 新增订阅发布者」即可快速创建。"
  );
  return `<div class="entity-detail-table-wrap">
    <table class="entity-detail-table subscription-relations">
      <thead><tr><th>发布者</th><th>接收事件</th><th>@全体</th><th>动态过滤</th><th>状态</th><th>更新时间</th></tr></thead>
      <tbody>${rows.map(row => `<tr>
        <td>${entityPublisherCell(row.publisher)}</td>
        <td>${subscriptionEventTags(row.policy)}</td>
        <td>${subscriptionMentionTags(row.policy)}</td>
        <td>${subscriptionFilterCell(row)}</td>
        <td>${entityStatePill(row.state)}</td>
        <td><span class="sub-line">${fmtTime(row.updatedAtEpochSeconds)}</span></td>
      </tr>`).join("")}</tbody>
    </table>
  </div>`;
}

function subscriptionEventTags(policy) {
  return tags(policyEvents(policy).map(eventLabel));
}

function subscriptionMentionTags(policy) {
  const events = mentionEvents(policy);
  return events.length ? tags(events.map(event => `@全体 ${eventLabel(event)}`)) : `<span class="sub-line">未启用</span>`;
}

function subscriptionFilterCell(subscription) {
  const rules = subscription.filterRules || [];
  const count = Number(subscription.filterRuleCount || rules.length || 0);
  if (!count) return cell("无过滤", "动态直接投递");
  const block = rules.filter(rule => (rule.action || "BLOCK") === "BLOCK").length;
  const allow = rules.filter(rule => (rule.action || "BLOCK") === "ALLOW").length;
  return cell(`黑 ${block} / 白 ${allow}`, allow ? "黑名单优先；白名单命中才投递" : "命中黑名单会阻止投递");
}

function renderPublisherLiveStatuses(rows, platformId) {
  if (!rows.length) return entityDetailEmpty(
    "暂无直播状态记录",
    "可能尚未启用开播/下播订阅，或插件还未完成直播检测。"
  );
  return `<div class="entity-detail-table-wrap">
    <table class="entity-detail-table">
      <thead><tr><th>房间</th><th>状态</th><th>标题</th><th>分区</th><th>开播时间</th><th>最后观察</th><th>封面</th></tr></thead>
      <tbody>${rows.map(row => `<tr>
        <td><span class="mono">${esc(row.roomId || "-")}</span></td>
        <td>${pill(row.status)}</td>
        <td><span class="primary-line">${esc(row.title || "-")}</span></td>
        <td><span class="sub-line">${esc(row.area || "-")}</span></td>
        <td><span class="sub-line">${fmtTime(row.startedAtEpochSeconds)}</span></td>
        <td><span class="sub-line">${fmtTime(row.lastObservedAtEpochSeconds)}</span></td>
        <td>${row.coverUri ? mediaImage(row.coverUri, "entity-detail-cover", platformId, "COVER") : `<span class="sub-line">-</span>`}</td>
      </tr>`).join("")}</tbody>
    </table>
  </div>`;
}

function renderPublisherLiveRecords(rows, platformId) {
  if (!rows.length) return entityDetailEmpty(
    "暂无直播历史记录",
    "从新增记录表生效后，开播和下播事件会在这里沉淀为直播场次。"
  );
  return `<div class="entity-detail-table-wrap">
    <table class="entity-detail-table">
      <thead><tr><th>房间</th><th>标题</th><th>分区</th><th>开播时间</th><th>下播时间</th><th>时长</th><th>封面</th></tr></thead>
      <tbody>${rows.map(row => `<tr>
        <td><span class="mono">${esc(row.roomId || "-")}</span></td>
        <td><span class="primary-line">${esc(row.title || "-")}</span></td>
        <td><span class="sub-line">${esc(row.area || "-")}</span></td>
        <td><span class="sub-line">${fmtTime(row.startedAtEpochSeconds)}</span></td>
        <td><span class="sub-line">${fmtTime(row.endedAtEpochSeconds)}</span></td>
        <td><span class="sub-line">${row.durationSeconds == null ? "直播中" : esc(fmtDuration(row.durationSeconds * 1000))}</span></td>
        <td>${row.coverUri ? mediaImage(row.coverUri, "entity-detail-cover", platformId, "COVER") : `<span class="sub-line">-</span>`}</td>
      </tr>`).join("")}</tbody>
    </table>
  </div>`;
}

function renderPublisherCursors(rows) {
  if (!rows.length) return entityDetailEmpty(
    "暂无源游标记录",
    "可能尚未启用动态订阅，或动态检测还没有建立基线。"
  );
  return `<div class="entity-detail-table-wrap">
    <table class="entity-detail-table cursor">
      <thead><tr><th>来源</th><th>事件</th><th>最后动态</th><th>最近去重</th><th>最后观察</th></tr></thead>
      <tbody>${rows.map(row => {
        const recent = row.recentUpdateKeys || [];
        return `<tr>
          <td><span class="mono">${esc(row.sourceKey || "-")}</span></td>
          <td>${pill(row.eventType)}</td>
          <td><span class="mono detail-long-text">${esc(row.lastSeenUpdateKey || "-")}</span></td>
          <td><span class="sub-line" title="${attr(recent.join("\n"))}">${recent.length} 条</span></td>
          <td><span class="sub-line">${fmtTime(row.lastSeenAtEpochSeconds)}</span></td>
        </tr>`;
      }).join("")}</tbody>
    </table>
  </div>`;
}

async function openSubscriberDetail(id) {
  if (!state.cache.subscribers) state.cache.subscribers = await api("/subscribers");
  const drawLayoutOptions = await loadDrawLayouts(false);
  const item = state.cache.subscribers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("消息目标不存在");
  const linkParseSource = item.linkParseConfigSource === "CUSTOM" ? "当前目标配置" : "全局回退";
  const platformModeMap = normalizedLinkParsePlatformModes(item.linkParsePlatformModes);
  const platformDrawMap = normalizedDrawPlatformLayouts(item.drawPlatformLayouts);
  const overridePlatforms = Array.from(new Set([
    ...Object.keys(platformModeMap),
    ...Object.keys(platformDrawMap),
  ])).sort((a, b) => a.localeCompare(b));
  openModal("消息目标详情", `
    <div class="entity-detail">
      ${modalEntityBannerHtml(item, "subscriber")}
      <div class="plugin-detail-grid">
        ${detailItem("数据库 ID", item.id)}
        ${detailItem("平台", item.platformId)}
        ${detailItem("类型", label(item.targetKind))}
        ${detailItem("目标 ID", item.externalId, true)}
        ${detailItem("状态", subscriberStateText(item.state))}
        ${detailItem("订阅数量", item.subscriptionCount || 0)}
        ${detailItem("显示名称", item.name)}
        ${detailItem("创建用户", item.createUser)}
        ${detailItem("创建时间", fmtTime(item.createTime))}
        ${detailItem("目标作用域", item.scopeId || "未指定", true)}
        ${detailItem("线程 ID", item.threadId || "未指定", true)}
        ${detailItem("优先账号", item.accountId || "未指定", true)}
        ${detailItem("默认链接解析", linkParseModeLabel(item.effectiveLinkParseTriggerMode))}
        ${detailItem("默认配置来源", linkParseSource)}
      </div>
      <section class="plugin-detail-section">
        <div class="entity-detail-head">
          <h3>按插件单独规则</h3>
          <span class="entity-detail-count">${overridePlatforms.length} 项</span>
        </div>
        ${overridePlatforms.length
          ? `<div class="entity-detail-table-wrap">
              <table class="entity-detail-table">
                <thead><tr><th>插件平台</th><th>链接解析触发方式</th><th>绘图主题</th></tr></thead>
                <tbody>${overridePlatforms.map(platformId => `<tr>
                  <td>${platformTag(platformId, platformId)}</td>
                  <td><span class="primary-line">${esc(platformModeMap[platformId] ? linkParseModeLabel(platformModeMap[platformId]) : "跟随目标默认")}</span></td>
                  <td><span class="primary-line">${esc(platformDrawMap[platformId] ? drawLayoutDisplayName(platformDrawMap[platformId], drawLayoutOptions) : "跟随全局设置")}</span></td>
                </tr>`).join("")}</tbody>
              </table>
            </div>`
          : entityDetailEmpty("未单独配置插件规则", "所有插件当前均跟随该目标的默认触发方式与全局绘图主题。")}
      </section>
    </div>
  `, null, {
    size: "drawer",
    drawer: true,
    cancelText: "关闭",
  });
  await hydrateMediaImages($("modalBody"));
}

function entityDetailEmpty(title, description) {
  return `<div class="empty entity-detail-empty">
    <strong>${esc(title)}</strong>
    <span>${esc(description)}</span>
  </div>`;
}

function syncDialogGlide(bar, instant = false) {
  if (!bar || !ctx?.ui?.syncGlidePill) return;
  const glide = bar.querySelector(":scope > .at-dlg-glide");
  const active = bar.querySelector(":scope > .at-dlg-pill.active, :scope > .at-seg-opt.active");
  if (!glide || !active) return;
  ctx.ui.syncGlidePill(glide, bar, active, { axis: "x", instant });
}

function platformLabelInfo(platformId, fallbackName) {
  const meta = PLATFORM_META[String(platformId || "").toLowerCase()];
  return {
    name: meta ? meta.name : (platformId || fallbackName || "未知平台"),
    tone: meta ? meta.tone : "#0ea5e9",
    hint: meta ? meta.hint : (fallbackName || ""),
  };
}

async function openCreatePublisher() {
  const modalSeq = ++createPublisherModalSeq;
  const origin = pageRoot();
  let modalClosed = false;
  const isModalActive = () => !modalClosed && createPublisherModalSeq === modalSeq && !!$("newPublisherResultList");
  const platforms = await api("/publisher-platforms").catch(() => []);
  if (!origin.isConnected || state.page !== "entities" || createPublisherModalSeq !== modalSeq) return;
  const platformRows = platforms.length ? platforms : [{ platformId: "bilibili", pluginName: "Bilibili", supportsLive: true }];
  let publisherCandidates = [];
  let searchController = null;
  let autoSearchTimer = null;

  const cancelSearch = () => {
    clearTimeout(autoSearchTimer);
    if (!searchController) return;
    searchController.abort();
    searchController = null;
    const button = $("newPublisherSearch");
    if (button) {
      button.disabled = false;
      button.textContent = "搜索";
    }
  };

  const platformPillsHtml = platformRows.map((p, idx) => {
    const info = platformLabelInfo(p.platformId, p.pluginName);
    const liveBadge = p.supportsLive ? `<em class="at-live-tag">支持直播</em>` : "";
    return `<button type="button" class="at-dlg-pill${idx === 0 ? " active" : ""}" data-pub-platform="${attr(p.platformId)}" aria-pressed="${idx === 0 ? "true" : "false"}">
      <i class="at-plat-dot" style="--dot:${attr(info.tone)}" aria-hidden="true"></i>
      <span>${esc(info.name)}</span>
      ${liveBadge}
    </button>`;
  }).join("");

  openModal("添加发布者", `
    <div class="subscription-create publisher-create-modal at-sheet-flow">
      <div class="at-sheet-section">
        <div class="at-dlg-label-row">
          <label for="newPublisherPlatform">选择平台</label>
          <span class="at-dlg-subhint" id="newPublisherPlatHint">选择要监测的内容源平台</span>
        </div>
        <select id="newPublisherPlatform" class="at-dlg-native-sync">${platformRows.map(p => `<option value="${attr(p.platformId)}">${esc(p.platformId)} · ${esc(p.pluginName || p.pluginId || "")}</option>`).join("")}</select>
        <div class="at-dlg-pills" id="newPublisherPlatformPills" role="group" aria-label="发布者平台">
          <span class="at-dlg-glide" aria-hidden="true"></span>
          ${platformPillsHtml}
        </div>
      </div>

      <div class="at-sheet-section">
        <div class="at-dlg-label-row">
          <label for="newPublisherId">查找发布者 <span class="required-mark">*</span></label>
          <span class="at-input-mode-pill" id="newPublisherInputMode">UID 直达 / 昵称搜索</span>
        </div>
        <div class="at-spotlight-search publisher-search-row">
          <span class="at-omni-ico" aria-hidden="true">
            <svg class="ui-svg-icon" viewBox="0 0 24 24"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
          </span>
          <input id="newPublisherId" placeholder="输入 UID 直接添加，或输入用户名实时检索…" autocomplete="off">
          <button type="button" class="at-omni-clear" id="newPublisherIdClear" title="清空输入" hidden aria-label="清空输入">
            <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><line x1="18" y1="6" x2="6" y2="18"/><line x1="6" y1="6" x2="18" y2="18"/></svg>
          </button>
          <button type="button" class="publisher-search-button at-omni-btn" id="newPublisherSearch">搜索</button>
        </div>
        <div class="at-quick-samples" id="newPublisherQuickSamples"></div>
      </div>

      <div class="at-sheet-section" id="newPublisherResultWrap" hidden>
        <div class="at-dlg-label-row">
          <label>候选结果</label>
          <span class="at-dlg-count-badge" id="newPublisherResultCount"></span>
        </div>
        <div id="newPublisherResultList" class="target-choice-list at-pick-grid"></div>
      </div>

      <div class="at-dlg-preview" id="newPublisherPreview" hidden></div>

      <div class="at-sheet-toggles">
        <div class="publisher-follow-option at-toggle-card" id="newPublisherFollowCard">
          <div class="publisher-follow-copy">
            <strong>添加后自动关注</strong>
            <span>在源平台同步关注该账号</span>
          </div>
          <label class="config-switch-control publisher-follow-switch" for="newPublisherAutoFollow">
            <input id="newPublisherAutoFollow" type="checkbox">
            <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
          </label>
        </div>
        <div class="at-toggle-card" id="newPublisherChainCard">
          <div class="publisher-follow-copy">
            <strong>添加后立即配置订阅</strong>
            <span>保存后直接打开添加订阅窗口</span>
          </div>
          <label class="config-switch-control" for="newPublisherChainSub">
            <input id="newPublisherChainSub" type="checkbox">
            <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
          </label>
        </div>
      </div>

      <div id="newPublisherFeedback" class="batch-result publisher-create-feedback" hidden></div>
    </div>
  `, async () => {
    const selected = collectCreatePublisherCandidate(publisherCandidates);
    const platformId = $("newPublisherPlatform").value.trim();
    const inputExternalId = $("newPublisherId").value.trim();
    if (!selected && inputExternalId && !isLikelyPublisherUid(inputExternalId)) {
      throw new Error("请先按 Enter 或点击搜索，并选择一个发布者结果");
    }
    const externalId = selected ? selected.externalId : inputExternalId;
    if (!platformId || !externalId) throw new Error("请选择平台并填写发布者 UID 或用户名");
    const autoFollow = $("newPublisherAutoFollow").checked;
    const chainSub = Boolean($("newPublisherChainSub")?.checked);
    setCreatePublisherBusy(true, autoFollow ? "正在获取发布者资料并关注..." : "正在获取发布者资料...");
    try {
      const result = await api("/publishers", {
        method: "POST",
        body: JSON.stringify({ platformId, externalId, autoFollow }),
      });
      const createdId = result?.publisher?.id ? Number(result.publisher.id) : null;
      lastHighlightedEntity = createdId ? { scope: "publisher", id: createdId } : null;
      invalidate("dashboard", "publishers", "subscriptions");
      const warnings = result && Array.isArray(result.warnings) ? result.warnings.filter(Boolean) : [];
      if (warnings.length) {
        await loadEntities(true);
        setCreatePublisherBusy(false);
        setCreatePublisherFeedback("发布者已添加，但存在提示", warnings, "warning");
        notify("发布者已添加，存在提示", false);
        return;
      }
      if (chainSub && createdId) {
        closeModal(true);
        state.pendingSubscriptionDraft = { publisherId: createdId };
        notify("发布者已添加，正在进入订阅配置", false);
        await setPage("subscriptions");
        return;
      }
      await loadEntities(true);
      closeModal();
      notify(result && result.autoFollowed ? "发布者已添加并关注" : "发布者已添加", false);
    } catch (error) {
      if (isModalActive()) {
        setCreatePublisherBusy(false);
        setCreatePublisherFeedback("添加发布者失败", [error.message || String(error)], "error");
      }
      throw error;
    }
  }, {
    size: "medium at-spotlight-modal",
    confirmText: "添加发布者",
    cleanup: () => {
      modalClosed = true;
      cancelSearch();
      setCreatePublisherBusy(false, "", true);
    },
  });

  const renderQuickSamples = () => {
    const host = $("newPublisherQuickSamples");
    if (host) {
      host.innerHTML = "";
      host.hidden = true;
    }
  };

  const syncPreview = () => {
    const preview = $("newPublisherPreview");
    if (!preview) return;
    const plat = $("newPublisherPlatform").value.trim();
    const selected = collectCreatePublisherCandidate(publisherCandidates);
    const raw = $("newPublisherId").value.trim();
    const autoFollow = $("newPublisherAutoFollow").checked;
    const chainSub = Boolean($("newPublisherChainSub")?.checked);
    const confirmBtn = $("modalConfirm");
    const ctaText = chainSub ? "添加并去订阅 →" : (autoFollow ? "添加并关注" : "添加发布者");
    if (selected) {
      preview.hidden = false;
      preview.innerHTML = `
        <span class="at-dlg-preview-tag">即将添加</span>
        <div class="at-dlg-preview-body">
          ${mediaImage(selected.avatarUri, "target-choice-avatar", selected.platformId, "AVATAR")}
          <div class="at-dlg-preview-info">
            <strong>${esc(selected.name || selected.externalId)}</strong>
            <span class="mono">${esc(selected.platformId)} · UID ${esc(selected.externalId)}</span>
          </div>
          ${autoFollow ? `<span class="pill ok">自动关注</span>` : ""}
          ${chainSub ? `<span class="pill info">去配置订阅</span>` : ""}
        </div>`;
      hydrateMediaImages(preview).catch(() => {});
      if (confirmBtn && !state.modalBusy) confirmBtn.textContent = ctaText;
      return;
    }
    if (raw && isLikelyPublisherUid(raw)) {
      preview.hidden = false;
      preview.innerHTML = `
        <span class="at-dlg-preview-tag">UID 直达</span>
        <div class="at-dlg-preview-body">
          <div class="at-dlg-preview-info">
            <strong>${esc(platformLabelInfo(plat).name)} · UID <span class="mono">${esc(raw)}</span></strong>
            <span>提交时自动拉取昵称、头像与主题色</span>
          </div>
          ${autoFollow ? `<span class="pill ok">自动关注</span>` : ""}
          ${chainSub ? `<span class="pill info">去配置订阅</span>` : ""}
        </div>`;
      if (confirmBtn && !state.modalBusy) confirmBtn.textContent = ctaText;
      return;
    }
    preview.hidden = true;
    preview.innerHTML = "";
    if (confirmBtn && !state.modalBusy) confirmBtn.textContent = chainSub ? "添加并去订阅 →" : "添加发布者";
  };

  const syncInputHints = () => {
    const val = $("newPublisherId").value.trim();
    const modePill = $("newPublisherInputMode");
    const clearBtn = $("newPublisherIdClear");
    if (clearBtn) clearBtn.hidden = !val;
    if (modePill) {
      if (!val) {
        modePill.textContent = "UID 直达 / 昵称搜索";
        modePill.className = "at-input-mode-pill";
      } else if (isLikelyPublisherUid(val)) {
        modePill.textContent = "UID 直达 · 可直接添加或搜索校验";
        modePill.className = "at-input-mode-pill is-uid";
      } else {
        modePill.textContent = "用户名模式 · 按 Enter 搜索结果";
        modePill.className = "at-input-mode-pill is-search";
      }
    }
    syncPreview();
  };

  const handleSearchError = error => {
    if (!isModalActive()) return;
    $("newPublisherResultWrap").hidden = true;
    setCreatePublisherFeedback("搜索发布者失败", [error.message || String(error)], "error");
  };

  const search = async () => {
    if (!isModalActive() || searchController) return;
    clearTimeout(autoSearchTimer);
    const platformId = $("newPublisherPlatform").value.trim();
    const queryText = $("newPublisherId").value.trim();
    if (!platformId) throw new Error("没有可用的发布者平台");
    if (!queryText) throw new Error("请填写发布者 UID 或用户名");
    const controller = new AbortController();
    searchController = controller;
    const isCurrentSearch = () => isModalActive() && searchController === controller;
    const searchBtn = $("newPublisherSearch");
    if (searchBtn) {
      searchBtn.disabled = true;
      searchBtn.innerHTML = `<span class="loading-spinner" aria-hidden="true"></span><span>搜索中</span>`;
    }
    publisherCandidates = [];
    setCreatePublisherFeedback("正在向平台检索发布者...", [], "loading");
    $("newPublisherResultWrap").hidden = true;
    try {
      const result = await api(`/publisher-search?platformId=${encodeURIComponent(platformId)}&q=${encodeURIComponent(queryText)}`, { signal: controller.signal });
      if (!isCurrentSearch()) return;
      publisherCandidates = Array.isArray(result) ? result : [];
      const countEl = $("newPublisherResultCount");
      if (publisherCandidates.length) {
        $("newPublisherResultWrap").hidden = false;
        if (countEl) countEl.textContent = `找到 ${publisherCandidates.length} 位`;
        $("newPublisherResultList").innerHTML = publisherCandidates
          .map((publisher, index) => publisherCandidateHtml(publisher, index, index === 0))
          .join("");
        $("newPublisherResultList").querySelectorAll(`input[name="newPublisherCandidate"]`).forEach(radio => {
          radio.onchange = () => {
            $("newPublisherResultList").querySelectorAll(".at-pick-card").forEach(card => {
              card.classList.toggle("is-selected", card.contains(radio) && radio.checked);
            });
            syncPreview();
          };
        });
        await hydrateMediaImages($("newPublisherResultList"));
        if (!isCurrentSearch()) return;
        setCreatePublisherFeedback(`已找到 ${publisherCandidates.length} 个候选发布者，已自动选中首位`, [], "success");
      } else {
        $("newPublisherResultWrap").hidden = false;
        if (countEl) countEl.textContent = "0 位";
        $("newPublisherResultList").innerHTML = `<div class="empty">未找到匹配发布者</div>`;
        setCreatePublisherFeedback("未找到匹配结果；若填写的是 UID，仍可直接添加", [], "warning");
      }
      syncPreview();
    } catch (error) {
      if (isCurrentSearch()) throw error;
    } finally {
      if (searchController === controller) {
        searchController = null;
        if (searchBtn && searchBtn.isConnected) {
          searchBtn.disabled = false;
          searchBtn.textContent = "搜索";
        }
      }
    }
  };

  const pillsBar = $("newPublisherPlatformPills");
  const selectPlatform = (platId, animate = true) => {
    cancelSearch();
    $("newPublisherPlatform").value = platId;
    const platObj = platformRows.find(p => p.platformId === platId);
    const hint = $("newPublisherPlatHint");
    if (hint) hint.textContent = platObj?.supportsLive ? "支持动态推送与直播开/下播监测" : "支持动态内容监测与卡片渲染";
    pillsBar.querySelectorAll("[data-pub-platform]").forEach(btn => {
      const active = btn.dataset.pubPlatform === platId;
      btn.classList.toggle("active", active);
      btn.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(pillsBar, !animate);
    publisherCandidates = [];
    $("newPublisherResultWrap").hidden = true;
    setCreatePublisherFeedback("", [], "info");
    renderQuickSamples();
    syncInputHints();
  };

  pillsBar.querySelectorAll("[data-pub-platform]").forEach(btn => {
    btn.onclick = () => selectPlatform(btn.dataset.pubPlatform, true);
  });
  $("newPublisherPlatform").onchange = () => selectPlatform($("newPublisherPlatform").value, true);
  $("newPublisherSearch").onclick = () => search().catch(handleSearchError);
  $("newPublisherIdClear").onclick = () => {
    cancelSearch();
    $("newPublisherId").value = "";
    publisherCandidates = [];
    $("newPublisherResultWrap").hidden = true;
    setCreatePublisherFeedback("", [], "info");
    syncInputHints();
    $("newPublisherId").focus();
  };
  $("newPublisherId").onkeydown = event => {
    if (event.key === "Enter" && !event.ctrlKey && !event.metaKey) {
      event.preventDefault();
      search().catch(handleSearchError);
    } else if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
      event.preventDefault();
      $("modalConfirm")?.click();
    }
  };
  $("newPublisherId").oninput = () => {
    cancelSearch();
    publisherCandidates = [];
    $("newPublisherResultWrap").hidden = true;
    setCreatePublisherFeedback("", [], "info");
    syncInputHints();
    const raw = $("newPublisherId").value.trim();
    if (raw.length >= 2 && !isLikelyPublisherUid(raw)) {
      autoSearchTimer = setTimeout(() => {
        if (isModalActive() && $("newPublisherId").value.trim() === raw) {
          search().catch(handleSearchError);
        }
      }, 360);
    }
  };
  $("newPublisherAutoFollow").onchange = () => {
    $("newPublisherFollowCard")?.classList.toggle("is-active", $("newPublisherAutoFollow").checked);
    syncPreview();
  };
  if ($("newPublisherChainSub")) {
    $("newPublisherChainSub").onchange = () => {
      $("newPublisherChainCard")?.classList.toggle("is-active", $("newPublisherChainSub").checked);
      syncPreview();
    };
  }

  selectPlatform(platformRows[0].platformId, false);
  requestAnimationFrame(() => {
    syncDialogGlide(pillsBar, true);
    $("newPublisherId")?.focus();
  });
}

function setCreatePublisherBusy(busy, text = "", force = false) {
  const modalBody = $("modalBody");
  if (!modalBody && !force) return;
  if (modalBody) {
    modalBody.classList.toggle("publisher-create-busy", !!busy);
    modalBody.querySelectorAll(".publisher-create-modal input, .publisher-create-modal select, .publisher-create-modal button").forEach(control => {
      control.disabled = !!busy;
    });
  }
  const cancel = $("modalCancel");
  const close = $("modalClose");
  if (cancel) cancel.disabled = !!busy;
  if (close) close.disabled = !!busy;
  if (busy && text) {
    setCreatePublisherFeedback(text, [], "loading");
  }
}

function setCreatePublisherFeedback(message, details = [], type = "info") {
  const node = $("newPublisherFeedback");
  if (!node) return;
  const normalizedDetails = (details || []).filter(Boolean);
  if (!message && normalizedDetails.length === 0) {
    node.hidden = true;
    node.innerHTML = "";
    node.className = "batch-result publisher-create-feedback";
    return;
  }
  node.hidden = false;
  node.className = `batch-result publisher-create-feedback ${type === "error" ? "error" : type === "success" ? "success" : type === "warning" ? "warn" : ""}`;
  const prefix = type === "loading" ? `<span class="loading-spinner" aria-hidden="true"></span>` : "";
  node.innerHTML = `${prefix}<span>${esc(message || "")}</span>${normalizedDetails.length
    ? `<ul>${normalizedDetails.map(item => `<li>${esc(item)}</li>`).join("")}</ul>`
    : ""}`;
}

function publisherCandidateHtml(publisher, index, checked) {
  const title = publisher.name || publisher.externalId;
  const bioLine = [
    publisher.followers ? `${publisher.followers} 粉丝` : "",
    publisher.bio || "",
  ].filter(Boolean).join(" · ");
  return `<label class="target-choice at-pick-card${checked ? " is-selected" : ""}" style="--stagger:${Math.min(index, 8)}">
    <input type="radio" name="newPublisherCandidate" value="${attr(publisher.externalId)}" data-index="${attr(index)}"${checked ? " checked" : ""}>
    ${mediaImage(publisher.avatarUri, "target-choice-avatar", publisher.platformId, "AVATAR")}
    <span class="at-pick-body">
      <span class="at-pick-top">
        <strong class="at-pick-name">${esc(title)}</strong>
        <span class="at-pick-uid mono" title="${attr(publisher.externalId)}">${esc(publisher.externalId)}</span>
      </span>
      ${bioLine ? `<span class="at-pick-bio">${esc(bioLine)}</span>` : `<span class="at-pick-bio">${esc(label(publisher.kind))}</span>`}
    </span>
    <span class="at-pick-check" aria-hidden="true">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24"><polyline points="20 6 9 17 4 12"/></svg>
    </span>
  </label>`;
}

function collectCreatePublisherCandidate(candidates) {
  if (!candidates.length || $("newPublisherResultWrap").hidden) return null;
  const input = document.querySelector(`input[name="newPublisherCandidate"]:checked`);
  return input ? candidates[Number(input.dataset.index)] : null;
}

function isLikelyPublisherUid(value) {
  return /^\d+$/.test((value || "").trim());
}

function parseManualTargetIds(raw) {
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

async function openCreateSubscriber() {
  const modalSeq = ++createSubscriberModalSeq;
  let modalClosed = false;
  const isModalActive = () => !modalClosed && createSubscriberModalSeq === modalSeq && !!$("newTargetCandidateList");
  const [existingSubscribers, targetPlatforms, linkParseResolvers, publisherPlatforms, drawLayoutOptions] = await Promise.all([
    loadSubscriberTargets(false),
    loadSubscriberTargetPlatforms(false),
    loadLinkParseResolvers(true),
    loadPublisherPlatforms(true),
    loadDrawLayouts(true),
  ]);
  const fallbackTargets = targetPlatforms.length ? targetPlatforms : [{ platformId: "qq", pluginName: "手动", supportedTypes: ["GROUP", "USER"] }];
  const resolverRows = mergeLinkParseResolverRows(linkParseResolvers, {}, publisherPlatforms, {});
  let targetController;

  const platformPillsHtml = fallbackTargets.map((p, idx) => {
    const info = platformLabelInfo(p.platformId, p.pluginName);
    return `<button type="button" class="at-dlg-pill${idx === 0 ? " active" : ""}" data-tgt-platform="${attr(p.platformId)}" aria-pressed="${idx === 0 ? "true" : "false"}">
      <i class="at-plat-dot" style="--dot:${attr(info.tone)}" aria-hidden="true"></i>
      <span>${esc(info.name)}</span>
    </button>`;
  }).join("");

  const linkModes = ["INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS"];

  openModal("添加消息目标", `
    <div class="subscription-create at-sheet-flow">
      <div class="at-dlg-dual-row">
        <div class="at-dlg-field">
          <div class="at-dlg-label-row"><label for="newTargetPlatform">目标平台</label></div>
          <select id="newTargetPlatform" class="at-dlg-native-sync">${fallbackTargets.map(p => `<option value="${attr(p.platformId)}">${esc(p.platformId)} · ${esc(p.pluginName || p.pluginId || "")}</option>`).join("")}</select>
          <div class="at-dlg-pills" id="newTargetPlatformPills" role="group" aria-label="目标平台">
            <span class="at-dlg-glide" aria-hidden="true"></span>
            ${platformPillsHtml}
          </div>
        </div>
        <div class="at-dlg-field">
          <div class="at-dlg-label-row"><label for="newTargetKind">目标类型</label></div>
          <select id="newTargetKind" class="at-dlg-native-sync"></select>
          <div class="at-dlg-pills" id="newTargetKindPills" role="group" aria-label="目标类型">
            <span class="at-dlg-glide" aria-hidden="true"></span>
          </div>
        </div>
      </div>

      <div class="at-sheet-section" id="newTargetCandidateWrap">
        <div class="at-picker-bar">
          <div class="at-picker-bar-left">
            <div class="at-dlg-pills at-compact-pills" id="newTargetSourcePills" role="group" aria-label="目标获取方式">
              <span class="at-dlg-glide" aria-hidden="true"></span>
              <button type="button" class="at-dlg-pill active" data-tgt-src="online" aria-pressed="true">在线 Bot 选取</button>
              <button type="button" class="at-dlg-pill" data-tgt-src="manual" aria-pressed="false">手动批量填写</button>
            </div>
            <span id="newTargetSelectedPill" class="at-selected-pill" hidden>已选 0</span>
            <span id="newTargetStatus" class="field-inline-status"></span>
          </div>
          <div class="at-picker-bar-right">
            <div class="row-actions" id="newTargetCandidateActions">
              <button type="button" class="secondary compact choice-tool-button choice-refresh-button" id="newTargetRefresh" hidden>刷新</button>
              <button type="button" class="secondary compact choice-tool-button" id="newTargetSelectAll" hidden>全选</button>
              <button type="button" class="secondary compact choice-tool-button choice-clear-button" id="newTargetClearAll" hidden>清空</button>
              <button type="button" class="secondary compact choice-tool-button at-dlg-native-sync" id="newTargetManualToggle">手动填写</button>
            </div>
          </div>
        </div>
        <div class="at-pane-search at-target-search-row" id="newTargetSearchWrap" hidden>
          <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/></svg>
          <input id="newTargetSearch" placeholder="按名称或 ID 快速筛选已拉取的目标…" autocomplete="off">
        </div>
        <div id="newTargetCandidateList" class="target-choice-list at-target-scroll"></div>
        <div id="newTargetManualChips" class="at-manual-chips" hidden></div>
      </div>

      <div class="at-sheet-section">
        <div class="at-dlg-label-row">
          <label for="newTargetLinkParse">链接解析触发方式</label>
          <span class="at-dlg-subhint" id="newTargetLinkParseDesc">${esc(LINK_PARSE_DESCS.INHERIT)}</span>
        </div>
        <select id="newTargetLinkParse" class="at-dlg-native-sync">${linkParseModeOptions("INHERIT")}</select>
        <div class="at-dlg-pills at-dlg-pills-wrap" id="newTargetLinkParsePills" role="group" aria-label="链接解析方式">
          <span class="at-dlg-glide" aria-hidden="true"></span>
          ${linkModes.map((mode, idx) => `<button type="button" class="at-dlg-pill${idx === 0 ? " active" : ""}" data-lp-mode="${attr(mode)}" aria-pressed="${idx === 0 ? "true" : "false"}">${esc(linkParseModeLabel(mode))}</button>`).join("")}
        </div>
      </div>

      ${resolverRows.length ? linkParsePlatformSectionHtml(resolverRows, {}, "跟随目标默认（全局回退）", "newTargetLinkParse", drawLayoutOptions, {}) : ""}

      <div class="at-toggle-card" id="newTargetChainCard">
        <div class="publisher-follow-copy">
          <strong>添加后立即配置订阅</strong>
          <span>保存后直接打开添加订阅窗口并预选新目标</span>
        </div>
        <label class="config-switch-control" for="newTargetChainSub">
          <input id="newTargetChainSub" type="checkbox">
          <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
        </label>
      </div>
    </div>
  `, async () => {
    const selectedTargets = collectCreateSubscriberTargets(targetController);
    const platformId = $("newTargetPlatform").value.trim();
    const targetKind = $("newTargetKind").value;
    const mode = $("newTargetLinkParse").value;
    const platformModes = collectLinkParsePlatformModes($("modalBody"));
    const drawPlatformLayouts = collectDrawPlatformLayouts($("modalBody"));
    const chainSub = Boolean($("newTargetChainSub")?.checked);
    if (!platformId || !targetKind || selectedTargets.length === 0) throw new Error("请选择或填写至少一个消息目标");
    let lastCreatedId = null;
    for (const target of selectedTargets) {
      const payload = {
        platformId,
        targetKind,
        externalId: target.externalId,
      };
      if (target.scopeId) payload.scopeId = target.scopeId;
      if (target.threadId) payload.threadId = target.threadId;
      if (target.accountId) payload.accountId = target.accountId;
      if (target.name) payload.name = target.name;
      if (mode !== "INHERIT") payload.linkParseTriggerMode = mode;
      if (Object.keys(platformModes).length) payload.linkParsePlatformModes = platformModes;
      if (Object.keys(drawPlatformLayouts).length) payload.drawPlatformLayouts = drawPlatformLayouts;
      const res = await api("/subscribers", { method: "POST", body: JSON.stringify(payload) });
      if (res?.id) lastCreatedId = Number(res.id);
    }
    if (lastCreatedId) lastHighlightedEntity = { scope: "subscriber", id: lastCreatedId };
    invalidate("dashboard", "subscribers", "subscriptions");
    if (chainSub && lastCreatedId) {
      closeModal(true);
      state.pendingSubscriptionDraft = { subscriberId: lastCreatedId };
      notify(selectedTargets.length === 1 ? "目标已添加，正在进入订阅配置" : `已添加 ${selectedTargets.length} 个目标，正在进入订阅配置`, false);
      await setPage("subscriptions");
      return;
    }
    closeModal();
    await loadEntities(true);
    notify(selectedTargets.length === 1 ? "消息目标已添加" : `已批量添加 ${selectedTargets.length} 个消息目标`, false);
  }, {
    size: "wide at-discovery-modal",
    confirmText: "添加目标",
    cleanup: () => {
      modalClosed = true;
    },
  });

  const syncSelectedCounter = () => {
    if (!isModalActive()) return;
    const selected = collectCreateSubscriberTargets(targetController);
    const count = selected.length;
    const badge = $("newTargetSelectedPill");
    if (badge) {
      badge.hidden = count === 0;
      if (count > 0) {
        const nextText = `已选 ${count} 个`;
        if (badge.textContent !== nextText) {
          badge.textContent = nextText;
          badge.classList.remove("at-pop");
          badge.getBoundingClientRect();
          badge.classList.add("at-pop");
        }
      }
    }
    const chips = $("newTargetManualChips");
    if (chips) {
      if (targetController?.mode() === "manual" && count > 0) {
        chips.hidden = false;
        chips.innerHTML = `<span class="at-quick-label">识别到 ${count} 个目标</span>` +
          selected.slice(0, 8).map(t => `<span class="at-id-chip mono">${esc(t.externalId)}</span>`).join("") +
          (count > 8 ? `<span class="at-id-chip">+${count - 8}</span>` : "");
      } else {
        chips.hidden = true;
        chips.innerHTML = "";
      }
    }
    const chainSub = Boolean($("newTargetChainSub")?.checked);
    const confirmBtn = $("modalConfirm");
    if (confirmBtn && !state.modalBusy) {
      if (chainSub) {
        confirmBtn.textContent = count > 1 ? `批量添加 (${count}) 并去订阅 →` : "添加并去订阅 →";
      } else {
        confirmBtn.textContent = count > 1 ? `批量添加 (${count} 个)` : "添加目标";
      }
    }
  };

  const platPillsBar = $("newTargetPlatformPills");
  const kindPillsBar = $("newTargetKindPills");
  const lpPillsBar = $("newTargetLinkParsePills");
  const srcPillsBar = $("newTargetSourcePills");

  const syncSourcePills = (modeName, animate = true) => {
    const val = modeName === "manual" ? "manual" : "online";
    srcPillsBar?.querySelectorAll("[data-tgt-src]").forEach(b => {
      const active = b.dataset.tgtSrc === val;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(srcPillsBar, !animate);
  };

  const renderKindPills = (kinds, activeKind) => {
    if (!kindPillsBar) return;
    kindPillsBar.innerHTML = `<span class="at-dlg-glide" aria-hidden="true"></span>` +
      kinds.map(kind => `<button type="button" class="at-dlg-pill${kind === activeKind ? " active" : ""}" data-tgt-kind="${attr(kind)}" aria-pressed="${kind === activeKind ? "true" : "false"}">${esc(label(kind))}</button>`).join("");
    kindPillsBar.querySelectorAll("[data-tgt-kind]").forEach(btn => {
      btn.onclick = () => {
        const nextKind = btn.dataset.tgtKind;
        $("newTargetKind").value = nextKind;
        kindPillsBar.querySelectorAll("[data-tgt-kind]").forEach(b => {
          const active = b.dataset.tgtKind === nextKind;
          b.classList.toggle("active", active);
          b.setAttribute("aria-pressed", active ? "true" : "false");
        });
        syncDialogGlide(kindPillsBar, false);
        targetController.showCachedOrPrompt().catch(handleError);
      };
    });
    requestAnimationFrame(() => syncDialogGlide(kindPillsBar, true));
  };

  const refreshTargetKinds = async (animate = true) => {
    if (!isModalActive()) return;
    const platformId = $("newTargetPlatform").value;
    platPillsBar?.querySelectorAll("[data-tgt-platform]").forEach(b => {
      const active = b.dataset.tgtPlatform === platformId;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(platPillsBar, !animate);
    const platform = fallbackTargets.find(item => item.platformId === platformId);
    const kinds = platform && platform.supportedTypes && platform.supportedTypes.length
      ? platform.supportedTypes
      : ["GROUP", "USER", "CHANNEL", "OTHER"];
    if (!isModalActive()) return;
    $("newTargetKind").innerHTML = kinds.map(kind => `<option value="${attr(kind)}">${esc(label(kind))}</option>`).join("");
    renderKindPills(kinds, kinds[0]);
    await targetController.showCachedOrPrompt();
    syncSelectedCounter();
  };

  targetController = createMessageTargetCandidateController({
    isActive: isModalActive,
    wrapId: "newTargetCandidateWrap",
    actionsId: "newTargetCandidateActions",
    listId: "newTargetCandidateList",
    refreshId: "newTargetRefresh",
    selectAllId: "newTargetSelectAll",
    clearAllId: "newTargetClearAll",
    manualToggleId: "newTargetManualToggle",
    searchId: "newTargetSearch",
    fetchPromptId: "newTargetFetchPrompt",
    manualInputId: "newTargetManual",
    inputName: "newTargetCandidate",
    prefix: "newTarget",
    useSelectionState: true,
    platformId: () => $("newTargetPlatform").value,
    targetKind: () => $("newTargetKind").value,
    filterCandidates: items => filterExistingMessageTargets(items, existingSubscribers),
    emptyText: "该分类下所有在线目标都已添加",
    noMatchText: "没有匹配的可添加目标",
    cachedEmptyStatus: items => items.length ? "无可添加目标" : "无目标",
    loadedEmptyStatus: items => items.length ? "无可添加目标" : "未获取到目标",
    filteredEmptyStatus: "无可添加目标",
    manualOptions: {
      label: "目标 ID（支持多个，用空格、逗号或换行分隔）",
      placeholder: "例如：784512903, 901245678",
      textarea: true,
      note: "手动填写的目标不会绑定优先 Bot 账号，推送时将按全局路由分发。",
    },
    setStatus: setTargetInlineStatus,
    renderCandidate: subscriberTargetChoiceHtml,
    onSelectionChange: syncSelectedCounter,
    onManual: () => {
      syncSourcePills("manual", true);
      if ($("newTargetSearchWrap")) $("newTargetSearchWrap").hidden = true;
      syncSelectedCounter();
    },
    onManualInput: syncSelectedCounter,
    onPrompt: () => {
      syncSourcePills("online", true);
      if ($("newTargetSearchWrap")) $("newTargetSearchWrap").hidden = true;
      syncSelectedCounter();
    },
    onRender: () => {
      syncSourcePills("online", true);
      if ($("newTargetSearchWrap")) $("newTargetSearchWrap").hidden = !(targetController?.candidates()?.length > 0);
      syncSelectedCounter();
    },
    onEmpty: () => {
      syncSourcePills("online", true);
      if ($("newTargetSearchWrap")) $("newTargetSearchWrap").hidden = true;
      syncSelectedCounter();
    },
    handleError,
  });

  const useOnlineTargets = () => {
    syncSourcePills("online", true);
    targetController.showCachedOrPrompt().catch(handleError);
  };
  srcPillsBar?.querySelectorAll("[data-tgt-src]").forEach(btn => {
    btn.onclick = () => {
      if (btn.dataset.tgtSrc === "manual") {
        if (targetController.mode() !== "manual") targetController.showManual();
      } else if (targetController.mode() === "manual") {
        useOnlineTargets();
      }
    };
  });
  if ($("newTargetChainSub")) {
    $("newTargetChainSub").onchange = () => {
      $("newTargetChainCard")?.classList.toggle("is-active", $("newTargetChainSub").checked);
      syncSelectedCounter();
    };
  }

  platPillsBar.querySelectorAll("[data-tgt-platform]").forEach(btn => {
    btn.onclick = () => {
      $("newTargetPlatform").value = btn.dataset.tgtPlatform;
      refreshTargetKinds(true).catch(handleError);
    };
  });
  const newTargetPlatformSection = resolverRows.length
    ? bindLinkParsePlatformSection($("modalBody"), {
        resetId: "newTargetLinkParsePlatformReset",
        resolveInheritLabel: selectedDefault =>
          selectedDefault === "INHERIT"
            ? "跟随目标默认（全局回退）"
            : `跟随目标默认（${linkParseModeLabel(selectedDefault)}）`,
      })
    : { syncDefaultDisplay() {}, syncGlides() {} };

  const syncNewTargetDefaultLinkParse = (mode, instant = false) => {
    $("newTargetLinkParse").value = mode;
    lpPillsBar.querySelectorAll("[data-lp-mode]").forEach(b => {
      const active = b.dataset.lpMode === mode;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(lpPillsBar, instant);
    const desc = $("newTargetLinkParseDesc");
    if (desc) desc.textContent = LINK_PARSE_DESCS[mode] || "";
    newTargetPlatformSection.syncDefaultDisplay(mode);
  };

  lpPillsBar.querySelectorAll("[data-lp-mode]").forEach(btn => {
    btn.onclick = () => syncNewTargetDefaultLinkParse(btn.dataset.lpMode, false);
  });
  $("newTargetLinkParse").onchange = () => syncNewTargetDefaultLinkParse($("newTargetLinkParse").value, false);

  $("newTargetPlatform").onchange = () => refreshTargetKinds(true).catch(handleError);
  $("newTargetKind").onchange = () => targetController.showCachedOrPrompt().catch(handleError);
  $("newTargetRefresh").onclick = () => targetController.refresh(targetController.mode() !== "prompt").catch(handleError);
  $("newTargetManualToggle").onclick = () => {
    if (targetController.mode() === "manual") useOnlineTargets();
    else targetController.showManual();
  };
  $("newTargetSearch").oninput = () => targetController.search();
  $("newTargetSelectAll").onclick = () => targetController.setChecked(true);
  $("newTargetClearAll").onclick = () => targetController.setChecked(false);

  await refreshTargetKinds(false);
  requestAnimationFrame(() => {
    syncDialogGlide(platPillsBar, true);
    syncDialogGlide(lpPillsBar, true);
    syncDialogGlide(srcPillsBar, true);
    newTargetPlatformSection.syncGlides(true);
  });
}

function setTargetInlineStatus(text) {
  if (!$("newTargetStatus")) return;
  $("newTargetStatus").textContent = text ? `· ${text}` : "";
}

function subscriberTargetChoiceHtml(target, index, checked) {
  return messageTargetChoiceHtml(target, index, {
    inputName: "newTargetCandidate",
    prefix: "newTarget",
    inputType: "checkbox",
    checked,
  });
}

function collectCreateSubscriberTargets(targetController) {
  if ($("newTargetManual")) {
    return parseManualTargetIds($("newTargetManual").value).map(externalId => ({ externalId, name: externalId }));
  }
  if (!targetController || targetController.candidates().length === 0 || $("newTargetCandidateWrap").hidden) return [];
  return targetController.selectedTargets();
}

function renderThemeColorDots(rawColors) {
  const colors = String(rawColors || "")
    .split(";")
    .map(c => c.trim())
    .filter(c => /^#([0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})$/i.test(c));
  if (!colors.length) return `<span class="at-swatch-empty">跟随自动取色</span>`;
  return colors.slice(0, 4).map(c => `<span class="at-color-chip"><i style="background:${attr(c)}"></i><code class="mono">${esc(c)}</code></span>`).join("");
}

async function openEditPublisher(id) {
  if (!state.cache.publishers) state.cache.publishers = await api("/publishers");
  const item = state.cache.publishers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("发布者不存在");
  const initialThemeColors = Array.isArray(item.drawTheme?.backgroundColors)
    ? item.drawTheme.backgroundColors.filter(Boolean).join(";")
    : "";

  openModal("编辑发布者", `
    <div class="at-sheet-flow">
      ${modalEntityBannerHtml(item, "publisher")}
      <div class="at-sheet-section">
        <div class="at-dlg-label-row"><label for="entityState">运行状态</label></div>
        <select id="entityState" class="at-dlg-native-sync">${entityStateOptions(item.state)}</select>
        <div class="at-dlg-pills" id="editPubStatePills" role="group" aria-label="发布者状态">
          <span class="at-dlg-glide" aria-hidden="true"></span>
          <button type="button" class="at-dlg-pill tone-ok${item.state === "ACTIVE" ? " active" : ""}" data-state-val="ACTIVE" aria-pressed="${item.state === "ACTIVE"}">启用监测</button>
          <button type="button" class="at-dlg-pill tone-bad${item.state !== "ACTIVE" ? " active" : ""}" data-state-val="DISABLED" aria-pressed="${item.state !== "ACTIVE"}">停用</button>
        </div>
      </div>

      <div class="at-sheet-section">
        <div class="at-dlg-label-row"><label for="entityHeader">头图 URI</label></div>
        <input id="entityHeader" value="${attr(item.bannerUri || "")}" placeholder="图片链接或本地资源 URI">
      </div>

      <div class="at-sheet-section">
        <div class="at-dlg-label-row">
          <label for="entityThemeColors">绘图主题色</label>
          <div class="at-swatch-live" id="entityThemeDots">${renderThemeColorDots(initialThemeColors)}</div>
        </div>
        <div class="command-permission-toolbar">
          <input id="entityThemeColors" value="${attr(initialThemeColors)}" placeholder="#FE65A6;#BFFAFF">
          <button type="button" class="secondary compact" id="entityClearThemeButton"${item.drawTheme ? "" : " disabled"}>清除主题色</button>
        </div>
        <div class="at-quick-samples">
          <span class="at-quick-label">推荐配色</span>
          ${THEME_PRESETS.map(preset => {
            const [c1, c2] = preset.colors.split(";");
            return `<button type="button" class="at-quick-chip at-preset-color-chip" data-theme-preset="${attr(preset.colors)}">
              <i class="at-preset-grad" style="background:linear-gradient(135deg,${attr(c1)},${attr(c2)})"></i>
              <span>${esc(preset.name)}</span>
            </button>`;
          }).join("")}
        </div>
        <span class="inline-note">多个颜色使用英文分号分隔；留空表示保持原有配色。</span>
      </div>
    </div>
  `, async () => {
    const body = { headerUri: $("entityHeader").value, state: $("entityState").value };
    const themeColors = $("entityThemeColors").value.trim();
    if (themeColors && themeColors !== initialThemeColors) body.themeColors = themeColors;
    await api(`/publishers/${id}`, { method: "PATCH", body: JSON.stringify(body) });
    lastHighlightedEntity = { scope: "publisher", id: Number(id) };
    closeModal();
    invalidate("publishers", "subscriptions", "dashboard");
    await loadEntities(true);
    notify("发布者已保存", false);
  }, { size: "drawer", drawer: true, confirmText: "保存修改" });

  await hydrateMediaImages($("modalBody"));
  const stateBar = $("editPubStatePills");
  stateBar.querySelectorAll("[data-state-val]").forEach(btn => {
    btn.onclick = () => {
      const val = btn.dataset.stateVal;
      $("entityState").value = val;
      stateBar.querySelectorAll("[data-state-val]").forEach(b => {
        const active = b.dataset.stateVal === val;
        b.classList.toggle("active", active);
        b.setAttribute("aria-pressed", active ? "true" : "false");
      });
      syncDialogGlide(stateBar, false);
    };
  });
  $("entityThemeColors").oninput = () => {
    $("entityThemeDots").innerHTML = renderThemeColorDots($("entityThemeColors").value);
  };
  document.querySelectorAll("[data-theme-preset]").forEach(btn => {
    btn.onclick = () => {
      $("entityThemeColors").value = btn.dataset.themePreset;
      $("entityThemeDots").innerHTML = renderThemeColorDots($("entityThemeColors").value);
    };
  });
  $("entityClearThemeButton").onclick = async () => {
    await api(`/publishers/${id}`, { method: "PATCH", body: JSON.stringify({ clearTheme: true }) });
    lastHighlightedEntity = { scope: "publisher", id: Number(id) };
    closeModal();
    invalidate("publishers", "subscriptions", "dashboard");
    await loadEntities(true);
    notify("发布者主题色已清除", false);
  };
  requestAnimationFrame(() => syncDialogGlide(stateBar, true));
}

async function openEditSubscriber(id) {
  const [subscribers, resolvers, publisherPlatforms, drawLayoutOptions] = await Promise.all([
    state.cache.subscribers ? Promise.resolve(state.cache.subscribers) : api("/subscribers"),
    loadLinkParseResolvers(true),
    loadPublisherPlatforms(true),
    loadDrawLayouts(true),
  ]);
  state.cache.subscribers = subscribers;
  const item = state.cache.subscribers.find(row => Number(row.id) === Number(id));
  if (!item) throw new Error("消息目标不存在");
  const normalizedState = item.state === "DISABLED" ? "DELIVERY_PAUSED" : item.state;
  const currentLinkParse = item.linkParseConfigSource === "CUSTOM" ? item.linkParseTriggerMode : "INHERIT";
  const configuredPlatformModes = normalizedLinkParsePlatformModes(item.linkParsePlatformModes);
  const configuredDrawLayouts = normalizedDrawPlatformLayouts(item.drawPlatformLayouts);
  const resolverRows = mergeLinkParseResolverRows(resolvers, configuredPlatformModes, publisherPlatforms, configuredDrawLayouts);
  const fallbackEffectiveLabel = item.linkParseConfigSource === "CUSTOM"
    ? "全局回退"
    : linkParseModeLabel(item.effectiveLinkParseTriggerMode);
  const resolveDefaultEffectiveText = selectedDefault =>
    selectedDefault === "INHERIT" ? fallbackEffectiveLabel : linkParseModeLabel(selectedDefault);
  const resolveInheritSelectLabel = selectedDefault =>
    `跟随目标默认（${resolveDefaultEffectiveText(selectedDefault)}）`;
  const linkModes = ["INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS"];

  openModal("编辑消息目标", `
    <div class="at-sheet-flow">
      ${modalEntityBannerHtml(item, "subscriber")}
      <div class="at-sheet-section">
        <div class="at-dlg-label-row"><label for="entityState">投递状态</label></div>
        <select id="entityState" class="at-dlg-native-sync">${subscriberStateOptions(normalizedState)}</select>
        <div class="at-dlg-pills" id="editSubStatePills" role="group" aria-label="目标状态">
          <span class="at-dlg-glide" aria-hidden="true"></span>
          <button type="button" class="at-dlg-pill tone-ok${normalizedState === "ACTIVE" ? " active" : ""}" data-state-val="ACTIVE" aria-pressed="${normalizedState === "ACTIVE"}">正常投递</button>
          <button type="button" class="at-dlg-pill tone-warn${normalizedState === "DELIVERY_PAUSED" ? " active" : ""}" data-state-val="DELIVERY_PAUSED" aria-pressed="${normalizedState === "DELIVERY_PAUSED"}">暂停投递</button>
          <button type="button" class="at-dlg-pill tone-bad${normalizedState === "BLOCKED" ? " active" : ""}" data-state-val="BLOCKED" aria-pressed="${normalizedState === "BLOCKED"}">黑名单</button>
        </div>
      </div>

      <div class="at-sheet-section">
        <div class="at-dlg-label-row">
          <label for="subscriberLinkParse">链接解析触发方式</label>
          <span class="at-dlg-subhint" id="editSubLpDesc">${esc(LINK_PARSE_DESCS[currentLinkParse] || "")}</span>
        </div>
        <select id="subscriberLinkParse" class="at-dlg-native-sync">${linkParseModeOptions(currentLinkParse)}</select>
        <div class="at-dlg-pills at-dlg-pills-wrap" id="editSubLpPills" role="group" aria-label="链接解析方式">
          <span class="at-dlg-glide" aria-hidden="true"></span>
          ${linkModes.map(mode => `<button type="button" class="at-dlg-pill${mode === currentLinkParse ? " active" : ""}" data-lp-mode="${attr(mode)}" aria-pressed="${mode === currentLinkParse}">${esc(linkParseModeLabel(mode))}</button>`).join("")}
        </div>
        <span class="inline-note">选择「使用全局回退」会清除当前目标的默认覆盖配置（不影响下方按插件单独设置的规则）。当前默认生效：<strong id="editSubLpEffective">${esc(resolveDefaultEffectiveText(currentLinkParse))}</strong></span>
      </div>

      ${linkParsePlatformSectionHtml(resolverRows, configuredPlatformModes, resolveInheritSelectLabel(currentLinkParse), "editSubLinkParse", drawLayoutOptions, configuredDrawLayouts)}
    </div>
  `, async () => {
    const body = {
      state: $("entityState").value,
      linkParsePlatformModes: collectLinkParsePlatformModes($("modalBody")),
      drawPlatformLayouts: collectDrawPlatformLayouts($("modalBody")),
    };
    const mode = $("subscriberLinkParse").value;
    if (mode === "INHERIT") body.clearLinkParseTrigger = true;
    else body.linkParseTriggerMode = mode;
    await api(`/subscribers/${id}`, { method: "PATCH", body: JSON.stringify(body) });
    lastHighlightedEntity = { scope: "subscriber", id: Number(id) };
    closeModal();
    invalidate("subscribers", "subscriptions", "dashboard");
    await loadEntities(true);
    notify("消息目标已保存", false);
  }, { size: "drawer", drawer: true, confirmText: "保存修改" });

  await hydrateMediaImages($("modalBody"));
  const stateBar = $("editSubStatePills");
  const lpBar = $("editSubLpPills");
  const platformSection = bindLinkParsePlatformSection($("modalBody"), {
    resetId: "editSubLinkParsePlatformReset",
    resolveInheritLabel: resolveInheritSelectLabel,
  });

  const syncEditState = (val, instant = false) => {
    $("entityState").value = val;
    stateBar.querySelectorAll("[data-state-val]").forEach(b => {
      const active = b.dataset.stateVal === val;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(stateBar, instant);
  };
  stateBar.querySelectorAll("[data-state-val]").forEach(btn => {
    btn.onclick = () => syncEditState(btn.dataset.stateVal, false);
  });
  $("entityState").onchange = () => syncEditState($("entityState").value, false);

  const syncEditDefaultLinkParse = (mode, instant = false) => {
    $("subscriberLinkParse").value = mode;
    lpBar.querySelectorAll("[data-lp-mode]").forEach(b => {
      const active = b.dataset.lpMode === mode;
      b.classList.toggle("active", active);
      b.setAttribute("aria-pressed", active ? "true" : "false");
    });
    syncDialogGlide(lpBar, instant);
    const desc = $("editSubLpDesc");
    if (desc) desc.textContent = LINK_PARSE_DESCS[mode] || "";
    const effectiveNode = $("editSubLpEffective");
    if (effectiveNode) effectiveNode.textContent = resolveDefaultEffectiveText(mode);
    platformSection.syncDefaultDisplay(mode);
  };
  lpBar.querySelectorAll("[data-lp-mode]").forEach(btn => {
    btn.onclick = () => syncEditDefaultLinkParse(btn.dataset.lpMode, false);
  });
  $("subscriberLinkParse").onchange = () => syncEditDefaultLinkParse($("subscriberLinkParse").value, false);

  requestAnimationFrame(() => {
    syncDialogGlide(stateBar, true);
    syncDialogGlide(lpBar, true);
    platformSection.syncGlides(true);
  });
}
