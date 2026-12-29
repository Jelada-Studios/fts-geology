#!/usr/bin/env python3
"""Statistics for the file of an automatic experiment run (/geology experiment run <plan>).

Usage:
    python analyse.py <run file .csv> [<more run files .csv> ...] [--out <picture file .png or .svg>] [--svg]

Reads the rows the runs wrote (one row a house a repeat; several files, of several worlds, are taken together) and
prints, with no interpretation:
  0. which plans the files hold: rows are taken together only where the quake (fault type, Mw, depth) and the
     reference house are the same; files of different plans are analysed one plan after the other, never mixed;
  1. for each distance and house group (reference, each factor at each of its levels, combined): n, mean and
     standard deviation of the damage ratio (gone / blocks), its smallest and largest value, and the mean risk score;
  2. for each factor level at each distance, the Mann-Whitney U test of its damage ratios against the reference
     house's at that distance (exact when both groups have 20 rows or fewer: the whole permutation distribution of the
     rank sum, on mid-ranks where values tie, two-sided p = share of splits with |U - m n / 2| at least the observed;
     else the normal approximation with tie and continuity corrections), and the rank-biserial correlation;
  3. Spearman's rho between risk_score and the damage ratio, with its two-sided p-value (exact over every ordering
     for 8 houses or fewer, else Student t with n - 2 degrees of freedom), on house means: one point per house per run (its mean risk score and mean damage ratio
     over the repeats), as the repeats of one house are not independent of each other; n is the number of houses;
  4. the combined house against the sum of the single-factor excess damages at its distance:
     expected = reference + sum over its changed factors of (factor house - reference), by means and repeat by repeat;
  5. a scatter plot of the damage ratio against risk_score, one point per row (house x repeat), so the points of one
     house are not independent (PNG with matplotlib where it is installed, else SVG).

Check of the statistics: python test_analyse.py (beside this file).

Python 3, standard library only (matplotlib optional, for PNG).
"""

import csv
import math
import os
import sys
from collections import OrderedDict

FACTORS = ["material", "footing", "isolator", "soil"]
HOUSE_COLUMNS = {"material": "house_material", "footing": "house_footing", "isolator": "house_isolator",
                 "soil": "house_soil"}


# === Small statistics ========================================================

def mean(xs):
    return sum(xs) / len(xs) if xs else float("nan")


def sd(xs):
    """Sample standard deviation (n - 1); nan for fewer than two values."""
    if len(xs) < 2:
        return float("nan")
    m = mean(xs)
    return math.sqrt(sum((x - m) ** 2 for x in xs) / (len(xs) - 1))


def ranks(xs):
    """Ranks from 1, ties given their mean rank."""
    order = sorted(range(len(xs)), key=lambda i: xs[i])
    out = [0.0] * len(xs)
    i = 0
    while i < len(order):
        j = i
        while j + 1 < len(order) and xs[order[j + 1]] == xs[order[i]]:
            j += 1
        r = (i + j) / 2.0 + 1.0
        for k in range(i, j + 1):
            out[order[k]] = r
        i = j + 1
    return out


def normal_sf(z):
    """P(Z > z) for a standard normal Z."""
    return 0.5 * math.erfc(z / math.sqrt(2.0))


def u_distribution(m, n):
    """Counts of the Mann-Whitney U for group sizes m and n with no ties: list indexed by U."""
    # f[i][j] is the list of counts for sizes i and j.
    prev_row = [[1] for _ in range(n + 1)]  # i = 0: one way, U = 0
    for i in range(1, m + 1):
        row = [[1]]  # j = 0
        for j in range(1, n + 1):
            a = row[j - 1]               # the largest value is from the second group: U unchanged
            b = prev_row[j]              # the largest value is from the first group: U grows by j
            size = i * j + 1
            c = [0] * size
            for k, v in enumerate(a):
                c[k] += v
            for k, v in enumerate(b):
                c[k + j] += v
            row.append(c)
        prev_row = row
    return prev_row[n]


EXACT_MAX = 20


