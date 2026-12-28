"""Fails when shrinking removed something the Dolby range switch looks up by name."""
import struct
import sys
import zipfile

DECODER = "Lio/github/anilbeesetti/nextlib/media3ext/ffdecoder/FfmpegAudioDecoder;"
AVUTIL = "Lcom/harbor/tv/player/DolbyRangeControl$AvUtil;"
CLASSES = [
    "Lcom/sun/jna/Native;", "Lcom/sun/jna/Pointer;", "Lcom/sun/jna/Library;", "Lcom/sun/jna/NativeLibrary;",
    "Lcom/sun/jna/Library$Handler;", "Lcom/harbor/tv/player/DolbyRangeControl;", AVUTIL, DECODER,
    "Lio/github/anilbeesetti/nextlib/media3ext/ffdecoder/FullRangeDolbyRenderer;",
]


def uleb(b, o):
    result = shift = 0
    while True:
        c = b[o]
        o += 1
        result |= (c & 127) << shift
        shift += 7
        if c < 128:
            return result, o


apk = zipfile.ZipFile(sys.argv[1])
names = apk.namelist()
classes, fields, methods = set(), {}, {}  # only what the APK defines, not what it merely mentions
for dex in (n for n in names if n.endswith(".dex")):
    b = apk.read(dex)
    _, strings, _, types, _, _, _, field_ids, _, method_ids, count, class_defs = struct.unpack_from("<12I", b, 56)

    def string(i):
        _, o = uleb(b, struct.unpack_from("<I", b, strings + 4 * i)[0])
        return b[o:b.index(0, o)].decode("utf8", "replace")

    for i in range(count):
        c, _, _, _, _, _, data, _ = struct.unpack_from("<8I", b, class_defs + 32 * i)
        name = string(struct.unpack_from("<I", b, types + 4 * c)[0])
        classes.add(name)
        if name not in (DECODER, AVUTIL) or not data:
            continue
        sizes, o = [], data
        for _ in range(4):
            n, o = uleb(b, o)
            sizes.append(n)
        for part, n in enumerate(sizes):
            index = 0
            for _ in range(n):
                step, o = uleb(b, o)
                index += step
                _, o = uleb(b, o)
                if part > 1:
                    _, o = uleb(b, o)
                ids, target = (field_ids, fields) if part < 2 else (method_ids, methods)
                target.setdefault(name, set()).add(string(struct.unpack_from("<HHI", b, ids + 8 * index)[2]))

checks = {c: c in classes for c in CLASSES}
checks["decoder field nativeContext"] = "nativeContext" in fields.get(DECODER, ())
checks["method av_opt_set_double"] = "av_opt_set_double" in methods.get(AVUTIL, ())
for abi in ("armeabi-v7a", "arm64-v8a"):
    for lib in ("libjnidispatch.so", "libavutil.so", "libavcodec.so"):
        checks[f"{abi}/{lib}"] = f"lib/{abi}/{lib}" in names
checks["no libraries for old processors"] = not any(n.startswith(("lib/mips", "lib/armeabi/")) for n in names)
for what, ok in checks.items():
    print("ok     " if ok else "MISSING", what)
sys.exit(not all(checks.values()))
