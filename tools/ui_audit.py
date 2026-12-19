#!/usr/bin/env python3
"""
Botova static UI + animation audit.

This is a STATIC code scan (Python). It does not run the Android app, click real
buttons, or start an emulator. It reads the Kotlin sources and reports:
  1. Every AnimKit animation entry point, its call count, and whether it honours
     reduced motion.
  2. Every setOnClickListener in app code, split into animated / raw.
  3. UI pack modes and tokens.
  4. Simple error checks (bracket balance, hard-coded colors that bypass UI packs,
     TODO/FIXME markers).
Writes docs/ui-audit-report.md and prints a summary.
"""
import collections
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app/src/main/java/com/botova/browser")
ANIM_FILE = os.path.join(SRC, "AnimKit.kt")
REPORT = os.path.join(ROOT, "docs/ui-audit-report.md")


def read(path):
    with open(path, "r", encoding="utf-8") as fh:
        return fh.read()


def bracket_balance(text):
    depth = paren = bracket = 0
    i = 0
    n = len(text)
    while i < n:
        c = text[i]
        if text.startswith("//", i):
            j = text.find("\n", i)
            i = n if j < 0 else j
            continue
        if text.startswith("/*", i):
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if c == '"':
            if text.startswith('"""', i):
                j = text.find('"""', i + 3)
                i = n if j < 0 else j + 3
                continue
            i += 1
            while i < n and text[i] != '"':
                if text[i] == "\\":
                    i += 1
                i += 1
            i += 1
            continue
        if c == "'":
            i += 1
            while i < n and text[i] != "'":
                if text[i] == "\\":
                    i += 1
                i += 1
            i += 1
            continue
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
        elif c == "(":
            paren += 1
        elif c == ")":
            paren -= 1
        elif c == "[":
            bracket += 1
        elif c == "]":
            bracket -= 1
        i += 1
    return depth, paren, bracket


def animkit_inventory():
    text = read(ANIM_FILE)
    funcs = re.findall(r"^\s*fun (\w+)\s*\(", text, re.M)
    out = []
    for fn in funcs:
        m = re.search(r"fun " + re.escape(fn) + r"\s*\([^)]*\)[^{]*\{", text, re.S)
        if not m:
            continue
        start = m.end()
        body = text[start:start + 900]
        guarded = "reducedMotionEnabled" in body
        out.append((fn, guarded))
    return out


