#!/usr/bin/env python3
"""Writes the backend test results and code coverage as a Markdown table (CI phase 4).

    python3 .github/scripts/test-summary.py backend/build >> "$GITHUB_STEP_SUMMARY"

Reads the JUnit XML files Gradle writes (build/test-results/test/*.xml) and the JaCoCo XML report
(build/reports/jacoco/test/jacocoTestReport.xml). Standard library only. Prints a note instead of failing
when a report is missing, so the summary never hides the real error of an earlier step.
"""
import glob
import os
import sys
import xml.etree.ElementTree as ET


def test_rows(build_dir):
    rows, totals = [], [0, 0, 0, 0, 0.0]
    for path in sorted(glob.glob(os.path.join(build_dir, "test-results", "test", "*.xml"))):
        suite = ET.parse(path).getroot()
        tests, failures, errors, skipped = (int(suite.get(k, 0)) for k in ("tests", "failures", "errors", "skipped"))
        seconds = float(suite.get("time", 0))
        name = suite.get("name", "?").replace("ph.civiccare.", "")
        status = "❌" if failures or errors else "✅"
        rows.append(f"| {status} | `{name}` | {tests} | {failures + errors} | {skipped} | {seconds:.1f}s |")
        for i, value in enumerate((tests, failures + errors, skipped, 0, seconds)):
            totals[i] += value
    return rows, totals


def coverage(build_dir):
    path = os.path.join(build_dir, "reports", "jacoco", "test", "jacocoTestReport.xml")
    if not os.path.exists(path):
        return None
    report = ET.parse(path).getroot()
    result = {}
    for counter in report.findall("counter"):  # top-level counters are the totals for the whole project
        missed, covered = int(counter.get("missed")), int(counter.get("covered"))
        result[counter.get("type")] = (covered, missed + covered)
    return result


def main():
    sys.stdout.reconfigure(encoding="utf-8")  # the summary uses ✅ / ❌, whatever the console's encoding
    build_dir = sys.argv[1] if len(sys.argv) > 1 else "backend/build"
    rows, (tests, failed, skipped, _, seconds) = test_rows(build_dir)
    print("## Phase 4 · Backend tests\n")
    if not rows:
        print("_No test results were found (the tests did not run; see the step log)._\n")
    else:
        print(f"**{tests} tests: {tests - failed - skipped} passed, {failed} failed, {skipped} skipped** "
              f"({seconds:.0f}s)\n")
        print("| | Test class | Tests | Failed | Skipped | Time |")
        print("|---|---|---:|---:|---:|---:|")
        print("\n".join(rows))
        print()

    cov = coverage(build_dir)
    print("## Code coverage (JaCoCo)\n")
    if not cov:
        print("_No coverage report was found._\n")
        return
    print("| Measure | Covered | Total | % |")
    print("|---|---:|---:|---:|")
    for kind, label in (("LINE", "Lines"), ("BRANCH", "Branches"), ("METHOD", "Methods"), ("CLASS", "Classes")):
        if kind in cov:
            covered, total = cov[kind]
            pct = 100.0 * covered / total if total else 0.0
            print(f"| {label} | {covered} | {total} | {pct:.1f}% |")
    print("\nThe full HTML report is attached to this run as the **coverage-report** artifact.\n")


if __name__ == "__main__":
    main()
