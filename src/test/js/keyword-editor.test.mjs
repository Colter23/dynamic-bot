import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";
import vm from "node:vm";

const source = await readFile(new URL("../../main/resources/admin/pages/keywords.js", import.meta.url), "utf8");
const { updatedAliases, durationForEditor, durationSeconds, replyBatches, keywordTargetMatchesScope,
  keywordScopeOption, keywordScopeFields, filterKeywordRows, keywordMemoryState } = vm.runInNewContext(
  source.replace(/^export /gm, "") + `\n({ updatedAliases, durationForEditor, durationSeconds, replyBatches, keywordTargetMatchesScope,
    keywordScopeOption, keywordScopeFields, filterKeywordRows, keywordMemoryState })`,
);
const json = value => JSON.parse(JSON.stringify(value));

test("alias drafts trim whitespace and reject duplicate names without changing the existing list", () => {
  const existing = ["直播表"];
  assert.deepEqual(json(updatedAliases("本周计划", existing, ["  Schedule ", "", "本周直播"])), ["直播表", "Schedule", "本周直播"]);
  assert.throws(() => updatedAliases("Schedule", existing, [" schedule "]), /不能重复/);
  assert.throws(() => updatedAliases("本周计划", ["Plan"], ["pLAN"]), /不能重复/);
  assert.throws(() => updatedAliases("本周计划", existing, ["直播表", "另一个别名"]), /不能重复/);
  assert.deepEqual(existing, ["直播表"]);
  assert.throws(() => updatedAliases("Plan", [], Array.from({ length: 21 }, (_, i) => String(i))), /20 个别名/);
  assert.throws(() => updatedAliases("Plan", [], ["a".repeat(161)]), /160 个字符/);
});

test("choosing a convenient duration unit preserves the exact saved duration", () => {
  for (const [seconds, amount, unit] of [[604800, 7, 86400], [10800, 3, 3600], [90 * 60, 90, 60], [61, 61, 1]]) {
    const display = durationForEditor(seconds);
    assert.deepEqual(json(display), { amount, unit });
    assert.equal(durationSeconds(String(display.amount), String(display.unit)), seconds);
  }
  assert.equal(durationSeconds("1.5", "3600"), 5400);
  for (const invalid of ["", "0", "-1", "NaN", "1e20"]) assert.equal(durationSeconds(invalid, "60"), null);
});

test("changing trigger settings leaves existing reply batches intact", () => {
  const image = { type: "IMAGE", fallbackText: "", image: { uri: "keyword-media:one", kind: "IMAGE" } };
  const existing = [
    { content: [image] },
    { content: [{ type: "TEXT", fallbackText: "schedule" }] },
  ];
  assert.equal(replyBatches(existing, "schedule", [{ uri: "keyword-media:one" }]), existing);
  assert.deepEqual(json(replyBatches(existing, "updated", [])), [{ content: [{ type: "TEXT", fallbackText: "updated" }] }]);
  assert.deepEqual(json(replyBatches(null, "", [])), []);
});

test("keyword target choices offer only unambiguous group and private targets on the selected platform", () => {
  const group = { platformId: "custom", targetKind: "GROUP", externalId: "studio", accountId: "bot-a" };
  const user = { ...group, targetKind: "USER" };
  assert.equal(keywordTargetMatchesScope(group, "*", ""), true);
  assert.equal(keywordTargetMatchesScope(group, "custom", "GROUP"), true);
  assert.equal(keywordTargetMatchesScope(user, "custom", "USER"), true);
  assert.equal(keywordTargetMatchesScope(user, "custom", "GROUP"), false);
  assert.equal(keywordTargetMatchesScope(group, "another", ""), false);
  assert.equal(keywordTargetMatchesScope(group, "custom", "KEEP"), false);
  for (const targetKind of ["CHANNEL", "THREAD", "WEBHOOK", "OTHER"]) {
    assert.equal(keywordTargetMatchesScope({ ...group, targetKind }, "custom", ""), false);
  }
  assert.equal(keywordTargetMatchesScope({ ...group, scopeId: "server-a" }, "custom", ""), false);
  assert.equal(keywordTargetMatchesScope({ ...group, threadId: "thread-a" }, "custom", ""), false);
  assert.equal(keywordTargetMatchesScope({ ...group, externalId: "*" }, "custom", ""), false);
});

test("editing a legacy conversation scope preserves its original match conditions until an explicit change", () => {
  for (const fields of [
    { targetKind: "CHANNEL", allowGroups: true, allowPrivateChats: true },
    { targetKind: null, allowGroups: true, allowPrivateChats: false },
  ]) {
    assert.equal(keywordScopeOption(fields), "KEEP");
    assert.deepEqual(json(keywordScopeFields(fields, "KEEP")), fields);
    assert.deepEqual(json(keywordScopeFields(fields, "GROUP")), { targetKind: "GROUP", allowGroups: true, allowPrivateChats: false });
    assert.deepEqual(json(keywordScopeFields(fields, "")), { targetKind: null, allowGroups: true, allowPrivateChats: true });
  }
  assert.equal(keywordScopeOption({}), "");
  assert.deepEqual(json(keywordScopeFields({}, "USER")), { targetKind: "USER", allowGroups: false, allowPrivateChats: true });
});

test("list search combines case-insensitive terms across keyword fields with the selected filter", () => {
  const rows = [
    { keyword: "本周直播表", alias: "Schedule", target: "1234", type: "dynamic" },
    { keyword: "Schedule", alias: "公告", target: "9876", type: "static" },
  ];
  const fields = ({ keyword, alias, target }) => [keyword, alias, target];
  assert.deepEqual(json(filterKeywordRows(rows, "  sCHedule  1234  ", () => true, fields)), [rows[0]]);
  assert.deepEqual(json(filterKeywordRows(rows, "schedule", row => row.type === "static", fields)), [rows[1]]);
  assert.deepEqual(json(filterKeywordRows(rows, "schedule  missing", () => true, fields)), []);
});

test("an expired memory is listed as expired even when it has also been suspended", () => {
  assert.equal(keywordMemoryState({}), "active");
  assert.equal(keywordMemoryState({ suspended: true }), "suspended");
  assert.equal(keywordMemoryState({ expired: true, suspended: true }), "expired");
});
