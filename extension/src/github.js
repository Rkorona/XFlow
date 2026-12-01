/**
 * GitHub REST 客户端，只实现 ADR 0002 / D5 需要的端点。
 *
 * 不引第三方 SDK：这里只需要 7 个调用，而且要精确控制
 * "一次推送 = 1 个 commit = 3 个内容创建请求"。
 */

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

    const res = await this.fetch(url, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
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

  /** 读一条已存在的条目；不存在返回 null（**不要**把它当成错误）。 */
  async readItem(path) {
    try {
      const json = await this.request(
        `${this.repoUrl}/contents/${path}?ref=${encodeURIComponent(this.branch)}`,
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
   */
  async pushItems(entries, message) {
    if (!entries.length) return { commit: null, count: 0 };
    const files = entries.map(({ path, item }) => ({
      path,
      content: JSON.stringify(item, null, 2),
    }));

    let attempt = 0;
    for (;;) {
      try {
        const head = await this.headSha();
        const baseTree = head ? await this.treeOf(head) : null;
        const tree = await this.createTree(baseTree, files);
        const commit = await this.createCommit(message, tree, head ? [head] : []);
        if (head) await this.updateRef(commit);
        else await this.createRef(commit);
        return { commit, count: files.length };
      } catch (e) {
        // 另一台设备在这期间推过 → ref 非快进，重读 head 再试
        if (!(e instanceof GitHubError) || !e.isConflict || ++attempt >= 5) throw e;
        await sleep(300 * 2 ** attempt);
      }
    }
  }

  // ---------------------------------------------------------------- 内部

  /** 空仓库没有 ref，GitHub 返回 409 —— 那是"还没有任何 commit"，不是错误。 */
  async headSha() {
    try {
      const json = await this.request(`${this.repoUrl}/git/ref/heads/${this.branch}`);
      return json.object.sha;
    } catch (e) {
      if (e instanceof GitHubError && e.status === 409) return null;
      if (e instanceof GitHubError && e.status === 404) return null;
      throw e;
    }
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

  async createRef(commitSha) {
    await this.request(`${this.repoUrl}/git/refs`, {
      method: 'POST',
      body: { ref: `refs/heads/${this.branch}`, sha: commitSha },
    });
  }
}
