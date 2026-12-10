#!/usr/bin/env python3
"""Genera core/src/main/resources/zh/segdict.tsv.gz a partir del diccionario de jieba (licencia MIT).

Formato: líneas «palabra\\tfrecuencia» ordenadas por bytes UTF-8 (búsqueda binaria en la app),
solo palabras íntegramente en caracteres chinos y con frecuencia >= 3. Cabecera «#total\\t<n>».
Uso: python3 tools/build_segdict.py [ruta_dict.txt]   (sin ruta: lo descarga de GitHub)
"""
import gzip, re, sys, urllib.request, os

SRC = "https://raw.githubusercontent.com/fxsjy/jieba/master/jieba/dict.txt"
OUT = os.path.join(os.path.dirname(__file__), "..", "core", "src", "main", "resources", "zh", "segdict.tsv.gz")
HAN = re.compile(r"^[㐀-䶿一-鿿〇]+$")

def main():
    if len(sys.argv) > 1:
        text = open(sys.argv[1], encoding="utf-8").read()
    else:
        text = urllib.request.urlopen(SRC, timeout=60).read().decode("utf-8")
    words = {}
    for line in text.splitlines():
        p = line.split()
        if len(p) < 2 or not HAN.match(p[0]):
            continue
        f = int(p[1])
        if f >= 3:
            words[p[0]] = max(f, words.get(p[0], 0))
    total = sum(words.values())
    rows = sorted(words.items(), key=lambda kv: kv[0].encode("utf-8"))
    body = "#total\t%d\n" % total + "".join("%s\t%d\n" % kv for kv in rows)
    with gzip.GzipFile(OUT, "wb", mtime=0) as f:
        f.write(body.encode("utf-8"))
    print("palabras:", len(rows), "total:", total, "->", os.path.normpath(OUT))

if __name__ == "__main__":
    main()
