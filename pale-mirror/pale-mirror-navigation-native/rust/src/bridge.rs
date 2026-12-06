//! Handle registry is locked only to copy an Arc, never during geometry/search.
//! Immutable sections can be evicted while active queries retain their own Arc.
use crate::geometry::Need;
use crate::packet::{Reader, put_int, put_long, put_pos};
use crate::search::Search;
use crate::world::{Columns, Section};
use std::cell::RefCell;
use std::collections::HashMap;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, Mutex, OnceLock};
#[derive(Clone)]
enum Object {
    Section(Arc<Section>),
    Columns(Arc<Columns>),
    Query(Arc<Mutex<Search>>),
}
#[derive(Default)]
struct Registry {
    next: u64,
    objects: HashMap<u64, Object>,
}
static OBJECTS: OnceLock<Mutex<Registry>> = OnceLock::new();
thread_local! {static ERROR:RefCell<String>=const{RefCell::new(String::new())};}
fn fail(error: String) {
    ERROR.with(|s| *s.borrow_mut() = error);
}
fn registry() -> &'static Mutex<Registry> {
    OBJECTS.get_or_init(|| Mutex::new(Registry::default()))
}
fn insert(object: Object) -> Result<u64, String> {
    let mut r = registry()
        .lock()
        .map_err(|_| "native handle registry poisoned")?;
    r.next = r.next.checked_add(1).ok_or("native handle overflow")?;
    let id = r.next;
    r.objects.insert(id, object);
    Ok(id)
}
fn get(id: u64) -> Result<Object, String> {
    registry()
        .lock()
        .map_err(|_| "native handle registry poisoned")?
        .objects
        .get(&id)
        .cloned()
        .ok_or("released native handle".into())
}
fn run<T: Default>(action: impl FnOnce() -> Result<T, String>) -> T {
    match catch_unwind(AssertUnwindSafe(action)) {
        Ok(Ok(value)) => value,
        Ok(Err(error)) => {
            fail(error);
            T::default()
        }
        Err(_) => {
            fail("native navigation panic".into());
            T::default()
        }
    }
}
unsafe fn packet<'a>(pointer: *const u8, length: i64) -> Result<&'a [u8], String> {
    if length < 0 || length > 16 * 1024 * 1024 || pointer.is_null() {
        return Err("invalid packet span".into());
    }
    // The Java caller holds a confined FFM arena through this synchronous call.
    Ok(unsafe { std::slice::from_raw_parts(pointer, length as usize) })
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn pm_nav_create(kind: i32, pointer: *const u8, length: i64) -> u64 {
    run(|| {
        let mut r = Reader::new(unsafe { packet(pointer, length)? });
        insert(match kind {
            1 => Object::Section(Arc::new(r.section()?)),
            2 => Object::Columns(Arc::new(r.columns()?)),
            3 => Object::Query(Arc::new(Mutex::new(Search::decode(&mut r)?))),
            _ => return Err("invalid native object kind".into()),
        })
    })
}
#[unsafe(no_mangle)]
pub extern "C" fn pm_nav_release(id: u64) -> i32 {
    run(|| {
        let removed = registry()
            .lock()
            .map_err(|_| "native handle registry poisoned")?
            .objects
            .remove(&id);
        if removed.is_none() {
            return Err("native handle already released".into());
        }
        Ok(1)
    })
}
#[unsafe(no_mangle)]
pub extern "C" fn pm_nav_attach(query: u64, facts: u64) -> i32 {
    run(|| {
        let Object::Query(q) = get(query)? else {
            return Err("query handle required".into());
        };
        let data = get(facts)?;
        let mut q = q.lock().map_err(|_| "query poisoned")?;
        match data {
            Object::Section(s) => {
                q.world.sections.insert(s.at, s);
            }
            Object::Columns(c) => {
                q.world.columns.insert((c.x, c.z), c);
            }
            _ => return Err("immutable facts handle required".into()),
        }
        Ok(1)
    })
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn pm_nav_step(
    query: u64,
    budget: i32,
    output: *mut u8,
    capacity: i64,
) -> i32 {
    run(|| {
        if budget < 1 || budget > 65536 || output.is_null() || capacity < 0 {
            return Err("invalid native slice/output".into());
        }
        let Object::Query(q) = get(query)? else {
            return Err("query handle required".into());
        };
        let mut q = q.lock().map_err(|_| "query poisoned")?;
        let done = q.advance(budget as u32);
        let mut out = Vec::with_capacity(256);
        put_int(
            &mut out,
            if q.path.is_some() && q.finished {
                2
            } else if q.finished {
                3
            } else if q.need.is_some() {
                1
            } else {
                0
            },
        );
        put_int(&mut out, done as i32);
        put_long(&mut out, q.work as i64);
        put_int(&mut out, q.nodes() as i32);
        put_int(&mut out, (q.exhausted as i32) | ((q.unknown as i32) << 1));
        match q.need {
            Some(Need::Section(p)) => {
                put_int(&mut out, 1);
                put_pos(&mut out, p);
            }
            Some(Need::Column(x, z)) => {
                put_int(&mut out, 2);
                put_int(&mut out, x);
                put_int(&mut out, 0);
                put_int(&mut out, z);
            }
            None => {
                for _ in 0..4 {
                    put_int(&mut out, 0);
                }
            }
        }
        let path = q.path.as_ref().filter(|_| q.finished);
        put_int(&mut out, path.map_or(0, |p| p.len()) as i32);
        if let Some(path) = path {
            for p in path {
                put_pos(&mut out, *p);
            }
        }
        put_int(&mut out, if q.finished { q.nodes() as i32 } else { 0 });
        if q.finished {
            for p in q.reached() {
                put_pos(&mut out, p);
            }
        }
        put_int(&mut out, q.missing.len() as i32);
        for p in &q.missing {
            put_pos(&mut out, *p);
        }
        put_int(&mut out, q.world.read_sections.len() as i32);
        for p in &q.world.read_sections {
            put_pos(&mut out, *p);
        }
        put_int(&mut out, q.world.read_columns.len() as i32);
        for (x, z) in &q.world.read_columns {
            put_int(&mut out, *x);
            put_int(&mut out, *z);
        }
        if out.len() as i64 > capacity {
            return Err(format!("native response needs {} bytes", out.len()));
        }
        unsafe { std::ptr::copy_nonoverlapping(out.as_ptr(), output, out.len()) };
        // Dependencies are consumed by Java before another slice/rebase.
        q.world.read_sections.clear();
        q.world.read_columns.clear();
        Ok(out.len() as i32)
    })
}
#[unsafe(no_mangle)]
pub unsafe extern "C" fn pm_nav_error(output: *mut u8, capacity: i32) -> i32 {
    if output.is_null() || capacity < 0 {
        return 0;
    }
    ERROR.with(|s| {
        let s = s.borrow();
        let n = s.len().min(capacity as usize);
        unsafe { std::ptr::copy_nonoverlapping(s.as_ptr(), output, n) };
        n as i32
    })
}
