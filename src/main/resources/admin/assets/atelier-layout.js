const dockPreference = "dynamicBotDockMode";
let dockMode = localStorage.getItem(dockPreference) === "absorbed" ? "absorbed" : "island";
const reducedMotion = matchMedia("(prefers-reduced-motion: reduce)");
const navPill = document.getElementById("navGlidePill");
const activeMotions = new Set();
let navAnimation;

export function atelierMotionEnabled() {
  return document.documentElement.dataset.uiStyle === "atelier" && !reducedMotion.matches;
}

export function playAtelierMotion(element, keyframes, options) {
  const animation = element.animate(keyframes, options);
  activeMotions.add(animation);
  const release = () => activeMotions.delete(animation);
  animation.finished.then(release, release);
  return animation;
}

export function enterPageWhenReady(content) {
  const host = content.firstElementChild;
  if (!host || !atelierMotionEnabled()) return;
  let animation;
  const observer = new MutationObserver(enter);
  function clear() {
    observer.disconnect();
    if (content.firstElementChild === host) content.classList.remove("atelier-route-entering");
  }
  function enter() {
    if (!host.querySelector(':scope > :not(.empty, [aria-busy="true"])')) return;
    observer.disconnect();
    if (!atelierMotionEnabled() || !host.isConnected) return;
    content.classList.add("atelier-route-entering");
    // 长滚动页只淡入，避免重算滚动区域或改变固定控件的定位。
    const from = { opacity: 0 };
    const to = { opacity: 1 };
    if (host.dataset.page && !["configs", "tasks", "logs", "messages", "testing"].includes(host.dataset.page)) {
      from.transform = "translateY(4px)";
      to.transform = "none";
    }
    animation = playAtelierMotion(content, [from, to], {
      id: "atelier-route-enter", duration: 180, easing: "cubic-bezier(0.2, 0, 0, 1)",
    });
    animation.onfinish = animation.oncancel = clear;
  }
  observer.observe(host, { childList: true });
  enter();
  return () => {
    clear();
    animation?.cancel();
  };
}

function cancelInactiveMotion() {
  if (atelierMotionEnabled()) return;
  for (const animation of activeMotions) animation.cancel();
  document.getElementById("content").classList.remove("atelier-route-entering");
}
reducedMotion.addEventListener("change", cancelInactiveMotion);
window.addEventListener("atelier-style-change", cancelInactiveMotion);

export function updateActiveNav(nav, page, animate = false) {
  const previous = nav.querySelector("button[data-nav].active");
  const next = nav.querySelector(`button[data-nav="${CSS.escape(page)}"]`);
  if (!next) return;
  const glide = animate && previous !== next && navPill.isConnected && atelierMotionEnabled();
  // 移动指示条前先读取起点和终点，完成后由选中按钮承载指示条。
  const from = glide ? navPill.getBoundingClientRect() : null;
  const to = glide ? next.getBoundingClientRect() : null;
  navAnimation?.cancel();
  if (previous !== next) {
    previous?.classList.remove("active");
    previous?.removeAttribute("aria-current");
  }
  next.classList.add("active");
  next.setAttribute("aria-current", "page");
  if (navPill.parentElement !== next) next.prepend(navPill);
  if (from?.height && to.height) {
    navAnimation = playAtelierMotion(navPill, [
      { transform: `translateY(${from.top - to.top}px)` },
      { transform: "none" },
    ], { id: "atelier-nav-glide", duration: 220, easing: "cubic-bezier(0.2, 0, 0, 1)" });
  }
}

export function getIslandMode() {
  return dockMode;
}

export function islandControlHtml() {
  return `<div class="at-island-mode-controls">
    <button type="button" class="at-island-mode-btn" data-island-toggle="absorb"
      title="吸附至顶栏" aria-label="吸附至顶栏" aria-pressed="${dockMode === "absorbed"}">
      <svg class="ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true">
        <path d="M4 5h16M7 15l5-5 5 5m-5-5v10"/>
      </svg>
    </button>
  </div>`;
}

function setDockMode() {
  dockMode = dockMode === "absorbed" ? "island" : "absorbed";
  for (const header of document.querySelectorAll("#content [data-island-mode]")) {
    header.dataset.islandMode = dockMode;
    const toggle = header.querySelector("[data-island-toggle]");
    if (toggle) toggle.setAttribute("aria-pressed", String(dockMode === "absorbed"));
  }
  try {
    localStorage.setItem(dockPreference, dockMode);
  } catch {
    // 持久化失败时，本次会话仍保留布局选择。
  }
}

function closeFilter(slot, restoreFocus = false) {
  slot.classList.remove("is-open");
  const trigger = slot.querySelector(".at-af-trigger");
  trigger.setAttribute("aria-expanded", "false");
  if (restoreFocus) trigger.focus();
}

