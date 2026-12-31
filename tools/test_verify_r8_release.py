#!/usr/bin/env python3
"""Small mutation fixtures for the post-R8 contract checker."""
import contextlib
import importlib.util
import io
import pathlib
import unittest

SPEC = importlib.util.spec_from_file_location(
    "verify_r8_release", pathlib.Path(__file__).with_name("verify_r8_release.py"))
assert SPEC is not None and SPEC.loader is not None
VERIFY = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(VERIFY)


def block(*members: tuple[str, str]) -> str:
    return "\n".join(
        f"name          : '{name}'\n"
        f"type          : '{descriptor}'" for name, descriptor in members)


def valid_classes() -> dict[str, str]:
    classes: dict[str, str] = {}
    for owner, fields in VERIFY.JNI_FIELD_CONTRACT.items():
        classes[f"Lcom/k2fsa/sherpa/onnx/{owner};"] = block(*fields.items())
    for owner, descriptor in VERIFY.JNI_RESULT_CONSTRUCTORS.items():
        classes[f"Lcom/k2fsa/sherpa/onnx/{owner};"] = block(("<init>", descriptor))
    for owner, members in VERIFY.REFLECTION_CONTRACT.items():
        classes[f"Lcom/trevornk/ramblr/{owner};"] = block(*members.items())
    return classes


class R8ContractFixturesTest(unittest.TestCase):
    def assert_rejected(self, classes: dict[str, str]) -> None:
        with contextlib.redirect_stdout(io.StringIO()):
            with self.assertRaises(SystemExit):
                VERIFY.verify_dex_contract_from_classes(classes, github=True)

    def test_accepts_exact_reflection_contract(self):
        VERIFY.verify_dex_contract_from_classes(valid_classes(), github=True)

    def test_rejects_missing_reflection_owner(self):
        classes = valid_classes()
        classes.pop("Lcom/trevornk/ramblr/SelfUpdateCheckWorker;")
        self.assert_rejected(classes)

    def test_rejects_reflection_member_type_mutation(self):
        classes = valid_classes()
        classes["Lcom/trevornk/ramblr/SelfUpdatePrefs;"] = block(
            ("INSTANCE", "Lcom/trevornk/ramblr/SelfUpdatePrefs;"),
            ("isNotifyEnabled", "(Landroid/content/Context;)V"))
        self.assert_rejected(classes)

    def test_tinyasr_jni_surface_is_configured(self):
        self.assertIn("Lcom/trevornk/ramblr/TinyAsrNative;", VERIFY.JNI_SURFACES)
        self.assertEqual(
            VERIFY.JNI_SURFACES["Lcom/trevornk/ramblr/TinyAsrNative;"],
            ("load", "freeModel", "language", "start", "push", "finishFile", "next", "close"),
        )


if __name__ == "__main__":
    unittest.main()
