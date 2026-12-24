import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

async function loadPage(name, setup) {
  const source = await readFile(new URL(`../../main/resources/admin/pages/${name}.js`, import.meta.url), "utf8");
  const context = vm.createContext({});
  // Exercise the page's own functions without mounting unrelated DOM controls.
  vm.runInContext(source.replace(/^import .+;\r?$/gm, "").replace(/^export /gm, "") + "\n" + setup, context);
  return context;
}

test("Template filters exclude global scope and update purposes dynamically per platform", async () => {
  const page = await loadPage("configs", `
    globalThis.Event = class Event { constructor(type, options) { this.type = type; this.bubbles = options?.bubbles; } };
    globalThis.platformHandlers = {};
    globalThis.purposeHandlers = {};
    globalThis.platformSelect = {
      value: "",
      innerHTML: "",
      addEventListener(name, handler) { platformHandlers[name] = handler; },
    };
    globalThis.purposeSelect = {
      value: "",
      innerHTML: "",
      addEventListener(name, handler) { purposeHandlers[name] = handler; },
    };
    globalThis.rowsContainer = { innerHTML: "" };
    globalThis.hiddenInput = {
      value: JSON.stringify({
        platforms: [{ platformId: "heibox", templates: { link_parsing: { game: "{title} {score}" } } }],
      }),
      dispatchEvent() {},
    };
    root = { querySelector: selector => {
      if (selector === "#templateSetPlatform") return platformSelect;
      if (selector === "#templateSetPurpose") return purposeSelect;
      if (selector === "#templateSetRows") return rowsContainer;
      if (selector === "#cfg-template-set") return hiddenInput;
      return null;
    } };
    templateCatalog = {
      platforms: [
        { id: "bilibili", name: "Bilibili", loaded: true },
        { id: "heibox", name: "小黑盒社区", loaded: true },
      ],
      slots: [
        { platformId: "bilibili", purpose: "subscription", purposeLabel: "订阅推送", type: "dynamic", label: "动态", defaultTemplate: "{draw}" },
        { platformId: "bilibili", purpose: "manual_query", purposeLabel: "最新动态查询", type: "dynamic", label: "动态", defaultTemplate: "{draw}" },
        { platformId: "heibox", purpose: "subscription", purposeLabel: "订阅推送", type: "dynamic", label: "帖子", defaultTemplate: "{draw}" },
        { platformId: "heibox", purpose: "link_parsing", purposeLabel: "链接解析", type: "game", label: "游戏", defaultTemplate: "{draw}", pluginDeclared: true },
      ],
    };
    esc = attr = value => String(value ?? "");
    messageTemplateInlineText = value => value;
  `);
  await vm.runInContext("bindTemplateSet()", page);
  assert.doesNotMatch(page.platformSelect.innerHTML, /全局/);
  assert.match(page.platformSelect.innerHTML, /value=""[^>]*>全部平台</);
  assert.match(page.platformSelect.innerHTML, /小黑盒社区（1 项已改）/);
  assert.match(page.rowsContainer.innerHTML, /template-set-col-head/);
  assert.match(page.rowsContainer.innerHTML, /<span>用途<\/span>/);
  assert.match(page.rowsContainer.innerHTML, /<span>类型<\/span>/);
  assert.match(page.rowsContainer.innerHTML, /template-set-purpose-cell/);
  assert.match(page.rowsContainer.innerHTML, /data-purpose="subscription"/);
  assert.match(page.rowsContainer.innerHTML, /data-purpose="link_parsing"/);
  assert.match(page.rowsContainer.innerHTML, /template-set-type-cell/);
  assert.match(page.rowsContainer.innerHTML, /template-set-type-name/);
  assert.doesNotMatch(page.rowsContainer.innerHTML, /template-set-type-badge/);
  assert.doesNotMatch(page.rowsContainer.innerHTML, /data-action="restore-template-set"/);
  assert.match(page.rowsContainer.innerHTML, /游戏/);

  // 切换到 heibox：用途下拉框只能包含它申请的 subscription / link_parsing，不得出现 manual_query
  page.platformSelect.value = "heibox";
  page.platformHandlers.change();
  assert.match(page.purposeSelect.innerHTML, /value="subscription"/);
  assert.match(page.purposeSelect.innerHTML, /value="link_parsing"/);
  assert.doesNotMatch(page.purposeSelect.innerHTML, /manual_query/);

  // 筛选 link_parsing：仅显示游戏槽位并标记扩展和已自定义，且状态位于编辑按钮左侧
  page.purposeSelect.value = "link_parsing";
  page.purposeHandlers.change();
  assert.match(page.rowsContainer.innerHTML, /template-set-col-head no-purpose/);
  assert.doesNotMatch(page.rowsContainer.innerHTML, /<span>用途<\/span>/);
  assert.match(page.rowsContainer.innerHTML, /<span>类型<\/span>/);
  assert.match(page.rowsContainer.innerHTML, /游戏/);
  assert.match(page.rowsContainer.innerHTML, /扩展/);
  assert.match(page.rowsContainer.innerHTML, /已自定义/);
  assert.doesNotMatch(page.rowsContainer.innerHTML, /data-action="restore-template-set"/);
  assert.ok(
    page.rowsContainer.innerHTML.indexOf("已自定义") < page.rowsContainer.innerHTML.indexOf("data-action=\"edit-template-set\""),
    "已自定义徽章应位于编辑按钮左侧",
  );
  assert.doesNotMatch(page.rowsContainer.innerHTML, /帖子/);

  // 编辑弹窗内提供「恢复默认」按钮，点击后清除自定义模板并关闭弹窗
  vm.runInContext(`
    globalThis.modalCapture = null;
    globalThis.modalClosed = false;
    messageTemplateEditor = { editorHtml: () => "<div/>", editorValue: () => "", bindEditor() {} };
    openModal = (title, body, onSubmit, options) => { globalThis.modalCapture = { title, body, onSubmit, options }; };
    closeModal = () => { globalThis.modalClosed = true; };
    notify = () => {};
    openTemplateSetEditor("heibox", "link_parsing", "game");
  `, page);
  assert.equal(page.modalCapture.options.extraAction.label, "恢复默认");
  assert.equal(page.modalCapture.options.extraAction.disabled, false);
  page.modalCapture.options.extraAction.onClick();
  assert.equal(page.modalClosed, true);
  assert.deepEqual(JSON.parse(page.hiddenInput.value), { platforms: [] });

  // 头部筛选器应位于 config-composite-actions 内且只保留纯下拉框
  vm.runInContext(`
    globalThis.headerHtml = templateSetHtml(
      { values: { templates: {} } },
      { path: "templates", label: "消息模板", type: "JSON", description: "" },
    );
  `, page);
  assert.match(page.headerHtml, /config-composite-actions[\s\S]*id="templateSetPlatform"[\s\S]*id="templateSetPurpose"/);
  assert.doesNotMatch(page.headerHtml, /<label>来源平台/);
  assert.doesNotMatch(page.headerHtml, /<label>用途/);
});

