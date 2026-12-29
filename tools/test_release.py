import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import release


class ReleaseTests(unittest.TestCase):
    tag = "v1.0.1"
    sha = "a" * 40

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        root = Path(temp.name)
        self.enterContext(patch.object(release, "DIST", root))
        folder = root / self.tag
        folder.mkdir()
        (folder / "commit.txt").write_text(self.sha)
        sums = []
        for suffix in release.SUFFIXES.values():
            path = folder / f"SafePlusPlus-{self.tag}-{suffix}"
            path.write_text(suffix)
            sums.append(f"{release.digest(path)}  {path.name}\n")
        (folder / "SHA256SUMS.txt").write_text("".join(sums))
        self.files = release.assets_for(self.tag, self.sha)
        self.events = []
        self.remote = self.sha
        self.bad_digest = False
        self.tagged = False

    def api(self, cfg, method, path, *, payload=None, file=None, optional=False):
        if optional:
            return {"object": {"sha": self.sha}} if self.tagged else None
        if path == "/user":
            return {"login": "test"}
        if path.endswith("/heads/release"):
            return {"object": {"sha": self.remote if self.events else self.sha}}
        if path.endswith("/releases"):
            self.assertTrue(payload["draft"])
            self.assertEqual(payload["target_commitish"], self.sha)
            self.events.append("draft")
            return {"id": 42, "html_url": "mock"}
        if file:
            self.events.append("upload")
            return {"state": "uploaded", "size": file.stat().st_size,
                    "digest": "bad" if self.bad_digest else "sha256:" + release.digest(file)}
        if path.endswith("/git/refs"):
            self.assertEqual(payload, {"ref": "refs/tags/" + self.tag, "sha": self.sha})
            self.events.append("tag")
            return {}
        if "/git/ref/tags/" in path:
            return {"object": {"sha": self.sha}}
        self.assertEqual((method, payload), ("PATCH", {"draft": False}))
        self.events.append("publish")
        return {"draft": False, "html_url": "mock"}

    def publish(self):
        with patch.object(release, "api", self.api), patch("builtins.print"):
            release.publish({"GHCR_USERNAME": "test", "GHCR_TOKEN": "mock"},
                            "test/project", self.tag, self.sha, self.files)

    def test_android_tasks(self):
        cfg = dict(ANDROID_KEYSTORE="test.p12", ANDROID_KEY_ALIAS="test",
                   ANDROID_STORE_PASSWORD="mock", ANDROID_KEY_PASSWORD="mock")
        with patch.object(release, "run") as run:
            release.android(release.DIST, cfg, "v0.0.1", self.files[0])
        gradle = next(c.args for c in run.call_args_list if c.args[0] == "./gradlew")
        self.assertEqual([arg for arg in gradle if arg.startswith(":app:")],
                         [":app:test", ":app:assembleRelease"])
        self.assertIn("-PreleaseVersionCode=1", gradle)

    def test_first_release(self):
        self.assertEqual(release.version_code("v0.0.1"), 1)
        with self.assertRaises(ValueError):
            release.version_code("v0.0.0")

    def test_version(self):
        self.assertEqual(release.version_code(self.tag), 1000001)
        for tag in ("1.0.1", "v01.0.1", "v1.1000.0", "v2100.0.1", "v1.0.1/.."):
            with self.assertRaises(ValueError):
                release.version_code(tag)

    def test_order(self):
        self.publish()
        self.assertEqual(self.events, ["draft"] + ["upload"] * 6 + ["tag", "publish"])

    def test_existing_tag(self):
        self.tagged = True
        with self.assertRaises(ValueError):
            self.publish()
        self.assertFalse(self.events)

    def test_bad_upload(self):
        self.bad_digest = True
        with self.assertRaises(ValueError):
            self.publish()
        self.assertEqual(self.events, ["draft", "upload"])

    def test_branch_moved(self):
        self.remote = "b" * 40
        with self.assertRaises(ValueError):
            self.publish()
        self.assertEqual(self.events, ["draft"] + ["upload"] * 6)

    def test_modified_file(self):
        self.files[0].write_text("changed")
        with self.assertRaises(ValueError):
            release.assets_for(self.tag, self.sha)
