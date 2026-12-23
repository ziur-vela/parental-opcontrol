#!/usr/bin/env python3
# Copyright (c) 2026 Ziur / OpControl IT Solutions
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
"""Dev-only helper for Job 42: posts a fake drive for a test phone.

This script is NOT part of the product. It lets a parent/QA check the
dashboard Location page without driving. It uses only the public device API
with the phone's device credential:

  python3 tools/fake-location-drive.py --server https://staging.example \
      --token <device-credential> --lat 29.0729 --lon -110.9559

The route starts near (--lat, --lon), stops for a while, drives east, stops
again at (--lat + --lat-end + ...). Add two places in the dashboard using the
printed Home and School coordinates to see arrivals/leaves and timeline stops.
"""

import argparse
import datetime
import json
import math
import random
import sys
import urllib.error
import urllib.request


def iso(instant):
    return instant.astimezone(datetime.timezone.utc).isoformat().replace("+00:00", "Z")


def post(server, token, path, payload):
    url = server.rstrip("/") + "/" + path.lstrip("/")
    body = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(
        url,
        data=body,
        method="POST",
        headers={
            "Authorization": "Bearer " + token,
            "Content-Type": "application/json; charset=utf-8",
            "Accept": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode("utf-8", "replace")


def build_points(args, start_utc, rng):
    points = []
    total_minutes = args.minutes
    step = max(1, args.step_minutes)
    east_meters = args.distance_meters
    lat_per_meter = 1.0 / 111_320.0
    lon_per_meter = 1.0 / (111_320.0 * math.cos(math.radians(args.lat)))
    route = []
    # Stop at "Home" for the first quarter, drive during the middle, stop at "School".
    stop1 = max(1, total_minutes // 4)
    drive_end = max(stop1 + 1, total_minutes * 3 // 4)
    for minute in range(0, total_minutes + 1, step):
        if minute <= stop1:
            dist = 0.0
            speed = 0.0
        elif minute >= drive_end:
            dist = east_meters
            speed = 0.0
        else:
            fraction = (minute - stop1) / max(1, drive_end - stop1)
            dist = east_meters * fraction
            speed = args.speed_mps
        jitter_lat = rng.uniform(-2.0, 2.0) * lat_per_meter
        jitter_lon = rng.uniform(-2.0, 2.0) * lon_per_meter
        lat = args.lat + dist * lat_per_meter + jitter_lat
        lon = args.lon + dist * lon_per_meter + jitter_lon
        recorded = start_utc + datetime.timedelta(minutes=minute)
        points.append({
            "clientId": "fake-" + start_utc.strftime("%Y%m%d%H%M%S") + "-" + str(minute) + "-" + str(rng.randint(1000, 9999)),
            "latitude": round(lat, 7),
            "longitude": round(lon, 7),
            "accuracyMeters": 12.0 if args.accurate else 120.0,
            "recordedUtc": iso(recorded),
            "speedMps": speed,
            "batteryPercent": max(12, 100 - minute // 2),
            "charging": False,
            "source": "gps" if args.accurate else "network",
            "isMock": args.mock,
        })
        route.append((lat, lon))
    home = (args.lat, args.lon)
    school = (args.lat + east_meters * lat_per_meter, args.lon + east_meters * lon_per_meter)
    return points, home, school


def main():
    parser = argparse.ArgumentParser(description="Post a fake location drive for a test device (dev only).")
    parser.add_argument("--server", required=True, help="Server base URL, e.g. https://parental.example")
    parser.add_argument("--token", required=True, help="Device credential (Bearer token) of the test phone")
    parser.add_argument("--lat", type=float, default=29.0729, help="Start (Home) latitude")
    parser.add_argument("--lon", type=float, default=-110.9559, help="Start (Home) longitude")
    parser.add_argument("--minutes", type=int, default=40, help="Route length in minutes (default 40)")
    parser.add_argument("--step-minutes", type=int, default=2, help="Minutes between points (default 2)")
    parser.add_argument("--distance-meters", type=float, default=1200.0, help="Distance from Home to School in metres")
    parser.add_argument("--speed-mps", type=float, default=8.0, help="Simulated moving speed")
    parser.add_argument("--accurate", action="store_true", help="Use 12 m accuracy (default 120 m)")
    parser.add_argument("--mock", action="store_true", help="Flag points as mock locations")
    parser.add_argument("--seed", type=int, default=None, help="Random seed for repeatable jitter")
    parser.add_argument("--status", action="store_true", help="Also post a granted/status report for the phone")
    args = parser.parse_args()

    rng = random.Random(args.seed)
    now = datetime.datetime.now(datetime.timezone.utc)
    start = now - datetime.timedelta(minutes=args.minutes)
    points, home, school = build_points(args, start, rng)
    if args.status:
        status, text = post(args.server, args.token, "api/device/location/status", {
            "permissionState": "granted",
            "locationEnabled": True,
            "isMock": args.mock,
            "occurredUtc": iso(now),
        })
        print("status:", status, text)
        if status < 200 or status >= 300:
            return 1
    status, text = post(args.server, args.token, "api/device/location/points", {"points": points})
    print("points:", status, text)
    print("Home place coordinates:   %.6f, %.6f (radius 150 m)" % home)
    print("School place coordinates: %.6f, %.6f (radius 200 m)" % school)
    return 0 if 200 <= status < 300 else 1


if __name__ == "__main__":
    sys.exit(main())