def exact_two_sided(r, m):
    """Exact two-sided p of the rank sum of the first m of the mid-ranks r (ties allowed).

    Every way of choosing m of the N values for the first group is equally likely under the null hypothesis; the
    p-value is the share of them whose rank sum lies at least as far from its mean m (N + 1) / 2 as the observed one.
    Counted by dynamic programming on doubled ranks (mid-ranks are whole or half numbers), so no float compares.

    >>> round(exact_two_sided(ranks([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]), 5), 6)   # U = 0, 5 v 5: 2 / 252
    0.007937
    """
    big_n = len(r)
    w = [int(round(2 * v)) for v in r]
    total_w = sum(w)
    # dp[k][s]: ways to choose k values with doubled rank sum s.
    dp = [[0] * (total_w + 1) for _ in range(m + 1)]
    dp[0][0] = 1
    for i, wi in enumerate(w):
        for k in range(min(i + 1, m), 0, -1):
            prev, cur = dp[k - 1], dp[k]
            for s_ in range(total_w - wi, -1, -1):
                if prev[s_]:
                    cur[s_ + wi] += prev[s_]
    obs = sum(w[:m])
    mu2 = m * (big_n + 1)          # doubled mean rank sum
    far = abs(obs - mu2)
    ways = dp[m]
    hit = sum(c for s_, c in enumerate(ways) if c and abs(s_ - mu2) >= far)
    return min(1.0, hit / float(sum(ways)))


def mann_whitney(x, y):
    """U of x against y, two-sided p, the method, and the rank-biserial r (above 0 where x tends to be larger)."""
    m, n = len(x), len(y)
    if m == 0 or n == 0:
        return float("nan"), float("nan"), "none", float("nan")
    allv = list(x) + list(y)
    r = ranks(allv)
    r1 = sum(r[:m])
    u1 = r1 - m * (m + 1) / 2.0
    rb = 2.0 * u1 / (m * n) - 1.0
    ties = len(set(allv)) < len(allv)
    if m <= EXACT_MAX and n <= EXACT_MAX:
        if len(set(allv)) == 1:
            return u1, 1.0, "exact (all values equal)", rb
        return u1, exact_two_sided(r, m), "exact-ties" if ties else "exact", rb
    # Normal approximation, with the tie correction of the variance and a continuity correction.
    big_n = m + n
    groups = {}
    for v in allv:
        groups[v] = groups.get(v, 0) + 1
    tie_term = sum(t ** 3 - t for t in groups.values())
    var = m * n / 12.0 * ((big_n + 1) - tie_term / (big_n * (big_n - 1)))
    if var <= 0:
        return u1, 1.0, "normal (all values equal)", rb
    mu = m * n / 2.0
    z = (abs(u1 - mu) - 0.5) / math.sqrt(var)
    z = max(z, 0.0)
    return u1, min(1.0, 2.0 * normal_sf(z)), "normal", rb


def betacf(a, b, x):
    """Continued fraction of the incomplete beta function (Numerical Recipes, betacf)."""
    eps, fpmin = 3e-16, 1e-300
    qab, qap, qam = a + b, a + 1.0, a - 1.0
    c, d = 1.0, 1.0 - qab * x / qap
    if abs(d) < fpmin:
        d = fpmin
    d = 1.0 / d
    h = d
    for m in range(1, 400):
        m2 = 2 * m
        aa = m * (b - m) * x / ((qam + m2) * (a + m2))
        d = 1.0 + aa * d
        d = fpmin if abs(d) < fpmin else d
        c = 1.0 + aa / c
        c = fpmin if abs(c) < fpmin else c
        d = 1.0 / d
        h *= d * c
        aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
        d = 1.0 + aa * d
        d = fpmin if abs(d) < fpmin else d
        c = 1.0 + aa / c
        c = fpmin if abs(c) < fpmin else c
        d = 1.0 / d
        delta = d * c
        h *= delta
        if abs(delta - 1.0) < eps:
            break
    return h


def betai(a, b, x):
    """Regularised incomplete beta I_x(a, b)."""
    if x <= 0.0:
        return 0.0
    if x >= 1.0:
        return 1.0
    lbeta = math.lgamma(a + b) - math.lgamma(a) - math.lgamma(b)
    front = math.exp(lbeta + a * math.log(x) + b * math.log(1.0 - x))
    if x < (a + 1.0) / (a + b + 2.0):
        return front * betacf(a, b, x) / a
    return 1.0 - front * betacf(b, a, 1.0 - x) / b


def t_two_sided(t, df):
    """Two-sided p of Student's t with df degrees of freedom."""
    if df <= 0 or math.isnan(t):
        return float("nan")
    return betai(df / 2.0, 0.5, df / (df + t * t))


