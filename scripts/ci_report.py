#!/usr/bin/env python3
"""Turn test and lint results into a job summary and annotations on the failing lines.

Reporting only: Gradle and ci-android-tests.sh decide whether the job passes.
"""
import argparse
import os
import re
import xml.etree.ElementTree as ElementTree
from dataclasses import dataclass
from pathlib import Path

INSTRUMENTATION_OUTCOMES = {"0": "passed", "-3": "skipped", "-4": "skipped"}
MAX_TRACE_LINES = 25


@dataclass
class Result:
    cls: str
    name: str
    status: str
    seconds: float = 0.0
    message: str = ""
    trace: str = ""

    @property
    def title(self):
        return f"{self.cls.rsplit('.', 1)[-1]}.{self.name}"


def read_junit(directory):
    results = []
    for path in sorted(Path(directory).rglob("TEST-*.xml")):
        for case in ElementTree.parse(path).getroot().iter("testcase"):
            failure = case.find("failure") if case.find("failure") is not None else case.find("error")
            result = Result(case.get("classname", ""), case.get("name", ""), "passed", float(case.get("time") or 0))
            if failure is not None:
                result.status = "failed"
                result.trace = failure.text or ""
                result.message = failure.get("message") or result.trace.split("\n", 1)[0]
            elif case.find("skipped") is not None:
                result.status = "skipped"
            results.append(result)
    return results


def read_instrumentation(path):
    """Reads `am instrument -r` output. A test that started and never ended counts as failed."""
    results, fields, key, running, crash = [], {}, None, None, ""
    for line in Path(path).read_text(errors="replace").splitlines():
        if match := re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line):
            key = match[1]
            fields[key] = match[2]
        elif match := re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line):
            result = Result(fields.get("class", ""), fields.get("test", ""), "failed")
            if match[1] == "1":
                running = result
            else:
                running = None
                result.status = INSTRUMENTATION_OUTCOMES.get(match[1], "failed")
                result.trace = fields.get("stack", "")
                result.message = result.trace.split("\n", 1)[0]
                results.append(result)
            fields, key = {}, None
        elif line.startswith("INSTRUMENTATION_"):
            key = None
            if match := re.match(r"INSTRUMENTATION_RESULT: (?:shortMsg|longMsg)=(.*)", line):
                crash = crash or match[1]
        elif key:
            fields[key] += "\n" + line
    if running:
        running.message = crash or "The test did not finish"
        results.append(running)
    return results


def escape(text, *, attribute=False):
    text = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    return text.replace(":", "%3A").replace(",", "%2C") if attribute else text


def annotation(result, root):
    location = ""
    # The first frame inside the test's own file is the line a person wants to see.
    simple_name = result.cls.rsplit(".", 1)[-1].split("$", 1)[0]
    if match := re.search(re.escape(result.cls) + r"[.$].*?\((\w+\.kt):(\d+)\)", result.trace):
        if source := next(Path(root).glob(f"native-android/app/src/*/java/**/{match[1]}"), None):
            location = f"file={source.relative_to(root)},line={match[2]},"
    elif source := next(Path(root).glob(f"native-android/app/src/*/java/**/{simple_name}.kt"), None):
        location = f"file={source.relative_to(root)},"
    return f"::error {location}title={escape(result.title, attribute=True)}::{escape(result.message or 'Test failed')}"


def markdown(title, results):
    if not results:
        return f"### ⚠️ {title}: no results\n\nThe tests did not run. See the job log.\n"
    count = {status: sum(result.status == status for result in results) for status in ("failed", "passed", "skipped")}
    parts = [f"{number} {status}" for status, number in count.items() if number]
    lines = [f"### {'❌' if count['failed'] else '✅'} {title}: {', '.join(parts)}", ""]
    for result in results:
        if result.status == "failed":
            trace = "\n".join((result.trace or result.message).strip().splitlines()[:MAX_TRACE_LINES])
            lines += [f"<details open><summary><code>{result.title}</code></summary>", "", "```", trace, "```", "", "</details>", ""]
    slowest = sorted((result for result in results if result.seconds >= 1), key=lambda result: -result.seconds)[:10]
    if slowest:
        lines += ["<details><summary>Slowest tests</summary>", "", "| Time | Test |", "|---:|---|"]
        lines += [f"| {result.seconds:.1f} s | `{result.title}` |" for result in slowest]
        lines += ["", "</details>", ""]
    return "\n".join(lines)


def report_lint(path, root):
    for issue in ElementTree.parse(path).getroot().iter("issue"):
        if issue.get("severity") not in ("Error", "Fatal"):
            continue
        location = issue.find("location")
        where = ""
        if location is not None:
            where = f"file={os.path.relpath(location.get('file', ''), root)},line={location.get('line') or 1},"
        print(f"::error {where}title=Lint {issue.get('id')}::{escape(issue.get('message', ''))}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--title", default="Tests")
    parser.add_argument("--junit", type=Path)
    parser.add_argument("--instrumentation", type=Path)
    parser.add_argument("--lint", type=Path)
    options = parser.parse_args()
    root = Path.cwd()
    if options.lint and options.lint.is_file():
        report_lint(options.lint, root)
    if options.junit or options.instrumentation:
        results = read_junit(options.junit) if options.junit else []
        if options.instrumentation and options.instrumentation.is_file():
            results += read_instrumentation(options.instrumentation)
        for result in results:
            if result.status == "failed":
                print(annotation(result, root))
        text = markdown(options.title, results)
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            with open(summary, "a") as output:
                output.write(text + "\n")
        else:
            print(text)


if __name__ == "__main__":
    main()
