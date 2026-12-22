export function createMessageTemplateEditor(deps) {
  const fieldCatalog = deps.catalog;
  const esc = deps.esc;
  const attr = deps.attr;
  const doc = deps.document || document;
  const dropRangeRects = new WeakMap();
  const MENTION_ALL_TOKEN = "{atAll}";
  const mentionDisabledTitle = "此处不支持 @全体，发送时将忽略该字段。";
  // Lucide icons, ISC/MIT: see lucide-LICENSE.txt.
  const icons = {
    up: '<path d="m18 15-6-6-6 6"/>',
    down: '<path d="m6 9 6 6 6-6"/>',
    duplicate: '<rect x="8" y="8" width="14" height="14" rx="2" ry="2"/><path d="M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2"/>',
    delete: '<path d="M3 6h18M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2M10 11v6M14 11v6"/>',
    undo: '<path d="M9 14 4 9l5-5"/><path d="M4 9h10a6 6 0 0 1 0 12h-2"/>',
    "bold": "<path d=\"M6 12h9a4 4 0 0 1 0 8H7a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1h7a4 4 0 0 1 0 8\" />",
    "heading-1": "<path d=\"M4 12h8\" /><path d=\"M4 18V6\" /><path d=\"M12 18V6\" /><path d=\"m17 12 3-2v8\" />",
    "heading-2": "<path d=\"M4 12h8\" /><path d=\"M4 18V6\" /><path d=\"M12 18V6\" /><path d=\"M21 18h-4c0-4 4-3 4-6 0-1.5-2-2.5-4-1\" />",
    "link": "<path d=\"M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71\" /><path d=\"M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71\" />",
    "minus": "<path d=\"M5 12h14\" />",
    "text-quote": "<path d=\"M17 6H3\" /><path d=\"M21 12H8\" /><path d=\"M21 18H8\" /><path d=\"M3 12v6\" />"
  };
  const RICH = "{rich}";
  const bodyOf = value => value.startsWith(RICH) ? value.slice(RICH.length) : value;
  const formats = fieldCatalog?.formats || [];
  const formatFor = id => formats.find(item => item.id === id);
  const usesRichSyntax = id => {
    const format = formatFor(id);
    return format?.syntax ? format.syntax === "RICH" : id === "markdown" || format?.previewMode === "MARKDOWN";
  };
  const mediaField = /\{(?:draw|images|cover|video|atAll)\}/;
  const allowAtAll = id => !id || formatFor(id)?.allowMentionAll !== false;
  const tools = [
    ["heading-1", "大标题", "# ", "标题"], ["heading-2", "小标题", "## ", "标题"],
    ["bold", "加粗", "**", "加粗文字", "**"], ["link", "文字链接", "[", "查看原文", "]({link})"],
    ["text-quote", "引用", "> ", "引用内容"], ["minus", "分割线", "---", ""],
  ];

  function iconHtml(name) {
    return '<svg aria-hidden="true" width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' + icons[name] + '</svg>';
  }

  function formatToolbar(enabled) {
    return '<div class="template-format-bar"><label title="普通消息和合并转发的文字排版"><input type="checkbox" data-rich-toggle ' + (enabled ? "checked" : "") + '>默认格式富文本</label>' +
      '<div class="template-format-tools" role="group" aria-label="文字排版" ' + (enabled ? "" : "hidden") + '>' +
      tools.map(([icon, name]) => '<button type="button" class="compact template-icon-button" title="' + name + '" aria-label="' + name + '" data-format="' + icon + '">' +
        iconHtml(icon) + '</button>').join("") + '</div></div>';
  }

  function formatSelect(id = "") {
    if (!formats.length && !id) return "";
    const options = [{ id: "", label: "默认格式" }, ...formats];
    if (id && !formatFor(id)) options.push({ id, label: id + "（未加载）" });
    return '<select class="template-format-select" data-message-format aria-label="消息格式">' +
      options.map(item => '<option value="' + attr(item.id) + '"' + (item.id === id ? " selected" : "") +
        ' title="' + attr(item.description || item.label) + '">' + esc(item.label) + '</option>').join("") + '</select>';
  }

  function formatSnippets(id) {
    const format = formatFor(id);
    if (!format) return "";
    return (format.snippets || []).map((item, index) =>
      '<button type="button" class="compact template-tint" data-format-snippet="' + index + '" title="' + attr(item.description || item.snippet) + '">' + esc(item.label) + '</button>'
    ).join("");
  }

  function selectionParts(content) {
    const selection = doc.getSelection();
    const range = selection?.rangeCount ? selection.getRangeAt(0) : null;
    const inside = range && content.contains(range.commonAncestorContainer);
    let selected = "";
    let before = contentSource(content);
    let after = "";
    if (inside) {
      const source = part => {
        const holder = doc.createElement("div");
        holder.append(part.cloneContents());
        return encodeLineBreaks(readContentText(holder));
      };
      selected = source(range);
      const part = doc.createRange();
      part.selectNodeContents(content);
      part.setEnd(range.startContainer, range.startOffset);
      before = source(part);
      part.selectNodeContents(content);
      part.setStart(range.endContainer, range.endOffset);
      after = source(part);
    }
    return {
      selected,
      start: before && !before.endsWith("\\n") ? "\\n" : "",
      end: after && !after.startsWith("\\n") ? "\\n" : "",
    };
  }

  function formatSelection(content, kind, name) {
    const [, , prefix, sample, suffix] = tools.find(tool => tool[0] === name);
    const { selected, start, end } = selectionParts(content);
    const value = selected || sample;
    const body = name === "minus" ? "---" + (selected ? "\\n" + selected : "") :
      value.split("\\n").map(line => line ? prefix + line + (suffix || "") : "").join("\\n");
    insertSourceIntoContent(content, suffix ? body : start + body + end, kind);
  }

  function webUrl(value) {
    if (!/^https?:\/\//i.test(value) || /[\s\\<>"{}]/.test(value)) return false;
    try {
      const url = new URL(value);
      return !!url.hostname && !url.username && !url.password;
    } catch { return false; }
  }

  function previewButton(match, fill, warnings) {
    if (mediaField.test(match[1]) || mediaField.test(match[2])) {
      warnings.add("图片、视频和 @全体不能作为按钮标签或目标，本按钮按普通内容发送。");
      return null;
    }
    const label = fill(match[1]).trim();
    const raw = match[2].trimStart();
    const controls = /[\x00-\x1f\x7f-\x9f]/;
    if (!label || controls.test(label)) return null;
    let target;
    if (/^(?:cmd:|input:|\/)/i.test(raw)) {
      if (/\{[a-zA-Z0-9_]+\}/.test(raw)) {
        warnings.add("指令和预填内容不能使用动态字段，相关按钮将作为普通文字发送。");
        return null;
      }
      const input = /^input:/i.test(raw);
      target = input ? raw.slice(6) : raw.replace(/^cmd:/i, "").trim();
      if (!target.trim() || target.length > 500 || controls.test(target)) return null;
      if (!input && !/^\/(?!\/)./.test(target)) return null;
    } else {
      target = fill(raw).trim();
      if (!webUrl(target)) return null;
    }
    const style = (match[3] || "").trim();
    const variant = /^(primary|solid|4)$/i.test(style) ? " primary" : /^(danger|red|3)$/i.test(style) ? " danger" : "";
    return { label, target, variant };
  }

  function richPreview(source, fill, format, explicit, plain) {
    const buttons = [];
    const warnings = new Set();
    const limits = format?.buttonLimits;
    if (!plain && !explicit && format?.automaticRichText === false) {
      warnings.add(format.label + " 未开启自动排版，默认格式将按普通消息发送。");
      plain = true;
    }
    if (!plain && format?.supportsVideo === false && source.includes("{video}")) {
      warnings.add(format.label + " 不支持视频混排，含视频时本条按普通消息发送。建议将视频单独分条。");
      plain = true;
    }
    const text = value => esc(fill(value)).replace(/\n/g, "<br>");
    // 和 RichTemplate 一样，先在原始模板上识别单层排版，再填入字段值。
    const inline = /\[\[([^|\]\n]+)\|([^|\]\n]*)(?:\|([^\]\n]*))?\]\]|\*\*([^*\n]+)\*\*|\[([^\[\]\n]+)\]\(([^()\s]*)\)/g;
    const lines = source.split("\n").map(line => {
      if (/^(---|\*\*\*)$/.test(line)) return [plain ? "──────" : "<hr>"];
      if (line.startsWith("## ")) return [plain ? text(line.slice(3)) : '<strong class="template-h2">' + text(line.slice(3)) + '</strong>'];
      if (line.startsWith("# ")) return [plain ? text(line.slice(2)) : '<strong class="template-h1">' + text(line.slice(2)) + '</strong>'];
      if (line.startsWith("> ")) return [plain ? text(line.slice(2)) : '<span class="template-quote">' + text(line.slice(2)) + '</span>'];
      const parts = [];
      let start = 0;
      for (const match of line.matchAll(inline)) {
        parts.push(text(line.slice(start, match.index)));
        if (match[1]) {
          const button = previewButton(match, fill, warnings);
          if (button) buttons.push(button);
          parts.push(button || text(match[0]));
        } else if (match[4]) {
          parts.push(plain ? text(match[4]) : '<strong>' + text(match[4]) + '</strong>');
        } else {
          const label = fill(match[5]);
          const url = fill(match[6]).trim();
          if (mediaField.test(match[5]) || mediaField.test(match[6])) parts.push(text(match[0]));
          else if (webUrl(url)) {
            const caption = label.trim() ? label : url;
            parts.push(plain ? esc(caption === url ? url : caption + '：' + url) : '<span class="template-link">' + esc(caption) + '</span>');
          } else if (url) parts.push(esc(label + '：' + url));
        }
        start = match.index + match[0].length;
      }
      parts.push(text(line.slice(start)));
      return parts;
    });

    const tooMany = !plain && limits && buttons.length > limits.maxButtons;
    const tooLong = !plain && limits && buttons.some(button => Array.from(button.label).length > limits.maxLabelCodePoints);
    if (tooMany) warnings.add("每条消息最多 " + limits.maxButtons + " 个按钮，本条所有按钮将转为文字。");
    if (tooLong) warnings.add("按钮标签最多 " + limits.maxLabelCodePoints + " 个字符，本条所有按钮将转为文字。");
    const keyboard = !plain && buttons.length && !tooMany && !tooLong;
    const body = lines.map(parts => {
      const html = parts.map(part => {
        if (typeof part === "string") return part;
        if (keyboard) return "";
        return esc(part.label === part.target ? part.label : part.label + "：" + part.target);
      }).join("");
      return keyboard && !html.trim() && parts.some(part => typeof part !== "string") ? null : html;
    }).filter(line => line !== null).join("<br>");
    const notice = Array.from(warnings, warning => '<div class="template-preview-warning">' + esc(warning) + '</div>').join("");
    if (!keyboard) return notice + body;
    const rowSize = limits?.maxButtonsPerRow > 0 ? limits.maxButtonsPerRow : buttons.length;
    const rows = [];
    for (let i = 0; i < buttons.length; i += rowSize) {
      const row = buttons.slice(i, i + rowSize).map(button =>
        '<span class="template-button-preview' + button.variant + '">' + esc(button.label) + '</span>');
      rows.push('<div class="template-button-row">' + row.join("") + '</div>');
    }
    return notice + (body || "请选择操作") + '<div class="template-keyboard-preview">' + rows.join("") + '</div>';
  }

  function editorHtml(options) {
    const kind = normalizeKind(options.kind);
    const value = String(options.value || "");
    const fields = tokenPaletteHtml(kind);
    const batches = messageTemplatePreviewBatches(value, kind);
    return `
      <div class="message-template-editor-modal${options.extraClass ? " " + attr(options.extraClass) : ""}" data-message-template-editor data-view="builder">
        <textarea id="messageTemplateEditorInput" hidden>${esc(value)}</textarea>
        <div class="template-workbench-head">
          <div class="template-views" role="group" aria-label="模板视图">
            <button type="button" class="compact" data-template-view="builder" aria-pressed="true">编排</button>
            <button type="button" class="compact" data-template-view="source" aria-pressed="false">源码</button>
            <button type="button" class="compact" data-template-view="preview" aria-pressed="false">预览</button>
          </div>
          <span class="template-kind-label">${esc(templateKindLabel(kind))}</span>
          <div class="template-delete-zone" data-delete-zone hidden>${iconHtml("delete")}移除字段</div>
          <div class="message-template-builder-actions" data-builder-only>
            <button type="button" class="compact template-icon-button" data-template-undo hidden title="撤销删除" aria-label="撤销删除">${iconHtml("undo")}</button>
            <button type="button" class="compact template-tint" data-template-add-block="message">添加消息</button>
            <button type="button" class="compact template-tint" data-template-add-block="forward">添加合并转发</button>
          </div>
        </div>
        <div class="template-issue" id="messageTemplateIssue" role="alert" hidden></div>
        <div class="message-template-editor-pane">
          ${fields ? `<details class="message-template-token-section" open>
            <summary>插入字段<span data-template-destination></span></summary>
            <div class="template-field-groups">${fields}</div>
          </details>` : ""}
          ${formatToolbar(value.startsWith(RICH))}
          <div class="template-block-scroll"><div id="messageTemplateBlockList" class="message-template-block-list">
            ${renderEditorBlocks(parseTemplateBlocks(bodyOf(value)), kind)}
          </div></div>
          <div class="message-template-source-panel" hidden>
            <textarea id="messageTemplateSourceInput" class="message-template-editor-input" aria-label="模板源码" aria-describedby="messageTemplateIssue" spellcheck="false" wrap="soft">${esc(sourceDisplayValue(value))}</textarea>
          </div>
        </div>
        <div class="message-template-preview-pane">
          <div class="message-template-preview-head">
            <div class="template-views template-preview-modes" role="group" aria-label="消息预览">
              <button type="button" class="compact" data-preview-mode="format" aria-pressed="true">格式预览</button>
              <button type="button" class="compact" data-preview-mode="plain" aria-pressed="false">普通消息</button>
            </div>
            <span id="messageTemplateEditorStats" class="sub-line">${esc(previewStats(batches))}</span>
          </div>
          <div id="messageTemplateEditorPreview" class="message-template-preview">${renderPreviewBatches(batches)}</div>
        </div>
      </div>`;
  }

  function editorValue() {
    const value = doc.getElementById("messageTemplateEditorInput").value;
    const error = templateError(value);
    if (error) throw new Error(error);
    return value;
  }

  function bindEditor(options = {}) {
    const kind = normalizeKind(options.kind);
    const root = doc.querySelector("[data-message-template-editor]");
    const hiddenInput = doc.getElementById("messageTemplateEditorInput");
    const blockList = doc.getElementById("messageTemplateBlockList");
    const sourceInput = doc.getElementById("messageTemplateSourceInput");
    const preview = doc.getElementById("messageTemplateEditorPreview");
    const stats = doc.getElementById("messageTemplateEditorStats");
    if (!root || !hiddenInput || !blockList || !preview) return;

    let activeContent = blockList.querySelector("[data-template-content]");
    const toggle = root.querySelector("[data-rich-toggle]");
    const toolbar = root.querySelector(".template-format-tools");
    const issue = root.querySelector("#messageTemplateIssue");
    const destination = root.querySelector("[data-template-destination]");
    const mention = root.querySelector('button[data-template-token="{atAll}"]');
    const mentionTitle = mention?.title;
    const undo = root.querySelector("[data-template-undo]");
    const deleteZone = root.querySelector("[data-delete-zone]");
    const viewButtons = root.querySelectorAll("[data-template-view]");
    const previewModes = root.querySelectorAll("[data-preview-mode]");
    let plainPreview = false;
    let builderValue = hiddenInput.value;
    let sourceValue = null;
    let lastDeletion = null;
    let draggingChip = null;
    let draggingToken = "";
    let savedRange = null;

    function refreshToolbar() {
      const source = root.dataset.view === "source";
      const block = activeContent.closest("[data-template-block]");
      const node = activeContent.closest("[data-template-node]");
      const format = block.dataset.messageFormat;
      toolbar.hidden = format ? !usesRichSyntax(format) : !toggle.checked;
      root.querySelectorAll(".is-current").forEach(el => el.classList.remove("is-current"));
      block.classList.add("is-current");
      node?.classList.add("is-current");
      if (destination) {
        const title = block.querySelector(".message-template-builder-block-title").textContent;
        const suffix = node ? " · " + node.querySelector(".message-template-forward-editor-node-head > span").textContent : "";
        destination.textContent = source ? "源码" : title + suffix;
      }
      if (mention) {
        mention.disabled = !source && !canInsertTokenIntoContent(activeContent, MENTION_ALL_TOKEN);
        mention.draggable = !mention.disabled;
        mention.title = mention.disabled ? mentionDisabledTitle : mentionTitle;
      }
    }

    function refreshPreview(value) {
      const { segments, error } = parseTemplate(bodyOf(value));
      issue.hidden = !error;
      issue.textContent = error || "";
      sourceInput.setAttribute("aria-invalid", String(!!error));
      const batches = error ? [] : messageTemplatePreviewBatches(value, kind, segments);
      preview.innerHTML = error ? '<div class="empty">模板有误，暂时无法预览</div>' : renderPreviewBatches(batches, plainPreview);
      stats.textContent = error ? "" : previewStats(batches);
    }

    previewModes.forEach(button => button.addEventListener("click", () => {
      plainPreview = button.dataset.previewMode === "plain";
      previewModes.forEach(mode => mode.setAttribute("aria-pressed", String(mode === button)));
      refreshPreview(hiddenInput.value);
    }));

    function refreshOutputs(value) {
      hiddenInput.value = value;
      refreshPreview(value);
      options.onInput?.(value);
    }

    function commitBuilder() {
      const value = serializeBuilder(blockList);
      builderValue = toggle.checked && value ? RICH + value : value;
      refreshOutputs(builderValue);
    }

    function commitStructure(content) {
      updateEditorState(blockList);
      activeContent = content;
      refreshToolbar();
      content.focus({ preventScroll: true });
      content.scrollIntoView({ block: "nearest" });
      commitBuilder();
    }

    function changeView(view) {
      if (view === "builder" && !issue.hidden && root.dataset.view !== "builder") {
        changeView("source");
        sourceInput.focus();
        return;
      }
      // 空消息没有序列化表示。只有用户改过源码才重建编排区。
      if (view === "builder" && hiddenInput.value !== builderValue) {
        const index = Array.from(blockList.querySelectorAll("[data-template-content]")).indexOf(activeContent);
        builderValue = hiddenInput.value;
        toggle.checked = builderValue.startsWith(RICH);
        blockList.innerHTML = renderEditorBlocks(parseTemplateBlocks(bodyOf(builderValue)), kind);
        const contents = blockList.querySelectorAll("[data-template-content]");
        activeContent = contents[Math.min(index, contents.length - 1)] || contents[0];
        savedRange = null;
        lastDeletion = null;
        undo.hidden = true;
        updateEditorState(blockList);
      }
      if (view === "source" && hiddenInput.value !== sourceValue) {
        sourceValue = hiddenInput.value;
        const source = sourceDisplayValue(sourceValue);
        if (sourceInput.value !== source) sourceInput.value = source;
      }
      root.dataset.view = view;
      viewButtons.forEach(button => button.setAttribute("aria-pressed", String(button.dataset.templateView === view)));
      root.querySelectorAll("[data-builder-only], .template-block-scroll, .template-format-bar").forEach(el => el.hidden = view !== "builder");
      root.querySelector(".message-template-source-panel").hidden = view !== "source";
      root.querySelector(".message-template-editor-pane").hidden = view === "preview";
      refreshToolbar();
    }

    viewButtons.forEach(button => button.addEventListener("click", () => changeView(button.dataset.templateView)));
    blockList.addEventListener("focusout", event => {
      if (event.target !== activeContent) return;
      const selection = doc.getSelection();
      const range = selection?.rangeCount ? selection.getRangeAt(0) : null;
      savedRange = range && activeContent.contains(range.commonAncestorContainer) ? range.cloneRange() : null;
    });
    function restoreSelection() {
      if (doc.activeElement === activeContent || !savedRange || !activeContent.contains(savedRange.commonAncestorContainer)) return;
      const selection = doc.getSelection();
      selection.removeAllRanges();
      selection.addRange(savedRange);
    }

    toggle.addEventListener("change", () => {
      refreshToolbar();
      commitBuilder();
    });
    toolbar.querySelectorAll("[data-format]").forEach(button => {
      button.addEventListener("mousedown", event => event.preventDefault());
      button.addEventListener("click", () => {
        restoreSelection();
        formatSelection(activeContent, kind, button.dataset.format);
        commitBuilder();
      });
    });
    blockList.addEventListener("change", event => {
      const select = event.target.closest?.("select[data-message-format]");
      if (!select) return;
      const block = select.closest("[data-template-block]");
      const id = select.value;
      block.dataset.messageFormat = id;
      activeContent = block.querySelector("[data-template-content]");
      const allowed = allowAtAll(id);
      activeContent.dataset.templateAllowAtAll = String(allowed);
      activeContent.querySelectorAll("[data-template-token]").forEach(chip => {
        if (chip.dataset.templateToken !== MENTION_ALL_TOKEN) return;
        chip.classList.toggle("is-disabled", !allowed);
        chip.title = allowed ? MENTION_ALL_TOKEN : mentionDisabledTitle;
      });
      activeContent.dataset.placeholder = formatFor(id)?.placeholder || "消息内容";
      activeContent.setAttribute("aria-label", activeContent.dataset.placeholder);
      block.querySelector("[data-format-snippets]").innerHTML = formatSnippets(id);
      refreshToolbar();
      commitBuilder();
    });
    blockList.addEventListener("mousedown", event => {
      if (event.target.closest?.("[data-format-snippet]")) event.preventDefault();
    });
    function readSource() {
      sourceValue = encodeLineBreaks(sourceInput.value);
      refreshOutputs(sourceValue);
    }

    root.querySelectorAll("button[data-template-token]").forEach(button => {
      button.addEventListener("click", () => {
        if (root.dataset.view === "source") {
          insertIntoTextarea(sourceInput, button.dataset.templateToken || "");
          readSource();
          return;
        }
        const token = button.dataset.templateToken || "";
        if (!canInsertTokenIntoContent(activeContent, token)) return;
        restoreSelection();
        insertSourceIntoContent(activeContent, token, kind);
        commitBuilder();
      });
      button.addEventListener("dragstart", event => {
        draggingToken = button.dataset.templateToken;
        event.dataTransfer?.setData("application/x-message-template-token", button.dataset.templateToken || "");
        event.dataTransfer?.setData("text/plain", button.dataset.templateToken || "");
        if (event.dataTransfer) event.dataTransfer.effectAllowed = "copy";
        event.dataTransfer?.setDragImage?.(transparentDragImage(), 0, 0);
      });
    });

    root.querySelectorAll("button[data-template-add-block]").forEach(button => {
      button.addEventListener("click", () => {
        const block = activeContent.closest("[data-template-block]");
        const html = button.dataset.templateAddBlock === "forward"
          ? renderForwardBlock(defaultForwardBlock(kind), kind)
          : renderMessageBlock({ text: "" }, kind);
        block.insertAdjacentHTML("afterend", html);
        commitStructure(block.nextElementSibling.querySelector("[data-template-content]"));
      });
    });

    blockList.addEventListener("focusin", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (content) {
        activeContent = content;
        refreshToolbar();
      }
    });
    blockList.addEventListener("input", event => {
      if (event.target.closest?.("[data-template-content]")) commitBuilder();
    });
    blockList.addEventListener("beforeinput", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (!content || !["insertParagraph", "insertLineBreak"].includes(event.inputType)) return;
      event.preventDefault();
      activeContent = content;
      insertSourceIntoContent(content, "\\n", kind);
      commitBuilder();
    });
    blockList.addEventListener("keydown", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (!content || event.isComposing || event.key !== "Enter") return;
      event.preventDefault();
      activeContent = content;
      insertSourceIntoContent(content, "\\n", kind);
      commitBuilder();
    });
    blockList.addEventListener("paste", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (!content) return;
      event.preventDefault();
      const text = event.clipboardData?.getData("text/plain") || "";
      if (!text) return;
      activeContent = content;
      insertSourceIntoContent(content, encodeLineBreaks(text), kind);
      commitBuilder();
    });
    blockList.addEventListener("click", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (content) activeContent = content;

      const snippet = event.target.closest?.("[data-format-snippet]");
      if (snippet) {
        const block = snippet.closest("[data-template-block]");
        const item = formatFor(block.dataset.messageFormat)?.snippets?.[Number(snippet.dataset.formatSnippet)];
        if (!item) return;
        activeContent = block.querySelector("[data-template-content]");
        restoreSelection();
        let source = encodeLineBreaks(item.snippet);
        if (source.startsWith("[[")) {
          const { start, end } = selectionParts(activeContent);
          source = start + source + end;
        }
        insertSourceIntoContent(activeContent, source, kind);
        commitBuilder();
        return;
      }

      const action = event.target.closest?.("[data-template-block-action], [data-template-node-action]");
      if (action) {
        const nodeAction = action.dataset.templateNodeAction;
        const item = action.closest(nodeAction ? "[data-template-node]" : "[data-template-block]");
        editItem(item, nodeAction || action.dataset.templateBlockAction);
        return;
      }
      const addNode = event.target.closest?.("button[data-template-add-node]");
      if (addNode) {
        const nodes = addNode.closest("[data-template-block]").querySelector(".message-template-forward-editor-nodes");
        nodes.insertAdjacentHTML("beforeend", renderForwardNode({ text: "" }, kind));
        commitStructure(nodes.lastElementChild.querySelector("[data-template-content]"));
      }
    });

    function editItem(item, action) {
      let target = item;
      if (action === "duplicate") {
        target = item.cloneNode(true);
        const select = target.querySelector("select[data-message-format]");
        if (select) select.value = item.dataset.messageFormat;
        item.after(target);
      } else if (action === "delete") {
        const list = item.parentElement;
        const next = item.nextElementSibling;
        target = next || item.previousElementSibling;
        item.remove();
        const needsPlaceholder = !target;
        if (needsPlaceholder) {
          list.innerHTML = renderEditorBlocks([], kind);
          target = list.firstElementChild;
        }
        // 只恢复被删元素，保留其他消息在删除后的修改。
        lastDeletion = { item, list, next, placeholder: needsPlaceholder ? target : null };
        undo.hidden = false;
      } else if (action === "up") item.previousElementSibling?.before(item);
      else if (action === "down") item.nextElementSibling?.after(item);
      commitStructure(target.contains(activeContent) ? activeContent : target.querySelector("[data-template-content]"));
    }

    undo.addEventListener("click", () => {
      if (!lastDeletion) return;
      const { item, list, next, placeholder } = lastDeletion;
      if (placeholder && !placeholder.dataset.messageFormat && !readContentText(placeholder.querySelector("[data-template-content]"))) placeholder.remove();
      const anchor = next || placeholder;
      list.insertBefore(item, anchor?.parentElement === list ? anchor : null);
      lastDeletion = null;
      undo.hidden = true;
      commitStructure(item.querySelector("[data-template-content]"));
    });

    blockList.addEventListener("dragstart", event => {
      const chip = event.target.closest?.(".message-template-field-chip");
      if (!chip) return;
      draggingChip = chip;
      draggingToken = chip.dataset.templateToken;
      deleteZone.hidden = false;
      chip.classList.add("is-moving");
      event.dataTransfer?.setData("application/x-message-template-token", chip.dataset.templateToken || "");
      event.dataTransfer?.setData("text/plain", chip.dataset.templateToken || "");
      if (event.dataTransfer) event.dataTransfer.effectAllowed = "move";
      event.dataTransfer?.setDragImage?.(transparentDragImage(), 0, 0);
    });
    function finishDrag() {
      draggingChip = null;
      draggingToken = "";
      deleteZone.hidden = true;
      clearDragState(blockList);
    }
    root.addEventListener("dragend", finishDrag);
    blockList.addEventListener("dragover", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (!content) return;
      event.preventDefault();
      event.stopPropagation();
      const token = draggingToken;
      blockList.querySelectorAll(".message-template-content-editor.is-dragging").forEach(item => {
        if (item !== content) item.classList.remove("is-dragging");
      });
      blockList.querySelectorAll(".message-template-content-editor.is-drop-disabled").forEach(item => {
        if (item !== content) item.classList.remove("is-drop-disabled");
      });
      if (!canInsertTokenIntoContent(content, token)) {
        if (event.dataTransfer) event.dataTransfer.dropEffect = "none";
        content.classList.add("is-drop-disabled");
        removeDropCaret(blockList);
        return;
      }
      if (event.dataTransfer) event.dataTransfer.dropEffect = draggingChip ? "move" : "copy";
      content.classList.add("is-dragging");
      showDropCaret(blockList, content, event);
    });
    blockList.addEventListener("dragleave", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (content && !content.contains(event.relatedTarget)) {
        content.classList.remove("is-dragging");
        content.classList.remove("is-drop-disabled");
      }
    });
    blockList.addEventListener("drop", event => {
      const content = event.target.closest?.("[data-template-content]");
      if (!content) return;
      event.preventDefault();
      event.stopPropagation();
      content.classList.remove("is-dragging");
      const token = event.dataTransfer?.getData("application/x-message-template-token") || event.dataTransfer?.getData("text/plain") || draggingChip?.dataset?.templateToken || "";
      if (!canInsertTokenIntoContent(content, token)) {
        content.classList.remove("is-drop-disabled");
        finishDrag();
        return;
      }
      activeContent = content;
      placeCaretAtDropPosition(blockList, content, event);
      insertSourceIntoContent(content, token, kind);
      draggingChip?.remove();
      finishDrag();
      commitBuilder();
    });
    deleteZone.addEventListener("dragover", event => {
      if (!draggingChip) return;
      event.preventDefault();
      if (event.dataTransfer) event.dataTransfer.dropEffect = "move";
      clearDragState(blockList);
    });
    deleteZone.addEventListener("drop", event => {
      if (!draggingChip) return;
      event.preventDefault();
      draggingChip.remove();
      finishDrag();
      commitBuilder();
    });

    sourceInput.addEventListener("input", readSource);
    updateEditorState(blockList);
    refreshOutputs(hiddenInput.value);
    changeView(issue.hidden ? "builder" : "source");
  }

  function renderEditorBlocks(blocks, kind) {
    const list = blocks.length ? blocks : [{ type: "message", text: "" }];
    return list.map((block, index) => block.type === "forward" ? renderForwardBlock(block, kind, index) : renderMessageBlock(block, kind, index)).join("");
  }

  function renderMessageBlock(block, kind, index = 0) {
    return `<section class="message-template-builder-block" data-template-block data-template-block-type="message" data-message-format="${attr(block.format || "")}">
      <div class="message-template-builder-block-head">
        <span class="message-template-builder-block-title">消息 ${index + 1}</span>
        ${formatSelect(block.format)}
        <div class="message-template-builder-block-actions">
          ${controlButtonsHtml("block")}
        </div>
      </div>
      ${contentEditorHtml(block.text, kind, formatFor(block.format)?.placeholder || "消息内容", allowAtAll(block.format))}
      <div class="template-format-snippets" data-format-snippets>${formatSnippets(block.format)}</div>
    </section>`;
  }

  function renderForwardBlock(block, kind, index = 0) {
    const nodes = block.nodes && block.nodes.length ? block.nodes : [{ text: "" }];
    return `<section class="message-template-builder-block forward" data-template-block data-template-block-type="forward">
      <div class="message-template-builder-block-head">
        <span class="message-template-builder-block-title">合并转发 ${index + 1}</span>
        <div class="message-template-builder-block-actions">
          <button type="button" class="compact template-tint message-template-add-node-button" data-template-add-node>添加节点</button>
          ${controlButtonsHtml("block")}
        </div>
      </div>
      <div class="message-template-forward-editor-nodes">
        ${nodes.map((node, nodeIndex) => renderForwardNode(node, kind, nodeIndex)).join("")}
      </div>
    </section>`;
  }

  function renderForwardNode(node, kind, index = 0) {
    return `<div class="message-template-forward-editor-node" data-template-node>
      <div class="message-template-forward-editor-node-head">
        <span>节点 ${index + 1}</span>
        <div class="message-template-forward-editor-node-actions">
          ${controlButtonsHtml("node")}
        </div>
      </div>
      ${contentEditorHtml(node.text, kind, "节点内容", false)}
    </div>`;
  }

  function contentEditorHtml(source, kind, placeholder, allowMentionAll) {
    return `<div class="message-template-content-editor" contenteditable="true" role="textbox" aria-multiline="true" aria-label="${attr(placeholder)}" spellcheck="false" data-template-content data-template-allow-at-all="${allowMentionAll ? "true" : "false"}" data-placeholder="${attr(placeholder)}">${renderEditableContent(source, kind, allowMentionAll)}</div>`;
  }

  function controlButtonsHtml(scope) {
    const label = scope === "node" ? "节点" : "消息";
    return [["up", "上移"], ["down", "下移"], ["duplicate", "复制"], ["delete", "删除"]]
      .map(([action, verb]) => '<button type="button" class="compact template-icon-button" data-template-' + scope + '-action="' + action + '" title="' + verb + label + '" aria-label="' + verb + label + '">' + iconHtml(action) + '</button>').join("");
  }

  function renderEditableContent(source, kind, allowMentionAll = true) {
    const tokenRegex = /(?:\\n|\{[a-zA-Z0-9_]+\})/g;
    const value = String(source || "");
    let html = "";
    let index = 0;
    value.replace(tokenRegex, (match, offset) => {
      html += renderEditableText(value.slice(index, offset));
      html += match === "\\n" ? "<br>" : fieldChipHtml(match, kind, allowMentionAll);
      index = offset + match.length;
      return match;
    });
    html += renderEditableText(value.slice(index));
    return html;
  }

  function sourceDisplayValue(value) {
    return String(value || "").replace(/\\n/g, "\n");
  }

  function clearDragState(blockList) {
    blockList?.querySelectorAll(".message-template-field-chip.is-moving").forEach(item => item.classList.remove("is-moving"));
    blockList?.querySelectorAll(".message-template-content-editor.is-dragging").forEach(item => item.classList.remove("is-dragging"));
    blockList?.querySelectorAll(".message-template-content-editor.is-drop-disabled").forEach(item => item.classList.remove("is-drop-disabled"));
    removeDropCaret(blockList);
  }

  function transparentDragImage() {
    if (!transparentDragImage.canvas) {
      const canvas = doc.createElement("canvas");
      canvas.width = 1;
      canvas.height = 1;
      transparentDragImage.canvas = canvas;
    }
    return transparentDragImage.canvas;
  }

  function showDropCaret(blockList, content, event) {
    const range = rangeFromPoint(content, event);
    const rect = dropCaretRect(blockList, content, range);
    const caret = ensureDropCaret(blockList);
    caret.style.left = `${Math.max(rect.left, 0)}px`;
    caret.style.top = `${Math.max(rect.top, 0)}px`;
    caret.style.height = `${Math.max(rect.height, 16)}px`;
    caret.hidden = false;
  }

  function placeCaretAtDropPosition(blockList, content, event) {
    removeDropCaret(blockList);
    placeCaretFromRange(content, rangeFromPoint(content, event));
  }

  function ensureDropCaret(blockList) {
    let caret = blockList.querySelector(":scope > .message-template-drop-caret");
    if (!caret) {
      caret = doc.createElement("span");
      caret.className = "message-template-drop-caret";
      caret.hidden = true;
      blockList.appendChild(caret);
    }
    return caret;
  }

  function removeDropCaret(blockList) {
    blockList?.querySelector(":scope > .message-template-drop-caret")?.remove();
  }

  function rangeFromPoint(content, event) {
    const nativeRange = nativeRangeFromPoint(event);
    if (nativeRange && shouldUseNativeRange(content, event, nativeRange)) {
      return nativeRange;
    }
    return manualRangeFromPoint(content, event) || nativeRange || endRange(content);
  }

  function dropCaretRect(blockList, content, range) {
    const listRect = blockList.getBoundingClientRect();
    const contentRect = content.getBoundingClientRect();
    const rect = dropRangeRects.get(range) || range.getClientRects?.()[0] || range.getBoundingClientRect?.() || null;
    const fallbackTop = contentRect.top + 8;
    const fallbackLeft = contentRect.left + 8;
    return {
      left: (rect?.left || fallbackLeft) - listRect.left,
      top: (rect?.top || fallbackTop) - listRect.top,
      height: rect?.height || 18,
    };
  }

  function nativeRangeFromPoint(event) {
    let range = null;
    if (doc.caretRangeFromPoint) {
      range = doc.caretRangeFromPoint(event.clientX, event.clientY);
    } else if (doc.caretPositionFromPoint) {
      const position = doc.caretPositionFromPoint(event.clientX, event.clientY);
      if (position) {
        range = doc.createRange();
        range.setStart(position.offsetNode, position.offset);
      }
    }
    if (!range) return null;
    const chip = closestElement(range.commonAncestorContainer, ".message-template-field-chip");
    if (chip) {
      const rect = chip.getBoundingClientRect();
      const chipRange = doc.createRange();
      if (event.clientX < rect.left + rect.width / 2) chipRange.setStartBefore(chip);
      else chipRange.setStartAfter(chip);
      chipRange.collapse(true);
      dropRangeRects.set(chipRange, {
        left: event.clientX < rect.left + rect.width / 2 ? rect.left : rect.right,
        top: rect.top,
        height: rect.height,
      });
      return chipRange;
    }
    range.collapse(true);
    setRangeDropRect(range, rangeRect(range));
    return range;
  }

  function shouldUseNativeRange(content, event, range) {
    const rect = rangeRect(range);
    if (!rect) return false;
    const distance = distanceToRect(event.clientX, event.clientY, rect);
    if (distance <= 18) return true;
    const contentRect = content.getBoundingClientRect();
    if (distance <= 28) {
      const nearEdge = rect.left <= contentRect.left + 8 || rect.right >= contentRect.right - 8 || rect.top <= contentRect.top + 8 || rect.bottom >= contentRect.bottom - 8;
      if (nearEdge) return true;
    }
    return false;
  }

  function manualRangeFromPoint(content, event) {
    const anchors = collectCaretAnchors(content);
    if (!anchors.length) return endRange(content);
    let best = null;
    for (const anchor of anchors) {
      const score = anchorScore(anchor.rect, event.clientX, event.clientY);
      if (!best || score < best.score) best = { anchor, score };
    }
    if (!best) return endRange(content);
    return anchorToRange(best.anchor, content, event);
  }

  function collectCaretAnchors(content) {
    const anchors = [];
    const nodeFilter = doc.defaultView?.NodeFilter || NodeFilter;
    const walker = doc.createTreeWalker(content, nodeFilter.SHOW_TEXT | nodeFilter.SHOW_ELEMENT, {
      acceptNode(node) {
        if (node.nodeType === Node.TEXT_NODE) {
          return String(node.nodeValue || "").length ? nodeFilter.FILTER_ACCEPT : nodeFilter.FILTER_SKIP;
        }
        if (node.matches?.(".message-template-field-chip")) return nodeFilter.FILTER_ACCEPT;
        if (node.tagName === "BR") return nodeFilter.FILTER_ACCEPT;
        return nodeFilter.FILTER_SKIP;
      },
    });
    let node;
    while ((node = walker.nextNode())) {
      if (node.nodeType === Node.TEXT_NODE) {
        const rect = nodeRect(node);
        if (rect) anchors.push({ type: "text", node, rect });
        continue;
      }
      if (node.matches?.(".message-template-field-chip")) {
        anchors.push({ type: "chip", node, rect: node.getBoundingClientRect() });
        continue;
      }
      if (node.tagName === "BR") {
        const rect = brRect(node);
        if (rect) anchors.push({ type: "break", node, rect });
      }
    }
    const contentRect = content.getBoundingClientRect();
    anchors.unshift({ type: "start", node: content, rect: { left: contentRect.left, top: contentRect.top, right: contentRect.left, bottom: contentRect.top, width: 0, height: 0 } });
    anchors.push({ type: "end", node: content, rect: { left: contentRect.right, top: contentRect.bottom, right: contentRect.right, bottom: contentRect.bottom, width: 0, height: 0 } });
    return anchors;
  }

  function anchorScore(rect, x, y) {
    return distanceToRect(x, y, rect) * 1000 + Math.abs((rect.left + rect.right) / 2 - x);
  }

  function anchorToRange(anchor, content, event) {
    if (anchor.type === "chip") {
      const rect = anchor.rect;
      const range = doc.createRange();
      if (event.clientX < rect.left + rect.width / 2) range.setStartBefore(anchor.node);
      else range.setStartAfter(anchor.node);
      range.collapse(true);
      dropRangeRects.set(range, {
        left: event.clientX < rect.left + rect.width / 2 ? rect.left : rect.right,
        top: rect.top,
        height: rect.height,
      });
      return range;
    }
    if (anchor.type === "text") {
      const offset = offsetForTextNodeAtX(anchor.node, event.clientX);
      const range = doc.createRange();
      range.setStart(anchor.node, offset);
      range.collapse(true);
      setRangeDropRect(range, caretRectForTextNodeOffset(anchor.node, offset, anchor.rect));
      return range;
    }
    if (anchor.type === "break") {
      const range = doc.createRange();
      range.setStartBefore(anchor.node);
      range.collapse(true);
      dropRangeRects.set(range, {
        left: anchor.rect.left,
        top: anchor.rect.top,
        height: Math.max(anchor.rect.height, 18),
      });
      return range;
    }
    return endRange(content);
  }

  function offsetForTextNodeAtX(textNode, x) {
    const text = String(textNode.nodeValue || "");
    const length = text.length;
    if (!length) return 0;
    let low = 0;
    let high = length;
    while (low < high) {
      const mid = Math.floor((low + high) / 2);
      const rect = caretRectForTextNodeOffset(textNode, mid);
      if (!rect || x > rect.left) low = mid + 1;
      else high = mid;
    }
    return Math.max(0, Math.min(length, low));
  }

  function caretRectForTextNodeOffset(textNode, offset, fallbackRect) {
    const range = doc.createRange();
    const safeOffset = Math.max(0, Math.min(offset, String(textNode.nodeValue || "").length));
    range.setStart(textNode, safeOffset);
    range.collapse(true);
    return rangeRect(range) || fallbackRect || null;
  }

  function nodeRect(node) {
    const range = doc.createRange();
    range.selectNodeContents(node);
    return rangeRect(range);
  }

  function brRect(node) {
    const range = doc.createRange();
    range.setStartBefore(node);
    range.collapse(true);
    return rangeRect(range);
  }

  function rangeRect(range) {
    const rect = range?.getClientRects?.()[0] || range?.getBoundingClientRect?.() || null;
    if (!rect || (rect.width === 0 && rect.height === 0 && rect.left === 0 && rect.top === 0)) return null;
    return rect;
  }

  function setRangeDropRect(range, rect) {
    if (range && rect) dropRangeRects.set(range, rect);
  }

  function distanceToRect(x, y, rect) {
    const dx = x < rect.left ? rect.left - x : x > rect.right ? x - rect.right : 0;
    const dy = y < rect.top ? rect.top - y : y > rect.bottom ? y - rect.bottom : 0;
    return Math.hypot(dx, dy);
  }

  function endRange(content) {
    const range = doc.createRange();
    range.selectNodeContents(content);
    range.collapse(false);
    const contentRect = content.getBoundingClientRect();
    dropRangeRects.set(range, {
      left: contentRect.right - 8,
      top: contentRect.bottom - 8,
      height: 18,
    });
    return range;
  }

  function renderEditableText(value) {
    return esc(String(value || "").replace(/\r\n/g, "\n").replace(/\r/g, "\n").replace(/\\n/g, "\n")).replace(/\n/g, "<br>");
  }

  function fieldChipHtml(token, kind, allowMentionAll = true) {
    const disabled = token === MENTION_ALL_TOKEN && !allowMentionAll;
    const className = `message-template-field-chip${disabled ? " is-disabled" : ""}`;
    const title = disabled ? mentionDisabledTitle : token;
    return `<span class="${className}" contenteditable="false" draggable="true" data-template-token="${attr(token)}" data-token-group="${fieldGroup(token.slice(1, -1))}" title="${attr(title)}">${esc(templateTokenTitle(token, kind))}</span>`;
  }

  function updateEditorState(blockList) {
    const blocks = Array.from(blockList.querySelectorAll(":scope > [data-template-block]"));
    blocks.forEach((block, index) => {
      const title = block.querySelector(":scope > .message-template-builder-block-head .message-template-builder-block-title");
      if (title) title.textContent = block.dataset.templateBlockType === "forward" ? `合并转发 ${index + 1}` : `消息 ${index + 1}`;
      const head = block.querySelector(":scope > .message-template-builder-block-head");
      setActionDisabled(head, "data-template-block-action", "up", index === 0);
      setActionDisabled(head, "data-template-block-action", "down", index === blocks.length - 1);
      setActionDisabled(head, "data-template-block-action", "delete", false);

      const nodes = Array.from(block.querySelectorAll(":scope .message-template-forward-editor-nodes > [data-template-node]"));
      nodes.forEach((node, nodeIndex) => {
        const nodeTitle = node.querySelector(":scope > .message-template-forward-editor-node-head > span");
        if (nodeTitle) nodeTitle.textContent = `节点 ${nodeIndex + 1}`;
        const nodeHead = node.querySelector(":scope > .message-template-forward-editor-node-head");
        setActionDisabled(nodeHead, "data-template-node-action", "up", nodeIndex === 0);
        setActionDisabled(nodeHead, "data-template-node-action", "down", nodeIndex === nodes.length - 1);
        setActionDisabled(nodeHead, "data-template-node-action", "delete", nodes.length <= 1);
      });
    });
  }

  function setActionDisabled(scope, attribute, action, disabled) {
    const button = scope?.querySelector(`button[${attribute}="${action}"]`);
    if (!button) return;
    button.disabled = disabled;
  }

  function insertIntoTextarea(input, text) {
    if (!input || !text) return;
    const start = input.selectionStart ?? input.value.length;
    const end = input.selectionEnd ?? input.value.length;
    input.setRangeText(text, start, end, "end");
    input.focus();
  }

  function canInsertTokenIntoContent(content, token) {
    if (token !== MENTION_ALL_TOKEN) return true;
    return content?.dataset?.templateAllowAtAll !== "false";
  }

  function insertSourceIntoContent(content, source, kind) {
    if (!content || !source) return;
    const selection = doc.getSelection();
    // focus() 可能自动把光标放到段首。没有本段选区时，快捷字段应追加在末尾。
    let range = selection?.rangeCount ? selection.getRangeAt(0).cloneRange() : null;
    content.focus();
    if (!range || !content.contains(range.commonAncestorContainer)) {
      range = doc.createRange();
      range.selectNodeContents(content);
      range.collapse(false);
    }
    range.deleteContents();
    const fragment = fragmentFromSource(source, kind, content.dataset?.templateAllowAtAll !== "false");
    const lastNode = fragment.lastChild;
    range.insertNode(fragment);
    if (lastNode) {
      range.setStartAfter(lastNode);
      range.collapse(true);
      selection.removeAllRanges();
      selection.addRange(range);
    }
  }

  function fragmentFromSource(source, kind, allowMentionAll = true) {
    const template = doc.createElement("template");
    template.innerHTML = renderEditableContent(source, kind, allowMentionAll);
    return template.content;
  }

  function placeCaretFromRange(content, range) {
    try {
      content.focus?.({ preventScroll: true });
    } catch {
      content.focus?.();
    }
    const selection = doc.getSelection();
    range.collapse(true);
    selection.removeAllRanges();
    selection.addRange(range);
  }

  function closestElement(node, selector) {
    const element = node?.nodeType === Node.ELEMENT_NODE ? node : node?.parentElement;
    return element?.closest?.(selector) || null;
  }

  function serializeBuilder(blockList) {
    const blocks = Array.from(blockList.querySelectorAll(":scope > [data-template-block]"));
    let source = "";
    let previousMessage = false;
    blocks.forEach(block => {
      if (block.dataset.templateBlockType === "forward") {
        const nodes = Array.from(block.querySelectorAll("[data-template-node]"))
          .map(node => contentSource(node.querySelector("[data-template-content]")))
          .filter(hasTemplateContent);
        if (!nodes.length) return;
        source += `{>>}${nodes.join("\\r")}{<<}`;
        previousMessage = false;
        return;
      }
      const text = contentSource(block.querySelector("[data-template-content]"));
      if (!hasTemplateContent(text)) return;
      const format = block.dataset.messageFormat;
      if (format) {
        source += "{format:" + format + "}" + text + "{/format}";
        previousMessage = false;
        return;
      }
      if (previousMessage) source += "\\r";
      source += text;
      previousMessage = true;
    });
    return source;
  }

  function contentSource(content) {
    const allowMentionAll = content?.dataset?.templateAllowAtAll !== "false";
    const text = readContentText(content)
      .replace(/\n+$/g, "")
      .replace(/\r/g, "");
    return encodeLineBreaks(allowMentionAll ? text : removeMentionAllToken(text));
  }

  function removeMentionAllToken(value) {
    return String(value || "")
      .split(MENTION_ALL_TOKEN).join("")
      .replace(/\n{3,}/g, "\n\n");
  }

  function hasTemplateContent(source) {
    return String(source || "").replace(/\\n/g, "").trim().length > 0;
  }

  function readContentText(node, isRoot = true) {
    if (!node) return "";
    if (node.nodeType === Node.TEXT_NODE) return String(node.nodeValue || "").replace(/\u00a0/g, " ");
    if (node.nodeType !== Node.ELEMENT_NODE) return "";
    if (node.dataset?.templateToken) return node.dataset.templateToken;
    if (node.tagName === "BR") return "\n";
    const text = Array.from(node.childNodes).map(child => readContentText(child, false)).join("");
    if (!isRoot && ["DIV", "P"].includes(node.tagName) && text && !text.endsWith("\n")) return `${text}\n`;
    return text;
  }

  function encodeLineBreaks(value) {
    return String(value || "").replace(/\r\n/g, "\n").replace(/\r/g, "\n").replace(/\n/g, "\\n");
  }

  function parseTemplateBlocks(template) {
    const source = String(template || "");
    const { segments } = parseTemplate(source);
    if (!segments) return [{ type: "message", text: source }];
    const blocks = [];
    segments.forEach(segment => {
      if (segment.type === "forward") {
        blocks.push({
          type: "forward",
          nodes: segment.value.split("\\r").map(text => ({ text })),
        });
        return;
      }
      const parts = segment.value.split("\\r");
      parts.forEach(text => {
        if (text.length || segment.format) blocks.push({ type: "message", text, format: segment.format });
      });
    });
    return blocks.length ? blocks : [{ type: "message", text: "" }];
  }

  function defaultForwardBlock(kind) {
    const parsed = parseTemplateBlocks(messageTemplateForwardToken(kind).value);
    return parsed.find(block => block.type === "forward") || { type: "forward", nodes: [{ text: "" }] };
  }

  const fieldGroups = [
    { id: "media", title: "媒体", keys: ["draw", "images", "cover", "video"] },
    { id: "identity", title: "对象", keys: ["name", "uid", "did", "rid", "id", "kind", "atAll"] },
    { id: "content", title: "内容", keys: ["title", "content", "time", "area", "startTime", "endTime", "duration", "stats", "link", "url", "links", "size"] },
    { id: "other", title: "其他", keys: [] },
  ];

  function fieldGroup(key) {
    return fieldGroups.find(group => group.keys.includes(key))?.id || "other";
  }

  function tokenPaletteHtml(kind) {
    return placeholderGroups(kind).map(group => `
      <div class="message-template-token-group">
        <span class="message-template-token-group-title">${esc(group.title)}</span>
        <div class="message-template-token-bar">
          ${group.items.map(item => tokenButtonHtml(item)).join("")}
        </div>
      </div>`).join("");
  }

  function tokenButtonHtml(item) {
    return `<button type="button" class="message-template-token-button" draggable="true" data-template-token="${attr(item.value)}" data-token-group="${item.group}" title="${attr(item.label || item.value)}">
      <span class="message-template-token-title">${esc(item.title || item.label)}</span>
    </button>`;
  }

  function placeholderGroups(kind) {
    const items = messageTemplatePlaceholders(kind);
    return fieldGroups.map(({ id, title }) => ({
      title, items: items.filter(item => item.group === id),
    })).filter(group => group.items.length);
  }

  function messageTemplatePlaceholders(kind) {
    const catalogKind = ({ LINK_VIDEO: "VIDEO", LINK_MESSAGE: "VIDEO", LINK_LIVE: "LIVE", LINK_USER: "USER", LINK_OTHER: "LINK" })[kind] || kind;
    const catalog = fieldCatalog?.kinds?.find(item => item.key === catalogKind);
    return (catalog?.fields || []).map(key => {
      const field = fieldCatalog.fields.find(item => item.key === key);
      const title = ({ atAll: "@全体", video: "视频", content: "正文", url: "链接别名" })[key] || field?.label || key;
      const hint = key === "atAll" ? "，未指定位置时在消息末尾追加" : "";
      return { group: fieldGroup(key), value: "{" + key + "}", label: "{" + key + "} · " + (field?.label || key) + hint, title };
    });
  }

  function messageTemplateForwardToken(kind) {
    if (kind && kind.startsWith("LINK_")) {
      return {
        value: "{>>}{title}\\n{content}\\r{cover}\\r{link}{<<}",
        label: "{>>}...{<<}",
        title: "合并转发块",
      };
    }
    if (kind === "LIVE_STARTED") {
      return {
        value: "{>>}直播标题：{title}\\n分区：{area}\\r封面：\\n{cover}\\r直播间：{link}{<<}",
        label: "{>>}...{<<}",
        title: "合并转发块",
      };
    }
    if (kind === "LIVE_ENDED") {
      return {
        value: "{>>}直播标题：{title}\\n直播时长：{duration}\\r直播间：{link}{<<}",
        label: "{>>}...{<<}",
        title: "合并转发块",
      };
    }
    return {
      value: "{>>}{name}@{uid}\\n{time}\\n\\n{content}\\n\\n{links}\\r{images}{<<}",
      label: "{>>}...{<<}",
      title: "合并转发块",
    };
  }

  function templateTokenTitle(token, kind) {
    const found = messageTemplatePlaceholders(kind).find(item => item.value === token);
    if (found) return found.title || found.label;
    const key = String(token || "").replace(/[{}]/g, "");
    return key ? `字段：${key}` : String(token || "");
  }

  function messageTemplateStats(template, kind) {
    return previewStats(messageTemplatePreviewBatches(template, kind));
  }

  function previewStats(batches) {
    const lines = batches.reduce((total, batch) => {
      const parts = batch.type === "forward" ? batch.nodes : [batch];
      return total + parts.reduce((sum, part) => sum + part.text.split("\n").length, 0);
    }, 0);
    return `${batches.length} 条消息 / ${lines} 行`;
  }

  function renderMessageTemplatePreview(template, kind, plain = false) {
    return renderPreviewBatches(messageTemplatePreviewBatches(template, kind), plain);
  }

  function renderPreviewBatches(batches, plain = false) {
    if (!batches.length) return `<div class="empty">预览为空</div>`;
    return batches.map((item, index) => renderMessageTemplatePreviewItem(item, index, plain)).join("");
  }

  function compactLine(value) {
    const text = String(value || "").replace(/\s+/g, " ").trim();
    return text.length > 48 ? `${text.slice(0, 48)}...` : (text || "-");
  }

  function messageTemplatePreviewBatches(template, kind, parsed) {
    const original = String(template || "");
    const source = bodyOf(original);
    const segments = parsed || parseTemplate(source).segments;
    if (!segments) return messageTemplatePlainPreviewBatches(source, kind);
    const batches = [];
    for (const segment of segments) {
      const rich = segment.format ? usesRichSyntax(segment.format) : original.startsWith(RICH);
      const forward = segment.type === "forward";
      const fill = fragmentRenderer(kind, !forward && allowAtAll(segment.format));
      const format = segment.format ? formatFor(segment.format) :
        formats.find(item => item.automaticRichText === true && usesRichSyntax(item.id)) || formatFor("markdown");
      const parts = segment.value.split("\\r").map(part => {
        const source = part.replace(/\\n/g, "\n").replace(/^[\r\n]+|[\r\n]+$/g, "");
        return { text: fill(source).trim(), preview: rich ? plain => richPreview(source, fill, format, !!segment.format, plain) : null };
      }).filter(part => part.text);
      if (forward) {
        if (parts.length) batches.push({ type: "forward", nodes: parts });
      } else {
        for (const part of parts) batches.push({ type: "text", ...part, format: segment.format });
      }
    }
    return batches;
  }

  function fragmentRenderer(kind, allowMentionAll = true) {
    const sample = messageTemplateSampleValues(kind);
    return fragment => fragment.replace(/\{([a-zA-Z0-9_]+)\}/g, (match, key) => {
      if (key === "atAll" && !allowMentionAll) return "";
      return Object.hasOwn(sample, key) ? sample[key] : match;
    });
  }

  function messageTemplatePlainPreviewBatches(source, kind) {
    const fragments = source.split("\\r");
    const fill = fragmentRenderer(kind);
    return fragments
      .map(fragment => fill(fragment.replace(/\\n/g, "\n")).trim())
      .filter(Boolean)
      .map(text => ({ type: "text", text }));
  }

  function templateError(value) {
    return parseTemplate(bodyOf(String(value || ""))).error || "";
  }

  function parseTemplate(source) {
    const problem = (offset, message) => {
      const line = sourceDisplayValue(source.slice(0, offset)).split("\n").length;
      return { error: "第 " + line + " 行：" + message };
    };
    const segments = [];
    let index = 0;
    let open = null;
    for (const match of source.matchAll(/\{(>>|<<|format:([^{}]*)|\/format)\}/g)) {
      const value = source.slice(index, match.index);
      const tag = match[1];
      if (tag === "<<" || tag === "/format") {
        if (!open) return problem(match.index, match[0] + " 缺少开始标记");
        if (open.end !== tag) return problem(match.index, "结束标记应为 {" + open.end + "}");
        segments.push({ type: open.type, format: open.format, value });
        open = null;
      } else {
        if (open) return problem(match.index, "合并转发与格式区块不能嵌套");
        if (value) segments.push({ type: "text", value });
        if (tag === ">>") open = { type: "forward", end: "<<" };
        else if (/^[a-z0-9][a-z0-9_-]{0,31}$/.test(match[2])) open = { type: "text", format: match[2], end: "/format" };
        else return problem(match.index, "格式 ID 无效");
        open.offset = match.index;
      }
      index = match.index + match[0].length;
    }
    if (open) return problem(open.offset, "缺少结束标记 {" + open.end + "}");
    if (index < source.length) segments.push({ type: "text", value: source.slice(index) });
    return { segments };
  }

  function renderMessageTemplatePreviewItem(item, index, plain) {
    const preview = part => part.preview ? part.preview(plain) : esc(part.text).replace(/\n/g, "<br>");
    const labelText = item.type === "forward" ? `合并转发 ${index + 1}` : `消息 ${index + 1}` +
      (!plain && item.format ? " · " + (formatFor(item.format)?.label || item.format) : "");
    if (item.type !== "forward") {
      return `<div class="message-template-preview-message">
        <span class="message-template-preview-index">${esc(labelText)}</span>
        <div class="message-template-preview-body">${preview(item)}</div>
      </div>`;
    }
    return `<div class="message-template-preview-message message-template-preview-forward">
      <span class="message-template-preview-index">${esc(labelText)}</span>
      <div class="message-template-forward-card">
        <div class="message-template-forward-summary">合并转发节点：${item.nodes.length} 条</div>
        <div class="message-template-forward-nodes">
          ${item.nodes.map((node, nodeIndex) => `<div class="message-template-forward-node">
            <span class="message-template-forward-node-title">节点 ${nodeIndex + 1}</span>
            <div class="message-template-preview-body">${preview(node)}</div>
          </div>`).join("")}
        </div>
      </div>
    </div>`;
  }

  function messageTemplateSampleValues(kind) {
    kind = normalizeKind(kind);
    if (kind && kind.startsWith("LINK_")) {
      return {
        draw: "【链接预览图】",
        cover: "【封面图】",
        video: "【视频文件】",
        name: "示例 UP",
        uid: "000000000",
        id: kind === "LINK_LIVE" ? "230001" : (kind === "LINK_USER" ? "000000000" : "BV1xx411c7mD"),
        kind: kind === "LINK_LIVE" ? "直播" : (kind === "LINK_USER" ? "用户" : (kind === "LINK_OTHER" ? "链接" : "视频")),
        title: kind === "LINK_LIVE" ? "今晚一起写代码" : (kind === "LINK_USER" ? "示例发布者的主页" : (kind === "LINK_OTHER" ? "示例链接标题" : "示例视频标题")),
        content: "这里是链接解析拿到的简介内容。",
        link: kind === "LINK_LIVE" ? "https://live.bilibili.com/230001" : (kind === "LINK_USER" ? "https://space.bilibili.com/000000000" : (kind === "LINK_OTHER" ? "https://example.com/post" : "https://www.bilibili.com/video/BV1xx411c7mD")),
        url: "https://example.com/post",
        time: "2026年06月16日 20:30:00",
        stats: "12.3万播放 / 456弹幕 / 789点赞",
        duration: "3m 21s",
        size: "18.5 MB",
      };
    }
    if (kind === "LIVE_STARTED") {
      return {
        draw: "【直播绘图】",
        name: "示例主播",
        uid: "000000000",
        id: "230001",
        rid: "230001",
        time: "2026年06月16日 20:30:00",
        title: "今晚一起写代码",
        area: "科技 / 编程",
        cover: "【直播封面】",
        link: "https://live.bilibili.com/230001",
        url: "https://live.bilibili.com/230001",
        atAll: "@全体",
      };
    }
    if (kind === "LIVE_ENDED") {
      return {
        name: "示例主播",
        uid: "000000000",
        id: "230001",
        rid: "230001",
        title: "今晚一起写代码",
        area: "科技 / 编程",
        startTime: "2026年06月16日 20:30:00",
        endTime: "2026年06月16日 22:04:00",
        duration: "1h 34m",
        link: "https://live.bilibili.com/230001",
        url: "https://live.bilibili.com/230001",
        atAll: "@全体",
      };
    }
    return {
      draw: "【动态绘图】",
      video: "【视频文件】",
      size: "18.5 MB",
      name: "示例发布者",
      uid: "000000000",
      id: "987654321",
      did: "987654321",
      time: "2026年06月16日 20:30:00",
      content: "今天更新了一组开发进度，顺便整理了几张截图。",
      images: "【图片 1】\n【图片 2】",
      link: "https://t.bilibili.com/987654321",
      url: "https://t.bilibili.com/987654321",
      links: "https://example.com/post\nhttps://example.com/detail",
      atAll: "@全体",
    };
  }

  function messageTemplateInlineText(value, kind) {
    const batches = messageTemplatePreviewBatches(value, kind);
    const text = batches.map(item => {
      if (item.type === "forward") return `合并转发(${item.nodes.length}节点)`;
      return compactLine(item.text);
    }).filter(Boolean).join(" / ");
    return text || "空模板";
  }

  function templateKindLabel(kind) {
    const catalogKind = ({ LINK_VIDEO: "VIDEO", LINK_MESSAGE: "VIDEO", LINK_LIVE: "LIVE", LINK_USER: "USER", LINK_OTHER: "LINK" })[kind] || kind;
    const catalogLabel = fieldCatalog?.kinds?.find(item => item.key === catalogKind)?.label;
    if (catalogLabel) return `${catalogLabel}模板`;
    const map = {
      DYNAMIC: "动态推送模板",
      VIDEO: "视频模板",
      LIVE: "直播间模板",
      USER: "用户模板",
      LINK: "其他链接模板",
      LIVE_STARTED: "开播推送模板",
      LIVE_ENDED: "下播推送模板",
      LINK_MESSAGE: "链接解析模板",
      LINK_VIDEO: "链接解析模板",
      LINK_LIVE: "直播链接模板",
      LINK_USER: "用户链接模板",
    };
    return map[kind] || "动态推送模板";
  }

  function normalizeKind(kind) {
    const value = String(kind || "DYNAMIC").toUpperCase();
    return ({ LINK_MESSAGE: "LINK_VIDEO", VIDEO: "LINK_VIDEO", LIVE: "LINK_LIVE", USER: "LINK_USER", LINK: "LINK_OTHER" })[value] || value;
  }

  return {
    editorHtml,
    editorValue,
    bindEditor,
    templateError,
    messageTemplateStats,
    messageTemplateInlineText,
    renderMessageTemplatePreview,
    templateKindLabel,
  };
}
