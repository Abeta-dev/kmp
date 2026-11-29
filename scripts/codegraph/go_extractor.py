"""Go BFF package graph and exported symbol extractor."""

from __future__ import annotations

import os
from pathlib import Path
import re
from typing import Any

from .model import (
    EXCLUDED_DIRS,
    GO_MODULE_PREFIX,
    REPO_ROOT,
    GoSymbol,
    is_excluded_path,
    rel_posix,
    skip_balanced,
    tokenize_with_lines,
)


GO_TOKEN_RE = re.compile(r"[A-Za-z_][A-Za-z0-9_]*|[{}()\[\]\.,;=*]")


def strip_go_comments_and_strings(text: str, *, preserve_strings: bool = False) -> str:
    """Strip Go comments (and optionally strings/runes) while preserving line numbers."""
    out: list[str] = []
    i = 0
    n = len(text)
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
            out.append("  ")
            i += 2
            while i < n:
                if text[i] == "*" and i + 1 < n and text[i + 1] == "/":
                    out.append("  ")
                    i += 2
                    break
                out.append("\n" if text[i] == "\n" else " ")
                i += 1
        elif ch == "`":
            out.append(ch if preserve_strings else " ")
            i += 1
            while i < n:
                c = text[i]
                out.append(c if preserve_strings else ("\n" if c == "\n" else " "))
                i += 1
                if c == "`":
                    break
        elif ch in ('"', "'"):
            quote = ch
            out.append(ch if preserve_strings else " ")
            i += 1
            while i < n:
                c = text[i]
                out.append(c if preserve_strings else ("\n" if c == "\n" else " "))
                i += 1
                if c == "\\" and i < n:
                    c2 = text[i]
                    out.append(c2 if preserve_strings else ("\n" if c2 == "\n" else " "))
                    i += 1
                elif c == quote:
                    break
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def classify_go_layer(pkg_rel: str) -> str:
    """Classify a Go BFF package path into its Clean Architecture layer."""
    if pkg_rel.startswith("cmd/"):
        return "cmd"
    if pkg_rel.startswith("internal/handler"):
        return "handler"
    if pkg_rel.startswith("internal/usecase"):
        return "usecase"
    if pkg_rel.startswith("internal/domain"):
        return "domain"
    if pkg_rel.startswith("internal/infra"):
        return "infra"
    if pkg_rel.startswith("pkg/"):
        return "pkg"
    return "other"


def extract_go_imports(text: str) -> list[str]:
    """Extract all imported package paths from a Go source file."""
    cleaned = strip_go_comments_and_strings(text, preserve_strings=True)
    imports: set[str] = set()
    for block in re.findall(r"\bimport\s*\((.*?)\)", cleaned, flags=re.S):
        for imp in re.findall(r'"([^"]+)"', block):
            imports.add(imp)
    for single in re.findall(r'\bimport\s+(?:[A-Za-z0-9_.]+\s+)?"([^"]+)"', cleaned):
        imports.add(single)
    return sorted(imports)


def iter_go_prod_files() -> list[Path]:
    """Return sorted list of production .go files under bff/{cmd,internal,pkg}."""
    bff_dir = REPO_ROOT / "bff"
    files: list[Path] = []
    for subdir in ("cmd", "internal", "pkg"):
        base = bff_dir / subdir
        if not base.is_dir():
            continue
        for root, dirs, filenames in os.walk(base):
            dirs[:] = sorted(d for d in dirs if d not in EXCLUDED_DIRS)
            for fname in sorted(filenames):
                if not fname.endswith(".go") or fname.endswith("_test.go"):
                    continue
                path = Path(root) / fname
                if not is_excluded_path(path):
                    files.append(path)
    return sorted(files, key=rel_posix)


def index_go_packages(go_files: list[Path]) -> dict[str, dict[str, Any]]:
    """Index Go BFF packages, Clean Architecture layers, and internal imports."""
    bff_dir = REPO_ROOT / "bff"
    pkg_data: dict[str, dict[str, Any]] = {}

    for path in go_files:
        pkg_rel = path.parent.relative_to(bff_dir).as_posix()
        text = path.read_text(encoding="utf-8")
        pkg_match = re.search(
            r"^\s*package\s+([A-Za-z_][A-Za-z0-9_]*)\b",
            strip_go_comments_and_strings(text, preserve_strings=False),
            flags=re.M,
        )
        pkg_name = pkg_match.group(1) if pkg_match else path.parent.name

        if pkg_rel not in pkg_data:
            pkg_data[pkg_rel] = {
                "files": 0,
                "import_path": f"{GO_MODULE_PREFIX}{pkg_rel}",
                "internal_imports": set(),
                "layer": classify_go_layer(pkg_rel),
                "package_name": pkg_name,
                "symbol_count": 0,
            }
        pkg_data[pkg_rel]["files"] += 1

        for imp in extract_go_imports(text):
            if imp.startswith(GO_MODULE_PREFIX):
                target_rel = imp[len(GO_MODULE_PREFIX) :]
                if target_rel != pkg_rel:
                    pkg_data[pkg_rel]["internal_imports"].add(target_rel)

    result: dict[str, dict[str, Any]] = {}
    for pkg_rel in sorted(pkg_data):
        info = pkg_data[pkg_rel]
        result[pkg_rel] = {
            "files": info["files"],
            "import_path": info["import_path"],
            "internal_imports": sorted(info["internal_imports"]),
            "layer": info["layer"],
            "package_name": info["package_name"],
            "symbol_count": 0,
        }
    return result


