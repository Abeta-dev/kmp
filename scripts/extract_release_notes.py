#!/usr/bin/env python3
"""Extract structured release notes for a vX.Y.Z or bff/vX.Y.Z tag from CHANGELOG.md.

Used by .github/workflows/release.yml so GitHub Releases publish full release notes
plus zero-auth install snippets rather than raw commit lists alone.
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def extract_section(changelog: str, tag: str) -> tuple[str | None, str, str]:
    is_bff = tag.startswith("bff/v")
    ver = tag[len("bff/v") :] if is_bff else tag.lstrip("v")

    headings = list(re.finditer(r"^##\s+\[([^\n]+)$", changelog, re.M))
    matched_idx = None
    for idx, match in enumerate(headings):
        header_line = match.group(0)
        if is_bff and f"[bff/v{ver}]" in header_line:
            matched_idx = idx
            break
        if not is_bff and f"[{ver}]" in header_line:
            matched_idx = idx
            break

    if matched_idx is None:
        return None, ver, "bff" if is_bff else "kmp"

    start = headings[matched_idx].end()
    end = headings[matched_idx + 1].start() if matched_idx + 1 < len(headings) else len(changelog)
    body = changelog[start:end].strip()
    body = re.sub(r"\n+---\s*$", "", body).strip()
    return body, ver, "bff" if is_bff else "kmp"


def build_footer(tag: str, ver: str, kind: str) -> str:
    if kind == "bff":
        return (
            "\n\n---\n\n"
            "### Install & Verification\n\n"
            "```bash\n"
            f"go get github.com/abeta-dev/kmp/bff@v{ver}\n"
            "```\n\n"
            f"- **Go Module Proxy**: https://pkg.go.dev/github.com/abeta-dev/kmp/bff@v{ver}\n"
            "- **Portal & Live WasmJS Storybook**: https://abeta-dev.github.io/kmp/\n"
            "- **LLM Context**: https://abeta-dev.github.io/kmp/llms.txt · https://abeta-dev.github.io/kmp/llms-full.txt\n"
        )
    return (
        "\n\n---\n\n"
        "### Zero-Auth Install Channels\n\n"
        "```kotlin\n"
        f'implementation(platform("io.github.abeta-dev:bom:{ver}"))\n'
        'implementation("io.github.abeta-dev:sdui-layout")\n'
        "```\n\n"
        "```swift\n"
        f'.package(url: "https://github.com/Abeta-dev/kmp-spm", from: "{ver}")\n'
        "```\n\n"
        f"- **Maven Central (`13` artifacts incl. `11` native `*-android` `.aar`s)**: `io.github.abeta-dev:*:{ver}`\n"
        f"- **Apple SwiftPM Mirror (`4` products)**: https://github.com/Abeta-dev/kmp-spm/releases/tag/{ver}\n"
        "- **Portal, 20-Story WasmJS Storybook & 11 Dokka v2 Sites**: https://abeta-dev.github.io/kmp/\n"
        "- **LLM Context**: https://abeta-dev.github.io/kmp/llms.txt · https://abeta-dev.github.io/kmp/llms-full.txt\n"
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Extract GitHub Release notes from CHANGELOG.md.")
    parser.add_argument("--tag", required=True, help="Release tag (e.g., v0.10.0 or bff/v0.11.0)")
    parser.add_argument("--out", required=True, help="Output markdown path")
    args = parser.parse_args()

    changelog = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    section, ver, kind = extract_section(changelog, args.tag)
    if not section:
        print(f"WARNING: No CHANGELOG.md entry found for {args.tag}", file=sys.stderr)
        return 1

    header = (
        f"## Abeta SDUI Go BFF `v{ver}` (`{args.tag}`)\n\n"
        if kind == "bff"
        else f"## Abeta KMP Kit `v{ver}`\n\n"
    )
    full_notes = header + section + build_footer(args.tag, ver, kind)
    out_path = pathlib.Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_text(full_notes, encoding="utf-8")
    print(f"Wrote release notes for {args.tag} to {out_path} ({len(full_notes)} bytes)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
