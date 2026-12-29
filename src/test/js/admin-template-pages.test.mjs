import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

async function loadPage(name, setup) {
  let source = await readFile(new URL(`../../main/resources/admin/pages/${name}.js`, import.meta.url), "utf8");
  if (name === "entities") {
    const bulkSource = await readFile(new URL("../../main/resources/admin/assets/bulk-selection.js", import.meta.url), "utf8");
    source = bulkSource.replace(/^export /gm, "") + source;
  }
  const context = vm.createContext({ WeakMap, Map, Set });
  // Exercise the page's own functions without mounting unrelated DOM controls.
  vm.runInContext(source.replace(/^import\s[\s\S]*?from\s+["'][^"']+["'];?\r?$/gm, "").replace(/^export /gm, "") + "\n" + setup, context);
  return context;
}

test("Template platform matching reuses normalized entries at every inheritance level", async () => {
  const page = await loadPage("configs", `
    globalThis.controls = {
      "#templateSetPlatform": { value: "bilibili" },
      "#templateSetPurpose": { value: "linkParsing" },
    };
    root = { querySelector: selector => controls[selector] };
    globalThis.templates = {
      dynamic: "global-base",
      linkParsing: { dynamic: "global-purpose" },
      platforms: [{ platformId: " BILIBILI ", base: { dynamic: "platform-base" }, linkParsing: { dynamic: "platform-purpose" } }],
    };
  `);
  assert.equal(vm.runInContext('effectiveTemplate(templates, "dynamic")', page), "platform-purpose");
  vm.runInContext('templateSetScope(templates, true).dynamic = "edited"', page);
  assert.equal(page.templates.platforms.length, 1);
  assert.equal(page.templates.platforms[0].linkParsing.dynamic, "edited");
  assert.equal(page.templates.platforms[0].platformId, " BILIBILI ");
  vm.runInContext('templateSetScope(templates, true).dynamic = " "', page);
  assert.equal(vm.runInContext('effectiveTemplate(templates, "dynamic")', page), "global-purpose");
  vm.runInContext('controls["#templateSetPurpose"].value = "base"', page);
  assert.equal(vm.runInContext('effectiveTemplate(templates, "dynamic")', page), "platform-base");
  vm.runInContext('controls["#templateSetPlatform"].value = " WEIBO "', page);
  vm.runInContext('templateSetScope(templates, true).dynamic = "weibo-base"', page);
  assert.equal(page.templates.platforms[1].platformId, "weibo");
});

