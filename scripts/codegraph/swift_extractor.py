"""SwiftPM Apple host public symbol extractor."""

from __future__ import annotations

import os
from pathlib import Path
import re

from .model import (
    EXCLUDED_DIRS,
    REPO_ROOT,
    SwiftSymbol,
    is_excluded_path,
    is_ident,
    rel_posix,
    skip_balanced,
    tokenize_with_lines,
)


SWIFT_MODIFIERS = frozenset({
    "public", "open", "internal", "fileprivate", "private",
    "final", "static", "nonisolated", "mutating", "nonmutating",
    "override", "convenience", "required", "indirect", "lazy",
    "weak", "unowned", "dynamic", "prefix", "postfix", "infix",
    "distributed", "consuming", "borrowing",
})

SWIFT_TOKEN_RE = re.compile(r"`[^`\n]+`|[A-Za-z_][A-Za-z0-9_]*|[{}()\[\]<>\.,:;=!?@]")


def strip_swift_comments_and_strings(text: str) -> str:
    """Replace Swift comments and string literals with spaces while preserving line numbers."""
    out: list[str] = []
    i = 0
    n = len(text)

    def skip_block_comment(pos: int) -> int:
        depth = 1
        out.append("  ")
        pos += 2
        while pos < n and depth > 0:
            c = text[pos]
            c2 = text[pos + 1] if pos + 1 < n else ""
            if c == "/" and c2 == "*":
                depth += 1
                out.append("  ")
                pos += 2
            elif c == "*" and c2 == "/":
                depth -= 1
                out.append("  ")
                pos += 2
            else:
                out.append("\n" if c == "\n" else " ")
                pos += 1
        return pos

    def skip_multiline_string(pos: int) -> int:
        out.append("   ")
        pos += 3
        while pos < n:
            if text[pos : pos + 3] == '"""':
                out.append("   ")
                pos += 3
                break
            if text[pos] == "\\" and pos + 1 < n:
                out.append(" ")
                pos += 1
                out.append("\n" if text[pos] == "\n" else " ")
                pos += 1
            else:
                out.append("\n" if text[pos] == "\n" else " ")
                pos += 1
        return pos

    def skip_quoted_string(pos: int) -> int:
        out.append(" ")
        pos += 1
        while pos < n:
            c = text[pos]
            if c == "\\" and pos + 1 < n and text[pos + 1] == "(":
                out.append("  ")
                pos += 2
                interp_depth = 1
                while pos < n and interp_depth > 0:
                    tc = text[pos]
                    if tc == '"':
                        pos = skip_quoted_string(pos)
                    elif tc == "(":
                        interp_depth += 1
                        out.append(" ")
                        pos += 1
                    elif tc == ")":
                        interp_depth -= 1
                        out.append(" ")
                        pos += 1
                    else:
                        out.append("\n" if tc == "\n" else " ")
                        pos += 1
            elif c == "\\":
                out.append(" ")
                pos += 1
                if pos < n:
                    out.append("\n" if text[pos] == "\n" else " ")
                    pos += 1
            elif c == '"':
                out.append(" ")
                pos += 1
                break
            else:
                out.append("\n" if c == "\n" else " ")
                pos += 1
        return pos

    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "/" and nxt == "/":
            out.append("  ")
            i += 2
            while i < n and text[i] != "\n":
                out.append(" ")
                i += 1
        elif ch == "/" and nxt == "*":
            i = skip_block_comment(i)
        elif ch == '"' and text[i : i + 3] == '"""':
            i = skip_multiline_string(i)
        elif ch == '"':
            i = skip_quoted_string(i)
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def iter_swift_prod_files() -> list[tuple[Path, str]]:
    """Return sorted list of (path, target_name) for SwiftPM Sources files."""
    sources_dir = REPO_ROOT / "kmp" / "platforms" / "apple" / "Sources"
    if not sources_dir.is_dir():
        return []
    files: list[tuple[Path, str]] = []
    for target_dir in sorted(sources_dir.iterdir(), key=lambda p: p.name):
        if not target_dir.is_dir() or target_dir.name in EXCLUDED_DIRS:
            continue
        for root, dirs, filenames in os.walk(target_dir):
            dirs[:] = sorted(d for d in dirs if d not in EXCLUDED_DIRS)
            for fname in sorted(filenames):
                if not fname.endswith(".swift"):
                    continue
                path = Path(root) / fname
                if not is_excluded_path(path):
                    files.append((path, target_dir.name))
    return sorted(files, key=lambda item: rel_posix(item[0]))


