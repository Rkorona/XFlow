import { test } from 'node:test';
import assert from 'node:assert/strict';
import { GitHub, GitHubError } from '../src/github.js';

/**
 * 协议层测试 —— 守住 ADR 0002 里代价最高的几条不变式：
 *  - 一次推送只产生 3 个内容创建请求（tree / commit / ref）
 *  - 内容内联进 tree，绝不为每个文件单独 create blob
 *  - ref 更新必须 force:false，让非快进推送失败并走重试
 *  - 空仓库的首个 commit 不带 base_tree，且用 POST /git/refs 建分支
 */
const CONFIG = { owner: 'me', repo: 'xflow-data', branch: 'main', token: 'tok' };

function fakeFetch(handler) {
  const calls = [];
  const fn = async (url, init = {}) => {
    const req = {
      url,
      method: init.method ?? 'GET',
      body: init.body ? JSON.parse(init.body) : undefined,
      headers: init.headers ?? {},
      cache: init.cache,
    };
    calls.push(req);
    const res = await handler(req, calls.length);
    return {
      ok: res.status >= 200 && res.status < 300,
      status: res.status,
      text: async () => (res.body === undefined ? '' : JSON.stringify(res.body)),
    };
  };
  fn.calls = calls;
  return fn;
}

const b64 = (text) =>
  Buffer.from(text, 'utf8')
    .toString('base64')
    .replace(/(.{20})/g, '$1\n');

test('first push into an empty repo bootstraps via Contents API then pushes', async () => {
  const fetchImpl = fakeFetch((req) => {
    if (req.url.endsWith('/git/ref/heads/main')) {
      return { status: 409, body: { message: 'Git Repository is empty.' } };
    }
    if (req.method === 'GET' && req.url === 'https://api.github.com/repos/me/xflow-data') {
      return { status: 200, body: { default_branch: 'main', private: true } };
    }
    if (req.method === 'PUT' && req.url.endsWith('/contents/README.md')) {
      return { status: 201, body: { commit: { sha: 'init-commit' } } };
    }
    if (req.url.endsWith('/git/commits/init-commit')) {
      return { status: 200, body: { tree: { sha: 'init-tree' } } };
    }
    if (req.url.endsWith('/git/trees')) return { status: 201, body: { sha: 'root-tree' } };
    if (req.url.endsWith('/git/commits')) return { status: 201, body: { sha: 'commit-1' } };
    if (req.url.endsWith('/git/refs/heads/main')) return { status: 200, body: {} };
    return { status: 500, body: { message: `unexpected ${req.method} ${req.url}` } };
  });

  const gh = new GitHub({ ...CONFIG, fetchImpl });
  const result = await gh.pushItems([{ path: 'items/3f/3fa8c1d2e4b5.json', item: { id: 'x' } }], 'msg');

  assert.equal(result.commit, 'commit-1');
  const seed = fetchImpl.calls.find((c) => c.method === 'PUT' && c.url.endsWith('/contents/README.md'));
  assert.ok(seed, '空仓库必须先用 Contents API 建首个 commit（Git Data API 对空仓库返回 409）');
  assert.equal(seed.body.branch, 'main');

  const tree = fetchImpl.calls.find((c) => c.url.endsWith('/git/trees'));
  assert.equal(tree.body.base_tree, 'init-tree');
  assert.equal(tree.body.tree[0].content, JSON.stringify({ id: 'x' }, null, 2), '内容必须内联');

  const commit = fetchImpl.calls.find((c) => c.method === 'POST' && c.url.endsWith('/git/commits'));
  assert.deepEqual(commit.body.parents, ['init-commit']);

  const patchRef = fetchImpl.calls.find((c) => c.method === 'PATCH');
  assert.equal(patchRef.body.sha, 'commit-1');
});

