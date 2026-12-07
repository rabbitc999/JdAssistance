#!/usr/bin/env python3
"""从 MetroAndroid 的线网 JSON 生成求职助手专用的精简路由资产。

原始 12 城 JSON 约 55MB，直接进 APK 不现实。这里只保留寻路必需的字段：
站名、坐标、相邻站距离、线路、换乘/进站/停站参数、票价分段。
生成物放到 app/src/main/assets/metro/<城市>.json，由 Kotlin 侧纯函数 Dijkstra 消费。

用法：
  python tools/build_metro_assets.py --source D:/Desktop/Workspace/MetroAndroid/app/src/main/assets/map
"""
import argparse
import json
import os
import sys

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")


def read_json(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def station_items(root):
    stations = root.get("stations")
    if isinstance(stations, list):
        for st in stations:
            if isinstance(st, dict) and st.get("name"):
                yield st["name"], st
    elif isinstance(stations, dict):
        for name, st in stations.items():
            if isinstance(st, dict):
                yield name, dict(st, name=name)


def closed_stations(root):
    out = {}
    for name, st in station_items(root):
        for line in st.get("lines") or []:
            if not isinstance(line, dict):
                continue
            status = str(line.get("status") or "").lower()
            if status in ("pending", "closed"):
                out.setdefault(line.get("id"), set()).add(name)
    return out


def build_edges(root, closed):
    edges = {}
    for line_id, line in (root.get("lines") or {}).items():
        if not isinstance(line, dict) or line.get("disabled") or line.get("pending"):
            continue
        name = line.get("name") or line_id
        closed_here = closed.get(line_id, set())
        for direction in line.get("direction") or []:
            if not isinstance(direction, dict):
                continue
            seq = [s for s in (direction.get("station") or [])
                   if isinstance(s, dict) and s.get("name")
                   and s["name"] not in closed_here]
            for a, b in zip(seq, seq[1:]):
                # 原始数据的 next 挂在「本站」上，表示本站→下一站的距离。
                # 取 b.next 会整体错位一站（应人石→百旺 被记成 4.852km，
                # 实际 2.913km），必须取 a.next。
                km = a.get("next")
                if not isinstance(km, (int, float)) or km <= 0:
                    continue
                key = (a["name"], b["name"])
                # 双向都可能存在方向记录；同一对站取一致的里程。
                if key not in edges or km < edges[key]["km"]:
                    edges[key] = {"from": a["name"], "to": b["name"],
                                  "km": round(float(km), 3), "line": name}
    return list(edges.values())


def build_station_coords(root):
    out = {}
    for name, st in station_items(root):
        lon, lat = st.get("lon"), st.get("lat")
        if isinstance(lon, (int, float)) and isinstance(lat, (int, float)):
            out[name] = [round(float(lon), 6), round(float(lat), 6)]
        else:
            out[name] = []
    return out


def build_fares(root):
    price = root.get("price") or {}
    segments = []
    for seg in price.get("segments") or []:
        if not isinstance(seg, dict):
            continue
        start, end, fare = seg.get("rangeStart"), seg.get("rangeEnd"), seg.get("fare")
        if isinstance(start, (int, float)) and isinstance(end, (int, float)) and isinstance(fare, (int, float)):
            segments.append({"start": round(float(start), 2),
                             "end": round(float(end), 2), "fare": float(fare)})
    return {
        "segments": segments,
        "cap": price.get("fare_cap") if isinstance(price.get("fare_cap"), (int, float)) else 0,
        "default": price.get("default_fare") if isinstance(price.get("default_fare"), (int, float)) else 2,
    }


def convert(path):
    root = read_json(path)
    params = root.get("operation_params") or {}
    edges = build_edges(root, closed_stations(root))
    if not edges:
        raise ValueError(f"{path}: 没有可用线路边")
    return {
        "city": str(root.get("key_city") or "").replace("地铁", "").replace("市", ""),
        "version": str(root.get("update_date") or root.get("version") or ""),
        "otherCities": [str(c).replace("市", "") for c in (root.get("other_cities") or [])],
        "stations": build_station_coords(root),
        "edges": edges,
        "transferSeconds": int(params.get("inner_transfer_time") or 180),
        "entrySeconds": int(params.get("entry_time") or 120),
        "dwellSeconds": int(params.get("dwell_time") or 45),
        "fares": build_fares(root),
    }


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--source", required=True, help="MetroAndroid 的 assets/map 目录")
    ap.add_argument("--out", default=os.path.join(
        os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
        "app", "src", "main", "assets", "metro"))
    args = ap.parse_args()
    os.makedirs(args.out, exist_ok=True)
    total = 0
    for name in sorted(os.listdir(args.source)):
        if not name.endswith(".json"):
            continue
        data = convert(os.path.join(args.source, name))
        out = os.path.join(args.out, name)
        with open(out, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, separators=(",", ":"))
        size = os.path.getsize(out)
        total += size
        print(f"{data['city']}: {len(data['stations'])} 站 / {len(data['edges'])} 边 / {size // 1024}KB")
    print(f"合计 {total // 1024}KB -> {args.out}")


if __name__ == "__main__":
    main()
