"""Shared data model, repository constants, token helpers, assembly, and renderers."""

from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
import json
from pathlib import Path
import re
from typing import Any


REPO_ROOT = Path(__file__).resolve().parent.parent.parent
CODEGRAPH_DIR = REPO_ROOT / "docs" / "codegraph"
SYMBOLS_JSON_PATH = CODEGRAPH_DIR / "symbols.json"
INDEX_MD_PATH = CODEGRAPH_DIR / "INDEX.md"

SCHEMA_VERSION = "1.0"
GO_MODULE_PREFIX = "github.com/abeta-dev/kmp/bff/"

EXCLUDED_DIRS = frozenset({
    ".git",
    ".gradle",
    ".kotlin",
    ".build.nosync",
    "build",
    "generated",
    "kotlin-js-store",
    "node_modules",
})

KMP_MODULE_LAYERS: dict[str, str] = {
    "core": "0",
    "state": "0",
    "analytics": "0",
    "database": "0",
    "design-tokens": "1",
    "sdui-contracts": "1",
    "ui-atoms": "1",
    "action-engine": "2",
    "network": "2",
    "push": "2",
    "sdui-layout": "3",
    "watch-companion": "3",
    "storybook": "3",
    "sample-app": "3",
    "kmp-bom": "bom",
    "dependencyManagement": "bom",
}

LAYER_ORDER: dict[str, int] = {
    "0": 0,
    "1": 1,
    "2": 2,
    "3": 3,
    "bom": 4,
    "unknown": 5,
}

GO_LAYER_ORDER: dict[str, int] = {
    "cmd": 0,
    "handler": 1,
    "usecase": 2,
    "domain": 3,
    "infra": 4,
    "pkg": 5,
}

