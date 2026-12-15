/**
 * 页面元数据提取。
 *
 * 分成两步，故意的：
 *
 * 1. [grabPage] 在**页面上下文**里跑（chrome.scripting.executeScript 会把它序列化注入），
 *    负责把所有 `<meta>` / `<link rel>` 原样抓出来。它必须**自包含** —— 不能引用
 *    任何模块级变量，否则注入后会报 ReferenceError。
 * 2. [extractMeta] 在扩展上下文里跑，负责按优先级挑选和解析相对链接。
 *    它是纯函数，所以能直接单测。
 *
 * 为什么不像 APK 那样去网络抓：扩展根本不用发请求。页面已经在用户浏览器里渲染好了，
 * 直接读 DOM 就能拿到 **登录态后面** 的内容、JS 注入后的 OG 标签、以及用户选中的文本。
 * 这正是 ADR 0002 里说的"扩展端元数据质量代差"。
 */

/** ⚠️ 这个函数会被序列化后注入页面，不能引用任何外部变量。 */
export function grabPage() {
  const metas = {};
  for (const el of document.querySelectorAll('meta')) {
    const key = (
      el.getAttribute('property') ||
      el.getAttribute('name') ||
      el.getAttribute('itemprop') ||
      ''
    )
      .toLowerCase()
      .trim();
    const content = (el.getAttribute('content') || '').trim();
    if (key && content && !Object.prototype.hasOwnProperty.call(metas, key)) {
      metas[key] = content;
    }
  }

  const links = [];
  for (const el of document.querySelectorAll('link[rel]')) {
    const rel = (el.getAttribute('rel') || '').toLowerCase().trim();
    const href = (el.getAttribute('href') || '').trim();
    if (rel && href) links.push({ rel, href });
  }

  const selection = String((window.getSelection && window.getSelection()) || '')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 500);

  const root = document.documentElement;
  const scrollable = Math.max(1, (root ? root.scrollHeight : 0) - window.innerHeight);
  const scroll = Math.min(1, Math.max(0, window.scrollY / scrollable));

  return { title: document.title, baseURI: document.baseURI, metas, links, selection, scroll };
}

function clean(value) {
  if (value == null) return null;
  const s = String(value).replace(/\s+/g, ' ').trim();
  return s === '' ? null : s;
}

function resolveUrl(base, ref) {
  const r = clean(ref);
  if (!r) return null;
  if (/^(data|javascript|about|blob|chrome):/i.test(r)) return null;
  try {
    // WHATWG URL 一次搞定相对路径、协议相对（//host/x）和空白编码
    const url = new URL(r, base || undefined);
    return url.protocol === 'http:' || url.protocol === 'https:' ? url.toString() : null;
  } catch {
    return null;
  }
}

function pick(metas, keys) {
  for (const key of keys) {
    const v = clean(metas?.[key]);
    if (v) return v;
  }
  return null;
}

function pickImageSrc(links, base) {
  for (const link of links ?? []) {
    const rel = String(link.rel || '').toLowerCase().trim();
    if (rel === 'image_src') {
      const resolved = resolveUrl(base, link.href);
      if (resolved) return resolved;
    }
  }
  return null;
}

function pickIcon(links, base) {
  let apple = null;
  let plain = null;
  let other = null;
  for (const link of links ?? []) {
    const rel = String(link.rel || '').toLowerCase();
    if (rel.includes('apple-touch-icon')) {
      apple ??= link.href;
    } else if (rel === 'icon') {
      plain ??= link.href;
    } else if (rel.includes('icon')) {
      other ??= link.href;
    }
  }
  // apple-touch-icon 通常是 180x180，缩到 28dp 也清晰
  return resolveUrl(base, apple ?? plain ?? other);
}

/**
 * 按 **OpenGraph > Twitter Card > 普通 meta / `<title>`** 的优先级挑字段。
 * 顺序与 APK 端的 PageParser 保持一致，否则同一条收藏会在两端显示不同的标题。
 */
export function extractMeta(raw, pageUrl) {
  const metas = raw?.metas ?? {};
  const base = raw?.baseURI || pageUrl;

  // 优先级与 Android 的 PageParser 对齐：
  // OpenGraph > Twitter Card > <link rel="image_src"> > itemprop/thumbnail。
  const metaImage = pick(metas, [
    'og:image', 'og:image:url', 'og:image:secure_url', 'twitter:image', 'twitter:image:src',
  ]);
  let image;
  if (metaImage) {
    image = resolveUrl(base, metaImage);
  } else {
    image = pickImageSrc(raw?.links, base);
    if (!image) {
      image = resolveUrl(base, pick(metas, ['image', 'thumbnail', 'thumbnailurl']));
    }
  }

  return {
    title: pick(metas, ['og:title', 'twitter:title']) ?? clean(raw?.title),
    description: pick(metas, ['og:description', 'twitter:description', 'description']),
    image,
    icon: pickIcon(raw?.links, base),
    siteName: pick(metas, ['og:site_name']),
    selection: clean(raw?.selection),
    scroll: typeof raw?.scroll === 'number' ? raw.scroll : null,
  };
}
