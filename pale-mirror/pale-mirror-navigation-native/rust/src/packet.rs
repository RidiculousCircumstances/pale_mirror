//! Fixed little-endian ABI packets, bounded before allocation. Coordinates are
//! signed; collision boxes retain doubles and protrusions, never voxelized.
use crate::geometry::{Box3, Cell, Pos};
use crate::world::{Column, Columns, Fact, Section};
use std::sync::Arc;
pub struct Reader<'a> {
    data: &'a [u8],
    at: usize,
}
impl<'a> Reader<'a> {
    pub fn new(data: &'a [u8]) -> Self {
        Self { data, at: 0 }
    }
    fn bytes<const N: usize>(&mut self) -> Result<[u8; N], String> {
        let end = self.at.checked_add(N).ok_or("packet overflow")?;
        let part = self.data.get(self.at..end).ok_or("truncated packet")?;
        self.at = end;
        Ok(part.try_into().unwrap())
    }
    pub fn int(&mut self) -> Result<i32, String> {
        Ok(i32::from_le_bytes(self.bytes()?))
    }
    pub fn long(&mut self) -> Result<i64, String> {
        Ok(i64::from_le_bytes(self.bytes()?))
    }
    pub fn double(&mut self) -> Result<f64, String> {
        let x = f64::from_le_bytes(self.bytes()?);
        if !x.is_finite() {
            Err("non-finite coordinate".into())
        } else {
            Ok(x)
        }
    }
    pub fn count(&mut self, max: usize) -> Result<usize, String> {
        let n = self.int()?;
        if n < 0 || n as usize > max {
            Err("packet count exceeded".into())
        } else {
            Ok(n as usize)
        }
    }
    pub fn pos(&mut self) -> Result<Pos, String> {
        Ok(Pos {
            x: self.int()?,
            y: self.int()?,
            z: self.int()?,
        })
    }
    pub fn end(&self) -> Result<(), String> {
        if self.at == self.data.len() {
            Ok(())
        } else {
            Err("trailing packet bytes".into())
        }
    }
    fn shape(&mut self) -> Result<Arc<[Box3]>, String> {
        let n = self.count(256)?;
        let mut boxes = Vec::with_capacity(n);
        for _ in 0..n {
            let min = [self.double()?, self.double()?, self.double()?];
            let max = [self.double()?, self.double()?, self.double()?];
            if !(0..3).all(|i| min[i] >= -1. && max[i] <= 2. && min[i] < max[i]) {
                return Err("invalid collision box".into());
            }
            boxes.push(Box3 { min, max });
        }
        Ok(boxes.into())
    }
    pub fn section(&mut self) -> Result<Section, String> {
        let at = self.pos()?;
        let n = self.count(1024)?;
        if n == 0 {
            return Err("empty palette".into());
        }
        let mut palette = Vec::with_capacity(n);
        for _ in 0..n {
            let bits = self.int()?;
            if bits & !511 != 0 {
                return Err("unknown fact flags".into());
            }
            let cell = if bits & 1 == 0 {
                None
            } else {
                Some(Cell {
                    shape: self.shape()?,
                    passage: if bits & 8 != 0 {
                        Some(self.shape()?)
                    } else {
                        None
                    },
                    dry: bits & 2 != 0,
                    support_safe: bits & 4 != 0,
                    occupied: bits & 16 != 0,
                })
            };
            palette.push(Fact {
                cell,
                block_known: bits & 32 != 0,
                excluded: bits & 64 != 0,
                available: bits & 256 == 0,
                legacy_known: bits & 128 != 0,
                occupied: bits & 16 != 0,
            });
        }
        let mut indices = Box::new([0u16; 1024]);
        for entry in indices.iter_mut() {
            *entry = u16::from_le_bytes(self.bytes()?);
            if *entry as usize >= n {
                return Err("foreign palette index".into());
            }
        }
        self.end()?;
        Ok(Section {
            at,
            palette,
            indices,
        })
    }
    pub fn columns(&mut self) -> Result<Columns, String> {
        let x = self.int()?;
        let z = self.int()?;
        let mut values = Vec::with_capacity(256);
        for _ in 0..256 {
            let bits = self.int()?;
            if bits & !3 != 0 {
                return Err("unknown column flags".into());
            }
            let n = self.count(4096)?;
            let mut levels = Vec::with_capacity(n);
            for _ in 0..n {
                let y = self.int()?;
                let penalty = self.int()?;
                if penalty < 0 {
                    return Err("negative penalty".into());
                }
                levels.push((y, penalty));
            }
            levels.sort_unstable_by_key(|v| v.0);
            if levels.windows(2).any(|p| p[0].0 == p[1].0) {
                return Err("duplicate support".into());
            }
            values.push(Column {
                known: bits & 1 != 0,
                detailed: bits & 2 != 0,
                levels,
            });
        }
        self.end()?;
        Ok(Columns { x, z, values })
    }
}
pub fn put_int(out: &mut Vec<u8>, v: i32) {
    out.extend_from_slice(&v.to_le_bytes());
}
pub fn put_long(out: &mut Vec<u8>, v: i64) {
    out.extend_from_slice(&v.to_le_bytes());
}
pub fn put_pos(out: &mut Vec<u8>, p: Pos) {
    put_int(out, p.x);
    put_int(out, p.y);
    put_int(out, p.z);
}