# Curated key architectural entry-point symbols rendered in INDEX.md with live file:line resolution.
# Tuple shape: (lang, symbol_name, preferred_scope_or_none)
KEY_ENTRYPOINTS: list[tuple[str, list[tuple[str, str, str | None]]]] = [
    (
        "Layer 0 — Core, State, Analytics & Database",
        [
            ("kotlin", "AppResult", "core"),
            ("kotlin", "AppError", "core"),
            ("kotlin", "PlatformCapabilities", "core"),
            ("kotlin", "SecureKeyValueStore", "core"),
            ("kotlin", "BiometricAuthenticator", "core"),
            ("kotlin", "DeepLinkParser", "core"),
            ("kotlin", "SessionStore", "state"),
            ("kotlin", "OfflineMutationQueue", "state"),
            ("kotlin", "AnalyticsTracker", "analytics"),
            ("kotlin", "AbetaDatabase", "database"),
            ("kotlin", "AbetaLocalDatabase", "database"),
        ],
    ),
    (
        "Layer 1 — Design Tokens, Wire Contracts & Stateless UI Atoms",
        [
            ("kotlin", "DesignTheme", "design-tokens"),
            ("kotlin", "ThemeTokens", "design-tokens"),
            ("kotlin", "AdaptiveLayoutMetrics", "design-tokens"),
            ("kotlin", "PageResponse", "sdui-contracts"),
            ("kotlin", "SnippetEnvelope", "sdui-contracts"),
            ("kotlin", "SnippetTypes", "sdui-contracts"),
            ("kotlin", "ComposedNodeKind", "sdui-contracts"),
            ("kotlin", "SnippetDeltaOp", "sdui-contracts"),
            ("kotlin", "ActionRef", "sdui-contracts"),
            ("kotlin", "MotionSpec", "sdui-contracts"),
            ("kotlin", "UiButton", "ui-atoms"),
            ("kotlin", "UiQrCode", "ui-atoms"),
            ("kotlin", "UiMediaPager", "ui-atoms"),
            ("kotlin", "UiCelebrationOverlay", "ui-atoms"),
            ("kotlin", "UiPushPermissionBanner", "ui-atoms"),
            ("kotlin", "UiNotificationPreferencesCard", "ui-atoms"),
            ("kotlin", "UiNotificationInboxRow", "ui-atoms"),
        ],
    ),
    (
        "Layer 2 — Action Engine, Network Client & Push Notifications",
        [
            ("kotlin", "ActionTypes", "action-engine"),
            ("kotlin", "ActionDecoderRegistry", "action-engine"),
            ("kotlin", "ActionRegistry", "action-engine"),
            ("kotlin", "DefaultActionDispatcher", "action-engine"),
            ("kotlin", "ActionOutcome", "action-engine"),
            ("kotlin", "NetworkConfig", "network"),
            ("kotlin", "HttpClientFactory", "network"),
            ("kotlin", "KtorHttpTransport", "network"),
            ("kotlin", "KtorSseTransport", "network"),
            ("kotlin", "PushGateway", "push"),
            ("kotlin", "HttpPushGateway", "push"),
            ("kotlin", "PushCoordinator", "push"),
            ("kotlin", "PushClickPathSanitizer", "push"),
        ],
    ),
    (
        "Layer 3 — SDUI Layout, Watch Companion, Storybook & Sample App",
        [
            ("kotlin", "LayoutController", "sdui-layout"),
            ("kotlin", "SduiLayoutViewModel", "sdui-layout"),
            ("kotlin", "CachedScreenRepository", "sdui-layout"),
            ("kotlin", "BuiltInSnippetModule", "sdui-layout"),
            ("kotlin", "SnippetRegistry", "sdui-layout"),
            ("kotlin", "CustomSlotRegistry", "sdui-layout"),
            ("kotlin", "PlatformBridgeBundle", "sdui-layout"),
            ("kotlin", "SduiHostedRoot", "sdui-layout"),
            ("kotlin", "createSduiKoinModule", "sdui-layout"),
            ("kotlin", "WatchCompanionController", "watch-companion"),
            ("kotlin", "WatchScreenMapper", "watch-companion"),
            ("kotlin", "StorybookApp", "storybook"),
        ],
    ),
    (
        "Platform Reference Hosts & SwiftPM Targets",
        [
            ("kotlin", "AbetaAndroidHostActivity", "platforms/android"),
            ("kotlin", "AndroidPlatformBridgeFactory", "platforms/android"),
            ("kotlin", "AndroidDatabaseFactory", "platforms/android"),
            ("kotlin", "WearCompanionHostActivity", "platforms/wearos"),
            ("swift", "AbetaIosSduiScreenView", "AbetaSduiSwiftUI"),
            ("swift", "AbetaIosRootAppView", "AbetaSduiSwiftUI"),
            ("swift", "AbetaWatchViewModel", "AbetaWatchSwiftUI"),
            ("swift", "AbetaWatchSduiView", "AbetaWatchSwiftUI"),
        ],
    ),
    (
        "Go BFF — Clean Architecture & Public `pkg/sdui/*` SDK",
        [
            ("go", "NewRouter", "internal/handler"),
            ("go", "ScreenService", "internal/usecase"),
            ("go", "ActionService", "internal/usecase"),
            ("go", "ScreenRepository", "internal/domain"),
            ("go", "InMemoryScreenRepository", "internal/infra"),
            ("go", "DefaultActionExecutor", "internal/infra"),
            ("go", "UpstreamCachedScreenRepository", "pkg/sdui/cache"),
            ("go", "CORSMiddleware", "pkg/sdui/server"),
            ("go", "ETagMiddleware", "pkg/sdui/server"),
            ("go", "CompressionMiddleware", "pkg/sdui/server"),
            ("go", "JWTAuthMiddleware", "pkg/sdui/server"),
            ("go", "PageResponse", "pkg/sdui/snippets"),
            ("go", "ActionTrigger", "pkg/sdui/actions"),
        ],
    ),
]


@dataclass(frozen=True)
class KotlinSymbol:
    """Public top-level Kotlin declaration record."""

    file: str
    kind: str
    line: int
    module: str
    name: str
    source_set: str

    def sort_key(self) -> tuple[str, str, int, str, str]:
        return (self.module, self.file, self.line, self.name, self.kind)

    def to_dict(self) -> dict[str, Any]:
        return {
            "file": self.file,
            "kind": self.kind,
            "line": self.line,
            "module": self.module,
            "name": self.name,
            "source_set": self.source_set,
        }


@dataclass(frozen=True)
class GoSymbol:
    """Exported Go type, function, or method record."""

    file: str
    kind: str
    line: int
    name: str
    package: str

    def sort_key(self) -> tuple[str, str, int, str, str]:
        return (self.package, self.file, self.line, self.name, self.kind)

    def to_dict(self) -> dict[str, Any]:
        return {
            "file": self.file,
            "kind": self.kind,
            "line": self.line,
            "name": self.name,
            "package": self.package,
        }


