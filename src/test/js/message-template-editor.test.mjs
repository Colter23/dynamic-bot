import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import test from "node:test";

const source = await readFile(new URL("../../main/resources/admin/assets/message-template-editor.js", import.meta.url), "utf8");
const { createMessageTemplateEditor } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);
const editor = createMessageTemplateEditor({ document: {}, esc: String, attr: String });

test("Catalog kind names use their own preview sample", () => {
  for (const kind of ["VIDEO", "LIVE", "USER", "LINK"]) {
    assert.equal(editor.messageTemplateInlineText("{draw}", kind), "【链接预览图】");
  }
  assert.equal(editor.messageTemplateInlineText("{kind}", "LINK"), "链接");
  assert.equal(editor.messageTemplateInlineText("{kind}", "LIVE"), "直播");
});

test("Common aliases render samples and forwards suppress mention-all", () => {
  assert.doesNotMatch(editor.messageTemplateInlineText("{id} {url}", "DYNAMIC"), /\{(?:id|url)\}/);
  assert.doesNotMatch(editor.renderMessageTemplatePreview("{>>}{atAll}正文{<<}", "DYNAMIC"), /@全体/);
  assert.match(editor.renderMessageTemplatePreview("第一条\\r第二条", "LIVE_ENDED"), /消息 2/);
});

test("Rich formatting is opt-in, safe and keeps explicit batches", () => {
  const safe = createMessageTemplateEditor({ document: {}, esc: text => String(text).replaceAll("<", "&lt;"), attr: String });
  const body = "## {name}\\n**正文**\\n[查看]({link})\\r> <img src=x>";
  const preview = safe.renderMessageTemplatePreview("{rich}" + body, "DYNAMIC");
  assert.match(preview, /template-h2/);
  assert.match(preview, /<strong>正文<\/strong>/);
  assert.match(preview, /template-link/);
  assert.match(preview, /消息 2/);
  assert.match(preview, /template-quote/);
  assert.doesNotMatch(preview, /<img|\{rich\}/);
  assert.doesNotMatch(safe.renderMessageTemplatePreview(body, "DYNAMIC"), /<strong>|template-h2/);
  assert.doesNotMatch(safe.messageTemplateInlineText("{rich}" + body, "DYNAMIC"), /\{rich\}/);
  assert.match(safe.editorHtml({ kind: "DYNAMIC", value: "{rich}" + body }), /data-rich-toggle checked/);
});

const formatEditor = createMessageTemplateEditor({
  document: {}, esc: String, attr: String,
  catalog: { formats: [
    { id: "markdown", label: "QQ Markdown", previewMode: "MARKDOWN", allowMentionAll: true,
      buttonLimits: { maxButtons: 25, maxLabelCodePoints: 10, maxButtonsPerRow: 5 },
      snippets: [{ label: "跳转按钮", snippet: "[[详情|{link}]]" }] },
    { id: "card", label: "卡片", allowMentionAll: false },
  ] },
});

test("Default formatting is opt-in under one collapsed setting shared with forward nodes", () => {
  const value = "**默认**{>>}**转发**{<<}{format:markdown}**指定格式**{/format}";
  const html = formatEditor.editorHtml({ value, kind: "DYNAMIC" });
  assert.equal(html.match(/data-rich-toggle/g)?.length, 1);
  assert.match(html, /<details class="template-format-settings">\s*<summary>默认格式高级设置<\/summary>[\s\S]*?data-rich-toggle>解析排版语法[\s\S]*?<\/details>/);
  assert.doesNotMatch(html, /默认格式富文本|data-rich-toggle checked/);
  assert.match(html, /class="template-format-tools"[^>]* hidden>/);
  const enabled = formatEditor.editorHtml({ value: "{rich}" + value, kind: "DYNAMIC" });
  assert.match(enabled, /data-rich-toggle checked>/);
  assert.doesNotMatch(enabled, /class="template-format-tools"[^>]* hidden>/);
  const forward = formatEditor.editorHtml({ value: "{rich}{>>}**转发**{<<}", kind: "DYNAMIC" });
  assert.match(forward, /<details class="template-format-settings">/);
  assert.match(forward, /data-rich-toggle checked>/);
});

