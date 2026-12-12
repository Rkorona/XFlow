import { test } from 'node:test';
import assert from 'node:assert/strict';
import {
  EXCERPT_MAX,
  buildItem,
  clipExcerpt,
  maxIso,
  mergeItem,
  mergeState,
  nowIso,
  stableStringify,
} from '../src/item.js';
import { idOf } from '../src/canonicalize.js';

const URL = 'https://blog.example.com/post?utm_source=x#top';

async function sample(overrides = {}) {
  return buildItem({
    url: URL,
    title: 'Async Rust',
    excerpt: 'A practical tour.',
    cover: 'https://cdn.example.com/c.png',
    favicon: 'https://cdn.example.com/f.png',
    tags: ['rust', 'async', 'Rust'],
    collections: ['engineering'],
    source: 'ext-chrome',
    device: 'linux-chrome',
    ...overrides,
  });
}

test('buildItem produces the same shape as the Android client', async () => {
  const item = await sample();
  assert.equal(item.schema, 1);
  assert.equal(item.id_algo, 1);
  assert.equal(item.id, await idOf(URL));
  assert.equal(item.canonical_url, 'https://blog.example.com/post');
  assert.equal(item.deleted, false);
  assert.match(item.created_at, /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/);
  assert.equal(item.created_at, item.updated_at);
  // 大小写不同的标签只留一个
  assert.deepEqual(item.tags, ['rust', 'async']);
});

test('buildItem normalises blank fields to null', async () => {
  const item = await sample({ title: '   ', excerpt: null, cover: '' });
  assert.equal(item.title, null);
  assert.equal(item.excerpt, null);
  assert.equal(item.cover, null);
});

test('buildItem truncates long excerpts', async () => {
  const item = await sample({ excerpt: 'x'.repeat(2000) });
  assert.equal(item.excerpt.length, 600);
  assert.ok(item.excerpt.endsWith('…'));
});

test('clipExcerpt 切在最后一个句末，而不是句中', async () => {
  const sentence = '这是一句话，用来把摘要撑到上限。';
  const clipped = clipExcerpt(sentence.repeat(80));
  assert.ok(clipped.length <= EXCERPT_MAX);
  assert.ok(clipped.endsWith('撑到上限。…'), clipped.slice(-12));
});

test('clipExcerpt 没有句号时退回空格', async () => {
  const clipped = clipExcerpt('word '.repeat(200).trim());
  assert.ok(clipped.length <= EXCERPT_MAX);
  assert.ok(clipped.endsWith('…'));
  assert.ok(!clipped.slice(0, -1).endsWith('wor'));
});

test('clipExcerpt 短文本原样返回', async () => {
  assert.equal(clipExcerpt('短摘要。'), '短摘要。');
});

test('mergeItem fills empty fields but never overwrites', async () => {
  const existing = {
    ...(await sample()),
    title: '手工改过的标题',
    excerpt: null,
    cover: null,
  };
  const incoming = await sample({ title: '抓到的标题', excerpt: '抓到的描述', cover: 'https://cdn/x.png' });

  const { item, changed } = mergeItem(existing, incoming, '2026-12-01T00:00:00Z');
  assert.equal(item.title, '手工改过的标题', '已有的标题不能被覆盖');
  assert.equal(item.excerpt, '抓到的描述', '空字段要补上');
  assert.equal(item.cover, 'https://cdn/x.png');
  // 传进来的 at 比 existing 旧（慢钟），时间戳只进不退
  assert.equal(item.updated_at, existing.updated_at);
  assert.ok(changed);
});

test('mergeItem unions tags and collections', async () => {
  const existing = { ...(await sample()), tags: ['rust'], collections: ['engineering'] };
  const incoming = await sample({ tags: ['webassembly'], collections: ['reading'] });

  const { item } = mergeItem(existing, incoming);
  assert.deepEqual(item.tags, ['rust', 'webassembly']);
  assert.deepEqual(item.collections, ['engineering', 'reading']);
});

test('re-saving a soft deleted item un-deletes it', async () => {
  const existing = { ...(await sample()), deleted: true };
  // 重新收藏必须比墓碑新，才算“重新收藏 = 取消删除”
  const { item, changed } = mergeItem(existing, await sample(), '2099-01-01T00:00:00Z');
  assert.equal(item.deleted, false);
  assert.equal(item.updated_at, '2099-01-01T00:00:00Z');
  assert.ok(changed);
});

