import io
import unittest
from zipfile import ZIP_DEFLATED, BadZipFile, ZipFile

from check_swip_artifacts import LOCAL_KEY, check_archive


def artifact(**entries):
    data = io.BytesIO()
    with ZipFile(data, "w", compression=ZIP_DEFLATED) as archive:
        for path, body in entries.items():
            archive.writestr(path, body)
    return data


class ArtifactTest(unittest.TestCase):
    def test_local_debug_and_inert_release(self):
        check_archive(artifact(**{"classes.dex": LOCAL_KEY}), debug=True)
        check_archive(artifact(**{"base/dex/classes.dex": b"release"}), debug=False)

    def test_rejects_hidden_production_key_without_printing_it(self):
        key = "swip_pub_synthetic_android_prod"
        for content in (key.encode(), key.encode("utf-16le"), b"x" * (1024 * 1024 - 6) + key.encode()):
            apk = artifact(**{"classes.dex": LOCAL_KEY, "resources.arsc": content})
            with self.assertRaisesRegex(ValueError, "production SWIP") as caught:
                check_archive(apk, debug=True)
            self.assertNotIn(key, str(caught.exception))

    def test_rejects_vendor_binding_and_release_runtime(self):
        for signal in [b"Lio/sentry/Hub", b"POSTHOG_PROJECT_KEY", b"SENTRY_KOTLIN_EU_DSN", b"swip_synthetic_canary_test"]:
            with self.assertRaisesRegex(ValueError, "vendor"):
                check_archive(artifact(**{"classes.dex": LOCAL_KEY, "classes2.dex": signal}), debug=True)
        with self.assertRaisesRegex(ValueError, "SWIP classes"):
            check_archive(artifact(**{"base/dex/classes.dex": b"Lworks/sloop/swip/Swip;"}), debug=False)

    def test_fails_closed_on_missing_or_unreadable_evidence(self):
        with self.assertRaises(BadZipFile):
            check_archive(io.BytesIO(b"not an APK"), debug=True)
        for entries in ({"other": LOCAL_KEY}, {"classes.dex": b""}, {"classes.dex": b"wrong variant"}):
            with self.assertRaises(ValueError):
                check_archive(artifact(**entries), debug=True)


if __name__ == "__main__":
    unittest.main()
