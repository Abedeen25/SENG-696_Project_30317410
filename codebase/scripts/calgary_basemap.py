"""Calgary basemap shared by the district generators (cartographic background only).

Everything here is hand-placed from the city's well-known street grid and landmarks, at the
accuracy of a sketch map (tens of metres): avenue and street positions follow Calgary's
numbered grid (Centre Street / Centre Avenue origin, ~105 m per avenue in the Beltline, ~157 m
per street west of Centre Street), and the rivers, railway, trails and parks are traced by eye.
No third-party map data or tiles are used, so there is no licence to carry; it is not survey
data and must not be used for navigation. Agents never read the basemap; planning uses only
the network's nodes, edges, lengths and service rules.
"""
import math

# ---- Calgary grid (approximate) --------------------------------------------------------------

AVENUE_LAT = {  # avenue number -> latitude (south of the CPR line: Beltline / Mission)
    2: 51.0517, 3: 51.0507, 4: 51.0498, 5: 51.0488, 6: 51.0479, 7: 51.0469, 8: 51.0460, 9: 51.0450,
    10: 51.04345, 11: 51.0425, 12: 51.04155, 13: 51.0406, 14: 51.03965, 15: 51.0387, 17: 51.03775,
    18: 51.0368, 19: 51.0359, 20: 51.0349, 21: 51.0340, 22: 51.0330, 23: 51.0321, 24: 51.0311,
    25: 51.0302, 26: 51.0292,
}
CENTRE_ST_LON = -114.0628
STREET_STEP = 0.00222      # one numbered street, ~157 m


def street_lon(n, quadrant="SW"):
    """Longitude of n Street SW (west of Centre Street) or n Street SE (east of it)."""
    return round(CENTRE_ST_LON + (-1 if quadrant == "SW" else 1) * n * STREET_STEP, 6)


MACLEOD_LON = -114.0585     # Macleod Trail SE in the Beltline (east of 1 Street SE)
CPR_LAT = 51.0441           # CPR main line between 9 and 10 Avenue

BOW = [(-114.140, 51.0598), (-114.125, 51.0590), (-114.112, 51.0575), (-114.100, 51.0563), (-114.090, 51.0557),
       (-114.080, 51.0552), (-114.070, 51.0549), (-114.062, 51.0548), (-114.055, 51.0541), (-114.049, 51.0519),
       (-114.045, 51.0491), (-114.041, 51.0469), (-114.034, 51.0463), (-114.028, 51.0459), (-114.024, 51.0442),
       (-114.022, 51.0402), (-114.021, 51.0350), (-114.019, 51.0290), (-114.016, 51.0220)]
ELBOW = [(-114.100, 51.0200), (-114.094, 51.0218), (-114.088, 51.0236), (-114.082, 51.0258), (-114.077, 51.0284),
         (-114.073, 51.0304), (-114.069, 51.0317), (-114.064, 51.0324), (-114.059, 51.0318), (-114.054, 51.0319),
         (-114.050, 51.0334), (-114.048, 51.0358), (-114.047, 51.0390), (-114.0462, 51.0420), (-114.0453, 51.0446),
         (-114.0442, 51.0466)]
RAIL = [(-114.140, 51.0396), (-114.125, 51.0410), (-114.110, 51.0428), (-114.100, 51.0437), (-114.092, CPR_LAT),
        (-114.060, CPR_LAT), (-114.053, 51.0438), (-114.046, 51.0427), (-114.039, 51.0403), (-114.033, 51.0368),
        (-114.028, 51.0322), (-114.024, 51.0260)]


def lat_on(line, lon):
    """Latitude of a west-to-east polyline at a longitude (None outside its span)."""
    pts = sorted(line)
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        if x0 <= lon <= x1:
            return y0 + (y1 - y0) * (lon - x0) / (x1 - x0)
    return None


