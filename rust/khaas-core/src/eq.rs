//! Ten-band biquad cascade, identical to `EqCore.process`. Coefficients and filter state belong to Kotlin, so the
//! maths stays in f64 with the same operation order and either side can process the next buffer.

pub const BANDS: usize = 10;
pub const MAX_CHANNELS: usize = 8;
/// b0, b1, b2, a1, a2 for each band.
pub const COEFS: usize = BANDS * 5;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Pcm {
    I16,
    I24,
    I32,
    F32,
}

impl Pcm {
    pub fn from_ordinal(v: i32) -> Option<Self> {
        match v {
            0 => Some(Self::I16),
            1 => Some(Self::I24),
            2 => Some(Self::I32),
            3 => Some(Self::F32),
            _ => None,
        }
    }
    pub fn bytes(self) -> usize {
        match self {
            Self::I16 => 2,
            Self::I24 => 3,
            Self::I32 | Self::F32 => 4,
        }
    }
    pub fn out_bytes(self) -> usize {
        if self == Self::I16 {
            2
        } else {
            4
        }
    }
}

pub struct Settings<'a> {
    pub preamp: f64,
    pub coef: &'a [f64; COEFS],
    pub active: u32,
}

/// Filters `input` (whole frames) into `out`. `z` holds `channels * BANDS * 2` state values.
/// Returns false, without touching anything, when the sizes do not fit.
pub fn process(
    input: &[u8],
    out: &mut [u8],
    enc: Pcm,
    channels: usize,
    s: &Settings,
    z: &mut [f64],
) -> bool {
    if channels == 0 || channels > MAX_CHANNELS || z.len() != channels * BANDS * 2 {
        return false;
    }
    let samples = input.len() / enc.bytes();
    if !input.len().is_multiple_of(enc.bytes() * channels) || out.len() < samples * enc.out_bytes()
    {
        return false;
    }
    // Only the bands that do something, packed once instead of testing all ten for every sample.
    let mut bands = [0usize; BANDS];
    let mut n = 0;
    for b in 0..BANDS {
        if s.active & (1 << b) != 0 {
            bands[n] = b;
            n += 1;
        }
    }
    let bands = &bands[..n];
    match enc {
        Pcm::I16 => run::<2, 2>(
            input,
            out,
            channels,
            s,
            bands,
            z,
            |b| i16::from_ne_bytes(b) as f64 / 32768.0,
            |x| {
                // clamp, then round half to even: the same result as Math.rint followed by the Kotlin clamp,
                // because the clamp limits are whole numbers
                ((x * 32768.0).clamp(-32768.0, 32767.0).rint_in_range() as i16).to_ne_bytes()
            },
        ),
        Pcm::I24 => run::<3, 4>(
            input,
            out,
            channels,
            s,
            bands,
            z,
            |b| (i32::from_le_bytes([0, b[0], b[1], b[2]]) >> 8) as f64 / 8388608.0,
            float_out,
        ),
        Pcm::I32 => run::<4, 4>(
            input,
            out,
            channels,
            s,
            bands,
            z,
            |b| i32::from_ne_bytes(b) as f64 / 2147483648.0,
            float_out,
        ),
        Pcm::F32 => run::<4, 4>(
            input,
            out,
            channels,
            s,
            bands,
            z,
            |b| f32::from_ne_bytes(b) as f64,
            float_out,
        ),
    }
    true
}

/// Round half to even without a library call.
trait RintInRange {
    fn rint_in_range(self) -> f64;
}

impl RintInRange for f64 {
    /// For |x| <= 2^51 (the caller has clamped to the 16-bit range): adding and removing 1.5 * 2^52 makes the CPU's own
    /// round-to-nearest-even do the rounding, which is exactly what Java's Math.rint does. NaN stays NaN.
    #[inline(always)]
    fn rint_in_range(self) -> f64 {
        const MAGIC: f64 = 6_755_399_441_055_744.0;
        (self + MAGIC) - MAGIC
    }
}

fn float_out(x: f64) -> [u8; 4] {
    (if x > 1.0 {
        1.0f32
    } else if x < -1.0 {
        -1.0
    } else {
        x as f32
    })
    .to_ne_bytes()
}

