//! One bounded component-frontier cursor. Geometry is attached once and reused
//! across slices; NEED does not advance the current node, column or edge.
use crate::geometry::{Need, Pos, Read, Supports};
use crate::packet::{Reader, put_int, put_long, put_pos};
use crate::policy::{Policy, State};
use crate::world::World;
use std::collections::HashSet;
use std::sync::Arc;

#[derive(Clone, Copy, PartialEq, Eq, Hash)]
struct Gap {
    reached: Pos,
    candidate: Pos,
    column: bool,
}
struct Node {
    at: Pos,
    connected: HashSet<Pos>,
}
pub struct Frontier {
    pub world: World,
    policy: Policy,
    nodes: Vec<Node>,
    reverse: bool,
    node: usize,
    direction: i32,
    levels: Option<Arc<[Pos]>>,
    columns: std::collections::HashMap<(i32, i32), Arc<[Pos]>>,
    level: usize,
    end: usize,
    missing_y: i32,
    high: i32,
    column_checked: bool,
    gaps: Vec<Gap>,
    seen: HashSet<Gap>,
    pub need: Option<Need>,
    work: u64,
    finished: bool,
    limited: bool,
}
impl Frontier {
    pub fn decode(r: &mut Reader) -> Result<Self, String> {
        let profile = r.profile()?;
        let bounds = [r.int()?, r.int()?, r.int()?, r.int()?];
        if bounds[0] >= bounds[2] || bounds[1] >= bounds[3] {
            return Err("invalid frontier bounds".into());
        }
        let reverse = r.int()? != 0;
        let count = r.count(4096)?;
        let mut nodes = Vec::with_capacity(count);
        let mut edges = 0usize;
        for _ in 0..count {
            let at = r.pos()?;
            let n = r.count(32768)?;
            edges += n;
            if edges > 32768 {
                return Err("frontier graph edge bound".into());
            }
            let mut connected = HashSet::with_capacity(n);
            for _ in 0..n {
                connected.insert(r.pos()?);
            }
            nodes.push(Node { at, connected });
        }
        let (departure, incoming) = r.restrictions()?;
        r.end()?;
        Ok(Self {
            world: World::default(),
            policy: Policy::new(profile, bounds, departure, incoming),
            nodes,
            reverse,
            node: 0,
            direction: 0,
            levels: None,
            columns: Default::default(),
            level: 0,
            end: 0,
            missing_y: 0,
            high: 0,
            column_checked: false,
            gaps: Vec::new(),
            seen: HashSet::new(),
            need: None,
            work: 0,
            finished: false,
            limited: false,
        })
    }
    fn gap(&mut self, candidate: Pos, column: bool) {
        let gap = Gap {
            reached: self.nodes[self.node].at,
            candidate,
            column,
        };
        if self.seen.insert(gap) {
            self.gaps.push(gap);
        }
    }
    fn atom(&mut self) -> Read<()> {
        if self.node == self.nodes.len() || self.gaps.len() == 4096 {
            self.finished = true;
            return Ok(());
        }
        if self.direction == 4 {
            self.node += 1;
            self.direction = 0;
            return Ok(());
        }
        let at = self.nodes[self.node].at;
        let (dx, dz) = match self.direction {
            0 => (1, 0),
            1 => (0, 1),
            2 => (-1, 0),
            _ => (0, -1),
        };
        let Some(x) = at.x.checked_add(dx) else {
            self.direction += 1;
            return Ok(());
        };
        let Some(z) = at.z.checked_add(dz) else {
            self.direction += 1;
            return Ok(());
        };
        if !self.policy.contains(Pos { x, z, ..at }) {
            self.direction += 1;
            return Ok(());
        }
        if self.levels.is_none() {
            let raw = if let Some(raw) = self.columns.get(&(x, z)) {
                Arc::clone(raw)
            } else {
                let mut raw = self.world.supports(x, z)?;
                if raw.len() > 4096 {
                    self.limited = true;
                    self.finished = true;
                    return Ok(());
                }
                raw.sort_unstable_by_key(|p| p.y);
                let raw: Arc<[Pos]> = raw.into();
                self.columns.insert((x, z), Arc::clone(&raw));
                raw
            };
            let range = self.policy.range(&mut self.world, at, self.reverse)?;
            self.level = raw.partition_point(|p| p.y < range.0);
            self.end = raw.partition_point(|p| p.y <= range.1);
            self.missing_y = range.0;
            self.high = range.1;
            self.column_checked = false;
            self.levels = Some(raw);
            return Ok(());
        }
        if !self.column_checked {
            if self.missing_y > self.high {
                self.column_checked = true;
                return Ok(());
            }
            let p = Pos {
                x,
                y: self.missing_y,
                z,
            };
            if !self.world.known_block(p)?
                && self.policy.potential(
                    &mut self.world,
                    if self.reverse { p } else { at },
                    if self.reverse { at } else { p },
                )?
            {
                self.gap(Pos { x, z, ..at }, true);
                self.column_checked = true;
            } else if self.missing_y == self.high {
                self.column_checked = true;
            } else {
                self.missing_y += 1;
            }
            return Ok(());
        }
        if self.level == self.end {
            self.direction += 1;
            self.levels = None;
            return Ok(());
        }
        let p = self.levels.as_ref().unwrap()[self.level];
        if !self.nodes[self.node].connected.contains(&p)
            && self.policy.edge(
                &mut self.world,
                if self.reverse { p } else { at },
                if self.reverse { at } else { p },
            )? == State::Unknown
        {
            self.gap(p, false);
        }
        self.level += 1;
        Ok(())
    }
    pub fn step(&mut self, budget: u32) -> Vec<u8> {
        self.need = None;
        let mut done = 0;
        while done < budget && !self.finished {
            self.world.missing.clear();
            match self.atom() {
                Ok(()) => {
                    done += 1;
                    self.work += 1;
                }
                Err(Need::CatalogueLimit) => {
                    self.limited = true;
                    self.finished = true;
                    break;
                }
                Err(need) => {
                    self.need = Some(need);
                    break;
                }
            }
        }
        let mut out = Vec::with_capacity(
            48 + if self.finished {
                self.gaps.len() * 28
            } else {
                0
            },
        );
        put_int(
            &mut out,
            if self.finished {
                2
            } else if self.need.is_some() {
                1
            } else {
                0
            },
        );
        put_int(&mut out, done as i32);
        put_long(&mut out, self.work as i64);
        put_int(&mut out, self.limited as i32);
        match self.need {
            Some(Need::CatalogueLimit) => unreachable!("catalogue limit must be terminal"),
            Some(Need::Section(p)) => {
                put_int(&mut out, 1);
                put_pos(&mut out, p);
            }
            Some(Need::Column(x, z)) => {
                put_int(&mut out, 2);
                put_pos(&mut out, Pos { x, y: 0, z });
            }
            Some(Need::ColumnMetadata(x, z)) => {
                put_int(&mut out, 3);
                put_pos(&mut out, Pos { x, y: 0, z });
            }
            None => {
                for _ in 0..4 {
                    put_int(&mut out, 0);
                }
            }
        }
        put_int(
            &mut out,
            if self.finished {
                self.gaps.len() as i32
            } else {
                0
            },
        );
        if self.finished {
            for gap in &self.gaps {
                put_pos(&mut out, gap.reached);
                put_pos(&mut out, gap.candidate);
                put_int(&mut out, gap.column as i32);
            }
        }
        out
    }
}
