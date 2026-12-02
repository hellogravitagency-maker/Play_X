"""Minimal zero-dependency ISO/IEC 18004 QR code generator (V1-V4, EC Level L, Byte mode)."""

from __future__ import annotations

_GF_EXP = [0] * 512
_GF_LOG = [0] * 256
_x = 1
for _i in range(255):
    _GF_EXP[_i] = _x
    _GF_LOG[_x] = _i
    _x <<= 1
    if _x & 0x100:
        _x ^= 0x11D
for _i in range(255, 512):
    _GF_EXP[_i] = _GF_EXP[_i - 255]

# (version, size, total_data_bytes, ec_bytes, max_payload_bytes, align_coord)
_SPECS = [
    (1, 21, 19, 7, 17, None),
    (2, 25, 34, 10, 32, 18),
    (3, 29, 55, 15, 53, 22),
    (4, 33, 80, 20, 78, 26),
]

_MASK_FNS = [
    lambda r, c: (r + c) % 2 == 0,
    lambda r, c: r % 2 == 0,
    lambda r, c: c % 3 == 0,
    lambda r, c: (r + c) % 3 == 0,
    lambda r, c: (r // 2 + c // 3) % 2 == 0,
    lambda r, c: (r * c) % 2 + (r * c) % 3 == 0,
    lambda r, c: ((r * c) % 2 + (r * c) % 3) % 2 == 0,
    lambda r, c: ((r + c) % 2 + (r * c) % 3) % 2 == 0,
]


def _gf_mul(a: int, b: int) -> int:
    if a == 0 or b == 0:
        return 0
    return _GF_EXP[_GF_LOG[a] + _GF_LOG[b]]


def _rs_gen_poly(ec_len: int) -> list[int]:
    poly = [1]
    for i in range(ec_len):
        factor = [1, _GF_EXP[i]]
        nxt = [0] * (len(poly) + 1)
        for j, a in enumerate(poly):
            for k, b in enumerate(factor):
                nxt[j + k] ^= _gf_mul(a, b)
        poly = nxt
    return poly


def _rs_remainder(data: list[int], ec_len: int) -> list[int]:
    gen = _rs_gen_poly(ec_len)
    buf = list(data) + [0] * ec_len
    for i in range(len(data)):
        coef = buf[i]
        if coef != 0:
            for j in range(1, len(gen)):
                buf[i + j] ^= _gf_mul(gen[j], coef)
    return buf[len(data):]


def _format_bits(mask: int) -> int:
    # EC level L = 01 (bits 4..3), mask = bits 2..0
    data = (0b01 << 3) | mask
    rem = data << 10
    for bit in range(14, 9, -1):
        if (rem >> bit) & 1:
            rem ^= 0x537 << (bit - 10)
    return ((data << 10) | rem) ^ 0x5412


def _penalty(mat: list[list[int]]) -> int:
    n = len(mat)
    score = 0
    for line in (mat, [[mat[r][c] for r in range(n)] for c in range(n)]):
        for row in line:
            run = 1
            for i in range(1, n):
                if row[i] == row[i - 1]:
                    run += 1
                else:
                    if run >= 5:
                        score += 3 + (run - 5)
                    run = 1
            if run >= 5:
                score += 3 + (run - 5)
    for r in range(n - 1):
        for c in range(n - 1):
            s = mat[r][c] + mat[r][c + 1] + mat[r + 1][c] + mat[r + 1][c + 1]
            if s in (0, 4):
                score += 3
    dark = sum(sum(row) for row in mat)
    pct = (dark * 100) // (n * n)
    score += min(abs(pct - 50) // 5, abs((pct + 4) - 50) // 5) * 10
    return score


def encode_matrix(text: str) -> list[list[bool]]:
    raw = text.encode("utf-8")
    spec = next((s for s in _SPECS if len(raw) <= s[4]), None)
    if spec is None:
        raise ValueError(f"Payload too long for V1-V4 QR ({len(raw)} bytes)")
    _ver, n, data_len, ec_len, _max_b, align = spec

    bits: list[int] = []

    def push(val: int, width: int) -> None:
        for shift in range(width - 1, -1, -1):
            bits.append((val >> shift) & 1)

    push(0b0100, 4)
    push(len(raw), 8)
    for b in raw:
        push(b, 8)
    max_bits = data_len * 8
    term = min(4, max_bits - len(bits))
    push(0, term)
    while len(bits) % 8 != 0:
        bits.append(0)
    data_bytes = [
        sum(bits[i + k] << (7 - k) for k in range(8))
        for i in range(0, len(bits), 8)
    ]
    pads = (0xEC, 0x11)
    idx = 0
    while len(data_bytes) < data_len:
        data_bytes.append(pads[idx % 2])
        idx += 1
    codewords = data_bytes + _rs_remainder(data_bytes, ec_len)
    bitstream = [(cw >> s) & 1 for cw in codewords for s in range(7, -1, -1)]

    base = [[-1] * n for _ in range(n)]

    def place_finder(r0: int, c0: int) -> None:
        for dr in range(-1, 8):
            for dc in range(-1, 8):
                r, c = r0 + dr, c0 + dc
                if 0 <= r < n and 0 <= c < n:
                    if dr in (-1, 7) or dc in (-1, 7):
                        base[r][c] = 0
                    elif dr in (0, 6) or dc in (0, 6) or (2 <= dr <= 4 and 2 <= dc <= 4):
                        base[r][c] = 1
                    else:
                        base[r][c] = 0

    place_finder(0, 0)
    place_finder(0, n - 7)
    place_finder(n - 7, 0)

    if align is not None:
        for dr in range(-2, 3):
            for dc in range(-2, 3):
                base[align + dr][align + dc] = 1 if (abs(dr) == 2 or abs(dc) == 2 or (dr == 0 and dc == 0)) else 0

    for i in range(8, n - 8):
        v = 1 if i % 2 == 0 else 0
        if base[6][i] == -1:
            base[6][i] = v
        if base[i][6] == -1:
            base[i][6] = v

    base[n - 8][8] = 1  # Dark module

    # Reserve format info cells with placeholder -2
    for i in range(9):
        if i != 6:
            if base[8][i] == -1:
                base[8][i] = -2
            if base[i][8] == -1:
                base[i][8] = -2
    for i in range(8):
        if base[8][n - 1 - i] == -1:
            base[8][n - 1 - i] = -2
        if i < 7 and base[n - 1 - i][8] == -1:
            base[n - 1 - i][8] = -2

    best_mat: list[list[int]] | None = None
    best_score = 10**9

    for mask_idx, mask_fn in enumerate(_MASK_FNS):
        mat = [row[:] for row in base]
        b_idx = 0
        col = n - 1
        up = True
        while col > 0:
            if col == 6:
                col -= 1
            rows = range(n - 1, -1, -1) if up else range(n)
            for r in rows:
                for c in (col, col - 1):
                    if mat[r][c] == -1:
                        bit = bitstream[b_idx] if b_idx < len(bitstream) else 0
                        b_idx += 1
                        mat[r][c] = bit ^ (1 if mask_fn(r, c) else 0)
            up = not up
            col -= 2

        fmt = _format_bits(mask_idx)
        coords_a = [
            (8, 0), (8, 1), (8, 2), (8, 3), (8, 4), (8, 5), (8, 7), (8, 8),
            (7, 8), (5, 8), (4, 8), (3, 8), (2, 8), (1, 8), (0, 8),
        ]
        coords_b = [
            (n - 1, 8), (n - 2, 8), (n - 3, 8), (n - 4, 8), (n - 5, 8), (n - 6, 8), (n - 7, 8),
            (8, n - 8), (8, n - 7), (8, n - 6), (8, n - 5), (8, n - 4), (8, n - 3), (8, n - 2), (8, n - 1),
        ]
        for k in range(15):
            bit = (fmt >> (14 - k)) & 1
            ra, ca = coords_a[k]
            rb, cb = coords_b[k]
            mat[ra][ca] = bit
            mat[rb][cb] = bit

        sc = _penalty(mat)
        if sc < best_score:
            best_score = sc
            best_mat = mat

    assert best_mat is not None
    return [[bool(cell) for cell in row] for row in best_mat]


def render_svg(text: str, size_px: int = 220) -> str:
    mat = encode_matrix(text)
    quiet = 2
    n = len(mat)
    total = n + quiet * 2
    rects = [
        f'<rect x="{c + quiet}" y="{r + quiet}" width="1" height="1"/>'
        for r, row in enumerate(mat)
        for c, dark in enumerate(row)
        if dark
    ]
    return (
        f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {total} {total}" '
        f'width="{size_px}" height="{size_px}" shape-rendering="crispEdges">'
        f'<rect width="{total}" height="{total}" fill="#FFFFFF"/>'
        f'<g fill="#0A0A0D">{"".join(rects)}</g></svg>'
    )


def render_ascii(text: str) -> str:
    mat = encode_matrix(text)
    n = len(mat)
    padded = [[False] * (n + 2)] + [[False] + row + [False] for row in mat] + [[False] * (n + 2)]
    lines = []
    for r in range(0, len(padded), 2):
        top = padded[r]
        bot = padded[r + 1] if r + 1 < len(padded) else [False] * len(top)
        chars = []
        for t, b in zip(top, bot):
            if t and b:
                chars.append("█")
            elif t:
                chars.append("▀")
            elif b:
                chars.append("▄")
            else:
                chars.append(" ")
        lines.append("".join(chars))
    return "\n".join(lines)