def main():
    files = sorted(f for f in os.listdir(SRC) if f.endswith(".kt"))
    anim_funcs = [fn for fn, _ in animkit_inventory()]
    anim_funcs = [f for f in anim_funcs if f not in ("syncReducedMotion", "applyTransientMotionBlur",
                                                    "clearMotionBlur", "setBackdropBlur", "runStagger")]
    anim_funcs.append("animateTap") if "animateTap" not in anim_funcs else None
    calls = collections.Counter()
    click_events = []
    per_file = []
    hardcoded_colors = collections.Counter()
    todos = []
    balance_errors = []

    for f in files:
        path = os.path.join(SRC, f)
        text = read(path)
        lines = text.split("\n")
        bal = bracket_balance(text)
        if bal != (0, 0, 0):
            balance_errors.append((f, bal))
        for fn in anim_funcs:
            calls[fn] += len(re.findall(r"\b" + re.escape(fn) + r"\s*\(", text))
        color_scan_text = text
        if f == "PrefsManager.kt":
            # AccentOption values are intentional user-selectable accent swatches,
            # not active view colors that bypass the runtime UI pack.
            swatches = re.search(r"enum class AccentOption\b[\s\S]*?\n\}", text)
            if swatches:
                color_scan_text = text[:swatches.start()] + text[swatches.end():]
        hardcoded_colors[f] = len(re.findall(r"Color\.parseColor\(", color_scan_text))
        for idx, line in enumerate(lines, 1):
            if "TODO" in line or "FIXME" in line or "XXX" in line:
                todos.append((f, idx, line.strip()[:110]))
            if "setOnClickListener" in line and "setOnClickListener(null)" not in line and "return@setOnClickListener" not in line:
                # Look at the following 10 lines for an animation call.
                window = "\n".join(lines[max(0, idx - 1): min(len(lines), idx + 10)])
                animated = any(re.search(r"\b" + re.escape(fn) + r"\s*\(", window) for fn in anim_funcs)
                click_events.append((f, idx, line.strip()[:120], animated))

    total = len(click_events)
    animated_n = sum(1 for e in click_events if e[3])
    raw = [e for e in click_events if not e[3]]

    by_file = collections.Counter(e[0] for e in click_events)
    anim_by_file = collections.Counter(e[0] for e in click_events if e[3])
    for f in files:
        per_file.append((f, by_file[f], anim_by_file[f], by_file[f] - anim_by_file[f]))

    inv = animkit_inventory()

    out = []
    out.append("# Botova UI & Animation Audit (static)\n")
    out.append("This report comes from a **Python static scan** of `app/src/main/java/com/botova/browser/*.kt`.")
    out.append("It does **not** run the Android app or click buttons on a device or emulator.\n")
    out.append("## 1. Animation entry points (AnimKit)\n")
    out.append("| Function | Calls in app code | Honours reduced motion |")
    out.append("|---|---:|---|")
    for fn, guarded in inv:
        if fn in ("syncReducedMotion", "applyTransientMotionBlur", "clearMotionBlur", "setBackdropBlur", "runStagger"):
            continue
        out.append(f"| `{fn}` | {calls.get(fn, 0)} | {'yes' if guarded else 'no'} |")
    out.append("")
    unguarded = [fn for fn, g in inv if not g and fn not in
                 ("syncReducedMotion", "applyTransientMotionBlur", "clearMotionBlur", "setBackdropBlur", "runStagger")]
    out.append(f"AnimKit functions without a reduced-motion guard: {', '.join(unguarded) if unguarded else 'none'}\n")

    out.append("## 2. Click listeners vs animation coverage\n")
    cover = (animated_n / total * 100.0) if total else 0.0
    out.append(f"- Total `setOnClickListener` sites: **{total}**")
    out.append(f"- With an animation call inside the next 10 lines: **{animated_n}** ({cover:.1f}%)")
    out.append(f"- Without animation nearby: **{len(raw)}** ({100.0 - cover:.1f}%)\n")
    out.append("| File | Listeners | Animated | Raw |")
    out.append("|---|---:|---:|---:|")
    for f, t, a, r in sorted(per_file, key=lambda x: -x[1]):
        if t:
            out.append(f"| `{f}` | {t} | {a} | {r} |")
    out.append("")
    out.append("### Raw listeners (no animation in the next 10 lines)\n")
    if raw:
        for f, idx, line, _ in raw:
            out.append(f"- `{f}:{idx}` — `{line}`")
    else:
        out.append("None.")
    out.append("")

    out.append("## 3. UI packs / modes\n")
    spec = read(os.path.join(SRC, "UiThemeSpec.kt"))
    for name in ("CLASSIC", "DEVELOPER", "MINIMAL"):
        m = re.search(r"val " + name + r" = UiThemeSpec\((.*?)\n        \)", spec, re.S)
        block = m.group(1) if m else ""
        def field(key):
            fm = re.search(key + r'\s*=\s*"([^"]*)"', block)
            return fm.group(1) if fm else "(default)"
        def num(key):
            nm = re.search(key + r"\s*=\s*([0-9.]+)f", block)
            return nm.group(1) if nm else "1.0"
        out.append(f"- **{name}**: toolbar={field('toolbarPosition')}, menu={field('menuStyle')}, "
                   f"settings={field('settingsStyle')}, descriptions={field('showDescriptions')}, "
                   f"pinDevTools={field('pinDevTools')}, radius={num('radiusScale')}x, "
                   f"density={num('densityScale')}x, text={num('textScale')}x")
    out.append("")

    out.append("## 4. Static error checks\n")
    out.append(f"- Kotlin files scanned: **{len(files)}**")
    out.append(f"- Bracket-balance failures: **{len(balance_errors)}**")
    for f, bal in balance_errors:
        out.append(f"  - `{f}` braces/parens/brackets: {bal}")
    out.append(f"- `TODO`/`FIXME`/`XXX` markers: **{len(todos)}**")
    for f, idx, line in todos:
        out.append(f"  - `{f}:{idx}` — {line}")
    total_hard = sum(hardcoded_colors.values())
    out.append(f"- UI-pack-bypassing `Color.parseColor(...)` calls: **{total_hard}**")
    out.append("- Intentional AccentOption color swatches in PrefsManager.kt are excluded; they are explicit user-selectable presets.")
    for f, n in hardcoded_colors.most_common():
        if n:
            out.append(f"  - `{f}`: {n}")
    out.append("")
    out.append("## 5. Limits\n")
    out.append("- This is a static scan only. Build and unit-test results are in `docs/build-report.md`.")
    out.append("- Nothing here proves a button works at runtime. Device/emulator input testing is still needed.")
    out.append("- 'Animated' means an `AnimKit` call appears within 10 lines of the listener in source; it does not prove the branch runs.")

    os.makedirs(os.path.dirname(REPORT), exist_ok=True)
    with open(REPORT, "w", encoding="utf-8") as fh:
        fh.write("\n".join(out) + "\n")

    print(f"files={len(files)} clicks={total} animated={animated_n} raw={len(raw)} "
          f"animkit_calls={sum(calls.values())} unguarded={len(unguarded)} balance_errors={len(balance_errors)} "
          f"todos={len(todos)} hardcoded_colors={total_hard}")
    print("report:", os.path.relpath(REPORT, ROOT))
    if total_hard:
        print("ERROR: runtime UI-pack bypass colors must use UiKit palette tokens.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
