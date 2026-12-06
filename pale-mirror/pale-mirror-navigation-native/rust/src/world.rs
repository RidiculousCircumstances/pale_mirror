//! Demand-loaded immutable effective facts. Export absence and actual unknown
//! cells deliberately have different representations.
use crate::geometry::{Cell, Cells, Need, Pos, Read, Supports};
use std::collections::{BTreeSet, HashMap};
use std::sync::Arc;

pub const SIDE: i32 = 16;
// Transfer vertical bands of a logical section; a two-block body should not
// force sixteen height layers through Java on its first local request.
pub const HEIGHT: i32 = 4;
pub fn section(p: Pos) -> Pos {
    Pos {
        x: p.x.div_euclid(SIDE),
        y: p.y.div_euclid(HEIGHT),
        z: p.z.div_euclid(SIDE),
    }
}
fn index(p: Pos) -> usize {
    (p.y.rem_euclid(HEIGHT) * 256 + p.z.rem_euclid(SIDE) * 16 + p.x.rem_euclid(SIDE)) as usize
}
#[derive(Clone)]
pub struct Fact {
    pub cell: Option<Cell>,
    pub block_known: bool,
    pub excluded: bool,
    pub available: bool,
    pub legacy_known: bool,
    pub occupied: bool,
}
pub struct Section {
    pub at: Pos,
    pub palette: Vec<Fact>,
    pub indices: Option<Box<[u16; 1024]>>,
}
#[derive(Clone)]
pub struct Column {
    pub detailed: bool,
    pub limited: bool,
    pub levels: Vec<(i32, i32)>,
}
pub struct ColumnMetadata {
    pub x: i32,
    pub z: i32,
    pub bits: [u32; 8],
}
pub struct Columns {
    pub x: i32,
    pub z: i32,
    pub values: Vec<Column>,
}
#[derive(Default)]
pub struct World {
    pub sections: HashMap<Pos, Arc<Section>>,
    pub columns: HashMap<(i32, i32), Arc<Columns>>,
    pub metadata: HashMap<(i32, i32), Arc<ColumnMetadata>>,
    pub missing: BTreeSet<Pos>,
    hot: [Option<Arc<Section>>; 4],
}
impl World {
    pub fn fact(&mut self, p: Pos) -> Read<&Fact> {
        let at = section(p);
        let slot = ((at.x ^ at.z.wrapping_mul(31) ^ at.y.wrapping_mul(17)) & 3) as usize;
        if self.hot[slot]
            .as_ref()
            .is_none_or(|section| section.at != at)
        {
            self.hot[slot] = Some(self.sections.get(&at).cloned().ok_or(Need::Section(at))?);
        }
        let section = self.hot[slot].as_ref().unwrap();
        Ok(&section.palette[section
            .indices
            .as_ref()
            .map_or(0, |indices| indices[index(p)] as usize)])
    }
    pub fn attach(&mut self, section: Arc<Section>) {
        self.hot = Default::default();
        self.sections.insert(section.at, section);
    }
    pub fn detailed(&self, x: i32, z: i32) -> Read<bool> {
        let at = (x.div_euclid(SIDE), z.div_euclid(SIDE));
        let index = (z.rem_euclid(SIDE) * SIDE + x.rem_euclid(SIDE)) as usize;
        if let Some(columns) = self.columns.get(&at) {
            return Ok(columns.values[index].detailed);
        }
        let flags = self
            .metadata
            .get(&at)
            .ok_or(Need::ColumnMetadata(at.0, at.1))?;
        Ok(flags.bits[index / 32] & (1 << (index % 32)) != 0)
    }
    pub fn column(&mut self, x: i32, z: i32) -> Read<&Column> {
        let at = (x.div_euclid(SIDE), z.div_euclid(SIDE));
        let columns = self.columns.get(&at).ok_or(Need::Column(at.0, at.1))?;
        Ok(&columns.values[(z.rem_euclid(SIDE) * 16 + x.rem_euclid(SIDE)) as usize])
    }
    pub fn known_block(&mut self, p: Pos) -> Read<bool> {
        let known = self.fact(p)?.block_known;
        if !known && self.missing.len() < 512 {
            self.missing.insert(p);
        }
        Ok(known)
    }
    pub fn observe_unknown(&mut self, p: Pos) {
        if self.missing.len() < 512 {
            self.missing.insert(p);
        }
    }
}
impl Cells for World {
    fn cell(&mut self, p: Pos) -> Read<Option<&Cell>> {
        if self.fact(p)?.cell.is_none() && self.missing.len() < 512 {
            self.missing.insert(p);
        }
        Ok(self.fact(p)?.cell.as_ref())
    }
}
impl Supports for World {
    fn supports(&mut self, x: i32, z: i32) -> Read<Vec<Pos>> {
        if self.column(x, z)?.limited {
            return Err(Need::CatalogueLimit);
        }
        Ok(self
            .column(x, z)?
            .levels
            .iter()
            .map(|(y, _)| Pos { x, y: *y, z })
            .collect())
    }
}
