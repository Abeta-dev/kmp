"""Kotlin & KMP Gradle module dependency and public API symbol extractor."""

from __future__ import annotations

import os
from pathlib import Path
import re
from typing import Any

from .model import (
    EXCLUDED_DIRS,
    KMP_MODULE_LAYERS,
    REPO_ROOT,
    KotlinSymbol,
    camel_to_kebab,
    is_excluded_path,
    is_ident,
    rel_posix,
    skip_balanced,
    tokenize_with_lines,
)


KMP_TARGET_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    (
        "androidLibrary",
        re.compile(
            r"\bandroidLibrary\b|\bandroidKotlinMultiplatformLibrary\b|\bandroid\s*\{|\bandroidTarget\s*(?:\{|\()"
        ),
    ),
    ("jvm", re.compile(r"\bjvm\s*\(|libs\.plugins\.kotlinJvm|\bkotlin\s*\(\s*\"jvm\"\s*\)")),
    ("iosArm64", re.compile(r"\biosArm64\s*\(")),
    ("iosSimulatorArm64", re.compile(r"\biosSimulatorArm64\s*\(")),
    ("macosArm64", re.compile(r"\bmacosArm64\s*\(")),
    ("watchosArm64", re.compile(r"\bwatchosArm64\s*\(")),
    ("watchosSimulatorArm64", re.compile(r"\bwatchosSimulatorArm64\s*\(")),
    ("watchosDeviceArm64", re.compile(r"\bwatchosDeviceArm64\s*\(")),
    ("wasmJs", re.compile(r"\bwasmJs\s*(?:\{|\()")),
]

KOTLIN_VISIBILITY_MODS = frozenset({"public", "private", "internal", "protected"})
KOTLIN_DECL_MODS = frozenset({
    "abstract", "open", "final", "sealed", "enum", "annotation", "data",
    "inner", "value", "inline", "noinline", "crossinline", "reified",
    "expect", "actual", "suspend", "operator", "infix", "tailrec",
    "external", "const", "override", "lateinit", "vararg",
})
KOTLIN_USE_SITE_TARGETS = frozenset({
    "file", "field", "property", "get", "set", "receiver", "param", "setparam", "delegate",
})

KOTLIN_TOKEN_RE = re.compile(
    r"`[^`\n]+`|[A-Za-z_][A-Za-z0-9_]*|[{}()\[\]<>\.,:;=!?@*]"
)


def strip_kotlin_comments(text: str, *, preserve_strings: bool = False) -> str:
    """Strip Kotlin comments (and optionally strings/chars) while preserving line numbers."""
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

    def skip_raw_string(pos: int) -> int:
        out.append('"""' if preserve_strings else "   ")
        pos += 3
        while pos < n:
            if text[pos : pos + 3] == '"""':
                out.append('"""' if preserve_strings else "   ")
                pos += 3
                while pos < n and text[pos] == '"':
                    out.append('"' if preserve_strings else " ")
                    pos += 1
                break
            c = text[pos]
            out.append(c if preserve_strings else ("\n" if c == "\n" else " "))
            pos += 1
        return pos

    def skip_char_literal(pos: int) -> int:
        out.append(" ")
        pos += 1
        while pos < n:
            c = text[pos]
            out.append("\n" if c == "\n" else " ")
            pos += 1
            if c == "\\" and pos < n:
                out.append("\n" if text[pos] == "\n" else " ")
                pos += 1
            elif c == "'":
                break
        return pos

    def skip_quoted_string(pos: int) -> int:
        if preserve_strings:
            out.append('"')
            pos += 1
            while pos < n:
                c = text[pos]
                out.append(c)
                pos += 1
                if c == "\\" and pos < n:
                    out.append(text[pos])
                    pos += 1
                elif c == '"':
                    break
            return pos

        out.append(" ")
        pos += 1
        while pos < n:
            c = text[pos]
            if c == "\\":
                out.append(" ")
                pos += 1
                if pos < n:
                    out.append("\n" if text[pos] == "\n" else " ")
                    pos += 1
            elif c == "$" and pos + 1 < n and text[pos + 1] == "{":
                out.append("  ")
                pos += 2
                tpl_depth = 1
                while pos < n and tpl_depth > 0:
                    tc = text[pos]
                    tc2 = text[pos + 1] if pos + 1 < n else ""
                    if tc == "/" and tc2 == "/":
                        out.append("  ")
                        pos += 2
                        while pos < n and text[pos] != "\n":
                            out.append(" ")
                            pos += 1
                    elif tc == "/" and tc2 == "*":
                        pos = skip_block_comment(pos)
                    elif tc == '"' and text[pos : pos + 3] == '"""':
                        pos = skip_raw_string(pos)
                    elif tc == '"':
                        pos = skip_quoted_string(pos)
                    elif tc == "'":
                        pos = skip_char_literal(pos)
                    elif tc == "{":
                        tpl_depth += 1
                        out.append(" ")
                        pos += 1
                    elif tc == "}":
                        tpl_depth -= 1
                        out.append(" ")
                        pos += 1
                    else:
                        out.append("\n" if tc == "\n" else " ")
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
            i = skip_raw_string(i)
        elif ch == '"':
            i = skip_quoted_string(i)
        elif ch == "'" and not preserve_strings:
            i = skip_char_literal(i)
        else:
            out.append(ch)
            i += 1

    return "".join(out)


