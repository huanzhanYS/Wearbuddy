#!/usr/bin/env python3
"""收集仓库贡献者，生成 contributors.json。

数据来源（公开只读接口，带 token 免限速）：
  - PR 列表：所有提过 PR 的人，不管最后有没有合并；
  - commit 列表：直接推过代码的人；
  - 机器人账号（[bot] / github-actions / dependabot / renovate / web-flow）一律排除。

三个刻意的设计：
  1. 幂等：名单没变就不写文件，CI 才能用 git diff 判断要不要提交；
  2. 稳定排序：PR 数 ↓ → 提交数 ↓ → login ↑，否则每次跑出来顺序都在跳；
  3. 失败不覆盖：接口挂了就保持原文件，绝不能把名单清空。

用法：
    python scripts/collect_contributors.py \
        --repo huanzhanYS/Wearbuddy \
        --author-login nxym --author-name 柠檬昼 \
        --out contributors.json
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone

API = "https://api.github.com"

# 这些账号不是"人"，进名单没意义
BOT_LOGINS = {
    "github-actions",
    "github-actions[bot]",
    "dependabot",
    "dependabot[bot]",
    "renovate",
    "renovate[bot]",
    "web-flow",
    "codecov",
    "codecov[bot]",
}


def request(path: str, token: str | None) -> tuple[object | None, dict[str, str]]:
    """GET 一个 API，返回 (json, headers)；失败返回 (None, {})。"""
    url = path if path.startswith("http") else f"{API}{path}"
    req = urllib.request.Request(url, headers={"Accept": "application/vnd.github+json"})
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    req.add_header("User-Agent", "wearbuddy-contributors")
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
            return json.loads(resp.read().decode("utf-8")), dict(resp.headers)
    except (urllib.error.URLError, urllib.error.HTTPError, json.JSONDecodeError) as e:
        print(f"  ! {path} -> {e}", file=sys.stderr)
        return None, {}


def paginate(path: str, token: str | None, pages: int) -> list[dict]:
    """按页拉取，遇到空页提前停（仓库小的时候只发一次请求）。"""
    out: list[dict] = []
    for page in range(1, pages + 1):
        sep = "&" if "?" in path else "?"
        data, _ = request(f"{path}{sep}per_page=100&page={page}", token)
        if not isinstance(data, list) or not data:
            break
        out.extend(data)
        if len(data) < 100:
            break
    return out


def is_bot(login: str) -> bool:
    return not login or login.endswith("[bot]") or login.lower() in BOT_LOGINS


def collect(repo: str, token: str | None) -> dict | None:
    """返回不含 updated 的名单主体；任一接口完全失败时返回 None。"""
    pulls = paginate(f"/repos/{repo}/pulls?state=all", token, pages=10)
    commits = paginate(f"/repos/{repo}/commits", token, pages=5)

    if not pulls and not commits:
        # 两个列表都空：可能是仓库真的没人，也可能 token 失效/网络断了。
        # 探一下仓库本身，读不到就别写空名单覆盖原有数据。
        probe, _ = request(f"/repos/{repo}", token)
        if not isinstance(probe, dict):
            return None

    people: dict[str, dict] = {}

    def touch(login: str, **extra) -> None:
        if is_bot(login):
            return
        entry = people.setdefault(
            login,
            {
                "login": login,
                "name": "",
                "url": f"https://github.com/{login}",
                "avatar": "",
                "prs": 0,
                "commits": 0,
            },
        )
        for key, value in extra.items():
            if value and not entry.get(key):
                entry[key] = value

    for pr in pulls:
        user = pr.get("user") or {}
        login = user.get("login") or ""
        if is_bot(login):
            continue
        touch(login, avatar=user.get("avatar_url", ""), url=user.get("html_url", ""))
        people[login]["prs"] += 1

    for commit in commits:
        author = commit.get("author") or {}
        login = author.get("login") or ""
        if is_bot(login):
            continue
        touch(login, avatar=author.get("avatar_url", ""), url=author.get("html_url", ""))

    # 提交数单独按登录名统计（commit.author.login 为空时是本地提交，没有账号可归属）
    for commit in commits:
        login = ((commit.get("author") or {}).get("login")) or ""
        if login and login in people:
            people[login]["commits"] += 1

    return people


def fill_names(people: dict[str, dict], token: str | None) -> None:
    """补上 GitHub 昵称；没填昵称的人就用 login 显示。失败不影响名单。"""
    for login, entry in people.items():
        if entry["name"]:
            continue
        user, _ = request(f"/users/{login}", token)
        if isinstance(user, dict):
            entry["name"] = (user.get("name") or "").strip()
            entry["avatar"] = entry["avatar"] or user.get("avatar_url", "")


def build(repo: str, token: str | None, author_login: str, author_name: str) -> dict | None:
    people = collect(repo, token)
    if people is None:
        return None

    author_login = author_login.strip()
    author = people.pop(author_login, None)
    if author is None:
        author = {
            "login": author_login,
            "name": "",
            "url": f"https://github.com/{author_login}" if author_login else "",
            "avatar": "",
            "prs": 0,
            "commits": 0,
        }
    if author_name:
        author["name"] = author_name

    fill_names(people, token)

    contributors = sorted(
        people.values(),
        key=lambda p: (-p["prs"], -p["commits"], p["login"].lower()),
    )
    for person in contributors:
        if not person["name"]:
            person["name"] = person["login"]

    return {"version": 1, "author": author, "contributors": contributors}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "huanzhanYS/Wearbuddy"))
    parser.add_argument("--token", default=os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN"))
    parser.add_argument("--out", default="contributors.json")
    parser.add_argument("--author-login", default="nxym")
    parser.add_argument("--author-name", default="柠檬昼")
    args = parser.parse_args()

    body = build(args.repo, args.token, args.author_login, args.author_name)
    if body is None:
        print("拉取失败，保持原文件不动", file=sys.stderr)
        return 1

    old = None
    if os.path.exists(args.out):
        try:
            with open(args.out, encoding="utf-8") as f:
                old = json.load(f)
        except (OSError, json.JSONDecodeError):
            old = None

    # 名单没变就沿用旧的时间戳，文件保持字节一致，CI 不会产生空提交
    if isinstance(old, dict) and old.get("author") == body["author"] and old.get("contributors") == body["contributors"]:
        print(f"名单未变化：{len(body['contributors'])} 位贡献者")
        return 0

    body["updated"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    payload = {"version": 1, "updated": body["updated"], "author": body["author"], "contributors": body["contributors"]}
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(f"已写入 {args.out}：作者 {payload['author']['login']}，贡献者 {len(payload['contributors'])} 位")
    return 0


if __name__ == "__main__":
    sys.exit(main())
