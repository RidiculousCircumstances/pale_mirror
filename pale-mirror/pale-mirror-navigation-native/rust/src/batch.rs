//! Independent geometry probes over one immutable input. Each probe owns its
//! UNKNOWN evidence; demand for an export never advances its result cursor.
use crate::geometry::{Pos, Read};
use crate::packet::Reader;
use crate::policy::{Policy, State};
use crate::world::World;
#[derive(Clone, Copy)]
struct Probe {
    kind: i32,
    from: Pos,
    to: Pos,
}
#[derive(Clone, Copy)]
pub struct Answer {
    pub flags: i32,
    pub low: i32,
    pub high: i32,
}
struct Envelope {
    low: i32,
    high: i32,
    next: i64,
    unknown: bool,
}
pub struct Batch {
    pub world: World,
    policy: Policy,
    probes: Vec<Probe>,
    pub answers: Vec<Answer>,
    envelope: Option<Envelope>,
    pub work: u64,
    pub need: Option<crate::geometry::Need>,
}
impl Batch {
    pub fn decode(r: &mut Reader) -> Result<Self, String> {
        let profile = r.profile()?;
        let bounds = [r.int()?, r.int()?, r.int()?, r.int()?];
        if bounds[0] >= bounds[2] || bounds[1] >= bounds[3] {
            return Err("invalid batch bounds".into());
        }
        let (departure, incoming) = r.restrictions()?;
        let probes = Self::probes(r)?;
        Ok(Self {
            world: World::default(),
            policy: Policy::new(profile, bounds, departure, incoming),
            probes,
            answers: Vec::new(),
            envelope: None,
            work: 0,
            need: None,
        })
    }
    fn probes(r: &mut Reader) -> Result<Vec<Probe>, String> {
        let count = r.count(256)?;
        if count == 0 {
            return Err("empty geometry batch".into());
        }
        let mut probes = Vec::with_capacity(count);
        for _ in 0..count {
            let kind = r.int()?;
            if !(1..=4).contains(&kind) {
                return Err("unknown geometry probe".into());
            }
            let from = r.pos()?;
            let to = r.pos()?;
            if kind >= 3
                && (from.x as i64 - to.x as i64).abs() + (from.z as i64 - to.z as i64).abs() != 1
            {
                return Err("nonadjacent envelope".into());
            }
            probes.push(Probe { kind, from, to });
        }
        r.end()?;
        Ok(probes)
    }
    pub fn reset(&mut self, r: &mut Reader) -> Result<(), String> {
        if !self.finished() {
            return Err("unfinished geometry batch".into());
        }
        let probes = Self::probes(r)?;
        self.probes = probes;
        self.answers.clear();
        self.envelope = None;
        self.world.missing.clear();
        self.need = None;
        self.work = 0;
        Ok(())
    }
    pub fn finished(&self) -> bool {
        self.answers.len() == self.probes.len()
    }
    fn atom(&mut self) -> Read<()> {
        let probe = self.probes[self.answers.len()];
        // A preceding UNKNOWN must not contaminate a later known refusal.
        self.world.missing.clear();
        if probe.kind == 1 {
            let known = self.policy.clearance_known(&mut self.world, probe.from)?;
            let open = known && self.policy.node(&mut self.world, probe.from)? == State::Open;
            self.answers.push(Answer {
                flags: i32::from(known) | (i32::from(open) << 1),
                low: 0,
                high: 0,
            });
        } else if probe.kind == 2 {
            let state = self.policy.edge(&mut self.world, probe.from, probe.to)?;
            self.answers.push(Answer {
                flags: match state {
                    State::Open => 2,
                    State::Blocked => 0,
                    State::Unknown => 4,
                },
                low: 0,
                high: 0,
            });
        } else {
            let reverse = probe.kind == 4;
            if self.envelope.is_none() {
                let (low, high) = self.policy.range(&mut self.world, probe.from, reverse)?;
                self.envelope = Some(Envelope {
                    low,
                    high,
                    next: low as i64,
                    unknown: false,
                });
                return Ok(());
            }
            let envelope = self.envelope.as_mut().unwrap();
            if envelope.next > envelope.high as i64 {
                self.answers.push(Answer {
                    flags: if envelope.unknown { 4 } else { 0 },
                    low: envelope.low,
                    high: envelope.high,
                });
                self.envelope = None;
                return Ok(());
            }
            let point = Pos {
                y: envelope.next as i32,
                ..probe.to
            };
            if !self.world.known_block(point)? {
                // known_block records missing evidence; isolate the edge's own reads.
                self.world.missing.clear();
                let state = self.policy.edge(
                    &mut self.world,
                    if reverse { point } else { probe.from },
                    if reverse { probe.from } else { point },
                )?;
                if state == State::Unknown {
                    envelope.unknown = true;
                }
            }
            envelope.next += 1;
        }
        Ok(())
    }
    pub fn advance(&mut self, budget: u32) -> u32 {
        self.need = None;
        let mut used = 0;
        while used < budget && !self.finished() {
            match self.atom() {
                Ok(()) => {
                    used += 1;
                    self.work += 1;
                }
                Err(need) => {
                    self.need = Some(need);
                    break;
                }
            }
        }
        used
    }
}
