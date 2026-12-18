//! One FLAC frame decoder, mirroring `FlacReader.decodeNext` in FlacCodec.kt. Anything unusual is reported as
//! `Unsupported`, and Kotlin then decodes that frame itself, so behaviour on odd or damaged files is unchanged.

#[derive(Debug, PartialEq, Eq)]
pub enum Stop {
    /// The data ends inside the frame.
    NeedMore,
    /// Not a frame this decoder handles.
    Unsupported,
}

struct Reader<'a> {
    data: &'a [u8],
    pos: usize,
    acc: u64,
    n: u32,
}

impl Reader<'_> {
    #[inline]
    fn byte(&mut self) -> Result<u64, Stop> {
        let b = *self.data.get(self.pos).ok_or(Stop::NeedMore)?;
        self.pos += 1;
        Ok(b as u64)
    }
    #[inline]
    fn bits(&mut self, n: u32) -> Result<u32, Stop> {
        if n == 0 {
            return Ok(0);
        }
        if n > 32 {
            return Err(Stop::Unsupported);
        }
        if self.n < n {
            // take four bytes at once while there is room for them
            if self.n <= 32 {
                if let Some(w) = self.data.get(self.pos..self.pos + 4) {
                    self.acc =
                        (self.acc << 32) | u32::from_be_bytes([w[0], w[1], w[2], w[3]]) as u64;
                    self.pos += 4;
                    self.n += 32;
                }
            }
            while self.n < n {
                self.acc = (self.acc << 8) | self.byte()?;
                self.n += 8;
            }
        }
        self.n -= n;
        Ok(((self.acc >> self.n) & ((1u64 << n) - 1)) as u32)
    }
    #[inline]
    fn signed(&mut self, n: u32) -> Result<i32, Stop> {
        let v = self.bits(n)?;
        Ok(if n == 0 {
            0
        } else {
            ((v << (32 - n)) as i32) >> (32 - n)
        })
    }
    #[inline]
    fn unary(&mut self) -> Result<u32, Stop> {
        let mut q = 0u32;
        loop {
            if self.n == 0 {
                self.acc = self.byte()?;
                self.n = 8;
            }
            let avail = self.acc & (u64::MAX >> (64 - self.n));
            if avail == 0 {
                q = q.wrapping_add(self.n);
                self.n = 0;
                continue;
            }
            let lz = self.n - (64 - avail.leading_zeros());
            self.n -= lz + 1;
            return Ok(q.wrapping_add(lz));
        }
    }
    /// Bytes used so far, counting a partly read byte as used.
    fn consumed(&self) -> usize {
        self.pos - (self.n / 8) as usize
    }
}

/// Decodes the frame at the start of `data`. Returns (samples per channel, bytes used).
pub fn decode(data: &[u8], left: &mut [i32], right: &mut [i32]) -> Result<(usize, usize), Stop> {
    let mut r = Reader {
        data,
        pos: 0,
        acc: 0,
        n: 0,
    };
    if r.bits(14)? != 0x3FFE {
        return Err(Stop::Unsupported);
    }
    r.bits(2)?;
    let bs_code = r.bits(4)?;
    let sr_code = r.bits(4)?;
    let assign = r.bits(4)?;
    let size_code = r.bits(3)?;
    r.bits(1)?;
    let first = r.bits(8)?;
    if first >= 0x80 {
        for _ in 1..(first as u8).leading_ones() {
            r.bits(8)?;
        }
    }
    let n = match bs_code {
        1 => 192,
        2..=5 => 576usize << (bs_code - 2),
        6 => r.bits(8)? as usize + 1,
        7 => r.bits(16)? as usize + 1,
        8..=15 => 256usize << (bs_code - 8),
        _ => return Err(Stop::Unsupported),
    };
    match sr_code {
        12 => r.bits(8)?,
        13 | 14 => r.bits(16)?,
        _ => 0,
    };
    r.bits(8)?; // header CRC (not checked, like the Kotlin reader)
    let bps = match size_code {
        1 => 8,
        2 => 12,
        5 => 20,
        6 => 24,
        _ => 16,
    };
    let channels = if assign < 8 { assign + 1 } else { 2 };
    if channels > 2 || assign > 10 || n > left.len() || n > right.len() {
        return Err(Stop::Unsupported);
    }
    let (l, rr) = (&mut left[..n], &mut right[..n]);
    subframe(&mut r, l, bps + u32::from(assign == 9))?;
    if channels == 2 {
        subframe(&mut r, rr, bps + u32::from(assign == 8 || assign == 10))?;
    }
    match assign {
        8 => l
            .iter()
            .zip(rr.iter_mut())
            .for_each(|(a, b)| *b = a.wrapping_sub(*b)),
        9 => l
            .iter_mut()
            .zip(rr.iter())
            .for_each(|(a, b)| *a = a.wrapping_add(*b)),
        10 => l.iter_mut().zip(rr.iter_mut()).for_each(|(a, b)| {
            let s = *b;
            let m = (*a << 1) | (s & 1);
            *a = m.wrapping_add(s) >> 1;
            *b = m.wrapping_sub(s) >> 1;
        }),
        _ => {}
    }
    if channels == 1 {
        rr.copy_from_slice(l);
    }
    // the footer CRC starts at the next byte boundary
    let end = r.consumed() + 2;
    if end > data.len() {
        return Err(Stop::NeedMore);
    }
    Ok((n, end))
}

