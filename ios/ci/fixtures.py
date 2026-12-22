"""Writes a sample character and settings into the app's data folder (given as the argument)."""
import base64
import json
import os
import struct
import sys
import zlib

docs = os.path.join(sys.argv[1], "Documents")
os.makedirs(os.path.join(docs, "characters"), exist_ok=True)


def chunk(kind, data):
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))


size = 128
rows = b"".join(b"\0" + bytes(v for x in range(size) for v in (255 - x, 90 + y // 2, 40 + x)) for y in range(size))
card = {"spec": "chara_card_v2", "spec_version": "2.0", "data": {
    "name": "Mira",
    "description": "{{char}} keeps the lighthouse and hears the tide talk.",
    "first_mes": '*She looks up from the lamp.* "You\'re late, {{user}}."',
    "character_book": {"entries": [{"keys": ["lamp"], "content": "The lamp never goes out."}]},
}}
text = b"chara\0" + base64.b64encode(json.dumps(card).encode())
png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0)) + chunk(b"tEXt", text)
png += chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
open(os.path.join(docs, "characters", "Mira.png"), "wb").write(png)
json.dump({"providerId": "koboldcpp", "personaName": "James",
           "connections": {"koboldcpp": {"url": "http://127.0.0.1:5001", "model": ""}}},
          open(os.path.join(docs, "settings.json"), "w"))
