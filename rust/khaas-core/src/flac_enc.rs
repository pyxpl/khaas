//! One FLAC frame (16-bit stereo), bit for bit what `FlacWriter.encodeBlock` in FlacCodec.kt produces.
//! The file, seek table and metadata stay in Kotlin. The analysis window is passed in from Kotlin so that both
//! sides use exactly the same numbers.

pub const BLOCK: usize = 4096;
const MAX_ORDER: usize = 12;
const PRECISION: u32 = 12;

struct Bits {
    buf: Vec<u8>,
    acc: u64,
    n: u32,
}

impl Bits {
    fn new() -> Self {
        Self {
            buf: Vec::with_capacity(1 << 14),
            acc: 0,
            n: 0,
        }
    }
    fn clear(&mut self) {
        self.buf.clear();
        self.acc = 0;
        self.n = 0;
    }
    /// The low `bits` bits of `v`, 0..=32.
    #[inline]
    fn put(&mut self, v: i32, bits: u32) {
        if bits == 0 {
            return;
        }
        self.acc = (self.acc << bits) | (v as u64 & ((1u64 << bits) - 1));
        self.n += bits;
        while self.n >= 8 {
            self.buf.push((self.acc >> (self.n - 8)) as u8);
            self.n -= 8;
        }
        self.acc &= (1u64 << self.n) - 1;
    }
    #[inline]
    fn unary(&mut self, q: u32) {
        let mut r = q;
        while r >= 24 {
            self.put(0, 24);
            r -= 24;
        }
        self.put(1, r + 1);
    }
    fn align(&mut self) {
        if self.n > 0 {
            self.put(0, 8 - self.n);
        }
    }
    fn append(&mut self, src: &Bits) {
        for &b in &src.buf {
            self.put(b as i32, 8);
        }
        if src.n > 0 {
            self.put(src.acc as i32, src.n);
        }
    }
}

/// Scratch memory, reused from block to block so that encoding does not allocate.
pub struct Encoder {
    frame: Bits,
    sub: [Bits; 2],
    mid: Vec<i32>,
    side: Vec<i32>,
    res: Vec<i32>,
    res2: Vec<i32>,
    dwin: Vec<f64>,
}

impl Default for Encoder {
    fn default() -> Self {
        Self {
            frame: Bits::new(),
            sub: [Bits::new(), Bits::new()],
            mid: vec![0; BLOCK],
            side: vec![0; BLOCK],
            res: vec![0; BLOCK],
            res2: vec![0; BLOCK],
            dwin: vec![0.0; BLOCK],
        }
    }
}

fn crc8(data: &[u8]) -> u8 {
    const T: [u8; 256] = {
        let mut t = [0u8; 256];
        let mut i = 0;
        while i < 256 {
            let mut c = i as u8;
            let mut k = 0;
            while k < 8 {
                c = if c & 0x80 != 0 {
                    (c << 1) ^ 0x07
                } else {
                    c << 1
                };
                k += 1;
            }
            t[i] = c;
            i += 1;
        }
        t
    };
    data.iter().fold(0, |c, &b| T[(c ^ b) as usize])
}

fn crc16(data: &[u8]) -> u16 {
    const T: [u16; 256] = {
        let mut t = [0u16; 256];
        let mut i = 0;
        while i < 256 {
            let mut c = (i as u16) << 8;
            let mut k = 0;
            while k < 8 {
                c = if c & 0x8000 != 0 {
                    (c << 1) ^ 0x8005
                } else {
                    c << 1
                };
                k += 1;
            }
            t[i] = c;
            i += 1;
        }
        t
    };
    data.iter()
        .fold(0, |c, &b| (c << 8) ^ T[((c >> 8) as u8 ^ b) as usize])
}

/// Rough cost: sum of |2nd difference|. Only used to choose the stereo mode.
fn estimate(x: &[i32]) -> u64 {
    x.windows(3)
        .map(|w| (w[2] - 2 * w[1] + w[0]).unsigned_abs() as u64)
        .sum()
}

