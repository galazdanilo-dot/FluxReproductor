#!/usr/bin/env python3
"""Arma app/src/main/assets/equipos.txt con los equipos de ESPN: escudo, colores y nombres.
Una línea por equipo:  liga;escudo;color;color2;nombre|nombre corto|…
Se corre a mano cuando cambian los ascensos:  python3 tools/escudos.py"""
import json, pathlib, subprocess
from concurrent.futures import ThreadPoolExecutor

LIGAS = """soccer/fifa.world soccer/fifa.friendly soccer/chi.1 soccer/arg.1 soccer/bra.1 soccer/mex.1 soccer/col.1
soccer/per.1 soccer/ecu.1 soccer/uru.1 soccer/par.1 soccer/bol.1 soccer/ven.1 soccer/conmebol.libertadores
soccer/conmebol.sudamericana soccer/esp.1 soccer/eng.1 soccer/ita.1 soccer/ger.1 soccer/fra.1 soccer/por.1 soccer/ned.1
soccer/usa.1 soccer/uefa.champions soccer/uefa.europa soccer/uefa.europa.conf soccer/esp.2 soccer/eng.2 soccer/eng.3
soccer/eng.4 soccer/ita.2 soccer/ger.2 soccer/fra.2 soccer/arg.2 soccer/bra.2 soccer/mex.2 soccer/tur.1 soccer/bel.1
soccer/sco.1 soccer/gre.1 soccer/ksa.1 soccer/aus.1 soccer/den.1 soccer/sui.1 soccer/aut.1 soccer/jpn.1 soccer/crc.1
soccer/gua.1 soccer/hon.1 soccer/usa.nwsl basketball/nba basketball/wnba basketball/nba-development football/nfl
hockey/nhl baseball/mlb basketball/mens-college-basketball football/college-football""".split()

def pedir(l):
    try:
        # curl: el Python de macOS suele no traer certificados
        r = subprocess.run(["curl", "-sfm", "60", f"https://site.api.espn.com/apis/site/v2/sports/{l}/teams?limit=1000&lang=es&region=cl"],
                           capture_output=True, check=True).stdout
        return l, [t["team"] for t in json.loads(r)["sports"][0]["leagues"][0]["teams"]]
    except Exception as e:
        print("sin datos:", l, e); return l, []

lineas = []; vistos = set()
with ThreadPoolExecutor(8) as ex:
    for liga, equipos in ex.map(pedir, LIGAS):
        college = "college" in liga
        for t in equipos:
            logos = t.get("logos") or []
            if not logos or "default" in logos[0]["href"]: continue
            # el apodo solo («Wildcats») lo comparten muchas universidades: fuera
            nombres = [t.get("displayName"), t.get("shortDisplayName"), t.get("location"), None if college else t.get("name")]
            nombres = list(dict.fromkeys(n.strip() for n in nombres if n and len(n.strip()) > 2))
            url = logos[0]["href"].replace("https://a.espncdn.com/i/teamlogos/", "~")
            vistos_key = (url, tuple(nombres))
            if college and vistos_key in vistos: continue   # la misma universidad en básquetbol y fútbol americano
            vistos.add(vistos_key)
            lineas.append(";".join([liga.split("/")[1], url, t.get("color") or "", t.get("alternateColor") or "",
                                    "|".join(n.replace(";", " ").replace("|", " ") for n in nombres)]))
salida = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/equipos.txt"
if len(lineas) < 1000: raise SystemExit("muy pocos equipos: no se toca el archivo")
salida.parent.mkdir(exist_ok=True)
salida.write_text("\n".join(lineas) + "\n", encoding="utf-8")
print(len(lineas), "equipos,", salida.stat().st_size // 1024, "KB")