def pearson(x, y):
    mx, my = mean(x), mean(y)
    sxy = sum((a - mx) * (b - my) for a, b in zip(x, y))
    sxx = sum((a - mx) ** 2 for a in x)
    syy = sum((b - my) ** 2 for b in y)
    if sxx <= 0 or syy <= 0:
        return float("nan")
    return sxy / math.sqrt(sxx * syy)


SPEARMAN_EXACT_MAX = 8


def spearman(x, y):
    """rho, two-sided p, n. For n up to SPEARMAN_EXACT_MAX the p is exact (every ordering of y against x counted,
    share with |rho| at least the observed); above, Student's t with n - 2 degrees of freedom.

    >>> round(spearman([1, 2, 3, 4], [1, 2, 3, 4])[1], 6)   # rho 1 with 4 points: 2 of 24 orderings
    0.083333
    """
    n = len(x)
    if n < 3:
        return float("nan"), float("nan"), n
    rx, ry = ranks(x), ranks(y)
    rho = pearson(rx, ry)
    if math.isnan(rho):
        return rho, float("nan"), n
    if n <= SPEARMAN_EXACT_MAX:
        import itertools
        hit = total = 0
        for perm in itertools.permutations(ry):
            total += 1
            r = pearson(rx, list(perm))
            if not math.isnan(r) and abs(r) >= abs(rho) - 1e-12:
                hit += 1
        return rho, hit / float(total), n
    if abs(rho) >= 1.0:
        return rho, 0.0, n
    t = rho * math.sqrt((n - 2) / (1.0 - rho * rho))
    return rho, t_two_sided(t, n - 2), n


# === Reading the file ========================================================

def number(s):
    try:
        return float(s)
    except (TypeError, ValueError):
        return float("nan")


def read_rows(path):
    with open(path, newline="", encoding="utf-8-sig") as f:
        rows = list(csv.DictReader(f))
    out = []
    skipped = 0
    for r in rows:
        blocks, gone = number(r.get("blocks")), number(r.get("gone"))
        if not (blocks > 0) or math.isnan(gone):
            skipped += 1
            continue
        r["_damage"] = gone / blocks
        r["_risk"] = number(r.get("risk_score"))
        r["_distance"] = int(number(r.get("target_distance"))) if not math.isnan(number(r.get("target_distance"))) else -1
        rep = int(number(r.get("repeat"))) if not math.isnan(number(r.get("repeat"))) else -1
        # A repeat is one quake: the run and its repeat number name it, across files.
        r["_repeat"] = (r.get("run_id", ""), rep)
        # What the house is: its four factors.
        r["_variant"] = tuple(r.get(HOUSE_COLUMNS[f], "") for f in FACTORS)
        # The quake: fault type, Mw and depth (rounded as the file writes them).
        r["_quake"] = (r.get("fault_type", ""), round(number(r.get("mw")), 2), round(number(r.get("depth_km")), 2))
        out.append(r)
    return out, skipped


def fmt(v, places=4):
    if v is None or (isinstance(v, float) and math.isnan(v)):
        return "-"
    return ("%." + str(places) + "f") % v


def pfmt(p):
    if p is None or math.isnan(p):
        return "-"
    return "%.4g" % p


# === The picture =============================================================

COLOURS = ["#1b6ca8", "#d1495b", "#edae49", "#00798c", "#66a182", "#8d5a97", "#30362f", "#c05805"]
MARKERS = ["o", "s", "^", "D", "v", "P"]


