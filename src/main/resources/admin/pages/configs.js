import { createMessageTemplateEditor } from "../assets/message-template-editor.js";
import { animateSelectionGlide, atelierMotionEnabled, playAtelierMotion } from "../assets/atelier-layout.js";
import { bindLayoutPreview, layoutPreviewScenes, layoutPreviewUrl } from "../assets/layout-preview.js";

const $ = id => document.getElementById(id);
const configEntryAnimations = new WeakMap();

let ctx;
let root;
let api;
let state;
let invalidate;
let handleError;
let esc;
let attr;
let label;
let pill;
let cell;
let platformTag;
let renderTable;
let notify;
let openModal;
let closeModal;
let confirmDanger;
let withButtonLoading;
let loadingRow;
let loadSubscriberTargetPlatforms;
let cachedSubscriberTargetCandidates;
let loadSubscriberTargetCandidates;
let hydrateMediaImages;
let messageTargetChoiceHtml;
let messageTargetSearchHtml;
let messageTargetToolbarHtml;
let messageTargetFetchPromptHtml;
let messageTargetManualPanelHtml;
let applyTargetChoiceSearch;
let bindTargetSourceToggles;
let selectedTargetPriorityAccount;
let beginPageRequest;
let isCurrentPageRequest;
let invalidatePageRequests;
let messageTemplateEditor;
let templateCatalog;
let drawLayoutPlugins = [];

function bindContext(nextCtx) {
  ctx = nextCtx;
  root = ctx.root;
  api = ctx.api;
  state = ctx.state;
  invalidate = ctx.invalidate;
  handleError = ctx.handleError;
  ({
    esc,
    attr,
    label,
    pill,
    cell,
    platformTag,
    renderTable,
    notify,
    openModal,
    closeModal,
    confirmDanger,
    withButtonLoading,
    loadingRow,
    loadSubscriberTargetPlatforms,
    cachedSubscriberTargetCandidates,
    loadSubscriberTargetCandidates,
    messageTargetChoiceHtml,
    messageTargetSearchHtml,
    messageTargetToolbarHtml,
    messageTargetFetchPromptHtml,
    messageTargetManualPanelHtml,
    applyTargetChoiceSearch,
    bindTargetSourceToggles,
    selectedTargetPriorityAccount,
  } = ctx.ui);
  messageTemplateEditor = createMessageTemplateEditor({ esc, attr, document, catalog: templateCatalog });
  hydrateMediaImages = ctx.hydrateMediaImages;
  beginPageRequest = ctx.beginPageRequest;
  isCurrentPageRequest = ctx.isCurrentPageRequest;
  invalidatePageRequests = ctx.invalidatePageRequests;
}

function pageRoot() {
  return root;
}

export async function mount(nextCtx) {
  bindContext(nextCtx);
  const request = beginPageRequest("configs");
  const [catalog, publisherPlatforms, linkParseResolvers] = await Promise.all([
    api("/template-catalog"),
    api("/publisher-platforms").catch(() => []),
    api("/link-parse-resolvers").catch(() => []),
  ]);
  if (!isCurrentPageRequest(request)) return;
  templateCatalog = catalog;
  drawLayoutPlugins = mergeDrawLayoutPluginRows([...(publisherPlatforms || []), ...(linkParseResolvers || [])], {});
  messageTemplateEditor = createMessageTemplateEditor({ esc, attr, document, catalog: templateCatalog });
  window.addEventListener("beforeunload", configBeforeUnload);
  await loadConfigs(nextCtx.force, nextCtx.configTarget);
}

export async function unmount(nextCtx) {
  bindContext(nextCtx);
  window.removeEventListener("beforeunload", configBeforeUnload);
  state.currentConfigDirty = false;
  invalidatePageRequests("configs");
}

export async function canLeave(nextCtx) {
  bindContext(nextCtx);
  return await canDiscardConfigChanges();
}

export async function handleAction(nextCtx, { action, button, id }) {
  bindContext(nextCtx);
  if (action === "select-config") {
    if (!(await canDiscardConfigChanges())) return true;
    await selectConfigFile(id);
    return true;
  }
  if (action === "refresh-config-detail") {
    if (!(await canDiscardConfigChanges())) return true;
    await withButtonLoading(button, "刷新中...", async () => {
      await renderConfigDetail(id);
      notify("配置已刷新", false);
    });
    return true;
  }
  if (action === "restart-config-plugin") {
    await withButtonLoading(button, "重启中...", restartCurrentConfigPlugin);
    return true;
  }
  if (action === "save-config") {
    await withButtonLoading(button, "保存中...", saveCurrentConfig);
    return true;
  }
  if (action === "reset-all-config") {
    if (!(await confirmDanger("重置所有修改", "确定要放弃所有未保存的修改吗？此操作不可恢复。", { confirmText: "重置" }))) return true;
    await withButtonLoading(button, "重置中...", () => resetAllConfig());
    return true;
  }
  if (action === "clear-config-list-search") {
    state.configListSearch = "";
    refreshConfigListSearch();
    return true;
  }
  if (action === "clear-config-field-search") {
    setConfigFieldSearchValue("", true);
    return true;
  }
  if (action === "select-config-section") {
    selectConfigSection(button);
    return true;
  }
  if (action === "undo-config-field") {
    const detail = state.currentConfigDetail;
    const field = detail?.schema.fields.find(item => item.path === button.dataset.path);
    if (!field || !canUndoField(field)) return true;
    const input = configInputFor(field);
    if (!input) return true;
    if (field.type === "BOOLEAN") input.checked = detail.values[field.path] === true;
    else if (field.type === "SECRET") input.value = configSecretOriginalValue(detail, field);
    else input.value = displayConfigValue(detail.values[field.path]);
    input.dispatchEvent(new Event("input", { bubbles: true }));
    input.focus();
    return true;
  }
  if (action === "toggle-config-description") {
    toggleConfigDescription(button);
    return true;
  }
  if (action === "toggle-config-secret") {
    await withButtonLoading(button, "•••", () => toggleConfigSecret(button));
    return true;
  }
  if (action === "load-config-secret") {
    await withButtonLoading(button, "获取中...", () => loadConfigSecret(button));
    return true;
  }
  if (action === "edit-message-template") {
    await withButtonLoading(button, "打开中...", () => openMessageTemplateModal(button.dataset.path));
    return true;
  }
  if (action === "edit-template-set") {
    openTemplateSetEditor(button.dataset.platform, button.dataset.purpose, button.dataset.type);
    return true;
  }
  if (action === "restore-template-set") {
    updateTemplateSet(button.dataset.platform, button.dataset.purpose, button.dataset.type, "", true);
    return true;
  }
  if (action === "add-onebot-connection") {
    await withButtonLoading(button, "打开中...", () => openOneBotConnectionModal());
    return true;
  }
  if (action === "edit-onebot-connection") {
    await withButtonLoading(button, "打开中...", () => openOneBotConnectionModal(Number(button.dataset.index)));
    return true;
  }
  if (action === "delete-onebot-connection") {
    const connections = oneBotConnections();
    connections.splice(Number(button.dataset.index), 1);
    setOneBotConnections(connections);
    return true;
  }
  if (action === "clear-onebot-connections") {
    if (!(await confirmDanger("清空 OneBot 连接", "确定清空所有正向 WebSocket 连接吗？保存配置后才会正式生效。", { confirmText: "清空" }))) return true;
    setOneBotConnections([]);
    return true;
  }
  if (action === "toggle-onebot-connection-token") {
    toggleOneBotConnectionToken(button);
    return true;
  }
  if (action === "add-message-routing-policy") {
    await withButtonLoading(button, "打开中...", () => openMessageRoutingPlatformPolicyModal());
    return true;
  }
  if (action === "edit-message-routing-policy") {
    await withButtonLoading(button, "打开中...", () => openMessageRoutingPlatformPolicyModal(Number(button.dataset.index)));
    return true;
  }
  if (action === "delete-message-routing-policy") {
    const policies = messageRoutingPlatformPolicies();
    policies.splice(Number(button.dataset.index), 1);
    setMessageRoutingPlatformPolicies(policies);
    return true;
  }
  if (action === "clear-message-routing-policies") {
    if (!(await confirmDanger("清空平台路由策略", "确定清空所有按平台路由策略吗？保存配置后才会正式生效。", { confirmText: "清空" }))) return true;
    setMessageRoutingPlatformPolicies([]);
    return true;
  }
  if (action === "add-notification-target") {
    await withButtonLoading(button, "打开中...", () => openNotificationTargetModal());
    return true;
  }
  if (action === "edit-notification-target") {
    await withButtonLoading(button, "打开中...", () => openNotificationTargetModal(Number(button.dataset.index)));
    return true;
  }
  if (action === "delete-notification-target") {
    const targets = notificationTargets();
    targets.splice(Number(button.dataset.index), 1);
    setNotificationTargets(targets);
    return true;
  }
  if (action === "add-short-url-host") {
    const hosts = [...shortUrlHostRows(), ""];
    updateShortUrlHosts(hosts);
    root.querySelector(`[data-short-url-host-input][data-index="${hosts.length - 1}"]`)?.focus();
    return true;
  }
  if (action === "add-dynamic-reply-platform") {
    const rows = root.querySelector("[data-dynamic-reply-platforms]");
    rows.insertAdjacentHTML("beforeend", dynamicReplyPlatformRowHtml({ platformId: "", textTemplate: "", imageTemplate: "" }));
    bindDynamicReplyPlatformRows();
    syncDynamicRepliesEditor();
    return true;
  }
  if (action === "delete-dynamic-reply-platform") {
    button.closest("[data-dynamic-reply-platform]")?.remove();
    syncDynamicRepliesEditor();
    return true;
  }
  if (action === "reset-draw-platform-layouts") {
    root.querySelectorAll("[data-draw-platform-layout]").forEach(select => {
      if (!select.disabled && select.value) {
        select.value = "";
        select.dispatchEvent(new Event("change", { bubbles: true }));
      }
    });
    return true;
  }
  if (action === "delete-short-url-host") {
    const hosts = shortUrlHostRows();
    hosts.splice(Number(button.dataset.index), 1);
    updateShortUrlHosts(hosts.filter(host => host.trim()));
    return true;
  }
  if (action === "clear-notification-targets") {
    if (!(await confirmDanger("清空通知目标", "确定清空所有通知目标吗？保存配置后才会正式生效。", { confirmText: "清空" }))) return true;
    setNotificationTargets([]);
    return true;
  }
  if (action === "add-command-permission") {
    await withButtonLoading(button, "打开中...", openCommandPermissionModal);
    return true;
  }
  if (action === "delete-command-permission") {
    const rules = commandPermissionRules();
    rules.splice(Number(button.dataset.index), 1);
    setCommandPermissionRules(rules);
    return true;
  }
  if (action === "clear-command-permissions") {
    if (!(await confirmDanger("清空权限规则", "确定清空所有命令权限规则吗？保存配置后才会正式生效。", { confirmText: "清空" }))) return true;
    setCommandPermissionRules([]);
    return true;
  }
  return false;
}

function configBeforeUnload(event) {
  if (!state.currentConfigDirty) return;
  event.preventDefault();
  event.returnValue = "";
}

async function loadConfigs(force, { configPluginId, configId, configFieldPath } = {}) {
  const request = beginPageRequest("configs");
  const rows = force || !state.cache.configs ? await api("/configs") : state.cache.configs;
  if (!isCurrentPageRequest(request)) return;
  state.cache.configs = rows;
  // 插件描述符 ID 与配置文件 ID 可能不同。
  const target = (configPluginId && rows.find(item => item.pluginId === configPluginId))
    || (configId && rows.find(item => item.id === configId))
    || null;
  if (configPluginId && !target) notify(`未找到插件「${configPluginId}」的可用配置文件`, true);
  if (target && !configListMatches(target, configListSearchValue())) state.configListSearch = "";
  const selected = target || rows.find(item => item.id === state.selectedConfigId) || rows[0] || null;
  state.selectedConfigId = selected ? selected.id : "";
  if (!selected) state.currentConfigDetail = null;
  const listKeyword = configListSearchValue();
  const visibleRows = rows.filter(item => configListMatches(item, listKeyword));
  pageRoot().innerHTML = `
    <section class="page configs-page">
      <div class="config-layout">
        <aside class="panel config-list-panel" style="--cfg-hue:${configFileHue(selected)}">
          <div class="panel-head"><h2>配置文件</h2><span class="atelier-only config-list-count">${rows.length}</span></div>
          <div class="config-list-tools">
            <div class="config-search-box">
              <span class="config-search-icon" aria-hidden="true">🔍</span>
              <input id="configListSearch" type="text" value="${attr(listKeyword)}" placeholder="搜索配置文件" aria-label="搜索配置文件" autocomplete="off" inputmode="search">
              <button type="button" class="config-search-clear" data-action="clear-config-list-search" title="清空配置文件搜索"${listKeyword.length ? "" : " hidden"}>✖</button>
            </div>
            <div class="config-search-summary" id="configListSearchSummary">${esc(configListSearchSummary(rows.length, visibleRows.length, listKeyword))}</div>
          </div>
          <div class="config-list" id="configList">
            ${configListHtml(rows, visibleRows, listKeyword)}
          </div>
        </aside>
        <section id="configDetail" class="config-detail">
          <div class="empty">${selected ? "正在加载配置..." : "请选择配置文件"}</div>
        </section>
      </div>
    </section>`;
  wireConfigListSearch(rows);
  if (target && !configFieldPath) locatePluginConfig();
  if (selected) await renderConfigDetail(selected.id, request, target ? configFieldPath : undefined);
}

function locatePluginConfig() {
  const item = $("configList").querySelector(".config-item.active");
  if (!item) return;
  item.focus({ preventScroll: true });
  item.scrollIntoView({ block: "nearest", inline: "nearest", behavior: "instant" });
  if (atelierMotionEnabled()) {
    playAtelierMotion(item, [
      { backgroundColor: "var(--accent-soft)", borderColor: "var(--file-tone)" },
      { backgroundColor: "var(--file-surface)", borderColor: "var(--file-edge)" },
    ], { id: "config-located", duration: 900, easing: "ease-out" });
  }
}

async function selectConfigFile(id) {
  const request = beginPageRequest("configs");
  const target = $("configDetail");
  const changedFile = state.currentConfigDetail?.id !== id;
  // 已确认放弃修改，加载新文件期间禁止继续编辑旧表单。
  target.inert = true;
  target.setAttribute("aria-busy", "true");
  try {
    await renderConfigDetail(id, request);
    if (!isCurrentPageRequest(request)) return;
    state.selectedConfigId = id;
    const rail = pageRoot().querySelector(".config-list-panel");
    const previous = rail.querySelector(".config-item.active");
    rail.style.setProperty("--cfg-hue", String(configFileHue(state.currentConfigDetail)));
    for (const item of rail.querySelectorAll(".config-item")) {
      const active = item.dataset.id === id;
      item.classList.toggle("active", active);
      if (active) item.setAttribute("aria-current", "true");
      else item.removeAttribute("aria-current");
    }
    if (changedFile) $("content").scrollTop = 0;
    if (changedFile && atelierMotionEnabled()) {
      animateSelectionGlide(previous, rail.querySelector(".config-item.active"));
      // 完整面板只做淡入，避免改变固定保存栏的定位。
      animateConfigEntry(target.querySelector(".config-workbench"), "none");
      animateConfigEntry(target.querySelector(".config-tab-panel"), "translateY(8px)");
      animateConfigEntry(target.querySelector(".config-section:not([hidden]) .config-section-head"), "translateY(8px)");
    }
  } catch (error) {
    if (isCurrentPageRequest(request)) throw error;
  } finally {
    if (isCurrentPageRequest(request)) {
      target.inert = false;
      target.removeAttribute("aria-busy");
    }
  }
}

function animateConfigEntry(panel, transform) {
  if (!panel) return;
  configEntryAnimations.get(panel)?.cancel();
  const animation = playAtelierMotion(panel, [{ opacity: 0, transform }, { opacity: 1, transform: "none" }], {
    id: "config-entry", duration: 240, easing: "cubic-bezier(.22,1,.36,1)",
  });
  configEntryAnimations.set(panel, animation);
}

function configListSearchValue() {
  return String(state.configListSearch || "");
}

function configFileHue(item) {
  const key = item?.pluginId || item?.id || "main";
  const hues = { main: 202, bilibili: 338, "bilibili-publisher": 338, onebot: 168, "onebot-gateway": 168, "twitter-x": 252, discord: 232, translator: 32 };
  if (Object.hasOwn(hues, key)) return hues[key];
  let hash = 0;
  for (const char of key) hash = (Math.imul(hash, 31) + char.charCodeAt(0)) | 0;
  return Math.abs(hash) % 360;
}

function configListHtml(rows, visibleRows, keyword) {
  if (!rows.length) return `<div class="empty">暂无配置</div>`;
  if (!visibleRows.length) return `<div class="empty config-search-empty">没有匹配的配置文件</div>`;
  return visibleRows.map(item => {
    const active = item.id === state.selectedConfigId;
    return `<button type="button" class="config-item${active ? " active" : ""}"${active ? ' aria-current="true"' : ""} style="--cfg-hue:${configFileHue(item)}" data-action="select-config" data-id="${attr(item.id)}">
      <strong class="config-item-head">${esc(item.name)} <span class="classic-only">${esc(item.id)}</span></strong>
      <span class="atelier-only config-item-code" title="${attr(item.pluginId || item.id)}">${esc(item.pluginId || item.id)}</span>
      <span>${esc(item.description || item.sourcePath)}</span>
    </button>`;
  }).join("");
}

function configListMatches(item, keyword) {
  if (!configSearchHasQuery(keyword)) return true;
  return configSearchIncludes([
    item.id,
    item.name,
    item.description,
    item.sourcePath,
    item.pluginId,
  ], keyword);
}

function configListSearchSummary(total, matched, keyword) {
  if (!total) return "暂无配置";
  return configSearchHasQuery(keyword) ? `找到 ${matched} / ${total} 个配置` : `${total} 个配置文件`;
}

function wireConfigListSearch(rows) {
  const input = $("configListSearch");
  if (!input) return;
  input.addEventListener("input", () => {
    state.configListSearch = input.value;
    refreshConfigListSearch(rows);
  });
}

function refreshConfigListSearch(rows = state.cache.configs || []) {
  const input = $("configListSearch");
  const list = $("configList");
  const clear = pageRoot().querySelector("[data-action='clear-config-list-search']");
  const summary = $("configListSearchSummary");
  const keyword = configListSearchValue();
  if (input && input.value !== keyword) input.value = keyword;
  const visibleRows = rows.filter(item => configListMatches(item, keyword));
  if (list) list.innerHTML = configListHtml(rows, visibleRows, keyword);
  if (clear) clear.hidden = !keyword.length;
  if (summary) summary.textContent = configListSearchSummary(rows.length, visibleRows.length, keyword);
}

