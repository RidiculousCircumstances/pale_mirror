//! Pure geometry/search kernel. No Minecraft, economy, IO or thread-pool ownership.
#![deny(unsafe_op_in_unsafe_fn)]

/// The Java adapter rejects another packet/semantic ABI before publishing work.
#[unsafe(no_mangle)]
pub extern "C" fn pm_nav_abi_version() -> u32 {
    2
}

pub mod geometry;

mod batch;
mod bridge;
mod packet;
mod policy;
mod search;
mod world;
