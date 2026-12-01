import { test } from 'node:test';
import assert from 'node:assert/strict';
import { extractMeta, grabPage } from '../src/extract.js';

const PAGE = 'https://blog.example.com/posts/2026/async-rust';

/** 模拟一个最小的页面环境，用来验证 grabPage 的自包含性。 */
function withFakePage(elements, run) {
  const saved = { document: globalThis.document, window: globalThis.window };
  globalThis.document = {
    title: 'Fallback Title',
    baseURI: PAGE,
    documentElement: { scrollHeight: 3000 },
    querySelectorAll(selector) {
      return elements[selector] ?? [];
    },
  };
  globalThis.window = {
    innerHeight: 1000,
    scrollY: 1000,
    getSelection: () => ({ toString: () => '  这段是用户选中的文字  ' }),
  };
  try {
    return run();
  } finally {
    globalThis.document = saved.document;
    globalThis.window = saved.window;
  }
}

function meta(attrs) {
  return { getAttribute: (name) => attrs[name] ?? null };
}

function link(attrs) {
  return { getAttribute: (name) => attrs[name] ?? null };
}

test('grabPage collects metas, links, selection and scroll', () => {
  const raw = withFakePage(
    {
      meta: [
        meta({ property: 'og:title', content: 'OG 标题' }),
        meta({ name: 'description', content: '普通描述' }),
        meta({ charset: 'utf-8' }), // 没有 content，应被忽略
      ],
      'link[rel]': [link({ rel: 'icon', href: '/favicon.ico' })],
    },
    () => grabPage(),
  );

  assert.equal(raw.title, 'Fallback Title');
  assert.equal(raw.baseURI, PAGE);
  assert.equal(raw.metas['og:title'], 'OG 标题');
  assert.equal(raw.metas.description, '普通描述');
  assert.ok(!('charset' in raw.metas));
  assert.deepEqual(raw.links, [{ rel: 'icon', href: '/favicon.ico' }]);
  assert.equal(raw.selection, '这段是用户选中的文字');
  assert.equal(raw.scroll, 0.5); // 1000 / (3000 - 1000)
});

test('first occurrence of a meta key wins', () => {
  const raw = withFakePage(
    {
      meta: [
        meta({ property: 'og:title', content: '第一个' }),
        meta({ property: 'og:title', content: '第二个' }),
      ],
      'link[rel]': [],
    },
    () => grabPage(),
  );
  assert.equal(raw.metas['og:title'], '第一个');
});

test('open graph beats twitter card beats title', () => {
  const meta1 = extractMeta(
    { metas: { 'og:title': 'OG', 'twitter:title': 'TW' }, title: 'Plain' },
    PAGE,
  );
  assert.equal(meta1.title, 'OG');

  const meta2 = extractMeta({ metas: { 'twitter:title': 'TW' }, title: 'Plain' }, PAGE);
  assert.equal(meta2.title, 'TW');

  const meta3 = extractMeta({ metas: {}, title: 'Plain' }, PAGE);
  assert.equal(meta3.title, 'Plain');
});

test('relative and protocol relative images resolve against baseURI', () => {
  const relative = extractMeta(
    { baseURI: 'https://cdn.example.com/assets/', metas: { 'og:image': 'cover.png' } },
    PAGE,
  );
  assert.equal(relative.image, 'https://cdn.example.com/assets/cover.png');

  const protocolRelative = extractMeta(
    { metas: { 'og:image': '//cdn.example.com/a.png' } },
    PAGE,
  );
  assert.equal(protocolRelative.image, 'https://cdn.example.com/a.png');
});

test('data urls are rejected for images and icons', () => {
  const result = extractMeta(
    {
      metas: { 'og:image': 'data:image/png;base64,AAAA' },
      links: [{ rel: 'icon', href: 'data:image/png;base64,AAAA' }],
    },
    PAGE,
  );
  assert.equal(result.image, null);
  assert.equal(result.icon, null);
});

test('apple touch icon is preferred over plain icon', () => {
  const result = extractMeta(
    {
      metas: {},
      links: [
        { rel: 'icon', href: '/favicon.ico' },
        { rel: 'apple-touch-icon', href: '/apple-touch-icon.png' },
      ],
    },
    PAGE,
  );
  assert.equal(result.icon, 'https://blog.example.com/apple-touch-icon.png');
});

test('shortcut icon is used when only that exists', () => {
  const result = extractMeta({ metas: {}, links: [{ rel: 'shortcut icon', href: '/f.ico' }] }, PAGE);
  assert.equal(result.icon, 'https://blog.example.com/f.ico');
});

test('selection and scroll are carried into the result', () => {
  const result = extractMeta({ metas: {}, selection: ' 高亮 ', scroll: 0.25 }, PAGE);
  assert.equal(result.selection, '高亮');
  assert.equal(result.scroll, 0.25);
});

test('empty page yields nulls rather than empty strings', () => {
  const result = extractMeta({}, PAGE);
  assert.equal(result.title, null);
  assert.equal(result.description, null);
  assert.equal(result.image, null);
  assert.equal(result.icon, null);
  assert.equal(result.siteName, null);
  assert.equal(result.scroll, null);
});

test('description falls back through og, twitter, plain', () => {
  assert.equal(extractMeta({ metas: { 'og:description': 'OG' } }, PAGE).description, 'OG');
  assert.equal(extractMeta({ metas: { 'twitter:description': 'TW' } }, PAGE).description, 'TW');
  assert.equal(extractMeta({ metas: { description: 'PLAIN' } }, PAGE).description, 'PLAIN');
});
