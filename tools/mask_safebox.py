#!/usr/bin/env python3
"""Создаёт обезличенный образец XML локально. Python 3.9+, без зависимостей."""
import argparse
from datetime import date, timedelta
import hashlib
import os
from pathlib import Path
import re
import secrets
import sys
import xml.etree.ElementTree as ET
from xml.parsers import expat


# Только известные служебные слова. Не переносим произвольные имена из исходника.
SCHEMA = frozenset("""
safe safebox safeboxpro vault database db backup export root data document storage
version format header metadata meta settings preferences property properties
folder folders group groups category categories parent child children
card cards item items entry entries record records object objects list node nodes
field fields attribute attributes attr attrs param params parameter parameters
template templates type types subtype kind custom default standard
id uid uuid guid key ref reference index position order sort sortorder
parentid parent_id folderid folder_id cardid card_id groupid group_id
templateid template_id fieldid field_id typeid type_id iconid icon_id
name title label caption value values text content description comment comments
note notes memo login username user password pass pin url website email phone
secret hidden ishidden issecret secure masked protected encrypted visible
favorite favourite deleted flags flag enabled active readonly required
created updated modified createdat updatedat time date timestamp expires
file files attachment attachments image images photo photos picture pictures
icon icons color background thumbnail filename path extension mime mimetype
binary blob bytes base64 encoding compressed size length count number
string int integer long boolean bool language locale style font
""".split())


DATE_TYPES = {"date", "datetime", "timestamp", "calendar", "birthday"}
NUMBER_TYPES = {"number", "numeric", "num", "decimal", "integer", "int", "long", "double", "float"}
FIELD_TYPES = DATE_TYPES | NUMBER_TYPES | {"text", "string", "password"}


class UnsafeXML(Exception):
    pass


