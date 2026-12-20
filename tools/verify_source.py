#!/usr/bin/env python3
"""Host checks for the source contract. Requires Python 3 and no Android SDK."""

import hashlib
from pathlib import Path
import re
import sqlite3
import unittest
import xml.etree.ElementTree as ET
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP_ID = "app.own.launcher"
DOMAINS = {"root", "file", "database", "sharedpref", "external"}


class SourceContract(unittest.TestCase):
    def test_launcher_manifest_and_scoped_visibility(self):
        manifest = ET.parse(MAIN / "AndroidManifest.xml").getroot()
        self.assertEqual({
            "android.permission.RECORD_AUDIO",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SYSTEM_ALERT_WINDOW",
        }, {item.get(ANDROID + "name") for item in manifest if item.tag.startswith("uses-permission")})
        app = manifest.find("application")
        self.assertIsNotNone(app)
        self.assertFalse(app.findall("provider"))
        self.assertEqual([], app.findall("service"))
        self.assertEqual({".RetiredAlarmUpgradeReceiver", ".SessionExpiryReceiver", ".AccessExpiryReceiver"},
                         {item.get(ANDROID + "name") for item in app.findall("receiver")})
        for kind in ("receiver", "service"):
            self.assertTrue(all(item.get(ANDROID + "exported") == "false" for item in app.findall(kind)))
        activities = app.findall("activity")
        launcher = next(item for item in activities if item.get(ANDROID + "name") == ".MainActivity")
        self.assertEqual("true", launcher.get(ANDROID + "exported"))
        self.assertTrue(all(item.get(ANDROID + "exported") == "false" for item in activities if item != launcher))
        filters = [
            {entry.get(ANDROID + "name") for entry in group}
            for group in launcher.findall("intent-filter")
        ]
        self.assertIn({
            "android.intent.action.MAIN", "android.intent.category.HOME", "android.intent.category.DEFAULT",
        }, filters)
        self.assertIn({"android.intent.action.MAIN", "android.intent.category.LAUNCHER"}, filters)
        self.assertEqual([], manifest.findall("./queries/package"))
        self.assertEqual({
            "android.intent.action.MAIN", "android.media.action.STILL_IMAGE_CAMERA",
            "android.provider.Telephony.SMS_DELIVER", "android.speech.RecognitionService",
        }, {node.get(ANDROID + "name") for node in manifest.findall("./queries/intent/action")})

    def test_private_storage_exclusions_cover_cloud_and_transfer(self):
        app = ET.parse(MAIN / "AndroidManifest.xml").find("application")
        self.assertEqual("false", app.get(ANDROID + "allowBackup"))
        self.assertEqual("@xml/backup_rules", app.get(ANDROID + "fullBackupContent"))
        self.assertEqual("@xml/data_extraction_rules", app.get(ANDROID + "dataExtractionRules"))
        legacy = ET.parse(MAIN / "res/xml/backup_rules.xml").getroot()
        modern = ET.parse(MAIN / "res/xml/data_extraction_rules.xml").getroot()
        self.assertEqual({"cloud-backup", "device-transfer"}, {item.tag for item in modern})
        for rules in (legacy, *modern):
            self.assertEqual({(domain, ".") for domain in DOMAINS}, {
                (item.get("domain"), item.get("path")) for item in rules if item.tag == "exclude"
            })

    def test_local_resources_are_well_formed_and_references_exist(self):
        xml_files = sorted(MAIN.rglob("*.xml"))
        resources = {
            (file.parent.name.split("-")[0], file.stem.removesuffix(".9"))
            for file in (MAIN / "res").glob("*/*")
            if file.suffix in {".gif", ".jpg", ".jpeg", ".png", ".webp"}
            and file.parent.name.split("-")[0] in {"drawable", "mipmap"}
        }
        references = set()
        for file in xml_files:
            root = ET.parse(file).getroot()
            source = file.read_text(encoding="utf-8")
            references.update(re.findall(r"@([a-z_]+)/([.\w]+)", source))
            resources.update(("id", name) for name in re.findall(r"@\+id/(\w+)", source))
            if file.parent.name == "values":
                resources.update((node.tag, node.get("name").replace(".", "_") if node.tag == "style" else node.get("name")) for node in root if node.get("name"))
            elif file.parent.parent.name == "res":
                resources.add((file.parent.name, file.stem))
        for file in MAIN.rglob("*.kt"):
            references.update(re.findall(r"\bR\.([a-z_]+)\.(\w+)", file.read_text(encoding="utf-8")))
        references = {(kind, name.replace(".", "_") if kind == "style" else name)
                      for kind, name in references}
        self.assertEqual(set(), references - resources)

    def test_gradle_wrapper_integrity(self):
        wrapper = ROOT / "gradle/wrapper/gradle-wrapper.jar"
        self.assertEqual(
            "81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f",
            hashlib.sha256(wrapper.read_bytes()).hexdigest(),
        )
        with ZipFile(wrapper) as jar:
            self.assertIsNone(jar.testzip())
        properties = (ROOT / "gradle/wrapper/gradle-wrapper.properties").read_text()
        self.assertIn(
            "distributionSha256Sum=20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78",
            properties,
        )


