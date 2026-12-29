export const layoutPreviewScenes = { video: "视频", post: "图文", live: "直播" };
const layoutsWithPreviews = new Set(["default", "minimal", "starletter", "folio", "soundfield", "relay"]);

export function layoutPreviewUrl(layout, scene) {
  if (!layoutsWithPreviews.has(layout) || !Object.hasOwn(layoutPreviewScenes, scene)) return "";
  return `/admin/assets/layouts/${layout}-${scene}.webp`;
}

// 在当前字段内展开，不替换正在编辑的发布者抽屉。
export function bindLayoutPreview(select, inheritedLayout) {
  const container = select.closest(".layout-preview-control");
  const toggle = container.querySelector("[data-preview-toggle]");
  const panel = container.querySelector("[data-preview-panel]");
  const scenes = document.createElement("div");
  scenes.className = "layout-scenes";
  scenes.setAttribute("role", "group");
  scenes.setAttribute("aria-label", "预览场景");
  const sample = document.createElement("div");
  sample.className = "layout-preview-sample";
  panel.append(scenes, sample);
  let scene = "video";

  function sync() {
    if (panel.hidden) return;
    const layout = select.value || inheritedLayout();
    const src = layoutPreviewUrl(layout, scene);
    for (const button of scenes.children) {
      button.setAttribute("aria-pressed", String(button.dataset.scene === scene));
    }
    if (!src) {
      sample.textContent = "暂无样图";
      return;
    }
    const image = document.createElement("img");
    image.alt = `${select.selectedOptions[0].label} · ${layoutPreviewScenes[scene]}预览`;
    image.onerror = () => {
      if (image.parentElement === sample) sample.textContent = "暂无样图";
    };
    sample.replaceChildren(image);
    image.src = src;
  }

  for (const [key, name] of Object.entries(layoutPreviewScenes)) {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "secondary compact";
    button.dataset.scene = key;
    button.textContent = name;
    button.onclick = () => {
      scene = key;
      sync();
    };
    scenes.append(button);
  }
  toggle.onclick = () => {
    panel.hidden = !panel.hidden;
    toggle.setAttribute("aria-expanded", String(!panel.hidden));
    toggle.textContent = panel.hidden ? "预览" : "收起";
    sync();
  };
  select.addEventListener("change", sync);
  return sync;
}