test('mergeItem preserves unknown fields written by other clients', async () => {
  const existing = { ...(await sample()), future_field: { keep: true }, extra: { highlight: '已有' } };
  const incoming = await sample({ extra: { scroll: 0.4 } });

  const { item } = mergeItem(existing, incoming);
  assert.deepEqual(item.future_field, { keep: true });
  assert.deepEqual(item.extra, { scroll: 0.4, highlight: '已有' });
  // legacy 高亮迁移进 state.highlights，extra 原样保留（ADR 0002 D2 / ADR 0010 D10.1）
  assert.deepEqual(
    item.state.highlights.map((h) => h.quote),
    ['已有'],
    'extra.highlight 要迁移成一条 highlight',
  );
});

test('no-op merge reports changed false and keeps the old timestamp', async () => {
  const existing = { ...(await sample()), updated_at: '2026-01-01T00:00:00Z' };
  const incoming = await sample();

  const { item, changed } = mergeItem(existing, incoming, '2026-12-01T00:00:00Z');
  assert.equal(changed, false, '没有任何变化就不该产生 commit');
  assert.equal(item.updated_at, '2026-01-01T00:00:00Z');
});

test('nowIso is second precision like the Kotlin client', () => {
  assert.match(nowIso(), /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$/);
});

test('stableStringify ignores key order', () => {
  assert.equal(stableStringify({ b: 1, a: 2 }), stableStringify({ a: 2, b: 1 }));
  assert.notEqual(stableStringify({ a: 1 }), stableStringify({ a: 2 }));
});

test('a minimal tombstone from the Android client can be un-deleted', async () => {
  const live = await sample();
  // Android 端删除时只写这些字段（见 Item.minimalTombstone）
  const tombstone = {
    schema: 1,
    id: live.id,
    id_algo: 1,
    canonical_url: live.canonical_url,
    created_at: live.created_at,
    updated_at: '2026-06-01T00:00:00Z',
    deleted: true,
    device: 'android-sm-s9380',
  };

  const { item, changed } = mergeItem(tombstone, await sample(), '2026-07-01T00:00:00Z');
  assert.equal(item.deleted, false, '重新收藏要取消删除');
  assert.equal(item.url, URL, '墓碑没有 url，要从新的采集里补上');
  assert.equal(item.title, 'Async Rust');
  assert.equal(item.canonical_url, live.canonical_url);
  assert.ok(changed);
});

test('mergeItem repairs a source that contains a whole JSON payload', () => {
  const existing = {
    schema: 1,
    id: 'aaaaaaaaaaaa',
    url: 'https://example.com/a',
    canonical_url: 'https://example.com/a',
    source: '{"id":"aaaaaaaaaaaa","source":"{\\"nested\\":true}"}',
    created_at: '2026-01-01T00:00:00Z',
    updated_at: '2026-01-01T00:00:00Z',
    deleted: false,
  };
  const incoming = {
    schema: 1,
    id: 'aaaaaaaaaaaa',
    url: 'https://example.com/a',
    canonical_url: 'https://example.com/a',
    source: 'ext-chrome',
    created_at: '2026-01-01T00:00:00Z',
    updated_at: '2026-01-01T00:00:00Z',
    deleted: false,
  };

  const { item, changed } = mergeItem(existing, incoming, '2026-01-02T00:00:00Z');
  assert.equal(item.source, 'legacy');
  assert.equal(changed, true);
});

// ---- 时间戳只进不退（慢钟）与 device 不漂移 ----------------------------------

test('mergeItem 不会把 updated_at 写回更旧的值（慢钟）', async () => {
  const existing = { ...(await sample()), title: null, excerpt: null, updated_at: '2026-12-10T00:00:00Z' };
  const incoming = await sample({ title: '抓到的标题', excerpt: '抓到的描述' });

  // 本机时钟比手机慢：这次采集的时间戳比仓库里的旧
  const { item, changed } = mergeItem(existing, incoming, '2026-12-09T00:00:00Z');
  assert.ok(changed, '内容确实补上了');
  assert.equal(item.updated_at, '2026-12-10T00:00:00Z', '时间戳只进不退，否则别的设备会按 LWW 拒掉这次改动');
  assert.equal(item.title, '抓到的标题');
});