impl Encoder {
    /// Encodes `left.len()` (1..=BLOCK) samples per channel as frame number `frame_no`.
    /// `window` is the BLOCK-long analysis window. Returns the finished frame.
    pub fn encode(
        &mut self,
        left: &[i32],
        right: &[i32],
        frame_no: u64,
        window: &[f64],
    ) -> Option<&[u8]> {
        let n = left.len();
        if n == 0 || n > BLOCK || right.len() != n || window.len() != BLOCK {
            return None;
        }
        for i in 0..n {
            self.mid[i] = (left[i] + right[i]) >> 1;
            self.side[i] = left[i] - right[i];
        }
        let el = estimate(left);
        let er = estimate(right);
        let em = estimate(&self.mid[..n]);
        let es = estimate(&self.side[..n]);
        let (indep, ls, rs, ms) = (el + er, el + es, er + es, em + es);
        let best = indep.min(ls).min(rs).min(ms);
        let Self {
            frame,
            sub,
            mid,
            side,
            res,
            res2,
            dwin,
        } = self;
        let (assign, a, b): (i32, &[i32], &[i32]) = if best == ms {
            (10, &mid[..n], &side[..n])
        } else if best == ls {
            (8, left, &side[..n])
        } else if best == rs {
            (9, &side[..n], right)
        } else {
            (1, left, right)
        };
        let bps_a = if assign == 9 { 17 } else { 16 };
        let bps_b = if assign == 8 || assign == 10 { 17 } else { 16 };
        let [sa, sb] = sub;
        let mut work = Work {
            res,
            res2,
            dwin,
            window,
        };
        work.subframe(a, bps_a, sa);
        work.subframe(b, bps_b, sb);

        let f = frame;
        f.clear();
        f.put(0xFFF8, 16); // sync, fixed block size
        let bs_code = if n == BLOCK {
            12
        } else if n <= 256 {
            6
        } else {
            7
        };
        f.put(bs_code, 4);
        f.put(9, 4);
        f.put(assign, 4);
        f.put(4, 3);
        f.put(0, 1);
        utf8(f, frame_no);
        if bs_code == 6 {
            f.put(n as i32 - 1, 8);
        } else if bs_code == 7 {
            f.put(n as i32 - 1, 16);
        }
        let c8 = crc8(&f.buf);
        f.put(c8 as i32, 8);
        f.append(sa);
        f.append(sb);
        f.align();
        let c16 = crc16(&f.buf);
        f.put(c16 as i32, 16);
        Some(&f.buf)
    }
}

fn utf8(b: &mut Bits, v: u64) {
    if v < 0x80 {
        b.put(v as i32, 8);
        return;
    }
    let mut bytes = 2u32;
    while bytes < 7 && v >= (1u64 << (5 * bytes + 1)) {
        bytes += 1;
    }
    b.put(
        ((0xFF00 >> bytes) & 0xFF) | (v >> (6 * (bytes - 1))) as i32,
        8,
    );
    for i in (0..bytes - 1).rev() {
        b.put(0x80 | ((v >> (6 * i)) & 0x3F) as i32, 8);
    }
}

struct Work<'a> {
    res: &'a mut [i32],
    res2: &'a mut [i32],
    dwin: &'a mut [f64],
    window: &'a [f64],
}

impl Work<'_> {
    /// The smallest of: constant, fixed order 0..4, LPC 8 / 12, verbatim.
    fn subframe(&mut self, x: &[i32], bps: u32, out: &mut Bits) {
        let n = x.len();
        out.clear();
        if x.iter().all(|&v| v == x[0]) {
            out.put(0, 8);
            out.put(x[0], bps);
            return;
        }
        let mut best_bits = u64::MAX;
        let mut lpc: Option<([i32; MAX_ORDER], u32)> = None;
        let mut best_order = 0;
        for o in 0..=4.min(n - 1) {
            fixed_residual(x, o, self.res);
            let bits = 8 + (o as u64) * bps as u64 + rice(&self.res[..n], o, None, true);
            if bits < best_bits {
                best_bits = bits;
                best_order = o;
            }
        }
        if n >= 64 {
            for (i, v) in x.iter().enumerate() {
                let w = if n == BLOCK { i } else { i * BLOCK / n };
                self.dwin[i] = *v as f64 * self.window[w];
            }
            let ac = autocorrelate(&self.dwin[..n]);
            if ac[0] > 0.0 {
                let mut ac = ac;
                ac[0] *= 1.0 + 1e-9;
                let coefs = levinson(&ac);
                for o in [8, MAX_ORDER] {
                    let (q, shift) = quantize(&coefs[o - 1][..o]);
                    if !lpc_residual(x, &q[..o], shift, self.res2) {
                        continue;
                    }
                    let bits = 8
                        + 9
                        + (o as u64) * PRECISION as u64
                        + (o as u64) * bps as u64
                        + rice(&self.res2[..n], o, None, true);
                    if bits < best_bits {
                        best_bits = bits;
                        best_order = o;
                        lpc = Some((q, shift));
                    }
                }
            }
        }
        if 8 + n as u64 * bps as u64 <= best_bits {
            out.put(2, 8);
            for &v in x {
                out.put(v, bps);
            }
            return;
        }
        match lpc {
            None => {
                fixed_residual(x, best_order, self.res);
                out.put(0x10 | ((best_order as i32) << 1), 8);
                for &v in &x[..best_order] {
                    out.put(v, bps);
                }
            }
            Some((q, shift)) => {
                lpc_residual(x, &q[..best_order], shift, self.res);
                out.put(0x40 | ((best_order as i32 - 1) << 1), 8);
                for &v in &x[..best_order] {
                    out.put(v, bps);
                }
                out.put(PRECISION as i32 - 1, 4);
                out.put(shift as i32, 5);
                for &c in &q[..best_order] {
                    out.put(c, PRECISION);
                }
            }
        }
        rice(&self.res[..n], best_order, Some(out), false);
    }
}

