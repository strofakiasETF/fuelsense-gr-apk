#!/usr/bin/env python3
"""
FuelSense GR — Live API Smoke Test for deixto.gr & fuelmap.gr
Runs in GitHub Actions (with live internet) using the EXACT same URLs and headers
as FuelGrClient.kt and FuelmapClient.kt, printing live prices & timestamps.
"""

import json
import math
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

LAT, LON = 37.9838, 23.7275  # Athens center (neutral test point)

API_DEV = "android.4.0-b2da2cf97330ca3b"
API_SIG = "google/coral/coral:14/UQ1A.240205.004/1709778835:userdebug/release-keys"
API_APKSIG = "UPJ2YQunu9eGXu8a/WOiVNAZlYA="


def req(url, headers):
    r = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(r, timeout=15) as resp:
        return resp.status, resp.read().decode("utf-8", errors="replace")


def test_deixto():
    print("=== Testing deixto.gr ===")
    headers = {"User-Agent": "Dalvik/2.1.0 (Linux; U; Android 14)"}
    q = urllib.parse.urlencode({
        "dev": API_DEV,
        "lat": LAT,
        "long": LON,
        "f": 1, "b": 0, "d": 30, "p": 0,
        "dSig": API_SIG,
        "iLoc": "unknown",
        "apkSig": API_APKSIG,
    })
    code, body = req(f"https://deixto.gr/fuel/get_data_v4.php?{q}", headers)
    print(f"get_data_v4.php -> HTTP {code}, len={len(body)}")
    root = ET.fromstring(body)
    stations = root.findall(".//gs")
    print(f"Nearby stations found: {len(stations)}")
    if not stations:
        return
    gsid = stations[0].attrib.get("id", "")
    brand = (stations[0].findtext("br") or "").strip()
    print(f"Sample station id={gsid} ({brand})")

    q2 = urllib.parse.urlencode({"dev": API_DEV, "gsid": gsid})
    code2, body2 = req(f"https://deixto.gr/fuel/get_gasstation_prices.php?{q2}", headers)
    print(f"get_gasstation_prices.php -> HTTP {code2}, len={len(body2)}")
    r2 = ET.fromstring(body2)
    for f in r2.findall(".//fuel"):
        ftype = f.attrib.get("type")
        if ftype in ("1", "4"):
            lbl = "95" if ftype == "1" else "Diesel"
            print(f"  {lbl} fuel (type={ftype}): isPr={f.attrib.get('isPr')} fn={f.findtext('fn')} pr={f.findtext('pr')} du={f.findtext('du')}")


def latlon_to_tile(lat, lon, z=12):
    n = 1 << z
    tx = int(math.floor((lon + 180.0) / 360.0 * n))
    lat_r = math.radians(lat)
    ty = int(math.floor((1.0 - math.log(math.tan(lat_r) + 1.0 / math.cos(lat_r)) / math.pi) / 2.0 * n))
    return tx, ty


def test_fuelmap():
    print("\n=== Testing fuelmap.gr ===")
    headers = {
        "User-Agent": "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        "Referer": "https://fuelmap.gr/",
        "Accept": "application/json",
        "Cache-Control": "no-cache",
    }
    code, body = req("https://fuelmap.gr/api/map.php?meta=1", headers)
    print(f"map.php?meta=1 -> HTTP {code}, body={body[:160]}")
    ver = json.loads(body).get("version", "")
    tx, ty = latlon_to_tile(LAT, LON, 12)
    tile_url = f"https://fuelmap.gr/api/map.php?z=12&x={tx}&y={ty}&v={urllib.parse.quote(ver)}"
    code2, body2 = req(tile_url, headers)
    stations = json.loads(body2).get("stations", [])
    print(f"tile ({tx},{ty}) -> HTTP {code2}, stations={len(stations)}")
    if not stations:
        return
    st_id = stations[0]["id"]
    st_url = f"https://fuelmap.gr/api/station.php?id={urllib.parse.quote(st_id)}&v={urllib.parse.quote(ver)}"
    code3, body3 = req(st_url, headers)
    print(f"station.php?id={st_id} -> HTTP {code3}, len={len(body3)}")
    offers = json.loads(body3).get("station", {}).get("offers", [])
    for o in offers:
        fc = str(o.get("fuel_code", ""))
        if fc in ("1", "4"):
            lbl = "95" if fc == "1" else "Diesel"
            print(
                f"  {lbl} offer (code={fc}): product={o.get('product')} price={o.get('price_eur_per_litre')} "
                f"declared_utc={o.get('declared_at_utc')} declared_text={o.get('declared_at_text')} "
                f"captured_utc={o.get('captured_at_utc')}"
            )


def test_imedd_csv():
    print("\n=== Testing iMEdD national CSV (95 & Diesel) ===")
    url = "https://raw.githubusercontent.com/iMEdD-Lab/fuel_prices_data/main/national/prices_of_petrol.csv"
    code, body = req(url, {"User-Agent": "FuelSenseGR-SmokeTest/1.0"})
    lines = [ln for ln in body.splitlines() if ln.strip()]
    print(f"iMEdD CSV -> HTTP {code}, rows={len(lines)}")
    if lines:
        print("  Header:", lines[0])
        print("  Latest:", lines[-1])


if __name__ == "__main__":
    for fn in (test_deixto, test_fuelmap, test_imedd_csv):
        try:
            fn()
        except Exception as exc:
            print(f"ERROR in {fn.__name__}: {exc}")
