#!/usr/bin/env python3
"""Deterministic PR guardrail enforcing version, Storybook, docs, Markdown, llms*.txt,
portal asset, and Impeccable sidecar freshness across abeta-dev/kmp.

Zero external dependencies (Python 3 stdlib only). Invoked automatically by
scripts/check_architecture_and_owners.sh on every PR, push, and release.
"""

from __future__ import annotations

import argparse
import json
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def read_text(rel: str) -> str:
    return (ROOT / rel).read_text(encoding="utf-8", errors="replace")


def parse_semver(ver: str) -> tuple[int, ...]:
    nums = [int(p) for p in re.findall(r"\d+", ver.split("-", 1)[0])]
    return tuple(nums)


def load_source_of_truth() -> tuple[dict[str, str], list[str]]:
    errors: list[str] = []
    truth: dict[str, str] = {}

    gradle_props = read_text("kmp/gradle.properties")
    m = re.search(r"^VERSION_NAME\s*=\s*([0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9.]+)?)\s*$", gradle_props, re.M)
    if not m:
        errors.append("[VersionTruth] Could not parse VERSION_NAME from kmp/gradle.properties")
        truth["kmp_version"] = "0.0.0"
    else:
        truth["kmp_version"] = m.group(1)

    internal_toml = read_text("kmp/dependencyManagement/gradle/internal.versions.toml")
    versions_block = re.search(r"\[versions\](.*?)(?:\n\[|\Z)", internal_toml, re.S)
    if not versions_block:
        errors.append("[VersionTruth] Missing [versions] section in internal.versions.toml")
    else:
        entries = re.findall(r'^([A-Za-z0-9_-]+)\s*=\s*"([^"]+)"', versions_block.group(1), re.M)
        if len(entries) < 13:
            errors.append(f"[VersionTruth] Expected 13 version entries in internal.versions.toml, found {len(entries)}")
        for key, val in entries:
            if val != truth["kmp_version"]:
                errors.append(
                    f"[VersionLockstep] internal.versions.toml `{key} = \"{val}\"` != kmp/gradle.properties `VERSION_NAME={truth['kmp_version']}`"
                )

    libs_toml = read_text("kmp/dependencyManagement/gradle/libs.versions.toml")
    for key in (
        "kotlin",
        "agp",
        "compose-multiplatform",
        "compose-material3",
        "kotlinx-datetime",
        "ktor",
        "kermit",
        "spotless",
        "detekt",
        "dokka",
        "ksp",
        "room3",
        "sqlite",
    ):
        lm = re.search(rf'^{re.escape(key)}\s*=\s*"([^"]+)"', libs_toml, re.M)
        if not lm:
            errors.append(f"[VersionTruth] Missing `{key}` in libs.versions.toml")
        else:
            truth[key] = lm.group(1)

    wrapper_props = read_text("kmp/gradle/wrapper/gradle-wrapper.properties")
    gm = re.search(r"gradle-([0-9]+\.[0-9]+(?:\.[0-9]+)?)-", wrapper_props)
    if not gm:
        errors.append("[VersionTruth] Could not parse Gradle version from gradle-wrapper.properties")
    else:
        truth["gradle"] = gm.group(1)

    go_mod = read_text("bff/go.mod")
    gom = re.search(r"^go\s+([0-9]+\.[0-9]+(?:\.[0-9]+)?)", go_mod, re.M)
    if gom:
        truth["go"] = gom.group(1)
    gl = re.search(r"github\.com/abeta-dev/go-libs\s+v([0-9]+\.[0-9]+\.[0-9]+)", go_mod)
    if gl:
        truth["go_libs"] = gl.group(1)

    services_go = read_text("bff/internal/usecase/services.go")
    sm = re.search(r'DefaultAppVersion\s*=\s*"([^"]+)"', services_go)
    if not sm:
        errors.append("[VersionTruth] Could not parse DefaultAppVersion from bff/internal/usecase/services.go")
    elif sm.group(1) != truth["kmp_version"]:
        errors.append(
            f"[VersionLockstep] bff/internal/usecase/services.go DefaultAppVersion=\"{sm.group(1)}\" != VERSION_NAME={truth['kmp_version']}"
        )

    env_example = read_text("bff/.env.example")
    em = re.search(r"^APP_VERSION\s*=\s*([^\s#]+)", env_example, re.M)
    if not em:
        errors.append("[VersionTruth] Could not parse APP_VERSION from bff/.env.example")
    elif em.group(1) != truth["kmp_version"]:
        errors.append(
            f"[VersionLockstep] bff/.env.example APP_VERSION={em.group(1)} != VERSION_NAME={truth['kmp_version']}"
        )

    changelog = read_text("CHANGELOG.md")
    ch_kmp_m = re.search(r"^##\s+\[([0-9]+\.[0-9]+\.[0-9]+)\]", changelog, re.M)
    ch_bff_m = re.search(r"^##\s+(?:\[[0-9]+\.[0-9]+\.[0-9]+\]\s*/\s*)?\[bff/v([0-9]+\.[0-9]+\.[0-9]+)\]", changelog, re.M)
    if not ch_kmp_m:
        errors.append("[Changelog] Could not find KMP release heading `## [X.Y.Z]` in CHANGELOG.md")
    else:
        ch_kmp = ch_kmp_m.group(1)
        if ch_kmp != truth["kmp_version"]:
            errors.append(
                f"[Changelog] Latest KMP CHANGELOG.md entry is `[{ch_kmp}]`, expected `[{truth['kmp_version']}]` matching kmp/gradle.properties"
            )
    if ch_bff_m:
        truth["bff_version"] = ch_bff_m.group(1)
    else:
        bff_m = re.search(r"bff[@/]v([0-9]+\.[0-9]+\.[0-9]+)", changelog)
        truth["bff_version"] = bff_m.group(1) if bff_m else "0.0.0"

    symbols_json = json.loads(read_text("docs/codegraph/symbols.json"))
    truth["total_symbols"] = str(symbols_json["stats"]["total_symbols"])
    truth["total_symbols_fmt"] = f"{int(truth['total_symbols']):,}"

    # Count actual stateless Ui* Compose atoms in kmp/ui-atoms (excluding overlay & port files)
    atoms_dir = ROOT / "kmp/ui-atoms/src/commonMain/kotlin/dev/abeta/kmp/atoms/atoms"
    non_atom_ui_files = {"UiCelebrationBurst.kt", "UiImageRenderer.kt"}
    atom_names = sorted(
        p.stem for p in atoms_dir.glob("Ui*.kt") if p.name not in non_atom_ui_files
    )
    truth["ui_atom_count"] = str(len(atom_names))
    truth["ui_atom_names"] = ",".join(atom_names)
    return truth, errors