@dataclass(frozen=True)
class SwiftSymbol:
    """Public Swift type or function record."""

    file: str
    kind: str
    line: int
    name: str
    target: str

    def sort_key(self) -> tuple[str, str, int, str, str]:
        return (self.target, self.file, self.line, self.name, self.kind)

    def to_dict(self) -> dict[str, Any]:
        return {
            "file": self.file,
            "kind": self.kind,
            "line": self.line,
            "name": self.name,
            "target": self.target,
        }


def camel_to_kebab(name: str) -> str:
    """Convert Gradle camelCase project accessor (e.g. sduiContracts) to kebab-case."""
    return re.sub(r"([a-z0-9])([A-Z])", r"\1-\2", name).lower()


def rel_posix(path: Path) -> str:
    """Return strictly repo-relative POSIX path."""
    return path.relative_to(REPO_ROOT).as_posix()


def is_excluded_path(path: Path) -> bool:
    """Return True if path traverses any build/generated/VCS directory."""
    return any(part in EXCLUDED_DIRS for part in path.parts)


def tokenize_with_lines(cleaned_text: str, token_re: re.Pattern[str]) -> list[tuple[str, int]]:
    """Tokenize stripped source code while tracking exact 1-based line numbers."""
    tokens: list[tuple[str, int]] = []
    line = 1
    last_pos = 0
    for match in token_re.finditer(cleaned_text):
        start = match.start()
        line += cleaned_text.count("\n", last_pos, start)
        last_pos = start
        tokens.append((match.group(0), line))
    return tokens


def is_ident(tok: str) -> bool:
    """Return True if tok is an ASCII identifier or backtick-escaped identifier."""
    if not tok:
        return False
    if tok.startswith("`") and tok.endswith("`") and len(tok) > 2:
        return True
    return tok[0].isalpha() or tok[0] == "_"


def skip_balanced(tokens: list[tuple[str, int]], idx: int, open_ch: str, close_ch: str) -> int:
    """Given tokens[idx][0] == open_ch, return index right after the matching close_ch."""
    depth = 0
    n = len(tokens)
    while idx < n:
        t = tokens[idx][0]
        if t == open_ch:
            depth += 1
        elif t == close_ch:
            depth -= 1
            if depth == 0:
                return idx + 1
        idx += 1
    return n


def assemble_codegraph(
    *,
    modules: dict[str, dict[str, Any]],
    go_packages: dict[str, dict[str, Any]],
    kotlin_symbols: list[KotlinSymbol],
    go_symbols: list[GoSymbol],
    swift_symbols: list[SwiftSymbol],
    kotlin_file_count: int,
    go_file_count: int,
    swift_file_count: int,
    swift_target_count: int,
) -> dict[str, Any]:
    """Normalize, count, deterministically sort, and assemble the CodeGraph payload."""
    kotlin_counts: Counter[str] = Counter(sym.module for sym in kotlin_symbols)
    for mod, info in modules.items():
        info["symbol_count"] = kotlin_counts.get(mod, 0)

    go_counts: Counter[str] = Counter(sym.package for sym in go_symbols)
    for pkg_rel, info in go_packages.items():
        info["symbol_count"] = go_counts.get(pkg_rel, 0)

    sorted_kotlin = [s.to_dict() for s in sorted(kotlin_symbols, key=KotlinSymbol.sort_key)]
    sorted_go = [s.to_dict() for s in sorted(go_symbols, key=GoSymbol.sort_key)]
    sorted_swift = [s.to_dict() for s in sorted(swift_symbols, key=SwiftSymbol.sort_key)]

    stats = {
        "go_files": go_file_count,
        "go_packages": len(go_packages),
        "go_symbols": len(sorted_go),
        "kmp_modules": len(modules),
        "kotlin_files": kotlin_file_count,
        "kotlin_symbols": len(sorted_kotlin),
        "swift_files": swift_file_count,
        "swift_symbols": len(sorted_swift),
        "swift_targets": swift_target_count,
        "total_symbols": len(sorted_kotlin) + len(sorted_go) + len(sorted_swift),
    }

    return {
        "go_packages": go_packages,
        "modules": modules,
        "schema_version": SCHEMA_VERSION,
        "stats": stats,
        "symbols": {
            "go": sorted_go,
            "kotlin": sorted_kotlin,
            "swift": sorted_swift,
        },
    }