test("Explicit formats hide default settings and use their own syntax regardless of the prefix", () => {
  for (const prefix of ["", "{rich}"]) {
    for (const format of ["markdown", "card"]) {
      const value = prefix + "{format:" + format + "}**内容**{/format}默认消息";
      const html = formatEditor.editorHtml({ value, kind: "DYNAMIC" });
      assert.match(html, /<details class="template-format-settings" hidden>/);
      assert.equal(html.includes("data-rich-toggle checked"), !!prefix);
      assert.equal(/class="template-format-tools"[^>]* hidden>/.test(html), format === "card");
    }
  }
});

test("Mixed formats count each message and forward node without styling adjacent text", () => {
  const value = "**普通**{format:markdown}## 发布\\n{draw}\\r**重点**{/format}{>>}甲\\r乙{<<}结束";
  const html = formatEditor.editorHtml({ value, kind: "DYNAMIC" });
  assert.equal(formatEditor.messageTemplateStats(value, "DYNAMIC"), "5 个消息块 · 2 个转发节点");
  assert.equal(html.match(/<select [^>]*data-message-format/g)?.length, 4);
  assert.equal(html.match(/value="markdown" selected/g)?.length, 2);
  assert.equal(html.match(/data-format-snippet="0"/g)?.length, 2);
  const preview = formatEditor.renderMessageTemplatePreview(value, "DYNAMIC");
  assert.match(preview, /\*\*普通\*\*/);
  assert.match(preview, /template-h2/);
  assert.match(preview, /<strong>重点<\/strong>/);
  assert.match(preview, /合并转发 4/);
  assert.match(preview, /消息 5/);
  assert.doesNotMatch(preview, /\{\/?format/);
});

test("Unloaded formats keep their ID, and format permissions apply only to the current block", () => {
  const value = "{format:other-v2}未加载{/format}{format:card}{atAll}卡片{/format}{format:markdown}{atAll}{/format}{>>}{atAll}节点{<<}";
  const html = formatEditor.editorHtml({ value, kind: "DYNAMIC" });
  assert.match(html, /value="other-v2" selected/);
  assert.match(html, /other-v2（未加载）/);
  assert.equal(html.match(/message-template-field-chip is-disabled/g)?.length, 2);
  assert.equal(formatEditor.renderMessageTemplatePreview(value, "DYNAMIC").match(/@全体/g)?.length, 1);
  assert.equal(formatEditor.messageTemplateStats("{format:markdown}{/format}", "DYNAMIC"), "0 个消息块");
});

test("Markdown actions render as one keyboard, outside the body, only on formatted messages", () => {
  const buttons = "[[详情|{link}|primary]]\\n[[帮助|cmd:/db help]]\\n[[搜索|input:关键词|danger]]";
  const preview = formatEditor.renderMessageTemplatePreview("{format:markdown}" + buttons + "{/format}", "DYNAMIC");
  assert.match(preview, /请选择操作/);
  assert.equal(preview.match(/template-keyboard-preview/g)?.length, 1);
  assert.equal(preview.match(/template-button-preview/g)?.length, 3);
  assert.match(preview, /primary">详情/);
  assert.match(preview, /danger">搜索/);
  assert.doesNotMatch(preview.replace(/<[^>]+>/g, ""), /cmd:|input:|https:|\/db help/);
  assert.match(preview, /title="跳转链接：https:\/\/t.bilibili.com\/987654321"/);
  assert.match(preview, /title="发送指令：\/db help"/);
  assert.match(preview, /title="预填文字：关键词"/);
  assert.doesNotMatch(preview, /<a\b|\shref=|\sonclick=/i);
  assert.doesNotMatch(formatEditor.renderMessageTemplatePreview(buttons, "DYNAMIC"), /template-button-preview/);
  assert.doesNotMatch(formatEditor.renderMessageTemplatePreview("{format:markdown}[[错误|cmd://错误]]{/format}", "DYNAMIC"), /template-button-preview/);
});

test("A default block offers explicit formatting without altering the original, plain formats do not", () => {
  const value = "**默认**{format:card}**卡片**{/format}{format:markdown}**已排版**{/format}";
  const preview = formatEditor.renderMessageTemplatePreview(value, "DYNAMIC");
  assert.equal(preview.match(/data-enable-rich/g)?.length, 1);
  assert.match(preview, /排版标记将原样发送/);
  assert.match(preview, /\*\*默认\*\*/);
  assert.match(preview, /<strong>已排版<\/strong>/);
  for (const marker of ["# 标题", "## 标题", "> 引用", "[链接]({link})", "[[访问|{link}]]", "---"]) {
    assert.match(formatEditor.renderMessageTemplatePreview(marker, "DYNAMIC"), /data-enable-rich/);
  }
  assert.doesNotMatch(formatEditor.renderMessageTemplatePreview(value, "DYNAMIC", true), /data-enable-rich/);
  assert.doesNotMatch(formatEditor.renderMessageTemplatePreview("普通 * 内容 > 1", "DYNAMIC"), /data-enable-rich/);
  assert.match(formatEditor.renderMessageTemplatePreview("{format:not-loaded}文本{/format}", "DYNAMIC"), /未加载/);
});

test("Forward actions stay readable without a keyboard and keep surrounding formatting", () => {
  const html = formatEditor.renderMessageTemplatePreview("{rich}前文{>>}**转发**\\n[[访问|{link}]]\\r[[帮助|cmd:/db help]]{<<}", "DYNAMIC");
  assert.match(html, /data-preview-block="1"/);
  assert.match(html, /data-preview-node="1"/);
  assert.match(html, /<strong>转发<\/strong>/);
  assert.match(html, /访问：https:\/\/t.bilibili.com/);
  assert.match(html, /帮助：\/db help/);
  assert.doesNotMatch(html, /data-preview-action|template-keyboard-preview/);
});

test("Forward preview distinguishes native text from buttons after splitting by channel", () => {
  const template = "{rich}{>>}**通知**\\n[[帮助|cmd:/db help]]\\r[[查看|{link}]]{<<}";
  const preview = (automaticRichText, plain = false, value = template) => {
    const format = { id: "markdown", label: "Markdown", syntax: "RICH", automaticRichText,
      buttonLimits: { maxLabelCodePoints: 5, maxButtons: 1, maxButtonsPerRow: 1 } };
    return createMessageTemplateEditor({ document: {}, esc: String, attr: String, catalog: { formats: [format] } })
      .renderMessageTemplatePreview(value, "DYNAMIC", plain);
  };
  const smart = preview(true);
  assert.match(smart, /原生.*文字.*拆分.*按钮/);
  assert.match(smart, /<strong>通知<\/strong>/);
  assert.equal(smart.match(/data-preview-action/g)?.length, 2);
  assert.match(smart, /发送指令：\/db help/);
  assert.doesNotMatch(smart, /最多 1 个按钮/);
  assert.match(preview(undefined), /拆分.*按钮/);
  for (const text of [preview(true, true), preview(false), preview(undefined)]) {
    assert.doesNotMatch(text, /data-preview-action/);
    assert.match(text, /帮助：\/db help/);
  }
  const over = preview(true, false, template.replace("\\r", "\\n"));
  assert.match(over, /最多 1 个按钮/);
  assert.doesNotMatch(over, /data-preview-action|拆分.*按钮/);
});

test("Field hints distinguish unrecognized fields from optional ones without warning on link metrics", () => {
  const catalog = { kinds: ["DYNAMIC", "VIDEO"].map(key => ({key, fields:["name"]})),
    fields: ["name", "area", "play"].map(key => ({key, label:key})) };
  const local = createMessageTemplateEditor({document:{}, esc:String, attr:String, catalog});
  const value = "{name} {typo} {typo} {area}";
  const html = local.renderMessageTemplatePreview(value, "DYNAMIC");
  assert.equal(html.match(/未识别的字段/g)?.length, 1);
  assert.match(html, /当前模板可能不提供 \{area\}/);
  assert.match(local.editorHtml({value, kind:"DYNAMIC"}), /has-warning/);
  assert.doesNotMatch(local.renderMessageTemplatePreview("{play} {follow}", "VIDEO"), /template-preview-warning/);
  assert.doesNotMatch(editor.renderMessageTemplatePreview(value, "DYNAMIC"), /template-preview-warning/);
});

test("Action descriptions and button captions are escaped and never become active markup", () => {
  const encode = value => String(value).replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");
  const local = createMessageTemplateEditor({ document: {}, esc: encode, attr: encode });
  const preview = local.renderMessageTemplatePreview('{rich}[[<b>名称</b>|input:"><i>示例</i>]]', "DYNAMIC");
  assert.match(preview, /title="预填文字：&quot;&gt;&lt;i&gt;/);
  assert.match(preview, /&lt;b&gt;名称/);
  assert.doesNotMatch(preview, /<i>|<b>|<a\b/);
});

test("Only literal commands and inputs become actions; URL and label fields remain usable", () => {
  const source = "[[查询|cmd:/db new {uid}]]\\n[[搜索|input:{name}]]\\n[[查询|/db {uid}]]\\n[[{name}|{link}]]";
  for (const template of ["{rich}" + source, "{format:markdown}" + source + "{/format}"]) {
    const preview = formatEditor.renderMessageTemplatePreview(template, "DYNAMIC");
    assert.equal(preview.match(/template-button-preview/g)?.length, 1);
    assert.match(preview, /template-button-preview">示例发布者/);
    assert.match(preview, /\[\[查询\|cmd:\/db new 000000000\]\]/);
    assert.match(preview, /\[\[搜索\|input:示例发布者\]\]/);
    assert.match(preview, /\[\[查询\|\/db 000000000\]\]/);
    assert.match(preview, /指令和预填内容不能使用动态字段/);
  }
});

test("Headings, quotes and bold ranges do not turn inner markup into buttons", () => {
  const button = "[[操作|cmd:/db help]]";
  const preview = formatEditor.renderMessageTemplatePreview("{rich}# " + button + "\\n> " + button + "\\n**" + button + "**", "DYNAMIC");
  assert.doesNotMatch(preview, /template-button-preview/);
  assert.equal(preview.match(/\[\[操作/g)?.length, 3);
});

test("The advertised keyboard size is checked per message and a whole invalid group becomes text", () => {
  const action = "[[帮助|cmd:/db help]]";
  const full = Array(25).fill(action).join("\\n");
  const preview = formatEditor.renderMessageTemplatePreview("{format:markdown}" + full + "\\r" + full + "\\n[[跳转|{link}]]{/format}", "DYNAMIC");
  assert.equal(preview.match(/template-keyboard-preview/g)?.length, 1);
  assert.equal(preview.match(/template-button-row/g)?.length, 5);
  assert.equal(preview.match(/template-button-preview/g)?.length, 25);
  assert.equal(preview.match(/帮助：\/db help/g)?.length, 25);
  assert.match(preview, /跳转：https:\/\/t.bilibili.com\/987654321/);
  assert.match(preview, /最多 25 个按钮/);
  assert.doesNotMatch(preview, /cmd:|\[\[/);
});

test("Label limits count Unicode code points, use the descriptor and do not leak to other formats", () => {
  const local = createMessageTemplateEditor({ document: {}, esc: String, attr: String, catalog: { formats: [
    { id: "markdown", label: "Markdown", buttonLimits: { maxButtons: 3, maxLabelCodePoints: 2, maxButtonsPerRow: 1 } },
  ] } });
  const render = value => local.renderMessageTemplatePreview("{format:markdown}" + value + "{/format}", "DYNAMIC");
  const boundary = "\u{1f600}".repeat(2);
  const valid = render("[[搜索|input:搜索]]\\n[[" + boundary + "|input:关键词]]");
  assert.equal(valid.match(/template-button-row/g)?.length, 2);
  const invalid = render("[[搜索|input:搜索]]\\n[[" + boundary + "字|input:关键词]]");
  assert.doesNotMatch(invalid, /template-keyboard-preview|input:|搜索：搜索/);
  assert.ok(invalid.includes("搜索<br>" + boundary + "字：关键词"));
  assert.match(invalid, /标签最多 2 个字符/);
  const other = local.renderMessageTemplatePreview("{format:unknown}[[长标签|input:关键词]]{/format}", "DYNAMIC");
  assert.match(other, /\[\[长标签\|input:关键词\]\]/);
  assert.doesNotMatch(other, /template-button-preview|标签最多/);
});

test("Plain preview keeps link and action targets without changing template markup", () => {
  const value = "{format:markdown}## {name}\\n**重点**\\n[原文]({link})\\n[[帮助|cmd:/db help]]\\n---{/format}";
  const html = formatEditor.editorHtml({ kind: "DYNAMIC", value });
  assert.match(html, /data-preview-mode="plain"/);
  const plain = formatEditor.renderMessageTemplatePreview(value, "DYNAMIC", true);
  assert.match(plain, /示例发布者<br>重点<br>原文：https:\/\/t.bilibili.com\/987654321<br>帮助：\/db help<br>──────/);
  assert.doesNotMatch(plain, /<strong|template-button-preview|template-link|cmd:|\*\*/);
  assert.match(formatEditor.renderMessageTemplatePreview(value, "DYNAMIC"), /template-button-preview/);
});

test("Preview uses syntax and media support per batch, keeping explicit formatting separate from auto mode", () => {
  const local = createMessageTemplateEditor({ document: {}, esc: String, attr: String, catalog: { formats: [
    { id: "markdown", label: "测试格式", syntax: "RICH", supportsVideo: false, automaticRichText: false },
    { id: "example", label: "其他格式", syntax: "RICH", supportsVideo: true },
    { id: "raw", label: "原样", syntax: "PLAIN", previewMode: "MARKDOWN" },
  ] } });
  const value = "{rich}**默认**{format:markdown}{video}\\n[[帮助|cmd:/db help]]\\r**下一条**[[查看|{link}]]{/format}" +
    "{format:example}{video}**其他**{/format}{format:raw}**原样**{/format}";
  const preview = local.renderMessageTemplatePreview(value, "VIDEO");
  assert.match(preview, /未开启自动排版/);
  assert.match(preview, /不支持视频混排/);
  assert.match(preview, /帮助：\/db help/);
  assert.doesNotMatch(preview, /<strong>默认/);
  assert.equal(preview.match(/template-button-preview/g)?.length, 1);
  assert.match(preview, /<strong>下一条<\/strong>/);
  assert.match(preview, /<strong>其他<\/strong>/);
  assert.match(preview, /\*\*原样\*\*/);
});

test("Non-text placeholders do not become button labels or targets", () => {
  const html = formatEditor.renderMessageTemplatePreview("{format:markdown}[[{draw}|{link}]] [[图片|{images}]]{/format}", "DYNAMIC");
  assert.match(html, /不能作为按钮/);
  assert.doesNotMatch(html, /template-button-preview/);
});

test("Template structure errors identify the line and keep valid custom formats editable", () => {
  assert.equal(editor.templateError("{rich}前文{format:unloaded-v2}正文{/format}{>>}消息{<<}"), "");
  assert.match(editor.templateError("开头\\n{format:markdown}正文"), /第 2 行.*\{\/format\}/);
  assert.match(editor.templateError("{>>}第一条\n{format:markdown}第二条{/format}{<<}"), /第 2 行.*嵌套/);
  assert.match(editor.templateError("{format:BAD}内容{/format}"), /格式 ID/);
  assert.match(editor.templateError("内容{<<}"), /开始标记/);
  assert.match(editor.templateError("{>>}内容{/format}"), /\{<<\}/);
  assert.equal(editor.templateError(""), "");
});

test("Editor offers distinct views, keeps the full source and includes catalog-only fields", () => {
  const catalog = { kinds: [{ key: "DYNAMIC", fields: ["draw", "futureField", "atAll"] }],
    fields: [{ key: "draw", label: "绘图" }, { key: "futureField", label: "扩展字段" }, { key: "atAll", label: "@全体" }] };
  const local = createMessageTemplateEditor({ document: {}, esc: String, attr: String, catalog });
  const html = local.editorHtml({ value: "{rich}## 标题\\n{draw}", kind: "DYNAMIC" });
  assert.match(html, /data-template-view="builder"/);
  assert.match(html, /data-template-view="source"/);
  assert.match(html, /data-template-view="preview"/);
  assert.match(html, /id="messageTemplateSourceInput"[^>]*>\{rich\}## 标题\n\{draw\}/);
  assert.match(html, /data-template-token="\{futureField\}"/);
  assert.match(html, /data-template-block-action="duplicate"/);
});

test("Invalid source cannot be applied and a corrected mixed template is returned unchanged", () => {
  const input = { value: "{rich}标题\\n{format:markdown}错误{<<}" };
  const local = createMessageTemplateEditor({ document: { getElementById: () => input } });
  assert.throws(() => local.editorValue(), /第 2 行.*结束标记/);
  assert.equal(input.value, "{rich}标题\\n{format:markdown}错误{<<}");
  input.value = "{rich}标题\\n{format:markdown}**正文**{/format}{>>}甲\\r乙{<<}";
  assert.equal(local.editorValue(), input.value);
  input.value = "";
  assert.equal(local.editorValue(), "");
});

test("Mixed templates expose copy and undo controls without applying rich styling to custom plain formats", () => {
  const value = "{rich}**普通**{format:card}**卡片**{/format}{>>}**节点一**\\r节点二{<<}";
  const html = formatEditor.editorHtml({ value, kind: "DYNAMIC" });
  assert.equal(html.match(/data-template-block-action="duplicate"/g)?.length, 3);
  assert.equal(html.match(/data-template-node-action="duplicate"/g)?.length, 2);
  assert.match(html, /data-template-undo hidden/);
  const preview = formatEditor.renderMessageTemplatePreview(value, "DYNAMIC");
  assert.match(preview, /<strong>普通<\/strong>/);
  assert.match(preview, /\*\*卡片\*\*/);
  assert.match(preview, /<strong>节点一<\/strong>/);
});

test("Palette buttons and inline fields keep the same category, including custom fields", () => {
  const keys = ["draw", "name", "link", "futureField"];
  const catalog = { kinds: [{ key: "DYNAMIC", fields: keys }], fields: keys.map(key => ({ key, label: key })) };
  const local = createMessageTemplateEditor({ document: {}, esc: String, attr: String, catalog });
  const html = local.editorHtml({ kind: "DYNAMIC", value: "{draw}{name}{>>}{link}{futureField}{<<}" });
  const groups = [...html.matchAll(/data-template-token="\{(\w+)\}" data-token-group="(\w+)"/g)].map(match => match.slice(1));
  const expected = [["draw", "media"], ["name", "identity"], ["link", "content"], ["futureField", "other"]];
  assert.deepEqual(groups, [...expected, ...expected]);
});
