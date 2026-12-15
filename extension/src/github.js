/**
 * GitHub REST 客户端，只实现 ADR 0002 / D5 需要的端点。
 *
 * 不引第三方 SDK：这里只需要 7 个调用，而且要精确控制
 * "一次推送 = 1 个 commit = 3 个内容创建请求"。
 */

const REQUEST_TIMEOUT_MS = 20_000;
const MAX_ATTEMPTS = 5;

/** 网络层失败（断网 / service worker 被挂起 / 超时）：一律按瞬时错误重试。 */
export class NetworkError extends Error {
  constructor(message, cause) {
    super(message);
    this.name = 'NetworkError';
    this.cause = cause;
  }

  get isTransient() {
    return true;
  }

  get isConflict() {
    return false;
  }

  get isAuth() {
    return false;
  }
}

export class GitHubError extends Error {
  constructor(status, message, body) {
    super(message);
    this.name = 'GitHubError';
    this.status = status;
    this.body = body;
  }

  get isConflict() {
    return this.status === 409 || this.status === 422;
  }

  get isAuth() {
    return this.status === 401 || this.status === 403;
  }

  /**
   * 值得重试的瞬时错误。
   *
   * 除了 5xx，重点是 **403 的二级限流**（body 里带 "rate limit"）和 429：
   * GitHub 对"内容创建"类请求比普通请求苛刻得多，手机端 + 扩展同时推时很容易擦到边，
   * 这类错误等几秒重试就能过，不该直接判失败。
   */
  get isTransient() {
    if (this.status === 408 || this.status === 429) return true;
    if (this.status >= 500) return true;
    if (this.status === 403) return /rate limit|abuse/i.test(this.body ?? '');
    return false;
  }
}

const HINTS = {
  401: 'PAT 无效或已过期',
  403: '无权限或触发限流（检查 PAT 的 Contents 权限）',
  404: '仓库不存在或 PAT 无权访问',
  409: '云端已被其它设备推进，需要重试',
  422: '非快进推送，需要重试',
  429: '触发限流，稍后再试',
};

function describe(status, text) {
  const hint = HINTS[status] ?? `GitHub API ${status}`;
  try {
    const message = JSON.parse(text)?.message;
    return message ? `${hint}: ${message}` : hint;
  } catch {
    return hint;
  }
}

function decodeBase64Utf8(b64) {
  const binary = atob(String(b64).replace(/\s+/g, ''));
  return new TextDecoder().decode(Uint8Array.from(binary, (c) => c.charCodeAt(0)));
}

