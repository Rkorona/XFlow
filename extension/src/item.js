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

/** 只 trim、不折叠内部空白：与 Kotlin 的 `optString(...).ifBlank { null }` 一致。 */
function trimOrNull(value) {
  if (value == null) return null;
  const s = String(value).trim();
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
 *
 * `highlight` 是用户选中的文字（扩展端独有的采集入口）：它属于**状态**，
 * 写进 `state.highlights`（ADR 0010），不再写 legacy 的 `extra.highlight`。
 * 仓库 JSON 的键名只有 snake_case（`updated_at` / `canonical_url` / `id_algo`），
 * `state` 内部用 `at` / `device` / `quote` / `note` —— 这里是唯一的命名边界。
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
  highlight = null,
  extra = {},
}) {
  const canonical = canonicalize(url);
  const id = await itemId(canonical);
  const ts = nowIso();
  const extraOut = { ...extra };
  if (siteName) extraOut.site_name = siteName;
  const excerptText = clean(excerpt);
  const deviceId = device == null ? '' : String(device);
  const highlightQuote = trimOrNull(highlight);
  // 新条目只往 state 里写高亮；否则同一句话会同时落在 extra 和 state，读回时变成两条
  if (highlightQuote) delete extraOut.highlight;

  const item = {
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
  // 空 state 不落键（与 Kotlin 的 `if (state.isEmpty) o.remove("state")` 一致）
  if (highlightQuote) {
    item.state = {
      highlights: [{ quote: highlightQuote, note: null, at: ts, device: deviceId }],
    };
  }
  return item;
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
 * 内容字段：去掉时间戳、device 和 state，用来判断"内容本身有没有真的变"。
 *
 * state 有自己的逐字段 LWW（ADR 0010 D10.1），改收藏/已读不该算"内容变了"，
 * 否则每点一次收藏都会把 device 决胜键换掉。
 */
function contentFields(item) {
  const { updated_at, device, state, ...rest } = item;
  return rest;
}

/**
 * 两个秒级 ISO 时间戳取较新者。
 *
 * 两端写出的都是定宽的 `YYYY-MM-DDTHH:MM:SSZ`，所以字符串序就是时间序，不必解析成 Date。
 */
export function maxIso(a, b) {
  if (!a) return b ?? null;
  if (!b) return a;
  return a >= b ? a : b;
}

/** Kotlin 的 `String.compareTo`：按 UTF-16 码元比较，不随 locale 变化。 */
function compareStrings(a, b) {
  if (a === b) return 0;
  return a < b ? -1 : 1;
}

const STATE_FIELDS = ['favorite', 'read', 'note'];
const STATE_KEYS = new Set([...STATE_FIELDS, 'highlights']);

/**
 * 归一化一个状态条目（`{ value, at, device }`）。
 *
 * 没有 `at` 的条目无法参与 LWW，直接丢弃 —— 与 `StateEntry.fromJson` 返回 null 一致。
 */
function normalizeEntry(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const at = raw.at == null ? '' : String(raw.at);
  if (!at) return null;
  return {
    ...raw,
    // null = 显式清空（例如把笔记清空），它也要参与 LWW，否则另一台设备会把旧值带回来
    value: raw.value == null ? null : String(raw.value),
    at,
    device: raw.device == null ? '' : String(raw.device),
  };
}

function normalizeHighlight(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const quote = trimOrNull(raw.quote);
  if (!quote) return null;
  return {
    ...raw,
    quote,
    note: trimOrNull(raw.note),
    at: raw.at == null ? '' : String(raw.at),
    device: raw.device == null ? '' : String(raw.device),
  };
}

/**
 * `(at, device, value)` 字典序决胜，返回赢家。
 *
 * 三级都必须有确定的赢家，否则两端各自算出相反的结果，状态会来回震荡
 * （ADR 0002 D6 同一条理由）。`valueOf` 让高亮用 `note` 参与最后一级比较。
 */
function newerBy(a, b, valueOf = (entry) => entry.value ?? '') {
  const byAt = compareStrings(a.at, b.at);
  if (byAt !== 0) return byAt > 0 ? a : b;
  const byDevice = compareStrings(a.device, b.device);
  if (byDevice !== 0) return byDevice > 0 ? a : b;
  return compareStrings(valueOf(a), valueOf(b)) >= 0 ? a : b;
}

/** 单个状态字段的 LWW；两边都可能缺（新字段），缺的一方直接让位。 */
function newerEntry(a, b) {
  if (!a) return b ?? null;
  if (!b) return a;
  return newerBy(a, b);
}

/** 高亮按 `quote` 归并（同一句只留最新一条），结果按 `at` 降序、同 `at` 按 `quote` 升序。 */
function mergeHighlights(left, right) {
  const byQuote = new Map();
  for (const incoming of [...left, ...right]) {
    const current = byQuote.get(incoming.quote);
    const winner = current ? newerBy(incoming, current, (h) => h.note ?? '') : incoming;
    byQuote.set(incoming.quote, winner);
  }
  return [...byQuote.values()].sort(
    (a, b) => compareStrings(b.at, a.at) || compareStrings(a.quote, b.quote),
  );
}

/**
 * 只保留 `state` 的四个已知键（Kotlin 的 `ItemState` 只认这四个）。
 *
 * 未知子键不参与合并，也不能在合并时丢掉：`mergeState` / `stateFromItem` 用
 * `carryUnknownState` 把它们原样带过去（ADR 0002 D2）。
 */
export function normalizeState(raw) {
  const source = raw && typeof raw === 'object' ? raw : {};
  const out = {};
  for (const key of STATE_FIELDS) {
    const entry = normalizeEntry(source[key]);
    if (entry) out[key] = entry;
  }
  const highlights = Array.isArray(source.highlights)
    ? mergeHighlights([], source.highlights.map(normalizeHighlight).filter(Boolean))
    : [];
  if (highlights.length) out.highlights = highlights;
  return out;
}

/** 空 state 不写进 JSON（与 Kotlin 的 `toJson` 一致）。未知子键也算"非空"。 */
export function isEmptyState(state) {
  return !state || Object.keys(state).length === 0;
}

/**
 * 未知的 state 子键原样带上（ADR 0002 D2：读到未知字段必须写回）。
 *
 * 它们不参与合并（没有合并规则），但也不能因为两端都只认已知四个键就把它删掉 ——
 * 那正是 D2 要避免的事：新端加的字段被旧端抹掉。先到先得，保持已有值。
 */
function carryUnknownState(raw, into) {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return into;
  for (const [key, value] of Object.entries(raw)) {
    // `state` 本身不是 state 的子键（有人会直接把整条 item 传进来）
    if (key === 'state' || STATE_KEYS.has(key)) continue;
    // 同键冲突按稳定序列化字典序取大者：两端合并结果必须一致，不能先到先得。
    if (!(key in into) || stableStringify(value) > stableStringify(into[key])) {
      into[key] = value;
    }
  }
  return into;
}

/**
 * 状态逐字段 LWW（ADR 0010）。语义必须与 `ItemState.merge` 完全一致。
 *
 * 一侧改 `read`、另一侧改 `note` 时两者都留下 —— 这正是字段级 LWW 相对整条 LWW 的全部意义。
 */
export function mergeState(a, b) {
  const left = normalizeState(a);
  const right = normalizeState(b);
  // 未知子键不参与合并，但要原样带过去（D2）
  const out = carryUnknownState(a, {});
  carryUnknownState(b, out);
  for (const key of STATE_FIELDS) {
    const winner = newerEntry(left[key] ?? null, right[key] ?? null);
    if (winner) out[key] = winner;
  }
  const highlights = mergeHighlights(left.highlights ?? [], right.highlights ?? []);
  if (highlights.length) out.highlights = highlights;
  return out;
}

/**
 * 读出条目上的状态，并把老扩展写在 `extra.highlight` 的选中文字迁移成一条 highlight。
 *
 * 与 `Item.kt` 的 `fromJson` 一致：迁移时用条目的 `updated_at` / `device` 当这条高亮的时间戳，
 * 并且 **`extra` 原样保留**（ADR 0002 D2：只读不删）。
 */
export function stateFromItem(json) {
  // 未知子键不能因为经过一次 normalize 就丢掉（D2）
  const state = carryUnknownState(json?.state, normalizeState(json?.state));
  const legacy = trimOrNull(json?.extra?.highlight);
  if (!legacy) return state;
  const highlights = state.highlights ?? [];
  if (highlights.some((h) => h.quote === legacy)) return state;
  const at = json?.updated_at || json?.created_at || '';
  const device = json?.device == null ? '' : String(json.device);
  return {
    ...state,
    highlights: mergeHighlights(highlights, [{ quote: legacy, note: null, at, device }]),
  };
}

/**
 * 合并"仓库里已有的条目"和"这次采到的条目"。
 *
 * 与 Android 同一套纪律：**只填空字段**，绝不覆盖已有的值，但标签/集合取并集；
 * 内容冲突按 `updated_at` 决胜（扩展端只推不拉，整条 LWW 由 App 端 `remoteWins` 判定）。
 * 状态字段（favorite / read / note / highlights）走字段级 LWW（ADR 0010）。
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
  const source = merged.source || incoming.source;
  // 兼容旧版 Android 客户端的 source bug：source 里可能是整段 raw JSON。
  merged.source = typeof source === 'string' &&
    (source.length > 256 || source.trimStart().startsWith('{'))
    ? 'legacy'
    : source;
  merged.extra = { ...(incoming.extra ?? {}), ...(merged.extra ?? {}) };

  // 状态逐字段合并；`state` 为空时不落键（Kotlin 的 toJson 同样 remove）
  const state = mergeState(stateFromItem(existing), incoming.state);
  if (isEmptyState(state)) delete merged.state;
  else merged.state = state;

  // 时间戳只进不退：本机时钟可能比手机慢，写回更旧的 updated_at 会让所有设备按 LWW
  // 拒掉这次改动（改动就白做了）。内容没变时仍然完全不碰 updated_at（ADR D7：不留空 commit）。
  const newAt = maxIso(existing.updated_at, at);

  // 重新收藏 = 取消删除，但前提是这次写入的时间戳确实比墓碑新；
  // 否则慢钟一存就把别的设备删掉的条目复活了。
  if (existing.deleted) merged.deleted = newAt !== at;

  // device 只在内容真变了时才换：只为换个 device 就 changed=true 会白烧一次内容创建配额（ADR D7），
  // 还会让 LWW 的决胜键在每次重复收藏时漂移。
  const contentChanged =
    stableStringify(contentFields(existing)) !== stableStringify(contentFields(merged));
  if (contentChanged && incoming.device) merged.device = incoming.device;

  const changed = stableStringify(materialFields(existing)) !== stableStringify(materialFields(merged));
  if (!changed) {
    // 空操作不碰时间戳（ADR D7：不留空 commit）
    merged.updated_at = existing.updated_at;
  } else if (contentChanged || existing.deleted) {
    merged.updated_at = newAt;
  } else {
    // 状态编辑不推进 updated_at（ADR 0010 D10.1）：否则「在另一台设备上标已读」会看起来
    // 像一次内容编辑，把真正的内容冲突按 LWW 判到错误的一边。取消删除是例外（见上）。
    merged.updated_at = existing.updated_at || newAt;
  }
  return { item: merged, changed };
}
