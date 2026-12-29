#!/usr/bin/env python3
"""Checks of analyse.py's statistics against known values. Run: python test_analyse.py (prints OK or fails).

The tied cases' p-values were worked out with scipy 1.18 (stats.permutation_test over every split of the two groups,
statistic |U - m n / 2|, alternative "greater"), which is the definition analyse.py uses; they are written here so the
check needs no scipy.
"""

import itertools
import random
import sys

import analyse

# (x, y, U of x, two-sided exact p)
KNOWN = [
    ([1, 2, 3, 4, 5], [6, 7, 8, 9, 10], 0.0, 2.0 / 252.0),
    ([0, 0, 0, 0.0106, 0.0212], [0, 0.0053, 0.0317, 0.0423, 0.0529], 5.5, 0.1746031746031746),
    ([0, 0, 0, 1, 2], [0, 0, 1, 3, 4], 8.5, 0.4444444444444444),
    ([0.1, 0.1, 0.2, 0.3, 0.3, 0.3], [0.2, 0.4, 0.4, 0.5, 0.6, 0.6, 0.7], 3.5, 0.01048951048951049),
]


def brute(x, y):
    """The same p by listing every split (small groups only)."""
    allv = list(x) + list(y)
    r = analyse.ranks(allv)
    m, big_n = len(x), len(allv)
    mu = m * (big_n + 1) / 2.0
    far = abs(sum(r[:m]) - mu)
    hit = total = 0
    for idx in itertools.combinations(range(big_n), m):
        total += 1
        if abs(sum(r[i] for i in idx) - mu) >= far - 1e-9:
            hit += 1
    return hit / total


def main():
    for x, y, u, p in KNOWN:
        got_u, got_p, method, _ = analyse.mann_whitney(x, y)
        assert abs(got_u - u) < 1e-9, (x, y, got_u, u)
        assert abs(got_p - p) < 1e-12, (x, y, got_p, p, method)
        assert method.startswith("exact"), method
    rnd = random.Random(377)
    for _ in range(40):
        m, n = rnd.randint(2, 7), rnd.randint(2, 7)
        x = [rnd.choice([0, 0, 1, 2, 3]) for _ in range(m)]
        y = [rnd.choice([0, 1, 1, 2, 4]) for _ in range(n)]
        if len(set(x + y)) == 1:
            continue
        assert abs(analyse.mann_whitney(x, y)[1] - brute(x, y)) < 1e-12, (x, y)
    # Without ties the exact p equals twice the smaller tail of the classic U distribution.
    for _ in range(20):
        m, n = rnd.randint(2, 9), rnd.randint(2, 9)
        vals = rnd.sample(range(1000), m + n)
        x, y = vals[:m], vals[m:]
        u = analyse.mann_whitney(x, y)[0]
        counts = analyse.u_distribution(m, n)
        k = int(round(u))
        tail = min(sum(counts[:k + 1]), sum(counts[k:])) / float(sum(counts))
        assert abs(analyse.mann_whitney(x, y)[1] - min(1.0, 2 * tail)) < 1e-12, (x, y)
    # Over 20 rows a group goes to the normal approximation.
    assert analyse.mann_whitney(list(range(21)), list(range(5, 26)))[2] == "normal"
    # Spearman with no ties: rho of a perfect rise is 1; with 4 points 2 of the 24 orderings are as far (exact p).
    rho, p, n = analyse.spearman([1, 2, 3, 4], [10, 20, 30, 40])
    assert rho == 1.0 and n == 4 and abs(p - 2.0 / 24.0) < 1e-12
    # Small n exact p against scipy 1.18 (stats.permutation_test, |rho|, every ordering): 0.0583333 for this case.
    rho, p, n = analyse.spearman([1, 2, 3, 4, 5, 6], [2, 1, 4, 3, 6, 5])
    assert abs(rho - 0.8285714285714285) < 1e-12 and abs(p - 0.058333333333333334) < 1e-9, (rho, p)
    # Above 8 points the t approximation.
    xs = list(range(10))
    rho, p, n = analyse.spearman(xs, [0, 2, 1, 4, 3, 9, 5, 8, 6, 7])
    assert n == 10 and 0 < p < 1
    print("OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
