const kindLabels = { "": "不限会话", GROUP: "群聊", USER: "私聊" };
const memoryStates = { active: "有效", expired: "已过期", suspended: "不生效" };
const rowIcons = {
  edit: '<path d="M21.17 6.81a1 1 0 0 0-3.98-3.98L4.82 15.2a2 2 0 0 0-.5.88L3 21l4.92-1.32a2 2 0 0 0 .88-.5zM15 5l4 4"/>',
  delete: '<path d="M3 6h18M8 6V4a1 1 0 0 1 1-1h6a1 1 0 0 1 1 1v2M5 6l1 13a2 2 0 0 0 2 2h8a2 2 0 0 0 2-2l1-13m-9 4v7m4-7v7"/>',
  view: '<path d="M2.06 12.35a1 1 0 0 1 0-.7 10.75 10.75 0 0 1 19.88 0 1 1 0 0 1 0 .7 10.75 10.75 0 0 1-19.88 0"/><circle cx="12" cy="12" r="3"/>',
};
const weekdayLabels = ["周一", "周二", "周三", "周四", "周五", "周六", "周日"];
const maxImages = 20;
const maxAliases = 20;
const maxKeywordLength = 160;
const durationUnits = [[86400, "天"], [3600, "小时"], [60, "分钟"], [1, "秒"]];
const uploadIcon = `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" x2="12" y1="3" y2="15"/></svg>`;
let data;
let platforms = new Map([["*", "全部平台"]]);
let candidatePlatforms = new Map();

export async function mount(ctx) {
  const { root } = ctx;
  data = undefined;
  bindKeywordTabs(root);
  bindKeywordSettings(root);
  root.querySelector("[data-keyword-search]").addEventListener("input", () => renderDefinitions(ctx));
  root.querySelector("[data-keyword-rule-type]").addEventListener("change", () => renderDefinitions(ctx));
  root.querySelector("[data-keyword-memory-search]").addEventListener("input", () => renderOverrides(ctx));
  root.querySelector("[data-keyword-memory-state]").addEventListener("change", () => renderOverrides(ctx));
  for (const selector of ["[data-keyword-definitions]", "[data-keyword-overrides]"]) {
    root.querySelector(selector).innerHTML = ctx.ui.loadingRow("正在读取…");
  }
  try {
    await refresh(ctx);
  } catch (_) { /* 初次加载的错误在列表中显示。 */ }
}

export async function handleAction(ctx, { action, id, button }) {
  switch (action) {
    case "refresh-keywords": {
      if (button.hasAttribute("aria-busy")) return true;
      button.setAttribute("aria-busy", "true");
      button.setAttribute("aria-disabled", "true");
      try {
        await refresh(ctx, true);
      } finally {
        button.removeAttribute("aria-busy");
        button.removeAttribute("aria-disabled");
      }
      return true;
    }
    case "configure-keyword-memory":
      await ctx.setPage("configs", { configId: "main", configFieldPath: "keywordMemory.prefixes" });
      return true;
    case "configure-dynamic-replies":
      await ctx.setPage("configs", { configId: "main", configFieldPath: "dynamicReplies" });
      return true;
    case "add-keyword":
      editDefinition(ctx, {}, button);
      return true;
    case "edit-keyword": {
      const row = data?.definitions.find(item => item.definition.id === Number(id));
      if (row) editDefinition(ctx, row.definition, button);
      return true;
    }
    case "view-keyword-override": {
      const row = data?.overrides.find(item => item.override.id === Number(id));
      if (row && !row.expired) showOverride(ctx, row, button);
      return true;
    }
    case "reset-keyword-rules-filter":
    case "reset-keyword-memory-filter": {
      const memory = action === "reset-keyword-memory-filter";
      const input = ctx.root.querySelector(memory ? "[data-keyword-memory-search]" : "[data-keyword-search]");
      input.value = "";
      ctx.root.querySelector(memory ? "[data-keyword-memory-state]" : "[data-keyword-rule-type]").value = "";
      if (memory) renderOverrides(ctx);
      else renderDefinitions(ctx);
      input.focus();
      return true;
    }
    case "delete-keyword": {
      const row = data?.definitions.find(item => item.definition.id === Number(id));
      if (!row) return true;
      if (await ctx.ui.confirmDanger("删除关键词", "规则和它的所有会话记忆将一并删除，无法撤销。", {
        heading: `删除「${row.definition.keyword}」？`, confirmText: "删除规则",
      })) {
        const result = await ctx.api(`/keyword-responses/${id}`, { method: "DELETE" });
        ctx.ui.notify(result.message);
        await refresh(ctx);
      }
      return true;
    }
    case "delete-keyword-override":
      if (await ctx.ui.confirmDanger("清除会话记忆", "只清除此会话的记忆，不影响其他会话。清除后使用默认回复；未设置默认回复时不发送过期提示。", { confirmText: "清除记忆" })) {
        const result = await ctx.api(`/keyword-response-overrides/${id}`, { method: "DELETE" });
        ctx.ui.notify(result.message);
        await refresh(ctx);
      }
      return true;
    default:
      return false;
  }
}

function selectKeywordView(root, view) {
  root.querySelectorAll("[data-keyword-view]").forEach(tab => {
    const selected = tab.dataset.keywordView === view;
    tab.classList.toggle("active", selected);
    tab.setAttribute("aria-selected", String(selected));
    tab.tabIndex = selected ? 0 : -1;
    root.querySelector(`#${tab.getAttribute("aria-controls")}`).hidden = !selected;
  });
}

function bindKeywordTabs(root) {
  const tabs = Array.from(root.querySelectorAll("[data-keyword-view]"));
  for (const [index, tab] of tabs.entries()) {
    tab.addEventListener("click", () => selectKeywordView(root, tab.dataset.keywordView));
    tab.addEventListener("keydown", event => {
      const positions = { ArrowLeft: (index + tabs.length - 1) % tabs.length, ArrowRight: (index + 1) % tabs.length, Home: 0, End: tabs.length - 1 };
      const next = tabs[positions[event.key]];
      if (!next) return;
      event.preventDefault();
      selectKeywordView(root, next.dataset.keywordView);
      next.focus();
    });
  }
}

function bindKeywordSettings(root) {
  const settings = root.querySelector("[data-keyword-settings]");
  root.addEventListener("click", event => {
    if (settings.open && (!settings.contains(event.target) || event.target.closest("[data-action]"))) settings.open = false;
  });
  settings.addEventListener("focusout", event => {
    if (event.relatedTarget && !settings.contains(event.relatedTarget)) settings.open = false;
  });
  settings.addEventListener("keydown", event => {
    if (event.key !== "Escape" || !settings.open) return;
    event.preventDefault();
    event.stopPropagation();
    settings.open = false;
    settings.querySelector("summary").focus();
  });
}

