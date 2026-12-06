//! Body and directed-access policy over immutable exported facts. No route or
//! authority is accepted from the exporter.
use crate::geometry::{self as g, Cells, Contact, EPS, Pos, Profile, Read, Supports};
use crate::world::World;
use std::collections::{HashMap, HashSet};
#[derive(Clone, Copy, PartialEq, Eq)]
pub enum State {
    Open,
    Blocked,
    Unknown,
}
pub struct Policy {
    pub profile: Profile,
    pub bounds: [i32; 4],
    pub departure: Option<Contact>,
    pub incoming: HashMap<Pos, HashSet<Pos>>,
    contacts: HashMap<Pos, Vec<Contact>>,
    known: HashMap<Pos, bool>,
    volumes: HashMap<(u64, i32, u64), bool>,
    effective_departure: Option<Option<Contact>>,
}
impl Policy {
    pub fn new(
        profile: Profile,
        bounds: [i32; 4],
        departure: Option<Contact>,
        incoming: HashMap<Pos, HashSet<Pos>>,
    ) -> Self {
        Self {
            profile,
            bounds,
            departure,
            incoming,
            contacts: HashMap::new(),
            known: HashMap::new(),
            volumes: HashMap::new(),
            effective_departure: None,
        }
    }
    pub fn contains(&self, p: Pos) -> bool {
        p.x >= self.bounds[0]
            && p.x < self.bounds[2]
            && p.z >= self.bounds[1]
            && p.z < self.bounds[3]
    }
    fn raw_known(&self, w: &mut World, p: Pos) -> Read<bool> {
        if w.detailed(p.x, p.z)? {
            g::known(w, p, Profile::VILLAGER, false)
        } else {
            let known = w.fact(p)?.legacy_known;
            if !known {
                w.observe_unknown(p);
            }
            Ok(known)
        }
    }
    fn known(&mut self, w: &mut World, p: Pos) -> Read<bool> {
        if let Some(actual) = self.departure.filter(|c| c.support == p) {
            return Ok(self.departure_contact(w, actual)?.is_some() || w.missing.is_empty());
        }
        if let Some(known) = self.known.get(&p) {
            return Ok(*known);
        }
        let known = if w.detailed(p.x, p.z)? {
            g::known(w, p, self.profile, false)?
        } else {
            let radius = ((self.profile.width - 1.) / 2.).ceil() as i32;
            let layers = self.profile.height.ceil() as i32;
            let mut known = true;
            'outer: for dx in -radius..=radius {
                for dz in -radius..=radius {
                    let c = Pos {
                        x: p.x + dx,
                        y: p.y,
                        z: p.z + dz,
                    };
                    if !self.raw_known(w, c)? {
                        known = false;
                        break 'outer;
                    }
                    for dy in 0..=layers {
                        if !w.known_block(Pos { y: c.y + dy, ..c })? {
                            known = false;
                            break 'outer;
                        }
                    }
                }
            }
            known
        };
        // Unknown answers retain their missing reads; do not hide them in a memo.
        if known && self.known.len() < 8192 {
            self.known.insert(p, known);
        }
        Ok(known)
    }
    fn contacts(&mut self, w: &mut World, p: Pos) -> Read<Vec<Contact>> {
        if let Some(v) = self.contacts.get(&p) {
            return Ok(v.clone());
        }
        let v = g::travel_contacts(w, p, self.profile, self.profile.operates)?;
        if !v.is_empty() && w.missing.is_empty() && self.contacts.len() < 8192 {
            self.contacts.insert(p, v.clone());
        }
        Ok(v)
    }
    fn volume(&mut self, w: &mut World, x: f64, z: f64, feet: i32) -> Read<bool> {
        let key = (x.to_bits(), feet, z.to_bits());
        if let Some(v) = self.volumes.get(&key) {
            return Ok(*v);
        }
        let answer = self.compute_volume(w, x, z, feet)?;
        if w.missing.is_empty() && self.volumes.len() < 8192 {
            self.volumes.insert(key, answer);
        }
        Ok(answer)
    }
    fn compute_volume(&mut self, w: &mut World, x: f64, z: f64, feet: i32) -> Read<bool> {
        if !self.known(
            w,
            Pos {
                x: x.floor() as i32,
                y: feet - 1,
                z: z.floor() as i32,
            },
        )? {
            return Ok(false);
        }
        let half = self.profile.width / 2.;
        let top = feet + self.profile.height.ceil() as i32;
        for cx in (x - half + EPS).floor() as i32..=(x + half - EPS).ceil() as i32 - 1 {
            for cz in (z - half + EPS).floor() as i32..=(z + half - EPS).ceil() as i32 - 1 {
                let levels = w.supports(cx, cz)?;
                let mut supported = false;
                for p in levels {
                    if p.y >= feet && p.y < top {
                        return Ok(false);
                    }
                    if p.y < feet && self.contains(p) {
                        supported = true;
                    }
                }
                if !supported {
                    return Ok(false);
                }
                for y in feet..top {
                    if w.fact(Pos { x: cx, y, z: cz })?.occupied {
                        return Ok(false);
                    }
                }
            }
        }
        Ok(true)
    }
    fn body(&mut self, w: &mut World, p: Pos) -> Read<bool> {
        if w.detailed(p.x, p.z)? {
            return Ok(!self.contacts(w, p)?.is_empty());
        }
        if !self.known(w, p)? {
            return Ok(false);
        }
        for x in self.profile.offsets() {
            for z in self.profile.offsets() {
                if self.volume(w, p.x as f64 + x, p.z as f64 + z, p.y + 1)? {
                    return Ok(true);
                }
            }
        }
        Ok(false)
    }
    fn departure_contact(&mut self, w: &mut World, actual: Contact) -> Read<Option<Contact>> {
        if let Some(v) = self.effective_departure {
            return Ok(v);
        }
        let mut found = None;
        if self.contains(actual.support)
            && w.supports(actual.support.x, actual.support.z)?
                .contains(&actual.support)
            && !w.fact(actual.support)?.excluded
        {
            if g::supports(w, self.profile, actual, false)? {
                found = Some(actual)
            } else {
                for candidate in g::contacts_at(w, self.profile, actual.x, actual.z, false)? {
                    if !self.contains(candidate.support) || w.fact(candidate.support)?.excluded {
                        continue;
                    }
                    let drop = actual.feet - candidate.feet;
                    if (drop.abs() <= EPS
                        || drop > 0.
                            && drop <= self.profile.drop as f64 + EPS
                            && g::sweep(
                                w,
                                self.profile,
                                [actual.x, actual.feet, actual.z],
                                [candidate.x, candidate.feet, candidate.z],
                                false,
                            )?)
                        && found.is_none_or(|prior: Contact| candidate.feet > prior.feet)
                    {
                        found = Some(candidate);
                    }
                }
            }
        }
        if found.is_some() || w.missing.is_empty() {
            self.effective_departure = Some(found);
        }
        Ok(found)
    }
    pub fn node(&mut self, w: &mut World, p: Pos) -> Read<State> {
        if !self.contains(p) || w.fact(p)?.excluded {
            return Ok(State::Blocked);
        }
        if !self.known(w, p)? {
            return Ok(State::Unknown);
        }
        if let Some(actual) = self.departure.filter(|c| c.support == p) {
            return Ok(if self.departure_contact(w, actual)?.is_some() {
                State::Open
            } else {
                State::Blocked
            });
        }
        if !w.fact(p)?.available || !self.body(w, p)? {
            return Ok(State::Blocked);
        }
        Ok(State::Open)
    }
    pub fn range(&mut self, w: &mut World, p: Pos, reverse: bool) -> Read<(i32, i32)> {
        let (mut low, mut high) = (p.y as f64 - 1., p.y as f64 + 2.);
        if let Some(actual) = self.departure.filter(|c| c.support == p) {
            if let Some(c) = self.departure_contact(w, actual)? {
                low = c.feet;
                high = c.feet;
            }
        } else if w.detailed(p.x, p.z)? {
            let cs = self.contacts(w, p)?;
            if !cs.is_empty() {
                low = cs.iter().map(|c| c.feet).fold(f64::INFINITY, f64::min);
                high = cs.iter().map(|c| c.feet).fold(f64::NEG_INFINITY, f64::max);
            }
        } else if w.supports(p.x, p.z)?.contains(&p) {
            low = p.y as f64 + 1.;
            high = low;
        }
        let below = if reverse {
            self.profile.ascent()
        } else {
            self.profile.drop as f64
        };
        let above = if reverse {
            self.profile.drop as f64
        } else {
            self.profile.ascent()
        };
        Ok((
            (low - below - 2.).ceil() as i32,
            (high + above + 1.).floor() as i32,
        ))
    }
    pub fn potential(&mut self, w: &mut World, from: Pos, to: Pos) -> Read<bool> {
        if !self.contains(from)
            || !self.contains(to)
            || self.departure.is_some_and(|c| c.support == to)
            || self
                .incoming
                .get(&to)
                .is_some_and(|allowed| !allowed.contains(&from))
            || (from.x as i64 - to.x as i64).abs() + (from.z as i64 - to.z as i64).abs() != 1
            || w.fact(from)?.excluded
            || w.fact(to)?.excluded
        {
            return Ok(false);
        }
        let (lo, hi) = self.range(w, from, false)?;
        if to.y < lo || to.y > hi {
            return Ok(false);
        }
        let departure = self.departure.filter(|c| c.support == from);
        if departure.is_none()
            && w.cell(from)?.is_some()
            && w.cell(to)?.is_some()
            && !g::height_may_join(w, self.profile, from, to, self.profile.operates)?
        {
            return Ok(false);
        }
        Ok(true)
    }
    pub fn edge(&mut self, w: &mut World, from: Pos, to: Pos) -> Read<State> {
        if !self.potential(w, from, to)? {
            return Ok(State::Blocked);
        }
        let departure = self.departure.filter(|c| c.support == from);
        let fk = self.known(w, from)?;
        let tk = self.known(w, to)?;
        if fk && self.node(w, from)? == State::Blocked || tk && self.node(w, to)? == State::Blocked
        {
            return Ok(State::Blocked);
        }
        if !fk || !tk {
            return Ok(State::Unknown);
        }
        let traverses = if let Some(actual) = departure {
            if let Some(c) = self.departure_contact(w, actual)? {
                let mut yes = false;
                for target in self.contacts(w, to)? {
                    if g::traversable(w, self.profile, c, target, self.profile.operates)? {
                        yes = true;
                        break;
                    }
                }
                yes
            } else {
                false
            }
        } else {
            self.traverse(w, from, to)?
        };
        Ok(if traverses {
            State::Open
        } else if w.missing.is_empty() {
            State::Blocked
        } else {
            State::Unknown
        })
    }
    fn traverse(&mut self, w: &mut World, from: Pos, to: Pos) -> Read<bool> {
        if !w.fact(from)?.available || !w.fact(to)?.available {
            return Ok(false);
        }
        if w.detailed(from.x, from.z)? || w.detailed(to.x, to.z)? {
            if !g::height_may_join(w, self.profile, from, to, self.profile.operates)? {
                return Ok(false);
            }
            let first = self.contacts(w, from)?;
            let second = self.contacts(w, to)?;
            for a in &first {
                for b in &second {
                    if g::traversable(w, self.profile, *a, *b, self.profile.operates)? {
                        return Ok(true);
                    }
                }
            }
            if g::regular_heights(self.profile, &first, &second) {
                return Ok(false);
            }
            let first =
                g::transition_contacts(w, from, self.profile, &first, self.profile.operates)?;
            let second =
                g::transition_contacts(w, to, self.profile, &second, self.profile.operates)?;
            for a in first {
                for b in &second {
                    if g::traversable(w, self.profile, a, *b, self.profile.operates)? {
                        return Ok(true);
                    }
                }
            }
            return Ok(false);
        }
        let dy = to.y as i64 - from.y as i64;
        if dy > self.profile.step as i64 || -dy > self.profile.drop as i64 {
            return Ok(false);
        }
        let feet = from.y.max(to.y) + 1;
        if ((self.profile.width - 1.) / 2.).ceil() as i32 == 0 {
            return Ok(self.body(w, from)?
                && self.body(w, to)?
                && self.volume(w, from.x as f64 + 0.5, from.z as f64 + 0.5, feet)?
                && self.volume(w, to.x as f64 + 0.5, to.z as f64 + 0.5, feet)?);
        }
        let offsets = self.profile.offsets();
        let mut targets = vec![None; offsets.len() * offsets.len()];
        for x in &offsets {
            for z in &offsets {
                let ox = from.x as f64 + x;
                let oz = from.z as f64 + z;
                if !self.volume(w, ox, oz, from.y + 1)? {
                    continue;
                }
                for (index, target) in targets.iter_mut().enumerate() {
                    let tx = to.x as f64 + offsets[index / offsets.len()];
                    let tz = to.z as f64 + offsets[index % offsets.len()];
                    let clear = if let Some(v) = target {
                        *v
                    } else {
                        let v = self.volume(w, tx, tz, to.y + 1)?;
                        *target = Some(v);
                        v
                    };
                    if clear {
                        let mut sweep = true;
                        for sample in 0..=4 {
                            let f = sample as f64 / 4.;
                            if !self.volume(w, ox + (tx - ox) * f, oz + (tz - oz) * f, feet)? {
                                sweep = false;
                                break;
                            }
                        }
                        if sweep {
                            return Ok(true);
                        }
                    }
                }
            }
        }
        Ok(false)
    }
}