def ring(cx, cy, rx_m, ry_m, n=14):
    """Ellipse around (cx, cy) with radii in metres."""
    k = 111320 * math.cos(math.radians(cy))
    return [[round(cx + rx_m / k * math.cos(2 * math.pi * i / n), 6),
             round(cy + ry_m / 110540 * math.sin(2 * math.pi * i / n), 6)] for i in range(n)]


def box(lon0, lat0, lon1, lat1):
    return [[lon0, lat0], [lon1, lat0], [lon1, lat1], [lon0, lat1]]


def pts(seq):
    return [[round(x, 6), round(y, 6)] for x, y in seq]


def common():
    """Rivers, railway, trails, parks and place names around downtown Calgary."""
    areas = [
        {"kind": "park", "name": "Central Memorial Park",
         "ring": box(street_lon(4) + 0.0004, AVENUE_LAT[13] + 0.00012, street_lon(2) - 0.0004, AVENUE_LAT[12] - 0.00012)},
        {"kind": "park", "name": "Prince's Island Park",
         "ring": pts([(-114.0795, 51.0548), (-114.0750, 51.0545), (-114.0700, 51.0546), (-114.0668, 51.0551),
                      (-114.0700, 51.0558), (-114.0760, 51.0559), (-114.0792, 51.0555)])},
        {"kind": "park", "name": "Shaw Millennium Park", "ring": box(-114.0905, 51.0455, -114.0862, 51.0476)},
        {"kind": "park", "name": "Fort Calgary", "ring": pts([(-114.0490, 51.0470), (-114.0458, 51.0470),
                                                             (-114.0452, 51.0446), (-114.0488, 51.0441)])},
        {"kind": "park", "name": "Calgary Zoo", "ring": pts([(-114.0335, 51.0471), (-114.0270, 51.0469),
                                                            (-114.0248, 51.0452), (-114.0300, 51.0448)])},
        {"kind": "park", "name": "Lindsay Park", "ring": pts([(-114.0640, 51.0345), (-114.0605, 51.0345),
                                                             (-114.0605, 51.0330), (-114.0640, 51.0331)])},
        {"kind": "grounds", "name": "Stampede Park",
         "ring": pts([(-114.0572, 51.0405), (-114.0502, 51.0405), (-114.0482, 51.0378), (-114.0488, 51.0340),
                      (-114.0530, 51.0326), (-114.0572, 51.0328)])},
    ]
    lines = [
        {"kind": "river", "name": "Bow River", "widthM": 110, "points": pts(BOW)},
        {"kind": "river", "name": "Elbow River", "widthM": 45, "points": pts(ELBOW)},
        {"kind": "rail", "name": "CPR main line", "points": pts(RAIL)},
        {"kind": "highway", "name": "Crowchild Trail", "ref": "",
         "points": pts([(-114.1080, 51.0680), (-114.1110, 51.0610), (-114.1140, 51.0560), (-114.1155, 51.0490),
                        (-114.1160, 51.0400), (-114.1160, 51.0300), (-114.1175, 51.0200)])},
        {"kind": "highway", "name": "Deerfoot Trail", "ref": "2",
         "points": pts([(-114.0330, 51.0750), (-114.0300, 51.0620), (-114.0262, 51.0525), (-114.0205, 51.0465),
                        (-114.0170, 51.0400), (-114.0150, 51.0300), (-114.0120, 51.0180)])},
        {"kind": "highway", "name": "Macleod Trail SE", "ref": "2A",
         "points": pts([(MACLEOD_LON, AVENUE_LAT[17]), (MACLEOD_LON, 51.0330), (-114.0600, 51.0270),
                        (-114.0620, 51.0180)])},
        {"kind": "arterial", "name": "Memorial Drive",
         "points": pts([(-114.1200, 51.0607), (-114.1000, 51.0584), (-114.0880, 51.0577), (-114.0750, 51.0571),
                        (-114.0620, 51.0567), (-114.0540, 51.0561), (-114.0470, 51.0545), (-114.0400, 51.0527),
                        (-114.0300, 51.0512)])},
        {"kind": "arterial", "name": "Bow Trail",
         "points": pts([(street_lon(11), AVENUE_LAT[9]), (-114.0960, 51.0457), (-114.1050, 51.0467),
                        (-114.1180, 51.0471), (-114.1350, 51.0466)])},
        {"kind": "arterial", "name": "Centre Street",
         "points": pts([(CENTRE_ST_LON, AVENUE_LAT[9]), (CENTRE_ST_LON, 51.0548), (CENTRE_ST_LON, 51.0640)])},
        {"kind": "arterial", "name": "17 Avenue SE",
         "points": pts([(MACLEOD_LON, AVENUE_LAT[17]), (-114.0500, AVENUE_LAT[17]), (-114.0380, 51.0379),
                        (-114.0250, 51.0380)])},
        {"kind": "arterial", "name": "9 Avenue SE",
         "points": pts([(street_lon(4, "SE"), AVENUE_LAT[9]), (-114.0480, 51.0445), (-114.0400, 51.0418),
                        (-114.0330, 51.0405)])},
    ]
    labels = [
        {"kind": "neighbourhood", "text": "DOWNTOWN", "lon": -114.0725, "lat": 51.0484},
        {"kind": "neighbourhood", "text": "EAU CLAIRE", "lon": -114.0735, "lat": 51.0525},
        {"kind": "neighbourhood", "text": "MISSION", "lon": -114.0690, "lat": 51.0345},
        {"kind": "neighbourhood", "text": "CLIFF BUNGALOW", "lon": -114.0800, "lat": 51.0313},
        {"kind": "neighbourhood", "text": "SUNALTA", "lon": -114.1060, "lat": 51.0418},
        {"kind": "neighbourhood", "text": "VICTORIA PARK", "lon": -114.0540, "lat": 51.0418},
        {"kind": "neighbourhood", "text": "EAST VILLAGE", "lon": -114.0510, "lat": 51.0478},
        {"kind": "neighbourhood", "text": "INGLEWOOD", "lon": -114.0330, "lat": 51.0385},
        {"kind": "neighbourhood", "text": "HILLHURST", "lon": -114.0920, "lat": 51.0600},
        {"kind": "neighbourhood", "text": "BRIDGELAND", "lon": -114.0420, "lat": 51.0560},
        {"kind": "neighbourhood", "text": "ELBOW PARK", "lon": -114.0900, "lat": 51.0210},
        {"kind": "landmark", "text": "Calgary Tower", "lon": -114.0631, "lat": 51.0445},
        {"kind": "landmark", "text": "Scotiabank Saddledome", "lon": -114.0519, "lat": 51.0374},
        {"kind": "landmark", "text": "Central Memorial Park", "lon": -114.0695, "lat": 51.0411},
        {"kind": "landmark", "text": "Prince's Island Park", "lon": -114.0730, "lat": 51.0552},
        {"kind": "landmark", "text": "Fort Calgary", "lon": -114.0470, "lat": 51.0457},
        {"kind": "landmark", "text": "Calgary Zoo", "lon": -114.0290, "lat": 51.0460},
        {"kind": "landmark", "text": "City Hall", "lon": -114.0577, "lat": 51.0457},
        {"kind": "water", "text": "Bow River", "lon": -114.0960, "lat": 51.0560},
        {"kind": "water", "text": "Elbow River", "lon": -114.0790, "lat": 51.0272},
    ]
    return {"areas": areas, "lines": lines, "labels": labels}


