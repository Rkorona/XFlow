#!/usr/bin/env python3
"""生成 docs/spec/canonicalize-v1.{json,tsv}。

这是 ADR 0002 里 canonicalize v1 的参考实现。它同时产出：
  - .json  给人和扩展端看（带说明）
  - .tsv   给各端单测读（无转义烦恼）

⚠️ 规则一旦发布就冻结。要改规则 → id_algo 递增，并写迁移。
"""
import hashlib
import json
import re
from pathlib import Path
from urllib.parse import unquote, urlunsplit

TRACKING_EXACT = {
    "fbclid", "gclid", "msclkid", "yclid", "mc_cid", "mc_eid", "igshid",
    "spm", "from", "share_source", "ref", "ref_src", "__twitter_impression",
}
UNRESERVED = set("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
_HEX2 = re.compile(r"[0-9A-Fa-f]{2}")
_SCHEME_AUTHORITY = re.compile(r"^([A-Za-z][A-Za-z0-9+.\-]*)://")


def decode_unreserved(s: str) -> str:
    out, i = [], 0
    while i < len(s):
        if s[i] == "%" and _HEX2.fullmatch(s[i + 1:i + 3]):
            c = chr(int(s[i + 1:i + 3], 16))
            out.append(c if c in UNRESERVED else s[i:i + 3].upper())
            i += 3
        else:
            out.append(s[i])
            i += 1
    return "".join(out)


def is_tracking(key: str) -> bool:
    k = key.lower()
    return k.startswith("utm_") or k in TRACKING_EXACT


def canonicalize(url: str) -> str:
    url = url.strip()
    m = _SCHEME_AUTHORITY.match(url)
    if not m:
        raise ValueError(f"not an absolute url: {url!r}")
    scheme = m.group(1).lower()
    rest = url[m.end():]

    # 切开 authority / path / query / fragment
    for sep in "/?#":
        if sep in rest:
            i = rest.index(sep)
            authority, rest = rest[:i], rest[i:]
            break
    else:
        authority, rest = rest, ""

    fragment_at = rest.find("#")
    if fragment_at >= 0:
        rest = rest[:fragment_at]          # 规则 2：丢 fragment
    query_at = rest.find("?")
    if query_at >= 0:
        path, raw_query = rest[:query_at], rest[query_at + 1:]
    else:
        path, raw_query = rest, ""

    # 规则 1：host 小写 + IDNA
    userinfo, _, hostport = authority.rpartition("@")
    host, port = hostport, None
    if host.startswith("["):                        # IPv6
        close = host.find("]")
        if close >= 0 and host[close + 1:].startswith(":"):
            host, port = host[:close + 1], host[close + 2:]
    elif ":" in host:
        host, _, port = host.rpartition(":")
    if not host.isascii():
        host = host.encode("idna").decode("ascii")
    host = host.lower()

    # 规则 5：默认端口
    if (scheme, port) in (("http", "80"), ("https", "443")):
        port = None

    # 规则 6：空 path → "/"，非根 path 去尾斜杠
    path = decode_unreserved(path)                  # 规则 7
    if not path:
        path = "/"
    if len(path) > 1 and path.endswith("/"):
        path = path.rstrip("/") or "/"

    # 规则 3/4：去追踪参数、排序、去重、丢空 query
    pairs, seen = [], set()
    for part in raw_query.split("&"):
        if not part:
            continue
        key, eq, value = part.partition("=")
        key, value = decode_unreserved(key), decode_unreserved(value)
        if is_tracking(key):
            continue
        pair = (key, value, eq)
        if (key, value) in seen:
            continue
        seen.add((key, value))
        pairs.append(pair)
    pairs.sort(key=lambda p: (p[0], p[1]))
    query = "&".join(f"{k}{eq}{v}" for k, v, eq in pairs)

    netloc = (f"{userinfo}@" if userinfo else "") + host + (f":{port}" if port else "")
    return urlunsplit((scheme, netloc, path, query, ""))


def entry(url: str) -> dict:
    c = canonicalize(url)
    return {"input": url, "canonical": c, "id": hashlib.sha256(c.encode()).hexdigest()[:12]}


CASES = [
    "https://example.com/post?utm_source=x#frag",
    "HTTPS://EXAMPLE.COM/Path/",
    "https://example.com:443/a",
    "http://example.com:80/a",
    "https://example.com:8443/a",
    "https://example.com/a?b=2&a=1",
    "https://example.com/a?a=2&a=1",
    "https://example.com/a?b=1&b=1&c=3",
    "https://example.com/",
    "https://example.com",
    "https://example.com/a?fbclid=123&gclid=456",
    "https://example.com/a?ref=twitter&x=1",
    "https://example.com/a?utm_medium=x&utm_campaign=y&id=7",
    "https://example.com/%7Euser",
    "https://example.com/a%2Fb",
    "https://example.com/a#section",
    "https://example.com/a?",
    "https://example.com/a?b=&a=1",
    "https://sub.example.com/A/b/",
    "https://例子.com/a",
    "http://example.com/a",
    "https://example.com/Path",
    "https://example.com/path",
    "https://example.com/a?utm_source=x&b=2&a=1#top",
]


def main() -> None:
    out_dir = Path(__file__).resolve().parent.parent / "docs" / "spec"
    out_dir.mkdir(parents=True, exist_ok=True)
    entries = [entry(u) for u in CASES]

    doc = {
        "spec": "canonicalize",
        "version": 1,
        "id_algo": 1,
        "id_rule": "lowercase(hex(sha256(canonical_url)))[0:12]",
        "note": "所有客户端必须逐条通过；任何不一致都会导致同一 URL 被重复收藏。",
        "generated_by": "tools/gen_spec.py",
        "cases": entries,
    }
    (out_dir / "canonicalize-v1.json").write_text(
        json.dumps(doc, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )

    tsv = ["# input\tcanonical\tid\t(由 tools/gen_spec.py 生成，勿手改)"]
    tsv += [f"{e['input']}\t{e['canonical']}\t{e['id']}" for e in entries]
    (out_dir / "canonicalize-v1.tsv").write_text("\n".join(tsv) + "\n", encoding="utf-8")
    print(f"wrote {len(entries)} cases")


if __name__ == "__main__":
    main()
