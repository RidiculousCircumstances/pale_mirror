//! Fractional collision/contact policy ported from NavigationBodyGeometry.
//! A Cells implementation reads already exported immutable facts, never Java.
use std::sync::Arc;

pub const EPS: f64 = 1e-7;
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash, Ord, PartialOrd)]
pub struct Pos {
    pub x: i32,
    pub y: i32,
    pub z: i32,
}
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Box3 {
    pub min: [f64; 3],
    pub max: [f64; 3],
}
impl Box3 {
    pub const FULL: Self = Self {
        min: [0.; 3],
        max: [1.; 3],
    };
    pub fn overlaps(&self, min: [f64; 3], max: [f64; 3]) -> bool {
        (0..3).all(|i| self.max[i] > min[i] + EPS && self.min[i] < max[i] - EPS)
    }
    fn covers(&self, x: f64, z: f64) -> bool {
        x >= self.min[0] && x < self.max[0] && z >= self.min[2] && z < self.max[2]
    }
    fn footprint(&self, x: f64, z: f64, half: f64) -> bool {
        x + half > self.min[0] + EPS
            && x - half < self.max[0] - EPS
            && z + half > self.min[2] + EPS
            && z - half < self.max[2] - EPS
    }
}
#[derive(Clone, Debug)]
pub struct Cell {
    pub shape: Arc<[Box3]>,
    pub passage: Option<Arc<[Box3]>>,
    pub dry: bool,
    pub support_safe: bool,
    pub occupied: bool,
}
impl Cell {
    pub fn air() -> Self {
        Self {
            shape: Arc::from([]),
            passage: None,
            dry: true,
            support_safe: true,
            occupied: false,
        }
    }
    pub fn solid() -> Self {
        Self {
            shape: Arc::from([Box3::FULL]),
            ..Self::air()
        }
    }
    pub fn boxes(&self, operated: bool) -> &[Box3] {
        if operated {
            self.passage.as_deref().unwrap_or(&self.shape)
        } else {
            &self.shape
        }
    }
    fn full(&self, operated: bool) -> bool {
        self.boxes(operated) == [Box3::FULL]
    }
    fn overlaps(&self, min: [f64; 3], max: [f64; 3], operated: bool) -> bool {
        (!self.dry && Box3::FULL.overlaps(min, max))
            || self.boxes(operated).iter().any(|b| b.overlaps(min, max))
    }
}
#[derive(Clone, Copy, Debug)]
pub struct Profile {
    pub width: f64,
    pub height: f64,
    pub step: i32,
    pub drop: i32,
    pub operates: bool,
}
impl Profile {
    pub const VILLAGER: Self = Self {
        width: 0.6,
        height: 1.95,
        step: 1,
        drop: 1,
        operates: true,
    };
    pub fn ascent(&self) -> f64 {
        if self.step == 0 {
            0.
        } else {
            (self.step as f64).max(1.125)
        }
    }
    pub fn offsets(&self) -> Vec<f64> {
        let overhang = ((self.width - 1.) / 2.).max(0.);
        if overhang == 0. {
            vec![0.5]
        } else {
            let shift = (overhang + 0.000001).min(0.499999);
            vec![0.5, 0.5 - shift, 0.5 + shift]
        }
    }
}
#[derive(Clone, Copy, Debug)]
pub struct Contact {
    pub support: Pos,
    pub x: f64,
    pub feet: f64,
    pub z: f64,
}
impl PartialEq for Contact {
    fn eq(&self, b: &Self) -> bool {
        self.support == b.support
            && self.x.to_bits() == b.x.to_bits()
            && self.feet.to_bits() == b.feet.to_bits()
            && self.z.to_bits() == b.z.to_bits()
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Clearance {
    Clear,
    Blocked,
    Unknown,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Need {
    CatalogueLimit,
    Section(Pos),
    Column(i32, i32),
    ColumnMetadata(i32, i32),
}
pub type Read<T> = Result<T, Need>;
pub trait Cells {
    fn cell(&mut self, at: Pos) -> Read<Option<&Cell>>;
}
pub trait Supports {
    fn supports(&mut self, x: i32, z: i32) -> Read<Vec<Pos>>;
}
fn p(x: i32, y: i32, z: i32) -> Pos {
    Pos { x, y, z }
}
fn floor(v: f64) -> i32 {
    v.floor() as i32
}
const EDGE: [f64; 5] = [0.5, 0., 1., 0.25, 0.75];

pub fn clearance<V: Cells>(
    view: &mut V,
    profile: Profile,
    x: f64,
    feet: f64,
    z: f64,
    operated: bool,
) -> Read<Clearance> {
    let half = profile.width / 2.;
    let top = feet + profile.height;
    let first = p(floor(x), floor(feet), floor(z));
    if view.cell(first)?.is_some_and(|cell| {
        cell.overlaps(
            [
                x - half - first.x as f64,
                feet - first.y as f64,
                z - half - first.z as f64,
            ],
            [
                x + half - first.x as f64,
                top - first.y as f64,
                z + half - first.z as f64,
            ],
            operated,
        )
    }) {
        return Ok(Clearance::Blocked);
    }
    let mut unknown = false;
    for bx in floor(x - half) - 1..=floor(x + half - EPS) + 1 {
        for bz in floor(z - half) - 1..=floor(z + half - EPS) + 1 {
            for by in floor(feet) - 1..=floor(top - EPS) + 1 {
                let Some(cell) = view.cell(p(bx, by, bz))? else {
                    unknown = true;
                    continue;
                };
                if cell.overlaps(
                    [x - half - bx as f64, feet - by as f64, z - half - bz as f64],
                    [x + half - bx as f64, top - by as f64, z + half - bz as f64],
                    operated,
                ) {
                    return Ok(Clearance::Blocked);
                }
            }
        }
    }
    Ok(if unknown {
        Clearance::Unknown
    } else {
        Clearance::Clear
    })
}
pub fn contacts<V: Cells>(
    view: &mut V,
    support: Pos,
    profile: Profile,
    ox: f64,
    oz: f64,
    operated: bool,
) -> Read<Vec<Contact>> {
    let Some(cell) = view.cell(support)? else {
        return Ok(vec![]);
    };
    if !cell.support_safe {
        return Ok(vec![]);
    }
    let mut levels: Vec<f64> = cell
        .boxes(operated)
        .iter()
        .filter(|b| b.footprint(ox, oz, profile.width / 2.))
        .map(|b| support.y as f64 + b.max[1])
        .collect();
    levels.sort_by(|a, b| b.total_cmp(a));
    levels.dedup_by(|a, b| a.to_bits() == b.to_bits());
    let mut result = Vec::with_capacity(levels.len());
    for top in levels {
        let c = Contact {
            support,
            x: support.x as f64 + ox,
            feet: top,
            z: support.z as f64 + oz,
        };
        if clearance(view, profile, c.x, c.feet, c.z, operated)? == Clearance::Clear {
            result.push(c);
        }
    }
    Ok(result)
}
pub fn edge_contacts<V: Cells>(
    view: &mut V,
    support: Pos,
    profile: Profile,
    operated: bool,
) -> Read<Vec<Contact>> {
    if view.cell(support)?.is_none_or(|cell| cell.full(operated)) {
        return Ok(vec![]);
    }
    let mut result = Vec::new();
    for x in EDGE {
        for z in EDGE {
            if x != 0.5 || z != 0.5 {
                result.extend(contacts(view, support, profile, x, z, operated)?);
            }
        }
    }
    Ok(result)
}
pub fn travel_contacts<V: Cells>(
    view: &mut V,
    support: Pos,
    profile: Profile,
    operated: bool,
) -> Read<Vec<Contact>> {
    let mut result = Vec::new();
    for x in profile.offsets() {
        for z in profile.offsets() {
            result.extend(contacts(view, support, profile, x, z, operated)?);
        }
    }
    if result.is_empty() {
        result = edge_contacts(view, support, profile, operated)?;
    }
    if let Some(reference) = result.first().copied() {
        let mut retained = Vec::with_capacity(result.len());
        for c in result {
            if c == reference || mutual(view, profile, reference, c, operated)? {
                retained.push(c);
            }
        }
        result = retained;
    }
    Ok(result)
}
pub fn transition_contacts<V: Cells>(
    view: &mut V,
    support: Pos,
    profile: Profile,
    regular: &[Contact],
    operated: bool,
) -> Read<Vec<Contact>> {
    let mut result = regular.to_vec();
    let Some(reference) = regular.first().copied() else {
        return Ok(result);
    };
    for c in edge_contacts(view, support, profile, operated)? {
        if !result.contains(&c) && mutual(view, profile, reference, c, operated)? {
            result.push(c);
        }
    }
    Ok(result)
}
pub fn contacts_at<V: Cells + Supports>(
    view: &mut V,
    profile: Profile,
    x: f64,
    z: f64,
    operated: bool,
) -> Read<Vec<Contact>> {
    let half = profile.width / 2.;
    let mut result = Vec::new();
    for cx in floor(x - half + EPS)..=floor(x + half - EPS) {
        for cz in floor(z - half + EPS)..=floor(z + half - EPS) {
            for at in view.supports(cx, cz)? {
                result.extend(contacts(
                    view,
                    at,
                    profile,
                    x - cx as f64,
                    z - cz as f64,
                    operated,
                )?);
            }
        }
    }
    Ok(result)
}
pub fn known<V: Cells>(view: &mut V, support: Pos, profile: Profile, operated: bool) -> Read<bool> {
    let Some(cell) = view.cell(support)? else {
        return Ok(false);
    };
    let shape = cell.boxes(operated).to_vec();
    let full = shape == [Box3::FULL];
    let mut unknown = false;
    for x in profile.offsets() {
        for z in profile.offsets() {
            for b in &shape {
                if b.covers(x, z) {
                    match clearance(
                        view,
                        profile,
                        support.x as f64 + x,
                        support.y as f64 + b.max[1],
                        support.z as f64 + z,
                        operated,
                    )? {
                        Clearance::Clear => return Ok(true),
                        Clearance::Unknown => unknown = true,
                        _ => (),
                    }
                }
            }
        }
    }
    if !full {
        for x in EDGE {
            for z in EDGE {
                for b in &shape {
                    if b.footprint(x, z, profile.width / 2.) {
                        match clearance(
                            view,
                            profile,
                            support.x as f64 + x,
                            support.y as f64 + b.max[1],
                            support.z as f64 + z,
                            operated,
                        )? {
                            Clearance::Clear => return Ok(true),
                            Clearance::Unknown => unknown = true,
                            _ => (),
                        }
                    }
                }
            }
        }
    }
    Ok(!unknown)
}
pub fn supports<V: Cells>(
    view: &mut V,
    profile: Profile,
    c: Contact,
    operated: bool,
) -> Read<bool> {
    let Some(cell) = view.cell(c.support)? else {
        return Ok(false);
    };
    let supported = cell.support_safe
        && cell.boxes(operated).iter().any(|b| {
            b.footprint(
                c.x - c.support.x as f64,
                c.z - c.support.z as f64,
                profile.width / 2.,
            ) && (c.support.y as f64 + b.max[1] - c.feet).abs() <= EPS
        });
    Ok(supported && clearance(view, profile, c.x, c.feet, c.z, operated)? == Clearance::Clear)
}
pub fn height_may_join<V: Cells>(
    view: &mut V,
    profile: Profile,
    from: Pos,
    to: Pos,
    operated: bool,
) -> Read<bool> {
    let Some(first) = view.cell(from)? else {
        return Ok(false);
    };
    if !first.support_safe {
        return Ok(false);
    }
    let levels: Vec<f64> = first
        .boxes(operated)
        .iter()
        .map(|b| from.y as f64 + b.max[1])
        .collect();
    let Some(second) = view.cell(to)? else {
        return Ok(false);
    };
    Ok(second.support_safe
        && levels.iter().any(|a| {
            second.boxes(operated).iter().any(|b| {
                let rise = to.y as f64 + b.max[1] - a;
                rise <= profile.ascent() + EPS && -rise <= profile.drop as f64 + EPS
            })
        }))
}
pub fn regular_heights(profile: Profile, first: &[Contact], second: &[Contact]) -> bool {
    first.iter().any(|a| {
        second.iter().any(|b| {
            let rise = b.feet - a.feet;
            rise <= profile.ascent() + EPS && -rise <= profile.drop as f64 + EPS
        })
    })
}
pub fn traversable<V: Cells>(
    view: &mut V,
    profile: Profile,
    from: Contact,
    to: Contact,
    operated: bool,
) -> Read<bool> {
    let rise = to.feet - from.feet;
    if rise > profile.ascent() + EPS || -rise > profile.drop as f64 + EPS {
        return Ok(false);
    }
    let top = from.feet.max(to.feet);
    Ok((from.feet == top
        || sweep(
            view,
            profile,
            [from.x, from.feet, from.z],
            [from.x, top, from.z],
            operated,
        )?)
        && sweep(
            view,
            profile,
            [from.x, top, from.z],
            [to.x, top, to.z],
            operated,
        )?
        && (to.feet == top
            || sweep(
                view,
                profile,
                [to.x, top, to.z],
                [to.x, to.feet, to.z],
                operated,
            )?))
}
pub fn mutual<V: Cells>(
    view: &mut V,
    profile: Profile,
    a: Contact,
    b: Contact,
    operated: bool,
) -> Read<bool> {
    Ok(traversable(view, profile, a, b, operated)?
        && (a.feet == b.feet || traversable(view, profile, b, a, operated)?))
}
pub fn sweep<V: Cells>(
    view: &mut V,
    profile: Profile,
    a: [f64; 3],
    b: [f64; 3],
    operated: bool,
) -> Read<bool> {
    let half = profile.width / 2.;
    let min = [a[0].min(b[0]) - half, a[1].min(b[1]), a[2].min(b[2]) - half];
    let max = [
        a[0].max(b[0]) + half,
        a[1].max(b[1]) + profile.height,
        a[2].max(b[2]) + half,
    ];
    for x in floor(min[0]) - 1..=floor(max[0] - EPS) + 1 {
        for z in floor(min[2]) - 1..=floor(max[2] - EPS) + 1 {
            for y in floor(min[1]) - 1..=floor(max[1] - EPS) + 1 {
                let Some(cell) = view.cell(p(x, y, z))? else {
                    return Ok(false);
                };
                if cell.overlaps(
                    [min[0] - x as f64, min[1] - y as f64, min[2] - z as f64],
                    [max[0] - x as f64, max[1] - y as f64, max[2] - z as f64],
                    operated,
                ) {
                    return Ok(false);
                }
            }
        }
    }
    Ok(true)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;
    struct View {
        cells: HashMap<Pos, Cell>,
        unknown: Option<Pos>,
    }
    impl Cells for View {
        fn cell(&mut self, at: Pos) -> Read<Option<&Cell>> {
            Ok(if self.unknown == Some(at) {
                None
            } else {
                self.cells.get(&at)
            })
        }
    }
    fn flat() -> View {
        let mut cells = HashMap::new();
        for x in -3..=4 {
            for z in -3..=3 {
                for y in -2..=5 {
                    cells.insert(p(x, y, z), if y == 0 { Cell::solid() } else { Cell::air() });
                }
            }
        }
        View {
            cells,
            unknown: None,
        }
    }
    #[test]
    fn unknown_and_known_obstruction_remain_distinct() {
        let mut v = flat();
        v.unknown = Some(p(0, 2, 0));
        assert_eq!(
            clearance(&mut v, Profile::VILLAGER, 0.5, 1., 0.5, false).unwrap(),
            Clearance::Unknown
        );
        v.cells.insert(p(0, 1, 0), Cell::solid());
        assert_eq!(
            clearance(&mut v, Profile::VILLAGER, 0.5, 1., 0.5, false).unwrap(),
            Clearance::Blocked
        );
    }
    #[test]
    fn protruding_wall_blocks_a_continuous_sweep() {
        let mut v = flat();
        v.cells.insert(
            p(2, 1, 0),
            Cell {
                shape: Arc::from([Box3 {
                    min: [-0.7, 0., 0.],
                    max: [-0.65, 2., 1.],
                }]),
                ..Cell::air()
            },
        );
        let a = Contact {
            support: p(0, 0, 0),
            x: 0.5,
            feet: 1.,
            z: 0.5,
        };
        let b = Contact {
            support: p(1, 0, 0),
            x: 1.5,
            ..a
        };
        assert!(!traversable(&mut v, Profile::VILLAGER, a, b, false).unwrap());
    }
    #[test]
    fn passage_operation_does_not_open_a_plain_station() {
        let mut v = flat();
        v.cells.insert(
            p(0, 1, 0),
            Cell {
                shape: Arc::from([Box3 {
                    min: [0.4, 0., 0.],
                    max: [0.6, 2., 1.],
                }]),
                passage: Some(Arc::from([])),
                ..Cell::air()
            },
        );
        assert!(
            contacts(&mut v, p(0, 0, 0), Profile::VILLAGER, 0.5, 0.5, false)
                .unwrap()
                .is_empty()
        );
        assert!(
            !contacts(&mut v, p(0, 0, 0), Profile::VILLAGER, 0.5, 0.5, true)
                .unwrap()
                .is_empty()
        );
    }
}