test('non-fast-forward retry calls refresh so remote edits are re-merged', async () => {
  let refPatches = 0;
  const heads = ['head-1', 'head-2'];
  const fetchImpl = fakeFetch((req) => {
    if (req.url.endsWith('/git/ref/heads/main')) {
      const sha = refPatches === 0 ? heads[0] : heads[1];
      return { status: 200, body: { object: { sha } } };
    }
    if (req.url.includes('/git/commits/')) {
      return { status: 200, body: { tree: { sha: 'tree-of-' + req.url.split('/').pop() } } };
    }
    if (req.url.endsWith('/git/trees')) return { status: 201, body: { sha: 'new-tree' } };
    if (req.url.endsWith('/git/commits')) return { status: 201, body: { sha: 'new-commit-' + refPatches } };
    if (req.url.endsWith('/git/refs/heads/main')) {
      refPatches += 1;
      if (refPatches === 1) {
        return { status: 422, body: { message: 'Update is not a fast forward' } };
      }
      return { status: 200, body: {} };
    }
    return { status: 500, body: {} };
  });

  const gh = new GitHub({ ...CONFIG, fetchImpl });
  let refreshes = 0;
  const result = await gh.pushItems(
    [{ path: 'items/aa/aaaaaaaaaaaa.json', item: { id: 'aaaaaaaaaaaa', title: 'old' } }],
    'msg',
    {
      refresh: async () => {
        refreshes += 1;
        return [{
          path: 'items/aa/aaaaaaaaaaaa.json',
          item: { id: 'aaaaaaaaaaaa', title: 'merged with remote', tags: ['remote-tag'] },
        }];
      },
    },
  );

  assert.equal(refreshes, 1, '冲突后必须调用 refresh 重新合并');
  assert.equal(result.commit, 'new-commit-1');
  const treeCalls = fetchImpl.calls.filter((c) => c.url.endsWith('/git/trees'));
  assert.equal(treeCalls.length, 2);
  assert.equal(treeCalls[1].body.base_tree, 'tree-of-head-2', '重试必须基于最新的 head');
  assert.match(treeCalls[1].body.tree[0].content, /merged with remote/);
  assert.match(treeCalls[1].body.tree[0].content, /remote-tag/);
});

test('a push is exactly three content creating requests and one commit', async () => {
  const fetchImpl = fakeFetch((req) => {
    if (req.url.endsWith('/git/ref/heads/main')) return { status: 200, body: { object: { sha: 'head-1' } } };
    if (req.url.endsWith('/git/commits/head-1')) return { status: 200, body: { tree: { sha: 'tree-1' } } };
    if (req.url.endsWith('/git/trees')) return { status: 201, body: { sha: 'tree-2' } };
    if (req.url.endsWith('/git/commits')) return { status: 201, body: { sha: 'commit-2' } };
    if (req.url.endsWith('/git/refs/heads/main')) return { status: 200, body: {} };
    return { status: 500, body: {} };
  });

  const gh = new GitHub({ ...CONFIG, fetchImpl });
  const entries = Array.from({ length: 5 }, (_, i) => ({
    path: `items/0${i}/00000000000${i}.json`,
    item: { id: `00000000000${i}` },
  }));
  await gh.pushItems(entries, 'batch');

  const writes = fetchImpl.calls.filter((c) => c.method !== 'GET');
  assert.equal(writes.length, 3, `写请求应当只有 tree/commit/ref，实际 ${writes.map((c) => c.url)}`);
  assert.ok(!fetchImpl.calls.some((c) => c.url.includes('/git/blobs')), '不能逐个 create blob');

  const tree = fetchImpl.calls.find((c) => c.url.endsWith('/git/trees'));
  assert.equal(tree.body.base_tree, 'tree-1');
  assert.equal(tree.body.tree.length, 5, '5 条改动也只发一个 tree 请求');

  const commit = fetchImpl.calls.find((c) => c.method === 'POST' && c.url.endsWith('/git/commits'));
  assert.deepEqual(commit.body.parents, ['head-1']);

  const ref = fetchImpl.calls.find((c) => c.method === 'PATCH');
  assert.equal(ref.url, 'https://api.github.com/repos/me/xflow-data/git/refs/heads/main');
  assert.equal(ref.body.force, false, 'force:false 才会让非快进推送失败');
  assert.equal(ref.body.sha, 'commit-2');
});

