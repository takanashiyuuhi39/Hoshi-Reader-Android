"""Compile reader regex literals with ICU, independently of the JDK regex engine."""

import ctypes
import ctypes.util
import json
from pathlib import Path
import re
import sys
import unittest


ROOT = Path(__file__).resolve().parents[2] / "app/src/main/java/moe/antimony/hoshi"
CALL = re.compile(r"\b(?:Regex|Pattern\.compile)\s*\(\s*")
LITERAL = re.compile(r'"""(.*?)"""|"(?:\\.|[^"\\])*"', re.DOTALL)


class ReaderIcuTest(unittest.TestCase):
    def test_epub_and_furigana_patterns_compile(self):
        # Ubuntu exports versioned ICU symbols, Windows exports unversioned ones.
        library = "icu.dll" if sys.platform == "win32" else ctypes.util.find_library("icui18n")
        if not library:
            self.skipTest("No native ICU library")
        icu = ctypes.CDLL(library)
        version = re.search(r"\.so\.(\d+)", library)
        suffix = "_" + version[1] if version else ""
        compile_regex = getattr(icu, "uregex_open" + suffix)
        compile_regex.argtypes = [ctypes.c_void_p, ctypes.c_int32, ctypes.c_uint32,
                                  ctypes.c_void_p, ctypes.POINTER(ctypes.c_int32)]
        compile_regex.restype = ctypes.c_void_p
        close = getattr(icu, "uregex_close" + suffix)
        close.argtypes = [ctypes.c_void_p]
        close.restype = None

        for directory in (ROOT / "epub", ROOT / "features/reader/furigana"):
            self.assertTrue(directory.is_dir())
            for path in directory.rglob("*.kt"):
                source = path.read_text(encoding="utf-8")
                for call in CALL.finditer(source):
                    with self.subTest(file=path.name, line=source.count("\n", 0, call.start()) + 1):
                        literal = LITERAL.match(source, call.end())
                        self.assertIsNotNone(literal, "Review nonliteral regex for ICU compatibility")
                        pattern = literal[1] if literal[1] is not None else json.loads(literal[0])
                        data = pattern.encode("utf-16-le" if sys.byteorder == "little" else "utf-16-be")
                        status = ctypes.c_int32()
                        handle = compile_regex(data, len(data) // 2, 0, None, ctypes.byref(status))
                        if handle:
                            close(handle)
                        self.assertTrue(handle and status.value <= 0, f"ICU error {status.value} for {pattern!r}")