async function renderConfigDetail(id, request = beginPageRequest("configs"), configFieldPath) {
  const detail = await api(`/configs/${encodeURIComponent(id)}`);
  if (!isCurrentPageRequest(request)) return;
  state.currentConfigDetail = detail;
  const sections = configSections(detail);
  const sectionEntries = Object.entries(sections);
  const hasRestartFields = configHasRestartFields(detail);
  const fieldTarget = configFieldPath && detail.schema.fields.find(item => item.path === configFieldPath && !isHiddenConfigField(item));
  if (fieldTarget) {
    const configKey = configActiveSectionKey(detail);
    configActiveSections()[configKey] = fieldTarget.section || "常规";
    if (!configFieldMatches(detail, fieldTarget, configFieldSearchValue(detail))) {
      configFieldSearches()[configKey] = "";
    }
  }
  const activeSection = activeConfigSectionName(detail, sectionEntries);
  const totalFields = (detail.schema.fields || []).length;
  const fieldKeyword = configFieldSearchValue(detail);
  const configDescription = (detail.schema && detail.schema.description) || detail.description || "当前配置内容";
  const fileHue = configFileHue(detail);
  const target = $("configDetail");
  if (!target) return;
  target.innerHTML = `
    <div class="config-workbench" style="--cfg-hue:${fileHue}">
      <aside class="panel config-tab-panel">
        <div class="config-tab-panel-head">
          <span>配置分组</span>
          <strong id="configActiveSectionTitle">${esc(activeSection || "常规")}</strong>
        </div>
        <div class="config-tab-list" role="tablist" aria-label="配置分组">
          ${sectionEntries.map(([name, fields], index) => `
            <button type="button" class="config-tab-button${name === activeSection ? " active" : ""}" style="--tab-hue:${(fileHue + index * 26) % 360}" data-action="select-config-section" data-config-section-tab data-section-name="${attr(name)}" role="tab" aria-selected="${name === activeSection ? "true" : "false"}" aria-controls="config-section-${index}">
              <span class="config-tab-name">${esc(name)}</span>
              <span class="config-tab-state" data-config-tab-state>${esc(`${fields.length} 项`)}</span>
            </button>
          `).join("")}
        </div>
      </aside>
      <div class="config-tab-stage">
        <section class="panel at-island config-hero" id="configHeroPanel" data-island-key="configs" data-island-mode="${attr(ctx.ui.getIslandMode())}">
          <div class="config-hero-main">
            <div class="config-hero-title">
              <div class="config-title-line">
                <span class="config-kind-pill">${detail.pluginId ? "插件配置" : "主配置"}</span>
                <h2>${esc(detail.name)}</h2>
                <span class="config-source-path at-island-absorb-hide">${esc(detail.sourcePath)}</span>
              </div>
              <div class="config-description-line at-island-absorb-hide">
                <p>${esc(configDescription)}</p>
                ${hasRestartFields ? `<span class="restart-note">⚠️ 标记项保存后需要重启才会生效</span>` : ""}
              </div>
            </div>
            <div class="config-hero-side">
              <div class="config-hero-meta">
                <span>${esc(`${sectionEntries.length} 个分组`)}</span>
                <span>${esc(`${totalFields} 个配置项`)}</span>
                ${detail.pluginId ? `<span>${esc(detail.pluginId)}</span>` : ""}
                <button type="button" class="secondary compact atelier-only" data-action="refresh-config-detail" data-id="${attr(detail.id)}">刷新</button>
                ${ctx.ui.islandControlHtml()}
              </div>
              <div id="configActionBar" class="config-hero-actions" hidden>
                <span id="configActionStatus" class="atelier-only config-action-status"></span>
                <div class="config-action-buttons">
                  <button type="button" class="secondary compact" id="resetAllConfigButton" data-action="reset-all-config" hidden>
                    <span>重置所有</span>
                  </button>
                  ${detail.pluginId ? `<button type="button" class="secondary compact config-action-restart" id="actionBarRestartPlugin" data-action="restart-config-plugin" hidden>
                    <span>⚠️ 重启插件</span>
                  </button>` : ""}
                  <button type="button" class="primary" id="actionBarSaveButton" data-action="save-config" hidden>
                    <span>保存配置</span>
                  </button>
                </div>
              </div>
            </div>
          </div>
          <div class="config-field-search-row">
            <div class="config-search-box config-field-search-box">
              <span class="config-search-icon" aria-hidden="true">🔍</span>
              <input id="configFieldSearch" type="text" value="${attr(fieldKeyword)}" placeholder="搜索配置项、路径或说明" aria-label="搜索配置项、路径或说明" autocomplete="off" inputmode="search">
              <button type="button" class="config-search-clear" data-action="clear-config-field-search" title="清空配置项搜索"${fieldKeyword.length ? "" : " hidden"}>✖</button>
            </div>
            <span class="config-search-summary" id="configFieldSearchSummary">${esc(configFieldSearchSummaryText(detail, fieldKeyword))}</span>
          </div>
        </section>
        ${sectionEntries.map(([name, fields], index) => `
          <section id="config-section-${index}" class="panel config-section" style="--tab-hue:${(fileHue + index * 26) % 360}" data-config-section data-section-name="${attr(name)}" data-config-section-available="true"${name === activeSection ? "" : " hidden"}>
            <div class="config-section-head">
              <div>
                <span class="config-section-kicker">当前分组</span>
                <h2>${esc(name)}</h2>
              </div>
              <span class="config-section-count">${esc(`${fields.length} 个配置项`)}</span>
            </div>
            <div class="config-field-list" data-config-section-body>${configSectionFieldsHtml(detail, fields)}</div>
          </section>`).join("")}
        <section id="configFieldSearchEmpty" class="panel config-search-empty-panel" hidden>
          <strong>没有匹配的配置项</strong>
          <span>可以换个关键词，或清空搜索后查看全部配置。</span>
        </section>
      </div>
    </div>`;
  wireConfigChanges(detail);
  bindLayoutPicker();
  wireConfigFieldSearch(detail);
  renderShortUrlHostList();
  wireMediaDeliveryField(detail);
  bindTemplateSet();
  bindDynamicRepliesEditor();
  bindDrawPlatformLayoutsEditor(detail);
  updateConfigDirtyState(detail);
  if (configFieldPath && !locateConfigField(fieldTarget)) locatePluginConfig();
}

function locateConfigField(field) {
  const card = field && configFieldWrapperFor(field.path);
  if (!card || card.closest("[hidden]")) return false;
  const advanced = card.closest("details[data-config-advanced]");
  if (advanced) advanced.open = true;
  if (!card.hasAttribute("tabindex")) card.tabIndex = -1;
  if (!card.hasAttribute("role")) card.setAttribute("role", "group");
  if (!card.hasAttribute("aria-label") && !card.hasAttribute("aria-labelledby")) card.setAttribute("aria-label", field.label);
  card.focus({ preventScroll: true });
  card.scrollIntoView({ block: "center", inline: "nearest", behavior: "instant" });
  if (atelierMotionEnabled()) {
    playAtelierMotion(card, [
      { backgroundColor: "var(--accent-soft)", borderColor: "var(--file-tone)" },
      { backgroundColor: "var(--panel)", borderColor: "var(--line)" },
    ], { id: "config-field-located", duration: 900, easing: "ease-out" });
  }
  return true;
}

function configSections(detail) {
  const sections = {};
  detail.schema.fields.forEach(field => {
    const section = field.section || "常规";
    (sections[section] = sections[section] || []).push(field);
  });
  return sections;
}

function configSectionFieldsHtml(detail, fields) {
  const hiddenFields = fields.filter(isHiddenConfigField);
  const visibleFields = fields.filter(field => !isHiddenConfigField(field));
  const hiddenHtml = hiddenFields.map(field => configFieldHtml(detail, field)).join("");
  const normalFields = visibleFields.filter(field => !field.advanced);
  const advancedFields = visibleFields.filter(field => field.advanced);
  const normalHtml = normalFields.map(field => configFieldHtml(detail, field)).join("");
  if (!advancedFields.length) return `${hiddenHtml}${normalHtml}`;
  return `${hiddenHtml}${normalHtml}
    <details class="config-advanced" data-config-advanced>
      <summary>
        <span>高级配置</span>
        <small>${esc(`${advancedFields.length} 项`)}</small>
      </summary>
      <div class="config-field-list config-advanced-grid">
        ${advancedFields.map(field => configFieldHtml(detail, field)).join("")}
      </div>
    </details>`;
}

function isHiddenConfigField(field) {
  return field.component === "HIDDEN";
}

function configHasRestartFields(detail) {
  return (detail.schema.fields || []).some(field => field.restartRequired);
}

function configSearchIncludes(values, keyword) {
  const tokens = String(keyword || "").trim().toLocaleLowerCase().split(/\s+/).filter(Boolean);
  if (!tokens.length) return true;
  const haystack = values
    .filter(value => value !== null && value !== undefined)
    .map(value => String(value))
    .join("\n")
    .toLocaleLowerCase();
  return tokens.every(token => haystack.includes(token));
}

function configSearchHasQuery(keyword) {
  return String(keyword || "").trim().length > 0;
}

function configFieldSearches() {
  if (!state.configFieldSearches) state.configFieldSearches = {};
  return state.configFieldSearches;
}

function configFieldSearchValue(detail = state.currentConfigDetail) {
  if (!detail) return "";
  return String(configFieldSearches()[configActiveSectionKey(detail)] || "");
}

function setConfigFieldSearchValue(value, focus = false) {
  const detail = state.currentConfigDetail;
  if (!detail) return;
  configFieldSearches()[configActiveSectionKey(detail)] = String(value || "");
  const input = $("configFieldSearch");
  if (input && input.value !== String(value || "")) input.value = String(value || "");
  refreshConfigFieldSearch(detail);
  if (focus && input) input.focus();
}

function wireConfigFieldSearch(detail) {
  const input = $("configFieldSearch");
  if (!input) return;
  input.addEventListener("input", () => {
    configFieldSearches()[configActiveSectionKey(detail)] = input.value;
    refreshConfigFieldSearch(detail);
  });
}

function refreshConfigFieldSearch(detail) {
  const keyword = configFieldSearchValue(detail);
  const fields = detail.schema.fields || [];
  fields.forEach(field => {
    const wrapper = configFieldWrapperFor(field.path);
    if (!wrapper) return;
    const hasQuery = configSearchHasQuery(keyword);
    const matched = !hasQuery || configFieldMatches(detail, field, keyword);
    const keepChanged = hasQuery && configFieldChanged(detail, field);
    wrapper.dataset.configFieldSearchMatch = matched || keepChanged ? "true" : "false";
    wrapper.classList.toggle("config-search-kept", !!keepChanged && !matched);
  });
  applyConfigFieldVisibility(detail);
  const clear = pageRoot().querySelector("[data-action='clear-config-field-search']");
  if (clear) clear.hidden = !keyword.length;
  const summary = $("configFieldSearchSummary");
  if (summary) summary.textContent = configFieldSearchSummaryText(detail, keyword);
}

function refreshConfigFiltersAfterFieldChange(detail) {
  if (configSearchHasQuery(configFieldSearchValue(detail))) {
    refreshConfigFieldSearch(detail);
  } else {
    applyConfigFieldVisibility(detail);
  }
}

function configFieldMatches(detail, field, keyword) {
  const optionText = (field.options || []).flatMap(option => [option.label, option.value]);
  const value = field.type === "SECRET" ? "" : displayConfigValue(detail.values[field.path]);
  return configSearchIncludes([
    field.label,
    field.path,
    field.section || "常规",
    field.summary,
    field.description,
    field.type,
    field.component,
    field.advanced ? "高级" : "",
    field.restartRequired ? "需重启 重启" : "",
    value,
    ...optionText,
  ], keyword);
}

function configFieldSearchableFields(detail) {
  return (detail.schema.fields || []).filter(field => !isHiddenConfigField(field));
}

function configFieldVisibleForSearch(detail, field, keyword = configFieldSearchValue(detail)) {
  const wrapper = configFieldWrapperFor(field.path);
  if (!wrapper || wrapper.dataset.configFieldBaseVisible === "false") return false;
  if (!configSearchHasQuery(keyword)) return true;
  return wrapper.dataset.configFieldSearchMatch !== "false";
}

function configSectionSearchStats(detail, sectionName) {
  const fields = configFieldSearchableFields(detail).filter(field => (field.section || "常规") === sectionName);
  const keyword = configFieldSearchValue(detail);
  const hasQuery = configSearchHasQuery(keyword);
  const visible = hasQuery ? fields.filter(field => configFieldVisibleForSearch(detail, field, keyword)).length : fields.length;
  return { total: fields.length, visible, hasQuery };
}

function configFieldSearchSummaryText(detail, keyword = configFieldSearchValue(detail)) {
  const fields = configFieldSearchableFields(detail);
  if (!fields.length) return "暂无配置项";
  if (!configSearchHasQuery(keyword)) return `${fields.length} 个配置项`;
  const visible = fields.filter(field => configFieldVisibleForSearch(detail, field, keyword)).length;
  return `显示 ${visible} / ${fields.length} 项`;
}

function configInputFor(field) {
  return pageRoot().querySelector(`[data-config-path="${CSS.escape(field.path)}"]`);
}

function configComparableValue(detail, field) {
  const raw = detail.values[field.path];
  if (field.type === "BOOLEAN") return raw === true;
  if (field.type === "NUMBER") return Number(raw || 0);
  if (field.type === "SECRET") return configSecretOriginalValue(detail, field);
  if (field.component === "TEXT_LIST") return Array.isArray(raw) ? raw : [];
  if (field.component === "SHORT_URL_HOST_LIST") return serializeShortUrlHostList(parseShortUrlHostList(raw));
  if (field.component === "MESSAGE_ROUTING_POLICY_TABLE") return normalizeMessageRoutingPlatformPolicies(normalizeConfigJsonValue(raw));
  if (field.component === "DRAW_PLATFORM_LAYOUTS") return normalizeDrawPlatformLayouts(normalizeConfigJsonValue(raw));
  if (field.component === "ONEBOT_CONNECTION_TABLE") return normalizeOneBotConnections(normalizeConfigJsonValue(raw));
  if (field.component === "COMMAND_PERMISSION_TABLE") return normalizeCommandPermissionRules(normalizeConfigJsonValue(raw));
  if (field.component === "NOTIFICATION_TARGET_TABLE") return normalizeNotificationTargets(normalizeConfigJsonValue(raw));
  if (field.component === "MEDIA_DELIVERY_PROFILES") return normalizeMediaDeliveryProfiles(normalizeConfigJsonValue(raw));
  if (field.type === "JSON") return normalizeConfigJsonValue(raw);
  return displayConfigValue(raw);
}

function configSecretOriginalValue(detail, field) {
  const node = configInputFor(field);
  if (node && Object.prototype.hasOwnProperty.call(node.dataset, "secretOriginal")) {
    return node.dataset.secretOriginal || "";
  }
  return displayConfigValue(detail.values[field.path]);
}

function currentConfigComparableValue(field) {
  const node = configInputFor(field);
  if (!node) return null;
  if (field.type === "BOOLEAN") return node.checked;
  if (field.type === "NUMBER") return Number(node.value || 0);
  if (field.component === "TEXT_LIST") return configTextListValue(node.value);
  if (field.component === "SHORT_URL_HOST_LIST") return serializeShortUrlHostList(shortUrlHosts());
  if (field.component === "MESSAGE_ROUTING_POLICY_TABLE") return normalizeMessageRoutingPlatformPolicies(normalizeConfigJsonValue(node.value));
  if (field.component === "DRAW_PLATFORM_LAYOUTS") return normalizeDrawPlatformLayouts(normalizeConfigJsonValue(node.value));
  if (field.component === "ONEBOT_CONNECTION_TABLE") return normalizeOneBotConnections(normalizeConfigJsonValue(node.value));
  if (field.component === "COMMAND_PERMISSION_TABLE") return normalizeCommandPermissionRules(normalizeConfigJsonValue(node.value));
  if (field.component === "NOTIFICATION_TARGET_TABLE") return normalizeNotificationTargets(normalizeConfigJsonValue(node.value));
  if (field.component === "MEDIA_DELIVERY_PROFILES") return normalizeMediaDeliveryProfiles(normalizeConfigJsonValue(node.value));
  if (field.type === "JSON") return normalizeConfigJsonValue(node.value);
  return node.value;
}

function normalizeConfigJsonValue(raw) {
  if (raw === null || raw === undefined) return null;
  if (typeof raw !== "string") return raw;
  const text = raw.trim();
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch (_) {
    return text;
  }
}

function configTextListValue(value) {
  return value.split(/\r?\n/).map(line => line.trim()).filter(Boolean);
}

function configRestartChanged(detail) {
  return (detail.schema.fields || [])
    .filter(field => field.restartRequired)
    .some(field => configFieldChanged(detail, field));
}

function configFieldChanged(detail, field) {
  if (field.readOnly) return false;
  return JSON.stringify(currentConfigComparableValue(field)) !== JSON.stringify(configComparableValue(detail, field));
}

function configDirtyChanged(detail) {
  return (detail.schema.fields || []).some(field => configFieldChanged(detail, field));
}

async function canDiscardConfigChanges() {
  const detail = state.currentConfigDetail;
  if (!detail || !state.currentConfigDirty) return true;
  return await confirmDanger("放弃未保存修改", "当前配置有未保存的修改，确定放弃这些修改吗？", { confirmText: "放弃修改" });
}

function updateConfigDirtyState(detail) {
  const dirty = configDirtyChanged(detail);
  state.currentConfigDirty = dirty;
  updateConfigActionBar(detail, dirty);
  refreshConfigFiltersAfterFieldChange(detail);
}

function configActiveSections() {
  if (!state.configActiveSections) state.configActiveSections = {};
  return state.configActiveSections;
}

function configActiveSectionKey(detail) {
  return detail ? detail.id || "main" : "main";
}

function activeConfigSectionName(detail, sectionEntries) {
  const entries = sectionEntries || Object.entries(configSections(detail));
  const saved = configActiveSections()[configActiveSectionKey(detail)];
  if (saved && entries.some(([name]) => name === saved)) return saved;
  return entries[0]?.[0] || "";
}

function selectConfigSection(button) {
  const detail = state.currentConfigDetail;
  const sectionName = button.dataset.sectionName || "";
  if (!detail || !sectionName || button.disabled) return;
  const previous = pageRoot().querySelector("[data-config-section-tab].active");
  configActiveSections()[configActiveSectionKey(detail)] = sectionName;
  applyConfigSectionTabs(sectionName);
  if (previous && previous !== button && atelierMotionEnabled()) {
    const forward = previous.compareDocumentPosition(button) & Node.DOCUMENT_POSITION_FOLLOWING;
    const section = $(button.getAttribute("aria-controls"));
    animateSelectionGlide(previous, button);
    if (section) {
      const headingOffset = forward ? "translateX(8px)" : "translateX(-8px)";
      for (const panel of section.children) {
        animateConfigEntry(panel, panel.classList.contains("config-section-head") ? headingOffset : "none");
      }
    }
  }
}

function applyConfigSectionTabs(activeName) {
  const detail = state.currentConfigDetail;
  if (!detail) return;
  const sections = Array.from(pageRoot().querySelectorAll("[data-config-section]"));
  const tabs = Array.from(pageRoot().querySelectorAll("[data-config-section-tab]"));
  const availableTabs = tabs.filter(tab => tab.dataset.configSectionAvailable !== "false");
  const searchActive = configSearchHasQuery(configFieldSearchValue(detail));
  let nextActive = activeName && availableTabs.some(tab => tab.dataset.sectionName === activeName)
    ? activeName
    : availableTabs[0]?.dataset.sectionName || tabs[0]?.dataset.sectionName || "";
  if (nextActive && !searchActive) configActiveSections()[configActiveSectionKey(detail)] = nextActive;
  sections.forEach(section => {
    const available = section.dataset.configSectionAvailable !== "false";
    section.hidden = !available || section.dataset.sectionName !== nextActive;
  });
  tabs.forEach(tab => {
    const available = tab.dataset.configSectionAvailable !== "false";
    const active = available && tab.dataset.sectionName === nextActive;
    tab.classList.toggle("active", active);
    tab.disabled = !available;
    tab.setAttribute("aria-selected", active ? "true" : "false");
  });
  const title = $("configActiveSectionTitle");
  if (title) title.textContent = nextActive || "常规";
}

function updateConfigTabState(detail) {
  if (!detail) return;
  const fields = detail.schema.fields || [];
  const wrappers = new Map(Array.from(pageRoot().querySelectorAll("[data-config-field-path]"), node => [node.dataset.configFieldPath, node]));
  let totalChanged = 0;
  pageRoot().querySelectorAll("[data-config-section-tab]").forEach(tab => {
    const sectionName = tab.dataset.sectionName || "常规";
    const sectionFields = fields.filter(field => (field.section || "常规") === sectionName);
    const stats = configSectionSearchStats(detail, sectionName);
    const changes = sectionFields.filter(field => {
      const changed = configFieldChanged(detail, field);
      wrappers.get(field.path)?.classList.toggle("is-field-dirty", changed);
      return changed;
    });
    const changedCount = changes.length;
    totalChanged += changedCount;
    const changed = changedCount > 0;
    const restartChanged = changes.some(field => field.restartRequired);

    tab.classList.toggle("changed", changed);
    tab.classList.toggle("restart-changed", restartChanged);

    const stateNode = tab.querySelector("[data-config-tab-state]");
    if (stateNode) {
      const countText = stats.hasQuery ? `${stats.visible}/${stats.total}` : `${stats.total}`;
      if (changed) {
        stateNode.textContent = restartChanged ? `⚠️ ${countText} · ${changedCount}` : `✏️ ${countText} · ${changedCount}`;
      } else {
        stateNode.textContent = stats.hasQuery ? `${stats.visible}/${stats.total} 项` : `${stats.total} 项`;
      }
    }
  });
  const status = $("configActionStatus");
  if (status) status.textContent = totalChanged ? `已修改 ${totalChanged} 项` : "待重启插件";
}

function refreshConfigSectionAvailability(detail) {
  const sections = Array.from(pageRoot().querySelectorAll("[data-config-section]"));
  let hasAvailableSection = false;
  sections.forEach(section => {
    const wrappers = Array.from(section.querySelectorAll("[data-config-field-path]"));
    const available = wrappers.length === 0 || wrappers.some(item => !item.hidden);
    if (available) hasAvailableSection = true;
    section.dataset.configSectionAvailable = available ? "true" : "false";
    const sectionName = section.dataset.sectionName || "";
    const tab = Array.from(pageRoot().querySelectorAll("[data-config-section-tab]"))
      .find(item => item.dataset.sectionName === sectionName);
    if (tab) {
      tab.dataset.configSectionAvailable = available ? "true" : "false";
    }
  });
  const empty = $("configFieldSearchEmpty");
  if (empty) empty.hidden = hasAvailableSection || !configSearchHasQuery(configFieldSearchValue(detail));
  updateConfigTabState(detail);
  applyConfigSectionTabs(configActiveSections()[configActiveSectionKey(detail)]);
}

function configShouldShowRestart(detail) {
  if (!detail || !detail.pluginId) return false;
  return !!state.pendingConfigRestarts[detail.pluginId] || configRestartChanged(detail);
}