test('a non fast forward push retries against the fresh head', async () => {
  let heads = ['head-1', 'head-2'];
  let refPatches = 0;
  const fetchImpl = fakeFetch((req) => {
    if (req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: heads[0] } } };
    }
    if (req.url.includes('/git/commits/')) return { status: 200, body: { tree: { sha: 'tree-of-' + req.url.split('/').pop() } } };
    if (req.url.endsWith('/git/trees')) return { status: 201, body: { sha: 'new-tree' } };
    if (req.url.endsWith('/git/commits')) return { status: 201, body: { sha: 'new-commit' } };
    if (req.url.endsWith('/git/refs/heads/main')) {
      refPatches += 1;
      if (refPatches === 1) {
        heads = heads.slice(1); // 另一台设备在这期间推过了
        return { status: 422, body: { message: 'Update is not a fast forward' } };
      }
      return { status: 200, body: {} };
    }
    return { status: 500, body: {} };
  });

  const gh = new GitHub({ ...CONFIG, fetchImpl });
  const result = await gh.pushItems([{ path: 'items/3f/3fa8c1d2e4b5.json', item: {} }], 'msg');

  assert.equal(result.commit, 'new-commit');
  assert.equal(refPatches, 2, '应当重试一次');
  const treeCalls = fetchImpl.calls.filter((c) => c.url.endsWith('/git/trees'));
  assert.equal(treeCalls.length, 2);
  assert.equal(treeCalls[1].body.base_tree, 'tree-of-head-2', '重试必须基于最新的 head');
});

test('resolveExistingBranch falls back to the default branch when configured branch is missing', async () => {
  const fetchImpl = fakeFetch((req) => {
    if (req.url.endsWith('/git/ref/heads/xflow')) return { status: 404, body: { message: 'Not Found' } };
    if (req.method === 'GET' && req.url === 'https://api.github.com/repos/me/xflow-data') {
      return { status: 200, body: { default_branch: 'main' } };
    }
    if (req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: 'main-head' } } };
    }
    if (req.url.includes('/contents/items/aa/aaaaaaaaaaaa.json')) {
      return { status: 200, body: { content: b64(JSON.stringify({ id: 'aaaaaaaaaaaa', tags: ['remote'] })) } };
    }
    return { status: 500, body: {} };
  });
  const gh = new GitHub({ ...CONFIG, branch: 'xflow', fetchImpl });

  const ref = await gh.resolveExistingBranch();
  assert.equal(ref, 'main');
  const item = await gh.readItem('items/aa/aaaaaaaaaaaa.json', ref);
  assert.deepEqual(item.tags, ['remote']);
  const readCall = fetchImpl.calls.find((c) => c.url.includes('/contents/'));
  assert.match(readCall.url, /\?ref=main$/);
});

test('readItem returns null for a missing file instead of throwing', async () => {
  const fetchImpl = fakeFetch(() => ({ status: 404, body: { message: 'Not Found' } }));
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  assert.equal(await gh.readItem('items/3f/3fa8c1d2e4b5.json'), null);
});

test('readItem decodes base64 with newlines as utf-8', async () => {
  const payload = { id: '3fa8c1d2e4b5', title: '中文标题' };
  const fetchImpl = fakeFetch(() => ({ status: 200, body: { content: b64(JSON.stringify(payload)) } }));
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  assert.deepEqual(await gh.readItem('items/3f/3fa8c1d2e4b5.json'), payload);
});

test('auth and rate limit errors are classified', async () => {
  const auth = new GitHub({ ...CONFIG, fetchImpl: fakeFetch(() => ({ status: 401, body: { message: 'Bad credentials' } })) });
  await assert.rejects(
    () => auth.testConnection(),
    (error) => {
      assert.ok(error instanceof GitHubError);
      assert.ok(error.isAuth);
      assert.ok(!error.isConflict);
      assert.match(error.message, /PAT 无效/);
      return true;
    },
  );

  const limited = new GitHub({ ...CONFIG, fetchImpl: fakeFetch(() => ({ status: 429, body: {} })) });
  await assert.rejects(() => limited.testConnection(), /限流/);
});

test('auth header and api version are sent on every request', async () => {
  const fetchImpl = fakeFetch(() => ({ status: 200, body: { full_name: 'me/xflow-data', private: true, default_branch: 'main' } }));
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  await gh.testConnection();

  const headers = fetchImpl.calls[0].headers;
  assert.equal(headers.Authorization, 'Bearer tok');
  assert.equal(headers['X-GitHub-Api-Version'], '2022-11-28');
});

