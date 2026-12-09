#!/usr/bin/env python3
"""从 git 提交历史生成 app 内「关于」弹窗的更新日志(纯文本)。

单一来源 = git 提交历史本身,不另建手工维护的 release.md。
原因:noteplus 的 versionName 长期停在 1.1,仓库却已有 179 次提交 ——
版本号承载不了「历次变化」,提交历史才是真相。

产物 app/src/main/assets/changelog.txt 不进 git(每次构建重新生成)。
构建环境没有 .git 时不报错,退化成空日志(app 照常装)。
"""
import re
import subprocess
import sys
from collections import OrderedDict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DST = ROOT / "app" / "src" / "main" / "assets" / "changelog.txt"
SUMMARY = ROOT / "docs" / "feature-history.md"

# 只有这两类是对用户有意义的「变化」;其余(refactor/docs/chore/style/debug/
# cleanup/test)归成「杂项」,只报个数,不逐条列 —— 逐条列会把 179 条提交
# 变成一屏噪音,反而看不清真正加过什么功能。
KEEP_TYPES = ("feat", "fix")

# conventional commit: type(scope): subject
COMMIT_RE = re.compile(r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]*)\))?:\s*(?P<text>.+)$")


def read_commits() -> list[tuple[str, str, str]]:
    """返回 [(月份, 类型, 标题)],按提交时间倒序(新→旧)。"""
    out = subprocess.run(
        ["git", "log", "--no-merges", "--date=format:%Y-%m",
         "--pretty=format:%ad%x1f%s"],
        cwd=ROOT, capture_output=True, text=True,
    )
    if out.returncode != 0:
        return []
    rows = []
    for line in out.stdout.splitlines():
        if "\x1f" not in line:
            continue
        month, subject = line.split("\x1f", 1)
        m = COMMIT_RE.match(subject.strip())
        if m:
            rows.append((month, m.group("type").lower(), m.group("text").strip()))
        else:
            # 无前缀的提交(init / 折叠功能 / 完成听语音输入功能 …)当作 feat
            rows.append((month, "feat", subject.strip()))
    return rows


def build_text(rows: list[tuple[str, str, str]]) -> str:
    months: "OrderedDict[str, list[tuple[str, str]]]" = OrderedDict()
    other = 0
    for month, ctype, text in rows:
        if ctype not in KEEP_TYPES:
            other += 1
            continue
        months.setdefault(month, []).append((ctype, text))

    lines: list[str] = []
    for month, items in months.items():
        lines.append(f"{month}({len(items)} 项)")
        for ctype, text in items:
            lines.append(f"· {text}")
        lines.append("")

    if other:
        lines.append(f"(另有 {other} 次重构 / 文档 / 杂项提交未列出)")
    return "\n".join(lines).strip() + "\n"


def read_summary() -> str:
    """读手写摘要 docs/feature-history.md;缺失返回空串。"""
    if not SUMMARY.exists():
        return ""
    text = SUMMARY.read_text(encoding="utf-8").strip()
    # HTML 注释块是写给维护者看的,剥掉不进 app
    text = re.sub(r"<!--.*?-->", "", text, flags=re.DOTALL)
    # markdown 记号压掉,移动端 TextView 显示友好
    text = re.sub(r"^#+\s*", "", text, flags=re.MULTILINE)
    text = re.sub(r"\*\*(.+?)\*\*", r"\1", text)
    text = re.sub(r"^>\s?", "", text, flags=re.MULTILINE)
    text = re.sub(r"^[-*]\s+", "· ", text, flags=re.MULTILINE)
    # 压连续空行
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def main() -> None:
    rows = read_commits()
    summary = read_summary()

    if not rows:
        # 没有 git / 不是仓库 → 不让构建挂掉,写空日志(摘要仍然可用)
        DST.parent.mkdir(parents=True, exist_ok=True)
        DST.write_text(summary, encoding="utf-8")
        print("gen_changelog: 无提交历史,仅写摘要")
        return

    detailed = build_text(rows)

    # 两层结构:手写摘要(可读性)在前,git 逐条(完整性)在后
    parts = []
    if summary:
        parts.append(summary)
        parts.append("────────────────────\n")
    parts.append(detailed)

    text = "\n".join(parts)
    DST.parent.mkdir(parents=True, exist_ok=True)
    DST.write_text(text, encoding="utf-8")
    print(f"gen_changelog: {len(rows)} commits + 摘要 -> {len(text)} chars -> {DST}")


if __name__ == "__main__":
    main()
