#!/usr/bin/env node
/**
 * 把 extension/ 打包成两个可直接"加载已解压扩展"的目录：
 *
 *   dist/chrome/    manifest.chrome.json  →  manifest.json
 *   dist/firefox/   manifest.firefox.json →  manifest.json
 *
 * 不引 bundler：扩展本身就是原生 ES module，浏览器直接跑。
 * 唯一要处理的是 manifest 差异（Chrome 用 service_worker，Firefox 用 event page）
 * 和把测试目录从产物里剔掉。
 */
import { cp, mkdir, readdir, rm } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('..', import.meta.url));
const src = `${root}/extension`;
const dist = `${root}/dist`;

const TARGETS = [
  { name: 'chrome', manifest: 'manifest.chrome.json' },
  { name: 'firefox', manifest: 'manifest.firefox.json' },
];

const EXCLUDE = new Set(['manifest.chrome.json', 'manifest.firefox.json', 'test', 'package.json']);

await rm(dist, { recursive: true, force: true });

for (const target of TARGETS) {
  const out = `${dist}/${target.name}`;
  await mkdir(out, { recursive: true });
  await cp(src, out, {
    recursive: true,
    filter: (path) => {
      const rel = path.slice(src.length).replace(/^\/+/, '');
      const top = rel.split('/')[0];
      return !EXCLUDE.has(top);
    },
  });
  await cp(`${src}/${target.manifest}`, `${out}/manifest.json`);
  const files = await readdir(out, { recursive: true });
  console.log(`dist/${target.name}: ${files.length} files`);
}