class Masker:
    def __init__(self):
        self.key = secrets.token_bytes(32)
        self.names = {}
        self.namespaces = {}
        self.tree = ET.TreeBuilder()
        self.depth = 0
        self.pending = None
        self.sample = ""
        self.field_type = None

    def local_name(self, word):
        if word.isascii() and word.lower() in SCHEMA:
            return word
        if word not in self.names:
            self.names[word] = f"anon_{len(self.names) + 1}"
        return self.names[word]

    def name(self, expanded):
        if "|" not in expanded:
            return self.local_name(expanded)
        uri, word = expanded.split("|", 1)
        if uri not in self.namespaces:
            self.namespaces[uri] = f"urn:masked:{len(self.namespaces) + 1}"
        return "{" + self.namespaces[uri] + "}" + self.local_name(word)

    def digest(self):
        return hashlib.blake2b(key=self.key, digest_size=16)

    @staticmethod
    def token(digest, sample):
        if not sample:
            return ""
        if re.fullmatch(r"-?[0-9]{1,20}", sample):
            # Числовые ссылки остаются числами. Исходная длина не сохраняется.
            number = int.from_bytes(digest.digest()[:8], "big") % (1 << 60)
            return ("-" if sample.startswith("-") else "") + str((1 << 60) + number)
        return "masked_" + digest.hexdigest()

    def attribute(self, value):
        digest = self.digest()
        digest.update(value.encode("utf-8"))
        return self.token(digest, value[:64])

    def text(self, chunk):
        if self.depth == 0:
            return
        if self.pending is None:
            self.pending = self.digest()
        self.pending.update(chunk.encode("utf-8"))
        # Не накапливаем в памяти весь текст вложений.
        if len(self.sample) < 64:
            self.sample += chunk[:64 - len(self.sample)]
        if chunk.strip() and not self.sample.strip():
            self.sample = "nonempty"

    def field_value(self):
        value = self.sample.strip()
        seed = int.from_bytes(self.pending.digest()[:8], "big")
        if self.field_type not in NUMBER_TYPES | {"text", "string", "password"}:
            if re.fullmatch(r"-?[0-9]{1,15}", value):
                # Синтетическая отметка времени с миллисекундами, без исходной даты.
                fake = 946684800000 + seed % 946684800000
                return str(fake + (int(value) == fake))
            if re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}|[0-9]{2}\.[0-9]{2}\.[0-9]{4}", value):
                fmt = "%d.%m.%Y" if "." in value else "%Y-%m-%d"
                fake = date(2000, 1, 1) + timedelta(days=seed % 10950)
                if fake.strftime(fmt) == value:
                    fake += timedelta(days=1)
                return fake.strftime(fmt)
        if re.fullmatch(r"[+-]?[0-9]+(?:[.,][0-9]+)?", value):
            sep = "," if "," in value else "." if "." in value else ""
            fake = str(10000000 + seed % 90000000) + (sep + "25" if sep else "")
            return fake if fake != value else "1" + fake
        return self.token(self.pending, self.sample)

    def flush(self):
        if self.pending is not None and self.sample.strip():
            replacement = (self.field_value() if self.field_type is not None
                           else self.token(self.pending, self.sample))
            self.tree.data(replacement)
        self.pending = None
        self.sample = ""

    def start(self, tag, attrs):
        self.flush()
        self.depth += 1
        if self.depth > 200:
            raise UnsafeXML()
        masked = {self.name(k): self.attribute(v) for k, v in attrs.items()}
        self.field_type = None
        if tag == "field":
            if "type" in attrs:
                code = attrs["type"].strip().lower()
                self.field_type = code
                if code in FIELD_TYPES or re.fullmatch("[0-9]", code):
                    masked["type"] = code
            flag = attrs.get("hidden", "").lower()
            if flag in {"true", "false", "0", "1"}:
                masked["hidden"] = flag
        self.tree.start(self.name(tag), masked)

    def end(self, tag):
        self.flush()
        self.tree.end(self.name(tag))
        self.field_type = None
        self.depth -= 1

    def parse(self, source):
        def reject(*args):
            raise UnsafeXML()

        parser = expat.ParserCreate(namespace_separator="|")
        parser.StartDoctypeDeclHandler = reject
        parser.EntityDeclHandler = reject
        parser.ExternalEntityRefHandler = reject
        parser.StartElementHandler = self.start
        parser.EndElementHandler = self.end
        parser.CharacterDataHandler = self.text
        # Комментарии, инструкции обработки и декларация исходника не копируются.
        parser.ParseFile(source)
        return self.tree.close()


def mask_file(source, destination):
    masker = Masker()
    with source.open("rb") as stream:
        root = masker.parse(stream)
    ET.indent(root)
    # O_EXCL исключает перезапись исходника, существующих файлов и символьных ссылок.
    fd = os.open(destination, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
    try:
        with os.fdopen(fd, "wb") as stream:
            ET.ElementTree(root).write(stream, encoding="utf-8", xml_declaration=True)
    except BaseException:
        destination.unlink(missing_ok=True)
        raise
    return sum(1 for _ in root.iter()), len(masker.names)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="Исходный XML")
    parser.add_argument("output", nargs="?", type=Path, default=Path("safebox.masked.xml"),
                        help="Новый файл (по умолчанию safebox.masked.xml в текущем каталоге)")
    args = parser.parse_args()
    try:
        count, names = mask_file(args.input, args.output)
    except FileExistsError:
        print("Выходной файл уже существует. Выберите другое имя.", file=sys.stderr)
    except UnsafeXML:
        print("Обработка остановлена: DTD, сущности или слишком глубокая вложенность.", file=sys.stderr)
    except expat.ExpatError as exc:
        print(f"Ошибка XML, строка {exc.lineno}, позиция {exc.offset}.", file=sys.stderr)
    except (OSError, ValueError, LookupError, OverflowError):
        print("Проверьте пути, права доступа, кодировку XML и свободное место.", file=sys.stderr)
    else:
        print(f"Готово. Элементов: {count}. Заменено уникальных имён: {names}.")
        print("Перед отправкой просмотрите результат. Структура и повторяемость значений видны.")
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