test("Message template editor exposes slot extraFields without unknown-field warnings", async () => {
  const source = await readFile(new URL("../../main/resources/admin/assets/message-template-editor.js", import.meta.url), "utf8");
  const context = vm.createContext({});
  vm.runInContext(source.replace(/^export /gm, ""), context);
  const editor = context.createMessageTemplateEditor({
    esc: String,
    attr: String,
    document: {},
    catalog: { fields: [{ key: "title", label: "标题", group: "content", sampleValue: "示例标题" }] },
  });
  const slot = {
    platformId: "heibox",
    purpose: "link_parsing",
    purposeLabel: "链接解析",
    type: "game",
    label: "游戏",
    fields: ["title", "score"],
    extraFields: [{ key: "score", label: "评分", group: "stats", sampleValue: "9.6" }],
    sampleValues: { title: "深岩银河" },
    allowMentionAll: false,
  };
  const html = editor.editorHtml({ value: "{title} {score}", slot });
  assert.match(html, /评分/);
  assert.match(html, /深岩银河 9\.6/);
  assert.doesNotMatch(html, /未识别的字段/);
  assert.equal(editor.templateKindLabel(slot), "链接解析 · 游戏");
  assert.equal(editor.templateKindLabel("DYNAMIC"), "动态推送模板");
  assert.equal(editor.templateKindLabel("LIVE_STARTED"), "开播推送模板");
  assert.equal(editor.templateKindLabel("LINK_VIDEO"), "视频链接模板");
  assert.match(editor.editorHtml({ value: "{draw}", kind: "DYNAMIC" }), /动态推送模板/);
});

test("Short-link host list parses legacy multiline settings and serializes edited rows", async () => {
  const page = await loadPage("configs", "");
  assert.equal(vm.runInContext('JSON.stringify(parseShortUrlHostList(" b23.tv  \\n\\nbili2233.cn\\n"))', page), '["b23.tv","bili2233.cn"]');
  assert.equal(
    vm.runInContext('serializeShortUrlHostList([" example.cn ", "", "short.example"])', page),
    "example.cn\nshort.example",
  );
});

