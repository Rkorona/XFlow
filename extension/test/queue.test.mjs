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
  // `started` 在 flush 已经卡在那次读上时 resolve：测试靠它确定"快照已拍完"，不靠计时。
  let signalStarted;
  const started = new Promise((resolve) => {
    signalStarted = resolve;
  });
  let held = false;
  return {
    server,
    started,
    release: () => release(),
    handler: (url, init) => {
      if (!held && String(url).includes('/contents/')) {
        held = true;
        signalStarted();
        return gate.then(() => server.handler(url, init));
      }
      return server.handler(url, init);
    },
  };
}

test('flush 期间新入队的条目不会被清掉', async () => {
  await reset();
  const { server, handler, release, started } = gatedServer();
  fetchImpl = handler;

  await queue.enqueue(item('aaa', 'T1'));
  const flushing = queue.flush();

  // 等 flush 真的拍完快照（pending=[aaa]）并卡在第一次读远端
  await started;
  // 这时又收藏了一条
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
  const { server, handler, release, started } = gatedServer();
  fetchImpl = handler;

  await queue.enqueue(item('aaa', 'T1'));
  const alarmFlush = queue.flush(); // 模拟 alarm 那一轮，先读到 [aaa]
  await started;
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

// ---- 并发：入队丢条目与两次提交 ----------------------------------------------------

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/**
 * 把 `pending` 的第一次读取打成"读到旧值先不返回"，制造经典丢更新：
 * A 读到 [] → B 读到 [] → B 写 [b] → A 写 [a]，b 就没了。没锁时这条必挂。
 */
function gatedFirstPendingRead() {
  const local = globalThis.chrome.storage.local;
  const original = local.get.bind(local);
  let release;
  const gate = new Promise((resolve) => {
    release = resolve;
  });
  let first = true;
  local.get = async (key) => {
    const value = await original(key);
    if (key === 'pending' && first) {
      first = false;
      await gate; // 拿着旧快照不返回
    }
    return value;
  };
  return { release: () => release(), restore: () => { local.get = original; } };
}

test('同一时刻两次入队不会互相覆盖（不丢条目）', async () => {
  await reset();
  const gated = gatedFirstPendingRead();
  try {
    const first = queue.enqueue(item('aaa', 'T1'));
    await sleep(10); // 让第二个 enqueue 有机会去读 storage
    const second = queue.enqueue(item('bbb', 'T2'));
    await sleep(10);

    gated.release();
    await Promise.all([first, second]);

    assert.deepEqual(
      (await queue.readPending()).map((p) => p.id).sort(),
      ['aaa', 'bbb'],
      '两条都必须留在队列里',
    );
  } finally {
    gated.restore();
  }
});

test('两个上下文同时 flush 只产生一个 commit', async () => {
  await reset();
  // 另一个"扩展上下文"：同一个进程里的第二份 queue 模块实例，共享 storage/fetch
  const otherContext = await import('../src/queue.js?context=2');
  const { server, handler, release, started } = gatedServer();
  fetchImpl = handler;

  try {
    await queue.enqueue(item('aaa', 'T1'));
    const first = queue.flush();
    await started; // 第一个上下文已经在推了

    const second = await otherContext.flush();
    assert.equal(second.pushed, 0);
    assert.match(second.reason ?? '', /另一个上下文正在推送/, '抢不到推送轮次锁就让路，不要重复提交');

    release();
    const result = await first;
    assert.equal(result.pushed, 1);
    assert.deepEqual(server.pushed, ['items/aa/aaa.json'], '同一批文件只能被提交一次');
  } finally {
    release?.();
  }
});

test('没有 navigator.locks 时退化成同上下文串行', async (t) => {
  const proto = Object.getPrototypeOf(globalThis.navigator ?? {});
  const descriptor = Object.getOwnPropertyDescriptor(proto, 'locks');
  if (!descriptor) return t.skip('该运行时没有 navigator.locks，本身就走在退化路径上');

  // 临时拿掉 Web Locks，模拟旧浏览器；退化后同一上下文里仍然不能并发读改写
  Object.defineProperty(proto, 'locks', { value: undefined, configurable: true, writable: true });
  try {
    await reset();
    const gated = gatedFirstPendingRead();
    try {
      const first = queue.enqueue(item('eee', 'T5'));
      await sleep(10);
      const second = queue.enqueue(item('fff', 'T6'));
      await sleep(10);
      gated.release();
      await Promise.all([first, second]);

      assert.deepEqual(
        (await queue.readPending()).map((p) => p.id).sort(),
        ['eee', 'fff'],
      );
    } finally {
      gated.restore();
    }
  } finally {
    Object.defineProperty(proto, 'locks', descriptor);
  }
});