async function refresh(ctx, reloadPlatforms = false) {
  const request = ctx.beginPageRequest(ctx.page);
  const current = () => ctx.isCurrentPageRequest(request) && ctx.root.isConnected;
  let response, availablePlatforms;
  try {
    [response, availablePlatforms] = await Promise.all([
      ctx.api("/keyword-responses"), ctx.ui.loadSubscriberTargetPlatforms(reloadPlatforms),
    ]);
  } catch (error) {
    if (!current()) return;
    if (!data) {
      const failed = `<div class="keyword-empty" role="status">${ctx.ui.esc(error.message || "读取关键词失败")}</div>`;
      for (const selector of ["[data-keyword-definitions]", "[data-keyword-overrides]"]) ctx.root.querySelector(selector).innerHTML = failed;
    }
    throw error;
  }
  if (!current()) return;
  data = response;
  platforms = new Map([["*", "全部平台"]]);
  candidatePlatforms = new Map(availablePlatforms.map(({ platformId, supportedTypes }) => [platformId, supportedTypes || []]));
  for (const { platformId, pluginName } of availablePlatforms) platforms.set(platformId, pluginName || platformId);
  for (const { definition } of data.definitions) {
    if (!platforms.has(definition.platformId)) platforms.set(definition.platformId, definition.platformId);
  }
  const { fmtBytes } = ctx.ui;
  renderDefinitions(ctx);
  renderOverrides(ctx);
  ctx.root.querySelector('[data-keyword-count="rules"]').textContent = data.definitions.length;
  ctx.root.querySelector('[data-keyword-count="memory"]').textContent = data.overrides.length;
  ctx.root.querySelector("[data-keyword-media-usage]").textContent = `图片库 ${fmtBytes(data.mediaBytesUsed)} / ${fmtBytes(data.mediaQuotaBytes)}`;
}

function renderDefinitions(ctx) {
  if (!data) return;
  const { root, ui } = ctx;
  const type = root.querySelector("[data-keyword-rule-type]").value;
  const rows = filterKeywordRows(data.definitions, root.querySelector("[data-keyword-search]").value,
    ({ definition }) => !type || Boolean(definition.memory) === (type === "dynamic"),
    ({ definition }) => [definition.keyword, ...(definition.aliases || []), definition.targetId, definition.platformId, platformLabel(definition.platformId)]);
  root.querySelector("[data-keyword-summary]").textContent = keywordListCount(rows.length, data.definitions.length);
  root.querySelector("[data-keyword-definitions]").innerHTML = rows.length ? keywordTableHtml(ui, rows, [
    ["关键词", "main", ({ definition }) => keywordRowTitle(ui, definition.keyword, definition.memory ? "动态" : "静态",
      definition.memory ? "dynamic" : "neutral", definition.aliases)],
    ["触发范围", "scope", ({ definition }) => ui.cell(
      `${platformLabel(definition.platformId)} · ${kindLabel(scopeKind(definition), ui.label)}`,
      [definition.targetId === "*" ? "" : `目标 ID：${definition.targetId}`, definition.requireBotMention ? "需 @Bot" : ""].filter(Boolean).join(" · "),
    )],
    ["后台回复", "detail", ({ definition, overrideCount }) => keywordReplyCell(ui, definition, overrideCount)],
    ["操作", "actions", ({ definition }) => `<div class="keyword-row-actions">
      ${keywordRowButton(ui, "edit", "edit-keyword", definition.id, "编辑关键词")}
      ${keywordRowButton(ui, "delete", "delete-keyword", definition.id, "删除关键词")}
    </div>`],
  ]) : keywordEmptyHtml(data.definitions.length, "关键词规则", "reset-keyword-rules-filter", "静态关键词使用固定回复，动态关键词可用会话记忆覆盖默认回复。");
}

function renderOverrides({ root, ui }) {
  if (!data) return;
  const state = root.querySelector("[data-keyword-memory-state]").value;
  const rows = filterKeywordRows(data.overrides, root.querySelector("[data-keyword-memory-search]").value,
    row => !state || keywordMemoryState(row) === state,
    ({ keyword, override }) => [keyword, override.targetId, override.platformId, platformLabel(override.platformId)]);
  root.querySelector("[data-keyword-memory-summary]").textContent = keywordListCount(rows.length, data.overrides.length);
  root.querySelector("[data-keyword-overrides]").innerHTML = rows.length ? keywordTableHtml(ui, rows, [
    ["关键词与目标", "main", row => {
      const { keyword, override } = row;
      const status = keywordMemoryState(row);
      return `${keywordRowTitle(ui, keyword, memoryStates[status], status)}<span class="sub-line">${ui.esc(`${platformLabel(override.platformId)} · ${kindLabel(override.targetKind, ui.label)} · ${override.targetId}`)}</span>`;
    }],
    ["到期时间", "scope", ({ override }) => ui.cell(ui.fmtTime(override.expiresAtEpochSeconds))],
    ["最近保存", "detail", ({ override, expired }) => expired ? ui.cell("–") : ui.cell(override.editorId, ui.fmtTime(override.updatedAtEpochSeconds))],
    ["操作", "actions", ({ override, expired }) => `<div class="keyword-row-actions">
      ${expired ? "" : keywordRowButton(ui, "view", "view-keyword-override", override.id, "查看会话记忆")}
      ${keywordRowButton(ui, "delete", "delete-keyword-override", override.id, "清除会话记忆")}
    </div>`],
  ]) : keywordEmptyHtml(data.overrides.length, "会话记忆", "reset-keyword-memory-filter", "只有动态关键词可以保存会话记忆，支持文字和图片。");
}

function filterKeywordRows(rows, query, accepts, fields) {
  const terms = query.trim().toLowerCase().split(/\s+/).filter(Boolean);
  return rows.filter(row => {
    if (!accepts(row)) return false;
    if (!terms.length) return true;
    const searchable = fields(row).filter(Boolean).map(value => String(value).toLowerCase());
    return terms.every(term => searchable.some(value => value.includes(term)));
  });
}

function keywordMemoryState({ expired, suspended }) { return expired ? "expired" : suspended ? "suspended" : "active"; }
function keywordListCount(count, total) { return count === total ? `共 ${total} 条` : `显示 ${count} / ${total} 条`; }