function updateConfigActionBar(detail, isDirty) {
  const bar = $("configActionBar");
  if (!bar || !detail) return;
  const restartVisible = configShouldShowRestart(detail);

  const saveButton = $("actionBarSaveButton");
  if (saveButton) {
    saveButton.hidden = !isDirty;
    saveButton.disabled = !isDirty;
  }

  const resetButton = $("resetAllConfigButton");
  if (resetButton) {
    resetButton.hidden = !isDirty;
    resetButton.disabled = !isDirty;
  }

  const restartButton = $("actionBarRestartPlugin");
  if (restartButton) restartButton.hidden = !restartVisible;

  bar.hidden = !(isDirty || restartVisible);
}

function wireConfigChanges(detail) {
  const refresh = () => updateConfigDirtyState(detail);
  pageRoot().querySelectorAll("[data-config-path]").forEach(node => {
    node.addEventListener("input", refresh);
    node.addEventListener("change", refresh);
  });
}

function applyConfigFieldVisibility(detail) {
  const fields = detail.schema.fields || [];
  fields.forEach(field => {
    const wrapper = configFieldWrapperFor(field.path);
    if (!wrapper) return;
    const baseVisible = configFieldBaseVisible(field);
    const searchVisible = wrapper.dataset.configFieldSearchMatch !== "false";
    wrapper.dataset.configFieldBaseVisible = baseVisible ? "true" : "false";
    wrapper.hidden = !baseVisible || !searchVisible;
  });
  refreshConfigAdvancedVisibility();
  refreshConfigSectionAvailability(detail);
}

function configFieldBaseVisible(field) {
  const rule = field.visibleWhen;
  if (!rule || !rule.path) return true;
  const values = Array.isArray(rule.values) ? rule.values.map(String) : [];
  const current = currentConfigValueForPath(rule.path);
  return values.length > 0 ? values.includes(current) : !!current;
}

function refreshConfigAdvancedVisibility() {
  pageRoot().querySelectorAll("[data-config-advanced]").forEach(details => {
    const fields = Array.from(details.querySelectorAll("[data-config-field-path]"));
    const visible = fields.some(field => !field.hidden);
    details.hidden = !visible;
    if (visible && configSearchHasQuery(configFieldSearchValue())) details.open = true;
  });
}

function configFieldWrapperFor(path) {
  return pageRoot().querySelector(`[data-config-field-path="${CSS.escape(path)}"]`);
}

function currentConfigValueForPath(path) {
  const input = configInputFor({ path });
  if (!input) return "";
  if (input.type === "checkbox") return input.checked ? "true" : "false";
  return String(input.value || "");
}

async function saveCurrentConfig(options = {}) {
  const detail = state.currentConfigDetail;
  if (!detail) throw new Error("请选择配置文件");
  const values = {};
  detail.schema.fields.forEach(field => values[field.path] = collectConfigField(field));
  const result = await api(`/configs/${encodeURIComponent(detail.id)}`, { method: "PUT", body: JSON.stringify({ values }) });
  if (result.restartRequired && result.pluginId) state.pendingConfigRestarts[result.pluginId] = true;
  invalidate("configs", "dashboard", "system", "publishers");
  state.selectedConfigId = detail.id;
  if (!options.skipReload) await loadConfigs(true);
  if (!options.silent) notify(result.message || "配置已保存", false);
  return result;
}

async function restartCurrentConfigPlugin() {
  const detail = state.currentConfigDetail;
  const pluginId = detail && detail.pluginId;
  if (!pluginId) throw new Error("当前配置不属于插件");
  if (configRestartChanged(detail)) {
    await saveCurrentConfig({ silent: true, skipReload: true });
  }
  const result = await api(`/plugins/${encodeURIComponent(pluginId)}/reload`, { method: "POST" });
  delete state.pendingConfigRestarts[pluginId];
  invalidate("plugins", "dashboard", "platformLogins", "configs");
  state.selectedConfigId = detail.id;
  await loadConfigs(true);
  notify(result.message || "插件已重启", false);
}

async function resetAllConfig() {
  const detail = state.currentConfigDetail;
  if (!detail) throw new Error("请选择配置文件");
  await loadConfigs(true);
  notify("已重置所有修改", false);
}

async function loadConfigSecret(button) {
  const path = button.dataset.path;
  const input = configInputFor({ path });
  if (!input) throw new Error("未找到密钥输入框");
  if (input.dataset.secretLoaded !== "true" && input.dataset.secretHasValue === "true" && !input.value) {
    const detail = state.currentConfigDetail;
    if (!detail) throw new Error("请选择配置文件");
    const response = await api(`/configs/${encodeURIComponent(detail.id)}/secrets/${encodeURIComponent(path)}`);
    const value = displayConfigValue(response.value);
    input.value = value;
    input.dataset.secretOriginal = value;
    input.dataset.secretLoaded = "true";
    input.type = "password";
    showConfigSecretEditor(input);
    updateConfigDirtyState(detail);
  }
  showConfigSecretEditor(input);
  input.focus();
}

async function toggleConfigSecret(button) {
  const path = button.dataset.path;
  const input = configInputFor({ path });
  if (!input) throw new Error("未找到密钥输入框");
  if (input.type === "hidden") await loadConfigSecret(button);
  if (button.dataset.revealed === "true") {
    input.type = "password";
    button.dataset.revealed = "false";
    button.setAttribute("aria-pressed", "false");
    button.title = "查看真实值";
    return;
  }
  input.type = "text";
  button.dataset.revealed = "true";
  button.setAttribute("aria-pressed", "true");
  button.title = "隐藏真实值";
}

function layoutPickerHtml(field, id, select) {
  const scenes = Object.entries(layoutPreviewScenes).map(([key, name]) =>
    `<button type="button" class="secondary compact" data-layout-scene="${key}" aria-pressed="${key === "video"}">${name}</button>`
  ).join("");
  const toolbar = `<div class="layout-picker-tools">
    <div role="group" aria-label="预览场景" class="layout-scenes">${scenes}</div>
    ${select}
  </div>`;
  return configCompositeFieldHtml(field, id, toolbar,
    `<div class="layout-choices" role="group" aria-label="布局效果预览"></div>`, "layout-picker");
}

function bindLayoutPicker() {
  const picker = pageRoot().querySelector(".layout-picker");
  if (!picker) return;
  const select = picker.querySelector("select[data-config-path]");
  const choices = picker.querySelector(".layout-choices");
  const scenes = picker.querySelectorAll("[data-layout-scene]");
  function syncSelection() {
    choices.querySelectorAll("[data-layout-index]").forEach(button => {
      button.setAttribute("aria-pressed", String(Number(button.dataset.layoutIndex) === select.selectedIndex));
    });
  }
  function showScene(scene) {
    scenes.forEach(button => button.setAttribute("aria-pressed", String(button.dataset.layoutScene === scene)));
    choices.innerHTML = Array.from(select.options, (option, index) => {
      const title = `${option.label} · ${layoutPreviewScenes[scene]}预览`;
      const src = layoutPreviewUrl(option.value, scene);
      return `<div class="layout-choice">
        <button type="button" class="secondary layout-choice-select" data-layout-index="${index}"${select.disabled ? " disabled" : ""}>
          <span class="layout-sample" aria-hidden="true">
            ${src ? `<img loading="lazy" decoding="async" src="${src}" alt="">` : ""}
            <span${src ? " hidden" : ""}>暂无样图</span>
          </span>
          <span class="layout-choice-label">${esc(option.label)}</span>
        </button>
        ${src ? `<button type="button" class="ghost compact layout-zoom" aria-label="放大${attr(title)}" data-layout-title="${attr(title)}">放大</button>` : ""}
      </div>`;
    }).join("");
    syncSelection();
  }
  choices.addEventListener("error", event => {
    const image = event.target;
    if (!image.matches(".layout-sample img")) return;
    image.hidden = true;
    image.nextElementSibling.hidden = false;
    image.closest(".layout-choice").querySelector(".layout-zoom").hidden = true;
  }, true);
  choices.addEventListener("click", event => {
    const button = event.target.closest("button");
    if (!button) return;
    const title = button.dataset.layoutTitle;
    if (title) {
      const image = button.closest(".layout-choice").querySelector("img");
      openModal(title, `<div class="image-preview"><img src="${attr(image.src)}" alt="${attr(title)}"></div>`, null,
        { size: "image", hideFooter: true, initialFocus: "#modalClose", returnFocus: button });
      return;
    }
    const index = Number(button.dataset.layoutIndex);
    if (select.disabled || select.selectedIndex === index) return;
    select.selectedIndex = index;
    select.dispatchEvent(new Event("change", { bubbles: true }));
  });
  select.addEventListener("input", syncSelection);
  select.addEventListener("change", syncSelection);
  scenes.forEach(button => button.addEventListener("click", () => showScene(button.dataset.layoutScene)));
  showScene("video");
}

function configFieldHtml(detail, field) {
  if (field.component === "MESSAGE_TEMPLATES") return templateSetHtml(detail, field);
  if (field.component === "DYNAMIC_REPLIES") return dynamicRepliesHtml(detail, field);
  if (field.component === "HIDDEN") return hiddenConfigFieldHtml(detail, field);
  if (field.component === "SHORT_URL_HOST_LIST") return shortUrlHostListHtml(detail, field);
  if (field.component === "MESSAGE_TEMPLATE_EDITOR") return messageTemplateFieldHtml(detail, field);
  if (field.component === "MESSAGE_ROUTING_POLICY_TABLE") return messageRoutingPlatformPoliciesFieldHtml(detail, field);
  if (field.component === "DRAW_PLATFORM_LAYOUTS") return drawPlatformLayoutsFieldHtml(detail, field);
  if (field.component === "ONEBOT_CONNECTION_TABLE") return oneBotConnectionsFieldHtml(detail, field);
  if (field.component === "COMMAND_PERMISSION_TABLE") return commandPermissionsFieldHtml(detail, field);
  if (field.component === "NOTIFICATION_TARGET_TABLE") return notificationTargetsFieldHtml(detail, field);
  if (field.component === "MEDIA_DELIVERY_PROFILES") return mediaDeliveryProfilesFieldHtml(detail, field);
  const raw = detail.values[field.path];
  const value = displayConfigValue(raw);
  const id = `cfg-${field.path}`;
  if (field.component === "TEXT_LIST") {
    return configControlFieldHtml(field, id,
      `<textarea id="${attr(id)}" data-config-path="${attr(field.path)}" rows="3" placeholder="每行一个"${readOnlyInputAttrs(field)}>${esc((Array.isArray(raw) ? raw : []).join("\n"))}</textarea>`,
      "config-textarea-field");
  }
  if (field.type === "BOOLEAN") {
    return configToggleFieldHtml(field, id, raw === true);
  }
  if (field.type === "SELECT") {
    const select = `<select id="${attr(id)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}"${readOnlyDisabledAttrs(field)}>${(field.options || []).map(opt => `<option value="${attr(opt.value)}"${String(raw) === String(opt.value) ? " selected" : ""}>${esc(opt.label)}</option>`).join("")}</select>`;
    if (!detail.pluginId && field.path === "draw.layout") return layoutPickerHtml(field, id, select);
    return configControlFieldHtml(field, id, select);
  }
  if (field.type === "TEXTAREA" || field.type === "JSON") {
    return configControlFieldHtml(
      field,
      id,
      `<textarea id="${attr(id)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}"${readOnlyInputAttrs(field)}>${esc(value)}</textarea>`,
      "config-textarea-field",
    );
  }
  if (field.type === "SECRET") {
    return secretConfigFieldHtml(detail, field);
  }
  const inputType = field.type === "NUMBER" ? "number" : "text";
  const step = field.numberKind === "INTEGER" ? "1" : "any";
  const numberAttrs = field.type === "NUMBER" ? ` step="${step}"${field.numberKind === "INTEGER" ? ' inputmode="numeric"' : ""}${field.min !== undefined && field.min !== null ? ` min="${attr(field.min)}"` : ""}${field.max !== undefined && field.max !== null ? ` max="${attr(field.max)}"` : ""}` : "";
  return configControlFieldHtml(
    field,
    id,
    `<input id="${attr(id)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" type="${inputType}"${numberAttrs}${readOnlyInputAttrs(field)} value="${attr(value)}">`,
  );
}

function normalizeDrawPlatformLayouts(raw) {
  const result = {};
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return result;
  Object.entries(raw)
    .map(([rawKey, rawVal]) => [String(rawKey || "").trim().toLowerCase(), String(rawVal || "").trim()])
    .filter(([key, val]) => key && val && val.toUpperCase() !== "INHERIT")
    .sort(([a], [b]) => a.localeCompare(b))
    .forEach(([key, val]) => { result[key] = val; });
  return result;
}

function mergeDrawLayoutPluginRows(plugins, configuredLayouts) {
  const byPlatform = new Map();
  (plugins || []).forEach(plugin => {
    const platformId = String(plugin?.platformId || "").trim().toLowerCase();
    if (!platformId) return;
    if (!byPlatform.has(platformId)) {
      byPlatform.set(platformId, {
        platformId,
        pluginId: plugin.pluginId || platformId,
        pluginName: plugin.pluginName || platformId,
        pluginState: plugin.pluginState || "ACTIVE",
      });
    }
  });
  Object.keys(configuredLayouts || {}).forEach(rawPlatformId => {
    const platformId = String(rawPlatformId || "").trim().toLowerCase();
    if (!platformId || byPlatform.has(platformId)) return;
    byPlatform.set(platformId, {
      platformId,
      pluginId: platformId,
      pluginName: "未加载插件",
      pluginState: "MISSING",
    });
  });
  return Array.from(byPlatform.values()).sort((a, b) => a.platformId.localeCompare(b.platformId));
}

function drawLayoutOptionName(layoutId, options) {
  const id = String(layoutId || "").trim();
  if (!id) return "";
  const match = (options || []).find(opt => opt.value === id);
  return match?.label || id;
}

function drawPlatformLayoutOptionsHtml(selectedLayout, options, globalLayoutId) {
  const globalName = drawLayoutOptionName(globalLayoutId, options) || globalLayoutId || "默认布局";
  const selected = String(selectedLayout || "").trim();
  const list = [`<option value=""${!selected ? " selected" : ""}>跟随全局设置（${esc(globalName)}）</option>`];
  const seen = new Set();
  (options || []).forEach(opt => {
    seen.add(opt.value);
    list.push(`<option value="${attr(opt.value)}"${opt.value === selected ? " selected" : ""}>${esc(opt.label || opt.value)}</option>`);
  });
  if (selected && !seen.has(selected)) {
    list.push(`<option value="${attr(selected)}" selected>${esc(`${selected}（不可用）`)}</option>`);
  }
  return list.join("");
}

function drawPlatformLayoutsFieldHtml(detail, field) {
  const value = normalizeDrawPlatformLayouts(detail.values[field.path]);
  const options = field.options || [];
  const globalLayout = detail.values["draw.layout"] || "default";
  const rows = mergeDrawLayoutPluginRows(drawLayoutPlugins, value);
  const id = `cfg-${field.path}`;
  const hasOverrides = Object.keys(value).length > 0;
  const toolbar = `<div class="draw-platform-layout-toolbar">
    <span class="draw-platform-layout-hint">优先级：发布者 &gt; 来源平台 &gt; 全局</span>
    <button type="button" class="secondary compact" id="resetDrawPlatformLayoutsButton" data-action="reset-draw-platform-layouts"${hasOverrides && !field.readOnly ? "" : " disabled"}>全部跟随全局</button>
  </div>`;
  const body = rows.length
    ? `<div class="draw-platform-layout-list">${rows.map(row => {
        const selected = value[row.platformId] || "";
        const stateText = row.pluginState === "MISSING" ? "未加载" : (row.pluginState && row.pluginState !== "ACTIVE" ? row.pluginState : "");
        return `<div class="draw-platform-layout-row${selected ? " is-overridden" : ""}" data-draw-platform-row="${attr(row.platformId)}">
          <div class="draw-platform-layout-meta">
            ${platformTag(row.platformId, row.platformId)}
            <span class="draw-platform-layout-name" title="${attr(`${row.pluginName} (${row.pluginId})`)}">${esc(row.pluginName)}</span>
            ${stateText ? `<span class="draw-platform-layout-state">${esc(stateText)}</span>` : ""}
          </div>
          <div class="layout-preview-control">
            <select class="draw-platform-layout-select" data-draw-platform-layout="${attr(row.platformId)}" aria-label="${attr(`${row.pluginName} 绘图布局`)}"${readOnlyDisabledAttrs(field)}>
              ${drawPlatformLayoutOptionsHtml(selected, options, globalLayout)}
            </select>
            <button type="button" class="secondary compact" data-preview-toggle aria-expanded="false">预览</button>
            <div data-preview-panel hidden></div>
          </div>
        </div>`;
      }).join("")}</div>`
    : `<div class="draw-platform-layout-empty">暂无可设置布局的来源平台</div>`;
  return configCompositeFieldHtml(field, id, toolbar, `
    <input id="${attr(id)}" type="hidden" data-config-path="${attr(field.path)}" data-config-type="JSON" value="${attr(JSON.stringify(value))}">
    ${body}`, "draw-platform-layouts-field");
}

