export function createMediaImageLoader(apiBlob, query, avatarCacheLimit = 128) {
  const pendingMedia = new Map();
  const avatarCache = new Map();
  const resources = new Map();
  const imageSources = new Map();
  const unused = new Set();
  let generation = 0;
  let avatarGeneration = 0;

  function scheduleRelease(resource) {
    if (resource.cached || resource.users) return;
    if (!unused.size) queueMicrotask(releaseUnused);
    unused.add(resource);
  }

  function releaseUnused() {
    // A preview inserted in the same turn can still need the source image URL.
    syncImageSources(observer.takeRecords());
    for (const resource of unused) {
      if (resource.cached || resource.users || !resources.delete(resource.url)) continue;
      URL.revokeObjectURL(resource.url);
    }
    unused.clear();
  }

  function trackImage(image, resource) {
    const previous = imageSources.get(image);
    if (previous === resource) return;
    if (previous) {
      previous.users -= 1;
      scheduleRelease(previous);
    }
    if (resource) {
      resource.users += 1;
      imageSources.set(image, resource);
    } else {
      imageSources.delete(image);
    }
  }

  function syncImageSources(records) {
    if (!resources.size) return;
    const images = new Set();
    const collectImages = node => {
      if (node.nodeType !== 1) return;
      if (node.tagName === "IMG") images.add(node);
      else node.querySelectorAll("img").forEach(image => images.add(image));
    };
    for (const record of records) {
      if (record.type === "attributes") {
        if (record.target.tagName === "IMG") images.add(record.target);
      } else {
        record.addedNodes.forEach(collectImages);
        record.removedNodes.forEach(collectImages);
      }
    }
    for (const image of images) {
      trackImage(image, image.isConnected ? resources.get(image.src) : undefined);
    }
  }

  const observer = new MutationObserver(syncImageSources);
  observer.observe(document.body, {
    subtree: true, childList: true, attributes: true, attributeFilter: ["src"],
  });

  function uncacheAvatar(resource) {
    resource.cached = false;
    scheduleRelease(resource);
  }

  function cacheAvatar(path, resource) {
    const previous = avatarCache.get(path);
    avatarCache.delete(path);
    avatarCache.set(path, resource);
    resource.cached = true;
    if (previous && previous !== resource) uncacheAvatar(previous);
    if (avatarCache.size > avatarCacheLimit) {
      const [oldestPath, oldest] = avatarCache.entries().next().value;
      avatarCache.delete(oldestPath);
      uncacheAvatar(oldest);
    }
  }

  function loadResource(path, key) {
    if (pendingMedia.has(key)) return pendingMedia.get(key);
    const request = apiBlob(path).then(blob => ({ blob, url: "", cached: false, users: 0 })).finally(() => {
      if (pendingMedia.get(key) === request) pendingMedia.delete(key);
    });
    pendingMedia.set(key, request);
    return request;
  }

  async function hydrateMediaImages(root = document) {
    if (!root) return;
    const version = generation;
    const avatarVersion = avatarGeneration;
    await Promise.all(Array.from(root.querySelectorAll("img[data-media-uri]"), async image => {
      const uri = image.dataset.mediaUri;
      if (!uri || !image.isConnected) return;
      const isCurrent = () => version === generation && image.isConnected;
      const kind = image.dataset.mediaKind || "OTHER";
      const isAvatar = kind === "AVATAR";
      const path = "/media/image" + query({
        uri, platformId: image.dataset.mediaPlatform || "admin", kind, v: image.dataset.mediaVersion || "",
      });
      try {
        const cached = isAvatar ? avatarCache.get(path) : undefined;
        const resource = cached || await loadResource(path, isAvatar ? `${avatarVersion}:${path}` : path);
        if (!isCurrent()) return;
        if (!resources.has(resource.url)) {
          resource.url = URL.createObjectURL(resource.blob);
          resources.set(resource.url, resource);
        }
        image.src = resource.url;
        trackImage(image, resource);
        image.style.visibility = "";
        if (isAvatar && avatarVersion === avatarGeneration) cacheAvatar(path, resource);
      } catch (_) {
        if (!isCurrent()) return;
        image.style.visibility = "hidden";
        image.title = "\u56fe\u7247\u52a0\u8f7d\u5931\u8d25";
      }
    }));
  }

  function clearAvatarCache() {
    avatarGeneration += 1;
    avatarCache.forEach(uncacheAvatar);
    avatarCache.clear();
  }

  function releaseMediaObjectUrls() {
    generation += 1;
    pendingMedia.clear();
    avatarCache.clear();
    imageSources.clear();
    unused.clear();
    resources.forEach(resource => URL.revokeObjectURL(resource.url));
    resources.clear();
  }

  return { hydrateMediaImages, releaseMediaObjectUrls, clearAvatarCache };
}
