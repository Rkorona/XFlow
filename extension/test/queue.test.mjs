import { test } from 'node:test';
import assert from 'node:assert/strict';

/**
 * 队列的行为守门。
 *
 * 这几条都是为了"收藏这个动作绝不能丢"（ADR D2 / queue.js 的设计前提）：
 *  - flush 期间新收藏的条目不能被一轮 `writePending([])` 顺手清掉
 *  - 推给 alarm 的那一轮可能不含刚入队的条目，保存路径要能补推
 *  - 失败原因要留在本地，用户下次进选项页能直接看到
 */

// ---- 假浏览器 API：必须在 import queue.js 之前装好（api.js 在模块加载时取全局）
const storage = new Map();
globalThis.chrome = {
  storage: {
    local: {
      async get(key) {
        return storage.has(key) ? { [key]: storage.get(key) } : {};
      },
      async set(obj) {
        for (const [k, v] of Object.entries(obj)) storage.set(k, v);
      },
      async remove(key) {
        storage.delete(key);
      },
    },
  },
  action: {
    async setBadgeText() {},
    async setBadgeBackgroundColor() {},
  },
};

let fetchImpl = async () => {
  throw new Error('fetch 没有打桩');
};
globalThis.fetch = (...args) => fetchImpl(...args);

const queue = await import('../src/queue.js');

const CONFIG = { owner: 'o', repo: 'r', branch: 'main', device: 'test', token: 't' };

const respond = (status, body) => ({
  ok: status >= 200 && status < 300,
  status,
  text: async () => (body === undefined ? '' : JSON.stringify(body)),
});

/** 够用的假 GitHub：contents 读 + 一轮 push（ref/commit/trees/commits/ref）。 */
function fakeServer() {
  const files = new Map();
  const pushed = [];
  const handler = async (url, init = {}) => {
    const method = init.method ?? 'GET';
    const u = String(url);
    const res = respond;

    if (u.includes('/contents/')) {
      const path = decodeURIComponent(u.split('/contents/')[1].split('?')[0]);
      const content = files.get(path);
      if (content === undefined) return res(404, { message: 'Not Found' });
      return res(200, { content: Buffer.from(content, 'utf8').toString('base64') });
    }
    if (method === 'GET' && u.endsWith('/git/ref/heads/main')) {
      return res(200, { object: { sha: 'head1' } });
    }
    if (method === 'GET' && u.includes('/git/commits/')) return res(200, { tree: { sha: 'tree0' } });
    if (method === 'POST' && u.endsWith('/git/trees')) {
      const body = JSON.parse(init.body);
      for (const entry of body.tree) {
        pushed.push(entry.path);
        files.set(entry.path, entry.content);
      }
      return res(200, { sha: `tree${pushed.length}` });
    }
    if (method === 'POST' && u.endsWith('/git/commits')) return res(200, { sha: 'commit1' });
    if (method === 'PATCH' && u.includes('/git/refs/heads/')) return res(200, {});
    return res(500, { message: `unexpected ${method} ${u}` });
  };
  return { files, pushed, handler };
}

async function reset() {
  storage.clear();
  await queue.saveConfig(CONFIG);
}

const item = (id, stamp) => ({ id, updated_at: stamp, canonical_url: `https://e.com/${id}` });

/** 让某一次 contents 读取卡住，用来制造"flush 正在进行时又入队一条"。 */
function gatedServer() {
  const server = fakeServer();
  let release;
  const gate = new Promise((resolve) => {
    release = resolve;
  });
  let held = false;
  return {
    server,
    release: () => release(),
    handler: (url, init) => {
      if (!held && String(url).includes('/contents/')) {
        held = true;
        return gate.then(() => server.handler(url, init));
      }
      return server.handler(url, init);
    },
  };
}

test('flush 期间新入队的条目不会被清掉', async () => {
  await reset();
  const { server, handler, release } = gatedServer();
  fetchImpl = handler;

  await queue.enqueue(item('aaa', 'T1'));
  const flushing = queue.flush();

  // flush 已经读到 pending=[aaa]，这时又收藏了一条
  await queue.enqueue(item('bbb', 'T2'));
  release();
  const result = await flushing;

  assert.equal(result.pushed, 1);
  assert.deepEqual(
    (await queue.readPending()).map((p) => p.id),
    ['bbb'],
    '新收藏的 bbb 必须还在队列里',
  );
  assert.deepEqual(server.pushed, ['items/aa/aaa.json']);
});

test('flushUntilGone 会补推被共享到旧批次、因而漏掉的条目', async () => {
  await reset();
  const { server, handler, release } = gatedServer();
  fetchImpl = handler;

  await queue.enqueue(item('aaa', 'T1'));
  const alarmFlush = queue.flush(); // 模拟 alarm 那一轮，先读到 [aaa]
  await queue.enqueue(item('bbb', 'T2'));

  const saving = queue.flushUntilGone(item('bbb', 'T2'));
  release();
  await alarmFlush;
  await saving;

  assert.deepEqual(server.pushed.sort(), ['items/aa/aaa.json', 'items/bb/bbb.json']);
  assert.deepEqual(await queue.readPending(), []);
});

test('推送失败会记下原因，成功后清掉', async () => {
  await reset();
  await queue.enqueue(item('ccc', 'T3'));

  fetchImpl = async () => respond(403, { message: 'You have exceeded a secondary rate limit.' });
  await assert.rejects(() => queue.flush());

  const lastError = await queue.getLastError();
  assert.equal(lastError?.status, 403);
  assert.match(lastError.message, /rate limit/);
  assert.equal((await queue.readPending()).length, 1, '失败的条目必须留在队列里');

  fetchImpl = fakeServer().handler;
  await queue.flush();
  assert.equal(await queue.getLastError(), null);
  assert.deepEqual(await queue.readPending(), []);
});

test('未配置仓库时不清队列，也不报错', async () => {
  storage.clear();
  await queue.enqueue(item('ddd', 'T4'));
  const result = await queue.flush();
  assert.equal(result.reason, '未配置仓库');
  assert.deepEqual(
    (await queue.readPending()).map((p) => p.id),
    ['ddd'],
  );
});