function syncDrawPlatformLayoutsEditor() {
  const input = root.querySelector('[data-config-path="draw.platformLayouts"]');
  if (!input) return;
  const next = {};
  root.querySelectorAll("[data-draw-platform-layout]").forEach(select => {
    const platformId = String(select.dataset.drawPlatformLayout || "").trim().toLowerCase();
    const layout = String(select.value || "").trim();
    if (platformId && layout) next[platformId] = layout;
    select.closest(".draw-platform-layout-row")?.classList.toggle("is-overridden", Boolean(layout));
  });
  const normalized = normalizeDrawPlatformLayouts(next);
  input.value = JSON.stringify(normalized);
  const resetBtn = root.querySelector("#resetDrawPlatformLayoutsButton");
  if (resetBtn) resetBtn.disabled = !root.querySelector("[data-draw-platform-layout]:enabled") || !Object.keys(normalized).length;
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

function bindDrawPlatformLayoutsEditor(detail) {
  const selects = root.querySelectorAll("[data-draw-platform-layout]");
  if (!selects.length) return;
  const field = detail?.schema?.fields?.find(item => item.path === "draw.platformLayouts");
  const options = field?.options || [];
  const globalSelect = root.querySelector('[data-config-path="draw.layout"]');
  const globalLayout = () => globalSelect?.value || detail.values["draw.layout"] || "default";
  const previews = Array.from(selects, select => {
    select.addEventListener("change", syncDrawPlatformLayoutsEditor);
    return bindLayoutPreview(select, globalLayout);
  });
  const syncGlobalInheritLabels = () => {
    const name = drawLayoutOptionName(globalLayout(), options);
    selects.forEach((select, index) => {
      select.options[0].textContent = `跟随全局设置（${name}）`;
      if (!select.value) previews[index]();
    });
  };
  globalSelect?.addEventListener("input", syncGlobalInheritLabels);
  globalSelect?.addEventListener("change", syncGlobalInheritLabels);
}

function dynamicRepliesHtml(detail, field) {
  const value = detail.values[field.path] || {};
  const id = `cfg-${field.path}`;
  return configCompositeFieldHtml(field, "cfg-dynamic-replies", "", `
    <input id="${attr(id)}" type="hidden" data-config-path="${attr(field.path)}" data-config-type="JSON" value="${attr(JSON.stringify(value))}">
    <div class="form-grid">
      <div class="field"><label for="dynamicReplyTextTriggers">原文触发词</label><textarea id="dynamicReplyTextTriggers" data-dynamic-reply="textTriggers" rows="3" placeholder="每行一个">${esc((value.textTriggers || []).join("\n"))}</textarea></div>
      <div class="field"><label for="dynamicReplyImageTriggers">原图触发词</label><textarea id="dynamicReplyImageTriggers" data-dynamic-reply="imageTriggers" rows="3" placeholder="每行一个">${esc((value.imageTriggers || []).join("\n"))}</textarea></div>
      <div class="field"><label for="dynamicReplyTextTemplate">原文模板</label><textarea id="dynamicReplyTextTemplate" data-dynamic-reply="textTemplate" rows="3" placeholder="{content}">${esc(value.textTemplate ?? "{content}")}</textarea></div>
      <div class="field"><label for="dynamicReplyImageTemplate">原图模板</label><textarea id="dynamicReplyImageTemplate" data-dynamic-reply="imageTemplate" rows="3" placeholder="{images}">${esc(value.imageTemplate ?? "{images}")}</textarea></div>
      <div class="field full"><div class="config-field-title"><strong>按来源平台覆盖</strong><button type="button" class="secondary compact" data-action="add-dynamic-reply-platform">添加平台模板</button></div><div data-dynamic-reply-platforms>${(value.platforms || []).map(dynamicReplyPlatformRowHtml).join("")}</div></div>
    </div>`, "message-template-field");
}

function dynamicReplyPlatformRowHtml(value) {
  return `<div class="form-grid dynamic-reply-platform" data-dynamic-reply-platform>
    <div class="field full"><div class="field-head">
      <input data-dynamic-platform="platformId" value="${attr(value.platformId || "")}" placeholder="来源平台 ID，例如 bilibili" aria-label="来源平台 ID">
      <button type="button" class="danger compact icon-button" data-action="delete-dynamic-reply-platform" title="删除平台模板" aria-label="删除平台模板">×</button>
    </div></div>
    <div class="field"><textarea data-dynamic-platform="textTemplate" rows="2" placeholder="留空继承原文模板" aria-label="平台原文模板">${esc(value.textTemplate || "")}</textarea></div>
    <div class="field"><textarea data-dynamic-platform="imageTemplate" rows="2" placeholder="留空继承原图模板" aria-label="平台原图模板">${esc(value.imageTemplate || "")}</textarea></div>
  </div>`;
}

function readDynamicRepliesEditor() {
  const input = root.querySelector('[data-config-path="dynamicReplies"]');
  const value = JSON.parse(input?.value || "{}");
  const lines = key => (root.querySelector(`[data-dynamic-reply="${key}"]`)?.value || "").split(/\r?\n/).map(item => item.trim()).filter(Boolean);
  value.textTriggers = lines("textTriggers");
  value.imageTriggers = lines("imageTriggers");
  value.textTemplate = root.querySelector('[data-dynamic-reply="textTemplate"]')?.value || "";
  value.imageTemplate = root.querySelector('[data-dynamic-reply="imageTemplate"]')?.value || "";
  value.platforms = Array.from(root.querySelectorAll("[data-dynamic-reply-platform]")).map(row => ({
    platformId: row.querySelector('[data-dynamic-platform="platformId"]')?.value.trim() || "",
    textTemplate: row.querySelector('[data-dynamic-platform="textTemplate"]')?.value || "",
    imageTemplate: row.querySelector('[data-dynamic-platform="imageTemplate"]')?.value || "",
  }));
  return value;
}

function syncDynamicRepliesEditor() {
  const input = root.querySelector('[data-config-path="dynamicReplies"]');
  if (!input) return;
  input.value = JSON.stringify(readDynamicRepliesEditor());
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

function bindDynamicRepliesEditor() {
  root.querySelectorAll("[data-dynamic-reply]").forEach(node => node.addEventListener("input", syncDynamicRepliesEditor));
  bindDynamicReplyPlatformRows();
}

function bindDynamicReplyPlatformRows() {
  root.querySelectorAll("[data-dynamic-platform]").forEach(node => {
    if (node.dataset.bound === "true") return;
    node.dataset.bound = "true";
    node.addEventListener("input", syncDynamicRepliesEditor);
  });
}

function templateSetHtml(detail, field) {
  const filtersHtml = `<div class="template-set-toolbar">
    <select id="templateSetPlatform" aria-label="来源平台"><option value="">全部平台</option></select>
    <select id="templateSetPurpose" aria-label="用途"><option value="">全部用途</option></select>
  </div>`;
  return configCompositeFieldHtml(field, "cfg-template-set", filtersHtml, `
    <input id="cfg-template-set" type="hidden" data-config-path="templates" data-config-type="JSON" value="${attr(JSON.stringify(detail.values.templates || {}))}">
    <div id="templateSetRows"></div>`, "message-template-field");
}

function readTemplateSet() {
  try {
    const parsed = JSON.parse(root.querySelector("#cfg-template-set")?.value || "{}");
    return parsed && typeof parsed === "object" ? parsed : {};
  } catch {
    return {};
  }
}

function normalizeTemplateId(value) {
  return String(value || "").trim().toLowerCase();
}

function commonTemplateSlots() {
  return templateCatalog?.commonSlots || [];
}

function templateCatalogPlatforms() {
  const byId = new Map();
  (templateCatalog?.platforms || []).forEach(item => {
    const id = normalizeTemplateId(item?.id ?? item);
    if (!id || byId.has(id)) return;
    byId.set(id, {
      id,
      name: typeof item === "object" && item?.name ? item.name : id,
      loaded: typeof item === "object" ? item.loaded !== false : true,
    });
  });
  (readTemplateSet().platforms || []).forEach(item => {
    const id = normalizeTemplateId(item?.platformId);
    if (!id || byId.has(id)) return;
    byId.set(id, { id, name: id, loaded: false });
  });
  return [...byId.values()].sort((a, b) => a.id.localeCompare(b.id));
}

function templateCatalogSlots() {
  return Array.isArray(templateCatalog?.slots) ? templateCatalog.slots : [];
}

function findTemplateSlot(platformId, purpose, type) {
  const pid = normalizeTemplateId(platformId);
  const purp = normalizeTemplateId(purpose);
  const typ = normalizeTemplateId(type);
  const slots = pid ? templateCatalogSlots() : commonTemplateSlots();
  return slots.find(slot =>
    normalizeTemplateId(slot.platformId) === pid &&
    normalizeTemplateId(slot.purpose) === purp &&
    normalizeTemplateId(slot.type) === typ
  ) || null;
}

function readPlatformTemplateValue(templates, platformId, purpose, type) {
  const pid = normalizeTemplateId(platformId);
  const purp = normalizeTemplateId(purpose);
  const typ = normalizeTemplateId(type);
  const platform = (templates.platforms || []).find(item => normalizeTemplateId(item?.platformId) === pid);
  const source = pid ? platform?.templates : templates.defaults;
  if (!source) return "";
  const purposeEntry = Object.entries(source).find(([key]) => normalizeTemplateId(key) === purp);
  if (!purposeEntry || !purposeEntry[1] || typeof purposeEntry[1] !== "object") return "";
  const typeEntry = Object.entries(purposeEntry[1]).find(([key]) => normalizeTemplateId(key) === typ);
  const value = typeEntry ? String(typeEntry[1] || "") : "";
  return value.trim() ? value : "";
}

function countPlatformCustomTemplates(templates, platformId) {
  const pid = normalizeTemplateId(platformId);
  const platform = (templates.platforms || []).find(item => normalizeTemplateId(item?.platformId) === pid);
  if (!platform?.templates || typeof platform.templates !== "object") return 0;
  let count = 0;
  Object.values(platform.templates).forEach(types => {
    if (!types || typeof types !== "object") return;
    Object.values(types).forEach(val => {
      if (typeof val === "string" && val.trim()) count += 1;
    });
  });
  return count;
}

function writePlatformTemplateValue(templates, platformId, purpose, type, value, restore = false) {
  const pid = normalizeTemplateId(platformId);
  const purp = normalizeTemplateId(purpose);
  const typ = normalizeTemplateId(type);
  if (!purp || !typ) return templates;
  const clear = restore || !String(value || "").trim();
  let source;
  if (pid) {
    templates.platforms ??= [];
    let platform = templates.platforms.find(item => normalizeTemplateId(item?.platformId) === pid);
    if (!platform) {
      if (clear) return templates;
      platform = { platformId: pid, templates: {} };
      templates.platforms.push(platform);
    }
    source = platform.templates ??= {};
  } else {
    source = templates.defaults ??= {};
  }
  const purposeKey = Object.keys(source).find(key => normalizeTemplateId(key) === purp) || purp;
  const types = source[purposeKey] ??= {};
  const typeKey = Object.keys(types).find(key => normalizeTemplateId(key) === typ) || typ;
  if (clear) {
    delete types[typeKey];
    if (!Object.keys(types).length) delete source[purposeKey];
    if (!Object.keys(source).length) {
      if (pid) templates.platforms = templates.platforms.filter(item => item.templates !== source);
      else delete templates.defaults;
    }
  } else {
    types[typeKey] = value;
  }
  return templates;
}

function effectiveTemplate(templates, slot) {
  const { platformId, purpose, type } = slot;
  const custom = readPlatformTemplateValue(templates, platformId, purpose, type);
  if (custom) return { value: custom, source: "已自定义" };
  const common = readPlatformTemplateValue(templates, "", purpose, type);
  if (common) return { value: common, source: "通用模板" };
  if (purpose === "manual_query" && !slot.pluginDeclared) {
    const subscription = findTemplateSlot(platformId, "subscription", type) ||
      { platformId, purpose: "subscription", type, defaultTemplate: slot.defaultTemplate };
    return { value: effectiveTemplate(templates, subscription).value, source: "跟随订阅" };
  }
  return { value: slot.defaultTemplate || "", source: slot.pluginDeclared ? "插件默认" : "内置默认" };
}

function renderTemplateSetPlatformOptions() {
  const select = root.querySelector("#templateSetPlatform");
  if (!select) return;
  const previous = normalizeTemplateId(select.value);
  const templates = readTemplateSet();
  const platforms = templateCatalogPlatforms();
  select.innerHTML = `<option value="">全部平台</option>` + platforms.map(platform => {
    const customCount = countPlatformCustomTemplates(templates, platform.id);
    const suffix = [
      platform.loaded === false ? "未加载" : "",
      customCount > 0 ? `${customCount} 项已改` : "",
    ].filter(Boolean).join(" · ");
    const caption = suffix ? `${platform.name}（${suffix}）` : platform.name;
    return `<option value="${attr(platform.id)}">${esc(caption)}</option>`;
  }).join("");
  if (previous && platforms.some(item => item.id === previous)) {
    select.value = previous;
  } else {
    select.value = "";
  }
}

function templatePurposeOrderRank(purpose) {
  const order = { subscription: 0, link_parsing: 1, manual_query: 2 };
  return Object.hasOwn(order, purpose) ? order[purpose] : 99;
}

function renderTemplateSetPurposeOptions() {
  const purposeSelect = root.querySelector("#templateSetPurpose");
  if (!purposeSelect) return;
  const selectedPlatform = normalizeTemplateId(root.querySelector("#templateSetPlatform")?.value);
  const previous = normalizeTemplateId(purposeSelect.value);
  const map = new Map();
  [...templateCatalogSlots(), ...commonTemplateSlots()].forEach(slot => {
    if (selectedPlatform && normalizeTemplateId(slot.platformId) !== selectedPlatform) return;
    const id = normalizeTemplateId(slot.purpose);
    if (!id || map.has(id)) return;
    map.set(id, { id, label: slot.purposeLabel || id });
  });
  const purposes = [...map.values()].sort((a, b) => {
    const diff = templatePurposeOrderRank(a.id) - templatePurposeOrderRank(b.id);
    return diff !== 0 ? diff : a.id.localeCompare(b.id);
  });
  purposeSelect.innerHTML = `<option value="">全部用途</option>` + purposes.map(item =>
    `<option value="${attr(item.id)}">${esc(item.label)}</option>`
  ).join("");
  if (previous && purposes.some(item => item.id === previous)) {
    purposeSelect.value = previous;
  } else {
    purposeSelect.value = "";
  }
}

function templateSetHeaderHtml(showPurpose) {
  return `<div class="template-set-col-head${showPurpose ? "" : " no-purpose"}">
    ${showPurpose ? `<span>用途</span>` : ""}
    <span>类型</span>
    <span>模板预览</span>
    <span class="template-set-col-status">状态</span>
    <span class="template-set-col-actions">操作</span>
  </div>`;
}

function templateSetSlotRowHtml(slot, templates, showPurpose) {
  const customValue = readPlatformTemplateValue(templates, slot.platformId, slot.purpose, slot.type);
  const { value: effective, source } = effectiveTemplate(templates, slot);
  const preview = messageTemplateInlineText(effective, slot);
  const purposeId = normalizeTemplateId(slot.purpose);
  const purposeCell = showPurpose
    ? `<div class="template-set-purpose-cell"><span class="template-set-purpose-badge" data-purpose="${attr(purposeId)}">${esc(slot.purposeLabel || slot.purpose)}</span></div>`
    : "";
  const typeCell = `<div class="template-set-type-cell">
    <span class="template-set-type-name" title="${attr(slot.description || slot.type)}">${esc(slot.label || slot.type)}</span>
    ${slot.loaded === false ? `<span class="template-set-ext-badge is-offline">已停用</span>` : slot.pluginDeclared ? `<span class="template-set-ext-badge">扩展</span>` : ""}
  </div>`;
  const statusCell = `<div class="template-set-status-cell">
    ${customValue
      ? `<span class="template-set-status-badge is-custom">已自定义</span>`
      : `<span class="template-set-status-badge is-default">${esc(source)}</span>`}
  </div>`;
  const actionsCell = `<div class="template-set-actions">
    <button type="button" class="compact" data-action="edit-template-set" data-platform="${attr(slot.platformId)}" data-purpose="${attr(slot.purpose)}" data-type="${attr(slot.type)}">编辑</button>
  </div>`;
  return `<div class="template-set-row${showPurpose ? "" : " no-purpose"}${customValue ? " is-custom" : ""}">
    ${purposeCell}
    ${typeCell}
    <span class="template-set-preview" title="${attr(effective)}">${esc(preview)}</span>
    ${statusCell}
    ${actionsCell}
  </div>`;
}

function renderTemplateSetRows() {
  const container = root.querySelector("#templateSetRows");
  if (!container || !templateCatalog) return;
  const templates = readTemplateSet();
  const selectedPlatform = normalizeTemplateId(root.querySelector("#templateSetPlatform")?.value);
  const selectedPurpose = normalizeTemplateId(root.querySelector("#templateSetPurpose")?.value);
  const slots = templateCatalogSlots().filter(slot =>
    (!selectedPlatform || normalizeTemplateId(slot.platformId) === selectedPlatform) &&
    (!selectedPurpose || normalizeTemplateId(slot.purpose) === selectedPurpose)
  );
  const showPurpose = !selectedPurpose;
  const common = selectedPlatform ? [] : commonTemplateSlots().filter(slot => !selectedPurpose || slot.purpose === selectedPurpose);
  const expanded = root.querySelector("#templateCommon")?.open;
  const commonHtml = common.length ? `<details class="template-set-group template-set-common" id="templateCommon" ${expanded ? "open" : ""}>
    <summary>通用模板<span class="template-set-group-count">各平台可单独覆盖</span></summary>
    ${templateSetHeaderHtml(showPurpose)}
    ${common.map(slot => templateSetSlotRowHtml(slot, templates, showPurpose)).join("")}
  </details>` : "";
  if (!slots.length) {
    container.innerHTML = commonHtml + `<div class="template-set-empty">当前暂无平台模板，请检查插件启用状态。</div>`;
    return;
  }
  const platformMeta = new Map(templateCatalogPlatforms().map(item => [item.id, item]));
  if (selectedPlatform) {
    container.innerHTML = `<section class="template-set-group">
      ${templateSetHeaderHtml(showPurpose)}
      ${slots.map(slot => templateSetSlotRowHtml(slot, templates, showPurpose)).join("")}
    </section>`;
    return;
  }
  const grouped = new Map();
  slots.forEach(slot => {
    const pid = normalizeTemplateId(slot.platformId);
    if (!grouped.has(pid)) grouped.set(pid, []);
    grouped.get(pid).push(slot);
  });
  container.innerHTML = commonHtml + [...grouped.entries()].map(([pid, groupSlots]) => {
    const meta = platformMeta.get(pid) || { id: pid, name: pid, loaded: false };
    const customCount = groupSlots.filter(slot => !!readPlatformTemplateValue(templates, slot.platformId, slot.purpose, slot.type)).length;
    const loadedBadge = meta.loaded === false ? `<span class="template-set-ext-badge is-offline">未加载</span>` : "";
    const countText = customCount > 0 ? `${customCount} 项已自定义 · 共 ${groupSlots.length} 项` : `共 ${groupSlots.length} 项`;
    return `<section class="template-set-group">
      <header class="template-set-group-head">
        <strong>${esc(meta.name)}</strong>${loadedBadge}
        <span class="template-set-group-count">${esc(countText)}</span>
      </header>
      ${templateSetHeaderHtml(showPurpose)}
      ${groupSlots.map(slot => templateSetSlotRowHtml(slot, templates, showPurpose)).join("")}
    </section>`;
  }).join("");
}

async function bindTemplateSet() {
  const platform = root.querySelector("#templateSetPlatform");
  const purpose = root.querySelector("#templateSetPurpose");
  if (!platform) return;
  renderTemplateSetPlatformOptions();
  renderTemplateSetPurposeOptions();
  platform.addEventListener("change", () => {
    renderTemplateSetPurposeOptions();
    renderTemplateSetRows();
  });
  purpose?.addEventListener("change", renderTemplateSetRows);
  renderTemplateSetRows();
}

function updateTemplateSet(platformId, purpose, type, value, restore = false) {
  const templates = readTemplateSet();
  writePlatformTemplateValue(templates, platformId, purpose, type, value, restore);
  const input = root.querySelector("#cfg-template-set");
  input.value = JSON.stringify(templates);
  input.dispatchEvent(new Event("input", { bubbles: true }));
  renderTemplateSetPlatformOptions();
  renderTemplateSetPurposeOptions();
  renderTemplateSetRows();
}

function openTemplateSetEditor(platformId, purpose, type) {
  const slot = findTemplateSlot(platformId, purpose, type);
  if (!slot) return;
  const templates = readTemplateSet();
  const customValue = readPlatformTemplateValue(templates, platformId, purpose, type);
  const isCustom = Boolean(customValue);
  const { value } = effectiveTemplate(templates, slot);
  const meta = templateCatalogPlatforms().find(item => item.id === normalizeTemplateId(platformId));
  const title = `编辑消息模板 · ${meta?.name || platformId || "通用模板"} · ${slot.purposeLabel || purpose} · ${slot.label || type}`;
  openModal(title, messageTemplateEditor.editorHtml({ value, slot }), async () => {
    const next = messageTemplateEditor.editorValue();
    if (!next.trim()) throw new Error("模板不能为空，如需恢复默认请点击「恢复默认」");
    updateTemplateSet(platformId, purpose, type, next, false);
    closeModal();
    notify("模板已更新，请保存配置", false);
  }, {
    size: "wide",
    confirmText: "应用修改",
    extraAction: {
      label: "恢复默认",
      className: "secondary",
      disabled: !isCustom,
      title: isCustom ? "清除当前自定义内容，恢复该模板默认配置" : "当前已是默认模板",
      onClick: () => {
        updateTemplateSet(platformId, purpose, type, "", true);
        closeModal();
        notify("已恢复默认模板，请保存配置", false);
      },
    },
  });
  messageTemplateEditor.bindEditor({ slot });
}

function hiddenConfigFieldHtml(detail, field) {
  const value = displayConfigValue(detail.values[field.path]);
  return `<input id="${attr(configHiddenDomId(field.path))}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" type="hidden" value="${attr(value)}">`;
}

function configHiddenDomId(path) {
  return `cfg-hidden-${String(path || "").replace(/[^a-zA-Z0-9_-]+/g, "-")}`;
}

function configFieldClass(field, extra = "") {
  return ["config-field-card", extra, field.advanced ? "advanced-field" : "", field.readOnly ? "readonly-field" : ""].filter(Boolean).join(" ");
}

function configFieldTitleHtml(field, id) {
  return `<div class="config-field-title"><label for="${attr(id)}">${configFieldLabelHtml(field)}</label>${configFieldHelpButtonHtml(field)}</div>`;
}

function configFieldMetaHtml(field, id, options = {}) {
  const title = id
    ? `<label for="${attr(id)}">${configFieldLabelHtml(field)}</label>`
    : `<span>${configFieldLabelHtml(field)}</span>`;
  const summary = configFieldSummary(field);
  return `<div class="config-field-meta">
    <div class="config-field-title">${title}${configFieldHelpButtonHtml(field)}
      <span class="atelier-only config-field-change">已修改${field.restartRequired ? " · 需重启" : ""}</span>
      ${canUndoField(field) ? `<button type="button" class="atelier-only secondary compact config-field-undo" data-action="undo-config-field" data-path="${attr(field.path)}" aria-label="撤销${attr(field.label)}的修改">撤销</button>` : ""}
    </div>
    ${summary && options.summary !== false ? `<p class="config-field-summary">${esc(summary)}</p>` : ""}
  </div>`;
}

function canUndoField(field) {
  return !field.readOnly && !field.component && ["TEXT", "NUMBER", "SELECT", "TEXTAREA", "BOOLEAN", "SECRET"].includes(field.type);
}

function configControlFieldHtml(field, id, controlHtml, extra = "") {
  return `<div class="${configFieldClass(field, extra)}" data-config-field-path="${attr(field.path)}">
    <div class="config-field-main">
      ${configFieldMetaHtml(field, id)}
      <div class="config-field-control">${controlHtml}</div>
    </div>
    ${configFieldDescriptionHtml(field)}
  </div>`;
}

function configToggleFieldHtml(field, id, checked) {
  return `<div class="${configFieldClass(field, "config-toggle-field")}" data-config-field-path="${attr(field.path)}">
    <div class="config-field-main">
      ${configFieldMetaHtml(field, id)}
      <label class="config-switch-control" for="${attr(id)}">
        <input id="${attr(id)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" type="checkbox"${checked ? " checked" : ""}${readOnlyDisabledAttrs(field)}>
        <span class="config-switch-track" aria-hidden="true"><span class="config-switch-thumb"></span></span>
      </label>
    </div>
    ${configFieldDescriptionHtml(field)}
  </div>`;
}

function configCompositeFieldHtml(field, titleId, toolbarHtml, bodyHtml, extra = "", attrsHtml = "") {
  return `<div class="${configFieldClass(field, `config-composite-field ${extra}`)}" data-config-field-path="${attr(field.path)}"${attrsHtml}>
    <div class="config-composite-head">
      ${configFieldMetaHtml(field, titleId)}
      ${toolbarHtml ? `<div class="config-composite-actions">${toolbarHtml}</div>` : ""}
    </div>
    ${configFieldDescriptionHtml(field)}
    <div class="config-composite-body">${bodyHtml}</div>
  </div>`;
}

function parseShortUrlHostList(raw) {
  const seen = new Set();
  return String(raw || "").split(/\r?\n/).map(host => host.trim()).filter(host => {
    const normalized = host.toLocaleLowerCase();
    if (!normalized || seen.has(normalized)) return false;
    seen.add(normalized);
    return true;
  });
}

function serializeShortUrlHostList(hosts) {
  return hosts.map(host => String(host || "").trim()).filter(Boolean).join("\n");
}

function shortUrlHosts() {
  const input = configInputFor({ path: "additionalShortUrlHosts" });
  return parseShortUrlHostList(input?.value || "");
}

function shortUrlHostRows() {
  const inputs = root.querySelectorAll("[data-short-url-host-input]");
  return inputs.length ? Array.from(inputs, input => input.value.trim()) : shortUrlHosts();
}

function shortUrlHostListHtml(detail, field) {
  const hosts = parseShortUrlHostList(detail.values[field.path]);
  const readOnly = readOnlyDisabledAttrs(field);
  return configCompositeFieldHtml(
    field,
    null,
    readOnly ? "" : `<button type="button" class="secondary compact" data-action="add-short-url-host">添加域名</button>`,
    `<input id="${attr(configHiddenDomId(field.path))}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" type="hidden" value="${attr(serializeShortUrlHostList(hosts))}">
      <div class="short-url-host-list" id="shortUrlHostList"></div>
      <div class="short-url-host-empty" id="shortUrlHostListEmpty"${hosts.length ? " hidden" : ""}>尚未添加额外短链域名</div>`,
    "short-url-host-field",
    `data-short-url-host-readonly="${field.readOnly ? "true" : "false"}"`,
  );
}

function renderShortUrlHostList(value = configInputFor({ path: "additionalShortUrlHosts" })?.value || "") {
  renderShortUrlHostRows(parseShortUrlHostList(value));
}

function renderShortUrlHostRows(hosts) {
  const container = root.querySelector("#shortUrlHostList");
  const empty = root.querySelector("#shortUrlHostListEmpty");
  if (!container || !empty) return;
  const readOnly = root.querySelector("[data-config-field-path='additionalShortUrlHosts']")?.dataset.shortUrlHostReadonly === "true";
  container.innerHTML = hosts.map((host, index) => `<div class="short-url-host-row">
    <span class="short-url-host-index">${index + 1}</span>
    <input type="text" value="${attr(host)}" data-short-url-host-input data-index="${index}" aria-label="短链域名 ${index + 1}" placeholder="例如 short.example"${readOnly ? " readonly" : ""}>
    ${readOnly ? "" : `<button type="button" class="danger compact icon-button" data-action="delete-short-url-host" data-index="${index}" aria-label="删除域名 ${index + 1}" title="删除域名">×</button>`}
  </div>`).join("");
  empty.hidden = hosts.length > 0;
  container.querySelectorAll("[data-short-url-host-input]").forEach(input => {
    input.addEventListener("input", () => {
      const next = shortUrlHostRows();
      next[Number(input.dataset.index)] = input.value;
      updateShortUrlHosts(next, false);
    });
    input.addEventListener("keydown", event => {
      if (event.key !== "Enter") return;
      event.preventDefault();
      const index = Number(input.dataset.index);
      const next = shortUrlHostRows();
      next.splice(index + 1, 0, "");
      updateShortUrlHosts(next);
      root.querySelector(`[data-short-url-host-input][data-index="${index + 1}"]`)?.focus();
    });
  });
}

function updateShortUrlHosts(hosts, rerender = true) {
  const input = configInputFor({ path: "additionalShortUrlHosts" });
  if (!input) return;
  input.value = hosts.map(host => String(host || "").trim()).join("\n");
  if (rerender) renderShortUrlHostRows(hosts.map(host => String(host || "").trim()));
  input.dispatchEvent(new Event("input", { bubbles: true }));
}

function configFieldLabelHtml(field, options = {}) {
  const includeRestart = options.includeRestart !== false;
  return `${esc(field.label)}${includeRestart && field.restartRequired ? ` <span class="restart-mark" title="保存后需重启">⚠️</span>` : ""}${readOnlyBadgeHtml(field)}`;
}

function configFieldHelpButtonHtml(field) {
  const summary = configFieldSummary(field);
  const description = configFieldDescription(field);
  if (!summary && !description) return "";
  const target = configDescriptionDomId(field.path);
  return `<button type="button" class="config-field-help" data-action="toggle-config-description" data-target="${attr(target)}" aria-expanded="false" aria-controls="${attr(target)}" title="点击查看详细说明">?</button>`;
}

function configFieldSummary(field) {
  const summary = String(field.summary || "").trim();
  if (summary) return summary;
  const description = configFieldDescription(field);
  if (!description) return "";
  return description.split(/[。！？\n]/).map(item => item.trim()).find(Boolean) || description;
}

function configFieldDescription(field) {
  return String(field.description || "").trim();
}

function configDescriptionDomId(path) {
  return `config-desc-${String(path || "").replace(/[^a-zA-Z0-9_-]+/g, "-")}`;
}

function readOnlyBadgeHtml(field) {
  return field.readOnly ? `<span class="readonly-mark" title="此配置项只能查看，保存时会保留当前值">只读</span>` : "";
}

function readOnlyInputAttrs(field) {
  return field.readOnly ? ` readonly aria-readonly="true"` : "";
}

function readOnlyDisabledAttrs(field) {
  return field.readOnly ? ` disabled aria-readonly="true"` : "";
}

function readOnlyTableNoteHtml(field) {
  return field.readOnly ? `<span class="inline-note readonly-table-note">此配置项为只读，只能查看当前内容。</span>` : "";
}

function secretConfigFieldHtml(detail, field) {
  const hasSecret = !!(detail.secretStates && detail.secretStates[field.path]);
  const value = displayConfigValue(detail.values[field.path]);
  const editorHidden = hasSecret && !value;
  const fetchText = field.readOnly ? "当前已保存密钥，点击后显示但不可编辑。" : "当前已保存密钥，点击后显示并可编辑。";
  const placeholder = field.readOnly ? "未设置" : (hasSecret ? "" : "请输入密钥");
  const id = `cfg-${field.path}`;
  return configControlFieldHtml(
    field,
    id,
    `<div class="config-secret-box" data-secret-field>
      <div class="secret-fetch-panel" data-secret-fetch-panel${editorHidden ? "" : " hidden"}>
        <button type="button" class="secret-fetch-button" data-action="load-config-secret" data-path="${attr(field.path)}">获取密钥</button>
        <span>${esc(fetchText)}</span>
      </div>
      <div class="secret-control" data-secret-editor${editorHidden ? " hidden" : ""}>
        <input id="${attr(id)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-secret-input="true" data-secret-has-value="${hasSecret ? "true" : "false"}" data-secret-loaded="${editorHidden ? "false" : "true"}" type="${editorHidden ? "hidden" : "password"}" value="${attr(value)}" data-secret-original="${attr(value)}" placeholder="${attr(placeholder)}" autocomplete="off"${readOnlyInputAttrs(field)}>
        <button type="button" class="secret-eye" data-action="toggle-config-secret" data-path="${attr(field.path)}" data-revealed="false" aria-pressed="false" title="查看真实值">${secretEyeIconHtml()}</button>
      </div>
    </div>`,
  );
}

function toggleConfigDescription(button) {
  const targetId = button.dataset.target;
  const target = targetId ? pageRoot().querySelector(`#${targetId}`) : null;
  if (!target) return;
  const expanded = target.hidden;
  target.hidden = !expanded;
  button.dataset.expanded = expanded ? "true" : "false";
  button.setAttribute("aria-expanded", expanded ? "true" : "false");
}

function showConfigSecretEditor(input) {
  const field = input.closest("[data-secret-field]");
  if (!field) return;
  const fetchPanel = field.querySelector("[data-secret-fetch-panel]");
  const editor = field.querySelector("[data-secret-editor]");
  if (fetchPanel) fetchPanel.hidden = true;
  if (editor) editor.hidden = false;
  if (input.type === "hidden") input.type = "password";
}

function secretEyeIconHtml() {
  return `<span class="secret-eye-shape" aria-hidden="true"></span><span class="secret-eye-slash" aria-hidden="true"></span>`;
}

function configFieldDescriptionHtml(field) {
  const description = configFieldDescription(field);
  if (!description) return "";
  return `<div id="${attr(configDescriptionDomId(field.path))}" class="config-field-description" hidden>${esc(description)}</div>`;
}

function messageTemplateFieldHtml(detail, field) {
  const value = displayConfigValue(detail.values[field.path]);
  const kind = messageTemplateKind(field);
  const inputId = messageTemplateDomId("cfg-template", field.path);
  const statsId = messageTemplateDomId("messageTemplateStats", field.path);
  const inlineId = messageTemplateDomId("messageTemplateInline", field.path);
  const toolbarHtml = field.readOnly ? "" : `<button type="button" class="compact message-template-edit-button" data-action="edit-message-template" data-path="${attr(field.path)}">编辑</button>`;
  const inlineText = messageTemplateInlineText(value, kind);
  return configCompositeFieldHtml(
    field,
    inputId,
    toolbarHtml,
    `<textarea id="${attr(inputId)}" data-config-path="${attr(field.path)}" data-config-type="${field.type}" hidden>${esc(value)}</textarea>
    <div class="message-template-compact">
      <span id="${attr(statsId)}" class="message-template-stats">${esc(messageTemplateStats(value, kind))}</span>
      <div id="${attr(inlineId)}" class="message-template-inline" title="${attr(inlineText)}">
        ${esc(inlineText)}
      </div>
    </div>`,
    "message-template-field",
  );
}

function messageTemplateInlineText(value, kind) {
  return messageTemplateEditor.messageTemplateInlineText(value, kind);
}

function openMessageTemplateModal(path) {
  const detail = state.currentConfigDetail;
  if (!detail) throw new Error("请选择配置文件");
  const field = (detail.schema.fields || []).find(item => item.path === path);
  if (!field) throw new Error("未找到模板配置项");
  const input = configInputFor(field);
  const value = input ? input.value : displayConfigValue(detail.values[field.path]);
  const kind = messageTemplateKind(field);
  openModal(`编辑${field.label}`, messageTemplateEditor.editorHtml({ value, kind }), async () => {
    const next = messageTemplateEditor.editorValue();
    if (field.required && !next.trim()) throw new Error(`${field.label}不能为空`);
    setMessageTemplateValue(field, next);
    closeModal();
    notify(`${field.label}已更新，请保存配置`, false);
  }, { size: "wide", confirmText: "应用修改" });
  messageTemplateEditor.bindEditor({ kind });
}

function setMessageTemplateValue(field, value) {
  const node = configInputFor(field);
  if (node) node.value = value;
  const kind = messageTemplateKind(field);
  const stats = $(messageTemplateDomId("messageTemplateStats", field.path));
  if (stats) stats.textContent = messageTemplateStats(value, kind);
  const inline = $(messageTemplateDomId("messageTemplateInline", field.path));
  if (inline) {
    const inlineText = messageTemplateInlineText(value, kind);
    inline.textContent = inlineText;
    inline.title = inlineText;
  }
  if (state.currentConfigDetail) {
    updateConfigDirtyState(state.currentConfigDetail);
  }
}

function messageTemplateDomId(prefix, path) {
  return `${prefix}-${String(path || "").replace(/[^a-zA-Z0-9_-]/g, "-")}`;
}

function messageTemplateKind(field) {
  const fromMetadata = field.metadata && field.metadata.templateKind;
  if (fromMetadata) return String(fromMetadata).toUpperCase();
  if (field.path === "templates.liveStarted") return "LIVE_STARTED";
  if (field.path === "templates.liveEnded") return "LIVE_ENDED";
  return "DYNAMIC";
}

function messageTemplateStats(template, kind) {
  return messageTemplateEditor.messageTemplateStats(template, kind);
}

function mediaDeliveryProfilesFieldHtml(detail, field) {
  const profiles = normalizeMediaDeliveryProfiles(detail.values[field.path]);
  const defaultProfileId = mediaDeliveryDefaultProfileId(detail, profiles);
  const profile = mediaDeliveryDefaultProfile(profiles, defaultProfileId);
  const mapping = mediaDeliveryPrimaryMapping(profile);
  const readOnly = !!field.readOnly;
  return configCompositeFieldHtml(
    field,
    "cfg-media-delivery-profiles",
    "",
    `<input id="cfg-media-delivery-profiles" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-config-readonly="${readOnly ? "true" : "false"}" type="hidden" value="${attr(JSON.stringify(profiles))}">
    ${readOnly ? readOnlyTableNoteHtml(field) : `<div class="media-delivery-panel">
        <div class="media-delivery-control">
          <label for="mediaDeliveryType">发送方式</label>
          <select id="mediaDeliveryType">${mediaDeliveryTypeOptionsHtml(profile.type)}</select>
        </div>
        <div class="media-delivery-hint">
          <span id="mediaDeliveryTypeHint" class="inline-note">${esc(mediaDeliveryTypeDescription(profile.type))}</span>
        </div>
        <div class="media-delivery-control" data-media-delivery-local>
          <label for="mediaDeliveryLocalBotRoot">项目文件路径前缀（项目根目录）</label>
          <input id="mediaDeliveryLocalBotRoot" value="${attr(mapping.botRoot)}" placeholder="留空表示直接使用项目生成的本地路径">
        </div>
        <div class="media-delivery-control" data-media-delivery-local>
          <label for="mediaDeliveryLocalClientRoot">OneBot 可访问路径前缀</label>
          <input id="mediaDeliveryLocalClientRoot" value="${attr(mapping.clientRoot)}" placeholder="同机同路径时可以留空">
        </div>
        <div class="media-delivery-control full" data-media-delivery-signed>
          <label for="mediaDeliveryPublicBaseUrl">外部访问地址</label>
          <input id="mediaDeliveryPublicBaseUrl" value="${attr(profile.signedUrl.publicBaseUrl)}" placeholder="例如 http://192.168.1.10:2233">
        </div>
        <div class="media-delivery-control" data-media-delivery-base64>
          <label for="mediaDeliveryBase64MaxMegabytes">Base64 兜底上限（MB）</label>
          <input id="mediaDeliveryBase64MaxMegabytes" type="number" step="any" min="0" value="${attr(profile.base64Fallback.maxMegabytes)}">
        </div>
      </div>`}`,
    "media-delivery-field",
    " data-media-delivery-field",
  );
}

function wireMediaDeliveryField(detail) {
  const root = pageRoot().querySelector("[data-media-delivery-field]");
  if (!root) return;
  const defaultNode = configInputFor({ path: "mediaDelivery.defaultProfileId" });
  const profiles = mediaDeliveryProfiles();
  if (defaultNode && !profiles.some(profile => profile.id === defaultNode.value.trim())) {
    defaultNode.value = profiles[0]?.id || "auto";
  }
  refreshMediaDeliveryUi();
  [
    "mediaDeliveryType",
    "mediaDeliveryLocalBotRoot",
    "mediaDeliveryLocalClientRoot",
    "mediaDeliveryPublicBaseUrl",
    "mediaDeliveryBase64MaxMegabytes",
  ].forEach(id => {
    const node = $(id);
    if (!node) return;
    const refresh = () => updateMediaDeliveryProfilesFromControls(detail);
    node.addEventListener("input", refresh);
    node.addEventListener("change", refresh);
  });
}

function mediaDeliveryProfiles() {
  const node = $("cfg-media-delivery-profiles");
  if (!node || !node.value.trim()) return [normalizeMediaDeliveryProfile({})];
  try {
    return normalizeMediaDeliveryProfiles(JSON.parse(node.value));
  } catch (_) {
    return [normalizeMediaDeliveryProfile({})];
  }
}

function updateMediaDeliveryProfilesFromControls(detail) {
  const node = $("cfg-media-delivery-profiles");
  if (!node || !$("mediaDeliveryType")) return;
  const profiles = mediaDeliveryProfiles();
  const defaultNode = configInputFor({ path: "mediaDelivery.defaultProfileId" });
  const defaultId = mediaDeliveryDefaultProfileIdFromDom(profiles);
  const index = profiles.findIndex(profile => profile.id === defaultId);
  const profileIndex = index >= 0 ? index : 0;
  profiles[profileIndex] = mediaDeliveryProfileFromControls(profiles[profileIndex] || normalizeMediaDeliveryProfile({}));
  node.value = JSON.stringify(profiles);
  if (defaultNode && !defaultNode.value.trim()) defaultNode.value = profiles[profileIndex].id;
  refreshMediaDeliveryUi();
  updateConfigDirtyState(detail);
}

function mediaDeliveryProfileFromControls(current) {
  const type = mediaDeliveryTypeValue();
  const existingMappings = Array.isArray(current.localFile.pathMappings) ? current.localFile.pathMappings : [];
  const botRoot = $("mediaDeliveryLocalBotRoot")?.value.trim() || "";
  const clientRoot = $("mediaDeliveryLocalClientRoot")?.value.trim() || "";
  const explicitMapping = botRoot || clientRoot
    ? [{ botRoot, clientRoot, enabled: true }]
    : [];
  const maxMegabytes = mediaDeliveryNumberValue(
    "mediaDeliveryBase64MaxMegabytes",
    current.base64Fallback.maxMegabytes,
  );
  return Object.assign({}, current, {
    type,
    localFile: Object.assign({}, current.localFile, {
      pathMappings: explicitMapping.concat(existingMappings.slice(1)),
    }),
    signedUrl: Object.assign({}, current.signedUrl, {
      publicBaseUrl: $("mediaDeliveryPublicBaseUrl")?.value.trim() || "",
    }),
    base64Fallback: Object.assign({}, current.base64Fallback, {
      maxMegabytes,
    }),
  });
}

function refreshMediaDeliveryUi() {
  const profiles = mediaDeliveryProfiles();
  const profile = mediaDeliveryDefaultProfile(profiles, mediaDeliveryDefaultProfileIdFromDom(profiles));
  const type = mediaDeliveryTypeValue(profile.type);
  const hint = $("mediaDeliveryTypeHint");
  if (hint) hint.textContent = mediaDeliveryTypeDescription(type);
  pageRoot().querySelectorAll("[data-media-delivery-local]").forEach(item => {
    item.hidden = type !== "LOCAL_FILE";
  });
  pageRoot().querySelectorAll("[data-media-delivery-signed]").forEach(item => {
    item.hidden = type !== "SIGNED_URL";
  });
  pageRoot().querySelectorAll("[data-media-delivery-base64]").forEach(item => {
    item.hidden = !(type === "AUTO" || type === "BASE64");
  });
}

function normalizeMediaDeliveryProfiles(value) {
  const rows = Array.isArray(value) ? value : [];
  const profiles = rows.map(normalizeMediaDeliveryProfile);
  return profiles.length ? profiles : [normalizeMediaDeliveryProfile({})];
}

function normalizeMediaDeliveryProfile(profile) {
  const source = profile || {};
  const type = mediaDeliveryKnownType(source.type || "AUTO");
  const localFile = source.localFile || {};
  const signedUrl = source.signedUrl || {};
  const base64Fallback = source.base64Fallback || {};
  const auto = source.auto || {};
  return Object.assign({}, source, {
    id: String(source.id || "auto").trim() || "auto",
    name: String(source.name || mediaDeliveryTypeLabel(type)).trim() || mediaDeliveryTypeLabel(type),
    type,
    localFile: Object.assign({}, localFile, {
      pathMappings: normalizeMediaDeliveryPathMappings(localFile.pathMappings || source.pathMappings),
    }),
    signedUrl: Object.assign({}, signedUrl, {
      publicBaseUrl: String(signedUrl.publicBaseUrl || source.publicBaseUrl || "").trim(),
      ttlSeconds: mediaDeliveryFiniteNumber(signedUrl.ttlSeconds ?? signedUrl.urlTtlSeconds ?? source.urlTtlSeconds, 1800),
      signingSecret: String(signedUrl.signingSecret || source.signingSecret || ""),
    }),
    base64Fallback: Object.assign({}, base64Fallback, {
      maxMegabytes: mediaDeliveryFiniteNumber(base64Fallback.maxMegabytes, 8.0),
    }),
    auto: Object.assign({}, auto, {
      probeCacheMinutes: mediaDeliveryFiniteNumber(auto.probeCacheMinutes, 30),
      failedProbeCacheMinutes: mediaDeliveryFiniteNumber(auto.failedProbeCacheMinutes, 5),
    }),
  });
}

function normalizeMediaDeliveryPathMappings(value) {
  const rows = Array.isArray(value) ? value : [];
  return rows.map(mapping => ({
    botRoot: String(mapping?.botRoot || "").trim(),
    clientRoot: String(mapping?.clientRoot || "").trim(),
    enabled: mapping?.enabled !== false,
  }));
}

function mediaDeliveryPrimaryMapping(profile) {
  const mappings = normalizeMediaDeliveryPathMappings(profile.localFile?.pathMappings);
  return mappings.find(mapping => mapping.enabled) || mappings[0] || { botRoot: "", clientRoot: "", enabled: true };
}

function mediaDeliveryDefaultProfileId(detail, profiles) {
  const raw = detail.values["mediaDelivery.defaultProfileId"];
  const id = String(raw || "").trim();
  if (profiles.some(profile => profile.id === id)) return id;
  return profiles[0]?.id || "auto";
}

function mediaDeliveryDefaultProfileIdFromDom(profiles) {
  const node = configInputFor({ path: "mediaDelivery.defaultProfileId" });
  const id = String(node?.value || "").trim();
  if (profiles.some(profile => profile.id === id)) return id;
  return profiles[0]?.id || "auto";
}

function mediaDeliveryDefaultProfile(profiles, defaultProfileId) {
  return profiles.find(profile => profile.id === defaultProfileId) || profiles[0] || normalizeMediaDeliveryProfile({});
}

function mediaDeliveryTypeOptionsHtml(selected) {
  const current = mediaDeliveryKnownType(selected);
  return ["AUTO", "LOCAL_FILE", "SIGNED_URL", "BASE64"]
    .map(type => `<option value="${type}"${type === current ? " selected" : ""}>${esc(mediaDeliveryTypeLabel(type))}</option>`)
    .join("");
}

function mediaDeliveryTypeValue(fallback = "AUTO") {
  return mediaDeliveryKnownType($("mediaDeliveryType")?.value || fallback);
}

function mediaDeliveryKnownType(value) {
  const type = String(value || "AUTO").trim().toUpperCase();
  return ["AUTO", "LOCAL_FILE", "SIGNED_URL", "BASE64"].includes(type) ? type : "AUTO";
}

function mediaDeliveryTypeLabel(type) {
  switch (mediaDeliveryKnownType(type)) {
    case "LOCAL_FILE": return "本地路径";
    case "SIGNED_URL": return "外部访问地址";
    case "BASE64": return "Base64（不推荐）";
    default: return "自动";
  }
}

function mediaDeliveryTypeDescription(type) {
  switch (mediaDeliveryKnownType(type)) {
    case "LOCAL_FILE": return "直接把本地文件路径交给Napcat、LLonebot等项目，适合同一台机器部署或文件系统互通。使用Docker可配置路径映射。";
    case "SIGNED_URL": return "这个指的是Napcat、LLonebot等项目访问 本项目 的地址，一般就是你目前访问的这个地址，适合 OneBot 客户端不在同一台机器但能访问本项目地址。";
    case "BASE64": return "把图片编码进消息里，只建议作为最后兜底；大量图片会增加网络、内存和日志压力。";
    default: return "自动按本地路径、签名链接、Base64 的顺序尝试。推荐使用本地路径或外部访问地址。";
  }
}

function mediaDeliveryFiniteNumber(value, fallback) {
  const number = Number(value);
  return Number.isFinite(number) ? number : fallback;
}

function mediaDeliveryNumberValue(id, fallback) {
  const node = $(id);
  return mediaDeliveryFiniteNumber(node?.value, fallback);
}

function oneBotConnectionsFieldHtml(detail, field) {
  const connections = normalizeOneBotConnections(detail.values[field.path]);
  const readOnly = !!field.readOnly;
  const toolbarHtml = readOnly ? "" : `
      <button type="button" data-action="add-onebot-connection">添加连接</button>
      <button type="button" class="secondary" data-action="clear-onebot-connections">清空</button>
    `;
  return configCompositeFieldHtml(
    field,
    "cfg-onebot-connections",
    toolbarHtml,
    `<input id="cfg-onebot-connections" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-config-readonly="${readOnly ? "true" : "false"}" type="hidden" value="${attr(JSON.stringify(connections))}">
    ${readOnly ? readOnlyTableNoteHtml(field) : ""}
    <div id="oneBotConnectionTable">${renderOneBotConnectionTable(connections, readOnly)}</div>
    `,
    "onebot-connection-field",
  );
}

function messageRoutingPlatformPoliciesFieldHtml(detail, field) {
  const policies = normalizeMessageRoutingPlatformPolicies(detail.values[field.path]);
  const readOnly = !!field.readOnly;
  const toolbarHtml = readOnly ? "" : `
      <button type="button" data-action="add-message-routing-policy">添加策略</button>
      <button type="button" class="secondary" data-action="clear-message-routing-policies">清空</button>
    `;
  return configCompositeFieldHtml(
    field,
    "cfg-message-routing-platform-policies",
    toolbarHtml,
    `<input id="cfg-message-routing-platform-policies" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-config-readonly="${readOnly ? "true" : "false"}" type="hidden" value="${attr(JSON.stringify(policies))}">
    ${readOnly ? readOnlyTableNoteHtml(field) : ""}
    <div id="messageRoutingPlatformPolicyTable">${renderMessageRoutingPlatformPolicyTable(policies, readOnly)}</div>
    `,
    "message-routing-policy-field",
  );
}

function messageRoutingPlatformPolicies() {
  const node = $("cfg-message-routing-platform-policies");
  if (!node || !node.value.trim()) return [];
  try {
    return normalizeMessageRoutingPlatformPolicies(JSON.parse(node.value));
  } catch (_) {
    return [];
  }
}

function setMessageRoutingPlatformPolicies(policies) {
  const normalized = dedupeMessageRoutingPlatformPolicies(normalizeMessageRoutingPlatformPolicies(policies));
  const node = $("cfg-message-routing-platform-policies");
  if (node) node.value = JSON.stringify(normalized);
  const table = $("messageRoutingPlatformPolicyTable");
  if (table) table.innerHTML = renderMessageRoutingPlatformPolicyTable(normalized, node?.dataset.configReadonly === "true");
  if (state.currentConfigDetail) {
    updateConfigDirtyState(state.currentConfigDetail);
  }
}

function normalizeMessageRoutingPlatformPolicies(value) {
  const rows = Array.isArray(value) ? value : [];
  return rows.map(normalizeMessageRoutingPlatformPolicy);
}

function normalizeMessageRoutingPlatformPolicy(policy) {
  const source = policy || {};
  const routePolicy = source.policy || {};
  const strategy = String(routePolicy.strategy || "ROUND_ROBIN").trim().toUpperCase();
  return {
    platformId: String(source.platformId || "").trim(),
    policy: {
      strategy: strategy === "PRIMARY_BACKUP" ? "PRIMARY_BACKUP" : "ROUND_ROBIN",
      primaryAccountId: String(routePolicy.primaryAccountId || "").trim(),
      failureCooldownSeconds: Number(routePolicy.failureCooldownSeconds || 60) || 60,
    }
  };
}

function dedupeMessageRoutingPlatformPolicies(policies) {
  const seen = new Map();
  normalizeMessageRoutingPlatformPolicies(policies).forEach(policy => {
    const key = policy.platformId.toLowerCase();
    if (!key) return;
    seen.set(key, policy);
  });
  return Array.from(seen.values());
}

function renderMessageRoutingPlatformPolicyTable(policies, readOnly = false) {
  const rows = normalizeMessageRoutingPlatformPolicies(policies).map((policy, index) => Object.assign({ _index: index }, policy));
  const columns = [
    { title: "平台", render: row => `<span class="primary-line">${esc(row.platformId || "-")}</span>` },
    { title: "策略", render: row => pill(row.policy.strategy) },
    { title: "主账号", render: row => cell(row.policy.primaryAccountId || "留空", row.policy.primaryAccountId ? "优先从该账号发送" : "使用平台第一个可用账号") },
    { title: "冷却", render: row => `<span class="primary-line">${esc(`${Number(row.policy.failureCooldownSeconds || 0)} 秒`)}</span>` },
  ];
  if (!readOnly) {
    columns.push({ title: "操作", render: row => `<div class="row-actions">
      <button type="button" class="secondary compact" data-action="edit-message-routing-policy" data-index="${row._index}">编辑</button>
      <button type="button" class="danger compact" data-action="delete-message-routing-policy" data-index="${row._index}">删除</button>
    </div>` });
  }
  return renderTable(rows, columns);
}

async function openMessageRoutingPlatformPolicyModal(index = null) {
  const editing = Number.isInteger(index) && index >= 0;
  const policies = messageRoutingPlatformPolicies();
  const targetPlatforms = await loadPermissionTargetPlatforms();
  const defaultPolicy = currentMessageRoutingDefaultPolicy();
  const current = editing
    ? normalizeMessageRoutingPlatformPolicy(policies[index] || {})
    : {
      platformId: targetPlatforms[0]?.platformId || "",
      policy: defaultPolicy.policy,
    };
  const platformOptions = targetPlatforms
    .map(platform => ({
      platformId: platform.platformId,
      pluginName: platform.pluginName,
    }))
    .concat([{ platformId: "__manual__", pluginName: "手动输入" }]);
  const selectedPlatformId = platformOptions.some(platform => platform.platformId === current.platformId)
    ? current.platformId
    : "__manual__";
  openModal(editing ? "编辑平台路由策略" : "添加平台路由策略", `
    <div class="form-grid message-routing-policy-modal">
      <div class="field">
        <label>目标平台</label>
        <select id="routePlatform">${platformOptions.map(platform => `<option value="${attr(platform.platformId)}">${esc(commandPermissionPlatformOptionText(platform))}</option>`).join("")}</select>
      </div>
      <div class="field" id="routePlatformManualWrap" hidden>
        <label>平台 ID</label>
        <input id="routePlatformManual" value="${attr(current.platformId)}" placeholder="例如：qq">
      </div>
      <div class="field">
        <label>路由策略</label>
        <select id="routeStrategy">
          <option value="ROUND_ROBIN">轮询</option>
          <option value="PRIMARY_BACKUP">主备</option>
        </select>
      </div>
      <div class="field">
        <label>主 Bot 账号</label>
        <input id="routePrimaryAccountId" value="${attr(current.policy.primaryAccountId)}" placeholder="留空则使用平台第一个可用账号">
      </div>
      <div class="field">
        <label>失败冷却（秒）</label>
        <input id="routeCooldown" type="number" step="1" min="1" inputmode="numeric" value="${attr(current.policy.failureCooldownSeconds || 60)}">
      </div>
      <div class="field full">
        <span class="inline-note">留空主账号时，轮询和主备都会从平台当前第一个可用账号开始。</span>
      </div>
    </div>
  `, async () => {
    const platformId = routingPlatformValue();
    if (!platformId) throw new Error("请填写平台 ID");
    const next = normalizeMessageRoutingPlatformPolicy({
      platformId,
      policy: {
        strategy: $("routeStrategy").value,
        primaryAccountId: $("routePrimaryAccountId").value,
        failureCooldownSeconds: $("routeCooldown").value,
      }
    });
    if (editing) {
      policies[index] = next;
    } else {
      policies.push(next);
    }
    setMessageRoutingPlatformPolicies(dedupeMessageRoutingPlatformPolicies(policies));
    closeModal();
    notify(editing ? "平台路由策略已更新，请保存配置" : "平台路由策略已添加，请保存配置", false);
  }, { size: "medium" });

  const refreshPlatformField = () => {
    const rawPlatformId = $("routePlatform").value;
    $("routePlatformManualWrap").hidden = rawPlatformId !== "__manual__";
    if (rawPlatformId === "__manual__") {
      $("routePlatformManual").value = current.platformId;
    }
  };
  $("routePlatform").value = selectedPlatformId;
  $("routeStrategy").value = current.policy.strategy;
  $("routePlatform").onchange = refreshPlatformField;
  refreshPlatformField();
}

function routingPlatformValue() {
  return $("routePlatform").value === "__manual__" ? $("routePlatformManual").value.trim() : $("routePlatform").value;
}

function currentMessageRoutingDefaultPolicy() {
  const detail = state.currentConfigDetail;
  const values = (detail && detail.values) || {};
  return normalizeMessageRoutingPlatformPolicy({
    platformId: "",
    policy: {
      strategy: values["messageRouting.defaultPolicy.strategy"],
      primaryAccountId: values["messageRouting.defaultPolicy.primaryAccountId"],
      failureCooldownSeconds: values["messageRouting.defaultPolicy.failureCooldownSeconds"],
    }
  });
}

function oneBotConnections() {
  const node = $("cfg-onebot-connections");
  if (!node || !node.value.trim()) return [];
  try {
    return normalizeOneBotConnections(JSON.parse(node.value));
  } catch (_) {
    return [];
  }
}

function setOneBotConnections(connections) {
  const normalized = normalizeOneBotConnections(connections);
  const node = $("cfg-onebot-connections");
  if (node) node.value = JSON.stringify(normalized);
  const table = $("oneBotConnectionTable");
  if (table) table.innerHTML = renderOneBotConnectionTable(normalized, node?.dataset.configReadonly === "true");
  if (state.currentConfigDetail) {
    updateConfigDirtyState(state.currentConfigDetail);
  }
}

function normalizeOneBotConnections(value) {
  const rows = Array.isArray(value) ? value : [];
  return rows.map(normalizeOneBotConnection);
}

function normalizeOneBotConnection(connection) {
  return {
    name: String(connection && connection.name || "").trim(),
    url: String(connection && connection.url || "").trim(),
    accessToken: String(connection && connection.accessToken || "").trim(),
    enabled: connection && connection.enabled === false ? false : true
  };
}

function renderOneBotConnectionTable(connections, readOnly = false) {
  const rows = normalizeOneBotConnections(connections).map((connection, index) => Object.assign({ _index: index }, connection));
  const columns = [
    { title: "标记名称", render: connection => cell(connection.name || "未标记", "仅用于后台识别") },
    { title: "地址", render: connection => `<span class="primary-line">${esc(connection.url || "-")}</span>` },
    { title: "Token", render: connection => `<span class="sub-line">${connection.accessToken ? "已填写" : "未填写"}</span>` },
    { title: "状态", render: connection => pill(connection.enabled ? "启用" : "停用") },
  ];
  if (!readOnly) {
    columns.push({ title: "操作", render: connection => `<div class="row-actions">
      <button type="button" class="secondary compact" data-action="edit-onebot-connection" data-index="${connection._index}">编辑</button>
      <button type="button" class="danger compact" data-action="delete-onebot-connection" data-index="${connection._index}">删除</button>
    </div>` });
  }
  return renderTable(rows, columns);
}

function openOneBotConnectionModal(index = null) {
  const editing = Number.isInteger(index) && index >= 0;
  const connections = oneBotConnections();
  const current = editing
    ? normalizeOneBotConnection(connections[index] || {})
    : normalizeOneBotConnection({ url: "ws://127.0.0.1:6700" });
  openModal(editing ? "编辑 OneBot 连接" : "添加 OneBot 连接", `
    <div class="form-grid onebot-connection-modal">
      <div class="field">
        <label>标记名称</label>
        <input id="onebotConnectionName" value="${attr(current.name)}" placeholder="例如：主 QQ、备用连接">
        <span class="inline-note">只用于在后台区分连接，不影响账号识别和发送路由。</span>
      </div>
      <div class="field">
        <label>启用状态</label>
        <label class="check"><input id="onebotConnectionEnabled" type="checkbox"${current.enabled ? " checked" : ""}>启用这个连接</label>
      </div>
      <div class="field full">
        <label>WebSocket 地址</label>
        <input id="onebotConnectionUrl" value="${attr(current.url)}" placeholder="ws://127.0.0.1:6700">
      </div>
      <div class="field full">
        <label>Token</label>
        <div class="secret-control">
          <input id="onebotConnectionToken" type="password" value="${attr(current.accessToken)}" autocomplete="off" placeholder="留空表示不携带 Token">
          <button type="button" class="secret-eye" data-action="toggle-onebot-connection-token" data-input-id="onebotConnectionToken" data-revealed="false" aria-pressed="false" title="查看真实值">${secretEyeIconHtml()}</button>
        </div>
      </div>
    </div>
  `, async () => {
    const next = normalizeOneBotConnection({
      name: $("onebotConnectionName").value,
      url: $("onebotConnectionUrl").value,
      accessToken: $("onebotConnectionToken").value,
      enabled: $("onebotConnectionEnabled").checked
    });
    if (!next.url) throw new Error("请填写 WebSocket 地址");
    if (editing) {
      connections[index] = next;
    } else {
      connections.push(next);
    }
    setOneBotConnections(connections);
    closeModal();
    notify(editing ? "OneBot 连接已更新，请保存配置" : "OneBot 连接已添加，请保存配置", false);
  }, { size: "medium" });
}

function toggleOneBotConnectionToken(button) {
  const input = $(button.dataset.inputId);
  if (!input) return;
  if (button.dataset.revealed === "true") {
    input.type = "password";
    button.dataset.revealed = "false";
    button.setAttribute("aria-pressed", "false");
    button.title = "查看真实值";
  } else {
    input.type = "text";
    button.dataset.revealed = "true";
    button.setAttribute("aria-pressed", "true");
    button.title = "隐藏真实值";
  }
}

function notificationTargetsFieldHtml(detail, field) {
  const targets = normalizeNotificationTargets(detail.values[field.path]);
  const readOnly = !!field.readOnly;
  const toolbarHtml = readOnly ? "" : `
      <button type="button" data-action="add-notification-target">添加目标</button>
      <button type="button" class="secondary" data-action="clear-notification-targets">清空</button>
    `;
  return configCompositeFieldHtml(
    field,
    "cfg-notification-targets",
    toolbarHtml,
    `<input id="cfg-notification-targets" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-config-readonly="${readOnly ? "true" : "false"}" type="hidden" value="${attr(JSON.stringify(targets))}">
    ${readOnly ? readOnlyTableNoteHtml(field) : ""}
    <div id="notificationTargetTable">${renderNotificationTargetTable(targets, readOnly)}</div>
    `,
    "notification-target-field",
  );
}

function notificationTargets() {
  const node = $("cfg-notification-targets");
  if (!node || !node.value.trim()) return [];
  try {
    return normalizeNotificationTargets(JSON.parse(node.value));
  } catch (_) {
    return [];
  }
}

function setNotificationTargets(targets) {
  const normalized = dedupeNotificationTargets(normalizeNotificationTargets(targets));
  const node = $("cfg-notification-targets");
  if (node) node.value = JSON.stringify(normalized);
  const table = $("notificationTargetTable");
  if (table) table.innerHTML = renderNotificationTargetTable(normalized, node?.dataset.configReadonly === "true");
  if (state.currentConfigDetail) {
    updateConfigDirtyState(state.currentConfigDetail);
  }
}

function normalizeNotificationTargets(value) {
  const rows = Array.isArray(value) ? value : [];
  return rows.map(normalizeNotificationTarget).filter(Boolean);
}

function normalizeNotificationTarget(target) {
  const source = target || {};
  const targetKind = String(source.targetKind || "USER").trim().toUpperCase();
  const normalized = {
    platformId: String(source.platformId || "").trim(),
    targetKind: ["GROUP", "USER", "CHANNEL", "OTHER"].includes(targetKind) ? targetKind : "USER",
    externalId: String(source.externalId || "").trim(),
    name: String(source.name || "").trim(),
    enabled: source.enabled === false ? false : true,
  };
  const scopeId = blankToNull(source.scopeId);
  const threadId = blankToNull(source.threadId);
  const accountId = blankToNull(source.accountId);
  if (scopeId) normalized.scopeId = scopeId;
  if (threadId) normalized.threadId = threadId;
  if (accountId) normalized.accountId = accountId;
  return normalized.platformId && normalized.externalId ? normalized : null;
}

function dedupeNotificationTargets(targets) {
  const seen = new Map();
  normalizeNotificationTargets(targets).forEach(target => {
    const key = [target.platformId.toLowerCase(), target.targetKind, target.externalId, target.scopeId || "", target.threadId || ""].join("\u001F");
    seen.set(key, target);
  });
  return Array.from(seen.values());
}

function renderNotificationTargetTable(targets, readOnly = false) {
  const rows = normalizeNotificationTargets(targets).map((target, index) => Object.assign({ _index: index }, target));
  const columns = [
    { title: "名称", render: row => cell(row.name || row.externalId, row.externalId) },
    { title: "目标", render: row => `<div class="notification-target-cell">
      <span class="notification-target-line">${platformTag(row.platformId, row.platformId)}<span class="pill info">${esc(label(row.targetKind))}</span></span>
      <span class="sub-line">${esc(notificationTargetScopeText(row))}</span>
    </div>` },
    { title: "状态", render: row => `<span class="pill ${row.enabled ? "ok" : "warn"}">${row.enabled ? "启用" : "停用"}</span>` },
    { title: "优先账号", render: row => `<span class="primary-line">${esc(row.accountId || "全局路由")}</span>` },
  ];
  if (!readOnly) {
    columns.push({ title: "操作", render: row => `<div class="row-actions">
      <button type="button" class="secondary compact soft-edit-button" data-action="edit-notification-target" data-index="${row._index}">编辑</button>
      <button type="button" class="danger compact" data-action="delete-notification-target" data-index="${row._index}">删除</button>
    </div>` });
  }
  return renderTable(rows, columns);
}

function notificationTargetScopeText(target) {
  const items = [
    ["作用域", target.scopeId],
    ["线程", target.threadId],
  ].filter(([, value]) => value);
  return items.length ? items.map(([name, value]) => `${name}:${value}`).join(" / ") : "默认上下文";
}

async function openNotificationTargetModal(index = null) {
  const editing = Number.isInteger(index) && index >= 0;
  const targets = notificationTargets();
  const targetPlatforms = await loadPermissionTargetPlatforms();
  const fallbackTarget = defaultNotificationTarget(targetPlatforms);
  const current = editing
    ? Object.assign(fallbackTarget, normalizeNotificationTarget(targets[index] || {}) || {})
    : fallbackTarget;
  const platformOptions = targetPlatforms
    .map(platform => ({
      platformId: platform.platformId,
      pluginName: platform.pluginName,
      supportedTypes: platform.supportedTypes,
      transportCount: platform.transportCount,
    }))
    .concat([{ platformId: "__manual__", pluginName: "手动输入", supportedTypes: ["GROUP", "USER", "CHANNEL", "OTHER"] }]);
  const selectedPlatformId = platformOptions.some(platform => platform.platformId === current.platformId)
    ? current.platformId
    : "__manual__";
  let targetCandidates = [];
  let manualTargetMode = selectedPlatformId === "__manual__";
  openModal(editing ? "编辑通知目标" : "添加通知目标", `
    <div class="form-grid notification-target-modal">
      <div class="field">
        <label>目标平台</label>
        <select id="notifyPlatform">${platformOptions.map(platform => `<option value="${attr(platform.platformId)}">${esc(commandPermissionPlatformOptionText(platform))}</option>`).join("")}</select>
      </div>
      <div class="field" id="notifyPlatformManualWrap" hidden>
        <label>平台 ID</label>
        <input id="notifyPlatformManual" value="${attr(current.platformId)}" placeholder="例如 qq、discord">
      </div>
      <div class="field">
        <label>目标类型</label>
        <select id="notifyTargetKind"></select>
      </div>
      <div class="field">
        <label>状态</label>
        <label class="check"><input id="notifyTargetEnabled" type="checkbox"${current.enabled ? " checked" : ""}>启用通知目标</label>
      </div>
      <div class="field full" id="notifyTargetCandidateWrap">
        <div class="field-head">
          <div class="field-title-line">
            <label>可用目标</label>
            <span id="notifyTargetStatus" class="field-inline-status"></span>
          </div>
          ${messageTargetSearchHtml("notifyTargetSearch", "", "搜索目标名称或 ID", { compact: true })}
          <div class="row-actions">
            <button type="button" id="notifyRefreshTargets" class="secondary compact choice-tool-button choice-refresh-button" hidden>获取</button>
            <button type="button" id="notifyManualTargetToggle" class="secondary compact choice-tool-button">手动填写</button>
          </div>
        </div>
        <div id="notifyTargetCandidateList" class="target-choice-list"></div>
      </div>
      <div class="field full" id="notifyManualTargetWrap" hidden>
        <input id="notifyTargetId" type="hidden" value="${attr(current.externalId)}">
        <input id="notifyTargetName" type="hidden" value="${attr(current.name)}">
        <input id="notifyScopeId" type="hidden" value="${attr(current.scopeId || "")}">
        <input id="notifyThreadId" type="hidden" value="${attr(current.threadId || "")}">
        <input id="notifyAccountId" type="hidden" value="${attr(current.accountId || "")}">
      </div>
    </div>
  `, async () => {
    const next = collectNotificationTarget(targetCandidates);
    if (editing) {
      targets[index] = next;
    } else {
      targets.push(next);
    }
    setNotificationTargets(targets);
    closeModal();
    notify(editing ? "通知目标已更新，请保存配置" : "通知目标已添加，请保存配置", false);
  }, { size: "medium" });

  const setManualTargetMode = (enabled, reason = "") => {
    manualTargetMode = !!enabled;
    const wrap = $("notifyManualTargetWrap");
    if (wrap) wrap.hidden = !manualTargetMode;
    if (manualTargetMode) renderNotificationManualTargetForm(reason);
    const toggle = $("notifyManualTargetToggle");
    const refresh = $("notifyRefreshTargets");
    if (refresh) {
      refresh.hidden = manualTargetMode;
      refresh.disabled = false;
    }
    if (toggle) {
      const manualPlatform = $("notifyPlatform") && $("notifyPlatform").value === "__manual__";
      toggle.hidden = manualPlatform;
      toggle.disabled = false;
      toggle.textContent = manualTargetMode ? "使用可用目标" : "手动填写";
    }
  };

  const refreshKinds = async () => {
    const rawPlatformId = $("notifyPlatform").value;
    $("notifyPlatformManualWrap").hidden = rawPlatformId !== "__manual__";
    const platform = platformOptions.find(item => item.platformId === rawPlatformId);
    const kinds = (platform && platform.supportedTypes && platform.supportedTypes.length)
      ? platform.supportedTypes
      : ["GROUP", "USER", "CHANNEL", "OTHER"];
    $("notifyTargetKind").innerHTML = kinds.map(kind => `<option value="${attr(kind)}">${esc(label(kind))}</option>`).join("");
    if (kinds.includes(current.targetKind)) $("notifyTargetKind").value = current.targetKind;
    if (rawPlatformId === "__manual__") {
      showNotificationTargetPrompt("手动填写目标 ID");
      setManualTargetMode(true, "手动输入目标平台时，请填写目标 ID；不指定优先账号时使用全局路由。");
    } else {
      setManualTargetMode(false);
      showNotificationTargetPrompt();
    }
  };
  const showNotificationTargetPrompt = (status = "") => {
    targetCandidates = [];
    $("notifyTargetCandidateWrap").hidden = false;
    $("notifyManualTargetWrap").hidden = true;
    manualTargetMode = false;
    $("notifyRefreshTargets").textContent = "获取";
    $("notifyRefreshTargets").hidden = true;
    $("notifyManualTargetToggle").hidden = $("notifyPlatform").value === "__manual__";
    $("notifyManualTargetToggle").disabled = false;
    $("notifyManualTargetToggle").textContent = "手动填写";
    $("notifyTargetCandidateList").innerHTML = messageTargetFetchPromptHtml("notifyTargetFetchPrompt");
    $("notifyTargetFetchPrompt").onclick = () => refreshTargets(false).catch(handleError);
    setNotificationTargetStatus(status);
  };
  const showCachedNotificationTargetsOrPrompt = async () => {
    const rawPlatformId = $("notifyPlatform").value;
    const platformId = notificationPlatformValue();
    const kind = $("notifyTargetKind").value;
    if (!platformId || rawPlatformId === "__manual__") {
      showNotificationTargetPrompt(platformId ? "手动填写目标 ID" : "请先填写目标平台");
      setManualTargetMode(true, platformId ? "手动输入目标平台时，请填写目标 ID；不指定优先账号时会使用全局路由。" : "请先填写目标平台。");
      return;
    }
    const cached = cachedSubscriberTargetCandidates(platformId, kind);
    if (!cached) {
      showNotificationTargetPrompt();
      return;
    }
    targetCandidates = cached.items || [];
    if (targetCandidates.length) {
      $("notifyRefreshTargets").hidden = false;
      $("notifyRefreshTargets").textContent = "刷新";
      $("notifyManualTargetWrap").hidden = true;
      manualTargetMode = false;
      await renderNotificationTargetCandidates(targetCandidates, current);
      const selected = selectedNotificationTargetCandidate(targetCandidates);
      if (selected) applyNotificationCandidate(selected, { keepName: !!current.name });
      setNotificationTargetStatus(notificationTargetStatusText(targetCandidates.length));
      setManualTargetMode(editing && !!current.externalId && !selected, "当前目标没有出现在可用目标列表中，请手动确认目标 ID；不指定优先账号时会使用全局路由。");
    } else {
      $("notifyRefreshTargets").hidden = false;
      $("notifyRefreshTargets").textContent = "刷新";
      $("notifyTargetCandidateList").innerHTML = `<div class="empty">暂无可用目标</div>`;
      setNotificationTargetStatus("无目标");
      setManualTargetMode(true, "没有获取到可用目标，请手动填写目标 ID；不指定优先账号时使用全局路由。");
    }
  };
  const restoreNotificationTargetCandidates = async () => {
    if (!targetCandidates.length) {
      await showCachedNotificationTargetsOrPrompt();
      return;
    }
    const selectedCurrent = Object.assign({}, current, {
      externalId: $("notifyTargetId")?.value || current.externalId || "",
      accountId: $("notifyAccountId")?.value || current.accountId || "",
    });
    $("notifyRefreshTargets").hidden = false;
    $("notifyRefreshTargets").textContent = "刷新";
    setManualTargetMode(false);
    await renderNotificationTargetCandidates(targetCandidates, selectedCurrent);
    setNotificationTargetStatus(notificationTargetStatusText(targetCandidates.length));
  };
  const refreshTargets = async (force = false) => {
    const rawPlatformId = $("notifyPlatform").value;
    const platformId = notificationPlatformValue();
    const kind = $("notifyTargetKind").value;
    targetCandidates = [];
    setNotificationTargetStatus("");
    if (!platformId || rawPlatformId === "__manual__") {
      showNotificationTargetPrompt(platformId ? "手动填写目标 ID" : "请先填写目标平台");
      setManualTargetMode(true, platformId ? "手动输入目标平台时，请填写目标 ID；不指定优先账号时会使用全局路由。" : "请先填写目标平台。");
      return;
    }
    $("notifyTargetCandidateWrap").hidden = false;
    $("notifyRefreshTargets").hidden = false;
    setNotificationTargetLoading(force ? "正在刷新可用目标..." : "正在获取可用目标...");
    $("notifyRefreshTargets").disabled = true;
    try {
      const result = await loadSubscriberTargetCandidates(platformId, kind, force);
      targetCandidates = result.items || [];
      if (targetCandidates.length) {
        $("notifyRefreshTargets").textContent = "刷新";
        $("notifyManualTargetWrap").hidden = true;
        manualTargetMode = false;
        await renderNotificationTargetCandidates(targetCandidates, current);
        const selected = selectedNotificationTargetCandidate(targetCandidates);
        if (selected) applyNotificationCandidate(selected, { keepName: !!current.name });
        setNotificationTargetStatus(notificationTargetStatusText(targetCandidates.length));
        setManualTargetMode(editing && !!current.externalId && !selected, "当前目标没有出现在可用目标列表中，请手动确认目标 ID；不指定优先账号时会使用全局路由。");
      } else {
        $("notifyRefreshTargets").textContent = "刷新";
        $("notifyTargetCandidateList").innerHTML = `<div class="empty">暂无可用目标</div>`;
        setNotificationTargetStatus("未获取到目标");
        setManualTargetMode(true, "没有获取到可用目标，请手动填写目标 ID；不指定优先账号时使用全局路由。");
      }
    } catch (error) {
      $("notifyRefreshTargets").textContent = "重试";
      $("notifyTargetCandidateList").innerHTML = `<div class="empty">目标列表获取失败</div>`;
      setNotificationTargetStatus(error.message || "可用目标获取失败");
      setManualTargetMode(true, "目标列表获取失败，请手动填写目标 ID；不指定优先账号时使用全局路由。");
    } finally {
      $("notifyRefreshTargets").disabled = false;
    }
  };

  $("notifyPlatform").value = selectedPlatformId;
  $("notifyPlatform").onchange = () => refreshKinds().catch(handleError);
  $("notifyPlatformManual").oninput = () => {
    const platformId = notificationPlatformValue();
    showNotificationTargetPrompt(platformId ? "手动填写目标 ID" : "请先填写目标平台");
    setManualTargetMode(true, platformId ? "手动输入目标平台时，请填写目标 ID；不指定优先账号时会使用全局路由。" : "请先填写目标平台。");
  };
  $("notifyTargetKind").onchange = () => showCachedNotificationTargetsOrPrompt().catch(handleError);
  $("notifyRefreshTargets").onclick = () => refreshTargets($("notifyRefreshTargets").textContent !== "获取").catch(handleError);
  $("notifyTargetSearch").oninput = () => {
    applyTargetChoiceSearch("#notifyTargetCandidateList", $("notifyTargetSearch")?.value || "");
    if (targetCandidates.length) setNotificationTargetStatus(notificationTargetStatusText(targetCandidates.length));
  };
  $("notifyManualTargetToggle").onclick = () => {
    if (!manualTargetMode) {
      const selected = selectedNotificationTargetCandidate(targetCandidates);
      if (selected) applyNotificationCandidate(selected);
    }
    if (manualTargetMode) {
      restoreNotificationTargetCandidates().catch(handleError);
    } else {
      setManualTargetMode(true, "不指定优先账号时使用全局路由。");
    }
  };
  await refreshKinds();
}

async function renderNotificationTargetCandidates(targetCandidates, current) {
  const candidateList = $("notifyTargetCandidateList");
  $("notifyManualTargetWrap").hidden = true;
  const toggle = $("notifyManualTargetToggle");
  if (toggle) {
    toggle.hidden = $("notifyPlatform").value === "__manual__";
    toggle.disabled = false;
    toggle.textContent = "手动填写";
  }
  candidateList.innerHTML = targetCandidates.map((target, targetIndex) => {
    const viewTarget = target.externalId === current.externalId
      ? Object.assign({}, target, { accountId: current.accountId || target.accountId })
      : target;
    return messageTargetChoiceHtml(viewTarget, targetIndex, {
      inputName: "notifyTargetCandidate",
      prefix: "notifyTarget",
      inputType: "radio",
      checked: target.externalId === current.externalId,
    });
  }).join("");
  bindTargetSourceToggles(candidateList);
  applyTargetChoiceSearch(candidateList, $("notifyTargetSearch")?.value || "");
  await hydrateMediaImages(candidateList);
  candidateList.querySelectorAll(`input[name="notifyTargetCandidate"]`).forEach(input => {
    input.onchange = () => applyNotificationCandidate(selectedNotificationTargetCandidate(targetCandidates));
  });
}

function notificationTargetStatusText(total) {
  return `已加载 ${total} 个目标`;
}

function defaultNotificationTarget(targetPlatforms) {
  const firstPlatform = Array.isArray(targetPlatforms) ? targetPlatforms[0] : null;
  return {
    platformId: firstPlatform?.platformId || "",
    targetKind: firstPlatform?.supportedTypes?.[0] || "USER",
    externalId: "",
    name: "",
    enabled: true,
  };
}

function setNotificationTargetLoading(text) {
  $("notifyTargetStatus").textContent = "";
  $("notifyTargetCandidateList").innerHTML = loadingRow(text);
}

function setNotificationTargetStatus(text) {
  const node = $("notifyTargetStatus");
  if (node) node.textContent = text ? `· ${text}` : "";
}

function renderNotificationManualTargetForm(reason = "") {
  const candidateList = $("notifyTargetCandidateList");
  if (!candidateList) return;
  candidateList.innerHTML = messageTargetManualPanelHtml("notifyTargetIdInput", {
    label: "目标 ID",
    placeholder: "填写目标 ID",
    value: $("notifyTargetId")?.value || "",
    note: reason || "不指定优先账号时使用全局路由。",
    extraHtml: `<div class="form-grid notification-target-manual-grid">
      <div class="field"><label>显示名称</label><input id="notifyTargetNameInput" value="${attr($("notifyTargetName")?.value || "")}" placeholder="留空时使用目标名称或 ID"></div>
      <div class="field"><label>作用域 ID</label><input id="notifyScopeIdInput" value="${attr($("notifyScopeId")?.value || "")}"></div>
      <div class="field"><label>线程 ID</label><input id="notifyThreadIdInput" value="${attr($("notifyThreadId")?.value || "")}"></div>
      <div class="field full"><label>优先账号</label><input id="notifyAccountIdInput" value="${attr($("notifyAccountId")?.value || "")}" placeholder="不填则使用全局路由"></div>
    </div>`,
  });
  [
    ["notifyTargetIdInput", "notifyTargetId"],
    ["notifyTargetNameInput", "notifyTargetName"],
    ["notifyScopeIdInput", "notifyScopeId"],
    ["notifyThreadIdInput", "notifyThreadId"],
    ["notifyAccountIdInput", "notifyAccountId"],
  ].forEach(([inputId, hiddenId]) => {
    const input = $(inputId);
    const hidden = $(hiddenId);
    if (input && hidden) input.oninput = () => hidden.value = input.value;
  });
}

function notificationPlatformValue() {
  return $("notifyPlatform").value === "__manual__" ? $("notifyPlatformManual").value.trim() : $("notifyPlatform").value;
}

function selectedNotificationTargetCandidate(candidates) {
  const input = document.querySelector(`input[name="notifyTargetCandidate"]:checked`);
  const index = input ? Number(input.dataset.index) : -1;
  return index >= 0 ? candidates[index] || null : null;
}

function notificationManualTargetMode() {
  const wrap = $("notifyManualTargetWrap");
  return !!wrap && !wrap.hidden;
}

function applyNotificationCandidate(target, options = {}) {
  if (!target) return;
  $("notifyTargetId").value = target.externalId || "";
  $("notifyScopeId").value = target.scopeId || "";
  $("notifyThreadId").value = target.threadId || "";
  if (!options.keepName) $("notifyTargetName").value = target.name || "";
}

function collectNotificationTarget(candidates) {
  const platformId = notificationPlatformValue();
  if (!platformId) throw new Error("请填写目标平台");
  const candidate = notificationManualTargetMode() ? null : selectedNotificationTargetCandidate(candidates);
  if (!candidate && !notificationManualTargetMode()) {
    throw new Error("请选择可用目标，或点击手动输入填写目标 ID");
  }
  const candidateIndex = candidate ? candidates.indexOf(candidate) : -1;
  const accountFromSource = candidateIndex >= 0 ? selectedTargetPriorityAccount("notifyTarget", candidateIndex) : "";
  const target = normalizeNotificationTarget({
    platformId,
    targetKind: $("notifyTargetKind").value,
    externalId: candidate ? candidate.externalId : $("notifyTargetId").value,
    scopeId: $("notifyScopeId").value,
    threadId: $("notifyThreadId").value,
    accountId: accountFromSource || $("notifyAccountId").value,
    name: $("notifyTargetName").value || (candidate && candidate.name) || "",
    enabled: $("notifyTargetEnabled").checked,
  });
  if (!target) throw new Error("请填写通知目标 ID");
  return target;
}

function blankToNull(value) {
  const text = String(value || "").trim();
  return text ? text : null;
}

function commandPermissionsFieldHtml(detail, field) {
  const rules = Array.isArray(detail.values[field.path]) ? detail.values[field.path] : [];
  const readOnly = !!field.readOnly;
  const toolbarHtml = readOnly ? "" : `
      <button type="button" data-action="add-command-permission">添加规则</button>
      <button type="button" class="secondary" data-action="clear-command-permissions">清空</button>
    `;
  return configCompositeFieldHtml(
    field,
    "cfg-command-permissions",
    toolbarHtml,
    `<input id="cfg-command-permissions" data-config-path="${attr(field.path)}" data-config-type="${field.type}" data-config-readonly="${readOnly ? "true" : "false"}" type="hidden" value="${attr(JSON.stringify(rules))}">
    ${readOnly ? readOnlyTableNoteHtml(field) : ""}
    <div id="commandPermissionTable">${renderCommandPermissionTable(rules, readOnly)}</div>
    `,
    "command-permission-field",
  );
}

function commandPermissionRules() {
  const node = $("cfg-command-permissions");
  if (!node || !node.value.trim()) return [];
  try {
    const value = JSON.parse(node.value);
    return Array.isArray(value) ? value : [];
  } catch (_) {
    return [];
  }
}

function setCommandPermissionRules(rules) {
  const normalized = normalizeCommandPermissionRules(rules);
  const node = $("cfg-command-permissions");
  if (node) node.value = JSON.stringify(normalized);
  const table = $("commandPermissionTable");
  if (table) table.innerHTML = renderCommandPermissionTable(normalized, node?.dataset.configReadonly === "true");
  if (state.currentConfigDetail) {
    updateConfigDirtyState(state.currentConfigDetail);
  }
}

function normalizeCommandPermissionRule(rule) {
  return {
    commandPath: rule.commandPath || "*",
    platformId: rule.platformId || "*",
    targetKind: rule.targetKind || null,
    targetId: rule.targetId || "*",
    scopeId: rule.scopeId || "*",
    threadId: rule.threadId || "*",
    botAccountId: rule.botAccountId || "*",
    senderId: rule.senderId || "*",
    role: rule.role || "MANAGER"
  };
}

function normalizeCommandPermissionRules(value) {
  const rows = Array.isArray(value) ? value : [];
  return rows.map(normalizeCommandPermissionRule);
}

function renderCommandPermissionTable(rules, readOnly = false) {
  const rows = normalizeCommandPermissionRules(rules).map((rule, index) => Object.assign({ _index: index }, rule));
  const columns = [
    { title: "命令", render: rule => `<span class="primary-line">${esc(wildcardText(rule.commandPath))}</span>` },
    { title: "平台", render: rule => `<span class="primary-line">${esc(wildcardText(rule.platformId))}</span>` },
    { title: "目标", render: rule => cell(commandPermissionTargetTitle(rule), commandPermissionScopeText(rule)) },
    { title: "发送者", render: rule => `<span class="primary-line">${esc(wildcardText(rule.senderId))}</span>` },
    { title: "角色", render: rule => pill(commandPermissionRoleText(rule.role)) },
  ];
  if (!readOnly) {
    columns.push({ title: "操作", render: rule => `<button type="button" class="danger" data-action="delete-command-permission" data-index="${rule._index}">删除</button>` });
  }
  return renderTable(rows, columns);
}

function commandPermissionTargetTitle(rule) {
  const kind = rule.targetKind ? label(rule.targetKind) : "全部类型";
  return `${kind} / ${wildcardText(rule.targetId)}`;
}

function commandPermissionScopeText(rule) {
  const items = [
    ["作用域", rule.scopeId],
    ["线程", rule.threadId],
    ["接收 Bot", rule.botAccountId]
  ].filter(([, value]) => value && value !== "*");
  return items.length ? items.map(([name, value]) => `${name}:${value}`).join(" / ") : "全部上下文";
}

function commandPermissionRoleText(role) {
  if (role === "NONE") return "无权限";
  if (role === "ADMIN") return "系统管理员";
  if (role === "MANAGER") return "目标管理员";
  return "普通用户";
}

function wildcardText(value) {
  return !value || value === "*" ? "全部" : value;
}

async function openCommandPermissionModal() {
  const [targetPlatforms, commands] = await Promise.all([
    loadPermissionTargetPlatforms(),
    loadPermissionCommands()
  ]);
  const platformOptions = [{ platformId: "*", pluginName: "全部平台", supportedTypes: ["GROUP", "USER", "CHANNEL", "OTHER"] }]
    .concat(targetPlatforms)
    .concat([{ platformId: "__manual__", pluginName: "手动输入", supportedTypes: ["GROUP", "USER", "CHANNEL", "OTHER"] }]);
  const commandOptions = commandPermissionCommandOptions(commands);
  let targetCandidates = [];
  openModal("添加权限规则", `
    <div class="form-grid command-permission-modal">
      <div class="field"><label>命令路径</label><select id="permCommandPath">${commandOptions.map(command => `<option value="${attr(command.pathText)}" data-kind="${attr(command.optionKind || "")}" data-required-role="${attr(command.requiredRole || "")}" data-default-role="${attr(command.defaultRole || "")}">${esc(commandPermissionCommandOptionText(command))}</option>`).join("")}</select></div>
      <div class="field" id="permCommandManualWrap" hidden><label>命令路径</label><input id="permCommandManual" placeholder="例如：subscribe，或 filter *"></div>
      <div class="field"><label>目标平台</label><select id="permPlatform">${platformOptions.map(platform => `<option value="${attr(platform.platformId)}">${esc(commandPermissionPlatformOptionText(platform))}</option>`).join("")}</select></div>
      <div class="field" id="permPlatformManualWrap" hidden><label>平台 ID</label><input id="permPlatformManual"></div>
      <div class="field"><label>目标类型</label><select id="permTargetKind"></select></div>
      <div class="field full" id="permTargetCandidateWrap" hidden>
        <div class="field-head">
          <div class="field-title-line">
            <label>可用目标</label>
            <span id="permTargetInlineStatus" class="field-inline-status"></span>
          </div>
          ${messageTargetSearchHtml("permTargetSearch", "", "搜索目标名称或 ID", { compact: true })}
          <div class="row-actions">
            <button type="button" id="permRefreshTargets" class="secondary compact choice-tool-button choice-refresh-button" hidden>获取</button>
          </div>
        </div>
        <div id="permTargetCandidateList" class="target-choice-list"></div>
      </div>
      <div class="field full" id="permTargetManualWrap" hidden><label>目标 ID</label><input id="permTargetId" value="*"></div>
      <div class="field" id="permSenderWrap"><label>发送者 ID</label><input id="permSenderId" placeholder="填写用户 ID，或 * 表示全部"></div>
      <div class="field full"><span id="permSenderHint" class="inline-note"></span></div>
      <div class="field" id="permRoleWrap"><label>最高权限</label><select id="permRole"><option value="USER">普通用户</option><option value="MANAGER" selected>目标管理员</option><option value="ADMIN">系统管理员</option></select></div>
      <div class="field full"><span id="permCommandRoleHint" class="inline-note"></span></div>
      <div class="field full">
        <details>
          <summary>高级匹配</summary>
          <div class="form-grid permission-advanced">
            <div class="field"><label>作用域 ID</label><input id="permScopeId" value="*"></div>
            <div class="field"><label>线程 ID</label><input id="permThreadId" value="*"></div>
            <div class="field"><label>接收 Bot 账号</label><input id="permBotAccountId" value="*" placeholder="例如 QQ 号，或 * 表示全部"></div>
          </div>
        </details>
      </div>
    </div>
  `, async () => {
    const next = commandPermissionRules().concat([collectCommandPermissionRule(targetCandidates)]);
    setCommandPermissionRules(next);
    closeModal();
    notify("权限规则已添加，请保存配置", false);
  }, { size: "medium" });

  const refreshKinds = async () => {
    const rawPlatformId = $("permPlatform").value;
    const platformId = permissionPlatformValue();
    $("permPlatformManualWrap").hidden = rawPlatformId !== "__manual__";
    const platform = platformOptions.find(item => item.platformId === rawPlatformId);
    const kinds = rawPlatformId === "*"
      ? ["*"]
      : ["*"].concat((platform && platform.supportedTypes && platform.supportedTypes.length) ? platform.supportedTypes : ["GROUP", "USER", "CHANNEL", "OTHER"]);
    $("permTargetKind").innerHTML = kinds.map(kind => `<option value="${attr(kind)}">${esc(kind === "*" ? "全部类型" : label(kind))}</option>`).join("");
    resetPermissionTargets();
  };
  const resetPermissionTargets = (status = "") => {
    targetCandidates = [];
    $("permTargetCandidateWrap").hidden = true;
    $("permTargetManualWrap").hidden = true;
    $("permTargetInlineStatus").textContent = "";
    setPermissionAdvancedFields(null);
    refreshPermissionSenderField(targetCandidates);
    const rawPlatformId = $("permPlatform").value;
    const platformId = permissionPlatformValue();
    const kind = $("permTargetKind").value;
    if (rawPlatformId === "*" || kind === "*") {
      $("permTargetId").value = "*";
      setPermissionTargetStatus("当前规则匹配全部目标");
      return;
    }
    if (!platformId) {
      $("permTargetManualWrap").hidden = false;
      setPermissionTargetStatus("请填写平台 ID");
      return;
    }
    $("permTargetCandidateWrap").hidden = false;
    $("permRefreshTargets").textContent = "获取";
    $("permRefreshTargets").hidden = true;
    $("permTargetCandidateList").innerHTML = messageTargetFetchPromptHtml("permTargetFetchPrompt");
    $("permTargetFetchPrompt").onclick = () => refreshTargets(false).catch(handleError);
    setPermissionTargetStatus(status);
  };
  const showCachedPermissionTargetsOrPrompt = async () => {
    const rawPlatformId = $("permPlatform").value;
    const platformId = permissionPlatformValue();
    const kind = $("permTargetKind").value;
    if (rawPlatformId === "*" || kind === "*" || !platformId) {
      resetPermissionTargets(platformId ? "" : "请填写平台 ID");
      return;
    }
    const cached = cachedSubscriberTargetCandidates(platformId, kind);
    if (!cached) {
      resetPermissionTargets();
      return;
    }
    targetCandidates = cached.items || [];
    $("permTargetCandidateWrap").hidden = false;
    $("permTargetManualWrap").hidden = true;
    $("permTargetInlineStatus").textContent = "";
    setPermissionAdvancedFields(null);
    refreshPermissionSenderField(targetCandidates);
    $("permRefreshTargets").hidden = false;
    $("permRefreshTargets").textContent = "刷新";
    if (targetCandidates.length) {
      const candidateList = $("permTargetCandidateList");
      await renderPermissionTargetCandidates(targetCandidates);
      setPermissionTargetStatus(permissionTargetStatusText(targetCandidates.length));
      candidateList.querySelectorAll(`input[name="permTargetCandidate"]`).forEach(input => {
        input.onchange = () => {
          const target = selectedPermissionTargetCandidate(targetCandidates);
          setPermissionAdvancedFields(target);
          refreshPermissionSenderField(targetCandidates);
        };
      });
      refreshPermissionSenderField(targetCandidates);
    } else {
      $("permTargetCandidateList").innerHTML = `<div class="empty">暂无可用目标</div>`;
      $("permTargetManualWrap").hidden = false;
      setPermissionTargetStatus("无目标，可手动填写");
      refreshPermissionSenderField(targetCandidates);
    }
  };
  const refreshTargets = async (force = false) => {
    const rawPlatformId = $("permPlatform").value;
    const platformId = permissionPlatformValue();
    const kind = $("permTargetKind").value;
    targetCandidates = [];
    $("permTargetCandidateWrap").hidden = true;
    $("permTargetManualWrap").hidden = true;
    $("permTargetInlineStatus").textContent = "";
    setPermissionAdvancedFields(null);
    refreshPermissionSenderField(targetCandidates);
    if (rawPlatformId === "*" || kind === "*") {
      $("permTargetId").value = "*";
      setPermissionTargetStatus("当前规则匹配全部目标");
      return;
    }
    if (!platformId) {
      $("permTargetManualWrap").hidden = false;
      setPermissionTargetStatus("请填写平台 ID");
      return;
    }
    $("permRefreshTargets").hidden = false;
    setPermissionTargetLoading(force ? "正在刷新可用目标..." : "正在获取可用目标...");
    $("permRefreshTargets").disabled = true;
    let targetLoadFailed = false;
    try {
      const result = await loadSubscriberTargetCandidates(platformId, kind, force);
      targetCandidates = result.items || [];
      $("permRefreshTargets").textContent = "刷新";
      setPermissionTargetStatus(permissionTargetStatusText(targetCandidates.length));
    } catch (error) {
      targetLoadFailed = true;
      targetCandidates = [];
      $("permTargetCandidateWrap").hidden = false;
      $("permRefreshTargets").textContent = "重试";
      $("permTargetCandidateList").innerHTML = `<div class="empty">目标列表获取失败</div>`;
      setPermissionTargetStatus(error.message || "可用目标获取失败");
    } finally {
      $("permRefreshTargets").disabled = false;
    }
    if (targetLoadFailed) {
      refreshPermissionSenderField(targetCandidates);
      return;
    }
    if (targetCandidates.length) {
      $("permTargetCandidateWrap").hidden = false;
      const candidateList = $("permTargetCandidateList");
      await renderPermissionTargetCandidates(targetCandidates);
      setPermissionTargetStatus(permissionTargetStatusText(targetCandidates.length));
      setPermissionAdvancedFields(null);
      candidateList.querySelectorAll(`input[name="permTargetCandidate"]`).forEach(input => {
        input.onchange = () => {
          const target = selectedPermissionTargetCandidate(targetCandidates);
          setPermissionAdvancedFields(target);
          refreshPermissionSenderField(targetCandidates);
        };
      });
      refreshPermissionSenderField(targetCandidates);
    } else {
      $("permTargetCandidateWrap").hidden = false;
      $("permTargetCandidateList").innerHTML = `<div class="empty">暂无可用目标</div>`;
      $("permTargetManualWrap").hidden = false;
      setPermissionTargetStatus("未获取到目标，可手动填写目标 ID");
      refreshPermissionSenderField(targetCandidates);
    }
  };
  $("permPlatform").onchange = () => refreshKinds().catch(handleError);
  $("permPlatformManual").oninput = () => resetPermissionTargets(permissionPlatformValue() ? "" : "请填写平台 ID");
  $("permTargetKind").onchange = () => showCachedPermissionTargetsOrPrompt().catch(handleError);
  $("permRefreshTargets").onclick = () => refreshTargets($("permRefreshTargets").textContent !== "获取").catch(handleError);
  $("permTargetSearch").oninput = () => {
    applyTargetChoiceSearch("#permTargetCandidateList", $("permTargetSearch")?.value || "");
    if (targetCandidates.length) setPermissionTargetStatus(permissionTargetStatusText(targetCandidates.length));
  };
  $("permCommandPath").onchange = refreshCommandField;
  $("permRole").onchange = refreshPermissionRoleHint;
  refreshCommandField();
  await refreshKinds();
}

async function renderPermissionTargetCandidates(targetCandidates) {
  const candidateList = $("permTargetCandidateList");
  candidateList.innerHTML = permissionAllTargetChoiceHtml() + targetCandidates.map((target, index) =>
    messageTargetChoiceHtml(target, index, {
      inputName: "permTargetCandidate",
      prefix: "permTarget",
      inputType: "radio",
      checked: false,
      showPriority: false
    })
  ).join("");
  bindTargetSourceToggles(candidateList);
  applyTargetChoiceSearch(candidateList, $("permTargetSearch")?.value || "");
  await hydrateMediaImages(candidateList);
}

function permissionTargetStatusText(total) {
  return `已加载 ${total} 个目标`;
}

async function loadPermissionCommands() {
  if (state.cache.commands) return state.cache.commands;
  state.cache.commands = await api("/commands").catch(() => []);
  return state.cache.commands;
}

async function loadPermissionTargetPlatforms() {
  return loadSubscriberTargetPlatforms(false);
}

function setPermissionTargetStatus(text) {
  const inline = $("permTargetInlineStatus");
  if (inline) inline.textContent = text ? `· ${text}` : "";
}

function setPermissionTargetLoading(text) {
  $("permTargetCandidateWrap").hidden = false;
  $("permTargetManualWrap").hidden = true;
  $("permTargetInlineStatus").textContent = "";
  $("permTargetCandidateList").innerHTML = loadingRow(text);
}

function permissionAllTargetChoiceHtml() {
  return `<label class="target-choice" data-target-search-pinned="true">
    <input type="radio" name="permTargetCandidate" value="*" data-index="-1" checked>
    <span class="target-choice-avatar media-placeholder" aria-hidden="true"></span>
    <span class="target-choice-text" title="全部目标">全部目标</span>
  </label>`;
}

function commandPermissionPlatformOptionText(platform) {
  if (platform.platformId === "*") return "全部平台";
  if (platform.platformId === "__manual__") return "手动输入";
  return `${platform.platformId} · ${platform.pluginName || platform.pluginId || ""}`;
}

function commandPermissionCommandOptionText(command) {
  if (command.pathText === "__manual__") return "手动输入";
  if (command.optionKind === "GROUP") {
    return `${command.pathText} · ${command.description || "命令组"} · ${commandPermissionRoleText(command.defaultRole || "MANAGER")}`;
  }
  if (command.pathText === "*") return "全部命令";
  const suffix = command.optionKind === "GROUP" ? command.description || "命令组" : command.description;
  const role = command.requiredRole ? ` · ${commandPermissionRoleText(command.requiredRole)}` : "";
  return suffix ? `${command.pathText} · ${suffix}${role}` : `${command.pathText}${role}`;
}

function commandPermissionCommandOptions(commands) {
  const groups = [
    { pathText: "*", description: "普通用户命令组", optionKind: "GROUP", defaultRole: "USER" },
    { pathText: "*", description: "目标管理命令组", optionKind: "GROUP", defaultRole: "MANAGER" },
    { pathText: "*", description: "全部命令", optionKind: "GROUP", defaultRole: "ADMIN" },
    { pathText: "filter *", description: "过滤命令组", optionKind: "GROUP", defaultRole: "MANAGER" },
    { pathText: "link *", description: "链接解析命令组", optionKind: "GROUP", defaultRole: "MANAGER" }
  ];
  const exactCommands = (Array.isArray(commands) ? commands : []).map(command => Object.assign({}, command, {
    optionKind: "COMMAND"
  }));
  return groups.concat(exactCommands).concat([
    { pathText: "__manual__", description: "手动输入", optionKind: "MANUAL" }
  ]);
}

function refreshCommandField() {
  const raw = $("permCommandPath").value;
  $("permCommandManualWrap").hidden = raw !== "__manual__";
  const selected = selectedPermissionCommandOption();
  const exactCommand = selected.kind === "COMMAND";
  $("permRoleWrap").hidden = exactCommand;
  if (exactCommand) {
    const requiredRole = selected.requiredRole || "USER";
    $("permRole").value = requiredRole;
    $("permCommandRoleHint").textContent = `该命令固定需要${commandPermissionRoleText(requiredRole)}权限。${commandPermissionRoleDescription(requiredRole)}`;
    return;
  }
  const defaultRole = selected.defaultRole || "MANAGER";
  if (["USER", "MANAGER", "ADMIN"].includes(defaultRole)) $("permRole").value = defaultRole;
  refreshPermissionRoleHint();
}

function permissionCommandPathValue() {
  return $("permCommandPath").value === "__manual__" ? $("permCommandManual").value.trim() : $("permCommandPath").value;
}

function selectedPermissionCommandOption() {
  const select = $("permCommandPath");
  const option = select && select.selectedOptions && select.selectedOptions[0];
  return {
    kind: option && option.dataset.kind || "",
    requiredRole: option && option.dataset.requiredRole || "",
    defaultRole: option && option.dataset.defaultRole || ""
  };
}

function refreshPermissionRoleHint() {
  const role = $("permRole") && $("permRole").value || "MANAGER";
  $("permCommandRoleHint").textContent = commandPermissionRoleDescription(role);
}

function commandPermissionRoleDescription(role) {
  if (role === "ADMIN") return "系统管理员：可执行系统级指令，例如登录来源账号、查看系统状态和停止主程序。";
  if (role === "MANAGER") return "目标管理员：可管理匹配目标内的订阅、过滤、主题和链接解析配置。";
  return "普通用户：只能执行查询和安全类指令，例如帮助、列表、手动解析和查看配置。";
}

function permissionPlatformValue() {
  return $("permPlatform").value === "__manual__" ? $("permPlatformManual").value.trim() : $("permPlatform").value;
}

function setPermissionAdvancedFields(target) {
  $("permScopeId").value = target && target.scopeId || "*";
  $("permThreadId").value = target && target.threadId || "*";
  $("permBotAccountId").value = "*";
  $("permTargetId").value = target && target.externalId || "*";
}

function selectedPermissionTargetCandidate(candidates) {
  if (!$("permTargetCandidateWrap") || $("permTargetCandidateWrap").hidden) return null;
  const input = document.querySelector(`input[name="permTargetCandidate"]:checked`);
  const index = input ? Number(input.dataset.index) : -1;
  return index >= 0 ? candidates[index] || null : null;
}

function refreshPermissionSenderField(candidates) {
  const kind = $("permTargetKind") && $("permTargetKind").value || "*";
  const target = selectedPermissionTargetCandidate(candidates);
  const senderWrap = $("permSenderWrap");
  const senderInput = $("permSenderId");
  const hint = $("permSenderHint");
  if (!senderWrap || !senderInput || !hint) return;
  const specificUserTarget = kind === "USER" && !!target;
  if (specificUserTarget) {
    senderInput.value = target.externalId || "";
    senderInput.dataset.autoUserTarget = "true";
    senderWrap.hidden = true;
    hint.textContent = "用户目标中发送者就是该用户，已自动使用目标 ID 作为发送者 ID。";
    return;
  }
  senderWrap.hidden = false;
  if (senderInput.dataset.autoUserTarget === "true") {
    senderInput.value = "";
    senderInput.dataset.autoUserTarget = "false";
  }
  hint.textContent = kind === "GROUP"
    ? "群组目标中，发送者 ID 填 * 表示匹配这个群内所有发指令的人。"
    : "";
}

function collectCommandPermissionRule(targetCandidates) {
  const commandPath = permissionCommandPathValue() || "*";
  if ($("permCommandPath").value === "__manual__" && commandPath === "*") throw new Error("请填写命令路径");
  const platformId = permissionPlatformValue() || "*";
  if ($("permPlatform").value === "__manual__" && platformId === "*") throw new Error("请填写平台 ID");
  const rawKind = $("permTargetKind").value || "*";
  const candidate = selectedPermissionTargetCandidate(targetCandidates);
  const targetId = platformId === "*" || rawKind === "*"
    ? "*"
    : (candidate ? candidate.externalId : $("permTargetId").value.trim() || "*");
  const senderId = $("permSenderId").value.trim();
  if (!senderId) throw new Error("请填写发送者 ID，或使用 * 表示全部发送者");
  const selectedCommand = selectedPermissionCommandOption();
  const role = selectedCommand.kind === "COMMAND"
    ? (selectedCommand.requiredRole || "USER")
    : ($("permRole").value || "MANAGER");
  if (senderId === "*" && role === "ADMIN") throw new Error("系统管理员规则不能匹配全部发送者");
  return normalizeCommandPermissionRule({
    commandPath,
    platformId,
    targetKind: rawKind === "*" ? null : rawKind,
    targetId,
    scopeId: $("permScopeId").value.trim() || "*",
    threadId: $("permThreadId").value.trim() || "*",
    botAccountId: $("permBotAccountId").value.trim() || "*",
    senderId,
    role
  });
}

function displayConfigValue(raw) {
  return raw === null || raw === undefined ? "" : (typeof raw === "object" ? JSON.stringify(raw, null, 2) : String(raw));
}

function collectConfigField(field) {
  const node = configInputFor(field);
  if (!node) return null;
  if (field.type === "BOOLEAN") return node.checked;
  if (field.type === "NUMBER") return Number(node.value || 0);
  if (field.component === "TEXT_LIST") return configTextListValue(node.value);
  if (field.type === "JSON") return node.value.trim() ? JSON.parse(node.value) : null;
  return node.value;
}
