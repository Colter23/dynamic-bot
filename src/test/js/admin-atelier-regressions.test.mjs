import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

async function loadAdminScript(path, globals, bootstrapMarker) {
  let source = await readFile(new URL(`../../main/resources/admin/${path}`, import.meta.url), "utf8");
  if (path.endsWith("pages/subscriptions.js") || path.endsWith("pages/entities.js")) {
    const bulkSource = await readFile(new URL("../../main/resources/admin/assets/bulk-selection.js", import.meta.url), "utf8");
    source = bulkSource.replace(/^export /gm, "") + source;
  }
  if (bootstrapMarker) {
    const index = source.indexOf(bootstrapMarker);
    assert.notEqual(index, -1);
    source = source.slice(0, index);
  }
  const context = vm.createContext(globals);
  vm.runInContext(source.replace(/^import\s[\s\S]*?from\s+["'][^"']+["'];?\r?$/gm, "").replace(/^export /gm, ""), context, { filename: path });
  return context;
}

function deferred() {
  let resolve;
  let reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
}

async function candidatePicker(hydrate = async () => {}) {
  const nodes = { list: {}, manual: { value: "" }, refresh: {} };
  const requests = [];
  let kind = "GROUP";
  let status;
  let rendered = 0;
  const page = await loadAdminScript("assets/shell.js", {
    localStorage: { getItem: () => null },
    document: { getElementById: id => nodes[id] || null },
    createMediaImageLoader: () => ({ hydrateMediaImages: hydrate }),
    enhanceAdaptiveFilters() {}, enterPageWhenReady() {}, getIslandMode() {}, islandControlHtml() {},
    syncAdaptiveFilters() {}, syncGlidePill() {}, setTimeout, clearTimeout,
    fetch(url) {
      const response = deferred();
      requests.push({ ...response, url });
      return response.promise;
    },
  }, '    document.addEventListener("click", async event => {');
  nodes.list.querySelectorAll = () => [];
  const picker = page.createMessageTargetCandidateController({
    listId: "list", refreshId: "refresh", manualInputId: "manual", platformId: () => "qq", targetKind: () => kind,
    renderCandidate: target => target.name,
    setStatus: text => { status = text; },
    onRender: () => { rendered += 1; },
  });
  const reply = (index, items) => requests[index].resolve({ ok: true, text: async () => JSON.stringify(items) });
  return { picker, nodes, requests, reply, setKind: value => { kind = value; }, status: () => status, rendered: () => rendered };
}

test("Changing to manual targets preserves the input and reuses completed fetches from cache", async () => {
  const { picker, nodes, reply, requests } = await candidatePicker();
  const load = picker.refresh();
  picker.showManual();
  const manualHtml = nodes.list.innerHTML;
  nodes.manual.value = "12345";
  reply(0, [{ name: "Online group" }]);
  await load;
  assert.equal(picker.mode(), "manual");
  assert.equal(nodes.list.innerHTML, manualHtml);
  assert.equal(picker.manualValue(), "12345");
  await picker.showCachedOrPrompt();
  assert.equal(requests.length, 1);
  assert.equal(nodes.list.innerHTML, "Online group");
});

test("Bulk selection preserves hidden ids, enforces limits, and clears on mode exit", async () => {
  const source = await readFile(new URL("../../main/resources/admin/assets/bulk-selection.js", import.meta.url), "utf8");
  const page = vm.createContext({ CSS: { escape: String } });
  vm.runInContext(source.replace(/^export /gm, ""), page);
  vm.runInContext(`
    selection = createBulkSelection();
    selection.setVisible([1, 2, 3]);
    selection.toggle(2, true);
  `, page);
  assert.equal(vm.runInContext("selection.count", page), 1);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))), ["2"]);
  assert.equal(vm.runInContext("selection.select('1', true, 1)", page), false, "manual selection honors the batch limit");
  vm.runInContext("selection.selectVisible(true, 100)", page);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))).sort(), ["1", "2", "3"]);
  vm.runInContext("selection.setVisible([2, 3])", page);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))).sort(), ["1", "2", "3"]);
  vm.runInContext("selection.selectVisible(false)", page);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))), ["1"], "deselecting visible rows preserves hidden selections");
  vm.runInContext("selection.setVisible([3])", page);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))), ["1"], "selection remains available when filters change");
  vm.runInContext("selection.reconcileAvailable([2, 3, 4])", page);
  assert.deepEqual(JSON.parse(JSON.stringify(vm.runInContext("selection.ids()", page))), [], "removed records are pruned after list refresh");
  vm.runInContext("selection.activate(); selection.selectVisible(true, 100); selection.deactivate()", page);
  assert.equal(vm.runInContext("selection.active", page), false, "exiting mode clears and hides selection mode");
  assert.equal(vm.runInContext("selection.count", page), 0);
  vm.runInContext(`selection.setVisible(Array.from({ length: 120 }, (_, index) => index)); selection.selectVisible(true, 100)`, page);
  assert.equal(vm.runInContext("selection.count", page), 100, "select all honors the batch request limit");
});

