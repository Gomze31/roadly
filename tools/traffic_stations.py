"""Convertit refDir.csv de Bison Futé (Licence Ouverte 2.0) en tronçons WGS84.
Depuis la racine : python tools/traffic_stations.py build/refDir.csv (pyproj).
https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/refDir.csv
"""
import csv
import math
import sys
from pathlib import Path
from pyproj import Transformer

feeds = {
    "ST42": "TraficHyrondelle",
    "TO31": "TraficErato", "BX33": "ALIENOR", "MA13": "TraficMarius",
    "LY69": "TraficLyon", "GR38": "TraficGentiane", "DIRMC": "TraficDirmc",
    **dict.fromkeys(("LI87", "BR19", "PO86", "CH36"), "TraficLimoges"),
}
convert = Transformer.from_crs(2154, 4326, always_xy=True).transform
out = Path("core/data/src/main/resources/roadly-traffic.csv")
out.parent.mkdir(exist_ok=True)
with open(sys.argv[1], encoding="utf-8-sig") as src, out.open("w", encoding="utf8", newline="") as dst:
    writer = csv.writer(dst, delimiter=";", lineterminator="\n")
    for row in csv.reader(src, delimiter=";"):
        # Export de décembre 2026 : 19 champs, en-tête de 20 (source_2 absente).
        if len(row) != 19 or row[-1] not in feeds or not all(row[14:18]):
            continue
        x, y, u, v = map(float, row[14:18])
        length = math.hypot(u-x, v-y)
        along = {"NORD_SUD": y-v, "SUD_NORD": v-y, "EST_OUEST": x-u, "OUEST_EST": u-x}.get(row[9], 0)
        # Sections obliques par paires de sens opposés, longueur publiée cohérente
        # avec les deux extrémités. Ne pas assouplir la règle sur le reste du réseau.
        diagonal = (row[0] in {"MYL42.Z2", "MYL42.Z1", "M08SF.12", "M08SF.13"}
                    and row[12].isdigit() and .83 * length < int(row[12]) < 1.17 * length)
        if length < 80 or abs(along) < length * (0.30 if diagonal else 0.5):
            continue
        a, b = convert(x, y), convert(u, v)
        if along < 0:
            a, b = b, a
        writer.writerow([feeds[row[-1]], row[0], row[3], *[round(z, 6) for z in (*a, *b)]])
if out.stat().st_size == 0:
    raise ValueError("Format du référentiel non reconnu")
