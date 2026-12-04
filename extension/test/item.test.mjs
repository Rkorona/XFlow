import { test } from 'node:test';
import assert from 'node:assert/strict';
import { EXCERPT_MAX, buildItem, clipExcerpt, mergeItem, nowIso, stableStringify } from '../src/item.js';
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
  assert.equal(item.updated_at, '2026-12-01T00:00:00Z');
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
  const { item, changed } = mergeItem(existing, await sample());
  assert.equal(item.deleted, false);
  assert.ok(changed);
});

test('mergeItem preserves unknown fields written by other clients', async () => {
  const existing = { ...(await sample()), future_field: { keep: true }, extra: { highlight: '已有' } };
  const incoming = await sample({ extra: { scroll: 0.4 } });

  const { item } = mergeItem(existing, incoming);
  assert.deepEqual(item.future_field, { keep: true });
  assert.deepEqual(item.extra, { scroll: 0.4, highlight: '已有' });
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

  const { item, changed } = mergeItem(tombstone, await sample());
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
