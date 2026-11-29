#!/usr/bin/env python3
"""Deterministic, zero-dependency CodeGraph symbol & dependency indexer for abeta-dev/kmp.

Powers Step 5 of the repository's Mandatory Grounding Order:
  AGENTS.md -> architecture docs -> flow docs -> pattern docs ->
  CodeGraph symbols (docs/codegraph/) -> source reads only for verification.

Usage:
  ./scripts/generate_codegraph.py                  # Regenerate docs/codegraph/{symbols.json,INDEX.md}
  ./scripts/generate_codegraph.py --check          # Verify committed artifacts match byte-for-byte
  ./scripts/generate_codegraph.py --query <substr> # Fast symbol lookup from docs/codegraph/symbols.json
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

# Avoid leaving __pycache__/ bytecode files in the repository tree during CLI checks.
sys.dont_write_bytecode = True

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from codegraph import (  # noqa: E402
    CODEGRAPH_DIR,
    INDEX_MD_PATH,
    SYMBOLS_JSON_PATH,
    build_codegraph,
    rel_posix,
    render_index_md,
    render_symbols_json,
)


def cmd_generate() -> int:
    graph = build_codegraph()
    symbols_json = render_symbols_json(graph)
    index_md = render_index_md(graph)

    CODEGRAPH_DIR.mkdir(parents=True, exist_ok=True)
    SYMBOLS_JSON_PATH.write_text(symbols_json, encoding="utf-8", newline="\n")
    INDEX_MD_PATH.write_text(index_md, encoding="utf-8", newline="\n")

    stats = graph["stats"]
    print(
        f"Generated docs/codegraph/symbols.json ({len(symbols_json.encode('utf-8')):,} bytes) "
        f"and docs/codegraph/INDEX.md ({len(index_md.encode('utf-8')):,} bytes): "
        f"{stats['total_symbols']} symbols "
        f"(kotlin={stats['kotlin_symbols']}, go={stats['go_symbols']}, swift={stats['swift_symbols']})."
    )
    return 0


def cmd_check() -> int:
    graph = build_codegraph()
    expected = {
        SYMBOLS_JSON_PATH: render_symbols_json(graph).encode("utf-8"),
        INDEX_MD_PATH: render_index_md(graph).encode("utf-8"),
    }

    stale: list[str] = []
    for path, expected_bytes in expected.items():
        rel = rel_posix(path)
        if not path.is_file():
            stale.append(f"{rel} (missing)")
            continue
        if path.read_bytes() != expected_bytes:
            stale.append(f"{rel} (out of date)")

    if stale:
        print("ERROR: CodeGraph artifacts are stale or missing:", file=sys.stderr)
        for item in stale:
            print(f"  - {item}", file=sys.stderr)
        print("Run ./scripts/generate_codegraph.py to refresh docs/codegraph/", file=sys.stderr)
        return 1

    stats = graph["stats"]
    print(
        f"PASSED: docs/codegraph/ is up to date "
        f"({stats['total_symbols']} symbols: "
        f"kotlin={stats['kotlin_symbols']}, go={stats['go_symbols']}, swift={stats['swift_symbols']})."
    )
    return 0


def cmd_query(
    query: str,
    *,
    lang_filter: str | None = None,
    module_filter: str | None = None,
    kind_filter: str | None = None,
) -> int:
    if not SYMBOLS_JSON_PATH.is_file():
        print(
            "ERROR: docs/codegraph/symbols.json not found. "
            "Run ./scripts/generate_codegraph.py to refresh docs/codegraph/",
            file=sys.stderr,
        )
        return 1

    graph = json.loads(SYMBOLS_JSON_PATH.read_text(encoding="utf-8"))
    q = query.strip().lower()
    if not q:
        print("ERROR: --query requires a non-empty substring.", file=sys.stderr)
        return 2

    mod_q = module_filter.strip().lower() if module_filter else None
    kind_q = kind_filter.strip().lower() if kind_filter else None
    langs = [lang_filter] if lang_filter else ["kotlin", "go", "swift"]

    matches: list[tuple[int, str, str, str, str, int]] = []
    for lang in langs:
        for sym in graph.get("symbols", {}).get(lang, []):
            scope = (
                sym["module"]
                if lang == "kotlin"
                else (sym["package"] if lang == "go" else sym["target"])
            )
            name = sym["name"]
            kind = sym["kind"]
            file_rel = sym["file"]
            line = sym["line"]

            if mod_q and mod_q not in scope.lower():
                continue
            if kind_q and kind_q not in kind.lower():
                continue

            name_l = name.lower()
            hit = q in name_l or ("/" in q and (q in scope.lower() or q in file_rel.lower()))
            if not hit:
                continue

            if name_l == q:
                rank = 0
            elif name_l.startswith(q) or name_l.endswith(f".{q}"):
                rank = 1
            else:
                rank = 2
            matches.append((rank, scope, kind, name, file_rel, line))

    matches.sort(key=lambda item: (item[0], item[1], item[4], item[5], item[3]))
    if not matches:
        print(f"No symbols matching '{query}'.")
        return 0

    for _rank, scope, kind, name, file_rel, line in matches:
        print(f"{scope} | {kind} | {name} | {file_rel}:{line}")
    return 0


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Deterministic CodeGraph symbol & dependency indexer for abeta-dev/kmp.",
    )
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument(
        "--check",
        action="store_true",
        help="Verify committed docs/codegraph/{symbols.json,INDEX.md} match generated output byte-for-byte.",
    )
    mode.add_argument(
        "--query",
        metavar="SUBSTRING",
        help="Query matching symbols from docs/codegraph/symbols.json (`module | kind | name | file:line`).",
    )
    parser.add_argument(
        "--lang",
        choices=("kotlin", "go", "swift"),
        help="Optional language filter when used with --query.",
    )
    parser.add_argument(
        "--module",
        metavar="SUBSTRING",
        help="Optional module/package/target filter when used with --query.",
    )
    parser.add_argument(
        "--kind",
        metavar="SUBSTRING",
        help="Optional symbol kind filter when used with --query (e.g. 'interface', 'struct', 'composable').",
    )
    return parser.parse_args(argv)


def main(argv: list[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    if args.check:
        return cmd_check()
    if args.query is not None:
        return cmd_query(
            args.query,
            lang_filter=args.lang,
            module_filter=args.module,
            kind_filter=args.kind,
        )
    return cmd_generate()


if __name__ == "__main__":
    raise SystemExit(main())
