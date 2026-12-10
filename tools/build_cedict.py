#!/usr/bin/env python3
"""Genera core/src/main/resources/zh/cedict.tsv.gz a partir de CC-CEDICT (MDBG, licencia CC BY-SA 4.0).

Se ejecuta en GitHub Actions antes de compilar (el archivo no se versiona). Formato de salida:
«simplificado\\tpinyin numérico en minúsculas\\tdef1/def2/...» ordenado por bytes UTF-8.
Uso: python3 tools/build_cedict.py [ruta_cedict.txt(.gz)]   (sin ruta: lo descarga de mdbg.net)
"""
import gzip, io, os, re, sys, time, urllib.request

SRC = "https://www.mdbg.net/chinese/export/cedict/cedict_1_0_ts_utf-8_mdbg.txt.gz"
OUT = os.path.join(os.path.dirname(__file__), "..", "core", "src", "main", "resources", "zh", "cedict.tsv.gz")
LINE = re.compile(r"^(\S+) (\S+) \[([^\]]+)\] /(.+)/\s*$")

def fetch():
    last = None
    for attempt in range(4):
        try:
            return urllib.request.urlopen(SRC, timeout=120).read()
        except Exception as e:  # reintentos ante fallos transitorios de red
            last = e
            time.sleep(5 * (attempt + 1))
    raise last

def main():
    if len(sys.argv) > 1:
        raw = open(sys.argv[1], "rb").read()
    else:
        raw = fetch()
    if raw[:2] == b"\x1f\x8b":
        raw = gzip.decompress(raw)
    rows = {}
    for line in raw.decode("utf-8").splitlines():
        if line.startswith("#"):
            continue
        m = LINE.match(line)
        if not m:
            continue
        simp, pinyin, defs = m.group(2), m.group(3).replace("u:", "v").lower(), m.group(4)
        key = (simp, pinyin)
        rows[key] = rows[key] + "/" + defs if key in rows else defs
    if len(rows) < 50000:
        sys.exit("CC-CEDICT incompleto (%d entradas)" % len(rows))
    out = sorted(rows.items(), key=lambda kv: (kv[0][0].encode("utf-8"), kv[0][1]))
    body = "".join("%s\t%s\t%s\n" % (k[0], k[1], d) for k, d in out)
    with gzip.GzipFile(OUT, "wb", mtime=0) as f:
        f.write(body.encode("utf-8"))
    print("entradas:", len(out), "->", os.path.normpath(OUT))

if __name__ == "__main__":
    main()
