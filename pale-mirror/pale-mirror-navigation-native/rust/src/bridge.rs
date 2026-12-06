//! Handle registry is locked only to copy an Arc, never during geometry/search.
//! Immutable sections can be evicted while active queries retain their own Arc.
use crate::batch::Batch;
use crate::geometry::Need;
use crate::packet::{Reader, put_int, put_long, put_pos};
use crate::search::Search;
use crate::world::{ColumnMetadata, Columns, Section};
use std::cell::RefCell;
use std::collections::HashMap;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Arc, Mutex, OnceLock};
#[derive(Clone)]
enum Object {
    Section(Arc<Section>),
    Columns(Arc<Columns>),
    Metadata(Arc<ColumnMetadata>),
    Query(Arc<Mutex<Search>>),
    Batch(Arc<Mutex<Batch>>),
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
    if length < 0 || length > 32 * 1024 * 1024 || pointer.is_null() {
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
            3 => Object::Query(Arc::new(Mutex::new(Search::decode(&mut r, false)?))),
            4 => Object::Query(Arc::new(Mutex::new(Search::decode(&mut r, true)?))),
            5 => Object::Batch(Arc::new(Mutex::new(Batch::decode(&mut r)?))),
            6 => Object::Metadata(Arc::new(r.metadata()?)),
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
fn attach_world(world: &mut crate::world::World, data: Object) -> Result<(), String> {
    match data {
        Object::Section(s) => world.attach(s),
        Object::Columns(c) => {
            world.columns.insert((c.x, c.z), c);
        }
        Object::Metadata(m) => {
            world.metadata.insert((m.x, m.z), m);
        }
        _ => return Err("immutable facts handle required".into()),
    }
    Ok(())
}
#[unsafe(no_mangle)]
pub extern "C" fn pm_nav_attach(query: u64, facts: u64) -> i32 {
    run(|| {
        let data = get(facts)?;
        match get(query)? {
            Object::Query(q) => {
                attach_world(&mut q.lock().map_err(|_| "query poisoned")?.world, data)?
            }
            Object::Batch(q) => {
                attach_world(&mut q.lock().map_err(|_| "batch poisoned")?.world, data)?
            }
            _ => return Err("query handle required".into()),
        }
        Ok(1)
    })
}
/// Replace completed probes, retaining immutable attachments and pure policy memos.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn pm_nav_batch_reset(query: u64, pointer: *const u8, length: i64) -> i32 {
    run(|| {
        let Object::Batch(q) = get(query)? else {
            return Err("batch handle required".into());
        };
        let mut r = Reader::new(unsafe { packet(pointer, length)? });
        q.lock().map_err(|_| "batch poisoned")?.reset(&mut r)?;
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
        let object = get(query)?;
        if let Object::Batch(q) = &object {
            let mut q = q.lock().map_err(|_| "batch poisoned")?;
            let done = q.advance(budget as u32);
            let mut out = Vec::with_capacity(128);
            put_int(
                &mut out,
                if q.finished() {
                    2
                } else if q.need.is_some() {
                    1
                } else {
                    0
                },
            );
            put_int(&mut out, done as i32);
            put_long(&mut out, q.work as i64);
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
                Some(Need::ColumnMetadata(x, z)) => {
                    put_int(&mut out, 3);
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
            put_int(
                &mut out,
                if q.finished() {
                    q.answers.len() as i32
                } else {
                    0
                },
            );
            if q.finished() {
                for a in &q.answers {
                    put_int(&mut out, a.flags);
                    put_int(&mut out, a.low);
                    put_int(&mut out, a.high);
                }
            }
            if out.len() as i64 > capacity {
                return Err("batch response capacity".into());
            }
            unsafe { std::ptr::copy_nonoverlapping(out.as_ptr(), output, out.len()) };
            return Ok(out.len() as i32);
        }
        let Object::Query(q) = object else {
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
        put_int(
            &mut out,
            (q.exhausted as i32) | ((q.unknown as i32) << 1) | ((q.refused as i32) << 2),
        );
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
            Some(Need::ColumnMetadata(x, z)) => {
                put_int(&mut out, 3);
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
        // Java records the whole exported band/column before attach. Repeating
        // that dependency bookkeeping for each cell in Rust is unnecessary.
        put_int(&mut out, 0);
        put_int(&mut out, 0);
        if out.len() as i64 > capacity {
            return Err(format!("native response needs {} bytes", out.len()));
        }
        unsafe { std::ptr::copy_nonoverlapping(out.as_ptr(), output, out.len()) };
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
