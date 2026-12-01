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
        return selector === "#cfg-hidden-additionalShortUrlHosts" ? hidden :
          selector === "#shortUrlHostList" ? list :
          selector === "#shortUrlHostListEmpty" ? empty :
          selector === "[data-config-field-path='additionalShortUrlHosts']" ? wrapper :
          selector.startsWith("[data-short-url-host-input]") ? inputs[Number(selector.match(/data-index=\\\"(\\d+)\\\"/)?.[1])] : null;
      },
      querySelectorAll(selector) {
        return selector === "[data-config-path]" ? [hidden] :
          selector === "[data-short-url-host-input]" ? inputs : [];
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
