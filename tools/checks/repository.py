# SPDX-FileCopyrightText: 2026 SmolBlackHole
#
# SPDX-License-Identifier: MPL-2.0

"""Validate repository text hygiene and the public Markdown link graph"""

from __future__ import annotations

import os
import re
import subprocess
from collections import deque
from pathlib import Path
from urllib.parse import unquote

ROOT = Path(__file__).resolve().parents[2]
TEXT_FILENAMES = frozenset(
    {
        ".editorconfig",
        ".gitattributes",
        ".gitignore",
        "LICENSE",
        "gradlew",
    }
)
TEXT_SUFFIXES = frozenset(
    {
        ".bat",
        ".gradle",
        ".java",
        ".json",
        ".md",
        ".properties",
        ".ps1",
        ".py",
        ".sh",
        ".txt",
        ".yml",
        ".yaml",
    }
)
MARKDOWN_LINK = re.compile(r"!?\[[^]]*]\(([^)]+)\)")
URL_SCHEME = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.-]*:")
TEMPLATE_TOKEN = re.compile(r"{{[a-z0-9_]+}}")


def _repository_files(root: Path) -> frozenset[Path]:
    result = subprocess.run(
        ("git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"),
        cwd=root,
        check=True,
        stdout=subprocess.PIPE,
    )
    paths = (Path(os.fsdecode(name)) for name in result.stdout.split(b"\0") if name)
    return frozenset(path for path in paths if (root / path).is_file())


def _text_files(files: frozenset[Path]) -> tuple[Path, ...]:
    return tuple(
        sorted(
            path
            for path in files
            if path.name in TEXT_FILENAMES or path.suffix.lower() in TEXT_SUFFIXES
        )
    )


def _markdown_targets(document: Path) -> tuple[str, ...]:
    targets: list[str] = []
    in_fence = False
    for line in document.read_text(encoding="utf-8").splitlines():
        if line.lstrip().startswith("```"):
            in_fence = not in_fence
        elif not in_fence:
            targets.extend(MARKDOWN_LINK.findall(line))
    if in_fence:
        raise ValueError(f"unclosed Markdown fence: {document}")
    return tuple(targets)


def _local_link_target(root: Path, source: Path, raw_target: str) -> Path | None:
    target = raw_target.strip()
    if target.startswith("<"):
        closing = target.find(">")
        if closing == -1:
            return None
        target = target[1:closing]
    else:
        target = target.partition(" ")[0]
    if not target or target.startswith("#") or URL_SCHEME.match(target):
        return None
    target = unquote(target.partition("#")[0])
    if not target:
        return None
    candidate = (root / source.parent / target).resolve()
    if candidate.is_dir():
        candidate /= "README.md"
    try:
        return candidate.relative_to(root.resolve())
    except ValueError:
        return Path("..") / candidate.name


def _check_markdown_graph(root: Path, files: frozenset[Path]) -> list[str]:
    pages = tuple(sorted(path for path in files if path.suffix.lower() == ".md"))
    edges: dict[Path, set[Path]] = {page: set() for page in pages}
    errors: list[str] = []

    for source in pages:
        try:
            targets = _markdown_targets(root / source)
        except ValueError as error:
            errors.append(f"invalid Markdown: {source}: {error}")
            continue
        for raw_target in targets:
            target = _local_link_target(root, source, raw_target)
            if target is None:
                continue
            if target not in files:
                errors.append(f"broken Markdown link: {source} -> {raw_target}")
            elif target in edges:
                edges[source].add(target)

    root_document = Path("README.md")
    if root_document not in edges:
        errors.append("missing documentation root: README.md")
        return errors

    reachable = {root_document}
    queue = deque((root_document,))
    while queue:
        source = queue.popleft()
        for target in edges[source]:
            if target not in reachable:
                reachable.add(target)
                queue.append(target)
    for page in sorted(edges.keys() - reachable):
        errors.append(f"unreachable Markdown page: {page}")
    return errors


def _check_text_files(root: Path, files: frozenset[Path]) -> list[str]:
    errors: list[str] = []
    for relative in _text_files(files):
        contents = (root / relative).read_bytes()
        if contents and not contents.endswith(b"\n"):
            errors.append(f"missing final newline: {relative}")
        try:
            text = contents.decode("utf-8")
        except UnicodeDecodeError:
            errors.append(f"not UTF-8: {relative}")
            continue
        if TEMPLATE_TOKEN.search(text):
            errors.append(f"unresolved template token: {relative}")
    return errors


def _check_git_diff(root: Path) -> list[str]:
    errors: list[str] = []
    for extra in ((), ("--cached",)):
        command = ("git", "diff", "--check", *extra)
        completed = subprocess.run(
            command, cwd=root, check=False, capture_output=True, text=True
        )
        if completed.returncode:
            details = (completed.stdout + completed.stderr).strip()
            errors.append(f"{' '.join(command)} failed: {details}")
    return errors


def repository_errors(root: Path) -> tuple[str, ...]:
    """Return all deterministic repository validation failures"""
    resolved = root.resolve()
    files = _repository_files(resolved)
    return tuple(
        [
            *_check_text_files(resolved, files),
            *_check_markdown_graph(resolved, files),
            *_check_git_diff(resolved),
        ]
    )


def run_repository_checks(root: Path) -> None:
    """Print a compact result and exit on validation failures"""
    errors = repository_errors(root)
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        raise SystemExit(1)
    print("Repository checks passed")


if __name__ == "__main__":
    run_repository_checks(ROOT)