def index_kmp_modules() -> dict[str, dict[str, Any]]:
    """Index KMP modules, layers, targets, and internal dependencies from kmp/*/build.gradle.kts."""
    kmp_dir = REPO_ROOT / "kmp"
    known_modules: set[str] = set()
    gradle_files: list[tuple[str, Path]] = []

    for child in sorted(kmp_dir.iterdir(), key=lambda p: p.name):
        if not child.is_dir() or child.name in EXCLUDED_DIRS:
            continue
        gradle_path = child / "build.gradle.kts"
        if gradle_path.is_file():
            known_modules.add(child.name)
            gradle_files.append((child.name, gradle_path))

    artifact_to_module = {mod: mod for mod in known_modules}
    artifact_to_module["bom"] = "kmp-bom"
    artifact_to_module["dependencies"] = "dependencyManagement"

    modules: dict[str, dict[str, Any]] = {}
    for mod, gradle_path in gradle_files:
        raw = gradle_path.read_text(encoding="utf-8")
        cleaned = strip_kotlin_comments(raw, preserve_strings=True)

        targets = [
            target_name
            for target_name, pattern in KMP_TARGET_PATTERNS
            if pattern.search(cleaned)
        ]

        deps: set[str] = set()
        for accessor in re.findall(r"\bprojects\.([A-Za-z0-9_]+)\b", cleaned):
            dep_mod = camel_to_kebab(accessor)
            if dep_mod in known_modules and dep_mod != mod:
                deps.add(dep_mod)

        # Resolve BOM-managed internal coordinates (e.g., sample-app consuming io.github.abeta-dev:*).
        for artifact in re.findall(
            r'\b(?:api|implementation|compileOnly|runtimeOnly)\s*\(\s*"io\.github\.abeta-dev:([A-Za-z0-9_-]+)"\s*\)',
            cleaned,
        ):
            dep_mod = artifact_to_module.get(artifact)
            if dep_mod and dep_mod != mod:
                deps.add(dep_mod)

        entry: dict[str, Any] = {
            "dependencies": sorted(deps),
            "gradle_file": rel_posix(gradle_path),
            "layer": KMP_MODULE_LAYERS.get(mod, "unknown"),
            "symbol_count": 0,
            "targets": targets,
        }

        if mod == "kmp-bom":
            constraints: set[str] = set()
            for alias in re.findall(r"\binternal\.kmp\.([A-Za-z0-9_]+)\b", cleaned):
                mapped = artifact_to_module.get(camel_to_kebab(alias))
                if mapped:
                    constraints.add(mapped)
            entry["bom_constraints"] = sorted(constraints)

        modules[mod] = entry

    return modules


def _classify_kotlin_type_kind(tok: str, pending_mods: set[str]) -> str:
    if tok == "typealias":
        return "typealias"
    if tok == "object":
        return "data object" if "data" in pending_mods else "object"
    if tok == "interface":
        if "sealed" in pending_mods:
            return "sealed interface"
        if "fun" in pending_mods:
            return "fun interface"
        return "interface"
    for mod, label in (
        ("data", "data class"),
        ("value", "value class"),
        ("enum", "enum class"),
        ("sealed", "sealed class"),
        ("annotation", "annotation class"),
        ("abstract", "abstract class"),
    ):
        if mod in pending_mods:
            return label
    return "class"