function encodeBase64Utf8(text) {
  const bytes = new TextEncoder().encode(String(text));
  let binary = '';
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary);
}

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export class GitHub {
  constructor({ owner, repo, branch = 'main', token, apiBase = 'https://api.github.com', fetchImpl } = {}) {
    this.owner = owner;
    this.repo = repo;
    this.branch = branch || 'main';
    this.token = token;
    this.apiBase = String(apiBase).replace(/\/+$/, '');
    this.fetch = fetchImpl ?? ((...args) => globalThis.fetch(...args));
  }

  get repoUrl() {
    return `${this.apiBase}/repos/${this.owner}/${this.repo}`;
  }

  async request(url, { method = 'GET', body } = {}) {
    const headers = {
      Authorization: `Bearer ${this.token}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
    };
    if (body !== undefined) headers['Content-Type'] = 'application/json';

    const controller = typeof AbortController === 'function' ? new AbortController() : null;
    const timer = controller ? setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS) : null;
    let res;
    try {
      res = await this.fetch(url, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        // GitHub 的响应带 `cache-control: public, max-age=60`，浏览器的 fetch 会照办。
        // 读 head ref 拿到旧 sha 时，PATCH 永远是非快进（422），而且重试读的还是同一份缓存
        // —— 表现为"推送失败，过一分钟再点又成功"。必须显式绕过 HTTP 缓存。
        cache: 'no-store',
        signal: controller?.signal,
      });
    } catch (e) {
      // 断网、SW 被回收、以及卡住的请求（超时）都归成瞬时错误，交给上层重试。
      const reason = e?.name === 'AbortError' ? `请求超时（${REQUEST_TIMEOUT_MS}ms）` : e?.message ?? e;
      throw new NetworkError(`网络错误：${reason}`, e);
    } finally {
      if (timer) clearTimeout(timer);
    }
    const text = await res.text();
    if (!res.ok) throw new GitHubError(res.status, describe(res.status, text), text);
    return text ? JSON.parse(text) : null;
  }

  async testConnection() {
    const repo = await this.request(this.repoUrl);
    return {
      fullName: repo.full_name,
      private: !!repo.private,
      defaultBranch: repo.default_branch,
    };
  }

  /**
   * 读远端内容时实际可用的分支：配置的分支还没建时，仓库历史可能在默认分支上，
   * 读条目必须去默认分支读，否则会把“还没建分支”误判成“条目不存在”，
   * 推送时用未合并的新条目覆盖默认分支上已有的标签/状态。
   */
  async resolveExistingBranch() {
    if (await this.headSha(this.branch)) return this.branch;
    try {
      const repo = await this.request(this.repoUrl);
      const defaultBranch = repo?.default_branch || 'main';
      if (defaultBranch !== this.branch && (await this.headSha(defaultBranch))) {
        return defaultBranch;
      }
    } catch {
      // 读仓库信息失败就回落到配置分支（后续推送会给出真实错误）
    }
    return this.branch;
  }

  /** 读一条已存在的条目；不存在返回 null（**不要**把它当成错误）。 */
  async readItem(path, ref = this.branch) {
    try {
      const json = await this.request(
        `${this.repoUrl}/contents/${path}?ref=${encodeURIComponent(ref)}`,
      );
      return JSON.parse(decodeBase64Utf8(json.content));
    } catch (e) {
      if (e instanceof GitHubError && e.status === 404) return null;
      throw e;
    }
  }

  /**
   * `entries: [{ path, item }]`。所有文件合并进**一个** commit ——
   * 这是 ADR D7 的红线：逐条提交会在 17 分钟内打满 500 次/小时的内容创建限额。
   *
   * `refresh` 在冲突（409/422 非快进）时被调用：上层要重新读远端并合并，
   * 返回最新的一批待推条目；没传的话就沿用旧内容重试。
   */
  async pushItems(entries, message, { refresh } = {}) {
    if (!entries.length) return { commit: null, count: 0 };
    let current = entries;

    let attempt = 0;
    for (;;) {
      try {
        if (!current.length) return { commit: null, count: 0 };
        const files = current.map(({ path, item }) => ({
          path,
          content: JSON.stringify(item, null, 2),
        }));
        const head = await this.ensureHead();
        const baseTree = await this.treeOf(head);
        const tree = await this.createTree(baseTree, files);
        const commit = await this.createCommit(message, tree, [head]);
        await this.updateRef(commit);
        return { commit, count: files.length };
      } catch (e) {
        // 两种可重试：另一台设备在这期间推过（409/422 非快进），或者瞬时错误（限流/5xx/断网）
        const conflict = Boolean(e?.isConflict);
        const retryable = conflict || e?.isTransient;
        if (!retryable || ++attempt >= MAX_ATTEMPTS) throw e;
        // 冲突：远端变了，必须基于最新远端重新合并，不能用旧快照覆盖别人的改动。
        if (conflict && typeof refresh === 'function') {
          current = await refresh();
          if (!current.length) return { commit: null, count: 0 };
        }
        await sleep(300 * 2 ** attempt);
      }
    }
  }

  // ---------------------------------------------------------------- 内部

  /** 空仓库没有 ref，GitHub 返回 409 —— 那是"还没有任何 commit"，不是错误。 */
  async headSha(branch = this.branch) {
    try {
      const json = await this.request(`${this.repoUrl}/git/ref/heads/${branch}`);
      return json.object.sha;
    } catch (e) {
      if (e instanceof GitHubError && e.status === 409) return null;
      if (e instanceof GitHubError && e.status === 404) return null;
      throw e;
    }
  }

  /**
   * 拿到可用的 head：正常分支直接用；分支不存在但仓库有历史时从默认分支接出来；
   * 空仓库必须先用 Contents API 建首个 commit（Git Data API 对空仓库一律 409）。
   */
  async ensureHead() {
    const head = await this.headSha();
    if (head) return head;

    const repo = await this.request(this.repoUrl);
    const defaultBranch = repo?.default_branch || 'main';
    if (defaultBranch !== this.branch) {
      const defaultSha = await this.headSha(defaultBranch);
      if (defaultSha) {
        await this.createRef(defaultSha, this.branch);
        return defaultSha;
      }
    }

    const commit = await this.createInitialCommit(
      defaultBranch,
      'README.md',
      '# XFlow data\n\nThis repository is managed by XFlow.\n',
    );
    if (defaultBranch !== this.branch) await this.createRef(commit, this.branch);
    return commit;
  }

  async createInitialCommit(branch, path, content) {
    const json = await this.request(`${this.repoUrl}/contents/${path}`, {
      method: 'PUT',
      body: {
        message: 'xflow: initialize data repository',
        content: encodeBase64Utf8(content),
        branch,
      },
    });
    return json.commit.sha;
  }

  async treeOf(commitSha) {
    const json = await this.request(`${this.repoUrl}/git/commits/${commitSha}`);
    return json.tree.sha;
  }

  async createTree(baseTree, files) {
    const payload = {
      tree: files.map(({ path, content }) => ({
        path,
        mode: '100644',
        type: 'blob',
        content, // 内联内容，避免为每个文件单独 create blob
      })),
    };
    if (baseTree) payload.base_tree = baseTree;
    const json = await this.request(`${this.repoUrl}/git/trees`, { method: 'POST', body: payload });
    return json.sha;
  }

  async createCommit(message, treeSha, parents) {
    const json = await this.request(`${this.repoUrl}/git/commits`, {
      method: 'POST',
      body: { message, tree: treeSha, parents },
    });
    return json.sha;
  }

  async updateRef(commitSha) {
    await this.request(`${this.repoUrl}/git/refs/heads/${this.branch}`, {
      method: 'PATCH',
      // force:false 让非快进推送失败，从而走重试而不是覆盖别人的提交
      body: { sha: commitSha, force: false },
    });
  }

  async createRef(commitSha, branch = this.branch) {
    await this.request(`${this.repoUrl}/git/refs`, {
      method: 'POST',
      body: { ref: `refs/heads/${branch}`, sha: commitSha },
    });
  }
}