test('重复收藏同一条、内容完全相同：changed=false 且 device 不被改写', async () => {
  const existing = { ...(await sample()), device: 'linux-firefox', updated_at: '2026-12-01T00:00:00Z' };
  // 同一台机器的另一浏览器（或另一台设备）重复收藏同一个 URL
  const incoming = await sample({ device: 'linux-chrome' });

  const { item, changed } = mergeItem(existing, incoming, '2026-12-02T00:00:00Z');
  assert.equal(changed, false, '内容没变就不该产生 commit（ADR D7 配额）');
  assert.equal(item.device, 'linux-firefox', 'device 漂移会让 LWW 的决胜键每次都变');
  assert.equal(item.updated_at, '2026-12-01T00:00:00Z');
});

test('内容真的变了才改 device', async () => {
  const existing = { ...(await sample()), title: null, device: 'linux-firefox' };
  const incoming = await sample({ device: 'linux-chrome', title: '抓到的标题' });

  const { item, changed } = mergeItem(existing, incoming, '2026-12-02T00:00:00Z');
  assert.ok(changed);
  assert.equal(item.device, 'linux-chrome');
});

// ---- 删除 / 复活 ------------------------------------------------------------

function tombstoneOf(live, updatedAt) {
  // Android 的 Item.minimalTombstone：只留定位与时间字段
  return {
    schema: 1,
    id: live.id,
    id_algo: 1,
    canonical_url: live.canonical_url,
    created_at: live.created_at,
    updated_at: updatedAt,
    deleted: true,
    device: 'android-sm-s9380',
  };
}

test('慢钟重新收藏墓碑不会复活它', async () => {
  const live = await sample();
  const { item, changed } = mergeItem(tombstoneOf(live, '2026-12-10T00:00:00Z'), live, '2026-12-09T00:00:00Z');

  assert.equal(item.deleted, true, '写回旧时间戳的写入不能把别的设备删掉的条目复活');
  assert.equal(item.updated_at, '2026-12-10T00:00:00Z');
  assert.ok(changed);
});

test('更新的时间戳重新收藏会恢复条目', async () => {
  const live = await sample();
  const { item } = mergeItem(tombstoneOf(live, '2026-12-10T00:00:00Z'), live, '2026-12-11T00:00:00Z');

  assert.equal(item.deleted, false);
  assert.equal(item.updated_at, '2026-12-11T00:00:00Z');
});

// ---- 字段级 LWW（ADR 0010） --------------------------------------------------

test('mergeState 逐字段 LWW：一侧改 read、另一侧改 note，两者都保留', () => {
  const local = { read: { value: '1', at: '2026-12-10T08:00:00Z', device: 'android' } };
  const remote = { note: { value: '读到第三章', at: '2026-12-10T08:05:00Z', device: 'linux-chrome' } };

  const merged = mergeState(local, remote);
  assert.deepEqual(merged.read, local.read);
  assert.deepEqual(merged.note, remote.note);
});

test('mergeState 同字段冲突：(at, device, value) 字典序决胜', () => {
  const older = { read: { value: '1', at: '2026-12-10T08:00:00Z', device: 'z' } };
  const newer = { read: { value: '0', at: '2026-12-10T08:01:00Z', device: 'a' } };
  assert.equal(mergeState(older, newer).read.value, '0', 'at 大者胜');
  assert.equal(mergeState(newer, older).read.value, '0', '交换入参结果不变');

  const left = { read: { value: '0', at: '2026-12-10T08:00:00Z', device: 'a' } };
  const right = { read: { value: '1', at: '2026-12-10T08:00:00Z', device: 'b' } };
  assert.equal(mergeState(left, right).read.device, 'b', 'at 平局时 device 大者胜');

  // value 可以是 null（显式清空条目），它也参与 LWW，按空字符串比较
  const cleared = { note: { value: null, at: '2026-12-10T08:00:00Z', device: 'a' } };
  assert.deepEqual(mergeState(cleared, null).note, cleared.note);
});

test('mergeState 高亮按 quote 归并，按 at 降序 / quote 升序排列', () => {
  const local = {
    highlights: [
      { quote: 'B', note: null, at: '2026-12-10T08:00:00Z', device: 'android' },
      { quote: 'A', note: '旧注释', at: '2026-12-10T08:00:00Z', device: 'android' },
    ],
  };
  const remote = {
    highlights: [
      { quote: 'A', note: '新的', at: '2026-12-10T09:00:00Z', device: 'linux-chrome' },
      { quote: 'C', note: null, at: '2026-12-10T07:00:00Z', device: 'linux-chrome' },
    ],
  };

  const merged = mergeState(local, remote);
  assert.deepEqual(merged.highlights.map((h) => h.quote), ['A', 'B', 'C']);
  assert.equal(merged.highlights[0].note, '新的', '同一 quote 取较新的一条');
});

