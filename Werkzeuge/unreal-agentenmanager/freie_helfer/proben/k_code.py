import math
def dist(p, s):
    """Kürzester Abstand des Punkts p zum Rechteck s = (name, x0, y0, x1, y1)"""
    return math.hypot(max(s[1] - p[0], 0, p[0] - s[3]), max(s[2] - p[1], 0, p[1] - s[4]))
def segrect(a, b, s):
    """Kürzester Abstand der Strecke a-b zum Rechteck"""
    f = lambda t: dist((a[0] + t * (b[0] - a[0]), a[1] + t * (b[1] - a[1])), s)
    lo, hi = 0.0, 1.0
    for _ in range(90):
        m, n = lo + (hi - lo) / 3, hi - (hi - lo) / 3
        if f(m) <= f(n): hi = n
        else: lo = m
    return min(f(lo), f(0.0), f(1.0))