def check_storybook(truth: dict[str, str], errors: list[str]) -> None:
    intro_rel = "kmp/storybook/src/commonMain/kotlin/dev/abeta/kmp/storybook/IntroductionStory.kt"
    intro = read_text(intro_rel)
    for token in (
        f'Kotlin {truth["kotlin"]}',
        f'Compose {truth["compose-multiplatform"]}',
        f'v{truth["kmp_version"]}',
    ):
        if token not in intro:
            errors.append(f"[Storybook] {intro_rel} must display `{token}`")

    atoms_rel = "kmp/storybook/src/commonMain/kotlin/dev/abeta/kmp/storybook/AtomStories.kt"
    atoms = read_text(atoms_rel)
    expected_bom = f'v{truth["kmp_version"]} BOM'
    if expected_bom not in atoms:
        errors.append(f"[Storybook] {atoms_rel} must display `{expected_bom}`")

    # Ensure every public Ui* atom in kmp/ui-atoms is showcased in kmp/storybook
    storybook_src = ROOT / "kmp/storybook/src/commonMain/kotlin/dev/abeta/kmp/storybook"
    storybook_corpus = "\n".join(
        p.read_text(encoding="utf-8", errors="replace") for p in storybook_src.glob("*.kt")
    )
    for atom_name in truth["ui_atom_names"].split(","):
        if atom_name and atom_name not in storybook_corpus:
            errors.append(
                f"[StorybookCoverage] Public UI atom `{atom_name}` in kmp/ui-atoms is missing from kmp/storybook stories"
            )

    sb_html = read_text("kmp/storybook/src/wasmJsMain/resources/index.html")
    atom_count = truth["ui_atom_count"]
    if f"{atom_count} stateless atoms" not in sb_html or f"{atom_count} atoms" not in sb_html:
        errors.append(
            f"[Storybook] kmp/storybook/src/wasmJsMain/resources/index.html must reflect `{atom_count}` UI atoms"
        )