test('空 state 不落键（与 Kotlin 的 toJson 一致）', () => {
  assert.deepEqual(mergeState(null, {}), {});
  assert.deepEqual(mergeState(undefined, { state: {} }), {});
});

test('buildItem 把选中文字写进 state.highlights，而不是 legacy extra.highlight', async () => {
  const item = await buildItem({
    url: URL,
    title: 'Async Rust',
    source: 'ext-chrome',
    device: 'linux-chrome',
    highlight: '  选中的 那句话  ',
    extra: { highlight: '重复的旧字段', scroll: 0.4 },
  });

  assert.deepEqual(item.state.highlights, [
    { quote: '选中的 那句话', note: null, at: item.created_at, device: 'linux-chrome' },
  ]);
  assert.equal(item.extra.highlight, undefined, '新条目不再写 legacy 高亮');
  assert.equal(item.extra.scroll, 0.4, 'extra 的其它字段照旧');
});

test('没有高亮时不产生 state 键', async () => {
  const item = await sample();
  assert.equal('state' in item, false);
});

test('legacy extra.highlight 迁移：用条目的时间与设备，extra 原样保留', async () => {
  const existing = {
    ...(await sample()),
    device: 'linux-firefox',
    updated_at: '2026-12-01T00:00:00Z',
    extra: { highlight: '选中的那句话', scroll: 0.5 },
  };
  const incoming = await sample({ device: 'linux-chrome' });

  const { item } = mergeItem(existing, incoming, '2026-12-02T00:00:00Z');
  assert.deepEqual(item.state.highlights, [
    { quote: '选中的那句话', note: null, at: '2026-12-01T00:00:00Z', device: 'linux-firefox' },
  ]);
  assert.deepEqual(item.extra, { highlight: '选中的那句话', scroll: 0.5 }, 'extra 只读不删（ADR D2）');
});

test('已有同一条 highlight 时不会因为迁移再插一条', async () => {
  const live = await sample();
  const existing = {
    ...live,
    updated_at: '2026-12-01T00:00:00Z',
    extra: { highlight: '同一句话' },
    state: { highlights: [{ quote: '同一句话', note: null, at: '2026-12-01T00:00:00Z', device: live.device }] },
  };

  const { item, changed } = mergeItem(existing, live, '2026-12-02T00:00:00Z');
  assert.equal(item.state.highlights.length, 1);
  assert.equal(changed, false, '迁移不该在已经迁过的条目上产生一次 commit');
});

test('maxIso 取较新者，按字符串比较即可', () => {
  const newer = '2026-12-10T00:00:00Z';
  const older = '2026-12-09T00:00:00Z';
  assert.equal(maxIso(newer, older), newer);
  assert.equal(maxIso(older, newer), newer);
  assert.equal(maxIso(newer, newer), newer);
  assert.equal(maxIso(null, newer), newer);
  assert.equal(maxIso(newer, null), newer);
});

test('状态编辑不推进 updated_at（ADR 0010 D10.1）', async () => {
  const live = await sample();
  const existing = {
    ...live,
    updated_at: '2026-12-01T00:00:00Z',
    state: { read: { value: '0', at: '2026-12-01T00:00:00Z', device: live.device } },
  };
  const incoming = {
    ...live,
    updated_at: '2026-12-05T00:00:00Z',
    state: { read: { value: '1', at: '2026-12-05T00:00:00Z', device: live.device } },
  };

  const { item, changed } = mergeItem(existing, incoming, '2026-12-05T00:00:00Z');

  assert.equal(changed, true, '已读状态变了，要推');
  assert.equal(item.state.read.value, '1', '较新的已读状态赢');
  assert.equal(
    item.updated_at,
    '2026-12-01T00:00:00Z',
    '内容没变时不能把条目伪装成“刚编辑过”，否则会和真正的内容冲突抢 LWW',
  );
});

test('state 里的未知子键原样保留（ADR 0002 D2）', async () => {
  const live = await sample();
  const existing = {
    ...live,
    updated_at: '2026-12-01T00:00:00Z',
    state: { rating: { value: '5', at: '2026-12-04T00:00:00Z', device: 'android-a' } },
  };

  const { item } = mergeItem(existing, live, '2026-12-05T00:00:00Z');

  assert.deepEqual(
    item.state.rating,
    { value: '5', at: '2026-12-04T00:00:00Z', device: 'android-a' },
    '旧端不认识 state.rating，但不能把它删掉（新端加的字段被旧端抹掉是 D2 明令禁止的）',
  );
});
