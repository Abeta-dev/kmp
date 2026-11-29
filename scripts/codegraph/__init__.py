"""Deterministic, zero-dependency CodeGraph indexer package for abeta-dev/kmp."""

from __future__ import annotations

from typing import Any

from .go_extractor import index_go_file, index_go_packages, iter_go_prod_files
from .kotlin_extractor import index_kmp_modules, index_kotlin_file, iter_kotlin_prod_files
from .model import (
    CODEGRAPH_DIR,
    INDEX_MD_PATH,
    REPO_ROOT,
    SCHEMA_VERSION,
    SYMBOLS_JSON_PATH,
    GoSymbol,
    KotlinSymbol,
    SwiftSymbol,
    assemble_codegraph,
    rel_posix,
    render_index_md,
    render_symbols_json,
)
from .swift_extractor import index_swift_file, iter_swift_prod_files


def build_codegraph() -> dict[str, Any]:
    """Scan Kotlin, Go, and Swift sources and assemble the complete CodeGraph."""
    modules = index_kmp_modules()
    go_files = iter_go_prod_files()
    go_packages = index_go_packages(go_files)
    kotlin_files = iter_kotlin_prod_files()
    swift_files = iter_swift_prod_files()

    kotlin_symbols: list[KotlinSymbol] = []
    for path, mod, ss in kotlin_files:
        kotlin_symbols.extend(index_kotlin_file(path, mod, ss))

    bff_dir = REPO_ROOT / "bff"
    go_symbols: list[GoSymbol] = []
    for path in go_files:
        pkg_rel = path.parent.relative_to(bff_dir).as_posix()
        go_symbols.extend(index_go_file(path, pkg_rel))

    swift_symbols: list[SwiftSymbol] = []
    swift_targets: set[str] = set()
    for path, target in swift_files:
        swift_targets.add(target)
        swift_symbols.extend(index_swift_file(path, target))

    return assemble_codegraph(
        modules=modules,
        go_packages=go_packages,
        kotlin_symbols=kotlin_symbols,
        go_symbols=go_symbols,
        swift_symbols=swift_symbols,
        kotlin_file_count=len(kotlin_files),
        go_file_count=len(go_files),
        swift_file_count=len(swift_files),
        swift_target_count=len(swift_targets),
    )


__all__ = [
    "CODEGRAPH_DIR",
    "INDEX_MD_PATH",
    "REPO_ROOT",
    "SCHEMA_VERSION",
    "SYMBOLS_JSON_PATH",
    "GoSymbol",
    "KotlinSymbol",
    "SwiftSymbol",
    "build_codegraph",
    "rel_posix",
    "render_index_md",
    "render_symbols_json",
]