function placeFilterPopup(slot) {
  const trigger = slot.getBoundingClientRect();
  const bar = slot.closest(".at-af-enhanced").getBoundingClientRect();
  const left = Math.max(0, bar.left);
  const right = Math.min(document.documentElement.clientWidth, bar.right);
  const width = Math.min(232, Math.max(0, right - left));
  const start = Math.max(left, Math.min(trigger.left, right - width));
  const popup = slot.querySelector(".at-af-pop");
  popup.style.width = width + "px";
  popup.style.left = start - trigger.left + "px";
  slot.classList.toggle("align-right", start < trigger.left);
}

window.addEventListener("resize", () => {
  const open = document.querySelector("#content .at-af-slot.is-open");
  if (open) placeFilterPopup(open);
});

const activeSegment = 'button:is([aria-pressed="true"], [aria-selected="true"])';
const segmentEase = "cubic-bezier(0.2, 0, 0, 1)";

export function animateFilterResults(scrollViewport) {
  if (scrollViewport && atelierMotionEnabled()) {
    playAtelierMotion(scrollViewport, [{ opacity: .78 }, { opacity: 1 }], { id: "atelier-filter-results", duration: 150, easing: "ease-out" });
  }
}

export function syncGlidePill(pillEl, containerEl, activeEl, options = {}) {
  if (!pillEl || !containerEl) return false;
  if (document.documentElement.dataset.uiStyle !== "atelier") return false;
  if (!activeEl) {
    pillEl.style.opacity = "0";
    return false;
  }
  const cRect = containerEl.getBoundingClientRect();
  const aRect = activeEl.getBoundingClientRect();
  if (!aRect.width || !aRect.height) return false;
  const axis = options.axis || "x";
  const snap = Boolean(options.instant) || reducedMotion.matches;
  if (snap) pillEl.style.transition = "none";
  pillEl.style.opacity = "1";
  pillEl.style.height = `${Math.round(aRect.height)}px`;
  if (axis === "x") {
    const left = aRect.left - cRect.left + containerEl.scrollLeft;
    const top = aRect.top - cRect.top + containerEl.scrollTop;
    pillEl.style.width = `${Math.round(aRect.width)}px`;
    pillEl.style.transform = `translate3d(${Math.round(left)}px, ${Math.round(top)}px, 0)`;
  } else {
    const top = aRect.top - cRect.top + containerEl.scrollTop;
    pillEl.style.transform = `translate3d(0, ${Math.round(top)}px, 0)`;
  }
  if (snap) {
    pillEl.getBoundingClientRect();
    pillEl.style.transition = "";
  }
  return true;
}

export function animateSelectionGlide(previous, selected) {
  const group = selected?.parentElement;
  if (!group?.isConnected || !previous || previous === selected || previous.parentElement !== group || !atelierMotionEnabled()) return;
  const oldIndicator = group.querySelector(":scope > .at-segment-glide");
  // 连续切换时，从仍在屏幕上的指示条位置开始。
  const from = (oldIndicator || previous).getBoundingClientRect();
  const to = selected.getBoundingClientRect();
  const bounds = group.getBoundingClientRect();
  if (!from.width || !to.width || !to.height) return;
  const scale = bounds.width / group.offsetWidth;
  const dx = (from.left - to.left) / scale;
  const dy = (from.top - to.top) / scale;
  const left = (to.left - bounds.left) / scale - group.clientLeft + group.scrollLeft;
  const top = (to.top - bounds.top) / scale - group.clientTop + group.scrollTop;

  oldIndicator?.remove();
  group.querySelector(":scope > .at-glide-target")?.classList.remove("at-glide-target");
  const indicator = document.createElement("span");
  indicator.className = "at-segment-glide";
  indicator.setAttribute("aria-hidden", "true");
  Object.assign(indicator.style, { left: left + "px", top: top + "px", width: to.width / scale + "px", height: to.height / scale + "px" });
  group.classList.add("at-glide-host");
  selected.classList.add("at-glide-target");
  group.append(indicator);
  const motion = playAtelierMotion(indicator, [
    { transform: `translate(${dx}px, ${dy}px) scale(${from.width / to.width}, ${from.height / to.height})` },
    { transform: "none" },
  ], { id: "atelier-segment-glide", duration: 200, easing: segmentEase });
  motion.onfinish = motion.oncancel = () => {
    if (indicator.parentElement !== group) return;
    indicator.remove();
    selected.classList.remove("at-glide-target");
    group.classList.remove("at-glide-host");
  };

  if (group.dataset.motionPanels) {
    const horizontal = group.classList.contains("message-tab-bar");
    const offset = horizontal ? `translateX(${dx <= 0 ? 6 : -6}px)` : "translateY(3px)";
    for (const panel of group.closest(".page").querySelectorAll(group.dataset.motionPanels)) {
      playAtelierMotion(panel, [{ opacity: .72, transform: offset }, { opacity: 1, transform: "none" }],
        { id: "atelier-panel-enter", duration: 160, easing: segmentEase });
    }
  }
}