def plot(rows, out_path, force_svg):
    factors = list(OrderedDict.fromkeys(r["factor"] for r in rows))
    distances = sorted(set(r["_distance"] for r in rows))
    pts = [r for r in rows if not math.isnan(r["_risk"])]
    use_svg = force_svg or out_path.lower().endswith(".svg")
    if not use_svg:
        try:
            import matplotlib
            matplotlib.use("Agg")
            import matplotlib.pyplot as plt
        except ImportError:
            use_svg = True
            out_path = os.path.splitext(out_path)[0] + ".svg"
    if not use_svg:
        fig, ax = plt.subplots(figsize=(8, 5.5), dpi=150)
        for fi, f in enumerate(factors):
            for di, d in enumerate(distances):
                sel = [r for r in pts if r["factor"] == f and r["_distance"] == d]
                if not sel:
                    continue
                ax.scatter([r["_risk"] for r in sel], [r["_damage"] for r in sel], s=28,
                           color=COLOURS[fi % len(COLOURS)], marker=MARKERS[di % len(MARKERS)], alpha=0.8,
                           edgecolors="none", label="%s, %d" % (f, d))
        ax.set_xlabel("risk_score")
        ax.set_ylabel("damage ratio (gone / blocks)")
        ax.set_title("one point per row (house x repeat); the rows of one house are not independent", fontsize=8)
        ax.grid(True, color="#dddddd", linewidth=0.6)
        ax.legend(fontsize=7, ncol=2, frameon=False)
        fig.tight_layout()
        fig.savefig(out_path)
        plt.close(fig)
        return out_path
    # A plain SVG, written by hand.
    w, h, ml, mr, mt, mb = 760, 510, 70, 190, 30, 55
    xs = [r["_risk"] for r in pts] or [0.0, 1.0]
    ys = [r["_damage"] for r in pts] or [0.0, 1.0]
    x0, x1 = min(xs), max(xs)
    y0, y1 = 0.0, max(ys)
    if x1 - x0 < 1e-9:
        x0, x1 = x0 - 1, x1 + 1
    if y1 - y0 < 1e-9:
        y1 = y0 + 0.01
    pw, ph = w - ml - mr, h - mt - mb

    def sx(v):
        return ml + (v - x0) / (x1 - x0) * pw

    def sy(v):
        return mt + ph - (v - y0) / (y1 - y0) * ph

    parts = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" font-family="sans-serif" font-size="11">' % (w, h),
             '<rect width="100%" height="100%" fill="white"/>',
             '<rect x="%d" y="%d" width="%d" height="%d" fill="none" stroke="#999"/>' % (ml, mt, pw, ph)]
    for i in range(6):
        xv = x0 + (x1 - x0) * i / 5.0
        yv = y0 + (y1 - y0) * i / 5.0
        parts.append('<line x1="%.1f" y1="%d" x2="%.1f" y2="%d" stroke="#eee"/>' % (sx(xv), mt, sx(xv), mt + ph))
        parts.append('<line x1="%d" y1="%.1f" x2="%d" y2="%.1f" stroke="#eee"/>' % (ml, sy(yv), ml + pw, sy(yv)))
        parts.append('<text x="%.1f" y="%d" text-anchor="middle">%.3g</text>' % (sx(xv), mt + ph + 16, xv))
        parts.append('<text x="%d" y="%.1f" text-anchor="end">%.3g</text>' % (ml - 6, sy(yv) + 4, yv))
    parts.append('<text x="%.1f" y="%d" text-anchor="middle">risk_score</text>' % (ml + pw / 2.0, h - 12))
    parts.append('<text x="%.1f" y="%d" text-anchor="middle" font-size="10">one point per row (house x repeat); the rows of'
                 ' one house are not independent</text>' % (ml + pw / 2.0, mt - 6))
    parts.append('<text x="16" y="%.1f" text-anchor="middle" transform="rotate(-90 16 %.1f)">damage ratio (gone / blocks)</text>'
                 % (mt + ph / 2.0, mt + ph / 2.0))
    ly = mt + 10
    for fi, f in enumerate(factors):
        col = COLOURS[fi % len(COLOURS)]
        for di, d in enumerate(distances):
            sel = [r for r in pts if r["factor"] == f and r["_distance"] == d]
            if not sel:
                continue
            for r in sel:
                cx, cy = sx(r["_risk"]), sy(r["_damage"])
                if di % 3 == 0:
                    parts.append('<circle cx="%.1f" cy="%.1f" r="4" fill="%s" fill-opacity="0.8"/>' % (cx, cy, col))
                elif di % 3 == 1:
                    parts.append('<rect x="%.1f" y="%.1f" width="7" height="7" fill="%s" fill-opacity="0.8"/>' % (cx - 3.5, cy - 3.5, col))
                else:
                    parts.append('<path d="M%.1f %.1f l4 7 h-8 z" fill="%s" fill-opacity="0.8"/>' % (cx, cy - 4, col))
            shape = ['circle', 'square', 'triangle'][di % 3]
            parts.append('<text x="%d" y="%d" fill="%s">%s, %d (%s)</text>' % (ml + pw + 12, ly, col, f, d, shape))
            ly += 15
    parts.append("</svg>")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(parts))
    return out_path


# === The report ==============================================================

def group_key(r):
    """A house group: distance, factor, level and what the house is."""
    return (r["_distance"], r["factor"], r.get("level", ""), r["_variant"])