def is_go_exported(name: str) -> bool:
    """Return True if a Go identifier starts with an uppercase letter."""
    return bool(name) and name[0].isupper()


def index_go_file(path: Path, pkg_rel: str) -> list[GoSymbol]:
    """Extract exported Go types, top-level funcs, and methods on exported receivers."""
    text = path.read_text(encoding="utf-8")
    cleaned = strip_go_comments_and_strings(text, preserve_strings=False)
    tokens = tokenize_with_lines(cleaned, GO_TOKEN_RE)
    file_rel = rel_posix(path)

    symbols: list[GoSymbol] = []
    n = len(tokens)
    i = 0
    brace_depth = 0

    def parse_type_spec(pos: int) -> int:
        if pos >= n:
            return pos
        name, name_line = tokens[pos]
        if not (name[0].isalpha() or name[0] == "_"):
            return pos + 1
        j = pos + 1
        if j < n and tokens[j][0] == "[":
            j = skip_balanced(tokens, j, "[", "]")
        if j < n and tokens[j][0] == "=":
            j += 1
        underlying = tokens[j][0] if j < n else ""
        if is_go_exported(name):
            if underlying == "struct":
                kind = "struct"
            elif underlying == "interface":
                kind = "interface"
            else:
                kind = "type"
            symbols.append(GoSymbol(
                file=file_rel,
                kind=kind,
                line=name_line,
                name=name,
                package=pkg_rel,
            ))
        return j

    while i < n:
        tok, line = tokens[i]

        if brace_depth > 0:
            if tok == "{":
                brace_depth += 1
            elif tok == "}":
                brace_depth -= 1
            i += 1
            continue

        if tok == "{":
            brace_depth += 1
            i += 1
            continue

        if tok == "type":
            if i + 1 < n and tokens[i + 1][0] == "(":
                j = i + 2
                inner_brace = 0
                prev_line = tokens[i + 1][1]
                expect_spec = True
                while j < n:
                    t, tline = tokens[j]
                    if inner_brace > 0:
                        if t == "{":
                            inner_brace += 1
                        elif t == "}":
                            inner_brace -= 1
                        prev_line = tline
                        j += 1
                        continue
                    if t == ")":
                        j += 1
                        break
                    if t == "{":
                        inner_brace += 1
                        prev_line = tline
                        j += 1
                        continue
                    if t == ";":
                        expect_spec = True
                        prev_line = tline
                        j += 1
                        continue
                    if tline > prev_line:
                        expect_spec = True
                    if expect_spec and (t[0].isalpha() or t[0] == "_"):
                        j = parse_type_spec(j)
                        expect_spec = False
                        prev_line = tokens[j - 1][1] if j - 1 < n else tline
                        continue
                    prev_line = tline
                    j += 1
                i = j
                continue
            i = parse_type_spec(i + 1)
            continue

        if tok == "func":
            at_stmt_start = (
                i == 0
                or tokens[i - 1][1] < line
                or tokens[i - 1][0] in (";", "}")
            )
            if not at_stmt_start:
                i += 1
                continue

            if i + 1 < n and tokens[i + 1][0] == "(":
                recv_end = skip_balanced(tokens, i + 1, "(", ")")
                recv_idents: list[str] = []
                k = i + 2
                while k < recv_end - 1:
                    rt = tokens[k][0]
                    if rt == "[":
                        k = skip_balanced(tokens, k, "[", "]")
                        continue
                    if rt[0].isalpha() or rt[0] == "_":
                        recv_idents.append(rt)
                    k += 1
                recv_type = recv_idents[-1] if recv_idents else ""
                if recv_end < n and tokens[recv_end][1] == tokens[recv_end - 1][1]:
                    method_name, method_line = tokens[recv_end]
                    if (
                        is_go_exported(recv_type)
                        and is_go_exported(method_name)
                        and (method_name[0].isalpha() or method_name[0] == "_")
                    ):
                        symbols.append(GoSymbol(
                            file=file_rel,
                            kind="method",
                            line=method_line,
                            name=f"{recv_type}.{method_name}",
                            package=pkg_rel,
                        ))
                    i = recv_end + 1
                    continue
                i = recv_end
                continue

            if i + 1 < n:
                func_name, func_line = tokens[i + 1]
                if is_go_exported(func_name) and (func_name[0].isalpha() or func_name[0] == "_"):
                    symbols.append(GoSymbol(
                        file=file_rel,
                        kind="func",
                        line=func_line,
                        name=func_name,
                        package=pkg_rel,
                    ))
                i += 2
                continue

        i += 1

    return symbols