document.addEventListener("click", event => {
  if (!atelierMotionEnabled()) return;
  const group = event.target.closest(".at-island-seg button:is([aria-pressed], [aria-selected])")?.parentElement;
  if (!group) return;
  const previous = group.querySelector(activeSegment);
  requestAnimationFrame(() => {
    animateSelectionGlide(previous, group.querySelector(activeSegment));
  });
}, true);

document.addEventListener("click", event => {
  if (event.target.closest("#content [data-island-toggle]")) setDockMode();
  const open = document.querySelector("#content .at-af-slot.is-open");
  if (open && !open.contains(event.target)) closeFilter(open);
});

function wrapFilter(input) {
  if (input.closest(".at-af-slot, .at-af-focal")) return;
  const focal = input.dataset.afFocal === "true";
  const slot = document.createElement("div");
  slot.className = focal ? "at-af-focal" : "at-af-slot is-input";
  const label = input.dataset.afLabel || input.placeholder || "筛选";
  if (!input.labels?.length && !input.hasAttribute("aria-label") && !input.hasAttribute("aria-labelledby")) {
    input.setAttribute("aria-label", label);
  }
  input.before(slot);
  const clear = document.createElement("button");
  clear.type = "button";
  clear.className = "atelier-only at-af-clear";
  clear.textContent = "×";
  clear.setAttribute("aria-label", `清空${label}`);
  clear.addEventListener("click", () => {
    input.value = "";
    input.dispatchEvent(new Event("input", { bubbles: true }));
    input.focus();
  });
  if (focal) {
    slot.innerHTML = `<svg class="at-af-focal-ico ui-svg-icon sm" viewBox="0 0 24 24" aria-hidden="true">
      <circle cx="10" cy="10" r="6.5"/><path d="m15 15 5 5"/></svg>`;
    slot.append(input, clear);
  } else {
    const trigger = document.createElement("button");
    trigger.type = "button";
    trigger.className = "at-af-trigger";
    trigger.setAttribute("aria-expanded", "false");
    const pop = document.createElement("div");
    pop.className = "at-af-pop";
    pop.append(input, clear);
    slot.append(trigger, pop);
    trigger.addEventListener("click", () => {
      if (slot.classList.contains("is-open")) {
        closeFilter(slot);
        return;
      }
      document.querySelectorAll("#content .at-af-slot.is-open").forEach(other => closeFilter(other));
      placeFilterPopup(slot);
      slot.classList.add("is-open");
      trigger.setAttribute("aria-expanded", "true");
      input.focus();
    });
    slot.addEventListener("focusout", event => {
      if (!slot.contains(event.relatedTarget)) closeFilter(slot);
    });
    input.addEventListener("keydown", event => {
      if (event.key === "Escape" && slot.classList.contains("is-open")) {
        event.preventDefault();
        closeFilter(slot, true);
      }
    });
  }
  input.addEventListener("input", () => syncFilter(slot));
  syncFilter(slot);
}

function syncFilter(slot) {
  const input = slot.querySelector("input");
  const trigger = slot.querySelector(".at-af-trigger");
  if (!input) return;
  const hasValue = Boolean(input.value);
  slot.querySelector(".at-af-clear").hidden = !hasValue || input.disabled || input.readOnly;
  slot.classList.toggle("has-value", hasValue);
  if (!trigger) return;
  const label = input.dataset.afLabel || input.placeholder || "筛选";
  trigger.textContent = input.value ? `${label} · ${input.value}` : label;
  trigger.title = input.placeholder || label;
}

export function enhanceAdaptiveFilters(root = document.getElementById("content")) {
  for (const bar of root.querySelectorAll(".at-af-bar, .entity-filter-bar")) {
    bar.classList.add("at-af-enhanced");
    bar.querySelectorAll("input[data-af-focal], .at-af-group.is-inputs input[data-af-label]")
      .forEach(wrapFilter);
    for (const select of bar.querySelectorAll("select[data-af-label]")) {
      if (!select.labels.length && !select.hasAttribute("aria-labelledby") && !select.hasAttribute("aria-label")) {
        select.setAttribute("aria-label", select.dataset.afLabel);
      }
    }
  }
}

export function syncAdaptiveFilters(root = document.getElementById("content")) {
  root.querySelectorAll(".at-af-slot, .at-af-focal").forEach(syncFilter);
}
