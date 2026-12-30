import contextlib
import io
import tempfile
import unittest
from pathlib import Path

import ci_report

JUNIT = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="com.voyagerfiles.data.FooTest" tests="3" skipped="1" failures="1" errors="0" time="3.5">
  <testcase name="passes" classname="com.voyagerfiles.data.FooTest" time="0.5"/>
  <testcase name="skips" classname="com.voyagerfiles.data.FooTest" time="0"><skipped/></testcase>
  <testcase name="fails" classname="com.voyagerfiles.data.FooTest" time="3.0">
    <failure message="expected:&lt;1&gt; but was:&lt;2&gt;" type="java.lang.AssertionError">java.lang.AssertionError: expected:&lt;1&gt; but was:&lt;2&gt;
\tat org.junit.Assert.fail(Assert.java:89)
\tat com.voyagerfiles.data.FooTest.fails(FooTest.kt:42)
</failure>
  </testcase>
</testsuite>
"""


def status(name, code, stack=""):
    lines = [f"INSTRUMENTATION_STATUS: class=com.voyagerfiles.ui.BarTest", f"INSTRUMENTATION_STATUS: test={name}"]
    if stack:
        lines.append(f"INSTRUMENTATION_STATUS: stack={stack}")
    return "\n".join(lines + [f"INSTRUMENTATION_STATUS_CODE: {code}"]) + "\n"


class CiReportTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        source = self.root / "native-android/app/src/test/java/com/voyagerfiles/data/FooTest.kt"
        source.parent.mkdir(parents=True)
        source.write_text("")

    def write(self, name, text):
        path = self.root / name
        path.write_text(text)
        return path

    def test_reads_every_junit_outcome(self):
        self.write("TEST-foo.xml", JUNIT)
        results = ci_report.read_junit(self.root)
        self.assertEqual(["passed", "skipped", "failed"], [result.status for result in results])
        self.assertEqual("expected:<1> but was:<2>", results[2].message)

    def test_reads_instrumentation_pass_failure_and_assumption(self):
        text = status("ok", 1) + status("ok", 0) + status("bad", 1)
        text += status("bad", -2, "java.lang.AssertionError: nope\n\tat com.voyagerfiles.ui.BarTest.bad(BarTest.kt:7)")
        text += status("skip", 1) + status("skip", -4)
        results = ci_report.read_instrumentation(self.write("instrumentation.txt", text))
        self.assertEqual([("ok", "passed"), ("bad", "failed"), ("skip", "skipped")], [(r.name, r.status) for r in results])
        self.assertEqual("java.lang.AssertionError: nope", results[1].message)
        self.assertIn("BarTest.kt:7", results[1].trace)

    def test_a_test_that_never_finished_is_a_failure(self):
        path = self.write("instrumentation.txt", status("crash", 1) + "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\n")
        (result,) = ci_report.read_instrumentation(path)
        self.assertEqual("failed", result.status)
        self.assertEqual("Process crashed.", result.message)

    def test_annotation_points_at_the_failing_line(self):
        self.write("TEST-foo.xml", JUNIT)
        failure = ci_report.read_junit(self.root)[2]
        self.assertEqual(
            "::error file=native-android/app/src/test/java/com/voyagerfiles/data/FooTest.kt,line=42,title=FooTest.fails"
            "::expected:<1> but was:<2>",
            ci_report.annotation(failure, self.root),
        )

    def test_annotation_escapes_workflow_command_characters(self):
        failure = ci_report.Result("a.B", "c,d:e", "failed", message="50%\nnext")
        self.assertEqual("::error title=B.c%2Cd%3Ae::50%25%0Anext", ci_report.annotation(failure, self.root))

    def test_markdown_counts_failures_and_slowest(self):
        self.write("TEST-foo.xml", JUNIT)
        text = ci_report.markdown("JVM tests", ci_report.read_junit(self.root))
        self.assertIn("### ❌ JVM tests: 1 failed, 1 passed, 1 skipped", text)
        self.assertIn("FooTest.kt:42", text)
        self.assertIn("| 3.0 s | `FooTest.fails` |", text)

    def test_missing_results_are_reported_rather_than_shown_as_green(self):
        self.assertIn("⚠️ JVM tests: no results", ci_report.markdown("JVM tests", []))

    def test_reads_lint_errors_and_ignores_warnings(self):
        path = self.write("lint.xml", """<issues>
          <issue id="Old" severity="Warning" message="w"><location file="x.kt" line="1"/></issue>
          <issue id="NewApi" severity="Error" message="Needs API 30"><location file="%s/app/A.kt" line="9"/></issue>
        </issues>""" % self.root)
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            ci_report.report_lint(path, self.root)
        self.assertEqual("::error file=app/A.kt,line=9,title=Lint NewApi::Needs API 30\n", output.getvalue())


if __name__ == "__main__":
    unittest.main()