test("Bulk toolbar starts hidden and reports current visible selection", async () => {
  const source = await readFile(new URL("../../main/resources/admin/assets/bulk-selection.js", import.meta.url), "utf8");
  const page = vm.createContext({ CSS: { escape: String } });
  vm.runInContext(source.replace(/^export /gm, ""), page);
  vm.runInContext(`selection = createBulkSelection(); selection.setVisible([1, 2])`, page);
  const markup = vm.runInContext('selectionToolbarHtml("items", selection, {}, value => value, value => value)', page);
  assert.match(markup, /data-bulk-toolbar="items" hidden/);
  assert.match(markup, /data-action="bulk-select-visible"[^>]* hidden/);
  assert.match(markup, /当前筛选 0\/2/);
});

test("Atelier styles single selects while preserving native menus and high-contrast modes", async () => {
  const layout = await readFile(new URL("../../main/resources/admin/assets/atelier-layout.css", import.meta.url), "utf8");
  const operations = await readFile(new URL("../../main/resources/admin/assets/atelier-operations.css", import.meta.url), "utf8");

  assert.match(layout, /select:not\(\[multiple\]\):not\(\[size\]\)/);
  assert.match(layout, /appearance:\s*none/);
  assert.match(layout, /background-color:\s*var\(--panel\)/);
  assert.match(layout, /background-image:[\s\S]*linear-gradient\(45deg/);
  assert.match(layout, /box-shadow:\s*0 0 0 3px color-mix\(in srgb, var\(--accent\) 22%, transparent\)/);
  assert.match(layout, /:disabled\s*\{\s*color:\s*var\(--muted\);\s*background-color:\s*var\(--panel-soft\)/);
  assert.match(layout, /\.readonly-field select:disabled\s*\{[\s\S]*opacity:\s*1;\s*cursor:\s*default/);
  assert.match(layout, /@media\s*\(forced-colors:\s*active\)[\s\S]*appearance:\s*auto/);
  assert.match(operations, /\.testing-form select:not\(\[multiple\]\):not\(\[size\]\)[\s\S]*padding-right:\s*30px/);
});

test("Route selection stays on the publisher's leading edge", async () => {
  const styles = await readFile(new URL("../../main/resources/admin/assets/atelier-content.css", import.meta.url), "utf8");

  assert.match(styles, /\.at-route-end\.is-pub > \.bulk-row-check\s*\{\s*order:\s*-1/);
  assert.doesNotMatch(styles, /\.is-bulk-mode \.at-route-end\.is-pub \.bulk-row-check/);
  assert.match(styles, /\.is-bulk-mode \.at-group-peer \.bulk-row-check\s*\{\s*margin-inline-start:\s*auto/);
});

test("Subscription editor exposes and binds the single-route state control", async () => {
  const state = { value: "DISABLED" };
  const attributes = new Map();
  const buttons = ["ACTIVE", "DISABLED"].map(value => ({
    dataset: { subscriptionState: value },
    classList: { toggle(_name, enabled) { this.active = enabled; } },
    setAttribute(name, value) { attributes.set(`${this.dataset.subscriptionState}:${name}`, value); },
  }));
  const glide = {};
  const bar = {
    querySelectorAll: () => buttons,
    querySelector(selector) {
      if (selector === ":scope > .at-dlg-glide") return glide;
      if (selector === ":scope > .at-dlg-pill.active") return buttons.find(button => button.classList.active) || null;
      return null;
    },
  };
  const nodes = { editSubscriptionState: state, editSubscriptionStatePills: bar };
  const page = await loadAdminScript("pages/subscriptions.js", {
    document: {
      getElementById: id => nodes[id] || null,
      querySelectorAll: selector => selector === 'input[name="editPolicy-event"]:checked'
        ? [{ value: "DYNAMIC", disabled: false }]
        : [],
    },
  });
  vm.runInContext("synced = 0; ctx = { ui: { syncGlidePill() { synced += 1; } } };", page);

  const draft = vm.runInContext("captureSubscriptionEditDraft()", page);
  assert.deepEqual(JSON.parse(JSON.stringify(draft)), {
    policy: { enabledEvents: ["DYNAMIC"], mentionAllEvents: [] },
    state: "DISABLED",
  });
  const markup = vm.runInContext('subscriptionStateEditorHtml("DISABLED")', page);
  assert.match(markup, /<option value="ACTIVE">启用订阅<\/option>\s*<option value="DISABLED" selected>停用订阅<\/option>/);
  assert.match(markup, /data-subscription-state="ACTIVE"/);
  assert.match(markup, /class="[^"]*active" data-subscription-state="DISABLED"/);
  const source = await readFile(new URL("../../main/resources/admin/pages/subscriptions.js", import.meta.url), "utf8");
  assert.match(source, /const editDraft = captureSubscriptionEditDraft\(\)[\s\S]*await openSubscriptionDetail\(subscriptionId, editDraft\)/);
  vm.runInContext("bindSubscriptionStatePills()", page);
  buttons[0].onclick();

  assert.equal(state.value, "ACTIVE");
  assert.equal(attributes.get("ACTIVE:aria-pressed"), "true");
  assert.equal(attributes.get("DISABLED:aria-pressed"), "false");
  assert.equal(vm.runInContext("synced", page), 1);
});

test("An obsolete target error cannot replace a newer type or re-enable its loading button", async () => {
  const { picker, nodes, requests, reply, setKind } = await candidatePicker();
  const groups = picker.refresh();
  setKind("USER");
  await picker.showCachedOrPrompt();
  const users = picker.refresh();
  assert.match(requests[1].url, /type=USER/);
  requests[0].reject(new Error("old request failed"));
  await groups;
  assert.equal(picker.mode(), "loading");
  assert.equal(nodes.refresh.disabled, true);
  reply(1, [{ name: "Online user" }]);
  await users;
  assert.equal(nodes.list.innerHTML, "Online user");
  assert.equal(nodes.refresh.disabled, false);
});

test("Finishing candidate image hydration does not update a newer manual form", async () => {
  const loadingImages = deferred();
  const imagesStarted = deferred();
  const { picker, reply, status, rendered } = await candidatePicker(() => {
    imagesStarted.resolve();
    return loadingImages.promise;
  });
  const load = picker.refresh();
  reply(0, [{ name: "Online group" }]);
  await imagesStarted.promise;
  picker.showManual("manual status");
  loadingImages.resolve();
  await load;
  assert.equal(status(), "manual status");
  assert.equal(rendered(), 0);
});

test("Incoming status and table summary count records with failed processing", async () => {
  const rows = [
    { lastProcessingResult: "SUCCEEDED", failedProcessingCount: 2 },
    { lastProcessingResult: "FAILED" },
    { lastProcessingResult: "SUCCEEDED", failedProcessingCount: 0 },
  ];
  const dot = { classList: { toggle(name, enabled) { this[name] = enabled; } } };
  const stat = { count: {}, lastElementChild: {}, querySelector: selector => selector === "b" ? stat.count : dot };
  const bar = { style: {} };
  const summary = {};
  const primaryStatus = {};
  const nodes = { "#messagePageStatus": primaryStatus, "#messageIslandStat": stat, "#messageIslandBar": bar, "#incomingFilterSummary": summary };
  const page = await loadAdminScript("pages/messages.js", { rows, nodes });
  vm.runInContext(`
    state = { messageActiveTab: "incoming", incomingRows: rows };
    root = { querySelector: selector => nodes[selector] || null };
    fmtTime = () => "";
    renderMessageStatus();
    renderIncomingSummary(rows);
  `, page);
  assert.match(stat.lastElementChild.textContent, /2 \D+$/);
  assert.match(summary.textContent, /2/);
  assert.equal(dot.classList["tone-warn"], true);
  assert.ok(Math.abs(parseFloat(bar.style.width) - 100 / 3) < 0.01);
});

test("The rule editor sends JVM regex syntax to the server and preserves a rejected rule", async () => {
  const nodes = Object.fromEntries(["Action", "Type", "MatchMode", "ElementWrap", "TextWrap", "Text", "Add", "RegexStatus"]
    .map(key => [`testFilter${key}`, { value: "", classList: { toggle() {} }, focus() {} }]));
  const rules = [];
  const errors = [];
  const page = await loadAdminScript("pages/subscriptions.js", {
    document: { getElementById: id => nodes[id] || null }, requestAnimationFrame() {},
  });
  vm.runInContext("blockKinds = [];", page);
  page.wireFilterRuleComposer("test", {
    onSave(rule) {
      rules.push(JSON.parse(JSON.stringify(rule)));
      if (rule.condition.text === "[") throw new Error("Rejected by server");
    },
    onError: error => errors.push(error.message),
  });
  nodes.testFilterMatchMode.value = "REGEX";
  nodes.testFilterType.value = "TEXT_MATCH";
  nodes.testFilterType.onchange();
  nodes.testFilterText.value = "(?i)foo";
  await nodes.testFilterAdd.onclick();
  assert.deepEqual(rules[0]?.condition, { type: "TEXT_MATCH", mode: "REGEX", text: "(?i)foo", ignoreCase: true });
  assert.equal(nodes.testFilterText.value, "");
  nodes.testFilterText.value = "[";
  await nodes.testFilterAdd.onclick();
  assert.deepEqual(errors, ["Rejected by server"]);
  assert.equal(nodes.testFilterText.value, "[");
});

async function mediaFixture(apiBlob = async () => ({}), cacheLimit = 1) {
  let observer;
  const revoked = [];
  const created = [];
  const microtasks = [];
  const records = [];
  const dom = { querySelectorAll: () => [] };
  const page = await loadAdminScript("assets/media-images.js", {
    document: { body: dom },
    MutationObserver: class {
      constructor(callback) { this.callback = callback; observer = this; }
      observe() {}
      takeRecords() { return records.splice(0); }
    },
    queueMicrotask: callback => microtasks.push(callback),
    URL: {
      createObjectURL: () => { const url = `blob:mock/${created.length}`; created.push(url); return url; },
      revokeObjectURL: url => revoked.push(url),
    },
  });
  const loader = page.createMediaImageLoader(apiBlob, params => "?" + new URLSearchParams(params), cacheLimit);
  const img = (uri, mediaKind = "COVER") => ({ nodeType: 1, tagName: "IMG", isConnected: true, dataset: { mediaUri: uri, mediaKind }, style: {} });
  const flush = () => {
    observer.callback(observer.takeRecords());
    while (microtasks.length) microtasks.shift()();
  };
  const remove = (...images) => {
    images.forEach(image => { image.isConnected = false; });
    records.push({ type: "childList", addedNodes: [], removedNodes: images });
  };
  return {
    ...loader, img, created, revoked, flush, remove,
    hydrate: (...images) => loader.hydrateMediaImages({ querySelectorAll: () => images }),
    add: image => records.push({ type: "childList", addedNodes: [image], removedNodes: [] }),
  };
}

test("Non-cached media is released when the last row or preview stops using it", async () => {
  const media = await mediaFixture();
  const row = media.img("example.jpg");
  const otherRow = media.img("example.jpg");
  await media.hydrate(row, otherRow);
  assert.equal(row.src, otherRow.src);
  assert.equal(media.created.length, 1);
  const preview = { ...row };
  media.add(preview);
  media.remove(row, otherRow);
  media.flush();
  assert.deepEqual(media.revoked, []);
  media.remove(preview);
  media.flush();
  assert.deepEqual(media.revoked, [row.src]);
});

test("Avatar cache hits survive redraw, and eviction respects visible images", async () => {
  const media = await mediaFixture();
  const first = media.img("a.jpg", "AVATAR");
  await media.hydrate(first);
  media.remove(first);
  media.flush();
  const reused = media.img("a.jpg", "AVATAR");
  await media.hydrate(reused);
  assert.equal(reused.src, first.src);
  const next = media.img("b.jpg", "AVATAR");
  await media.hydrate(next);
  media.flush();
  assert.deepEqual(media.revoked, []);
  media.remove(reused);
  media.flush();
  assert.deepEqual(media.revoked, [first.src]);
  media.remove(next);
  media.flush();
  media.clearAvatarCache();
  media.flush();
  assert.deepEqual(media.revoked, [first.src, next.src]);
});

test("A response for an image removed during loading never allocates a Blob URL", async () => {
  const response = deferred();
  const media = await mediaFixture(() => response.promise);
  const cover = media.img("slow.jpg");
  const loading = media.hydrate(cover);
  media.remove(cover);
  response.resolve({});
  await loading;
  media.flush();
  assert.deepEqual(media.created, []);
});

test("Entity editor per-plugin link parse rules render both classic and atelier controls and sync state", async () => {
  const page = await loadAdminScript("pages/entities.js", {
    document: { getElementById: () => null },
    WeakMap,
    Map,
    Set,
  });
  vm.runInContext(`
    esc = value => String(value ?? "");
    attr = value => String(value ?? "");
    label = value => value;
    platformTag = (id, text) => "<span class=\\"plat\\">" + text + "</span>";
    linkParseModeLabel = value => ({ INHERIT: "使用全局回退", DISABLED: "不解析", MENTION_ONLY: "必须 @bot", ALWAYS: "匹配链接即解析" }[value] || value);
    linkParsePluginModeOptions = (selected, inheritLabel) => ["INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS"]
      .map(mode => "<option value=\\"" + mode + "\\"" + (mode === selected ? " selected" : "") + ">" + (mode === "INHERIT" ? inheritLabel : linkParseModeLabel(mode)) + "</option>")
      .join("");
    ctx = { ui: { syncGlidePill() {} } };
  `, page);

  const merged = JSON.parse(JSON.stringify(page.mergeLinkParseResolverRows(
    [
      { platformId: "heibox", pluginId: "heibox-publisher", pluginName: "小黑盒社区", pluginState: "ACTIVE" },
      { platformId: "bilibili", pluginId: "bilibili-publisher", pluginName: "Bilibili 动态源插件", pluginState: "ACTIVE" },
    ],
    { bilibili: "ALWAYS", legacy: "DISABLED" },
  )));
  assert.deepEqual(merged.map(row => row.platformId), ["bilibili", "heibox", "legacy"]);
  assert.equal(merged[2].pluginState, "MISSING");

  const html = page.linkParsePlatformSectionHtml(
    merged,
    { bilibili: "ALWAYS", heibox: "MENTION_ONLY" },
    "跟随目标默认（不解析）",
    "editSubLinkParse",
  );
  assert.match(html, /class="at-dlg-native-sync at-lp-platform-select" data-link-parse-platform="bilibili"/);
  assert.match(html, /class="at-dlg-pills at-dlg-pills-wrap at-compact-pills at-lp-platform-pills" data-lp-platform-pills="heibox"/);
  assert.match(html, /id="editSubLinkParsePlatformReset"/);

  const makeRow = (platformId, initialMode) => {
    const inheritOpt = { textContent: "跟随目标默认" };
    const select = {
      value: initialMode,
      dataset: { linkParsePlatform: platformId },
      querySelector: selector => selector === 'option[value="INHERIT"]' ? inheritOpt : null,
    };
    const buttons = ["INHERIT", "DISABLED", "MENTION_ONLY", "ALWAYS"].map(mode => ({
      dataset: { lpPlatformMode: mode },
      attrs: {},
      classList: { active: mode === initialMode, toggle(name, enabled) { this[name] = enabled; } },
      setAttribute(name, value) { this.attrs[name] = value; },
    }));
    const bar = {
      querySelectorAll: () => buttons,
      querySelector: () => null,
    };
    const row = {
      classList: { toggle(name, enabled) { this[name] = enabled; } },
      querySelector(selector) {
        if (selector === "[data-link-parse-platform]") return select;
        if (selector === "[data-lp-platform-pills]") return bar;
        return null;
      },
      select,
      buttons,
      inheritOpt,
    };
    return row;
  };

  const biliRow = makeRow("bilibili", "ALWAYS");
  const heiboxRow = makeRow("heibox", "INHERIT");
  const resetBtn = { disabled: false };
  const container = {
    querySelector: selector => selector === "#testReset" ? resetBtn : null,
    querySelectorAll: selector => {
      if (selector === "[data-link-parse-platform-row]") return [biliRow, heiboxRow];
      if (selector === "[data-link-parse-platform]") return [biliRow.select, heiboxRow.select];
      return [];
    },
  };

  const bound = page.bindLinkParsePlatformSection(container, {
    resetId: "testReset",
    resolveInheritLabel: mode => `跟随目标默认（${mode}）`,
  });
  assert.equal(resetBtn.disabled, false);

  heiboxRow.buttons[2].onclick();
  assert.equal(heiboxRow.select.value, "MENTION_ONLY");
  assert.equal(heiboxRow.classList["is-overridden"], true);
  assert.deepEqual(JSON.parse(JSON.stringify(page.collectLinkParsePlatformModes(container))), {
    bilibili: "ALWAYS",
    heibox: "MENTION_ONLY",
  });

  bound.syncDefaultDisplay("ALWAYS");
  assert.equal(biliRow.inheritOpt.textContent, "跟随目标默认（ALWAYS）");

  resetBtn.onclick();
  assert.equal(biliRow.select.value, "INHERIT");
  assert.equal(heiboxRow.select.value, "INHERIT");
  assert.equal(resetBtn.disabled, true);
  assert.deepEqual(JSON.parse(JSON.stringify(page.collectLinkParsePlatformModes(container))), {});
});