def render_symbols_json(graph: dict[str, Any]) -> str:
    """Render deterministic, compact, git-diff-friendly JSON (single-line symbol records)."""
    lines: list[str] = ["{"]

    def append_block(key: str, value: Any, trailing_comma: bool) -> None:
        dumped = json.dumps(value, indent=2, sort_keys=True, ensure_ascii=False)
        block_lines = dumped.splitlines()
        comma = "," if trailing_comma else ""
        if len(block_lines) == 1:
            lines.append(f'  "{key}": {block_lines[0]}{comma}')
        else:
            lines.append(f'  "{key}": {block_lines[0]}')
            for middle in block_lines[1:-1]:
                lines.append(f"  {middle}")
            lines.append(f"  {block_lines[-1]}{comma}")

    append_block("schema_version", graph["schema_version"], trailing_comma=True)
    append_block("stats", graph["stats"], trailing_comma=True)
    append_block("modules", graph["modules"], trailing_comma=True)
    append_block("go_packages", graph["go_packages"], trailing_comma=True)

    lines.append('  "symbols": {')
    sym_keys = sorted(graph["symbols"].keys())
    for k_idx, lang in enumerate(sym_keys):
        items = graph["symbols"][lang]
        outer_comma = "," if k_idx < len(sym_keys) - 1 else ""
        if not items:
            lines.append(f'    "{lang}": []{outer_comma}')
            continue
        lines.append(f'    "{lang}": [')
        for idx, item in enumerate(items):
            inner_comma = "," if idx < len(items) - 1 else ""
            compact = json.dumps(item, sort_keys=True, ensure_ascii=False, separators=(", ", ": "))
            lines.append(f"      {compact}{inner_comma}")
        lines.append(f"    ]{outer_comma}")
    lines.append("  }")
    lines.append("}")
    return "\n".join(lines) + "\n"