test("Short-link host list renders escaped rows and supports add and delete actions", async () => {
  const page = await loadPage("configs", `
    globalThis.Event = class Event { constructor(type, options) { this.type = type; this.bubbles = options?.bubbles; } };
    globalThis.CSS = { escape: String };
    globalThis.document = {};
    globalThis.createMessageTemplateEditor = () => ({});
    globalThis.testEscape = value => String(value).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;");
    globalThis.hidden = {
      value: "safe.example\\n<unsafe>",
      dataset: { configPath: "additionalShortUrlHosts" },
      dispatchEvent(event) {
        this.lastEvent = event;
        this.dispatchedRows = inputs.map(input => input.value);
        updateConfigDirtyState(state.currentConfigDetail);
      },
    };
    globalThis.inputs = [];
    globalThis.list = {
      html: "",
      querySelectorAll() { return inputs; },
      set innerHTML(value) {
        this.html = value;
        inputs = [...value.matchAll(/<input type="text" value="([^"]*)" data-short-url-host-input data-index="(\\d+)"/g)].map(match => ({
          value: match[1].replaceAll("&lt;", "<").replaceAll("&gt;", ">"),
          dataset: { index: match[2] },
          handlers: {},
          addEventListener(name, handler) { this.handlers[name] = handler; },
          focus() { this.focused = true; },
        }));
      },
      get innerHTML() { return this.html; },
    };
    globalThis.empty = { hidden: true };
    globalThis.wrapper = { dataset: { shortUrlHostReadonly: "false" } };
    globalThis.root = {
      querySelector(selector) {
        return selector === '[data-config-path="additionalShortUrlHosts"]' ? hidden :
          selector === "#shortUrlHostList" ? list :
          selector === "#shortUrlHostListEmpty" ? empty :
          selector === "[data-config-field-path='additionalShortUrlHosts']" ? wrapper :
          selector.startsWith("[data-short-url-host-input]") ? inputs[Number(selector.match(/data-index=\\\"(\\d+)\\\"/)?.[1])] : null;
      },
      querySelectorAll(selector) {
        return selector === "[data-short-url-host-input]" ? inputs : [];
      },
    };
    globalThis.testContext = {
      root: globalThis.root,
      api() {},
      state: {},
      invalidate() {},
      handleError() {},
      ui: {
        esc: testEscape, attr: testEscape, label() {}, pill() {}, cell() {}, platformTag() {}, renderTable() {}, notify() {},
        openModal() {}, closeModal() {}, confirmDanger() {}, withButtonLoading() {}, loadingRow() {},
        loadSubscriberTargetPlatforms() {}, cachedSubscriberTargetCandidates() {}, loadSubscriberTargetCandidates() {},
        messageTargetChoiceHtml() {}, messageTargetSearchHtml() {}, messageTargetToolbarHtml() {},
        messageTargetFetchPromptHtml() {}, messageTargetManualPanelHtml() {}, applyTargetChoiceSearch() {},
        bindTargetSourceToggles() {}, selectedTargetPriorityAccount() {},
      },
    };
    globalThis.dirtyRefreshes = [];
    updateConfigDirtyState = () => dirtyRefreshes.push({
      value: hidden.value,
      html: list.innerHTML,
    });
    bindContext(testContext);
  `);

  vm.runInContext('renderShortUrlHostList("safe.example\\n<unsafe>")', page);
  assert.match(page.list.innerHTML, /value="safe\.example"/);
  assert.match(page.list.innerHTML, /&lt;unsafe&gt;/);
  assert.equal(page.empty.hidden, true);

  await vm.runInContext('handleAction(testContext, { action: "add-short-url-host" })', page);
  assert.equal(page.hidden.value, "safe.example\n<unsafe>\n");
  assert.equal(page.hidden.lastEvent.type, "input");
  assert.match(page.list.innerHTML, /data-index="2"/);
  assert.equal(page.inputs.length, 3);
  page.inputs[0].value = "edited.example";
  page.inputs[0].handlers.input();
  assert.equal(page.hidden.value, "edited.example\n<unsafe>\n");
  let prevented = false;
  page.inputs[0].handlers.keydown({ key: "Enter", preventDefault() { prevented = true; } });
  assert.equal(prevented, true);
  assert.equal(page.hidden.value, "edited.example\n\n<unsafe>\n");
  assert.equal(page.inputs.length, 4);

  await vm.runInContext('handleAction(testContext, { action: "delete-short-url-host", button: { dataset: { index: "0" } } })', page);
  assert.equal(page.hidden.value, "<unsafe>");
  assert.match(page.list.innerHTML, /&lt;unsafe&gt;/);
  assert.equal(page.inputs.length, 1);
  assert.ok(page.dirtyRefreshes.length > 0, "deleting a host should refresh the config dirty state");
  assert.deepEqual(JSON.parse(JSON.stringify(page.dirtyRefreshes.at(-1))), {
    value: "<unsafe>",
    html: page.list.innerHTML,
  });
});