fn fixed_residual(x: &[i32], o: usize, r: &mut [i32]) {
    let n = x.len();
    match o {
        0 => r[..n].copy_from_slice(x),
        1 => (1..n).for_each(|i| r[i] = x[i] - x[i - 1]),
        2 => (2..n).for_each(|i| r[i] = x[i] - 2 * x[i - 1] + x[i - 2]),
        3 => (3..n).for_each(|i| r[i] = x[i] - 3 * x[i - 1] + 3 * x[i - 2] - x[i - 3]),
        _ => {
            (4..n).for_each(|i| r[i] = x[i] - 4 * x[i - 1] + 6 * x[i - 2] - 4 * x[i - 3] + x[i - 4])
        }
    }
}

/// All lags are accumulated side by side (vectorisable), each still added in the same order as the Kotlin loop.
fn autocorrelate(d: &[f64]) -> [f64; MAX_ORDER + 1] {
    let mut ac = [0.0; MAX_ORDER + 1];
    for i in 0..d.len().min(MAX_ORDER) {
        for l in 0..=i {
            ac[l] += d[i] * d[i - l];
        }
    }
    for w in d.windows(MAX_ORDER + 1) {
        let cur = w[MAX_ORDER];
        for (l, a) in ac.iter_mut().enumerate() {
            *a += cur * w[MAX_ORDER - l];
        }
    }
    ac
}

fn levinson(ac: &[f64; MAX_ORDER + 1]) -> [[f64; MAX_ORDER]; MAX_ORDER] {
    let mut out = [[0.0; MAX_ORDER]; MAX_ORDER];
    let mut a = [0.0; MAX_ORDER + 1];
    let mut tmp = [0.0; MAX_ORDER + 1];
    let mut err = ac[0];
    for m in 1..=MAX_ORDER {
        let mut k = ac[m];
        for j in 1..m {
            k -= a[j] * ac[m - j];
        }
        k /= err;
        for j in 1..m {
            tmp[j] = a[j] - k * a[m - j];
        }
        a[1..m].copy_from_slice(&tmp[1..m]);
        a[m] = k;
        err *= 1.0 - k * k;
        if err <= 0.0 {
            err = 1e-9;
        }
        out[m - 1][..m].copy_from_slice(&a[1..=m]);
    }
    out
}

/// Java's `Math.round`: nearest, halves upwards.
fn java_round(v: f64) -> i64 {
    let f = v.floor();
    (if v - f >= 0.5 { f + 1.0 } else { f }) as i64
}

fn quantize(c: &[f64]) -> ([i32; MAX_ORDER], u32) {
    let mx = c.iter().fold(0.0f64, |m, v| m.max(v.abs()));
    let exponent = if mx <= 0.0 {
        0
    } else {
        ((mx.to_bits() >> 52) & 0x7FF) as i32 - 1023 + 1
    };
    let shift = (PRECISION as i32 - 1 - exponent).clamp(0, 15) as u32;
    let lim = (1i32 << (PRECISION - 1)) - 1;
    let mut q = [0i32; MAX_ORDER];
    let mut e = 0.0;
    for (i, &v) in c.iter().enumerate() {
        e += v * (1u32 << shift) as f64;
        let r = (java_round(e) as i32).clamp(-lim - 1, lim);
        q[i] = r;
        e -= r as f64;
    }
    (q, shift)
}