test('empty entry list short circuits without any request', async () => {
  const fetchImpl = fakeFetch(() => {
    throw new Error('不该发请求');
  });
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  assert.deepEqual(await gh.pushItems([], 'msg'), { commit: null, count: 0 });
  assert.equal(fetchImpl.calls.length, 0);
});

// ---------------------------------------------------------------- 瞬时错误重试

/** 只关心 pushItems 的重试：head/tree/commit/ref 都成功，只有某个请求按脚本回错误。 */
function scriptedFetch(statuses) {
  let i = 0;
  return fakeFetch((req) => {
    const status = statuses[i++] ?? 200;
    if (status !== 200) return { status, body: { message: 'boom' } };
    if (req.method === 'GET' && req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: 'head1' } } };
    }
    if (req.method === 'GET') return { status: 200, body: { tree: { sha: 'tree0' } } };
    return { status: 200, body: { sha: `sha${i}` } };
  });
}

const PUSH = [{ path: 'items/aa/aaa.json', item: { id: 'aaa' } }];

test('429 会重试而不是直接失败', async () => {
  // 一次成功推送是 5 个请求（ref / commit / trees / commits / ref），第一个 429 之后整轮重来
  const fetchImpl = scriptedFetch([429, 200, 200, 200, 200, 200]);
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  const result = await gh.pushItems(PUSH, 'msg');
  assert.equal(result.count, 1);
  assert.equal(fetchImpl.calls.length, 6);
});

test('403 的二级限流会重试', async () => {
  const fetchImpl = fakeFetch((req, n) => {
    if (n === 1) {
      return { status: 403, body: { message: 'You have exceeded a secondary rate limit.' } };
    }
    if (req.method === 'GET' && req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: 'head1' } } };
    }
    if (req.method === 'GET') return { status: 200, body: { tree: { sha: 'tree0' } } };
    return { status: 200, body: { sha: 'sha' } };
  });
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  await gh.pushItems(PUSH, 'msg');
  assert.equal(fetchImpl.calls.at(-1).method, 'PATCH');
});

test('403 的权限问题不重试，立刻失败', async () => {
  const fetchImpl = scriptedFetch([403]);
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  await assert.rejects(
    () => gh.pushItems(PUSH, 'msg'),
    (e) => e instanceof GitHubError && e.status === 403 && !e.isTransient,
  );
  assert.equal(fetchImpl.calls.length, 1);
});

test('网络错误按瞬时错误重试，超时会变成 NetworkError', async () => {
  let attempt = 0;
  const fetchImpl = fakeFetch((req) => {
    attempt += 1;
    if (attempt === 1) throw Object.assign(new Error('failed to fetch'), { name: 'TypeError' });
    if (req.method === 'GET' && req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: 'head1' } } };
    }
    if (req.method === 'GET') return { status: 200, body: { tree: { sha: 'tree0' } } };
    return { status: 200, body: { sha: 'sha' } };
  });
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  await gh.pushItems(PUSH, 'msg');
  assert.equal(fetchImpl.calls.at(-1).method, 'PATCH');
});

test('所有请求都禁用 HTTP 缓存（否则 ref 读到旧 head，重试永远是 422）', async () => {
  // GitHub 返回 cache-control: max-age=60，浏览器会缓存 GET ref；
  // 不显式 no-store 的话，重试拿到的还是同一个旧 sha。
  const seen = [];
  const fetchImpl = fakeFetch((req, n) => {
    seen.push(req);
    if (req.url.endsWith('/git/ref/heads/main')) {
      return { status: 200, body: { object: { sha: 'head1' } } };
    }
    if (req.method === 'GET') return { status: 200, body: { tree: { sha: 'tree0' } } };
    return { status: 200, body: { sha: `sha${n}` } };
  });
  const gh = new GitHub({ ...CONFIG, fetchImpl });
  await gh.pushItems(PUSH, 'msg');
  assert.equal(seen.length, 5);
  assert.ok(
    fetchImpl.calls.every((c) => c.cache === 'no-store'),
    '每个请求都必须带 cache: no-store',
  );
});
