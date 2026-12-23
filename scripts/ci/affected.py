#!/usr/bin/env python3
"""Lists what a branch must build and test, from the files it changed.

    scripts/ci/affected.py                    compare with origin/main (plus uncommitted files)
    scripts/ci/affected.py --base <ref>       compare with another branch
    scripts/ci/affected.py --files a.cpp ...  use these files instead of git

Prints GitHub Actions outputs (key=value):
    modules  libraries whose tests must run: the changed ones and those that depend on them
    apps     true when the CLI, the desktop app or the shared build files changed
    android  true when the Android app, the shared Kotlin (shared/) or bridge/ changed
    pc       true when the Compose PC app (apps/pc), the shared Kotlin, or a library that its native code links
             (bridge/, audio/ and what they depend on) changed

The dependencies are read from the CMake files, so a new library needs no change here.
Pull requests into main do not use this: they always test everything.
"""

import argparse
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ALIAS = re.compile(r"add_library\(\s*muffledduck::(\w+)\s+ALIAS")
REFERENCE = re.compile(r"muffledduck::(\w+)")
TEST_CALL = re.compile(r"^md_add_module_tests\(\s*(\w+)([^)]*)\)", re.MULTILINE)

NO_BUILD = ("docs/", ".claude/")
ANDROID = ("android/", "scripts/android/")
SHARED = ("shared/",)  # Kotlin compiled by the phone's build and by the PC's
BRIDGE = "bridge"  # a library that both apps' native code is made of
PC = ("apps/pc/",)  # a Gradle build of its own; tested before APPS
PC_NATIVE = "apps/pc/native"  # its CMake files name the libraries that the PC app links
APPS = ("apps/",)


def cmake_text(directory: Path) -> str:
    files = sorted(directory.rglob("CMakeLists.txt"))
    return "\n".join(re.sub(r"#.*", "", f.read_text(encoding="utf-8")) for f in files)


def libraries() -> dict[str, str]:
    """Top-level library folder -> its CMake text."""
    texts = {d.name: cmake_text(d) for d in ROOT.iterdir() if (d / "CMakeLists.txt").is_file()}
    return {name: text for name, text in texts.items() if ALIAS.search(text)}


def dependencies(libs: dict[str, str]) -> tuple[dict[str, set[str]], dict[str, set[str]]]:
    """Folders each library links to, and folders each library's tests link to."""
    owner = {alias: name for name, text in libs.items() for alias in ALIAS.findall(text)}

    def folders(text: str) -> set[str]:
        return {owner[alias] for alias in REFERENCE.findall(text) if alias in owner}

    tests = cmake_text(ROOT / "tests")
    return (
        {name: folders(text) - {name} for name, text in libs.items()},
        {name: folders(arguments) for name, arguments in TEST_CALL.findall(tests)},
    )


def linked_by(directory: Path, libs: dict[str, str], library_deps: dict[str, set[str]]) -> set[str]:
    """Folders of the libraries that a program's CMake files link to, directly or not."""
    owner = {alias: name for name, text in libs.items() for alias in ALIAS.findall(text)}
    linked = {owner[alias] for alias in REFERENCE.findall(cmake_text(directory)) if alias in owner}
    while True:
        more = set().union(*(library_deps[name] for name in linked)) - linked
        if not more:
            return linked
        linked |= more


def affected(files: list[str]) -> dict[str, str]:
    libs = libraries()
    library_deps, test_deps = dependencies(libs)
    pc_links = linked_by(ROOT / PC_NATIVE, libs, library_deps)
    changed: set[str] = set()
    everything = apps = android = pc = False

    for file in files:
        parts = file.split("/")
        if file.startswith(NO_BUILD) or file.endswith(".md"):
            continue
        if parts[0] == BRIDGE:
            android = True  # and its tests, and pc, as for any library the PC app links
        if file.startswith(SHARED):
            android = pc = True
        elif file.startswith(ANDROID):
            android = True
        elif file.startswith(PC):
            pc = True
        elif file.startswith(APPS):
            apps = True
        elif parts[0] in libs:
            changed.add(parts[0])
            pc = pc or parts[0] in pc_links
        elif parts[0] == "tests" and len(parts) > 2 and parts[1] in test_deps:
            changed.add(parts[1])
        elif file.startswith("tests/golden/"):
            changed.add("engine")
        else:  # build files, CI, shared test helpers, anything unknown: be safe
            everything = True

    # Add the libraries that depend on a changed one, until nothing new is found.
    reached = set(changed)
    while True:
        more = {name for name, deps in library_deps.items() if deps & reached} - reached
        if not more:
            break
        reached |= more

    # tests/<module> changed on its own: `changed` holds it even if no library links to it.
    modules = [m for m in sorted(test_deps) if everything or m in reached or test_deps[m] & reached]
    return {
        "modules": " ".join(modules),
        "apps": str(apps or everything).lower(),
        "android": str(android).lower(),
        "pc": str(pc).lower(),
    }


def git(*arguments: str) -> list[str]:
    result = subprocess.run(["git", *arguments], cwd=ROOT, check=True, capture_output=True, encoding="utf-8")
    return [line for line in result.stdout.splitlines() if line]


def changed_files(base: str) -> list[str]:
    # --no-renames: a file moved from one library to another counts for both.
    merge_base = git("merge-base", base, "HEAD")[0]
    tracked = git("diff", "--name-only", "--no-renames", merge_base)
    return tracked + git("ls-files", "--others", "--exclude-standard")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="origin/main")
    parser.add_argument("--files", nargs="*")
    arguments = parser.parse_args()
    files = changed_files(arguments.base) if arguments.files is None else arguments.files
    for key, value in affected(files).items():
        print(f"{key}={value}")


if __name__ == "__main__":
    main()