test("Template platform options deduplicate catalog and configured IDs", async () => {
  const page = await loadPage("configs", `
    globalThis.select = { addEventListener() {} };
    root = { querySelector: selector => {
      if (selector === "#templateSetPlatform") return select;
      if (selector === "#templateSetPurpose") return { addEventListener() {} };
      if (selector === "#cfg-template-set") return { value: JSON.stringify({ platforms: [
        { platformId: " BILIBILI " }, { platformId: " WEIBO " }, { platformId: " " },
      ] }) };
      return null;
    } };
    templateCatalog = { platforms: ["bilibili", "weibo", "Custom", "CUSTOM"] };
    esc = attr = String;
  `);
  await vm.runInContext("bindTemplateSet()", page);
  assert.equal((page.select.innerHTML.match(/<option /g) || []).length, 4);
  assert.match(page.select.innerHTML, /value="bilibili"/);
  assert.match(page.select.innerHTML, /value="weibo"/);
  assert.match(page.select.innerHTML, /value="custom"/);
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

test("Testing page renders draw layout options, forwards temporary override, and syncs global state", async () => {
  const page = await loadPage("testing", `
    globalThis.selectNode = { value: "" };
    globalThis.groupNode = { classList: { overridden: false, toggle(name, on) { if (name === "is-overridden") this.overridden = on; } } };
    globalThis.document = {};
    globalThis.createMessageTemplateEditor = () => ({});
    esc = value => String(value ?? "");
    attr = value => String(value ?? "");
    option = (value, label, selected) => "<option value=\\"" + value + "\\"" + (value === selected ? " selected" : "") + ">" + label + "</option>";
    setControlValue = (selector, value) => { if (selector === "#testingDrawLayout") selectNode.value = value; };
    root = {
      querySelector(selector) {
        if (selector === "#testingDrawLayout") return selectNode;
        if (selector === ".testing-layout-group") return groupNode;
        return null;
      },
    };
    ctx = {
      root,
      state: {
        adminTesting: {
          mode: "MOCK",
          presetId: "combo-daily-rich",
          presets: [],
          link: "https://example.com/video/1",
          template: "",
          textVariant: "",
          imageCount: "",
          imageRatio: "",
          includeVideoCard: false,
          includeArticleCard: false,
          includeAdditionalCard: false,
          includeRepost: false,
          themeColors: "",
          drawLayout: "",
          currentDrawLayout: "folio",
          drawLayouts: [
            { id: "default", name: "默认布局" },
            { id: "folio", name: "映刊布局" },
            { id: "starletter", name: "星笺布局" },
          ],
          useCustomJson: false,
          customJson: "",
          purpose: "",
          sinkPluginId: "",
        },
      },
      ui: {
        esc, attr, option, setControlValue, notify,
        mediaImage() { return ""; },
        detailItem() { return ""; },
        dataBlock() { return ""; },
        jsonBlock() { return ""; },
        setControlChecked() {},
        openModal() {},
        closeModal() {},
      },
      hydrateMediaImages() {},
      releaseMediaObjectUrls() {},
      handleError() {},
    };
  `);

  const defaultOptions = vm.runInContext('drawLayoutOptionsHtml(pageState().drawLayouts, "")', page);
  assert.match(defaultOptions, /<option value="" selected>自动（按实际推送配置）<\/option>/);
  assert.match(defaultOptions, /<option value="starletter">星笺布局<\/option>/);

  const selectedOptions = vm.runInContext('drawLayoutOptionsHtml(pageState().drawLayouts, "starletter")', page);
  assert.match(selectedOptions, /<option value="">自动（按实际推送配置）<\/option>/);
  assert.match(selectedOptions, /<option value="starletter" selected>星笺布局<\/option>/);

  assert.equal(vm.runInContext("buildPreviewRequest().drawLayout", page), null);
  vm.runInContext('pageState().drawLayout = "starletter";', page);
  assert.equal(vm.runInContext("buildPreviewRequest().drawLayout", page), "starletter");

  vm.runInContext('pageState().mode = "REAL_LINK";', page);
  assert.equal(vm.runInContext("buildPreviewRequest().drawLayout", page), "starletter");

  assert.equal(vm.runInContext('resultDrawLayoutSummary({ drawLayout: "starletter", drawLayoutOverridden: true })', page), "星笺布局（临时）");
  assert.equal(vm.runInContext('resultDrawLayoutSummary({ drawLayout: "folio", drawLayoutOverridden: false })', page), "映刊布局（全局）");
  assert.equal(vm.runInContext('resultDrawLayoutSummary({ drawLayout: "folio", drawLayoutSource: "PLATFORM" })', page), "映刊布局（来源平台）");
  assert.equal(vm.runInContext('resultDrawLayoutSummary({ drawLayout: "starletter", drawLayoutSource: "PUBLISHER" })', page), "星笺布局（发布者）");
  assert.equal(vm.runInContext("resultDrawLayoutSummary({})", page), "");

  page.selectNode.value = "starletter";
  vm.runInContext("syncDrawLayoutControls()", page);
  assert.equal(page.groupNode.classList.overridden, true);

  vm.runInContext('pageState().drawLayout = ""; syncDrawLayoutControls();', page);
  assert.equal(page.selectNode.value, "");
  assert.equal(page.groupNode.classList.overridden, false);
  assert.equal(vm.runInContext("buildPreviewRequest().drawLayout", page), null);
});

test("Main config draw platform layouts editor normalizes, merges missing plugins, and renders inherit options", async () => {
  const page = await loadPage("configs", `
    esc = value => String(value ?? "");
    attr = value => String(value ?? "");
    platformTag = (id, text) => "<span class=\\"plat\\">" + text + "</span>";
    configCompositeFieldHtml = (_field, _id, toolbar, body) => toolbar + body;
    readOnlyDisabledAttrs = () => "";
    drawLayoutPlugins = [
      { platformId: "bilibili", pluginId: "bilibili-publisher", pluginName: "Bilibili 动态源插件", pluginState: "ACTIVE" },
      { platformId: "heibox", pluginId: "heibox-publisher", pluginName: "小黑盒社区", pluginState: "ACTIVE" },
    ];
  `);

  const normalized = JSON.parse(JSON.stringify(
    vm.runInContext('normalizeDrawPlatformLayouts({ Bilibili: "folio", heibox: "INHERIT", empty: " ", weibo: "starletter" })', page),
  ));
  assert.deepEqual(normalized, { bilibili: "folio", weibo: "starletter" });

  const merged = JSON.parse(JSON.stringify(
    vm.runInContext('mergeDrawLayoutPluginRows(drawLayoutPlugins, { bilibili: "folio", legacy: "relay" })', page),
  ));
  assert.deepEqual(merged.map(row => row.platformId), ["bilibili", "heibox", "legacy"]);
  assert.equal(merged.find(row => row.platformId === "legacy").pluginState, "MISSING");

  const html = vm.runInContext(`drawPlatformLayoutsFieldHtml(
    { values: { "draw.layout": "default", "draw.platformLayouts": { bilibili: "folio", legacy: "relay" } } },
    {
      path: "draw.platformLayouts",
      options: [
        { value: "default", label: "默认布局" },
        { value: "folio", label: "映刊布局" },
        { value: "starletter", label: "星笺布局" },
      ],
    },
  )`, page);
  assert.match(html, /优先级：发布者 &gt; 来源平台 &gt; 全局/);
  assert.match(html, /全部跟随全局/);
  assert.match(html, /data-preview-toggle/);
  assert.match(html, /data-draw-platform-layout="bilibili"/);
  assert.match(html, /<option value="folio" selected>映刊布局<\/option>/);
  assert.match(html, /<option value="" selected>跟随全局设置（默认布局）<\/option>/);
  assert.match(html, /<option value="relay" selected>relay（不可用）<\/option>/);
  assert.match(html, /未加载/);
});

test("Publisher layout display uses the server decision, including unavailable overrides", async () => {
  const page = await loadPage("entities", `
    esc = attr = value => String(value ?? "");
    globalThis.options = { layouts: [
      { id: "default", name: "默认布局" },
      { id: "folio", name: "映刊布局" },
      { id: "starletter", name: "星笺布局" },
    ] };
  `);
  for (const [source, layout, label] of [
    ["PUBLISHER", "starletter", "星笺布局（发布者）"],
    ["PLATFORM", "folio", "映刊布局（来源平台）"],
    ["GLOBAL", "default", "默认布局（全局）"],
  ]) {
    page.resolved = { layout, source };
    assert.equal(vm.runInContext('publisherEffectiveDrawLayoutText({ drawLayout: "removed", effectiveDrawLayout: resolved }, options)', page), label);
  }
  const inherited = vm.runInContext('publisherDrawLayoutOptionsHtml({ source: "PLATFORM", layout: "folio" }, "", options)', page);
  assert.match(inherited, /<option value="" selected>跟随来源平台设置（映刊布局）<\/option>/);
  const fixed = vm.runInContext('publisherDrawLayoutOptionsHtml({ source: "GLOBAL", layout: "folio" }, "default", options)', page);
  assert.match(fixed, /<option value="">跟随全局设置（映刊布局）<\/option>/);
  assert.match(fixed, /<option value="default" selected>默认布局<\/option>/);
});