def index_swift_file(path: Path, target: str) -> list[SwiftSymbol]:
    """Extract public Swift types and public functions from a SwiftPM Sources file."""
    text = path.read_text(encoding="utf-8")
    cleaned = strip_swift_comments_and_strings(text)
    tokens = tokenize_with_lines(cleaned, SWIFT_TOKEN_RE)
    file_rel = rel_posix(path)

    symbols: list[SwiftSymbol] = []
    n = len(tokens)
    i = 0
    brace_depth = 0
    paren_depth = 0
    pending_mods: set[str] = set()
    # Stack of (type_name, is_public_extension, open_brace_depth)
    scope_stack: list[tuple[str, bool, int]] = []
    pending_scope: tuple[str, bool] | None = None

    def current_enclosing_name() -> str:
        return ".".join(name for name, _, _ in scope_stack)

    def inside_public_extension() -> bool:
        return bool(scope_stack) and scope_stack[-1][1] and brace_depth == scope_stack[-1][2]

    def at_type_member_depth() -> bool:
        if not scope_stack:
            return brace_depth == 0
        return brace_depth == scope_stack[-1][2]

    while i < n:
        tok, line = tokens[i]

        if tok == "(":
            paren_depth += 1
            i += 1
            continue
        if tok == ")":
            if paren_depth > 0:
                paren_depth -= 1
            i += 1
            continue
        if tok == "{":
            brace_depth += 1
            if pending_scope is not None:
                scope_stack.append((pending_scope[0], pending_scope[1], brace_depth))
                pending_scope = None
            pending_mods.clear()
            i += 1
            continue
        if tok == "}":
            while scope_stack and scope_stack[-1][2] == brace_depth:
                scope_stack.pop()
            if brace_depth > 0:
                brace_depth -= 1
            pending_mods.clear()
            i += 1
            continue

        if paren_depth > 0 or not at_type_member_depth():
            i += 1
            continue

        if tok == "@":
            j = i + 1
            if j < n and is_ident(tokens[j][0]):
                j += 1
            if j < n and tokens[j][0] == "(":
                j = skip_balanced(tokens, j, "(", ")")
            i = j
            continue

        if tok == "class" and i + 1 < n and tokens[i + 1][0] in ("func", "var", "let"):
            pending_mods.add("class")
            i += 1
            continue

        if tok in SWIFT_MODIFIERS:
            pending_mods.add(tok)
            i += 1
            continue

        if tok in ("struct", "class", "enum", "protocol", "extension"):
            if i + 1 >= n or not is_ident(tokens[i + 1][0]):
                pending_mods.clear()
                i += 1
                continue
            raw_name = tokens[i + 1][0].strip("`")
            is_public = bool(pending_mods & {"public", "open"})
            is_non_public = bool(pending_mods & {"private", "fileprivate", "internal"})
            is_final = "final" in pending_mods

            if tok == "extension":
                pending_scope = (raw_name, is_public and not is_non_public)
            else:
                enclosing = current_enclosing_name()
                full_name = f"{enclosing}.{raw_name}" if enclosing else raw_name
                pending_scope = (raw_name, False)
                if is_public and not is_non_public:
                    kind = "public final class" if (tok == "class" and is_final) else f"public {tok}"
                    symbols.append(SwiftSymbol(
                        file=file_rel,
                        kind=kind,
                        line=line,
                        name=full_name,
                        target=target,
                    ))
            pending_mods.clear()
            i += 2
            continue

        if tok == "func":
            if i + 1 >= n or not is_ident(tokens[i + 1][0]):
                pending_mods.clear()
                i += 1
                continue
            raw_name = tokens[i + 1][0].strip("`")
            is_non_public = bool(pending_mods & {"private", "fileprivate", "internal"})
            is_public = bool(pending_mods & {"public", "open"}) or (
                inside_public_extension() and not is_non_public
            )
            if is_public and not is_non_public:
                enclosing = current_enclosing_name()
                full_name = f"{enclosing}.{raw_name}" if enclosing else raw_name
                symbols.append(SwiftSymbol(
                    file=file_rel,
                    kind="public func",
                    line=line,
                    name=full_name,
                    target=target,
                ))
            pending_mods.clear()
            i += 2
            continue

        if tok in ("var", "let", "init", "deinit", "typealias", "associatedtype", "subscript", "case"):
            pending_mods.clear()

        i += 1

    return symbols
