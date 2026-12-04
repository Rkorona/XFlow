import { ID_ALGO, canonicalize, itemId } from './canonicalize.js';

/** ADR 0002 / D2：采集载荷 schema 版本。 */
export const SCHEMA = 1;

/** 摘要上限（字符）。与 Android 的 `EXCERPT_MAX` 保持一致。 */
export const EXCERPT_MAX = 600;

/**
 * 摘要截断：超过 max 时优先切在**最后一个句末/换行**处，再退回空格，最后硬切。
 *
 * 直接 `slice(0, max)` 会把一句话切在中间，看上去像抓坏了一半。
 * 规则必须与 Android 的 `clipExcerpt` 逐字一致（两端同一套条目结构）。
 */
export function clipExcerpt(text, max = EXCERPT_MAX) {
  if (text.length <= max) return text;
  // 留 1 个字符给省略号，结果长度仍然 ≤ max
  const head = text.slice(0, max - 1);
  const min = Math.floor((max * 6) / 10);
  let cut = -1;
  for (let i = head.length - 1; i >= min; i -= 1) {
    const c = head[i];
    const isTerminator = '。！？!?…'.includes(c) || c === '\n' ||
      // 英文句号只有当它是句尾才算，否则 "3.5" 这种数字会被切掉
      (c === '.' && (i + 1 >= head.length || /\s/.test(head[i + 1])));
    if (isTerminator) {
      cut = i;
      break;
    }
  }
  if (cut < 0) {
    const space = Math.max(head.lastIndexOf(' '), head.lastIndexOf('\u3000'));
    if (space >= min) cut = space;
  }
  const body = cut >= 0 ? head.slice(0, cut + 1) : head;
  return `${body.trimEnd()}…`;
}

/** 与 Kotlin 的 `Instant.now().truncatedTo(SECONDS).toString()` 对齐。 */
export function nowIso() {
  return new Date().toISOString().replace(/\.\d{3}Z$/, 'Z');
}

function clean(value) {
  if (value == null) return null;
  const s = String(value).replace(/\s+/g, ' ').trim();
  return s === '' ? null : s;
}

function uniqueList(values) {
  const out = [];
  const seen = new Set();
  for (const raw of values ?? []) {
    const v = clean(raw);
    if (!v) continue;
    const k = v.toLowerCase();
    if (seen.has(k)) continue;
    seen.add(k);
    out.push(v);
  }
  return out;
}

/**
 * 新建一条采集载荷。与 Android 的 `Item.create` 字段一一对应。
 */
export async function buildItem({
  url,
  title = null,
  excerpt = null,
  cover = null,
  favicon = null,
  siteName = null,
  tags = [],
  collections = [],
  source,
  device,
  extra = {},
}) {
  const canonical = canonicalize(url);
  const id = await itemId(canonical);
  const ts = nowIso();
  const extraOut = { ...extra };
  if (siteName) extraOut.site_name = siteName;
  const excerptText = clean(excerpt);

  return {
    schema: SCHEMA,
    id,
    id_algo: ID_ALGO,
    url: String(url).trim(),
    canonical_url: canonical,
    title: clean(title),
    excerpt: excerptText ? clipExcerpt(excerptText) : null,
    cover: clean(cover),
    favicon: clean(favicon),
    tags: uniqueList(tags),
    collections: uniqueList(collections),
    created_at: ts,
    updated_at: ts,
    deleted: false,
    source,
    device,
    extra: extraOut,
  };
}

/** 键排序后再序列化，用来判断"内容有没有真的变"。 */
export function stableStringify(value) {
  if (value === null || typeof value !== 'object') return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(stableStringify).join(',')}]`;
  const keys = Object.keys(value).sort();
  return `{${keys.map((k) => `${JSON.stringify(k)}:${stableStringify(value[k])}`).join(',')}}`;
}

function materialFields(item) {
  const { updated_at, ...rest } = item;
  return rest;
}

/**
 * 合并"仓库里已有的条目"和"这次采到的条目"。
 *
 * 与 Android / MetadataWorker 同一套纪律：**只填空字段**，绝不覆盖已有的值，
 * 但标签/集合取并集。重新收藏一条已删除的条目 = 取消删除。
 *
 * 返回 `changed = false` 时调用方不应产生 commit —— 避免为了一个空操作
 * 去烧 GitHub 的内容创建配额（ADR D7）。
 */
export function mergeItem(existing, incoming, at = nowIso()) {
  const merged = { ...existing }; // 保留未知字段（扩展端版本比 APK 新时尤其重要）

  merged.schema = merged.schema ?? SCHEMA;
  merged.id = incoming.id;
  merged.id_algo = merged.id_algo ?? incoming.id_algo;
  merged.url = merged.url || incoming.url;
  merged.canonical_url = merged.canonical_url || incoming.canonical_url;
  merged.title = clean(merged.title) ?? incoming.title ?? null;
  merged.excerpt = clean(merged.excerpt) ?? incoming.excerpt ?? null;
  merged.cover = clean(merged.cover) ?? incoming.cover ?? null;
  merged.favicon = clean(merged.favicon) ?? incoming.favicon ?? null;
  merged.tags = uniqueList([...(merged.tags ?? []), ...(incoming.tags ?? [])]);
  merged.collections = uniqueList([...(merged.collections ?? []), ...(incoming.collections ?? [])]);
  merged.created_at = merged.created_at || incoming.created_at;
  merged.deleted = false;
  const source = merged.source || incoming.source;
  // 兼容旧版 Android 客户端的 source bug：source 里可能是整段 raw JSON。
  merged.source = typeof source === 'string' &&
    (source.length > 256 || source.trimStart().startsWith('{'))
    ? 'legacy'
    : source;
  merged.device = incoming.device || merged.device;
  merged.extra = { ...(incoming.extra ?? {}), ...(merged.extra ?? {}) };

  const changed = stableStringify(materialFields(existing)) !== stableStringify(materialFields(merged));
  merged.updated_at = changed ? at : existing.updated_at;
  return { item: merged, changed };
}