def index_kotlin_file(path: Path, module: str, source_set: str) -> list[KotlinSymbol]:
    """Extract top-level public Kotlin symbols from a production .kt file."""
    text = path.read_text(encoding="utf-8")
    cleaned = strip_kotlin_comments(text, preserve_strings=False)
    tokens = tokenize_with_lines(cleaned, KOTLIN_TOKEN_RE)
    file_rel = rel_posix(path)

    symbols: list[KotlinSymbol] = []
    n = len(tokens)
    i = 0
    brace_depth = 0
    paren_depth = 0
    bracket_depth = 0
    pending_mods: set[str] = set()
    pending_composable = False

    def reset_pending() -> None:
        nonlocal pending_composable
        pending_mods.clear()
        pending_composable = False

    while i < n:
        tok, line = tokens[i]

        if brace_depth > 0:
            if tok == "{":
                brace_depth += 1
            elif tok == "}":
                brace_depth -= 1
                if brace_depth == 0:
                    reset_pending()
            i += 1
            continue

        if tok == "{":
            brace_depth += 1
            reset_pending()
            i += 1
            continue
        if tok == "}":
            reset_pending()
            i += 1
            continue
        if tok == "(":
            paren_depth += 1
            i += 1
            continue
        if tok == ")":
            if paren_depth > 0:
                paren_depth -= 1
            i += 1
            continue
        if tok == "[":
            bracket_depth += 1
            i += 1
            continue
        if tok == "]":
            if bracket_depth > 0:
                bracket_depth -= 1
            i += 1
            continue

        if paren_depth > 0 or bracket_depth > 0:
            i += 1
            continue

        if tok == "@":
            j = i + 1
            is_file_target = False
            if (
                j + 1 < n
                and tokens[j][0] in KOTLIN_USE_SITE_TARGETS
                and tokens[j + 1][0] == ":"
            ):
                is_file_target = tokens[j][0] == "file"
                j += 2
            if j < n and tokens[j][0] == "[":
                i = skip_balanced(tokens, j, "[", "]")
                continue
            ann_parts: list[str] = []
            while j < n and is_ident(tokens[j][0]):
                ann_parts.append(tokens[j][0])
                j += 1
                if j < n and tokens[j][0] == ".":
                    j += 1
                else:
                    break
            if j < n and tokens[j][0] == "<":
                j = skip_balanced(tokens, j, "<", ">")
            if j < n and tokens[j][0] == "(":
                j = skip_balanced(tokens, j, "(", ")")
            if not is_file_target and ann_parts and ann_parts[-1] == "Composable":
                pending_composable = True
            i = j
            continue

        if tok in KOTLIN_VISIBILITY_MODS or tok in KOTLIN_DECL_MODS:
            pending_mods.add(tok)
            i += 1
            continue

        if tok in ("package", "import", "val", "var"):
            reset_pending()
            i += 1
            continue

        prev_tok = tokens[i - 1][0] if i > 0 else ""

        if tok == "fun" and i + 1 < n and tokens[i + 1][0] == "interface":
            pending_mods.add("fun")
            i += 1
            continue

        if tok in ("class", "interface", "object", "typealias"):
            if prev_tok == ":" or i + 1 >= n or not is_ident(tokens[i + 1][0]):
                reset_pending()
                i += 1
                continue

            name_tok = tokens[i + 1][0].strip("`")
            is_non_public = bool(pending_mods & {"private", "internal", "protected"})
            if not is_non_public:
                symbols.append(KotlinSymbol(
                    file=file_rel,
                    kind=_classify_kotlin_type_kind(tok, pending_mods),
                    line=line,
                    module=module,
                    name=name_tok,
                    source_set=source_set,
                ))
            reset_pending()
            i += 2
            continue

        if tok == "fun":
            is_non_public = bool(pending_mods & {"private", "internal", "protected"})
            is_composable = pending_composable
            j = i + 1
            if j < n and tokens[j][0] == "<":
                j = skip_balanced(tokens, j, "<", ">")

            segments: list[str] = []
            while j < n:
                t = tokens[j][0]
                if t == "(":
                    break
                if t in ("{", "}", ";", "="):
                    segments.clear()
                    break
                if t == "<":
                    j = skip_balanced(tokens, j, "<", ">")
                    continue
                if t in (".", "?", "*"):
                    j += 1
                    continue
                if is_ident(t):
                    segments.append(t.strip("`"))
                    j += 1
                    continue
                segments.clear()
                break

            if segments and j < n and tokens[j][0] == "(" and not is_non_public:
                func_name = f"{segments[-2]}.{segments[-1]}" if len(segments) >= 2 else segments[0]
                symbols.append(KotlinSymbol(
                    file=file_rel,
                    kind="composable fun" if is_composable else "fun",
                    line=line,
                    module=module,
                    name=func_name,
                    source_set=source_set,
                ))
            reset_pending()
            i = j if j > i else i + 1
            continue

        reset_pending()
        i += 1

    return symbols


def iter_kotlin_prod_files() -> list[tuple[Path, str, str]]:
    """Return sorted list of (path, module, source_set) for all production Kotlin files."""
    kmp_dir = REPO_ROOT / "kmp"
    results: list[tuple[Path, str, str]] = []

    for mod_dir in sorted(kmp_dir.iterdir(), key=lambda p: p.name):
        if not mod_dir.is_dir() or mod_dir.name in EXCLUDED_DIRS or mod_dir.name == "platforms":
            continue
        src_dir = mod_dir / "src"
        if not src_dir.is_dir():
            continue
        for ss_dir in sorted(src_dir.iterdir(), key=lambda p: p.name):
            if not ss_dir.is_dir():
                continue
            ss_name = ss_dir.name
            if not (ss_name == "main" or ss_name.endswith("Main")):
                continue
            for root, dirs, filenames in os.walk(ss_dir):
                dirs[:] = sorted(d for d in dirs if d not in EXCLUDED_DIRS)
                for fname in sorted(filenames):
                    if not fname.endswith(".kt") or fname.endswith("Test.kt"):
                        continue
                    path = Path(root) / fname
                    if not is_excluded_path(path):
                        results.append((path, mod_dir.name, ss_name))

    for host in ("android", "wearos"):
        host_dir = kmp_dir / "platforms" / host
        if not host_dir.is_dir():
            continue
        for path in sorted(host_dir.glob("*.kt"), key=lambda p: p.name):
            if path.name.endswith("Test.kt") or is_excluded_path(path):
                continue
            results.append((path, f"platforms/{host}", "reference"))

    return sorted(results, key=lambda item: rel_posix(item[0]))