def render_index_md(graph: dict[str, Any]) -> str:
    """Render deterministic, concise human & AI markdown summary for docs/codegraph/INDEX.md."""
    stats = graph["stats"]
    modules = graph["modules"]
    go_packages = graph["go_packages"]
    symbols = graph["symbols"]

    lookup: dict[tuple[str, str], list[dict[str, Any]]] = {}
    for lang in ("kotlin", "go", "swift"):
        for sym in symbols[lang]:
            lookup.setdefault((lang, sym["name"]), []).append(sym)

    def pick_primary_symbol(
        lang: str,
        name: str,
        preferred_scope: str | None = None,
    ) -> dict[str, Any] | None:
        matches = lookup.get((lang, name), [])
        if not matches:
            return None
        if preferred_scope:
            scope_key = "module" if lang == "kotlin" else ("package" if lang == "go" else "target")
            scoped = [m for m in matches if m[scope_key] == preferred_scope]
            if scoped:
                matches = scoped
        if lang == "kotlin":
            ranked = sorted(
                matches,
                key=lambda s: (
                    0 if s["source_set"] == "commonMain" else 1,
                    1 if s["module"].startswith("platforms/") else 0,
                    s["file"],
                    s["line"],
                ),
            )
            return ranked[0]
        return matches[0]

    lines: list[str] = [
        "# Abeta KMP Kit — CodeGraph Symbol & Dependency Index",
        "",
        "> **Auto-generated deterministically** by `./scripts/generate_codegraph.py` (schema `1.0`).",
        "> Do not hand-edit. Refresh with `./scripts/generate_codegraph.py` and verify in CI with `./scripts/generate_codegraph.py --check`.",
        "",
        "## Quick Symbol Query (Step 5 Grounding)",
        "",
        "Query any Kotlin, Go, or Swift public symbol in milliseconds without grepping the repository:",
        "",
        "```bash",
        "./scripts/generate_codegraph.py --query CachedScreenRepository",
        "./scripts/generate_codegraph.py --query LayoutController",
        "./scripts/generate_codegraph.py --query UpstreamCachedScreenRepository",
        "./scripts/generate_codegraph.py --query AbetaWatchViewModel",
        "```",
        "",
        "## Index Summary",
        "",
        "| Dimension | Count |",
        "| :--- | ---: |",
        f"| KMP Modules (`kmp/*/build.gradle.kts`) | {stats['kmp_modules']} |",
        f"| Go BFF Packages (`bff/{{cmd,internal,pkg}}`) | {stats['go_packages']} |",
        f"| SwiftPM Targets (`kmp/platforms/apple/Sources/*`) | {stats['swift_targets']} |",
        f"| Kotlin Public Symbols ({stats['kotlin_files']} prod files) | {stats['kotlin_symbols']} |",
        f"| Go Exported Symbols ({stats['go_files']} prod files) | {stats['go_symbols']} |",
        f"| Swift Public Symbols ({stats['swift_files']} prod files) | {stats['swift_symbols']} |",
        f"| **Total Indexed Symbols** | **{stats['total_symbols']}** |",
        "",
        "## KMP Module Dependency Graph",
        "",
        "| Layer | Module | Targets | Internal Dependencies | Public Symbols |",
        "| :--- | :--- | :--- | :--- | ---: |",
    ]

    sorted_modules = sorted(
        modules.items(),
        key=lambda kv: (LAYER_ORDER.get(kv[1]["layer"], 99), kv[0]),
    )
    for mod, info in sorted_modules:
        layer_label = f"Layer {info['layer']}" if info["layer"].isdigit() else info["layer"].upper()
        targets_str = ", ".join(f"`{t}`" for t in info["targets"]) if info["targets"] else "—"
        if mod == "kmp-bom" and info.get("bom_constraints"):
            deps_str = "constrains: " + ", ".join(f"`{d}`" for d in info["bom_constraints"])
        elif info["dependencies"]:
            deps_str = ", ".join(f"`{d}`" for d in info["dependencies"])
        else:
            deps_str = "—"
        lines.append(
            f"| {layer_label} | `{mod}` | {targets_str} | {deps_str} | {info['symbol_count']} |"
        )

    platform_kt_counts: Counter[str] = Counter(
        s["module"] for s in symbols["kotlin"] if s["module"].startswith("platforms/")
    )
    swift_target_counts: Counter[str] = Counter(s["target"] for s in symbols["swift"])

    lines.extend([
        "",
        "## Platform Reference Hosts & SwiftPM Targets",
        "",
        "| Host / Target | Language | Source Root | Public Symbols |",
        "| :--- | :--- | :--- | ---: |",
    ])
    for host in sorted(platform_kt_counts):
        lines.append(f"| `{host}` | Kotlin | `kmp/{host}/` | {platform_kt_counts[host]} |")
    for target in sorted(swift_target_counts):
        lines.append(
            f"| `{target}` | Swift | `kmp/platforms/apple/Sources/{target}/` | {swift_target_counts[target]} |"
        )

    lines.extend([
        "",
        "## Go BFF Package Dependency Graph",
        "",
        "| Layer | Package (`bff/...`) | Internal Imports | Files | Exported Symbols |",
        "| :--- | :--- | :--- | ---: | ---: |",
    ])

    sorted_go_pkgs = sorted(
        go_packages.items(),
        key=lambda kv: (GO_LAYER_ORDER.get(kv[1]["layer"], 99), kv[0]),
    )
    for pkg_rel, info in sorted_go_pkgs:
        imps = ", ".join(f"`{imp}`" for imp in info["internal_imports"]) if info["internal_imports"] else "—"
        lines.append(
            f"| `{info['layer']}` | `{pkg_rel}` | {imps} | {info['files']} | {info['symbol_count']} |"
        )

    lines.extend(["", "## Key Entry-Point Symbols by Layer", ""])

    for section_title, entries in KEY_ENTRYPOINTS:
        resolved_rows: list[str] = []
        for lang, sym_name, preferred_scope in entries:
            sym = pick_primary_symbol(lang, sym_name, preferred_scope)
            if sym is None:
                continue
            scope = (
                sym["module"]
                if lang == "kotlin"
                else (sym["package"] if lang == "go" else sym["target"])
            )
            resolved_rows.append(
                f"| `{scope}` | `{sym['kind']}` | `{sym['name']}` | `{sym['file']}:{sym['line']}` |"
            )
        if not resolved_rows:
            continue
        lines.extend([
            f"### {section_title}",
            "",
            "| Module / Package | Kind | Symbol | Location |",
            "| :--- | :--- | :--- | :--- |",
            *resolved_rows,
            "",
        ])

    return "\n".join(lines).rstrip() + "\n"
