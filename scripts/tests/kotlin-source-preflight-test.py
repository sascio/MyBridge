#!/usr/bin/env python3
"""The preflight is only worth running if it fails on the mistakes it claims to catch.

Each case here is a real error that reached CI once, so a change that makes the
check stop reporting them is a regression rather than a simplification.
"""

from __future__ import annotations

import importlib.util
import shutil
import tempfile
import traceback
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "kotlin-source-preflight.py"


def load_module():
    spec = importlib.util.spec_from_file_location("kotlin_source_preflight", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


class KotlinSourcePreflightTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        import sys as _sys
        print(f"# preflight test: python={_sys.version.split()[0]} cwd={Path.cwd()}", flush=True)
        try:
            cls.module = load_module()
            # mkdtemp with an explicit cleanup keeps the directory alive for the
            # whole class; TemporaryDirectory's finalizer can run before the last
            # test on some Python builds, which fails setup rather than a test.
            cls._tmpdir = tempfile.mkdtemp(prefix="kotlin-preflight-")
            cls.root = Path(cls._tmpdir)
            # Point the module at a scratch tree so cases do not touch the real repo.
            cls.module.ROOT = cls.root
        except Exception:
            # Print the real cause: CI surfaces only short annotations, so a bare
            # "ERROR: setUpClass" would hide the reason for another round trip.
            traceback.print_exc()
            raise
        resources = cls.root / "composeApp/src/commonMain/composeResources/values"
        resources.mkdir(parents=True, exist_ok=True)
        (resources / "strings.xml").write_text(
            '<resources>\n<string name="known">Known</string>\n</resources>\n'
        )

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls._tmpdir, ignore_errors=True)

    def write(self, name: str, body: str) -> str:
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
        return name

    def test_a_known_string_is_accepted(self):
        relative = self.write(
            "A.kt",
            "import nuvio.composeapp.generated.resources.known\n"
            "val x = Res.string.known\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_string_with_no_resource_entry_is_reported(self):
        relative = self.write(
            "B.kt",
            "import nuvio.composeapp.generated.resources.missing_one\n"
            "val x = Res.string.missing_one\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertEqual(len(problems), 1)
        self.assertIn("missing_one", problems[0])

    def test_a_string_used_without_its_generated_import_is_reported(self):
        # The generated resource is an extension property, so a file that references
        # Res.string.foo without importing foo compiles for neither target. It reads as
        # "Unresolved reference 'foo'" only after a full Gradle run, so catch it here.
        relative = self.write(
            "composeApp/src/commonMain/kotlin/NoImport.kt",
            "val x = Res.string.known\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertEqual(len(problems), 1)
        self.assertIn("imported", problems[0])

    def test_the_wildcard_resource_import_covers_every_string(self):
        relative = self.write(
            "Wildcard.kt",
            "import nuvio.composeapp.generated.resources.*\n"
            "val x = Res.string.known\n"
            "val y = Res.string.other\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known", "other"}), [])

    def test_a_mutable_state_of_a_data_object_is_reported(self):
        # The compiler infers the object's own type, so a later assignment of another
        # case is a type mismatch. It cost a 6-minute CI cycle to find.
        relative = self.write(
            "composeApp/src/commonMain/kotlin/State.kt",
            "sealed interface Dialog {\n"
            "    data object None : Dialog\n"
            "    data class Edit(val x: String) : Dialog\n"
            "}\n"
            "var state = mutableStateOf(Dialog.None)\n",
        )
        # The scan of the source tree is cached per root, and earlier cases in this class
        # already read it. Clear it so the file written above is seen.
        self.module._SEALED_SINGLETONS.clear()
        problems = self.module.check_file(relative, {"known"})
        self.assertTrue(
            any("infers the object" in p for p in problems),
            f"expected a state-of-singleton report, got {problems}",
        )

    def test_a_typed_mutable_state_of_a_data_object_is_accepted(self):
        relative = self.write(
            "composeApp/src/commonMain/kotlin/State2.kt",
            "sealed interface Dialog {\n"
            "    data object None : Dialog\n"
            "}\n"
            "var state = mutableStateOf<Dialog>(Dialog.None)\n",
        )
        self.module._SEALED_SINGLETONS.clear()
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_multi_line_string_written_with_single_quotes_is_reported(self):
        # Exactly what reached CI: a playlist written as "#EXTM3U\n..." in a single-quoted
        # literal. It does not compile, and the failure only arrives after a Gradle cycle.
        relative = self.write(
            "composeApp/src/commonTest/kotlin/Broken.kt",
            'val x = parse(\n    "#EXTM3U\n#EXTINF:-1,First\nhttp://x/1.ts\n",\n)\n',
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertTrue(
            any("never closed" in p for p in problems),
            f"expected an unterminated string report, got {problems}",
        )

    def test_a_raw_string_spanning_lines_is_accepted(self):
        # The fix for the case above: a triple-quoted literal is how multi-line text is written.
        relative = self.write(
            "composeApp/src/commonTest/kotlin/Raw.kt",
            'val x = parse(\n    """\n    #EXTM3U\n    #EXTINF:-1,First\n    """.trimIndent(),\n)\n',
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_an_escaped_quote_does_not_end_a_string(self):
        relative = self.write(
            "Quote.kt",
            'val x = "a \\"quoted\\" word"\nval y = "another"\n',
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_quote_in_a_comment_is_not_a_string(self):
        relative = self.write("Comment.kt", '// it said "hello\nval x = "ok"\n')
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_jvm_only_map_method_in_common_source_is_reported(self):
        # This exact call compiled for Android and failed Kotlin/Native, which cost a
        # full iOS cycle to discover.
        relative = self.write(
            "composeApp/src/commonMain/kotlin/PutIfAbsent.kt",
            "fun f() { m.putIfAbsent(1, 2) }\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertTrue(
            any("putIfAbsent" in p for p in problems),
            f"expected a putIfAbsent report, got {problems}",
        )

    def test_the_same_call_in_an_android_source_set_is_accepted(self):
        # It is legal there, so reporting it outside commonMain would be a false positive.
        relative = self.write(
            "composeApp/src/androidMain/kotlin/PutIfAbsent.kt",
            "fun f() { m.putIfAbsent(1, 2) }\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_jvm_only_call_in_a_comment_is_not_reported(self):
        relative = self.write(
            "composeApp/src/commonMain/kotlin/Comment.kt",
            "// do not use m.putIfAbsent here\nfun f() = 1\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_common_test_name_with_a_comma_is_reported(self):
        # Kotlin/Native rejects the comma in the symbol name, so this passes the
        # Android unit tests and fails only the iOS simulator compile.
        relative = self.write(
            "composeApp/src/commonTest/kotlin/CommaNameTest.kt",
            "class CommaNameTest {\n    fun `a stop before the credits, whatever the bar`() {}\n}\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertTrue(
            any("Kotlin/Native" in p for p in problems),
            f"expected a Kotlin/Native name report, got {problems}",
        )

    def test_a_common_test_name_with_parentheses_is_reported(self):
        relative = self.write(
            "composeApp/src/commonTest/kotlin/ParenNameTest.kt",
            "class ParenNameTest {\n    fun `keeps resume (default behaviour)`() {}\n}\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertTrue(any("Kotlin/Native" in p for p in problems), problems)

    def test_a_common_test_name_without_illegal_characters_is_accepted(self):
        relative = self.write(
            "composeApp/src/commonTest/kotlin/CleanNameTest.kt",
            "class CleanNameTest {\n    fun `the user's threshold decides`() {}\n}\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_an_android_test_name_with_a_comma_is_accepted(self):
        # Only Kotlin/Native compiles this restriction; the JVM tests accept it.
        relative = self.write(
            "composeApp/src/androidHostTest/kotlin/CommaNameTest.kt",
            "class CommaNameTest {\n    fun `a stop before the credits, whatever the bar`() {}\n}\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_scope_extension_import_is_reported(self):
        relative = self.write(
            "C.kt", "import androidx.compose.foundation.layout.weight\n\nval y = 1\n"
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertEqual(len(problems), 1)
        self.assertIn("scope extension", problems[0])

    def test_split_default_resource_files_are_recognized(self):
        self.write("composeApp/src/commonMain/composeResources/values/strings_split.xml",
                   '<resources><string name="split">Split</string></resources>')
        self.assertIn("split", self.module.defined_strings())
        self.assertIn("known", self.module.defined_strings())

    def test_class_body_properties_do_not_require_commas(self):
        relative = self.write("Properties.kt", "class State {\n    var a: Int = 0\n    var b: Int = 1\n}\n")
        self.assertEqual(self.module.check_file(relative, set()), [])

    def test_a_missing_comma_in_a_parameter_list_is_reported(self):
        relative = self.write(
            "D.kt",
            "data class Actions(\n"
            "    val first: Int = 1\n"
            "    val second: Int = 2,\n"
            ")\n",
        )
        problems = self.module.check_file(relative, {"known"})
        self.assertEqual(len(problems), 1)
        self.assertIn(":2:", problems[0])
        self.assertIn("missing comma", problems[0])

    def test_a_comma_in_a_call_argument_list_is_not_required(self):
        # A call site may end with a newline where a declaration could not, and
        # flagging that would make the check useless.
        relative = self.write(
            "E.kt",
            "val value = build(\n"
            "    val first: Int = 1\n"
            "    val second: Int = 2,\n"
            ")\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])

    def test_a_symbol_imported_from_the_wrong_package_is_reported(self):
        # The mistake that reached CI: the helper lives in ...livetv.recording but
        # was referenced from ...livetv without an import.
        index = {"liveTvRecordingId": {"com.nuvio.app.features.livetv.recording"}}
        it = self.write(
            "G.kt",
            "package com.nuvio.app.features.livetv\n"
            "import com.nuvio.app.features.livetv.wrong.liveTvRecordingId\n",
        )
        problems = self.module.check_wrong_package(it, (self.root / it).read_text(), index)
        self.assertEqual(len(problems), 1)
        self.assertIn("is declared in", problems[0])

    def test_the_same_symbol_from_its_own_package_is_accepted(self):
        index = {"liveTvRecordingId": {"com.nuvio.app.features.livetv.recording"}}
        it = self.write(
            "H.kt",
            "package com.nuvio.app.features.livetv.recording\n"
            "import com.nuvio.app.features.livetv.recording.liveTvRecordingId\n",
        )
        self.assertEqual(
            self.module.check_wrong_package(it, (self.root / it).read_text(), index), []
        )

    def test_the_last_parameter_needs_no_comma(self):
        relative = self.write(
            "F.kt",
            "fun things(\n"
            "    val only: Int = 1\n"
            ")\n",
        )
        self.assertEqual(self.module.check_file(relative, {"known"}), [])


    # --- route registration -------------------------------------------------
    # Both halves compile, so these are the checks that catch an added screen
    # before it crashes at navigation time or on process-death restore.

    def write_navigation(self, routes: str, entries: str, subclasses: str) -> None:
        self.write("composeApp/src/commonMain/kotlin/com/nuvio/app/navigation/Routes.kt", routes)
        self.write("composeApp/src/commonMain/kotlin/com/nuvio/app/MainAppContent.kt", entries)
        self.write(
            "composeApp/src/commonMain/kotlin/com/nuvio/app/AppNavigationSupport.kt",
            subclasses,
        )

    def test_a_fully_registered_route_is_accepted(self):
        self.write_navigation(
            "data object HomeRoute : AppRoute\n",
            "entry<HomeRoute> { }\n",
            "subclass(HomeRoute::class, HomeRoute.serializer())\n",
        )
        self.assertEqual(self.module.check_route_registration(), [])

    def test_a_declared_route_with_no_nav_entry_is_reported(self):
        self.write_navigation(
            "data object HomeRoute : AppRoute\ndata object LostRoute : AppRoute\n",
            "entry<HomeRoute> { }\n",
            "subclass(HomeRoute::class, HomeRoute.serializer())\n",
        )
        problems = self.module.check_route_registration()
        # Both omissions are real for this route, and both are worth naming.
        self.assertEqual(len(problems), 2)
        self.assertTrue(all("LostRoute" in problem for problem in problems))
        self.assertTrue(any("no entry" in problem for problem in problems))

    def test_a_declared_route_missing_its_saved_state_subclass_is_reported(self):
        # The failure this was written for: the route compiles, navigating works,
        # and only a process-death restore crashes.
        self.write_navigation(
            "data object HomeRoute : AppRoute\ndata object LostRoute : AppRoute\n",
            "entry<HomeRoute> { }\nentry<LostRoute> { }\n",
            "subclass(HomeRoute::class, HomeRoute.serializer())\n",
        )
        problems = self.module.check_route_registration()
        self.assertEqual(len(problems), 1)
        self.assertIn("LostRoute", problems[0])
        self.assertIn("process death", problems[0])

    def test_an_entry_for_an_undeclared_route_is_reported(self):
        self.write_navigation(
            "data object HomeRoute : AppRoute\n",
            "entry<HomeRoute> { }\nentry<GhostRoute> { }\n",
            "subclass(HomeRoute::class, HomeRoute.serializer())\n",
        )
        problems = self.module.check_route_registration()
        self.assertEqual(len(problems), 1)
        self.assertIn("GhostRoute", problems[0])

    def test_route_registration_is_skipped_when_the_files_are_absent(self):
        # A partial checkout must not turn into a false failure.
        self.module.ROOT = self.root / "definitely-not-a-repo"
        try:
            self.assertEqual(self.module.check_route_registration(), [])
        finally:
            self.module.ROOT = self.root

if __name__ == "__main__":
    unittest.main(verbosity=2)