def check_required_anchors(truth: dict[str, str], errors: list[str]) -> None:
    kv = truth["kmp_version"]
    bv = truth["bff_version"]
    sym_fmt = truth["total_symbols_fmt"]

    must_have_kmp = [
        "llms.txt",
        "llms-full.txt",
        "README.md",
        "AGENTS.md",
        "CLAUDE.md",
        "GEMINI.md",
        "PRODUCT.md",
        "docs/site/index.html",
        ".impeccable/design.json",
        "wiki/Gradle-BOM-And-Catalog.md",
        ".cursor/rules/00-monorepo-core.mdc",
        "kmp/platforms/apple/Package.template.swift",
        "kmp/platforms/android/build.gradle.template.kts",
    ]
    for rel in must_have_kmp:
        if kv not in read_text(rel):
            errors.append(f"[DocsSync] {rel} is missing current KMP release version `{kv}`")

    must_have_bff = [
        "llms.txt",
        "llms-full.txt",
        "README.md",
        "AGENTS.md",
        "PRODUCT.md",
        "docs/site/index.html",
        ".cursor/rules/00-monorepo-core.mdc",
        ".cursor/rules/30-go-bff.mdc",
    ]
    for rel in must_have_bff:
        if f"bff@v{bv}" not in read_text(rel):
            errors.append(f"[DocsSync] {rel} is missing current Go BFF version `bff@v{bv}`")

    for rel in ("llms.txt", "llms-full.txt", "PRODUCT.md"):
        text = read_text(rel)
        if sym_fmt not in text and truth["total_symbols"] not in text:
            errors.append(
                f"[CodeGraphDocs] {rel} must reflect current CodeGraph symbol count `{sym_fmt}`"
            )

    for rel in ("llms.txt", "llms-full.txt", "PRODUCT.md", "docs/site/index.html"):
        text = read_text(rel)
        for label, rx_pat in (
            ("Kotlin", rf"Kotlin[\s*:`]+{re.escape(truth['kotlin'])}\b"),
            ("Gradle", rf"Gradle[\s*:`]+{re.escape(truth['gradle'])}\b"),
            ("Compose", rf"Compose(?:\s+Multiplatform)?[\s*:`(]+{re.escape(truth['compose-multiplatform'])}\b"),
        ):
            if not re.search(rx_pat, text):
                errors.append(f"[ToolchainDocs] {rel} missing current {label} version `{truth['kotlin'] if label == 'Kotlin' else truth['gradle'] if label == 'Gradle' else truth['compose-multiplatform']}`")

    dt_ver = truth["kotlinx-datetime"]
    for rel in ("llms-full.txt", "docs/gradle-bom-guide.md"):
        if f"DateTime `{dt_ver}`" not in read_text(rel):
            errors.append(f"[ToolchainDocs] {rel} must list DateTime `{dt_ver}` matching libs.versions.toml")

    # Verify live UI atom count matches kmp/ui-atoms across core docs, llms*.txt & portal
    ac = truth["ui_atom_count"]
    for rel in (
        "README.md",
        "PRODUCT.md",
        "AGENTS.md",
        "CLAUDE.md",
        "GEMINI.md",
        "llms.txt",
        "llms-full.txt",
        "docs/architecture.md",
        "wiki/Home.md",
        "wiki/Atomic-Design-System.md",
    ):
        if not re.search(rf"\b{re.escape(ac)}\b", read_text(rel)):
            errors.append(
                f"[AtomCountDocs] {rel} must reflect current stateless Compose UI atom count `{ac}`"
            )
    portal_html = read_text("docs/site/index.html")
    if f"<dt>Compose Atoms</dt><dd class=\"spec-value\">{ac}</dd>" not in portal_html:
        errors.append(
            f"[AtomCountDocs] docs/site/index.html spec-strip must show `{ac}` Compose Atoms"
        )


