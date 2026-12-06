//! Fixed little-endian ABI packets, bounded before allocation. Coordinates are
//! signed; collision boxes retain doubles and protrusions, never voxelized.
use crate::geometry::{Box3, Cell, Contact, Pos, Profile};
use crate::world::{Column, ColumnMetadata, Columns, Fact, Section};
use std::collections::{HashMap, HashSet};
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
    pub fn profile(&mut self) -> Result<Profile, String> {
        let width = self.int()?;
        let height = self.int()?;
        let step = self.int()?;
        let drop = self.int()?;
        let operates = self.int()?;
        if !(100_000..=4_000_000).contains(&width)
            || !(100_000..=8_000_000).contains(&height)
            || !(0..=2).contains(&step)
            || !(0..=3).contains(&drop)
            || !(0..=1).contains(&operates)
        {
            return Err("invalid body profile".into());
        }
        Ok(Profile {
            width: width as f64 / 1e6,
            height: height as f64 / 1e6,
            step,
            drop,
            operates: operates == 1,
        })
    }
    pub fn restrictions(
        &mut self,
    ) -> Result<(Option<Contact>, HashMap<Pos, HashSet<Pos>>), String> {
        let departure = if self.int()? != 0 {
            Some(Contact {
                support: self.pos()?,
                x: self.double()?,
                feet: self.double()?,
                z: self.double()?,
            })
        } else {
            None
        };
        let count = self.count(32768)?;
        let mut incoming = HashMap::new();
        for _ in 0..count {
            let target = self.pos()?;
            let count = self.count(32768)?;
            let mut origins = HashSet::new();
            for _ in 0..count {
                origins.insert(self.pos()?);
            }
            incoming.insert(target, origins);
        }
        Ok((departure, incoming))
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
        // A single exact fact covers all cells; no redundant dense index array.
        let indices = if n == 1 {
            None
        } else {
            let mut indices = Box::new([0u16; 1024]);
            for entry in indices.iter_mut() {
                *entry = u16::from_le_bytes(self.bytes()?);
                if *entry as usize >= n {
                    return Err("foreign palette index".into());
                }
            }
            Some(indices)
        };
        self.end()?;
        Ok(Section {
            at,
            palette,
            indices,
        })
    }
    pub fn metadata(&mut self) -> Result<ColumnMetadata, String> {
        let x = self.int()?;
        let z = self.int()?;
        let mut bits = [0u32; 8];
        for value in &mut bits {
            *value = self.int()? as u32;
        }
        self.end()?;
        Ok(ColumnMetadata { x, z, bits })
    }
    pub fn columns(&mut self) -> Result<Columns, String> {
        let x = self.int()?;
        let z = self.int()?;
        let mut values = Vec::with_capacity(256);
        for _ in 0..256 {
            let bits = self.int()?;
            if bits & !6 != 0 {
                return Err("unknown column flags".into());
            }
            let n = self.count(4096)?;
            if bits & 4 != 0 && n != 0 {
                return Err("limited column contains untrusted levels".into());
            }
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
                detailed: bits & 2 != 0,
                limited: bits & 4 != 0,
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