fn lpc_residual(x: &[i32], q: &[i32], shift: u32, r: &mut [i32]) -> bool {
    match q.len() {
        8 => lpc_fixed_order::<8>(x, q.try_into().expect("order"), shift, r),
        _ => lpc_fixed_order::<12>(x, q.try_into().expect("order"), shift, r),
    }
}

/// The order is a compile-time constant, so the inner dot product is unrolled and vectorised.
fn lpc_fixed_order<const O: usize>(x: &[i32], q: &[i32; O], shift: u32, r: &mut [i32]) -> bool {
    let mut rev = *q;
    rev.reverse();
    for (i, w) in x.windows(O + 1).enumerate() {
        let mut s = 0i64;
        for j in 0..O {
            s += rev[j] as i64 * w[j] as i64;
        }
        let d = w[O] as i64 - (s >> shift);
        if !(-1_000_000_000..=1_000_000_000).contains(&d) {
            return false;
        }
        r[i + O] = d as i32;
    }
    true
}

#[inline]
fn zigzag(v: i32) -> u32 {
    ((v << 1) ^ (v >> 31)) as u32
}

/// Bits needed for the residual after `o` warm-up samples; with `w` it is also written.
fn rice(r: &[i32], o: usize, w: Option<&mut Bits>, quick: bool) -> u64 {
    let n = r.len();
    let mut max_p = 0;
    while max_p < 6 && n.is_multiple_of(1 << (max_p + 1)) && (n >> (max_p + 1)) > o {
        max_p += 1;
    }
    let mut params = [0u32; 64];
    let mut best_params = [0u32; 64];
    let (mut best_p, mut best_cost) = (0, u64::MAX);
    let from_p = if quick { max_p.min(4) } else { 0 };
    let to_p = if quick { max_p.min(4) } else { max_p };
    for p in from_p..=to_p {
        let (parts, size) = (1usize << p, n >> p);
        let mut cost = 6u64;
        for (k, param) in params[..parts].iter_mut().enumerate() {
            let from = if k == 0 { o } else { k * size };
            let to = (k + 1) * size;
            let sum: u64 = r
                .get(from..to)
                .unwrap_or(&[])
                .iter()
                .map(|&v| zigzag(v) as u64)
                .sum();
            let cnt = (to as i64 - from as i64).max(0) as u64;
            let mut kk = 0;
            while kk < 30 && (cnt << (kk + 1)) <= sum {
                kk += 1;
            }
            let c0 = cnt * (kk as u64 + 1) + (sum >> kk);
            let c1 = cnt * (kk as u64 + 2) + (sum >> (kk + 1));
            if c1 < c0 {
                kk += 1;
                cost += c1;
            } else {
                cost += c0;
            }
            *param = kk;
            cost += 5;
        }
        if cost < best_cost {
            best_cost = cost;
            best_p = p;
            best_params[..parts].copy_from_slice(&params[..parts]);
        }
    }
    if let Some(w) = w {
        w.put(1, 2);
        w.put(best_p, 4);
        let (parts, size) = (1usize << best_p, n >> best_p);
        for (k, &kk) in best_params[..parts].iter().enumerate() {
            w.put(kk as i32, 5);
            let from = if k == 0 { o } else { k * size };
            for &v in r.get(from..(k + 1) * size).unwrap_or(&[]) {
                let u = zigzag(v);
                w.unary(u >> kk);
                w.put(u as i32, kk);
            }
        }
    }
    best_cost
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn crc_check_values() {
        assert_eq!(crc8(b"123456789"), 0xF4);
        assert_eq!(crc16(b"123456789"), 0xFEE8);
    }

    #[test]
    fn refuses_bad_sizes() {
        let mut e = Encoder::default();
        let w = vec![1.0; BLOCK];
        assert!(e.encode(&[], &[], 0, &w).is_none());
        assert!(e.encode(&[1], &[1, 2], 0, &w).is_none());
        assert!(e.encode(&[0; BLOCK + 1], &[0; BLOCK + 1], 0, &w).is_none());
        assert!(e.encode(&[1], &[1], 0, &w[1..]).is_none());
    }
}