#[allow(clippy::too_many_arguments)]
#[inline(always)]
fn run<const I: usize, const O: usize>(
    input: &[u8],
    out: &mut [u8],
    channels: usize,
    s: &Settings,
    bands: &[usize],
    z: &mut [f64],
    read: impl Fn([u8; I]) -> f64 + Copy,
    write: impl Fn(f64) -> [u8; O] + Copy,
) {
    if channels == 2 {
        stereo(input, out, s, bands, z, read, write);
        return;
    }
    let mut c = 0;
    let (src_all, _) = input.as_chunks::<I>();
    let (dst_all, _) = out.as_chunks_mut::<O>();
    for (src, dst) in src_all.iter().zip(dst_all.iter_mut()) {
        let mut x = read(*src) * s.preamp;
        let base = c * BANDS;
        for &b in bands {
            let k = &s.coef[b * 5..b * 5 + 5];
            let zi = (base + b) * 2;
            let y = k[0] * x + z[zi];
            z[zi] = k[1] * x - k[3] * y + z[zi + 1];
            z[zi + 1] = k[2] * x - k[4] * y;
            x = y;
        }
        *dst = write(x);
        c += 1;
        if c == channels {
            c = 0;
        }
    }
}

/// Left and right side by side, which lets the compiler use one two-lane vector instruction for both.
#[inline(always)]
fn stereo<const I: usize, const O: usize>(
    input: &[u8],
    out: &mut [u8],
    s: &Settings,
    bands: &[usize],
    z: &mut [f64],
    read: impl Fn([u8; I]) -> f64,
    write: impl Fn(f64) -> [u8; O],
) {
    // state per active band: [z0 left, z0 right], [z1 left, z1 right]
    let mut k = [[0.0f64; 5]; BANDS];
    let mut st = [[[0.0f64; 2]; 2]; BANDS];
    for (i, &b) in bands.iter().enumerate() {
        k[i].copy_from_slice(&s.coef[b * 5..b * 5 + 5]);
        for (c, v) in [b * 2, (BANDS + b) * 2].into_iter().enumerate() {
            st[i][0][c] = z[v];
            st[i][1][c] = z[v + 1];
        }
    }
    let n = bands.len();
    for (src, dst) in input.chunks_exact(I * 2).zip(out.chunks_exact_mut(O * 2)) {
        let mut x = [
            read(src[..I].try_into().expect("chunk size")) * s.preamp,
            read(src[I..].try_into().expect("chunk size")) * s.preamp,
        ];
        for (k, st) in k[..n].iter().zip(st[..n].iter_mut()) {
            let mut y = [0.0; 2];
            for c in 0..2 {
                y[c] = k[0] * x[c] + st[0][c];
                st[0][c] = k[1] * x[c] - k[3] * y[c] + st[1][c];
                st[1][c] = k[2] * x[c] - k[4] * y[c];
            }
            x = y;
        }
        dst[..O].copy_from_slice(&write(x[0]));
        dst[O..].copy_from_slice(&write(x[1]));
    }
    for (i, &b) in bands.iter().enumerate() {
        for (c, v) in [b * 2, (BANDS + b) * 2].into_iter().enumerate() {
            z[v] = st[i][0][c];
            z[v + 1] = st[i][1][c];
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_sizes_that_do_not_fit() {
        let coef = [0.0; COEFS];
        let s = Settings {
            preamp: 1.0,
            coef: &coef,
            active: 0,
        };
        let mut z = [0.0; 40];
        let mut out = [0u8; 4];
        assert!(!process(&[0; 6], &mut out, Pcm::I16, 2, &s, &mut z));
        assert!(!process(&[0; 8], &mut out, Pcm::I16, 2, &s, &mut z));
        assert!(!process(&[0; 4], &mut out, Pcm::I16, 0, &s, &mut z));
        assert!(!process(&[0; 4], &mut out, Pcm::I16, 1, &s, &mut z));
    }

    #[test]
    fn halves_round_to_even_like_java_rint() {
        let coef = [0.0; COEFS];
        let s = Settings {
            preamp: 0.5,
            coef: &coef,
            active: 0,
        };
        let input: Vec<u8> = [1i16, 3, 5, -1, -3, -5, 4, 7]
            .iter()
            .flat_map(|v| v.to_ne_bytes())
            .collect();
        let mut out = vec![0u8; input.len()];
        assert!(process(&input, &mut out, Pcm::I16, 1, &s, &mut [0.0; 20]));
        let got: Vec<i16> = out
            .chunks(2)
            .map(|b| i16::from_ne_bytes([b[0], b[1]]))
            .collect();
        assert_eq!(got, [0, 2, 2, 0, -2, -2, 2, 4]);
    }

    #[test]
    fn unity_cascade_returns_the_input() {
        let mut coef = [0.0; COEFS];
        coef[0] = 1.0;
        let s = Settings {
            preamp: 1.0,
            coef: &coef,
            active: 1,
        };
        let input: Vec<u8> = [0i16, 32767, -32768, 5]
            .iter()
            .flat_map(|v| v.to_ne_bytes())
            .collect();
        let mut out = vec![0u8; input.len()];
        assert!(process(&input, &mut out, Pcm::I16, 2, &s, &mut [0.0; 40]));
        assert_eq!(input, out);
    }
}