def _segment(kind, name, a, b):
    return {"kind": kind, "name": name, "points": pts([a, b])}


def downtown_and_mission(west_street=14, include_beltline_west=True):
    """Context street grid around the Beltline: downtown (9 Ave to the Bow), Mission (south of
    17 Ave to the Elbow) and the blocks west of 14 Street to Crowchild Trail."""
    lines = []
    sw = [14, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1]
    major_ave = {4: "arterial", 5: "arterial", 6: "arterial", 9: "collector", 7: "local", 8: "local"}
    # downtown avenues (CPR line to the river)
    for ave in [2, 3, 4, 5, 6, 7, 8, 9]:
        lat = AVENUE_LAT[ave]
        west = street_lon(west_street + 0) if ave >= 4 else street_lon(10)
        east = street_lon(4, "SE")
        if ave in (2, 3):
            east = street_lon(1, "SE")
        lines.append({"kind": major_ave.get(ave, "local"), "name": f"{ave} Avenue SW",
                      "points": pts([(west, lat), (east, lat)])})
    # downtown streets (CPR line north to 4 Ave, or to the river for the long ones)
    for st in sw:
        lon = street_lon(st)
        north = AVENUE_LAT[4] if st not in (10, 4, 1) else AVENUE_LAT[2]
        kind = "arterial" if st in (14, 10, 4) else "collector" if st in (9, 1) else "local"
        lines.append({"kind": kind, "name": f"{st} Street SW", "points": pts([(lon, AVENUE_LAT[9]), (lon, north)])})
    for st in (1, 4):
        lines.append({"kind": "collector" if st == 1 else "local", "name": f"{st} Street SE",
                      "points": pts([(street_lon(st, "SE"), AVENUE_LAT[9]), (street_lon(st, "SE"), AVENUE_LAT[4])])})
    # Mission and Cliff Bungalow: avenues south of 17 Ave down to the Elbow
    for ave in range(18, 27):
        lat = AVENUE_LAT[ave]
        xs = [street_lon(s) for s in (14, 12, 11, 10, 8, 7, 6, 5, 4, 2, 1)]
        run = [x for x in xs if (lat_on(ELBOW, x) or 0) + 0.0007 < lat]
        if len(run) >= 2:
            lines.append({"kind": "local", "name": f"{ave} Avenue SW", "points": pts([(min(run), lat), (max(run), lat)])})
    for st in (14, 12, 11, 10, 8, 7, 6, 5, 4, 2, 1):
        lon = street_lon(st)
        river = lat_on(ELBOW, lon) or 51.0200
        south = max(AVENUE_LAT[26], river + 0.0007) if st != 4 else AVENUE_LAT[26]
        kind = "arterial" if st in (14, 4) else "local"
        lines.append({"kind": kind, "name": f"{st} Street SW", "points": pts([(lon, AVENUE_LAT[17]), (lon, south)])})
    if include_beltline_west:
        # Sunalta / west Beltline: streets 15..24 between the CPR line and 17 Ave
        for st in range(15, 25):
            lon = street_lon(st)
            if lon < -114.1150:
                break
            lines.append({"kind": "local", "name": f"{st} Street SW",
                          "points": pts([(lon, AVENUE_LAT[10]), (lon, AVENUE_LAT[17])])})
        for ave in (10, 11, 12, 13, 15, 17):
            lines.append({"kind": "arterial" if ave in (11, 12, 17) else "local", "name": f"{ave} Avenue SW",
                          "points": pts([(street_lon(14), AVENUE_LAT[ave]), (-114.1150, AVENUE_LAT[ave])])})
    # Victoria Park east of Macleod Trail, north of Stampede Park
    for ave in (10, 11, 12):
        lines.append({"kind": "local", "name": f"{ave} Avenue SE",
                      "points": pts([(MACLEOD_LON, AVENUE_LAT[ave]), (street_lon(4, "SE"), AVENUE_LAT[ave])])})
    lines.append({"kind": "local", "name": "4 Street SE",
                  "points": pts([(street_lon(4, "SE"), AVENUE_LAT[9]), (street_lon(4, "SE"), AVENUE_LAT[12])])})
    return lines


def merge(*parts):
    out = {"areas": [], "lines": [], "labels": []}
    for p in parts:
        for k in out:
            out[k].extend(p.get(k, []))
    return out
