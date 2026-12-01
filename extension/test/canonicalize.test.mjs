import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { canonicalize, idOf, repoPath } from '../src/canonicalize.js';

/**
 * 逐条跑 docs/spec/canonicalize-v1.tsv。
 *
 * 这个测试是"三端一致"的守门员：JS 实现一旦和规范漂移，
 * 同一个页面就会在扩端和 APK 端被存成两条。
 */
const specUrl = new URL('../../docs/spec/canonicalize-v1.tsv', import.meta.url);
const cases = readFileSync(specUrl, 'utf8')
  .split('\n')
  .filter((line) => line.trim() !== '' && !line.startsWith('#'))
  .map((line) => {
    const [input, canonical, id] = line.split('\t');
    return { input, canonical, id };
  });

test('spec file is present and non-trivial', () => {
  assert.ok(cases.length >= 20, `规范向量太少：${cases.length}`);
});

test('canonicalize matches the spec', () => {
  const failures = [];
  for (const c of cases) {
    let actual;
    try {
      actual = canonicalize(c.input);
    } catch (e) {
      actual = `EXCEPTION: ${e.message}`;
    }
    if (actual !== c.canonical) {
      failures.push(`${c.input}\n  期望: ${c.canonical}\n  实际: ${actual}`);
    }
  }
  assert.deepEqual(failures, []);
});

test('item id matches the spec', async () => {
  const failures = [];
  for (const c of cases) {
    const actual = await idOf(c.input);
    if (actual !== c.id) failures.push(`${c.input} 期望 ${c.id} 实际 ${actual}`);
  }
  assert.deepEqual(failures, []);
});

test('id is stable across canonical inputs of the same page', async () => {
  const variants = [
    'https://example.com/post',
    'https://example.com/post/',
    'https://EXAMPLE.com/post',
    'https://example.com/post#comments',
    'https://example.com/post?utm_source=twitter',
    'https://example.com:443/post?utm_medium=x&fbclid=y',
  ];
  const ids = await Promise.all(variants.map(idOf));
  assert.equal(new Set(ids).size, 1, `同一页面应折叠成一个 id: ${ids}`);
});

test('scheme and path case are preserved', async () => {
  assert.notEqual(await idOf('http://example.com/a'), await idOf('https://example.com/a'));
  assert.notEqual(await idOf('https://example.com/Path'), await idOf('https://example.com/path'));
});

test('repo path shards by id prefix', () => {
  assert.equal(repoPath('3fa8c1d2e4b5'), 'items/3f/3fa8c1d2e4b5.json');
});

test('rejects non absolute urls', () => {
  assert.throws(() => canonicalize('/relative/path'), /not an absolute url/);
});
