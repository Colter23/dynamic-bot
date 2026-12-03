const classicPositions = new WeakMap();

// 移动原控件，切换风格时保留事件监听和未保存的输入。
export function syncContentLayout(root, ui) {
  const atelier = document.documentElement.dataset.uiStyle === "atelier";
  const focused = root.contains(document.activeElement) ? document.activeElement : null;
  for (const slot of root.querySelectorAll("[data-layout-controls]")) {
    const scope = slot.closest(".entity-filter-bar") || root;
    const controls = slot.dataset.layoutControls.split(",").flatMap(selector =>
      Array.from(scope.querySelectorAll(selector.trim()))
    );
    for (const control of controls) {
      const node = control.closest(".at-af-focal, .at-af-slot") || control;
      const marker = classicPositions.get(control);
      if (atelier && !marker) {
        const position = document.createComment("");
        node.before(position);
        classicPositions.set(control, position);
        slot.append(node);
      } else if (!atelier && marker) {
        marker.replaceWith(node);
        classicPositions.delete(control);
      }
    }
  }
  if (atelier) ui.enhanceAdaptiveFilters(root);
  if (focused?.isConnected && document.activeElement !== focused) focused.focus({ preventScroll: true });
}
