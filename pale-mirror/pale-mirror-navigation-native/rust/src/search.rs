use crate::geometry::{Contact, Need, Pos, Profile, Read, Supports};
use crate::packet::Reader;
use crate::policy::{Policy, State};
use crate::world::World;
use std::cmp::Ordering;
use std::collections::{BTreeSet, BinaryHeap, HashMap, HashSet};
use std::sync::Arc;
#[derive(Clone, Copy, Eq, PartialEq)]
struct Candidate {
    p: Pos,
    distance: i32,
    estimate: i64,
}
impl Ord for Candidate {
    fn cmp(&self, b: &Self) -> Ordering {
        b.estimate
            .cmp(&self.estimate)
            .then(self.distance.cmp(&b.distance))
            .then(b.p.x.cmp(&self.p.x))
            .then(b.p.z.cmp(&self.p.z))
            .then(b.p.y.cmp(&self.p.y))
    }
}
impl PartialOrd for Candidate {
    fn partial_cmp(&self, b: &Self) -> Option<Ordering> {
        Some(self.cmp(b))
    }
}
#[derive(Clone)]
enum Phase {
    Pop,
    Column {
        at: Pos,
        direction: i32,
        range: (i32, i32),
    },
    Scan {
        at: Pos,
        direction: i32,
        range: (i32, i32),
        raw: Arc<[Pos]>,
        next: usize,
        admitted: Vec<Pos>,
    },
    Edge {
        at: Pos,
        direction: i32,
        range: (i32, i32),
        levels: Arc<[Pos]>,
        next: usize,
    },
    Reconstruct(Option<Pos>),
    Validate(usize),
}
pub struct Search {
    pub world: World,
    policy: Policy,
    targets: HashSet<Pos>,
    goals: [i32; 4],
    reverse: bool,
    maximum_work: u64,
    maximum_nodes: usize,
    queue: BinaryHeap<Candidate>,
    distances: HashMap<Pos, i32>,
    previous: HashMap<Pos, Pos>,
    phase: Phase,
    pub work: u64,
    pub finished: bool,
    pub exhausted: bool,
    pub unknown: bool,
    pub path: Option<Vec<Pos>>,
    pub missing: BTreeSet<Pos>,
    pub need: Option<Need>,
    pub refused: bool,
    validation: Option<Arc<[Pos]>>,
}
impl Search {
    pub fn decode(r: &mut Reader, validate: bool) -> Result<Self, String> {
        let width = r.int()?;
        let height = r.int()?;
        let step = r.int()?;
        let drop = r.int()?;
        let operates = r.int()?;
        if !(100_000..=4_000_000).contains(&width)
            || !(100_000..=8_000_000).contains(&height)
            || !(0..=2).contains(&step)
            || !(0..=3).contains(&drop)
            || !(0..=1).contains(&operates)
        {
            return Err("invalid body profile".into());
        }
        let profile = Profile {
            width: width as f64 / 1e6,
            height: height as f64 / 1e6,
            step,
            drop,
            operates: operates == 1,
        };
        let bounds = [r.int()?, r.int()?, r.int()?, r.int()?];
        if bounds[0] >= bounds[2] || bounds[1] >= bounds[3] {
            return Err("invalid bounds".into());
        }
        let start = r.pos()?;
        let n = r.count(32768)?;
        if n == 0 {
            return Err("missing targets".into());
        }
        let mut sequence = Vec::with_capacity(n);
        for _ in 0..n {
            sequence.push(r.pos()?);
        }
        if validate && sequence[0] != start {
            return Err("witness origin mismatch".into());
        }
        let targets: HashSet<Pos> = sequence.iter().copied().collect();
        let reverse = r.int()? != 0;
        let maximum_work = r.long()?;
        let maximum_nodes = r.count(32768)?;
        if maximum_work < 1 || maximum_nodes < 1 {
            return Err("invalid work bound".into());
        }
        let departure = if r.int()? != 0 {
            Some(Contact {
                support: r.pos()?,
                x: r.double()?,
                feet: r.double()?,
                z: r.double()?,
            })
        } else {
            None
        };
        let n = r.count(32768)?;
        let mut incoming = HashMap::new();
        for _ in 0..n {
            let target = r.pos()?;
            let n = r.count(32768)?;
            let mut from = HashSet::new();
            for _ in 0..n {
                from.insert(r.pos()?);
            }
            incoming.insert(target, from);
        }
        r.end()?;
        let goals = [
            targets.iter().map(|p| p.x).min().unwrap(),
            targets.iter().map(|p| p.z).min().unwrap(),
            targets.iter().map(|p| p.x).max().unwrap(),
            targets.iter().map(|p| p.z).max().unwrap(),
        ];
        let mut search = Self {
            world: World::default(),
            policy: Policy::new(profile, bounds, departure, incoming),
            targets,
            goals,
            reverse,
            maximum_work: maximum_work as u64,
            maximum_nodes,
            queue: BinaryHeap::new(),
            distances: HashMap::from([(start, 0)]),
            previous: HashMap::new(),
            phase: Phase::Pop,
            work: 0,
            finished: false,
            exhausted: false,
            unknown: false,
            path: None,
            missing: BTreeSet::new(),
            need: None,
            refused: false,
            validation: validate.then(|| Arc::from(sequence)),
        };
        if validate {
            search.phase = Phase::Validate(0);
            search.path = Some(vec![start]);
        }
        search.queue.push(Candidate {
            p: start,
            distance: 0,
            estimate: search.heuristic(start),
        });
        Ok(search)
    }
    fn heuristic(&self, p: Pos) -> i64 {
        (self.goals[0] as i64 - p.x as i64)
            .max(p.x as i64 - self.goals[2] as i64)
            .max(0)
            + (self.goals[1] as i64 - p.z as i64)
                .max(p.z as i64 - self.goals[3] as i64)
                .max(0)
    }
    pub fn nodes(&self) -> usize {
        self.distances.len()
    }
    pub fn reached(&self) -> impl Iterator<Item = Pos> + '_ {
        self.distances.keys().copied()
    }
    fn missing(&mut self) {
        if !self.world.missing.is_empty() {
            self.unknown = true;
            for p in &self.world.missing {
                if self.missing.len() == 512 {
                    break;
                }
                self.missing.insert(*p);
            }
        }
    }
    pub fn advance(&mut self, budget: u32) -> u32 {
        self.need = None;
        let mut done = 0;
        while done < budget && !self.finished {
            if self.work >= self.maximum_work && !matches!(self.phase, Phase::Reconstruct(_)) {
                self.finished = true;
                break;
            }
            self.world.missing.clear();
            match self.atom() {
                Ok(()) => {
                    done += 1;
                    self.work += 1;
                }
                Err(need) => {
                    self.need = Some(need);
                    break;
                }
            }
        }
        if self.work >= self.maximum_work && !matches!(self.phase, Phase::Reconstruct(_)) {
            self.finished = true;
        }
        done
    }
    fn atom(&mut self) -> Read<()> {
        // State advances only after every required export for this atom exists.
        // In particular a NEED_SECTION never drops a heap candidate or neighbour.
        match self.phase.clone() {
            Phase::Validate(index) => {
                let path = self.validation.as_ref().unwrap();
                let state = if index == 0 {
                    self.policy.node(&mut self.world, path[0])?
                } else {
                    self.policy
                        .edge(&mut self.world, path[index - 1], path[index])?
                };
                if state != State::Open {
                    if state == State::Unknown {
                        self.missing();
                    }
                    self.refused = true;
                    self.finished = true;
                } else {
                    if index != 0 {
                        self.path.as_mut().unwrap().push(path[index]);
                    }
                    if index + 1 == path.len() {
                        self.finished = true;
                    } else {
                        self.phase = Phase::Validate(index + 1);
                    }
                }
            }
            Phase::Pop => {
                let Some(c) = self.queue.peek().copied() else {
                    self.exhausted = true;
                    self.finished = true;
                    return Ok(());
                };
                if self.distances.len() >= self.maximum_nodes {
                    self.finished = true;
                    return Ok(());
                }
                if self.distances.get(&c.p) != Some(&c.distance) {
                    self.queue.pop();
                    return Ok(());
                }
                let levels = self.world.supports(c.p.x, c.p.z)?;
                if levels.len() > 4096 {
                    self.finished = true;
                    return Ok(());
                }
                let state = self.policy.node(&mut self.world, c.p)?;
                let range = if state == State::Open {
                    Some(self.policy.range(&mut self.world, c.p, self.reverse)?)
                } else {
                    None
                };
                self.queue.pop();
                if !levels.contains(&c.p) && !self.world.fact(c.p)?.excluded {
                    self.unknown = true;
                }
                if state == State::Unknown {
                    self.missing();
                    return Ok(());
                }
                if !levels.contains(&c.p) || state != State::Open {
                    return Ok(());
                }
                if self.targets.contains(&c.p) {
                    self.path = Some(Vec::new());
                    self.phase = Phase::Reconstruct(Some(c.p));
                    return Ok(());
                }
                self.phase = Phase::Column {
                    at: c.p,
                    direction: 0,
                    range: range.unwrap(),
                };
            }
            Phase::Column {
                at,
                direction,
                range,
            } => {
                if direction == 4 {
                    self.phase = Phase::Pop;
                    return Ok(());
                }
                let (dx, dz) = match direction {
                    0 => (1, 0),
                    1 => (0, 1),
                    2 => (-1, 0),
                    _ => (0, -1),
                };
                let Some(x) = at.x.checked_add(dx) else {
                    self.phase = Phase::Column {
                        at,
                        direction: direction + 1,
                        range,
                    };
                    return Ok(());
                };
                let Some(z) = at.z.checked_add(dz) else {
                    self.phase = Phase::Column {
                        at,
                        direction: direction + 1,
                        range,
                    };
                    return Ok(());
                };
                if !self.policy.contains(Pos { x, z, ..at }) {
                    self.phase = Phase::Column {
                        at,
                        direction: direction + 1,
                        range,
                    };
                    return Ok(());
                }
                let raw = self.world.supports(x, z)?;
                if raw.len() > 4096 {
                    self.finished = true;
                    return Ok(());
                }
                // Missing supports within the physical one-hop envelope are a
                // survey wait, never a known disconnected component.
                for y in range.0..=range.1 {
                    let p = Pos { x, y, z };
                    if !self.world.known_block(p)?
                        && self.policy.edge(
                            &mut self.world,
                            if self.reverse { p } else { at },
                            if self.reverse { at } else { p },
                        )? == State::Unknown
                    {
                        self.missing();
                    }
                }
                self.phase = Phase::Scan {
                    at,
                    direction,
                    range,
                    raw: raw.into(),
                    next: 0,
                    admitted: Vec::new(),
                };
            }
            Phase::Scan {
                at,
                direction,
                range,
                raw,
                next,
                mut admitted,
            } => {
                if next == raw.len() {
                    self.phase = Phase::Edge {
                        at,
                        direction,
                        range,
                        levels: admitted.into(),
                        next: 0,
                    };
                    return Ok(());
                }
                let p = raw[next];
                if p.y >= range.0 && p.y <= range.1 && self.policy.contains(p) {
                    let state = self.policy.node(&mut self.world, p)?;
                    if state == State::Open {
                        if admitted.len() == 64 {
                            self.finished = true;
                            return Ok(());
                        }
                        admitted.push(p);
                    } else if state == State::Unknown {
                        if self.policy.edge(
                            &mut self.world,
                            if self.reverse { p } else { at },
                            if self.reverse { at } else { p },
                        )? == State::Unknown
                        {
                            self.missing();
                        }
                    }
                }
                self.phase = Phase::Scan {
                    at,
                    direction,
                    range,
                    raw,
                    next: next + 1,
                    admitted,
                };
            }
            Phase::Edge {
                at,
                direction,
                range,
                levels,
                next,
            } => {
                if next == levels.len() {
                    self.phase = Phase::Column {
                        at,
                        direction: direction + 1,
                        range,
                    };
                    return Ok(());
                }
                let p = levels[next];
                let (from, to) = if self.reverse { (p, at) } else { (at, p) };
                let state = self.policy.edge(&mut self.world, from, to)?;
                if state == State::Unknown {
                    self.missing();
                } else if state == State::Open {
                    let penalty = self
                        .world
                        .column(to.x, to.z)?
                        .levels
                        .iter()
                        .find(|v| v.0 == to.y)
                        .map(|v| v.1)
                        .unwrap_or(0);
                    let cost = self.distances[&at]
                        .saturating_add(1)
                        .saturating_add(penalty);
                    if cost < *self.distances.get(&p).unwrap_or(&i32::MAX) {
                        if !self.distances.contains_key(&p)
                            && self.distances.len() == self.maximum_nodes
                        {
                            self.finished = true;
                            return Ok(());
                        }
                        self.distances.insert(p, cost);
                        self.previous.insert(p, at);
                        self.queue.push(Candidate {
                            p,
                            distance: cost,
                            estimate: cost as i64 + self.heuristic(p),
                        });
                    }
                }
                self.phase = Phase::Edge {
                    at,
                    direction,
                    range,
                    levels,
                    next: next + 1,
                };
            }
            Phase::Reconstruct(cursor) => {
                if let Some(p) = cursor {
                    self.path.as_mut().unwrap().push(p);
                    self.phase = Phase::Reconstruct(self.previous.get(&p).copied());
                } else {
                    if !self.reverse {
                        self.path.as_mut().unwrap().reverse();
                    }
                    self.finished = true;
                }
            }
        }
        Ok(())
    }
}