def analyse_plan(rows):
    """Sections 1 to 4 for the rows of one plan (one quake, one reference house)."""
    groups = OrderedDict()
    for r in rows:
        groups.setdefault(group_key(r), []).append(r)

    def order(item):
        d, f, lvl, _ = item[0]
        return (d, f != "reference", f == "combined", f, lvl)

    refs = {}
    for key, rs in groups.items():
        if key[1] == "reference":
            refs.setdefault(key[0], []).extend(rs)

    print("1. Damage ratio (gone / blocks) by distance and house")
    print("%-8s %-10s %-20s %3s %9s %9s %9s %9s %10s" % ("distance", "factor", "level", "n", "mean", "sd", "min", "max",
                                                         "risk_mean"))
    for (d, f, lvl, _), rs in sorted(groups.items(), key=order):
        dm = [r["_damage"] for r in rs]
        rk = [r["_risk"] for r in rs if not math.isnan(r["_risk"])]
        print("%-8d %-10s %-20s %3d %9s %9s %9s %9s %10s" % (d, f, lvl, len(dm), fmt(mean(dm)),
                                                              fmt(sd(dm)), fmt(min(dm)), fmt(max(dm)), fmt(mean(rk), 3)))
    print()

    print("2. Mann-Whitney U: each factor level against the reference house at the same distance")
    print("%-8s %-10s %-20s %4s %4s %9s %10s %-10s %9s %10s" % ("distance", "factor", "level", "n1", "n2", "U", "p", "method",
                                                                 "r_rb", "mean_diff"))
    for (d, f, lvl, _), rs in sorted(groups.items(), key=order):
        if f == "reference":
            continue
        ref = refs.get(d)
        if not ref:
            continue
        x = [r["_damage"] for r in rs]
        y = [r["_damage"] for r in ref]
        u, p, method, rb = mann_whitney(x, y)
        print("%-8d %-10s %-20s %4d %4d %9s %10s %-10s %9s %10s" % (d, f, lvl, len(x), len(y), fmt(u, 1),
                                                                     pfmt(p), method.split(" ")[0], fmt(rb, 3),
                                                                     fmt(mean(x) - mean(y))))
    print("   (exact: whole permutation distribution, exact-ties: the same on mid-ranks; normal: groups over %d rows)"
          % EXACT_MAX)
    print()

    print("3. Spearman's rho: risk_score against damage ratio, on house means")
    # One point per house per run: the mean of its repeats (the repeats of one house are not independent).
    houses = OrderedDict()
    for r in rows:
        if math.isnan(r["_risk"]):
            continue
        houses.setdefault((r.get("run_id", ""),) + group_key(r), []).append(r)
    pts = [(mean([r["_risk"] for r in rs]), mean([r["_damage"] for r in rs]), key[1]) for key, rs in houses.items()]
    rho, p, n = spearman([a for a, _, _ in pts], [b for _, b, _ in pts])
    n_rows = sum(len(rs) for rs in houses.values())
    print("n %d houses (from %d rows; one point = one house in one run, mean over its repeats)" % (n, n_rows))
    how = "exact, every ordering" if n <= SPEARMAN_EXACT_MAX else "t approximation, %d degrees of freedom" % (n - 2)
    print("rho %s   p %s   (%s)" % (fmt(rho), pfmt(p), how))
    for d in sorted(set(r["_distance"] for r in rows)):
        sel = [(a, b) for a, b, dd in pts if dd == d]
        rho_d, p_d, n_d = spearman([a for a, _ in sel], [b for _, b in sel])
        print("  distance %d: n %d houses   rho %s   p %s" % (d, n_d, fmt(rho_d), pfmt(p_d)))
    print()

    print("4. Combined house against the sum of the single-factor excess damages")
    combined = [(key, rs) for key, rs in groups.items() if key[1] == "combined"]
    if not combined:
        print("no combined house in these files")
    for (d, _, lvl, cv), rs in combined:
        ref = refs.get(d, [])
        if not ref:
            print("distance %d: no reference house" % d)
            continue
        rv = ref[0]["_variant"]
        changed = [f for i, f in enumerate(FACTORS) if cv[i] != rv[i]]
        single = {}
        for f in changed:
            fi = FACTORS.index(f)
            # The single-factor house of f at the combined house's level of f.
            for key, g in groups.items():
                if key[0] == d and key[1] == f and key[3][fi] == cv[fi]:
                    single[f] = g
        missing = [f for f in changed if f not in single]
        print("distance %d, combined level %s, changed factors: %s" % (d, lvl, ", ".join(changed)))
        if missing:
            print("  no single-factor house at the same level for: %s" % ", ".join(missing))
            continue
        r_mean = mean([r["_damage"] for r in ref])
        c_mean = mean([r["_damage"] for r in rs])
        excess = {f: mean([r["_damage"] for r in single[f]]) - r_mean for f in changed}
        expected = r_mean + sum(excess.values())
        print("  reference mean          %s" % fmt(r_mean))
        for f in changed:
            print("  excess of %-12s  %s" % (f, fmt(excess[f])))
        print("  expected (additive)     %s" % fmt(expected))
        print("  combined mean           %s" % fmt(c_mean))
        print("  combined - expected     %s" % fmt(c_mean - expected))
        # Repeat by repeat: the same quake shook all the houses of one repeat.
        by_rep = {}
        for f, lst in [("reference", ref), ("combined", rs)] + [(f, single[f]) for f in changed]:
            for r in lst:
                by_rep.setdefault(r["_repeat"], {}).setdefault(f, []).append(r["_damage"])
        diffs_rep = []
        for rep in sorted(by_rep):
            g = by_rep[rep]
            if not all(k in g for k in ["reference", "combined"] + changed):
                continue
            rmv = mean(g["reference"])
            e = rmv + sum(mean(g[f]) - rmv for f in changed)
            diffs_rep.append(mean(g["combined"]) - e)
        if diffs_rep:
            print("  combined - expected, repeat by repeat: n %d   mean %s   sd %s   values %s"
                  % (len(diffs_rep), fmt(mean(diffs_rep)), fmt(sd(diffs_rep)), " ".join(fmt(v) for v in diffs_rep)))
    print()