fn subframe(r: &mut Reader, x: &mut [i32], bps: u32) -> Result<(), Stop> {
    let n = x.len();
    r.bits(1)?;
    let kind = r.bits(6)?;
    let mut wasted = 0;
    if r.bits(1)? == 1 {
        wasted = r.unary()?.saturating_add(1);
    }
    let eff = bps.checked_sub(wasted).ok_or(Stop::Unsupported)?;
    match kind {
        0 => {
            let v = r.signed(eff)?;
            x.fill(v);
        }
        1 => {
            for v in x.iter_mut() {
                *v = r.signed(eff)?;
            }
        }
        8..=15 => {
            let o = (kind - 8) as usize;
            for v in x.get_mut(..o).ok_or(Stop::Unsupported)? {
                *v = r.signed(eff)?;
            }
            residual(r, x, o)?;
            for i in o..n {
                let p = match o {
                    1 => x[i - 1],
                    2 => x[i - 1].wrapping_mul(2).wrapping_sub(x[i - 2]),
                    3 => x[i - 1]
                        .wrapping_mul(3)
                        .wrapping_sub(x[i - 2].wrapping_mul(3))
                        .wrapping_add(x[i - 3]),
                    4 => x[i - 1]
                        .wrapping_mul(4)
                        .wrapping_sub(x[i - 2].wrapping_mul(6))
                        .wrapping_add(x[i - 3].wrapping_mul(4))
                        .wrapping_sub(x[i - 4]),
                    _ => break,
                };
                x[i] = x[i].wrapping_add(p);
            }
        }
        32..=63 => {
            let o = (kind - 31) as usize;
            for v in x.get_mut(..o).ok_or(Stop::Unsupported)? {
                *v = r.signed(eff)?;
            }
            let prec = r.bits(4)? + 1;
            let shift = r.signed(5)?;
            let mut q = [0i32; 32];
            for c in q[..o].iter_mut() {
                *c = r.signed(prec)?;
            }
            residual(r, x, o)?;
            q[..o].reverse();
            match o {
                8 => predict::<8>(x, &q, shift as u32),
                12 => predict::<12>(x, &q, shift as u32),
                _ => {
                    for i in o..n {
                        let s: i64 = q[..o]
                            .iter()
                            .zip(&x[i - o..i])
                            .map(|(&c, &v)| c as i64 * v as i64)
                            .sum();
                        x[i] = x[i].wrapping_add((s >> (shift as u32 & 63)) as i32);
                    }
                }
            }
        }
        _ => return Err(Stop::Unsupported),
    }
    if wasted > 0 {
        x.iter_mut().for_each(|v| *v = v.wrapping_shl(wasted));
    }
    Ok(())
}

fn predict<const O: usize>(x: &mut [i32], q: &[i32; 32], shift: u32) {
    for i in O..x.len() {
        let w: &[i32; O] = x[i - O..i].try_into().expect("window");
        let mut s = 0i64;
        for j in 0..O {
            s += q[j] as i64 * w[j] as i64;
        }
        x[i] = x[i].wrapping_add((s >> (shift & 63)) as i32);
    }
}

fn residual(r: &mut Reader, x: &mut [i32], o: usize) -> Result<(), Stop> {
    let method = r.bits(2)?;
    let order = r.bits(4)?;
    let (parts, size) = (1usize << order, x.len() >> order);
    let pbits = if method == 0 { 4 } else { 5 };
    for k in 0..parts {
        let rice = r.bits(pbits)?;
        let from = if k == 0 { o } else { k * size };
        let to = (k + 1) * size;
        if from >= to {
            continue;
        }
        let part = x.get_mut(from..to).ok_or(Stop::Unsupported)?;
        if rice == (1 << pbits) - 1 {
            let raw = r.bits(5)?;
            for v in part {
                *v = r.signed(raw)?;
            }
        } else {
            for v in part {
                let q = r.unary()?;
                let u = q.wrapping_shl(rice) | r.bits(rice)?;
                *v = (u >> 1) as i32 ^ -((u & 1) as i32);
            }
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::flac_enc::{Encoder, BLOCK};

    fn noise(seed: u32, n: usize) -> Vec<i32> {
        let mut s = seed;
        (0..n)
            .map(|i| {
                s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                let tone = ((i as f64 * 0.031).sin() * 9000.0) as i32;
                (tone + (s >> 22) as i32 - 512).clamp(-32768, 32767)
            })
            .collect()
    }

    #[test]
    fn round_trips_and_survives_damage() {
        let window: Vec<f64> = vec![1.0; BLOCK];
        let mut enc = Encoder::default();
        let (mut l, mut r) = (vec![0; 65536], vec![0; 65536]);
        for n in [1usize, 2, 5, 63, 64, 255, 257, 1000, BLOCK] {
            let (a, b) = (noise(1, n), noise(7, n));
            let frame = enc.encode(&a, &b, 200_000, &window).unwrap().to_vec();
            assert_eq!(
                decode(&frame, &mut l, &mut r),
                Ok((n, frame.len())),
                "n={n}"
            );
            assert_eq!((&l[..n], &r[..n]), (&a[..], &b[..]));
            for cut in 0..frame.len() {
                assert_eq!(decode(&frame[..cut], &mut l, &mut r), Err(Stop::NeedMore));
            }
            // damaged input may decode to nonsense or be refused, but must never panic
            let mut s = 12345u32;
            for _ in 0..4000 {
                let mut bad = frame.clone();
                for _ in 0..3 {
                    s = s.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                    let at = (s >> 8) as usize % bad.len();
                    bad[at] ^= (s >> 24) as u8;
                }
                let _ = decode(&bad, &mut l, &mut r);
            }
        }
    }
}
