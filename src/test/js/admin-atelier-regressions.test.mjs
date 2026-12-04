import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

async function loadAdminScript(path, globals, bootstrapMarker) {
  let source = await readFile(new URL(`../../main/resources/admin/${path}`, import.meta.url), "utf8");
  if (bootstrapMarker) {
    const index = source.indexOf(bootstrapMarker);
    assert.notEqual(index, -1);
    source = source.slice(0, index);
  }
  const context = vm.createContext(globals);
  vm.runInContext(source.replace(/^import .+;\r?$/gm, "").replace(/^export /gm, ""), context, { filename: path });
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