class SqlContract(unittest.TestCase):
    def setUp(self):
        database = sqlite3.connect(":memory:")
        self.addCleanup(database.close)
        self.db = database
        self.store = (MAIN / f"java/{APP_ID.replace('.', '/')}/OwnStore.kt").read_text()
        queries = re.findall(r'db\.execSQL\(\s*((?:"[^"]*"\s*\+\s*)*"[^"]*")\s*\)', self.store)
        queries = [query for query in queries if query.startswith('"CREATE TABLE')]
        self.assertEqual(3, len(queries))
        for query in queries:
            database.execute("".join(re.findall(r'"([^"]*)"', query)))

    def test_thought_query_orders_newest_then_id_and_deletes_only_target(self):
        self.db.executemany("INSERT INTO thoughts (body,created) VALUES (?,?)",
                            [("First", 100), ("Same instant", 100), ("Newest", 101)])
        sql = re.search(r'"(SELECT id,body,created FROM thoughts [^"]+)"', self.store).group(1)
        self.assertEqual(["Newest", "Same instant", "First"], [row[1] for row in self.db.execute(sql)])
        self.assertIn('delete("thoughts", "id=?"', self.store)
        self.db.execute("DELETE FROM thoughts WHERE id=?", (2,))
        self.assertEqual(["Newest", "First"], [row[1] for row in self.db.execute(sql)])

    def test_grants_query_filters_period_and_pending_waits(self):
        self.db.executemany("INSERT INTO access (app,period,ready,expiry) VALUES (?,?,?,?)", [
            ("app.one", "morning:one", None, 500),
            ("app.two", "morning:one", 400, None),
            ("app.three", "morning:old", None, 450),
        ])
        sql = re.search(r'"(SELECT app,expiry FROM access [^"]+)"', self.store).group(1)
        self.assertEqual([("app.one", 500)], self.db.execute(sql, ("morning:one",)).fetchall())

    def test_access_migration_preserves_existing_grant(self):
        old = sqlite3.connect(":memory:")
        self.addCleanup(old.close)
        old.execute("CREATE TABLE access (app TEXT PRIMARY KEY, period TEXT NOT NULL, ready INTEGER, expiry INTEGER)")
        old.execute("INSERT INTO access VALUES ('example', 'session:1', NULL, 123)")
        migration = re.search(r'db\.execSQL\("(ALTER TABLE access ADD COLUMN [^"]+)"\)', self.store).group(1)
        old.execute(migration)
        self.assertEqual(("example", "session:1", None, 123, None), old.execute("SELECT * FROM access").fetchone())

    def test_extension_changes_only_the_matching_expired_grant(self):
        self.db.execute("INSERT INTO access (app,period,expiry,duration_minutes) VALUES ('example','session:1',100,5)")
        condition = re.search(r'"(app=\? AND period=\? AND expiry=\? AND expiry<=\? AND duration_minutes BETWEEN 1 AND 60)"', self.store).group(1)
        sql = "UPDATE access SET expiry=? WHERE " + condition
        self.assertEqual(0, self.db.execute(sql, (400, "example", "session:1", 100, 99)).rowcount)
        self.assertEqual(0, self.db.execute(sql, (400, "example", "session:old", 100, 100)).rowcount)
        self.assertEqual(1, self.db.execute(sql, (400, "example", "session:1", 100, 100)).rowcount)
        self.assertEqual(0, self.db.execute(sql, (500, "example", "session:1", 100, 500)).rowcount)
        self.assertEqual((400, 5), self.db.execute("SELECT expiry,duration_minutes FROM access").fetchone())


if __name__ == "__main__":
    unittest.main(verbosity=2)