def check_portal_and_impeccable(truth: dict[str, str], errors: list[str]) -> None:
    html = read_text("docs/site/index.html")
    refs = sorted(set(re.findall(r"\./assets/screenshots/[a-zA-Z0-9_.-]+", html)))
    for ref in refs:
        asset_path = ROOT / "docs" / ref[2:]
        if not asset_path.is_file():
            errors.append(f"[PortalAsset] docs/site/index.html references missing asset `{ref}`")

    for req in ("PRODUCT.md", "DESIGN.md", ".impeccable/design.json"):
        if not (ROOT / req).is_file():
            errors.append(f"[Impeccable] Missing required design context file `{req}`")

    sidecar_text = read_text(".impeccable/design.json")
    try:
        json.loads(sidecar_text)
    except json.JSONDecodeError as exc:
        errors.append(f"[Impeccable] .impeccable/design.json is invalid JSON: {exc}")
    kv = truth["kmp_version"]
    if f"v{kv}" not in sidecar_text or f"bom:{kv}" not in sidecar_text:
        errors.append(f"[Impeccable] .impeccable/design.json component examples must reference `v{kv}` and `bom:{kv}`")


def check_repo_stale_references(truth: dict[str, str], errors: list[str]) -> None:
    tracked = subprocess.check_output(["git", "-C", str(ROOT), "ls-files"], text=True).splitlines()
    kv_t = parse_semver(truth["kmp_version"])
    bv_t = parse_semver(truth["bff_version"])
    kt_t = parse_semver(truth["kotlin"])
    cm_t = parse_semver(truth["compose-multiplatform"])
    gr_t = parse_semver(truth["gradle"])
    dk_t = parse_semver(truth["dokka"])
    ktor_t = parse_semver(truth["ktor"])
    gl_t = parse_semver(truth["go_libs"])

    kit_coord_rx = re.compile(
        r"(?:io\.github\.abeta-dev:(?:bom|dependencies|\*|[a-z-]+):|"
        r'Abeta-dev/kmp-spm["` ]+(?:·|&middot;|from:\s*"|`|)\s*|'
        r'from:\s*"|'
        r"version_override`:\s*\*\*`|"
        r"version-pill\">v|"
        r"ds-badge-emerald\">v|"
        r"git tag -a v|git push origin v)"
        r"(0\.[1-9][0-9]*\.[0-9]+)"
    )
    bff_ver_rx = re.compile(r"(?:bff[@/]v|Release Go[^\n]*v|/@v/v)(0\.[1-9][0-9]*\.[0-9]+)")
    kotlin_rx = re.compile(r"Kotlin\s+(2\.[0-9]+\.[0-9]+)")
    compose_rx = re.compile(r"Compose(?:\s+Multiplatform|\s+Material3)?\s+(1\.[0-9]+\.[0-9]+)")
    gradle_rx = re.compile(r"Gradle\s+([89]\.[0-9]+(?:\.[0-9]+)?)")
    dokka_rx = re.compile(r"Dokka[^\n]{0,20}(2\.[0-9]+\.[0-9]+)")
    ktor_rx = re.compile(r"Ktor\s+(3\.[0-9]+\.[0-9]+)")
    golibs_rx = re.compile(r"go-libs[@\s]+v?(0\.[0-9]+\.[0-9]+)")
    flat_bcv_rx = re.compile(
        r"api/(?:<module>|analytics|core|state|database|design-tokens|sdui-contracts|"
        r"ui-atoms|action-engine|network|sdui-layout|watch-companion)\.api"
    )
    stale_misc_rx = re.compile(r"vertical-[a-z]+-mobile\.png|compileSdk\s*=?\s*36\b|all\s+8\s+(?:KMP\s+)?targets")

    for rel in tracked:
        if rel == "CHANGELOG.md" or rel.startswith("docs/codegraph/"):
            continue
        is_target = (
            rel.endswith((".md", ".mdc", ".txt"))
            or rel in ("docs/site/index.html", ".impeccable/design.json")
            or rel.startswith("kmp/platforms/")
        )
        if not is_target:
            continue
        text = read_text(rel)
        for lineno, line in enumerate(text.splitlines(), 1):
            if "added in v0.7.0 / bff@v0.9.0" in line:
                continue
            for m in kit_coord_rx.finditer(line):
                found = m.group(1)
                if parse_semver(found) < kv_t:
                    errors.append(
                        f"[StaleVersion] {rel}:{lineno} references older kit coordinate `{found}` (current `{truth['kmp_version']}`)"
                    )
            for m in bff_ver_rx.finditer(line):
                found = m.group(1)
                if parse_semver(found) < bv_t:
                    errors.append(
                        f"[StaleVersion] {rel}:{lineno} references older BFF version `v{found}` (current `v{truth['bff_version']}`)"
                    )
            for label, rx, target_t, target_s in (
                ("Kotlin", kotlin_rx, kt_t, truth["kotlin"]),
                ("Compose", compose_rx, cm_t, truth["compose-multiplatform"]),
                ("Gradle", gradle_rx, gr_t, truth["gradle"]),
                ("Dokka", dokka_rx, dk_t, truth["dokka"]),
                ("Ktor", ktor_rx, ktor_t, truth["ktor"]),
                ("go-libs", golibs_rx, gl_t, truth["go_libs"]),
            ):
                for m in rx.finditer(line):
                    found = m.group(1)
                    if parse_semver(found) < target_t:
                        errors.append(
                            f"[StaleToolchain] {rel}:{lineno} references older {label} `{found}` (current `{target_s}`)"
                        )
            if flat_bcv_rx.search(line):
                errors.append(
                    f"[StaleBCVPath] {rel}:{lineno} uses obsolete flat `api/<module>.api` path; use `api/jvm/<module>.api`"
                )
            misc_m = stale_misc_rx.search(line)
            if misc_m:
                errors.append(f"[StaleReference] {rel}:{lineno} contains stale reference `{misc_m.group(0)}`")


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify docs, Storybook, llms*.txt, and version freshness.")
    parser.add_argument("--quiet", action="store_true", help="Only emit errors on failure.")
    args = parser.parse_args()

    truth, errors = load_source_of_truth()
    if not errors:
        check_storybook(truth, errors)
        check_required_anchors(truth, errors)
        check_portal_and_impeccable(truth, errors)
        check_repo_stale_references(truth, errors)

    if errors:
        print("FAILED: Docs, Storybook, llms*.txt & Version Freshness Guardrail found violations:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    if not args.quiet:
        print(
            "PASSED: Docs, Storybook, llms*.txt & Version Freshness Guardrail succeeded "
            f"(KMP v{truth['kmp_version']}, BFF bff@v{truth['bff_version']}, "
            f"Kotlin {truth['kotlin']}, Compose {truth['compose-multiplatform']}, "
            f"Gradle {truth['gradle']}, CodeGraph {truth['total_symbols_fmt']} symbols)."
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