def main(argv):
    if len(argv) < 2 or argv[1] in ("-h", "--help"):
        print(__doc__)
        return 2
    out_path = None
    force_svg = "--svg" in argv
    paths = []
    i = 1
    while i < len(argv):
        if argv[i] == "--out":
            out_path = argv[i + 1]
            i += 2
            continue
        if argv[i] != "--svg":
            paths.append(argv[i])
        i += 1
    path = paths[0]
    rows, skipped = [], 0
    for p in paths:
        rs, sk = read_rows(p)
        rows += rs
        skipped += sk
    print("files: %s" % ", ".join(paths))
    print("rows used: %d (skipped, no damage count: %d)" % (len(rows), skipped))
    if not rows:
        return 1
    runs = sorted(set(r.get("run_id", "") for r in rows))
    print("runs: %s" % ", ".join(runs))
    print("quakes (run, repeat): %d" % len(set(r["_repeat"] for r in rows)))
    diffs = [number(r.get("restore_diffs")) for r in rows]
    print("restore_diffs: sum %s, largest %s" % (fmt(sum(d for d in diffs if not math.isnan(d)), 0),
                                                 fmt(max((d for d in diffs if not math.isnan(d)), default=float("nan")), 0)))
    print()

    # 0. The plans: a quake and a reference house. Rows of different plans are never put in one group.
    ref_of_run = {}
    for r in rows:
        if r["factor"] == "reference":
            ref_of_run.setdefault(r.get("run_id", ""), r["_variant"])
    plans = OrderedDict()
    for r in rows:
        key = (r["_quake"], ref_of_run.get(r.get("run_id", ""), ("?",) * 4))
        plans.setdefault(key, []).append(r)
    seeds = set(r.get("slot_seed", "") for r in rows) - {""}
    if seeds:
        print("slot orders (slot_seed): %d different" % len(seeds))
    print("0. Plans in the files: %d" % len(plans))
    for k, ((ft, mw, dk), refv) in enumerate(plans):
        print("  plan %d: fault %s, Mw %s, depth %s km, reference %s; runs %s" % (
            k + 1, ft, fmt(mw, 2), fmt(dk, 1), "/".join(refv),
            ", ".join(sorted(set(r.get("run_id", "") for r in plans[((ft, mw, dk), refv)])))))
    if len(plans) > 1:
        print("  The files hold different plans: each is analysed on its own below; rows of different plans are not mixed.")
    print()
    for k, (key, prs) in enumerate(plans.items()):
        if len(plans) > 1:
            print("=" * 20 + " plan %d " % (k + 1) + "=" * 20)
        analyse_plan(prs)
    plot_rows = rows

    if out_path is None:
        out_path = os.path.splitext(path)[0] + ("-scatter.svg" if force_svg else "-scatter.png")
    written = plot(plot_rows, out_path, force_svg)
    print("5. Scatter plot: %s" % written)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
