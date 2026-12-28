import os
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET
from xml.parsers.expat import ExpatError

from mask_safebox import mask_file, UnsafeXML


class MaskTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.src = Path(directory.name) / "original.xml"
        self.dst = Path(directory.name) / "masked.xml"

    def test_mask_every_channel(self):
        xml = """<?xml version="1.0" encoding="UTF-16"?>
        <?test privatePI?><SafeBox xmlns:who="https://private.namespace">
        <!--privateComment--><Folder id="123" name="Иван Петров">
        <Card parentId="123" title="Банк"><Field value="a&amp;b"><![CDATA[a&b]]></Field>
        <who:ПерсональноеИмя ПочтаИвана="user@example.org">privateText</who:ПерсональноеИмя>privateTail
        <File>""" + "XyZq9" * 250000 + """</File></Card></Folder></SafeBox>"""
        original = xml.encode("utf-16")
        self.src.write_bytes(original)
        self.assertEqual(mask_file(self.src, self.dst), (6, 2))
        self.assertEqual(self.src.read_bytes(), original)
        result = self.dst.read_text(encoding="utf-8")
        for piece in ["private", "Иван", "Банк", "Персональное", "Почта", "user@example", "XyZq9", "a&amp;b"]:
            self.assertNotIn(piece, result)
        self.assertLess(len(result), 1200)
        root = ET.fromstring(result)
        folder = root.find("Folder")
        card = folder.find("Card")
        self.assertNotEqual(folder.get("id"), "123")
        self.assertEqual(folder.get("id"), card.get("parentId"))
        self.assertEqual(card[0].get("value"), card[0].text)
        self.assertTrue(card[1].tail.startswith("masked_"))
        if os.name == "posix":
            self.assertEqual(self.dst.stat().st_mode & 0o777, 0o600)

    def test_new_key_each_run_and_no_overwrite(self):
        self.src.write_text('<root><name>Test</name></root>')
        mask_file(self.src, self.dst)
        other = self.dst.with_name("second.xml")
        mask_file(self.src, other)
        self.assertNotEqual(self.dst.read_bytes(), other.read_bytes())
        for path in (self.src, self.dst):
            before = path.read_bytes()
            with self.assertRaises(FileExistsError):
                mask_file(self.src, path)
            self.assertEqual(path.read_bytes(), before)

    def test_typed_fields_keep_only_structural_metadata(self):
        self.src.write_text("""<root><card title="private">
            <field type="date" hidden="false">123456789012</field>
            <field type="number" hidden="1">-001,29</field>
            <field type="date">01.02.1999</field>
            <field type="private" hidden="private">private</field>
            <field type="2">-123456789012</field>
            <field type="date" />
        </card></root>""")
        mask_file(self.src, self.dst)
        result = self.dst.read_text()
        for data in ("123456789012", "-001,29", "01.02.1999", "private"):
            self.assertNotIn(data, result)
        fields = ET.fromstring(result).findall("card/field")
        self.assertEqual(fields[0].attrib, {"type": "date", "hidden": "false"})
        self.assertTrue(946684800000 <= int(fields[0].text) <= 1893369600000)
        self.assertEqual(fields[1].attrib, {"type": "number", "hidden": "1"})
        self.assertRegex(fields[1].text, r"^[0-9]+,[0-9]+$")
        self.assertRegex(fields[2].text, r"^[0-9]{2}\.[0-9]{2}\.[0-9]{4}$")
        self.assertEqual(fields[4].get("type"), "2")
        self.assertIsNone(fields[5].text)

    def test_rejects_dtd_and_invalid_input(self):
        for xml in ['<!DOCTYPE root [<!ENTITY x SYSTEM "file:///missing">]><root>&x;</root>',
                    '<root><broken></root>', '<a>' * 201 + '</a>' * 201]:
            self.src.write_text(xml)
            with self.assertRaises((UnsafeXML, ExpatError)):
                mask_file(self.src, self.dst)
            self.assertFalse(self.dst.exists())


if __name__ == "__main__":
    unittest.main()