test("Short-link host list renders a compact empty state", async () => {
  const page = await loadPage("configs", `
    globalThis.testEscape = String;
    globalThis.createMessageTemplateEditor = () => ({});
    globalThis.document = {};
    globalThis.root = {
      querySelector(selector) {
        return selector === "#shortUrlHostList" ? list :
          selector === "#shortUrlHostListEmpty" ? empty :
          selector === "[data-config-field-path='additionalShortUrlHosts']" ? { dataset: {} } : null;
      },
    };
    globalThis.list = { innerHTML: "", querySelectorAll() { return []; } };
    globalThis.empty = { hidden: true };
    globalThis.testContext = {
      root: globalThis.root,
      api() {}, state: {}, invalidate() {}, handleError() {},
      ui: {
        esc: testEscape, attr: testEscape, label() {}, pill() {}, cell() {}, platformTag() {}, renderTable() {}, notify() {},
        openModal() {}, closeModal() {}, confirmDanger() {}, withButtonLoading() {}, loadingRow() {},
        loadSubscriberTargetPlatforms() {}, cachedSubscriberTargetCandidates() {}, loadSubscriberTargetCandidates() {},
        messageTargetChoiceHtml() {}, messageTargetSearchHtml() {}, messageTargetToolbarHtml() {},
        messageTargetFetchPromptHtml() {}, messageTargetManualPanelHtml() {}, applyTargetChoiceSearch() {},
        bindTargetSourceToggles() {}, selectedTargetPriorityAccount() {},
      },
    };
    bindContext(testContext);
  `);
  vm.runInContext('renderShortUrlHostList("")', page);
  assert.equal(page.empty.hidden, false);
  assert.equal(page.list.innerHTML, "");
});

test("Template editor follows the returned event instead of the selected preset or source label", async () => {
  const page = await loadPage("testing", `
    ctx = { state: { adminTesting: {
      mode: "MOCK", presetId: "dynamic", presets: [{ id: "dynamic", eventType: "DYNAMIC" }],
      result: null,
    } } };
  `);
  for (const [eventType, expected] of [["live.started", "LIVE_STARTED"], ["live.ended", "LIVE_ENDED"], ["dynamic.created", "DYNAMIC"]]) {
    page.eventType = eventType;
    vm.runInContext(`pageState().result = {
      resolutionType: "CUSTOM_SOURCE_UPDATE", templateSource: "全局基础模板",
      update: { key: { eventType } },
    }`, page);
    assert.equal(vm.runInContext("currentTemplateKind()", page), expected);
    vm.runInContext('pageState().result.templateSource = "OVERRIDE"', page);
    assert.equal(vm.runInContext("currentTemplateKind()", page), expected);
  }
  vm.runInContext(`pageState().presets[0].eventType = "LIVE_ENDED"`, page);
  assert.equal(vm.runInContext("currentTemplateKind()", page), "DYNAMIC");
  vm.runInContext("pageState().result = null", page);
  assert.equal(vm.runInContext("currentTemplateKind()", page), "LIVE_ENDED");
});

test("Link previews and real dynamic results retain their own template kinds", async () => {
  const page = await loadPage("testing", `
    ctx = { state: { adminTesting: { mode: "REAL_LINK", presets: [], result: null } } };
  `);
  for (const [kind, expected] of [["VIDEO", "LINK_VIDEO"], ["LIVE", "LINK_LIVE"], ["USER", "LINK_USER"]]) {
    page.linkKind = kind;
    vm.runInContext('pageState().result = { resolutionType: "PREVIEW", parsedLink: { kind: linkKind } }', page);
    assert.equal(vm.runInContext("currentTemplateKind()", page), expected);
  }
  vm.runInContext(`pageState().result = {
    resolutionType: "DYNAMIC", update: { key: { eventType: "live.ended" } },
  }`, page);
  assert.equal(vm.runInContext("currentTemplateKind()", page), "LIVE_ENDED");
});