function keywordEmptyHtml(total, label, resetAction, description) {
  return `<div class="keyword-empty"><div role="status"><strong>${total ? `没有匹配的${label}` : `暂无${label}`}</strong>
    ${total ? "" : `<p class="keyword-hint">${description}</p>`}</div>
    ${total ? `<button type="button" class="secondary compact" data-action="${resetAction}">清除筛选</button>` : ""}</div>`;
}

function keywordTableHtml({ esc }, rows, columns) {
  return `<div class="table-wrap keyword-table-wrap"><table class="keyword-table" role="table"><thead role="rowgroup"><tr role="row">${columns.map(([title, column]) => `<th scope="col" role="columnheader" class="keyword-col-${column}">${esc(title)}</th>`).join("")}</tr></thead>
    <tbody role="rowgroup">${rows.map(row => `<tr role="row">${columns.map(([title, column, render]) => `<td role="cell" class="keyword-col-${column}">${column === "scope" || column === "detail" ? `<span class="keyword-cell-label" aria-hidden="true">${esc(title)}</span>` : ""}${render(row)}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
}

function keywordRowTitle({ esc, attr }, keyword, label, tone, aliases = []) {
  const shown = aliases.slice(0, 2);
  return `<div class="keyword-row-title"><strong>${esc(keyword)}</strong><span class="keyword-badge is-${tone}">${esc(label)}</span></div>
    ${shown.length ? `<span class="sub-line keyword-row-aliases" title="${attr(`别名：${aliases.join("、")}`)}">别名：${esc(shown.join("、"))}${aliases.length > shown.length ? ` +${aliases.length - shown.length}` : ""}</span>` : ""}`;
}

function keywordReplyCell({ esc, attr }, definition, overrideCount) {
  const text = textItems(definition.defaultBatches).join(" ").replace(/\s+/g, " ").trim();
  const count = imageItems(definition.defaultBatches).length;
  const content = text ? (text.length > 160 ? `${text.slice(0, 160)}…` : text) : count ? `${count} 张图片` : definition.memory ? "未设置默认回复" : "未设置固定回复";
  const meta = [text && count ? `${count} 张图片` : "", definition.memory && overrideCount ? `${overrideCount} 条有效记忆` : ""].filter(Boolean).join(" · ");
  return `<span class="keyword-reply-preview${!text && !count ? " is-empty" : ""}" title="${attr(content)}">${esc(content)}</span>${meta ? `<span class="sub-line">${esc(meta)}</span>` : ""}`;
}

function keywordRowButton({ attr }, icon, action, id, label) {
  return `<button type="button" class="ghost keyword-tool-button${icon === "delete" ? " keyword-delete-button" : ""}" data-action="${action}" data-id="${attr(id)}" title="${attr(label)}" aria-label="${attr(label)}">
    <svg class="keyword-icon" viewBox="0 0 24 24" aria-hidden="true">${rowIcons[icon]}</svg></button>`;
}

function keywordEditorHtml(ui, definition) {
  const { esc, attr } = ui;
  const type = definition.memory ? "DYNAMIC" : "STATIC";
  const expiry = definition.memory?.expiry;
  const duration = durationForEditor(expiry?.seconds ?? 604800);
  const selectedKind = keywordScopeOption(definition);
  const kindOptions = Object.entries(kindLabels);
  if (selectedKind === "KEEP") kindOptions.push(["KEEP", "保留原范围"]);
  const option = (value, text, selected) => `<option value="${attr(value)}"${value === selected ? " selected" : ""}>${esc(text)}</option>`;
  const field = (label, name, control, extra = "") => `<div class="field ${extra}"><label for="${name}">${label}</label>${control}</div>`;
  const segments = (name, label, choices, selected, hintId) => `<div class="keyword-mode-row">
    <span class="keyword-field-label" id="${name}Label">${label}</span>
    <div class="keyword-segments" role="radiogroup" aria-labelledby="${name}Label"${hintId ? ` aria-describedby="${hintId}"` : ""}>${choices.map(([value, text]) => `
      <label><input name="${name}" type="radio" value="${value}"${value === selected ? " checked" : ""}><span>${text}</span></label>`).join("")}</div>
  </div>`;
  return `<form class="keyword-editor" data-keyword-editor novalidate>
    <div class="field">
      ${segments("keywordType", "关键词类型", [["STATIC", "静态关键词"], ["DYNAMIC", "动态关键词"]], type, "keywordTypeHint")}
      <p id="keywordTypeHint" class="keyword-hint"></p>
    </div>
    <div class="keyword-field-grid">
      ${field("关键词", "keywordName", `<input id="keywordName" maxlength="${maxKeywordLength}" value="${attr(definition.keyword || "")}" placeholder="例如：本周直播表" required autocomplete="off">`)}
      ${field("别名 <span class=\"keyword-optional\">选填</span>", "keywordAlias", `<div class="keyword-alias-entry">
        <input id="keywordAlias" maxlength="${maxKeywordLength}" placeholder="例如：直播表" aria-describedby="keywordAliasHint" autocomplete="off">
        <button type="button" class="secondary keyword-add-alias" data-keyword-add-alias title="添加别名" aria-label="添加别名" disabled>+</button>
      </div><ul class="keyword-alias-list" data-keyword-aliases aria-label="已添加的别名"></ul>
      <p id="keywordAliasHint" class="keyword-hint">可添加多个别名，与关键词触发同一条规则。</p>`)}
    </div>
    <details class="keyword-scope">
      <summary><span>触发设置</span><span class="keyword-scope-value" data-keyword-scope-summary></span></summary>
      <div class="keyword-field-grid keyword-scope-fields">
        ${field("平台", "keywordPlatform", `<select id="keywordPlatform">${Array.from(platforms, ([value, name]) => option(value, name, definition.platformId || "*")).join("")}</select>`)}
        ${field("会话类型", "keywordKind", `<select id="keywordKind">${kindOptions.map(([value, name]) => option(value, name, selectedKind)).join("")}</select>`)}
        ${keywordTargetPickerHtml(ui, definition)}
        <div class="field full">
          <label class="keyword-toggle"><input id="keywordMention" type="checkbox" role="switch" aria-describedby="keywordMentionHint"${definition.requireBotMention ? " checked" : ""}><span aria-hidden="true"></span>仅 @Bot 时触发</label>
          <p id="keywordMentionHint" class="keyword-hint"></p>
        </div>
      </div>
    </details>
    <section class="keyword-editor-section" aria-labelledby="keywordReplyLabel">
      <div class="keyword-section-head"><h3 id="keywordReplyLabel" data-keyword-reply-label>固定回复</h3><span id="keywordReplyHint" class="keyword-hint"></span></div>
      ${field("回复文字", "keywordText", `<textarea id="keywordText" rows="3" placeholder="填写 Bot 要发送的文字" aria-describedby="keywordReplyHint">${esc(textItems(definition.defaultBatches).join("\n"))}</textarea>`)}
      <div class="keyword-upload" data-keyword-dropzone>
        <input id="keywordImages" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden>
        <button type="button" class="secondary keyword-upload-button" data-keyword-add-image title="PNG、JPEG、GIF、WebP">${uploadIcon}<span>添加图片</span></button>
        <span class="keyword-optional" data-keyword-image-count aria-live="polite"></span>
      </div>
      <div class="keyword-upload-status" data-keyword-upload-status role="status" hidden></div>
      <ul class="keyword-attachment-list" data-keyword-image-list aria-label="回复图片"></ul>
    </section>
    <section class="keyword-editor-section" aria-labelledby="keywordMemoryLabel" data-keyword-memory-fields hidden>
      <div class="keyword-section-head"><h3 id="keywordMemoryLabel">会话记忆</h3><span class="keyword-hint" data-keyword-memory-scope hidden></span></div>
      ${segments("keywordExpiry", "记忆到期方式", [["AFTER_SAVE", "保存后计时"], ["WEEKLY", "每周固定时间"]], expiry?.type || "AFTER_SAVE", "keywordExpiryHint")}
      <div class="field" data-expiry-field="AFTER_SAVE">
        <label for="keywordTtl">保存后有效时长</label>
        <div class="keyword-duration">
          <input id="keywordTtl" type="number" min="0" step="any" inputmode="decimal" value="${duration.amount}">
          <select id="keywordTtlUnit" aria-label="时长单位">${durationUnits.map(([seconds, name]) => option(seconds, name, duration.unit)).join("")}</select>
        </div>
      </div>
      <div class="keyword-field-grid keyword-weekly" data-expiry-field="WEEKLY" hidden>
        ${field("星期", "keywordExpiryDay", `<select id="keywordExpiryDay">${weekdayLabels.map((name, index) => option(index + 1, name, expiry?.dayOfWeek ?? 1)).join("")}</select>`)}
        ${field("时间", "keywordExpiryTime", `<input id="keywordExpiryTime" type="time" value="${attr(expiry?.time || "00:00")}">`)}
        ${field("时区", "keywordExpiryZone", `<input id="keywordExpiryZone" value="${attr(expiry?.zoneId || "Asia/Shanghai")}" placeholder="Asia/Shanghai" autocomplete="off" spellcheck="false">`, "keyword-zone")}
      </div>
      <p id="keywordExpiryHint" class="keyword-hint"></p>
      ${field("过期提示 <span class=\"keyword-optional\">选填</span>", "keywordExpired", `<textarea id="keywordExpired" maxlength="1000" rows="2" placeholder="例如：本周直播表已过期" aria-describedby="keywordExpiredHint">${esc(definition.memory?.expiredText || "")}</textarea>
        <p id="keywordExpiredHint" class="keyword-hint">当前会话的记忆已过期且没有默认回复时，再次触发关键词才会发送此提示。</p>`)}
      <div class="field">
        <label class="keyword-toggle"><input id="keywordAllMembers" type="checkbox" role="switch" aria-describedby="keywordAllMembersHint"${definition.memory?.allowAllMembersToUpdate ? " checked" : ""}><span aria-hidden="true"></span>允许所有成员更新记忆</label>
        <p id="keywordAllMembersHint" class="keyword-hint">关闭时仅项目管理员可更新。</p>
      </div>
    </section>
  </form>`;
}

function keywordTargetPickerHtml({ attr, messageTargetToolbarHtml, messageTargetManualPanelHtml }, definition) {
  const targetId = definition.targetId === "*" ? "" : definition.targetId || "";
  const modes = [["existing", "已有目标"], ["candidate", "从平台拉取"], ["manual", "手动填写"]];
  return `<div class="field full keyword-target">
    <span class="keyword-field-label">消息目标</span>
    <input type="hidden" id="keywordTarget" value="${attr(targetId)}">
    <div class="keyword-target-row">
      <span class="keyword-target-value" data-keyword-target-value></span>
      <div class="row-actions">
        <button type="button" class="secondary compact" data-keyword-target-clear hidden>清除</button>
        <button type="button" class="secondary compact" data-keyword-target-toggle aria-controls="keywordTargetPicker" aria-expanded="false">选择目标</button>
      </div>
    </div>
    <span class="keyword-optional" data-keyword-target-note role="status" hidden></span>
    <div id="keywordTargetPicker" class="keyword-target-picker" hidden>
      ${messageTargetToolbarHtml({
        tabsHtml: `<div class="keyword-segments" role="radiogroup" aria-label="目标来源">${modes.map(([value, label]) => `
          <label><input type="radio" name="keywordTargetSource" value="${value}"${value === "existing" ? " checked" : ""}><span>${label}</span></label>`).join("")}</div>`,
        searchId: "keywordTargetSearch",
      })}
      <div data-keyword-target-existing hidden>
        <div class="target-choice-list" data-keyword-existing-list></div>
        <button type="button" class="secondary compact" data-keyword-existing-retry hidden>重试</button>
      </div>
      <div data-keyword-target-candidate hidden>
        <div class="empty" data-keyword-target-unavailable hidden></div>
        <div data-keyword-target-available hidden>
          <div class="field-head keyword-target-candidate-head">
            <div class="field-title-line"><span class="keyword-field-label">可用目标</span><span id="keywordTargetStatus" class="field-inline-status" role="status"></span></div>
            <button type="button" id="keywordTargetRefresh" class="secondary compact choice-tool-button choice-refresh-button" hidden>刷新</button>
          </div>
          <div id="keywordTargetCandidates" class="target-choice-list"></div>
        </div>
      </div>
      <div data-keyword-target-manual hidden>${messageTargetManualPanelHtml("keywordTargetManual", { value: targetId, placeholder: "留空则不限目标" })}</div>
    </div>
  </div>`;
}

function editDefinition(ctx, definition, button) {
  const { openModal, closeModal } = ctx.ui;
  const id = definition.id || 0;
  const aliases = [...(definition.aliases || [])];
  const images = imageItems(definition.defaultBatches).map(item => ({ uri: item.image.uri }));
  const requestController = new AbortController();
  const { signal } = requestController;
  let form;
  let attachments;
  let closeTargetPicker;
  const submit = () => {
    if (attachments.uploading) return;
    const { keywordName, keywordText, keywordType, keywordAlias, keywordKind, keywordPlatform, keywordTarget, keywordMention,
      keywordExpiry, keywordTtl, keywordTtlUnit, keywordExpiryDay, keywordExpiryTime, keywordExpiryZone, keywordAllMembers, keywordExpired } = form.elements;
    clearKeywordError(form);
    const keyword = keywordName.value.trim();
    const fail = (input, message) => showKeywordError(form, input, message);
    if (!keyword) return fail(keywordName, "请填写关键词");
    let allAliases;
    try {
      allAliases = updatedAliases(keyword, aliases, [keywordAlias.value]);
    } catch (error) {
      return fail(keywordAlias, error.message);
    }
    const text = keywordText.value.trim();
    let memory = null;
    if (keywordType.value === "STATIC") {
      if (!text && !images.length) return fail(keywordText, "请填写回复文字或添加图片");
    } else {
      let expiry;
      if (keywordExpiry.value === "AFTER_SAVE") {
        const seconds = durationSeconds(keywordTtl.value, keywordTtlUnit.value);
        if (seconds === null) return fail(keywordTtl, "请输入有效的时长（至少 1 秒）");
        expiry = { type: "AFTER_SAVE", seconds };
      } else {
        const time = keywordExpiryTime.value;
        const zoneId = keywordExpiryZone.value.trim();
        if (!time) return fail(keywordExpiryTime, "请选择到期时间");
        if (!zoneId) return fail(keywordExpiryZone, "请填写时区");
        expiry = { type: "WEEKLY", dayOfWeek: Number(keywordExpiryDay.value), time, zoneId };
      }
      memory = { expiry, allowAllMembersToUpdate: keywordAllMembers.checked, expiredText: keywordExpired.value.trim() };
    }
    return save({
      id, keyword, aliases: allAliases, requireBotMention: keywordMention.checked,
      platformId: keywordPlatform.value,
      targetId: keywordTarget.value.trim() || "*",
      ...keywordScopeFields(definition, keywordKind.value),
      defaultBatches: replyBatches(definition.defaultBatches, text, images),
      memory,
    });
  };
  async function save(request) {
    closeTargetPicker();
    const saved = await ctx.api("/keyword-responses", { method: "POST", body: JSON.stringify(request), signal });
    if (signal.aborted) return;
    let refreshed = true;
    try {
      await refresh(ctx);
    } catch (_) {
      refreshed = false;
    }
    if (signal.aborted) return;
    if (!id && ctx.root.isConnected) selectKeywordView(ctx.root, "rules");
    closeModal();
    ctx.ui.notify(refreshed ? `已保存「${saved.keyword}」` : "关键词已保存，列表未能刷新", !refreshed);
  }
  const confirm = document.getElementById("modalConfirm");
  openModal(id ? "编辑关键词" : "新增关键词", keywordEditorHtml(ctx.ui, definition), submit, {
    size: "keyword-editor-modal",
    confirmText: id ? "保存修改" : "创建关键词",
    loadingText: "保存中…",
    initialFocus: window.matchMedia("(pointer: coarse)").matches ? "#modalClose" : "#keywordName",
    returnFocus: () => button?.isConnected ? button : (
      ctx.root.querySelector(`[data-action="edit-keyword"][data-id="${id}"]`) || ctx.root.querySelector('[data-action="add-keyword"]')
    ),
    cleanup: () => {
      requestController.abort();
      confirm.disabled = false;
    },
  });
  form = document.querySelector("[data-keyword-editor]");
  bindKeywordAliases(ctx.ui, form, aliases);
  attachments = bindKeywordImages(ctx, form, images, confirm, signal);
  closeTargetPicker = bindKeywordTargetPicker(ctx, form, signal, bindKeywordFields(form, definition, ctx.ui.label));
  form.addEventListener("submit", event => event.preventDefault());
}

function bindKeywordFields(form, definition, label) {
  const { keywordType, keywordExpiry, keywordPlatform, keywordKind, keywordTarget, keywordMention } = form.elements;
  const memoryFields = form.querySelector("[data-keyword-memory-fields]");
  const expiryFields = Array.from(memoryFields.querySelectorAll("[data-expiry-field]"));
  const scopeSummary = form.querySelector("[data-keyword-scope-summary]");
  function sync() {
    const dynamic = keywordType.value === "DYNAMIC";
    const kind = keywordKind.value === "KEEP" ? scopeKind(definition) : keywordKind.value;
    const memoryUnavailable = ["USER", "WEBHOOK", "OTHER"].includes(kind);
    memoryFields.hidden = !dynamic;
    form.querySelector("#keywordTypeHint").textContent = dynamic
      ? "会话记忆有效时，优先回复该会话保存的内容。"
      : "固定回复只在后台编辑，不会过期。";
    form.querySelector("[data-keyword-reply-label]").textContent = dynamic ? "默认回复" : "固定回复";
    form.querySelector("#keywordReplyHint").textContent = dynamic ? "选填，设置后不会过期" : "文字和图片至少提供一项";
    form.querySelector("#keywordMentionHint").textContent = dynamic && !memoryUnavailable
      ? "开启后，触发回复或保存记忆时都需实际 @Bot。"
      : "开启后需在消息中实际 @Bot，仅输入名称不算。";
    const memoryScope = form.querySelector("[data-keyword-memory-scope]");
    memoryScope.hidden = !memoryUnavailable;
    memoryScope.textContent = kind === "USER" ? "私聊只使用默认回复，不保存记忆" : "当前会话类型不保存记忆";
    form.querySelector("#keywordExpiryHint").textContent = keywordExpiry.value === "WEEKLY"
      ? "在所选时区的下一个指定时间到期。修改到期设置不影响已保存的记忆。"
      : "从最近一次保存开始计时。修改到期设置不影响已保存的记忆。";
    expiryFields.forEach(field => { field.hidden = field.dataset.expiryField !== keywordExpiry.value; });
    const target = keywordTarget.value;
    const scope = [platformLabel(keywordPlatform.value), kindLabel(kind, label), target, keywordMention.checked ? "需 @Bot" : ""]
      .filter(Boolean).join(" · ");
    scopeSummary.textContent = scopeSummary.title = scope;
  }
  form.addEventListener("input", event => {
    if (event.target.hasAttribute("aria-invalid")) clearKeywordError(form);
  });
  form.addEventListener("change", event => {
    if (event.target.closest(".keyword-target")) return;
    if (event.target.matches('[name="keywordType"], [name="keywordExpiry"]')) clearKeywordError(form);
    sync();
  });
  sync();
  return sync;
}

function bindKeywordTargetPicker(ctx, form, signal, syncScope) {
  const { ui } = ctx;
  const { keywordPlatform: platform, keywordKind: kind, keywordTarget: targetId, keywordTargetSource: source,
    keywordTargetSearch: search, keywordTargetManual: manual } = form.elements;
  const picker = form.querySelector("#keywordTargetPicker");
  const searchWrap = search.closest(".target-picker-search");
  const value = form.querySelector("[data-keyword-target-value]");
  const toggle = form.querySelector("[data-keyword-target-toggle]");
  const clear = form.querySelector("[data-keyword-target-clear]");
  const existing = form.querySelector("[data-keyword-target-existing]");
  const existingList = existing.querySelector("[data-keyword-existing-list]");
  const retry = existing.querySelector("[data-keyword-existing-retry]");
  const available = form.querySelector("[data-keyword-target-available]");
  const unavailable = form.querySelector("[data-keyword-target-unavailable]");
  const refresh = form.querySelector("#keywordTargetRefresh");
  const status = form.querySelector("#keywordTargetStatus");
  const note = form.querySelector("[data-keyword-target-note]");
  const scopes = candidatePlatforms;
  const isAlive = () => form.isConnected && !signal.aborted;
  let existingTargets;
  let loadingExisting = false;
  let selected;
  let previousScope = [platform.value, kind.value];
  manual.maxLength = 160;

  const matchesScope = target => keywordTargetMatchesScope(target, platform.value, kind.value);
  const isSelected = target => target.externalId === targetId.value && target.platformId === platform.value && target.targetKind === kind.value;
  const fetchBlock = () => {
    if (kind.value === "KEEP") return "原会话范围不支持从平台拉取";
    if (platform.value === "*") return "请先选择平台";
    const types = scopes.get(platform.value);
    if (!types) return "当前平台无法拉取目标";
    if (types.length && !types.some(type => keywordTargetKindMatches(type, kind.value))) return "当前平台不支持此会话类型";
    return "";
  };
  const targetChoice = (target, index, inputName) => ui.messageTargetChoiceHtml({ ...target, accountId: undefined }, index, {
    inputName, inputType: "radio", checked: isSelected(target), showSources: false,
  });
  const showCandidateError = error => { status.textContent = error.message || "目标列表获取失败"; };
  const candidates = ui.createMessageTargetCandidateController({
    isActive: () => isAlive() && !picker.hidden && source.value === "candidate" && !fetchBlock(),
    listId: () => form.querySelector("#keywordTargetCandidates"),
    refreshId: () => refresh,
    searchId: () => search,
    fetchPromptId: "keywordTargetFetchPrompt",
    fetchPromptDescription: "",
    inputName: "keywordCandidateTarget",
    manual: false,
    platformId: () => platform.value,
    targetKind: () => kind.value,
    filterCandidates: items => items.filter(matchesScope),
    emptyText: "当前范围内没有可选目标",
    filteredEmptyStatus: "",
    setStatus: text => { status.textContent = text; },
    renderCandidate: (target, index) => targetChoice(target, index, "keywordCandidateTarget"),
    bindInputs: (list, targets) => bindChoices(list, targets),
    handleError: showCandidateError,
  });

  function updateTarget() {
    const id = targetId.value;
    const target = id && (selected && isSelected(selected) ? selected : existingTargets?.find(isSelected));
    value.textContent = value.title = target?.name && target.name !== id ? `${target.name} · ${id}` : id || "所选范围内的全部目标";
    clear.hidden = !id;
    syncToggle();
    syncScope();
  }
  function syncToggle() {
    toggle.setAttribute("aria-expanded", String(!picker.hidden));
    toggle.textContent = !picker.hidden ? "收起" : targetId.value ? "更换目标" : "选择目标";
  }
  function setOpen(open) {
    picker.hidden = !open;
    syncToggle();
  }
  function setNote(text) {
    note.textContent = text;
    note.hidden = !text;
  }
  function clearTarget() {
    selected = null;
    targetId.value = manual.value = "";
    updateTarget();
  }
  function choose(target) {
    if (!Array.from(platform.options).some(option => option.value === target.platformId)) {
      platform.add(new Option(platformLabel(target.platformId), target.platformId));
    }
    platform.value = target.platformId;
    kind.value = target.targetKind;
    previousScope = [platform.value, kind.value];
    targetId.value = manual.value = target.externalId;
    selected = target;
    search.value = "";
    setNote("");
    setOpen(false);
    updateTarget();
    toggle.focus({ preventScroll: true });
  }
  function bindChoices(list, targets) {
    list.querySelectorAll('input[type="radio"]').forEach(input => {
      input.onclick = input.onchange = () => {
        const target = targets[Number(input.dataset.index)];
        if (isAlive() && !picker.hidden && input.checked && target && matchesScope(target)) choose(target);
      };
    });
  }
  function renderExisting() {
    if (!isAlive() || picker.hidden || source.value !== "existing" || !existingTargets) return;
    const targets = ui.filterMessageTargets(existingTargets.filter(matchesScope), search.value);
    existingList.innerHTML = targets.length ? targets.map((target, index) => targetChoice(target, index, "keywordExistingTarget")).join("")
      : `<div class="empty">${search.value.trim() ? "没有匹配的目标" : "当前范围内没有可选的已有目标"}</div>`;
    bindChoices(existingList, targets);
    void ctx.hydrateMediaImages(existingList);
  }
  async function showExisting() {
    if (existingTargets) return renderExisting();
    if (loadingExisting) return;
    loadingExisting = true;
    retry.hidden = true;
    existingList.innerHTML = ui.loadingRow("正在读取已有目标…");
    try {
      existingTargets = await ui.loadSubscriberTargets();
      if (!isAlive()) return;
      updateTarget();
      renderExisting();
    } catch (_) {
      if (!isAlive()) return;
      existingList.innerHTML = '<div class="empty">已有目标读取失败</div>';
      retry.hidden = false;
    } finally {
      loadingExisting = false;
    }
  }
  function switchSource() {
    if (!isAlive() || picker.hidden) return;
    const mode = source.value;
    for (const name of ["existing", "candidate", "manual"]) {
      form.querySelector(`[data-keyword-target-${name}]`).hidden = mode !== name;
    }
    searchWrap.hidden = mode === "manual";
    if (mode === "existing") void showExisting();
    if (mode === "candidate") {
      const reason = fetchBlock();
      available.hidden = !!reason;
      unavailable.hidden = !reason;
      unavailable.textContent = reason;
      if (!reason) candidates.showCachedOrPrompt().catch(showCandidateError);
    }
  }
  form.querySelectorAll('[name="keywordTargetSource"]').forEach(input => input.addEventListener("change", switchSource));
  for (const control of [platform, kind]) control.addEventListener("change", () => {
    const scope = [platform.value, kind.value];
    if (targetId.value && scope.some((part, index) => part !== previousScope[index])) {
      clearTarget();
      setNote("触发范围已更改，原目标已清除");
    }
    previousScope = scope;
    switchSource();
  });
  toggle.addEventListener("click", () => { setOpen(picker.hidden); switchSource(); });
  clear.addEventListener("click", () => {
    clearTarget();
    setNote("");
    setOpen(false);
    toggle.focus({ preventScroll: true });
  });
  manual.addEventListener("input", () => {
    selected = null;
    const id = manual.value.trim();
    targetId.value = id === "*" ? "" : id;
    setNote("");
    updateTarget();
  });
  refresh.addEventListener("click", () => candidates.refresh(true).catch(showCandidateError));
  retry.addEventListener("click", () => { void showExisting(); });
  search.addEventListener("input", () => {
    if (source.value === "existing") renderExisting();
    if (source.value === "candidate") candidates.search();
  });
  updateTarget();
  return () => setOpen(false);
}

function keywordTargetKindMatches(targetKind, kind) {
  return (targetKind === "GROUP" || targetKind === "USER") && (!kind || targetKind === kind);
}

function keywordTargetMatchesScope(target, platform, kind) {
  const { scopeId, threadId, externalId, platformId, targetKind } = target;
  // 关键词规则没有 scopeId / threadId，不能将带上级地址的目标静默扩大为同 ID 的所有会话。
  return !scopeId && !threadId && !!externalId && externalId.length <= 160 && externalId !== "*" &&
    !!platformId && platformId !== "*" &&
    (platform === "*" || platformId === platform) && keywordTargetKindMatches(targetKind, kind);
}

function clearKeywordError(form) {
  form.querySelector("#keywordFieldError")?.remove();
  const input = form.querySelector('[aria-errormessage="keywordFieldError"]');
  input?.removeAttribute("aria-invalid");
  input?.removeAttribute("aria-errormessage");
}

function showKeywordError(form, input, message) {
  clearKeywordError(form);
  const error = document.createElement("span");
  error.id = "keywordFieldError";
  error.className = "keyword-field-error";
  error.setAttribute("role", "alert");
  error.textContent = message;
  input.closest(".field").append(error);
  input.setAttribute("aria-invalid", "true");
  input.setAttribute("aria-errormessage", error.id);
  input.focus();
}

function bindKeywordAliases({ esc, attr }, form, aliases) {
  const { keywordName, keywordAlias: input } = form.elements;
  const list = form.querySelector("[data-keyword-aliases]");
  const add = form.querySelector("[data-keyword-add-alias]");
  function render() {
    list.innerHTML = aliases.map((alias, index) => `<li class="keyword-alias-chip">
      <span title="${attr(alias)}">${esc(alias)}</span><button type="button" class="ghost keyword-remove" data-keyword-remove-alias="${index}" title="移除别名" aria-label="移除别名 ${attr(alias)}">×</button>
    </li>`).join("");
    add.disabled = !input.value.trim();
  }
  function append(values) {
    try {
      aliases.splice(0, aliases.length, ...updatedAliases(keywordName.value, aliases, values));
    } catch (error) {
      showKeywordError(form, input, error.message);
      return;
    }
    clearKeywordError(form);
    input.value = "";
    render();
    input.focus({ preventScroll: true });
  }
  input.addEventListener("input", () => { add.disabled = !input.value.trim(); });
  input.addEventListener("keydown", event => {
    if (event.key !== "Enter" || event.isComposing) return;
    event.preventDefault();
    if (input.value.trim()) append([input.value]);
  });
  input.addEventListener("paste", event => {
    const pasted = event.clipboardData?.getData("text/plain") || "";
    if (!/[\r\n]/.test(pasted)) return;
    event.preventDefault();
    const text = input.value.slice(0, input.selectionStart) + pasted + input.value.slice(input.selectionEnd);
    append(text.split(/\r\n|[\r\n]/));
  });
  add.addEventListener("click", () => append([input.value]));
  list.addEventListener("click", event => {
    const remove = event.target.closest("[data-keyword-remove-alias]");
    if (!remove) return;
    const index = Number(remove.dataset.keywordRemoveAlias);
    aliases.splice(index, 1);
    clearKeywordError(form);
    render();
    (list.querySelectorAll("button")[Math.min(index, aliases.length - 1)] || input).focus({ preventScroll: true });
  });
  render();
}

function bindKeywordImages(ctx, form, images, confirm, signal) {
  const { esc, attr, mediaImage } = ctx.ui;
  const files = form.querySelector("#keywordImages");
  const zone = form.querySelector("[data-keyword-dropzone]");
  const add = form.querySelector("[data-keyword-add-image]");
  const state = form.querySelector("[data-keyword-upload-status]");
  const list = form.querySelector("[data-keyword-image-list]");
  const count = form.querySelector("[data-keyword-image-count]");
  let uploading = false;
  function syncControls() {
    count.textContent = `已添加 ${images.length} / ${maxImages} 张`;
    files.disabled = add.disabled = uploading || images.length >= maxImages;
    zone.setAttribute("aria-busy", String(uploading));
    list.querySelectorAll("button").forEach(button => { button.disabled = uploading; });
  }
  function renderImage(image, index) {
    const name = image.name || `图片 ${index + 1}`;
    list.insertAdjacentHTML("beforeend", `<li class="keyword-attachment">
      <div class="keyword-attachment-preview">${mediaImage(image.uri, "keyword-attachment-image", "admin", "IMAGE", { preview: false })}</div>
      <span class="keyword-attachment-name" title="${attr(name)}">${esc(name)}</span>
      <button type="button" class="secondary keyword-remove" data-keyword-remove-image${uploading ? " disabled" : ""} title="移除图片" aria-label="移除 ${attr(name)}">×</button>
    </li>`);
    void ctx.hydrateMediaImages(list.lastElementChild);
  }
  function showStatus(message, isError = false) {
    state.hidden = !message;
    state.textContent = message;
    state.classList.toggle("error", isError);
  }
  list.addEventListener("click", event => {
    const button = event.target.closest("[data-keyword-remove-image]");
    if (!button || uploading) return;
    const item = button.closest("li");
    const next = item.nextElementSibling || item.previousElementSibling;
    images.splice(Array.from(list.children).indexOf(item), 1);
    item.remove();
    showStatus("");
    syncControls();
    (next?.querySelector("button") || add).focus({ preventScroll: true });
  });
  add.addEventListener("click", () => files.click());
  files.addEventListener("change", () => {
    const selected = Array.from(files.files || []);
    files.value = "";
    void upload(selected);
  });
  form.addEventListener("dragover", event => {
    if (!event.dataTransfer?.types.includes("Files")) return;
    event.preventDefault();
    const active = !add.disabled && zone.contains(event.target);
    zone.classList.toggle("is-dragging", active);
    event.dataTransfer.dropEffect = active ? "copy" : "none";
  });
  zone.addEventListener("dragleave", event => {
    if (!zone.contains(event.relatedTarget)) zone.classList.remove("is-dragging");
  });
  form.addEventListener("drop", event => {
    if (!event.dataTransfer?.types.includes("Files")) return;
    event.preventDefault();
    zone.classList.remove("is-dragging");
    if (zone.contains(event.target)) void upload(Array.from(event.dataTransfer.files));
  });
  async function upload(selected) {
    if (uploading || signal.aborted || !selected.length || confirm.disabled) return;
    if (selected.length + images.length > maxImages) {
      showStatus(`最多可保存 ${maxImages} 张图片`, true);
      return;
    }
    const failures = [];
    uploading = true;
    confirm.disabled = true;
    syncControls();
    try {
      for (const [index, file] of selected.entries()) {
        if (signal.aborted) return;
        try {
          showStatus(`正在上传 ${index + 1} / ${selected.length}`);
          const uploaded = await ctx.api("/keyword-response-media", {
            method: "POST", headers: { "Content-Type": file.type || "application/octet-stream" }, body: file,
            signal,
          });
          if (signal.aborted) return;
          const image = { uri: uploaded.uri, name: file.name };
          images.push(image);
          renderImage(image, images.length - 1);
          count.textContent = `已添加 ${images.length} / ${maxImages} 张`;
        } catch (error) {
          if (signal.aborted) return;
          failures.push(`${file.name}：${error.message}`);
        }
      }
      showStatus(failures.join("；"), failures.length > 0);
      if (images.length && form.querySelector('#keywordText[aria-invalid="true"]')) clearKeywordError(form);
    } finally {
      uploading = false;
      if (!signal.aborted) {
        confirm.disabled = false;
        syncControls();
      }
    }
  }
  images.forEach(renderImage);
  syncControls();
  return { get uploading() { return uploading; } };
}

function showOverride(ctx, { keyword, override, suspended }, button) {
  const { esc, fmtTime, label, openModal } = ctx.ui;
  const images = imageItems(override.batches);
  const target = `${platformLabel(override.platformId)} · ${kindLabel(override.targetKind, label)} · ${override.targetId}`;
  openModal(`「${keyword}」会话记忆`, `<div class="keyword-override-preview">
    <dl class="keyword-override-meta">
      <dt>会话</dt><dd>${esc(target)}</dd>
      <dt>保存者</dt><dd>${esc(override.editorId || "–")}</dd>
      <dt>保存时间</dt><dd>${esc(fmtTime(override.updatedAtEpochSeconds))}</dd>
      <dt>到期时间</dt><dd>${esc(fmtTime(override.expiresAtEpochSeconds))}</dd>
    </dl>
    ${suspended ? '<p class="keyword-hint">这条记忆仍保留，但当前不会用于回复。</p>' : ""}
    ${textItems(override.batches).map(text => `<p>${esc(text)}</p>`).join("")}
    <div class="keyword-image-list">${images.map(item => thumbnail(ctx, item.image.uri)).join("")}</div>
  </div>`, null, { size: "medium", cancelText: "关闭", initialFocus: "#modalClose", returnFocus: button });
  void ctx.hydrateMediaImages(document.querySelector(".keyword-override-preview"));
}

function thumbnail(ctx, uri) {
  return ctx.ui.mediaImage(uri, "keyword-image-thumb", "admin", "IMAGE");
}

function imageItems(batches) {
  return (batches || []).flatMap(batch => batch.content).filter(item => item.type === "IMAGE" && item.image?.uri);
}

function textItems(batches) {
  return (batches || []).flatMap(batch => batch.content).filter(item => item.type === "TEXT" && item.fallbackText?.trim()).map(item => item.fallbackText);
}

function replyBatches(previous, text, images) {
  if (previous) {
    const previousImages = imageItems(previous);
    if (text === textItems(previous).join("\n").trim() &&
        images.length === previousImages.length && images.every(({ uri }, index) => uri === previousImages[index].image.uri)) {
      return previous;
    }
  }
  const content = text ? [{ type: "TEXT", fallbackText: text }] : [];
  for (const { uri } of images) content.push({ type: "IMAGE", fallbackText: "", image: { uri, kind: "IMAGE" } });
  return content.length ? [{ content }] : [];
}

function platformLabel(id) { return platforms.get(id) || id; }
function kindLabel(kind, label) { return kind === "PUBLIC" ? "原群组范围" : kindLabels[kind] ?? label(kind); }
function scopeKind(definition) { return definition.targetKind || (definition.allowGroups === false ? "USER" : definition.allowPrivateChats === false ? "PUBLIC" : ""); }
function keywordScopeOption(definition) {
  const kind = scopeKind(definition);
  return Object.hasOwn(kindLabels, kind) ? kind : "KEEP";
}
function keywordScopeFields(definition, selection) {
  // 不改会话类型时，保留已有规则的精确匹配条件（包括旧版的群组范围）。
  if (selection === keywordScopeOption(definition)) {
    return { targetKind: definition.targetKind || null, allowGroups: definition.allowGroups !== false, allowPrivateChats: definition.allowPrivateChats !== false };
  }
  return { targetKind: selection || null, allowGroups: selection !== "USER", allowPrivateChats: selection !== "GROUP" };
}
function updatedAliases(keyword, existing, added) {
  const aliases = [...existing, ...added.map(value => value.trim()).filter(Boolean)];
  if (aliases.length > maxAliases) throw new Error(`最多添加 ${maxAliases} 个别名`);
  if (aliases.some(alias => alias.length > maxKeywordLength)) throw new Error(`别名不能超过 ${maxKeywordLength} 个字符`);
  const normalize = value => value.trim().replace(/[A-Z]/g, char => char.toLowerCase());
  const names = [keyword, ...aliases].map(normalize);
  if (new Set(names).size !== names.length) throw new Error("关键词和别名不能重复");
  return aliases;
}

function durationForEditor(seconds) {
  const unit = durationUnits.find(([size]) => seconds % size === 0)?.[0] ?? 1;
  return { amount: seconds / unit, unit };
}

function durationSeconds(value, unit) {
  const seconds = Math.round(Number(value) * Number(unit));
  return Number.isSafeInteger(seconds) && seconds > 0 ? seconds : null;
}
